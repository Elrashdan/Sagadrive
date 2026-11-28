import React from 'react';

interface IconProps {
  className?: string;
}

export const GoogleMapsIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="Google Maps">
    <path fill="#1A73E8" d="M24 4C15.7 4 9 10.7 9 19c0 3.7 1.3 7.1 3.5 9.7L24 14.5V4z" />
    <path fill="#EA4335" d="M24 4v10.5l7.2 7.2C33.4 19.6 35 16.5 35 13c0-5-4.9-9-11-9z" />
    <path fill="#FBBC04" d="M12.5 28.7L24 44l5.2-6.9-11.1-11.1-5.6 2.7z" />
    <path fill="#34A853" d="M24 44l11.5-15.3c2.2-2.6 3.5-6 3.5-9.7 0-3.3-1-6.3-2.8-8.8L24 22.5V44z" />
    <circle cx="24" cy="18.5" r="5.5" fill="#FFFFFF" />
  </svg>
);

export const WazeIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="Waze">
    <rect width="48" height="48" rx="12" fill="#33CCFF" />
    <path
      d="M25.5 11C17.5 11 11.5 16.5 11.5 24c0 2.5.4 4.3-2.2 5.2-.9.3-1 1.5-.1 2 2.4 1.3 5.2 2.3 8.8 2.3h8.5c7.5 0 13-5.2 13-11.8C39.5 15.6 33.4 11 25.5 11z"
      fill="#FFFFFF"
      stroke="#1E293B"
      strokeWidth="2.2"
    />
    <circle cx="22" cy="21" r="2" fill="#1E293B" />
    <circle cx="30" cy="21" r="2" fill="#1E293B" />
    <path d="M21 26.5c1.8 2 6.2 2 8 0" stroke="#1E293B" strokeWidth="2.2" strokeLinecap="round" fill="none" />
    <circle cx="18.5" cy="35.5" r="3.2" fill="#1E293B" />
    <circle cx="30.5" cy="35.5" r="3.2" fill="#1E293B" />
  </svg>
);

export const SpotifyIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="Spotify">
    <circle cx="24" cy="24" r="22" fill="#1DB954" />
    <path
      d="M14.5 18.8c6.2-1.8 14.3-1.4 19.8 1.6"
      stroke="#0B0F17"
      strokeWidth="3.3"
      strokeLinecap="round"
      fill="none"
    />
    <path
      d="M16.2 24.8c5.1-1.4 11.8-1 16.3 1.4"
      stroke="#0B0F17"
      strokeWidth="2.8"
      strokeLinecap="round"
      fill="none"
    />
    <path
      d="M17.8 30.5c4.1-1.1 9.4-.8 13.1 1.1"
      stroke="#0B0F17"
      strokeWidth="2.4"
      strokeLinecap="round"
      fill="none"
    />
  </svg>
);

export const YouTubeIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="YouTube">
    <rect x="4" y="10" width="40" height="28" rx="9" fill="#FF0000" />
    <polygon points="20,17.5 32,24 20,30.5" fill="#FFFFFF" />
  </svg>
);

export const YouTubeMusicIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="YouTube Music">
    <circle cx="24" cy="24" r="22" fill="#FF0033" />
    <circle cx="24" cy="24" r="13.5" stroke="#FFFFFF" strokeWidth="2.4" fill="none" />
    <polygon points="20.5,18 30.5,24 20.5,30" fill="#FFFFFF" />
  </svg>
);

export const WhatsAppIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="WhatsApp">
    <path
      fill="#25D366"
      d="M24 4C13 4 4 12.8 4 23.7c0 3.7 1 7.2 2.9 10.2L4 44l10.4-2.7c2.9 1.6 6.2 2.4 9.6 2.4 11 0 20-8.8 20-19.7S35 4 24 4z"
    />
    <path
      fill="#FFFFFF"
      d="M33.2 28.9c-.4-.2-2.6-1.3-3-1.4-.4-.2-.7-.2-1 .2-.3.4-1.2 1.4-1.4 1.7-.3.3-.5.3-1 .1-.4-.2-1.9-.7-3.6-2.2-1.3-1.2-2.2-2.6-2.5-3.1-.3-.4 0-.7.2-.9.2-.2.4-.5.6-.8.2-.3.3-.4.4-.7.1-.3.1-.6 0-.8-.1-.2-1-2.4-1.4-3.3-.4-.9-.7-.7-1-.8h-.9c-.3 0-.8.1-1.2.6-.4.4-1.6 1.6-1.6 3.8s1.6 4.4 1.9 4.7c.2.3 3.2 5 7.8 6.9 1.1.5 1.9.7 2.6.9 1.1.3 2.1.3 2.9.2.9-.1 2.6-1.1 3-2.1.4-1 .4-1.9.3-2.1-.1-.2-.4-.3-.9-.5z"
    />
  </svg>
);

export const AndroidAutoIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="Android Auto">
    <circle cx="24" cy="24" r="22" fill="#0F172A" />
    <path d="M24 9L38 35.5L24 29.5L10 35.5L24 9Z" fill="#4285F4" />
    <path d="M24 9L38 35.5L24 29.5V9Z" fill="#1A73E8" />
    <path d="M24 29.5L38 35.5L24 38.5L10 35.5L24 29.5Z" fill="#34A853" />
  </svg>
);

export const GooglePlayStoreIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="Google Play Store">
    <rect width="48" height="48" rx="12" fill="#FFFFFF" />
    {/* Blue Left Triangle */}
    <path
      d="M12.2 8.7C11.4 9.2 11 10.1 11 11.3v25.4c0 1.2.4 2.1 1.2 2.6l.2.1L27 24.8v-.6L12.4 8.6l-.2.1z"
      fill="#00D2FF"
    />
    {/* Yellow Right Tip */}
    <path
      d="M31.9 29.7L27 24.8v-.6l4.9-4.9.1.1 5.8 3.3c1.6.9 1.6 2.5 0 3.4l-5.8 3.3-.1.3z"
      fill="#FFBC00"
    />
    {/* Red Bottom Wedge */}
    <path
      d="M32 29.6L27 24.5 12.2 39.3c.6.6 1.6.7 2.8 0l17-9.7z"
      fill="#FF3A44"
    />
    {/* Green Top Wedge */}
    <path
      d="M32 19.4l-17-9.7c-1.2-.7-2.2-.6-2.8 0L27 24.5l5-5.1z"
      fill="#00E676"
    />
  </svg>
);

export const ChromeIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="Browser">
    <circle cx="24" cy="24" r="21" fill="#FFFFFF" />
    <path fill="#EA4335" d="M24 3c8.5 0 15.8 5 19.1 12.2H24c-4.9 0-8.8 3.9-8.8 8.8 0 1.4.3 2.7.9 3.9L6.4 13.6C10.2 7.2 16.6 3 24 3z" />
    <path fill="#FBBC04" d="M43.1 15.2c1.2 2.7 1.9 5.7 1.9 8.8 0 11.6-9.4 21-21 21l8.6-14.9c1.4-1.6 2.2-3.7 2.2-6.1 0-4.9-3.9-8.8-8.8-8.8h17.1z" />
    <path fill="#34A853" d="M24 45C12.4 45 3 35.6 3 24c0-3.8 1-7.4 2.8-10.5L15.4 28c1.5 2.9 4.6 4.8 8.6 4.8 1.2 0 2.4-.2 3.4-.7L24 45z" />
    <circle cx="24" cy="24" r="8.5" fill="#FFFFFF" />
    <circle cx="24" cy="24" r="6.8" fill="#1A73E8" />
  </svg>
);

export const PhoneAppIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="Phone">
    <rect width="48" height="48" rx="13" fill="#34C759" />
    <path
      fill="#FFFFFF"
      d="M34.3 29.8c-1.8-.9-3.6-1.9-5.4-1.4-.9.3-1.5 1.1-2.2 1.7-.4.4-.9.4-1.4.2-3.4-1.4-6.2-4.2-7.6-7.6-.2-.5-.2-1 .2-1.4.6-.7 1.4-1.3 1.7-2.2.5-1.8-.5-3.6-1.4-5.4-.7-1.3-1.9-2.2-3.4-1.7-2.2.7-4 2.9-4 5.3 0 9.8 8 17.8 17.8 17.8 2.4 0 4.6-1.8 5.3-4 .5-1.5-.4-2.7-1.6-3.3z"
    />
  </svg>
);

export const Obd2AppIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="OBD2">
    <rect width="48" height="48" rx="13" fill="#0EA5E9" />
    <path
      d="M11 16h26l-2.6 15.5c-.4 2.1-2.2 3.5-4.3 3.5H17.9c-2.1 0-3.9-1.4-4.3-3.5L11 16z"
      fill="#0F172A"
      stroke="#E0F2FE"
      strokeWidth="2.2"
    />
    <rect x="16" y="21" width="3" height="3" rx="0.8" fill="#38BDF8" />
    <rect x="22.5" y="21" width="3" height="3" rx="0.8" fill="#38BDF8" />
    <rect x="29" y="21" width="3" height="3" rx="0.8" fill="#38BDF8" />
    <rect x="18" y="27" width="12" height="2.6" rx="1.2" fill="#22D3EE" />
  </svg>
);

export const FmRadioIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="FM Radio">
    <rect width="48" height="48" rx="13" fill="#F59E0B" />
    <rect x="10" y="18" width="28" height="19" rx="4.5" fill="#1E293B" />
    <line x1="15" y1="18" x2="31" y2="11" stroke="#1E293B" strokeWidth="2.6" strokeLinecap="round" />
    <circle cx="18.5" cy="27.5" r="4.5" fill="#FBBF24" />
    <line x1="27" y1="24.5" x2="33.5" y2="24.5" stroke="#F8FAFC" strokeWidth="2.2" strokeLinecap="round" />
    <line x1="27" y1="29.5" x2="33.5" y2="29.5" stroke="#94A3B8" strokeWidth="2.2" strokeLinecap="round" />
  </svg>
);

export const SettingsAppIcon: React.FC<IconProps> = ({ className = 'w-7 h-7' }) => (
  <svg viewBox="0 0 48 48" className={className} role="img" aria-label="Settings">
    <rect width="48" height="48" rx="13" fill="#64748B" />
    <circle cx="24" cy="24" r="11.5" stroke="#F8FAFC" strokeWidth="4.2" strokeDasharray="5.2 3.8" fill="none" />
    <circle cx="24" cy="24" r="6" fill="#0F172A" stroke="#E2E8F0" strokeWidth="2.4" />
  </svg>
);
