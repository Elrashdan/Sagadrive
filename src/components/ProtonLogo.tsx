import React from 'react';

interface ProtonLogoProps {
  className?: string;
}

/**
 * Circular Proton Roaring Tiger Emblem matching the official high-contrast badge:
 * Outer dark charcoal ring, crisp white concentric ring, and roaring white tiger head
 * inside a deep charcoal disk.
 */
export const ProtonLogo: React.FC<ProtonLogoProps> = ({ className = 'w-9 h-9' }) => {
  return (
    <svg
      viewBox="0 0 100 100"
      className={className}
      role="img"
      aria-label="Proton : Direct Drive Logo"
      fill="none"
    >
      <defs>
        <clipPath id="protonCrestInnerClip">
          <circle cx="50" cy="50" r="39.5" />
        </clipPath>
      </defs>

      {/* Subtle White Backing Halo so the outer charcoal ring stays crisp on dark OLED glass */}
      <circle cx="50" cy="50" r="49" fill="#FFFFFF" />

      {/* Outer Charcoal Ring */}
      <circle cx="50" cy="50" r="46.5" fill="#262D30" />

      {/* Crisp White Concentric Gap Ring */}
      <circle cx="50" cy="50" r="42" fill="#FFFFFF" />

      {/* Inner Deep Charcoal Disk */}
      <circle cx="50" cy="50" r="39.5" fill="#262D30" />

      {/* Roaring White Tiger Head Silhouette clipped cleanly to the inner circle */}
      <g clipPath="url(#protonCrestInnerClip)">
        {/* Main White Tiger Profile: Crown, Forehead, Snout, Upper Fang, Open Jaw & Mane */}
        <path
          d="M 10 35
             C 12 22 20 15 30 14
             L 33 19.5
             L 23 19.5
             C 27 16.5 34 15.8 43 17.2
             C 55 19.2 66 24.5 76 30.2
             C 80.5 32.8 83.2 35.8 82.8 39.2
             C 82.2 42.2 78.2 46.2 73.2 50.2
             C 71.8 51.2 71.2 50.4 71.6 48.2
             L 72.2 44.5
             C 66.5 41.5 56.5 43.2 51.8 49.5
             C 48.8 53.5 50.8 59.5 57.5 62.2
             C 61.2 63.6 64.5 62.6 67.2 60.2
             C 68.1 59.4 68.8 60.2 68.1 62.1
             C 64.8 70.4 58.2 77.6 50.5 81.2
             C 49.2 81.8 48.1 81.1 47.2 79.4
             C 42.2 71.2 32.8 69.2 23.5 74.2
             L 15 79
             L 7 60
             L 7 37.5 Z"
          fill="#FFFFFF"
        />

        {/* Upper-Left Dark Mane Crown Notch & Sweeping Brow Arc */}
        <path
          d="M 17.5 18.8 L 32.5 19.2 L 38.2 22.8 L 22.8 31.8 L 21.6 30.6 L 34.4 22.4 L 27.6 19.6 L 16.8 19.8 Z"
          fill="#262D30"
        />

        {/* Fierce Narrowed Tiger Eye Slit */}
        <path
          d="M 45.2 27.5 C 52.8 25.4 60.8 27.2 66.5 31.5 C 59.8 30.2 52.5 29.6 45.8 29.4 Z"
          fill="#262D30"
        />

        {/* Iconic Left Horizontal Dark Bar & Sharp Downward Mane Spike Cutouts */}
        <path
          d="M 8 34.2
             L 35.8 35.2
             C 31.6 42.8 30.2 50.2 31.6 56.8
             L 33.8 54.4
             C 33.4 60.2 37.2 65.4 45.2 68.6
             C 38.2 68.4 33.2 65.4 29.8 60.2
             L 26.8 63.6
             C 24.4 56.4 25.2 47.4 29.6 39.2
             L 8 38.8 Z"
          fill="#262D30"
        />

        {/* Lower Chin / Neck Dark Arch */}
        <path
          d="M 21 82 C 23 73.5 31 69.5 40.5 72.5 C 46 74.2 49.5 78.5 52 84 L 20 84 Z"
          fill="#262D30"
        />
      </g>
    </svg>
  );
};

export const ProtonWordmark: React.FC<{ className?: string }> = ({ className = '' }) => (
  <span
    dir="ltr"
    className={`font-telemetry font-black tracking-[0.14em] text-slate-900 dark:text-white select-none whitespace-nowrap ${className}`}
  >
    PROTON <span className="text-sky-600 dark:text-cyan-400 font-bold tracking-normal">: Direct Drive</span>
  </span>
);
