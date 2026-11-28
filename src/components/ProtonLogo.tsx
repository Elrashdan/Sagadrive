import React from 'react';

interface ProtonLogoProps {
  className?: string;
}

/**
 * Official 2019–2025 Proton circular metallic emblem:
 * Uncaged chrome ring with roaring silver Malayan tiger head facing right.
 */
export const ProtonLogo: React.FC<ProtonLogoProps> = ({ className = 'w-9 h-9' }) => {
  return (
    <svg
      viewBox="0 0 100 100"
      className={className}
      role="img"
      aria-label="Proton Logo"
      fill="none"
    >
      <defs>
        {/* Brushed 3D Chrome Ring Gradient */}
        <linearGradient id="protonRingOuter" x1="14" y1="8" x2="86" y2="92" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#FFFFFF" />
          <stop offset="22%" stopColor="#D8DEE6" />
          <stop offset="50%" stopColor="#7C8592" />
          <stop offset="78%" stopColor="#E6ECF3" />
          <stop offset="100%" stopColor="#5C6470" />
        </linearGradient>

        <linearGradient id="protonRingInner" x1="82" y1="14" x2="18" y2="86" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#646D7A" />
          <stop offset="35%" stopColor="#F8FAFC" />
          <stop offset="68%" stopColor="#94A0AE" />
          <stop offset="100%" stopColor="#3B424D" />
        </linearGradient>

        {/* Roaring Tiger Silver Sculpted Metallic Shading */}
        <linearGradient id="protonTigerSilver" x1="18" y1="18" x2="76" y2="82" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#B8C2CE" />
          <stop offset="24%" stopColor="#FFFFFF" />
          <stop offset="48%" stopColor="#EEF2F7" />
          <stop offset="72%" stopColor="#B4BECA" />
          <stop offset="100%" stopColor="#66707E" />
        </linearGradient>

        {/* Bright Specular Cheek & Snout Highlight */}
        <linearGradient id="protonTigerHighlight" x1="30" y1="22" x2="74" y2="56" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#FFFFFF" stopOpacity="0.95" />
          <stop offset="55%" stopColor="#E2E8F0" stopOpacity="0.5" />
          <stop offset="100%" stopColor="#94A3B8" stopOpacity="0" />
        </linearGradient>

        {/* Metallic Shadow Contour */}
        <linearGradient id="protonTigerShade" x1="20" y1="50" x2="66" y2="84" gradientUnits="userSpaceOnUse">
          <stop offset="0%" stopColor="#333B46" stopOpacity="0.55" />
          <stop offset="100%" stopColor="#1E242C" stopOpacity="0.1" />
        </linearGradient>

        {/* Clip inside the chrome ring cavity */}
        <clipPath id="protonInnerClip">
          <circle cx="50" cy="50" r="41.2" />
        </clipPath>
      </defs>

      {/* Deep Obsidian Inner Backing */}
      <circle cx="50" cy="50" r="45.5" fill="#050608" />

      {/* Roaring Malayan Tiger Head (clipped cleanly to the inner circle) */}
      <g clipPath="url(#protonInnerClip)">
        {/* Back Mane Segment (upper-left arc touching ring) */}
        <path
          d="M 8 36 C 12 24 20 17 29 15 L 36 22 C 29 25 22 30 17 36 Z"
          fill="url(#protonTigerSilver)"
          opacity="0.88"
        />

        {/* Main Roaring Tiger Head, Brow, Snout, Upper Fang, Lower Jaw & Mane */}
        <path
          d="M 27 16.5
             C 38 14.8 53 17.5 67 24.5
             C 73 27.5 78.5 31 80.5 34.8
             C 81.2 36.4 80.5 38.2 78.8 40.5
             L 72.8 46.8
             C 71.7 47.9 70.8 47.2 71.1 45.4
             L 71.8 41.2
             C 66.2 38.8 57.5 40.5 52.2 46.8
             C 48.5 51.2 50.2 57.2 56.5 60.4
             C 60.2 62.2 63.6 61.5 66.2 59.5
             C 67.1 58.8 67.6 59.6 67.1 61.1
             C 64.6 68.5 59.2 74.8 52.8 78.8
             C 51.6 79.5 50.6 79.1 49.5 77.7
             C 44.5 71.5 36.2 69.2 26.8 73.2
             L 17 77
             L 7 60
             L 7 39.5
             L 33 39.2
             C 35.5 39.2 36.5 37.5 34.5 36.2
             L 14 35.8
             C 18.5 29.8 25.5 25.2 36.2 23.2
             C 33.8 20.6 30.8 18.6 27 16.5 Z"
          fill="url(#protonTigerSilver)"
        />

        {/* Sculpted Specular Highlight along Crown, Nose Bridge & Upper Cheek */}
        <path
          d="M 32 19
             C 44 18.5 57 22 72 29.5
             C 76 31.6 78.5 34 78.8 36.2
             C 71.5 34.2 62 33.2 50.5 34.5
             C 41 35.5 34 40 31.5 47.5
             C 29 55 32.5 62.5 41 67
             C 37 60 36.5 51.5 41.5 44.5
             C 46.5 37.5 56 35 68 36.2
             C 61 32 51 28 38 25.5 Z"
          fill="url(#protonTigerHighlight)"
        />

        {/* Lower Jaw & Neck Bevel Depth Shading */}
        <path
          d="M 16 66 C 27 61 38 62 49 71 C 54 75 59 71 65 61 C 61 69 56 75 51.5 78.2 C 45 71.2 36 69.2 26 73.2 Z"
          fill="url(#protonTigerShade)"
        />

        {/* Iconic Fierce Narrowed Tiger Eye Slit */}
        <path
          d="M 43.5 28.2 C 50.5 26.6 58.2 27.6 64.5 31.4 C 58.2 30.6 51.2 30.2 44.8 30.2 Z"
          fill="#050608"
        />

        {/* Forehead / Brow Sculpt Line */}
        <path
          d="M 36.5 24.4 C 45.5 22.8 55.8 24.2 65.5 28.4"
          stroke="#47515E"
          strokeWidth="1.2"
          strokeLinecap="round"
        />

        {/* Upper Lip / Snarl Crease Shadow */}
        <path
          d="M 45.5 43.2 C 52 37.4 62.5 35.6 71.5 37.8 C 63 37.6 54 39.8 47.5 45.2 Z"
          fill="#050608"
          opacity="0.82"
        />

        {/* Iconic Left Mane Negative-Space Cutouts (2 sharp roaring tufts) */}
        <path
          d="M 8 36.2 L 34.5 36.5 L 31.5 39.6 L 8 39.8 Z"
          fill="#050608"
        />
        <path
          d="M 27.5 43.5
             C 24.5 47.5 23.8 52.8 25.2 58.2
             L 29.2 53.2
             C 29.2 58.8 32.5 63.8 40.2 66.8
             C 34.5 66.2 29.8 63.6 27.2 59.5
             L 23.2 64.2
             C 20.8 57.5 21.8 49.5 27.5 43.5 Z"
          fill="#050608"
        />
        <path
          d="M 34.8 48.2
             C 32.2 52.4 33.4 58.4 38.8 63.4
             L 42.2 65.8
             C 35.5 63.8 30.6 58.2 31.2 51.8 Z"
          fill="#050608"
        />
      </g>

      {/* Outer Metallic Chrome Ring (thick 3D automotive bezel) */}
      <circle
        cx="50"
        cy="50"
        r="44.2"
        stroke="url(#protonRingOuter)"
        strokeWidth="6.4"
      />

      {/* Inner Precision Bevel Highlight */}
      <circle
        cx="50"
        cy="50"
        r="41.2"
        stroke="url(#protonRingInner)"
        strokeWidth="1.5"
      />

      {/* Crisp Outer Rim Edge */}
      <circle
        cx="50"
        cy="50"
        r="47.4"
        stroke="rgba(255,255,255,0.45)"
        strokeWidth="0.9"
      />
    </svg>
  );
};

export const ProtonWordmark: React.FC<{ className?: string }> = ({ className = '' }) => (
  <span
    dir="ltr"
    className={`font-telemetry font-black tracking-[0.28em] uppercase bg-gradient-to-b from-slate-900 via-slate-600 to-slate-800 dark:from-white dark:via-slate-200 dark:to-slate-500 bg-clip-text text-transparent drop-shadow-[0_1px_2px_rgba(0,0,0,0.35)] select-none ${className}`}
  >
    PROTON
  </span>
);
