import React, { useEffect, useRef, useState } from 'react';
import L from 'leaflet';
import {
  Briefcase,
  Camera,
  Compass,
  Crosshair,
  Fuel,
  Home,
  Maximize2,
  Minimize2,
  Navigation,
  Search,
  Wrench,
} from 'lucide-react';
import { AppLanguage, GpsPosition, ThemeMode } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import { RadarLocation } from '../../services/radarAlertService';
import { GoogleMapsIcon } from '../AppBrandIcons';

interface LiveMapPanelProps {
  gps: GpsPosition;
  theme: ThemeMode;
  lang: AppLanguage;
  t: Dictionary;
  radars: RadarLocation[];
  activeRadarId: string | null;
  isFullscreen: boolean;
  speedKmh: number;
  speedLimitKmh: number | null;
  isOverSpeed: boolean;
  onToggleFullscreen: () => void;
  onReportRadar: () => void;
  onNavigateDestination: (destName: string, queryUrl: string) => void;
}

const DARK_TILES = 'https://{s}.basemaps.cartocdn.com/dark_all/{z}/{x}/{y}{r}.png';
const LIGHT_TILES = 'https://{s}.basemaps.cartocdn.com/rastertiles/voyager/{z}/{x}/{y}{r}.png';

function createVehicleIcon(heading: number): L.DivIcon {
  return L.divIcon({
    className: 'saga-gps-marker',
    iconSize: [44, 44],
    iconAnchor: [22, 22],
    html: `
      <div style="width:44px;height:44px;display:flex;align-items:center;justify-content:center;position:relative;">
        <div style="position:absolute;inset:4px;border-radius:9999px;background:rgba(6,182,212,0.22);border:1.5px solid rgba(56,189,248,0.55);"></div>
        <div style="transform:rotate(${Math.round(heading)}deg);transition:transform 250ms linear;width:26px;height:26px;display:flex;align-items:center;justify-content:center;">
          <svg viewBox="0 0 24 24" width="24" height="24" fill="none">
            <path d="M12 2L20 20L12 16L4 20L12 2Z" fill="#06B6D4" stroke="#FFFFFF" stroke-width="1.8" stroke-linejoin="round"/>
          </svg>
        </div>
      </div>
    `,
  });
}

function createRadarMarkerIcon(speedLimit: number, isActive: boolean): L.DivIcon {
  const ring = isActive
    ? 'box-shadow:0 0 0 6px rgba(239,68,68,0.4);border-color:#EF4444;background:#FEF2F2;'
    : 'box-shadow:0 2px 6px rgba(0,0,0,0.45);border-color:#DC2626;background:#FFFFFF;';
  return L.divIcon({
    className: 'saga-radar-marker',
    iconSize: [34, 34],
    iconAnchor: [17, 17],
    html: `
      <div style="width:34px;height:34px;border-radius:9999px;border:3px solid #DC2626;display:flex;flex-direction:column;align-items:center;justify-content:center;${ring}">
        <span style="font-family:JetBrains Mono,monospace;font-size:11px;font-weight:800;color:#0F172A;line-height:1;">${speedLimit}</span>
      </div>
    `,
  });
}

export const LiveMapPanel: React.FC<LiveMapPanelProps> = ({
  gps,
  theme,
  lang,
  t,
  radars,
  activeRadarId,
  isFullscreen,
  speedKmh,
  speedLimitKmh,
  isOverSpeed,
  onToggleFullscreen,
  onReportRadar,
  onNavigateDestination,
}) => {
  const mapContainerRef = useRef<HTMLDivElement | null>(null);
  const mapRef = useRef<L.Map | null>(null);
  const tileLayerRef = useRef<L.TileLayer | null>(null);
  const markerRef = useRef<L.Marker | null>(null);
  const radarLayerRef = useRef<L.LayerGroup | null>(null);

  const [autoFollow, setAutoFollow] = useState(true);
  const [homeWorkMode, setHomeWorkMode] = useState<'home' | 'work'>('home');
  const [searchQuery, setSearchQuery] = useState('');

  // Initialize Leaflet map once
  useEffect(() => {
    if (!mapContainerRef.current || mapRef.current) return;

    const map = L.map(mapContainerRef.current, {
      center: [gps.lat, gps.lng],
      zoom: 15,
      zoomControl: false,
      attributionControl: true,
    });

    const tiles = L.tileLayer(theme === 'dark' ? DARK_TILES : LIGHT_TILES, {
      maxZoom: 19,
      subdomains: 'abcd',
      attribution: '&copy; OSM &copy; CARTO',
    }).addTo(map);

    const radarGroup = L.layerGroup().addTo(map);

    const marker = L.marker([gps.lat, gps.lng], {
      icon: createVehicleIcon(gps.heading),
      interactive: false,
    }).addTo(map);

    map.on('dragstart', () => {
      setAutoFollow(false);
    });

    mapRef.current = map;
    tileLayerRef.current = tiles;
    markerRef.current = marker;
    radarLayerRef.current = radarGroup;

    const resizeTimer = window.setTimeout(() => {
      map.invalidateSize();
    }, 200);

    return () => {
      window.clearTimeout(resizeTimer);
      map.remove();
      mapRef.current = null;
      tileLayerRef.current = null;
      markerRef.current = null;
      radarLayerRef.current = null;
    };
  }, []);

  // Redraw Leaflet tiles smoothly whenever toggling Google Maps Full-Screen mode
  useEffect(() => {
    const map = mapRef.current;
    if (!map) return;
    const t1 = window.setTimeout(() => {
      map.invalidateSize({ animate: false });
      if (autoFollow) {
        map.panTo([gps.lat, gps.lng], { animate: true, duration: 0.3 });
      }
    }, 60);
    const t2 = window.setTimeout(() => {
      map.invalidateSize({ animate: false });
    }, 260);
    return () => {
      window.clearTimeout(t1);
      window.clearTimeout(t2);
    };
  }, [isFullscreen, autoFollow, gps.lat, gps.lng]);

  // Switch Day/Night tiles cleanly without recreating map
  useEffect(() => {
    if (!mapRef.current) return;
    if (tileLayerRef.current) {
      mapRef.current.removeLayer(tileLayerRef.current);
    }
    const nextTiles = L.tileLayer(theme === 'dark' ? DARK_TILES : LIGHT_TILES, {
      maxZoom: 19,
      subdomains: 'abcd',
      attribution: '&copy; OSM &copy; CARTO',
    }).addTo(mapRef.current);
    tileLayerRef.current = nextTiles;
  }, [theme]);

  // Render known & OSM radar speed camera pins on the map
  useEffect(() => {
    const group = radarLayerRef.current;
    if (!group) return;
    group.clearLayers();

    radars.forEach((r) => {
      const m = L.marker([r.lat, r.lng], {
        icon: createRadarMarkerIcon(r.speedLimitKmh, r.id === activeRadarId),
      });
      m.bindTooltip(lang === 'ar' ? r.labelAr : r.labelEn, { direction: 'top', offset: [0, -14] });
      m.addTo(group);
    });
  }, [radars, activeRadarId, lang]);

  // Update vehicle marker & auto-follow center only when GPS has a real lock
  useEffect(() => {
    const map = mapRef.current;
    const marker = markerRef.current;
    if (!map || !marker) return;

    marker.setOpacity(gps.locked ? 1 : 0);
    if (!gps.locked) return;

    marker.setLatLng([gps.lat, gps.lng]);
    marker.setIcon(createVehicleIcon(gps.heading));

    if (autoFollow) {
      map.panTo([gps.lat, gps.lng], { animate: true, duration: 0.45 });
    }
  }, [gps.locked, gps.lat, gps.lng, gps.heading, autoFollow]);

  const handleRecenter = () => {
    setAutoFollow(true);
    if (gps.locked) {
      mapRef.current?.setView([gps.lat, gps.lng], 15, { animate: true });
    }
  };

  const roadLabel = lang === 'ar' ? gps.roadNameAr : gps.roadNameEn;
  const headingCardinal = (() => {
    const dirs = lang === 'ar'
      ? ['ش', 'ش.ش', 'شرق', 'ج.ش', 'ج', 'ج.غ', 'غرب', 'ش.غ']
      : ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'];
    return dirs[Math.round(gps.heading / 45) % 8];
  })();

  const handleGoogleMapsLaunch = () => {
    if (!isFullscreen) {
      onToggleFullscreen();
    }
    const url = `https://www.google.com/maps/@${gps.lat.toFixed(5)},${gps.lng.toFixed(5)},15z`;
    onNavigateDestination(t.cockpit.googleMaps, url);
  };

  const handleHomeWorkLaunch = () => {
    const isHome = homeWorkMode === 'home';
    const destLabel = isHome ? t.cockpit.home : t.cockpit.work;
    const targetCoords = isHome ? '30.0074,31.4913' : '30.0444,31.2357';
    const url = `https://www.google.com/maps/dir/?api=1&origin=${gps.lat.toFixed(5)},${gps.lng.toFixed(5)}&destination=${targetCoords}&travelmode=driving`;
    onNavigateDestination(destLabel, url);
    setHomeWorkMode(isHome ? 'work' : 'home');
  };

  const handleSearchSubmit = (e: React.FormEvent) => {
    e.preventDefault();
    const q = searchQuery.trim();
    if (!q) return;
    const url = `https://www.google.com/maps/search/?api=1&query=${encodeURIComponent(q)}`;
    onNavigateDestination(q, url);
    setSearchQuery('');
  };

  return (
    <section
      aria-label={t.cockpit.googleMaps}
      className="relative h-full w-full rounded-[28px] overflow-hidden liquid-glass flex flex-col"
    >
      {/* Interactive OpenStreetMap Leaflet Canvas */}
      <div ref={mapContainerRef} className="w-full h-full z-0" />

      {/* Honest Waiting for Live GPS Overlay when GPS is not yet locked */}
      {!gps.locked && (
        <div className="absolute inset-0 z-[350] bg-slate-950/65 backdrop-blur-sm flex flex-col items-center justify-center p-5 text-center pointer-events-none">
          <div className="w-12 h-12 rounded-full bg-cyan-500/15 border border-cyan-400/40 flex items-center justify-center mb-3">
            <Navigation className="w-6 h-6 text-cyan-400" />
          </div>
          <div className="text-sm font-extrabold text-white">
            {lang === 'ar' ? 'في انتظار إشارة GPS الحقيقية...' : 'Waiting for Live GPS Signal...'}
          </div>
          <p className="text-xs font-semibold text-slate-300 mt-1 max-w-xs leading-relaxed">
            {lang === 'ar'
              ? 'فعّل الموقع الجغرافي (Location) في الهاتف لعرض موقعك الحقيقي وسرعتك الفعلية.'
              : 'Enable Location / GPS permission on your device to show your real position and live speed.'}
          </p>
        </div>
      )}

      {/* Top Liquid Glass Floating Street Pill + Full-Screen & Map Action Circles */}
      <div className="absolute top-3.5 inset-x-3.5 z-[400] flex items-center justify-between gap-2 pointer-events-none">
        <div className="pointer-events-auto flex items-center gap-2 min-w-0">
          <div className="liquid-glass-pill flex items-center gap-2 px-4 py-2 rounded-full min-w-0">
            <Navigation className="w-4 h-4 text-sky-600 dark:text-cyan-400 shrink-0" />
            <span className="text-sm font-extrabold text-slate-900 dark:text-white truncate">
              {roadLabel}
            </span>
          </div>

          {/* Floating Speed + Speed Limit Mini-HUD when in Full-Screen Google Maps Mode */}
          {isFullscreen && (
            <div
              className={`liquid-glass-pill px-3 py-1.5 rounded-full flex items-center gap-2.5 shrink-0 ${
                isOverSpeed ? 'ring-2 ring-red-500' : ''
              }`}
            >
              <div className="flex items-baseline gap-1">
                <span
                  className={`font-telemetry text-xl font-extrabold leading-none tabular-nums ${
                    isOverSpeed ? 'text-red-500' : 'text-slate-900 dark:text-white'
                  }`}
                >
                  {speedKmh}
                </span>
                <span className="text-[10px] font-bold text-slate-500 dark:text-slate-400">
                  {t.cockpit.kmh}
                </span>
              </div>
              {speedLimitKmh !== null && (
                <div className="w-7 h-7 rounded-full bg-white border-[3px] border-[#DC2626] flex items-center justify-center shrink-0">
                  <span className="font-telemetry text-[11px] font-extrabold text-slate-950 leading-none tabular-nums">
                    {speedLimitKmh}
                  </span>
                </div>
              )}
            </div>
          )}
        </div>

        <div className="pointer-events-auto flex items-center gap-1.5 shrink-0">
          <button
            type="button"
            onClick={onReportRadar}
            title={lang === 'ar' ? 'إبلاغ عن رادار هنا' : 'Report radar here'}
            aria-label={lang === 'ar' ? 'إبلاغ عن رادار هنا' : 'Report radar here'}
            className="w-10 h-10 rounded-full liquid-glass-pill hover:bg-red-500/20 text-red-600 dark:text-red-400 flex items-center justify-center active:scale-90 cursor-pointer"
          >
            <Camera className="w-4 h-4" />
          </button>

          <button
            type="button"
            onClick={handleRecenter}
            title={t.cockpit.recenter}
            className={`h-10 px-3 rounded-full flex items-center gap-1.5 text-xs font-bold transition-all active:scale-90 cursor-pointer shrink-0 ${
              autoFollow
                ? 'liquid-glass-pill text-slate-800 dark:text-cyan-300'
                : 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-slate-950 shadow-lg'
            }`}
          >
            {autoFollow ? (
              <>
                <Compass className="w-4 h-4 shrink-0" />
                <span className="font-telemetry">{headingCardinal}</span>
              </>
            ) : (
              <>
                <Crosshair className="w-4 h-4 shrink-0" />
                <span>{t.cockpit.recenter}</span>
              </>
            )}
          </button>

          {/* Google Maps Full-Screen Expand / Split Toggle */}
          <button
            type="button"
            onClick={onToggleFullscreen}
            title={
              isFullscreen
                ? lang === 'ar'
                  ? 'تصغير الخريطة للوضع المقسّم'
                  : 'Exit Full-Screen Map'
                : lang === 'ar'
                ? 'خرائط جوجل بملء الشاشة'
                : 'Google Maps Full-Screen'
            }
            aria-label={isFullscreen ? 'Exit Full-Screen Map' : 'Google Maps Full-Screen'}
            className={`h-10 px-3 rounded-full flex items-center gap-1.5 text-xs font-extrabold transition-all active:scale-90 cursor-pointer shrink-0 ${
              isFullscreen
                ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] shadow-lg'
                : 'liquid-glass-pill text-slate-800 dark:text-white hover:text-sky-600 dark:hover:text-cyan-300'
            }`}
          >
            {isFullscreen ? (
              <>
                <Minimize2 className="w-4 h-4 shrink-0" />
                <span className="hidden sm:inline">
                  {lang === 'ar' ? 'تصغير' : 'Split View'}
                </span>
              </>
            ) : (
              <Maximize2 className="w-4 h-4 shrink-0" />
            )}
          </button>
        </div>
      </div>

      {/* Bottom Controls: Expanded Search + Quick POI Row in Full-Screen, or Compact 2-Pill Bar in Split Mode */}
      <div className="absolute bottom-3.5 inset-x-3.5 z-[400] flex flex-col gap-2">
        {isFullscreen && (
          <div className="flex flex-wrap items-center gap-2">
            <form
              onSubmit={handleSearchSubmit}
              className="flex-1 min-w-[220px] liquid-glass-pill rounded-full px-3.5 py-1.5 flex items-center gap-2"
            >
              <GoogleMapsIcon className="w-5 h-5 shrink-0" />
              <input
                type="text"
                value={searchQuery}
                onChange={(e) => setSearchQuery(e.target.value)}
                placeholder={
                  lang === 'ar'
                    ? 'ابحث عن وجهة في خرائط جوجل...'
                    : 'Search destination in Google Maps...'
                }
                className="flex-1 bg-transparent text-sm font-bold text-slate-900 dark:text-white placeholder:text-slate-500 dark:placeholder:text-slate-400 focus:outline-none min-w-0"
              />
              <button
                type="submit"
                aria-label="Search"
                className="w-8 h-8 rounded-full bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] flex items-center justify-center cursor-pointer shrink-0"
              >
                <Search className="w-4 h-4" />
              </button>
            </form>

            <button
              type="button"
              onClick={() =>
                onNavigateDestination(
                  lang === 'ar' ? 'أقرب محطة بنزين' : 'Nearest Fuel Station',
                  `https://www.google.com/maps/search/gas+station/@${gps.lat.toFixed(5)},${gps.lng.toFixed(5)},14z`
                )
              }
              className="min-h-[44px] px-3.5 rounded-full liquid-glass-pill text-xs font-extrabold text-slate-900 dark:text-white flex items-center gap-1.5 cursor-pointer active:scale-95"
            >
              <Fuel className="w-4 h-4 text-emerald-500" />
              <span>{lang === 'ar' ? 'محطة بنزين' : 'Fuel'}</span>
            </button>

            <button
              type="button"
              onClick={() =>
                onNavigateDestination(
                  lang === 'ar' ? 'مركز صيانة بروتون' : 'Proton Service Center',
                  `https://www.google.com/maps/search/Proton+Service+Center/@${gps.lat.toFixed(5)},${gps.lng.toFixed(5)},13z`
                )
              }
              className="min-h-[44px] px-3.5 rounded-full liquid-glass-pill text-xs font-extrabold text-slate-900 dark:text-white flex items-center gap-1.5 cursor-pointer active:scale-95"
            >
              <Wrench className="w-4 h-4 text-sky-500 dark:text-cyan-400" />
              <span>{lang === 'ar' ? 'صيانة بروتون' : 'Proton Service'}</span>
            </button>
          </div>
        )}

        <div className="grid grid-cols-2 gap-2.5">
          <button
            type="button"
            onClick={handleGoogleMapsLaunch}
            className="min-h-[46px] px-4 rounded-full liquid-glass-pill text-slate-900 dark:text-white flex items-center justify-center gap-2 font-extrabold text-sm transition-transform active:scale-[0.97] cursor-pointer whitespace-nowrap"
          >
            <GoogleMapsIcon className="w-5 h-5 shrink-0" />
            <span className="truncate">
              {isFullscreen
                ? lang === 'ar'
                  ? 'فتح خرائط جوجل'
                  : 'Launch Google Maps'
                : `${t.cockpit.googleMaps} · ${lang === 'ar' ? 'ملء الشاشة' : 'Full'}`}
            </span>
          </button>

          <button
            type="button"
            onClick={handleHomeWorkLaunch}
            className="min-h-[46px] px-4 rounded-full bg-sky-600/90 dark:bg-cyan-500/90 hover:brightness-110 text-white dark:text-[#041018] shadow-lg backdrop-blur-xl border border-white/30 flex items-center justify-center gap-2 font-extrabold text-sm transition-transform active:scale-[0.97] cursor-pointer whitespace-nowrap"
          >
            {homeWorkMode === 'home' ? (
              <Home className="w-4 h-4 shrink-0" />
            ) : (
              <Briefcase className="w-4 h-4 shrink-0" />
            )}
            <span className="truncate">
              {homeWorkMode === 'home' ? t.cockpit.home : t.cockpit.work}
            </span>
          </button>
        </div>
      </div>
    </section>
  );
};
