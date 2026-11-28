import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  APIProvider,
  AdvancedMarker,
  Map as GoogleMap,
  useMap,
  useMapsLibrary,
} from '@vis.gl/react-google-maps';
import {
  Camera,
  Coffee,
  Compass,
  Crosshair,
  Fuel,
  Layers,
  Loader2,
  MapPin,
  Maximize2,
  Mic,
  MicOff,
  Minimize2,
  Navigation,
  Route as RouteIcon,
  Search,
  TrafficCone,
  Wrench,
  X,
} from 'lucide-react';
import { AppLanguage, GpsPosition, ThemeMode } from '../../types/automotive';
import { Dictionary } from '../../i18n/translations';
import { RadarLocation } from '../../services/radarAlertService';
import { GoogleMapsIcon } from '../AppBrandIcons';
import { useVoiceSearch } from '../../hooks/useVoiceSearch';

const GOOGLE_MAPS_API_KEY = (import.meta.env.VITE_GOOGLE_MAPS_API_KEY as string | undefined) ?? '';

interface LiveMapPanelProps {
  gps: GpsPosition;
  gpsStatus: 'searching' | 'locked' | 'denied' | 'unavailable';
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
  onRequestLiveGps: () => void;
  onReportRadar: () => void;
  onNavigateDestination: (destName: string, queryUrl: string) => void;
  onShowToast: (msg: string) => void;
}

interface SelectedDestination {
  name: string;
  address: string;
  location: { lat: number; lng: number };
}

interface ComputedRouteSummary {
  distanceMeters: number;
  durationMillis: number;
  firstInstruction?: string;
}

interface QuickPoiResult {
  id: string;
  name: string;
  address: string;
  location: { lat: number; lng: number };
}

function isQuotaError(err: unknown): boolean {
  const msg = String(err ?? '');
  return (
    msg.includes('RESOURCE_EXHAUSTED') ||
    msg.includes('OVER_QUERY_LIMIT') ||
    msg.includes('429') ||
    msg.includes('QuotaExceeded') ||
    msg.includes('OverQuotaMapError')
  );
}

function triggerQuotaBannerIfNeeded(err: unknown): void {
  if (isQuotaError(err)) {
    window.dispatchEvent(new CustomEvent('gmp-quota-exceeded'));
  }
}

function extractLatLng(
  loc: google.maps.LatLng | google.maps.LatLngLiteral | null | undefined
): { lat: number; lng: number } | null {
  if (!loc) return null;
  const lat = typeof loc.lat === 'function' ? loc.lat() : loc.lat;
  const lng = typeof loc.lng === 'function' ? loc.lng() : loc.lng;
  if (typeof lat === 'number' && typeof lng === 'number' && Number.isFinite(lat) && Number.isFinite(lng)) {
    return { lat, lng };
  }
  return null;
}

/**
 * Mounts Google Maps Live TrafficLayer onto the active map instance.
 */
const TrafficLayerOverlay: React.FC<{ enabled: boolean }> = ({ enabled }) => {
  const map = useMap();
  const mapsLib = useMapsLibrary('maps');

  useEffect(() => {
    if (!map || !mapsLib || !enabled) return;
    const trafficLayer = new mapsLib.TrafficLayer();
    trafficLayer.setMap(map);
    return () => {
      trafficLayer.setMap(null);
    };
  }, [map, mapsLib, enabled]);

  return null;
};

/**
 * Keeps map camera centered on live GPS while autoFollow is active and no route is framing the map.
 */
const MapCameraController: React.FC<{
  gps: GpsPosition;
  autoFollow: boolean;
  hasActiveRoute: boolean;
  recenterNonce: number;
}> = ({ gps, autoFollow, hasActiveRoute, recenterNonce }) => {
  const map = useMap();

  useEffect(() => {
    if (!map || !gps.locked) return;
    if (autoFollow && !hasActiveRoute) {
      map.panTo({ lat: gps.lat, lng: gps.lng });
    }
  }, [map, gps.locked, gps.lat, gps.lng, autoFollow, hasActiveRoute]);

  useEffect(() => {
    if (!map || recenterNonce === 0) return;
    map.panTo({ lat: gps.lat, lng: gps.lng });
    map.setZoom(16);
  }, [map, recenterNonce, gps.lat, gps.lng]);

  return null;
};

/**
 * Computes and renders real driving routes via the modern Google Maps Routes API SDK
 * (`useMapsLibrary('routes')` -> `Route.computeRoutes()` -> `createPolylines()`).
 * Doc reference: https://developers.google.com/maps/documentation/javascript/routes?utm_campaign=gmp_mcp_codeassist_v1_aistudio
 */
const DrivingRouteLayer: React.FC<{
  origin: { lat: number; lng: number };
  destination: SelectedDestination | null;
  lang: AppLanguage;
  onRouteComputed: (summary: ComputedRouteSummary | null) => void;
  onRouteLoading: (loading: boolean) => void;
  onRouteError: (msg: string | null) => void;
}> = ({ origin, destination, lang, onRouteComputed, onRouteLoading, onRouteError }) => {
  const map = useMap();
  const routesLib = useMapsLibrary('routes');
  const polylinesRef = useRef<google.maps.Polyline[]>([]);

  useEffect(() => {
    polylinesRef.current.forEach((p) => p.setMap(null));
    polylinesRef.current = [];

    if (!destination) {
      onRouteComputed(null);
      onRouteError(null);
      onRouteLoading(false);
      return;
    }

    if (!routesLib || !map) return;

    let cancelled = false;
    onRouteLoading(true);
    onRouteError(null);

    const request = {
      origin: { lat: origin.lat, lng: origin.lng },
      destination: { lat: destination.location.lat, lng: destination.location.lng },
      travelMode: 'DRIVING',
      fields: ['path', 'distanceMeters', 'durationMillis', 'viewport', 'legs'],
    };

    const RouteCtor = (routesLib as unknown as { Route?: { computeRoutes: (req: unknown) => Promise<{ routes?: unknown[] }> } }).Route;

    if (!RouteCtor?.computeRoutes) {
      onRouteLoading(false);
      onRouteError(
        lang === 'ar'
          ? 'خدمة المسارات غير جاهزة بعد، أعد المحاولة بعد لحظة.'
          : 'Routes library is initializing. Please try again.'
      );
      return;
    }

    RouteCtor.computeRoutes(request)
      .then((response) => {
        if (cancelled) return;
        onRouteLoading(false);

        const primaryRoute = response?.routes?.[0] as
          | {
              createPolylines?: () => google.maps.Polyline[];
              viewport?: google.maps.LatLngBounds;
              distanceMeters?: number;
              durationMillis?: number;
              legs?: Array<{
                steps?: Array<{
                  instructions?: string;
                }>;
              }>;
            }
          | undefined;

        if (!primaryRoute) {
          onRouteComputed(null);
          onRouteError(
            lang === 'ar'
              ? 'لم يتم العثور على مسار قيادة لهذه الوجهة.'
              : 'No driving route found for this destination.'
          );
          return;
        }

        const newPolylines = primaryRoute.createPolylines?.() ?? [];
        newPolylines.forEach((polyline) => {
          polyline.setOptions({
            strokeColor: '#0EA5E9',
            strokeOpacity: 0.95,
            strokeWeight: 7,
          });
          polyline.setMap(map);
        });
        polylinesRef.current = newPolylines;

        if (primaryRoute.viewport) {
          map.fitBounds(primaryRoute.viewport, {
            top: 92,
            right: 40,
            bottom: 130,
            left: 40,
          });
        }

        const firstStep = primaryRoute.legs?.[0]?.steps?.[0]?.instructions;

        onRouteComputed({
          distanceMeters: primaryRoute.distanceMeters ?? 0,
          durationMillis: primaryRoute.durationMillis ?? 0,
          firstInstruction: firstStep,
        });
      })
      .catch((err: unknown) => {
        if (cancelled) return;
        onRouteLoading(false);
        triggerQuotaBannerIfNeeded(err);
        onRouteComputed(null);
        onRouteError(
          lang === 'ar'
            ? 'تعذّر حساب المسار الآن. يمكنك بدء التوجيه مباشرة عبر خرائط جوجل.'
            : 'Unable to compute route right now. You can launch turn-by-turn directly in Google Maps.'
        );
      });

    return () => {
      cancelled = true;
      polylinesRef.current.forEach((p) => p.setMap(null));
      polylinesRef.current = [];
    };
  }, [
    routesLib,
    map,
    origin.lat,
    origin.lng,
    destination,
    lang,
    onRouteComputed,
    onRouteLoading,
    onRouteError,
  ]);

  return null;
};

/**
 * Inner map workspace inside <APIProvider> so Places (New), Routes API, TrafficLayer, and AdvancedMarker all have SDK access.
 */
const GoogleMapCockpitInner: React.FC<LiveMapPanelProps> = ({
  gps,
  gpsStatus,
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
  onRequestLiveGps,
  onReportRadar,
  onNavigateDestination,
  onShowToast,
}) => {
  const map = useMap();
  const placesLib = useMapsLibrary('places');

  const [autoFollow, setAutoFollow] = useState(true);
  const [recenterNonce, setRecenterNonce] = useState(0);
  const [trafficEnabled, setTrafficEnabled] = useState(true);
  const [mapTypeId, setMapTypeId] = useState<'roadmap' | 'hybrid'>('roadmap');

  // Places API (New) Autocomplete state + Session Token
  const [searchQuery, setSearchQuery] = useState('');
  const [suggestions, setSuggestions] = useState<google.maps.places.AutocompleteSuggestion[]>([]);
  const [searchingPlaces, setSearchingPlaces] = useState(false);
  const [searchFocused, setSearchFocused] = useState(false);
  const sessionTokenRef = useRef<google.maps.places.AutocompleteSessionToken | null>(null);

  // Active Destination, Quick POI pins & Computed Driving Route
  const [destination, setDestination] = useState<SelectedDestination | null>(null);
  const [quickPoiResults, setQuickPoiResults] = useState<QuickPoiResult[]>([]);
  const [poiLoadingLabel, setPoiLoadingLabel] = useState<string | null>(null);
  const [routeSummary, setRouteSummary] = useState<ComputedRouteSummary | null>(null);
  const [routeLoading, setRouteLoading] = useState(false);
  const [routeError, setRouteError] = useState<string | null>(null);

  const resetSession = useCallback(() => {
    sessionTokenRef.current = null;
    setSuggestions([]);
  }, []);

  // Debounced Places API (New) AutocompleteSuggestion.fetchAutocompleteSuggestions
  // Doc reference: https://developers.google.com/maps/documentation/javascript/place-autocomplete-data?utm_campaign=gmp_mcp_codeassist_v1_aistudio
  useEffect(() => {
    const trimmed = searchQuery.trim();
    if (!placesLib || trimmed.length < 2) {
      setSuggestions([]);
      setSearchingPlaces(false);
      return;
    }

    let cancelled = false;
    const timer = window.setTimeout(async () => {
      try {
        setSearchingPlaces(true);
        if (!sessionTokenRef.current) {
          sessionTokenRef.current = new placesLib.AutocompleteSessionToken();
        }

        const response = await placesLib.AutocompleteSuggestion.fetchAutocompleteSuggestions({
          input: trimmed,
          sessionToken: sessionTokenRef.current,
          origin: { lat: gps.lat, lng: gps.lng },
          locationBias: {
            center: { lat: gps.lat, lng: gps.lng },
            radius: 35000,
          },
        });

        if (!cancelled) {
          setSuggestions(response?.suggestions?.slice(0, 5) ?? []);
          setSearchingPlaces(false);
        }
      } catch (err) {
        if (!cancelled) {
          setSearchingPlaces(false);
          setSuggestions([]);
          triggerQuotaBannerIfNeeded(err);
        }
      }
    }, 260);

    return () => {
      cancelled = true;
      window.clearTimeout(timer);
    };
  }, [placesLib, searchQuery, gps.lat, gps.lng]);

  const handleSelectSuggestion = useCallback(
    async (suggestion: google.maps.places.AutocompleteSuggestion) => {
      if (!placesLib || !suggestion.placePrediction) return;
      try {
        const place = suggestion.placePrediction.toPlace();
        await place.fetchFields({
          fields: ['displayName', 'formattedAddress', 'location', 'viewport'],
        });
        const coords = extractLatLng(place.location);
        if (!coords) {
          onShowToast(
            lang === 'ar'
              ? 'لم يتم العثور على إحداثيات هذا المكان.'
              : 'Could not resolve coordinates for this place.'
          );
          resetSession();
          return;
        }
        const name = place.displayName || suggestion.placePrediction.text.text;
        const address = place.formattedAddress || '';
        setDestination({ name, address, location: coords });
        setQuickPoiResults([]);
        setAutoFollow(false);
        setSearchQuery(name);
        setSearchFocused(false);
        resetSession();
      } catch (err) {
        triggerQuotaBannerIfNeeded(err);
        resetSession();
      }
    },
    [placesLib, lang, onShowToast, resetSession]
  );

  // Quick driver POI search via Places API (New) Place.searchByText
  const handleQuickPoiSearch = useCallback(
    async (queryText: string, label: string) => {
      if (!placesLib) {
        onShowToast(
          lang === 'ar'
            ? 'جاري تحميل خرائط جوجل، أعد المحاولة بعد لحظة...'
            : 'Google Maps is still loading...'
        );
        return;
      }

      setPoiLoadingLabel(label);
      setSearchFocused(false);
      try {
        const { places } = await placesLib.Place.searchByText({
          textQuery: queryText,
          fields: ['id', 'displayName', 'formattedAddress', 'location'],
          locationBias: {
            center: { lat: gps.lat, lng: gps.lng },
            radius: 10000,
          },
          maxResultCount: 5,
        });

        setPoiLoadingLabel(null);
        const mapped: QuickPoiResult[] = (places ?? [])
          .map((p, idx) => {
            const loc = extractLatLng(p.location);
            if (!loc) return null;
            return {
              id: p.id || `poi-${idx}`,
              name: p.displayName || label,
              address: p.formattedAddress || '',
              location: loc,
            };
          })
          .filter((item): item is QuickPoiResult => item !== null);

        if (mapped.length === 0) {
          onShowToast(
            lang === 'ar'
              ? `لم يتم العثور على «${label}» بالقرب منك.`
              : `No nearby "${label}" found.`
          );
          return;
        }

        setQuickPoiResults(mapped);
        // Automatically route to the nearest matching place for 1-tap car usability
        const nearest = mapped[0];
        setDestination({
          name: nearest.name,
          address: nearest.address,
          location: nearest.location,
        });
        setAutoFollow(false);
        onShowToast(
          lang === 'ar'
            ? `أقرب ${label}: ${nearest.name}`
            : `Nearest ${label}: ${nearest.name}`
        );
      } catch (err) {
        setPoiLoadingLabel(null);
        triggerQuotaBannerIfNeeded(err);
        onShowToast(
          lang === 'ar'
            ? 'تعذّر البحث عن الأماكن القريبة حالياً.'
            : 'Unable to search nearby places right now.'
        );
      }
    },
    [placesLib, gps.lat, gps.lng, lang, onShowToast]
  );

  // Voice destination search directly inside the map bar
  const { isListening, startListening } = useVoiceSearch({
    lang,
    onTranscript: (spoken) => {
      setSearchQuery(spoken);
      setSearchFocused(true);
      onShowToast(
        lang === 'ar'
          ? `جاري البحث عن: «${spoken}»`
          : `Searching Google Maps for "${spoken}"`
      );
      // Also run immediate Place.searchByText if user spoke a complete place name so 1 voice command gets instant suggestions
      if (placesLib) {
        void placesLib.Place.searchByText({
          textQuery: spoken,
          fields: ['id', 'displayName', 'formattedAddress', 'location'],
          locationBias: {
            center: { lat: gps.lat, lng: gps.lng },
            radius: 35000,
          },
          maxResultCount: 4,
        })
          .then(({ places }) => {
            const first = places?.[0];
            const loc = extractLatLng(first?.location);
            if (first && loc) {
              setDestination({
                name: first.displayName || spoken,
                address: first.formattedAddress || '',
                location: loc,
              });
              setAutoFollow(false);
              setSearchFocused(false);
              resetSession();
            }
          })
          .catch((err) => {
            triggerQuotaBannerIfNeeded(err);
          });
      }
    },
    onError: onShowToast,
  });

  const handleSearchFormSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const q = searchQuery.trim();
    if (!q) return;

    if (suggestions.length > 0) {
      await handleSelectSuggestion(suggestions[0]);
      return;
    }

    if (placesLib) {
      await handleQuickPoiSearch(q, q);
    }
  };

  const handleLocateMe = () => {
    setAutoFollow(true);
    setRecenterNonce((n) => n + 1);
    onRequestLiveGps();
  };

  const handleClearRoute = () => {
    setDestination(null);
    setRouteSummary(null);
    setRouteError(null);
    setQuickPoiResults([]);
    setSearchQuery('');
    setAutoFollow(true);
    if (map && gps.locked) {
      map.panTo({ lat: gps.lat, lng: gps.lng });
      map.setZoom(15);
    }
  };

  const handleStartNativeNavigation = () => {
    if (destination) {
      const url = `https://www.google.com/maps/dir/?api=1&origin=${gps.lat.toFixed(5)},${gps.lng.toFixed(5)}&destination=${destination.location.lat.toFixed(5)},${destination.location.lng.toFixed(5)}&travelmode=driving`;
      onNavigateDestination(destination.name, url);
      return;
    }
    const url = `https://www.google.com/maps/@${gps.lat.toFixed(5)},${gps.lng.toFixed(5)},15z`;
    onNavigateDestination(t.cockpit.googleMaps, url);
  };

  const headingCardinal = useMemo(() => {
    const dirs =
      lang === 'ar'
        ? ['ش', 'ش.ش', 'شرق', 'ج.ش', 'ج', 'ج.غ', 'غرب', 'ش.غ']
        : ['N', 'NE', 'E', 'SE', 'S', 'SW', 'W', 'NW'];
    return dirs[Math.round(gps.heading / 45) % 8];
  }, [gps.heading, lang]);

  const formattedDistance = routeSummary
    ? routeSummary.distanceMeters >= 1000
      ? `${(routeSummary.distanceMeters / 1000).toFixed(1)} ${lang === 'ar' ? 'كم' : 'km'}`
      : `${Math.round(routeSummary.distanceMeters)} ${lang === 'ar' ? 'م' : 'm'}`
    : null;

  const formattedEta = routeSummary
    ? (() => {
        const mins = Math.max(1, Math.round(routeSummary.durationMillis / 60000));
        if (mins >= 60) {
          const hrs = Math.floor(mins / 60);
          const rem = mins % 60;
          return lang === 'ar'
            ? `${hrs} س ${rem > 0 ? `${rem} د` : ''}`
            : `${hrs}h ${rem > 0 ? `${rem}m` : ''}`;
        }
        return lang === 'ar' ? `${mins} دقيقة` : `${mins} min`;
      })()
    : null;

  return (
    <div className="relative w-full h-full">
      {/* Real Google Maps JavaScript API Map Container (explicit w-full h-full prevents CF2 collapse) */}
      <GoogleMap
        mapId="DEMO_MAP_ID"
        internalUsageAttributionIds={['gmp_mcp_codeassist_v1_aistudio']}
        defaultCenter={{ lat: gps.lat, lng: gps.lng }}
        defaultZoom={15}
        colorScheme={theme === 'dark' ? 'DARK' : 'LIGHT'}
        mapTypeId={mapTypeId}
        gestureHandling="greedy"
        disableDefaultUI
        onDragstart={() => setAutoFollow(false)}
        className="w-full h-full"
      >
        <TrafficLayerOverlay enabled={trafficEnabled} />

        <MapCameraController
          gps={gps}
          autoFollow={autoFollow}
          hasActiveRoute={Boolean(destination)}
          recenterNonce={recenterNonce}
        />

        <DrivingRouteLayer
          origin={{ lat: gps.lat, lng: gps.lng }}
          destination={destination}
          lang={lang}
          onRouteComputed={setRouteSummary}
          onRouteLoading={setRouteLoading}
          onRouteError={setRouteError}
        />

        {/* Vehicle Live GPS Marker (AdvancedMarkerElement) */}
        {gps.locked && (
          <AdvancedMarker position={{ lat: gps.lat, lng: gps.lng }} zIndex={50}>
            <div className="w-11 h-11 flex items-center justify-center relative">
              <div className="absolute inset-1 rounded-full bg-cyan-500/25 border-2 border-cyan-400/80 animate-pulse" />
              <div
                style={{ transform: `rotate(${Math.round(gps.heading)}deg)` }}
                className="w-7 h-7 flex items-center justify-center transition-transform duration-200"
              >
                <svg viewBox="0 0 24 24" width="24" height="24" fill="none">
                  <path
                    d="M12 2L20 20L12 16L4 20L12 2Z"
                    fill="#06B6D4"
                    stroke="#FFFFFF"
                    strokeWidth="2"
                    strokeLinejoin="round"
                  />
                </svg>
              </div>
            </div>
          </AdvancedMarker>
        )}

        {/* Selected Destination Pin (AdvancedMarkerElement) */}
        {destination && (
          <AdvancedMarker position={destination.location} zIndex={60}>
            <div className="flex flex-col items-center">
              <div className="px-2.5 py-1 rounded-xl bg-slate-950/90 text-white text-[11px] font-extrabold border border-cyan-400/70 shadow-lg mb-1 max-w-[170px] truncate">
                {destination.name}
              </div>
              <div className="w-9 h-9 rounded-full bg-red-600 border-[3px] border-white shadow-xl flex items-center justify-center">
                <MapPin className="w-4 h-4 text-white" />
              </div>
            </div>
          </AdvancedMarker>
        )}

        {/* Nearby Quick POI Markers */}
        {quickPoiResults.map((poi) => {
          const isCurrentDest =
            destination &&
            Math.abs(destination.location.lat - poi.location.lat) < 0.0001 &&
            Math.abs(destination.location.lng - poi.location.lng) < 0.0001;
          if (isCurrentDest) return null;
          return (
            <AdvancedMarker
              key={poi.id}
              position={poi.location}
              zIndex={40}
              onClick={() => {
                setDestination({
                  name: poi.name,
                  address: poi.address,
                  location: poi.location,
                });
                setAutoFollow(false);
              }}
            >
              <button
                type="button"
                title={poi.name}
                className="w-8 h-8 rounded-full bg-emerald-600 border-2 border-white shadow-lg flex items-center justify-center text-white cursor-pointer"
              >
                <MapPin className="w-4 h-4" />
              </button>
            </AdvancedMarker>
          );
        })}

        {/* Speed Camera / Radar Pins (AdvancedMarkerElement) */}
        {radars.map((radar) => {
          const isActive = radar.id === activeRadarId;
          return (
            <AdvancedMarker
              key={radar.id}
              position={{ lat: radar.lat, lng: radar.lng }}
              zIndex={35}
            >
              <div
                title={lang === 'ar' ? radar.labelAr : radar.labelEn}
                className={`w-8 h-8 rounded-full border-[3px] border-red-600 flex items-center justify-center shadow-md ${
                  isActive
                    ? 'bg-red-50 ring-4 ring-red-500/40 scale-110'
                    : 'bg-white'
                }`}
              >
                <span className="font-telemetry text-[11px] font-extrabold text-slate-950 leading-none">
                  {radar.speedLimitKmh}
                </span>
              </div>
            </AdvancedMarker>
          );
        })}
      </GoogleMap>

      {/* TOP BAR: Always-Visible Car Destination Search + Voice Mic + Fullscreen Toggle */}
      <div className="absolute top-3 inset-x-3 z-20 flex flex-col gap-2 pointer-events-none">
        <div className="flex items-center gap-2 pointer-events-auto">
          <form
            onSubmit={handleSearchFormSubmit}
            className="flex-1 min-w-0 liquid-glass-pill rounded-2xl px-2.5 py-1.5 flex items-center gap-2 shadow-lg"
          >
            <GoogleMapsIcon className="w-5 h-5 shrink-0" />
            <input
              type="text"
              value={searchQuery}
              onFocus={() => setSearchFocused(true)}
              onChange={(e) => {
                setSearchQuery(e.target.value);
                setSearchFocused(true);
              }}
              placeholder={
                isListening
                  ? lang === 'ar'
                    ? 'تحدث الآن باسم الوجهة...'
                    : 'Listening for destination...'
                  : lang === 'ar'
                  ? 'ابحث عن وجهة أو مكان...'
                  : 'Search destination...'
              }
              className="flex-1 min-w-0 bg-transparent text-sm font-extrabold text-slate-900 dark:text-white placeholder:text-slate-500 dark:placeholder:text-slate-400 focus:outline-none"
            />
            {searchQuery && (
              <button
                type="button"
                onClick={() => {
                  setSearchQuery('');
                  resetSession();
                }}
                aria-label="Clear search"
                className="w-8 h-8 rounded-xl bg-slate-200/80 dark:bg-white/10 text-slate-700 dark:text-slate-200 flex items-center justify-center shrink-0 cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            )}
            <button
              type="button"
              onClick={startListening}
              title={lang === 'ar' ? 'بحث صوتي عن الوجهة' : 'Voice destination search'}
              aria-label={lang === 'ar' ? 'بحث صوتي عن الوجهة' : 'Voice destination search'}
              className={`w-10 h-10 rounded-xl flex items-center justify-center shrink-0 transition-all cursor-pointer active:scale-95 ${
                isListening
                  ? 'bg-red-500 text-white animate-pulse shadow-lg shadow-red-500/40'
                  : 'bg-cyan-500/15 dark:bg-cyan-400/20 text-sky-700 dark:text-cyan-300 border border-cyan-500/35'
              }`}
            >
              {isListening ? <MicOff className="w-4 h-4" /> : <Mic className="w-4 h-4" />}
            </button>
            <button
              type="submit"
              aria-label="Search"
              className="w-10 h-10 rounded-xl bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] flex items-center justify-center shrink-0 cursor-pointer active:scale-95"
            >
              {searchingPlaces ? (
                <Loader2 className="w-4 h-4 animate-spin" />
              ) : (
                <Search className="w-4 h-4" />
              )}
            </button>
          </form>

          {/* Fullscreen / Split Toggle */}
          <button
            type="button"
            onClick={onToggleFullscreen}
            title={
              isFullscreen
                ? lang === 'ar'
                  ? 'رجوع للوضع المقسّم'
                  : 'Exit Full-Screen Map'
                : lang === 'ar'
                ? 'تكبير خرائط جوجل'
                : 'Expand Google Maps'
            }
            aria-label={isFullscreen ? 'Exit Full-Screen Map' : 'Expand Google Maps'}
            className={`h-[52px] px-3.5 rounded-2xl flex items-center gap-1.5 text-xs font-extrabold transition-all active:scale-95 cursor-pointer shrink-0 shadow-lg ${
              isFullscreen
                ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
                : 'liquid-glass-pill text-slate-900 dark:text-white'
            }`}
          >
            {isFullscreen ? (
              <>
                <Minimize2 className="w-4 h-4 shrink-0" />
                <span className="hidden sm:inline">{lang === 'ar' ? 'تصغير' : 'Split'}</span>
              </>
            ) : (
              <Maximize2 className="w-4 h-4 shrink-0" />
            )}
          </button>
        </div>

        {/* Places API (New) Live Autocomplete Suggestions Dropdown */}
        {searchFocused && suggestions.length > 0 && (
          <div className="pointer-events-auto rounded-2xl bg-white/95 dark:bg-[#0D1522]/95 backdrop-blur-xl border border-slate-300 dark:border-cyan-400/25 shadow-2xl overflow-hidden max-h-[240px] overflow-y-auto auto-scroll">
            {suggestions.map((sug, idx) => {
              const pred = sug.placePrediction;
              if (!pred) return null;
              return (
                <button
                  key={pred.placeId || idx}
                  type="button"
                  onClick={() => void handleSelectSuggestion(sug)}
                  className="w-full min-h-[54px] px-4 py-2.5 text-start flex items-center gap-3 border-b last:border-b-0 border-slate-200/80 dark:border-white/[0.08] hover:bg-sky-50 dark:hover:bg-cyan-500/15 transition-colors cursor-pointer"
                >
                  <div className="w-9 h-9 rounded-xl bg-sky-500/15 dark:bg-cyan-500/15 text-sky-600 dark:text-cyan-400 flex items-center justify-center shrink-0">
                    <MapPin className="w-4 h-4" />
                  </div>
                  <div className="min-w-0 flex-1">
                    <div className="text-sm font-extrabold text-slate-900 dark:text-white truncate">
                      {pred.mainText?.text || pred.text.text}
                    </div>
                    {pred.secondaryText?.text && (
                      <div className="text-xs font-semibold text-slate-500 dark:text-slate-400 truncate mt-0.5">
                        {pred.secondaryText.text}
                      </div>
                    )}
                  </div>
                </button>
              );
            })}
          </div>
        )}

        {/* Non-Blocking GPS Lock Prompt + Fullscreen Speed Mini-HUD */}
        <div className="flex items-center justify-between gap-2 pointer-events-none">
          <div className="pointer-events-auto flex items-center gap-2 min-w-0">
            {!gps.locked ? (
              <button
                type="button"
                onClick={handleLocateMe}
                className="min-h-[38px] px-3.5 py-1.5 rounded-full bg-amber-500/95 hover:bg-amber-400 text-slate-950 text-xs font-extrabold flex items-center gap-2 shadow-lg cursor-pointer active:scale-95"
              >
                <Crosshair className="w-4 h-4 shrink-0" />
                <span className="truncate">
                  {gpsStatus === 'denied'
                    ? lang === 'ar'
                      ? 'صلاحية الموقع مرفوضة · اضغط لتحديد موقعك'
                      : 'Location blocked · Tap to retry GPS'
                    : lang === 'ar'
                    ? 'اضغط لتحديد موقعك الفعلي (GPS)'
                    : 'Tap to lock your live GPS location'}
                </span>
              </button>
            ) : (
              isFullscreen && (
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
              )
            )}
          </div>
        </div>
      </div>

      {/* FLOATING RIGHT/LEFT MAP CONTROLS: Locate Me (GPS), Traffic, Satellite, Radar Pin */}
      <div className="absolute end-3 top-1/2 -translate-y-1/2 z-20 flex flex-col gap-2">
        <button
          type="button"
          onClick={handleLocateMe}
          title={lang === 'ar' ? 'تحديد موقعي الآن (GPS)' : 'Locate Me (GPS)'}
          aria-label={lang === 'ar' ? 'تحديد موقعي الآن (GPS)' : 'Locate Me (GPS)'}
          className={`w-11 h-11 rounded-2xl flex items-center justify-center shadow-lg transition-transform active:scale-90 cursor-pointer ${
            gps.locked && autoFollow
              ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
              : 'liquid-glass-pill text-slate-900 dark:text-cyan-300'
          }`}
        >
          {gps.locked && autoFollow ? (
            <div className="flex flex-col items-center leading-none">
              <Compass className="w-4 h-4" />
              <span className="text-[9px] font-extrabold mt-0.5">{headingCardinal}</span>
            </div>
          ) : (
            <Crosshair className="w-5 h-5" />
          )}
        </button>

        <button
          type="button"
          onClick={() => setTrafficEnabled((v) => !v)}
          title={lang === 'ar' ? 'طبقة الزحام المباشر' : 'Live Traffic Layer'}
          aria-label={lang === 'ar' ? 'طبقة الزحام المباشر' : 'Live Traffic Layer'}
          className={`w-11 h-11 rounded-2xl flex items-center justify-center shadow-lg transition-transform active:scale-90 cursor-pointer ${
            trafficEnabled
              ? 'bg-emerald-500/90 text-slate-950'
              : 'liquid-glass-pill text-slate-800 dark:text-slate-200'
          }`}
        >
          <TrafficCone className="w-5 h-5" />
        </button>

        <button
          type="button"
          onClick={() => setMapTypeId((m) => (m === 'roadmap' ? 'hybrid' : 'roadmap'))}
          title={lang === 'ar' ? 'تبديل القمر الصناعي / الخريطة' : 'Toggle Satellite / Map'}
          aria-label={lang === 'ar' ? 'تبديل القمر الصناعي / الخريطة' : 'Toggle Satellite / Map'}
          className={`w-11 h-11 rounded-2xl flex items-center justify-center shadow-lg transition-transform active:scale-90 cursor-pointer ${
            mapTypeId === 'hybrid'
              ? 'bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018]'
              : 'liquid-glass-pill text-slate-800 dark:text-slate-200'
          }`}
        >
          <Layers className="w-5 h-5" />
        </button>

        <button
          type="button"
          onClick={onReportRadar}
          title={lang === 'ar' ? 'تثبيت رادار هنا' : 'Pin radar here'}
          aria-label={lang === 'ar' ? 'تثبيت رادار هنا' : 'Pin radar here'}
          className="w-11 h-11 rounded-2xl liquid-glass-pill hover:bg-red-500/20 text-red-600 dark:text-red-400 flex items-center justify-center shadow-lg active:scale-90 cursor-pointer"
        >
          <Camera className="w-5 h-5" />
        </button>
      </div>

      {/* BOTTOM AREA: Active Route Turn-by-Turn Card OR Quick Driver POI Buttons */}
      <div className="absolute bottom-3 inset-x-3 z-20 flex flex-col gap-2">
        {destination ? (
          <div className="rounded-2xl bg-white/95 dark:bg-[#0C1422]/95 backdrop-blur-xl border border-slate-300 dark:border-cyan-400/35 shadow-2xl p-3 flex flex-col gap-2.5">
            <div className="flex items-start justify-between gap-2">
              <div className="min-w-0 flex-1">
                <div className="flex items-center gap-2">
                  <RouteIcon className="w-4 h-4 text-sky-600 dark:text-cyan-400 shrink-0" />
                  <span className="text-sm font-extrabold text-slate-900 dark:text-white truncate">
                    {destination.name}
                  </span>
                </div>
                {routeLoading ? (
                  <div className="text-xs font-bold text-sky-600 dark:text-cyan-300 flex items-center gap-1.5 mt-1">
                    <Loader2 className="w-3.5 h-3.5 animate-spin" />
                    <span>{lang === 'ar' ? 'جاري حساب أفضل مسار قيادة...' : 'Computing fastest driving route...'}</span>
                  </div>
                ) : routeSummary ? (
                  <div className="flex flex-wrap items-center gap-2 mt-1">
                    <span className="text-sm font-black text-emerald-600 dark:text-emerald-400">
                      {formattedEta}
                    </span>
                    <span className="text-xs font-bold text-slate-500 dark:text-slate-400">
                      · {formattedDistance}
                    </span>
                    {routeSummary.firstInstruction && (
                      <span className="text-xs font-semibold text-slate-600 dark:text-slate-300 truncate max-w-full">
                        · {routeSummary.firstInstruction}
                      </span>
                    )}
                  </div>
                ) : routeError ? (
                  <div className="text-xs font-semibold text-amber-600 dark:text-amber-300 mt-1">
                    {routeError}
                  </div>
                ) : null}
              </div>

              <button
                type="button"
                onClick={handleClearRoute}
                aria-label={lang === 'ar' ? 'إلغاء المسار' : 'Cancel route'}
                className="w-9 h-9 rounded-xl bg-slate-200/80 dark:bg-white/10 text-slate-700 dark:text-slate-200 flex items-center justify-center shrink-0 cursor-pointer"
              >
                <X className="w-4 h-4" />
              </button>
            </div>

            <div className="grid grid-cols-2 gap-2">
              <button
                type="button"
                onClick={handleStartNativeNavigation}
                className="min-h-[46px] px-3 rounded-xl bg-sky-600 dark:bg-cyan-500 text-white dark:text-[#041018] font-extrabold text-xs sm:text-sm flex items-center justify-center gap-2 shadow-md cursor-pointer active:scale-95"
              >
                <Navigation className="w-4 h-4 shrink-0" />
                <span className="truncate">
                  {lang === 'ar' ? 'بدء التوجيه الصوتي' : 'Start Navigation'}
                </span>
              </button>

              <button
                type="button"
                onClick={handleClearRoute}
                className="min-h-[46px] px-3 rounded-xl bg-slate-100 dark:bg-[#192335] text-slate-800 dark:text-slate-200 font-extrabold text-xs sm:text-sm flex items-center justify-center gap-2 cursor-pointer active:scale-95"
              >
                <X className="w-4 h-4 shrink-0" />
                <span>{lang === 'ar' ? 'إنهاء المسار' : 'End Route'}</span>
              </button>
            </div>
          </div>
        ) : (
          <div className="flex items-center gap-2 overflow-x-auto auto-scroll pb-0.5">
            <button
              type="button"
              onClick={() =>
                void handleQuickPoiSearch(
                  lang === 'ar' ? 'محطة بنزين' : 'gas station',
                  lang === 'ar' ? 'محطة بنزين' : 'Gas Station'
                )
              }
              className="shrink-0 min-h-[46px] px-3.5 rounded-2xl liquid-glass-pill text-xs font-extrabold text-slate-900 dark:text-white flex items-center gap-1.5 cursor-pointer active:scale-95 shadow-md"
            >
              {poiLoadingLabel === (lang === 'ar' ? 'محطة بنزين' : 'Gas Station') ? (
                <Loader2 className="w-4 h-4 animate-spin text-emerald-500" />
              ) : (
                <Fuel className="w-4 h-4 text-emerald-500 shrink-0" />
              )}
              <span>{lang === 'ar' ? 'أقرب بنزينة' : 'Nearest Fuel'}</span>
            </button>

            <button
              type="button"
              onClick={() =>
                void handleQuickPoiSearch(
                  lang === 'ar' ? 'مركز صيانة سيارات' : 'car service center',
                  lang === 'ar' ? 'صيانة سيارات' : 'Car Service'
                )
              }
              className="shrink-0 min-h-[46px] px-3.5 rounded-2xl liquid-glass-pill text-xs font-extrabold text-slate-900 dark:text-white flex items-center gap-1.5 cursor-pointer active:scale-95 shadow-md"
            >
              {poiLoadingLabel === (lang === 'ar' ? 'صيانة سيارات' : 'Car Service') ? (
                <Loader2 className="w-4 h-4 animate-spin text-cyan-400" />
              ) : (
                <Wrench className="w-4 h-4 text-sky-500 dark:text-cyan-400 shrink-0" />
              )}
              <span>{lang === 'ar' ? 'صيانة قريبة' : 'Service'}</span>
            </button>

            <button
              type="button"
              onClick={() =>
                void handleQuickPoiSearch(
                  lang === 'ar' ? 'كافيه' : 'coffee shop',
                  lang === 'ar' ? 'كافيه' : 'Coffee'
                )
              }
              className="shrink-0 min-h-[46px] px-3.5 rounded-2xl liquid-glass-pill text-xs font-extrabold text-slate-900 dark:text-white flex items-center gap-1.5 cursor-pointer active:scale-95 shadow-md"
            >
              {poiLoadingLabel === (lang === 'ar' ? 'كافيه' : 'Coffee') ? (
                <Loader2 className="w-4 h-4 animate-spin text-amber-400" />
              ) : (
                <Coffee className="w-4 h-4 text-amber-500 shrink-0" />
              )}
              <span>{lang === 'ar' ? 'كافيه' : 'Coffee'}</span>
            </button>

            <button
              type="button"
              onClick={handleStartNativeNavigation}
              className="shrink-0 ms-auto min-h-[46px] px-3.5 rounded-2xl bg-sky-600/95 dark:bg-cyan-500/95 text-white dark:text-[#041018] text-xs font-extrabold flex items-center gap-1.5 cursor-pointer active:scale-95 shadow-md"
            >
              <GoogleMapsIcon className="w-4 h-4 shrink-0" />
              <span>{lang === 'ar' ? 'تطبيق Google Maps' : 'Google Maps App'}</span>
            </button>
          </div>
        )}
      </div>
    </div>
  );
};

export const LiveMapPanel: React.FC<LiveMapPanelProps> = (props) => {
  const { lang, t } = props;

  if (!GOOGLE_MAPS_API_KEY) {
    return (
      <section
        aria-label={t.cockpit.googleMaps}
        className="relative h-full w-full rounded-[28px] overflow-hidden liquid-glass flex flex-col items-center justify-center p-6 text-center gap-3"
      >
        <GoogleMapsIcon className="w-12 h-12" />
        <div className="text-base font-extrabold text-slate-900 dark:text-white">
          {lang === 'ar' ? 'خرائط جوجل بانتظار مفتاح التفعيل' : 'Google Maps API Key Pending'}
        </div>
        <p className="text-xs font-semibold text-slate-600 dark:text-slate-300 max-w-sm leading-relaxed">
          {lang === 'ar'
            ? 'أضف مفتاح VITE_GOOGLE_MAPS_API_KEY في إعدادات البيئة لتشغيل الخريطة والبحث الصوتي وحساب المسارات.'
            : 'Configure VITE_GOOGLE_MAPS_API_KEY to enable live Google Maps, voice destination search, and driving routes.'}
        </p>
      </section>
    );
  }

  return (
    <section
      aria-label={t.cockpit.googleMaps}
      className="relative h-full w-full rounded-[28px] overflow-hidden liquid-glass flex flex-col"
    >
      <APIProvider
        apiKey={GOOGLE_MAPS_API_KEY}
        language={lang}
        region="EG"
      >
        <GoogleMapCockpitInner {...props} />
      </APIProvider>
    </section>
  );
};
