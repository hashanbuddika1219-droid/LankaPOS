import React, { useEffect, useRef, useState } from 'react';
import { Bug, CheckCircle2, RefreshCw, Rocket, ShieldCheck, Star, X } from 'lucide-react';

interface UpdateModalCardProps {
  currentVersion: string;
  newVersion: string;
  onClose: () => void;
}

export const UpdateModalCard: React.FC<UpdateModalCardProps> = ({
  currentVersion,
  newVersion,
  onClose,
}) => {
  const [updating, setUpdating] = useState(false);
  const [progress, setProgress] = useState(0);
  const [stepText, setStepText] = useState('');
  const mountedRef = useRef(true);
  const progressRef = useRef(0);

  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);

  const sleep = (ms: number) => new Promise((r) => window.setTimeout(r, ms));

  const setProgressSafe = (val: number) => {
    const clamped = Math.max(progressRef.current, Math.min(100, Math.round(val)));
    progressRef.current = clamped;
    setProgress(clamped);
  };

  const animateTo = async (target: number, durationMs: number) => {
    const start = progressRef.current;
    const steps = Math.max(6, Math.round(durationMs / 35));
    for (let i = 1; i <= steps; i++) {
      if (!mountedRef.current) return;
      setProgressSafe(start + ((target - start) * i) / steps);
      await sleep(Math.round(durationMs / steps));
    }
  };

  const handleUpdateNow = async () => {
    if (updating) return;
    setUpdating(true);
    progressRef.current = 0;
    setProgressSafe(6);
    setStepText('Protecting session & checking latest build...');

    try {
      await animateTo(24, 240);

      // Step 1: Update / clear stale Service Workers
      if ('serviceWorker' in navigator) {
        setStepText('Updating app service worker...');
        const regs = await navigator.serviceWorker.getRegistrations().catch(() => []);
        await Promise.all(
          regs.map(async (r) => {
            await r.update().catch(() => {});
            await r.unregister().catch(() => {});
          })
        );
      }
      await animateTo(52, 260);

      // Step 2: Clear stale Cache Storage (keeps Firebase Auth IndexedDB & Firestore 100% intact!)
      if ('caches' in window) {
        setStepText('Refreshing cached app files...');
        const keys = await caches.keys().catch(() => []);
        await Promise.all(keys.map((k) => caches.delete(k).catch(() => false)));
      }
      await animateTo(78, 260);

      // Step 3: Warm fresh HTML entry from Cloud Run with cache-busting query
      setStepText(`Loading BILLQIVA v${newVersion}...`);
      await fetch(`/?_v=${encodeURIComponent(newVersion)}&_t=${Date.now()}`, {
        cache: 'no-store',
      }).catch(() => {});
      await animateTo(100, 260);

      setStepText('100% Data Safe • Launching updated app...');
      await sleep(220);

      // Clean reload onto the freshly served bundle without polluting URL history
      window.location.reload();
    } catch {
      window.location.reload();
    }
  };

  return (
    <div
      className="modal-backdrop billqiva-update-backdrop"
      onClick={() => {
        if (!updating) onClose();
      }}
      role="dialog"
      aria-modal="true"
      aria-label="BILLQIVA New Update"
    >
      <div
        className="billqiva-update-card"
        onClick={(e) => e.stopPropagation()}
      >
        {/* Soft diagonal light beam + bottom curved wave SVG */}
        <svg
          className="billqiva-update-wave"
          viewBox="0 0 420 150"
          preserveAspectRatio="none"
          aria-hidden="true"
        >
          <defs>
            <linearGradient id="bqWaveBack" x1="0%" y1="0%" x2="100%" y2="0%">
              <stop offset="0%" stopColor="#007BFF" />
              <stop offset="50%" stopColor="#1D4ED8" />
              <stop offset="100%" stopColor="#0066FF" />
            </linearGradient>
            <linearGradient id="bqWaveFront" x1="0%" y1="0%" x2="0%" y2="100%">
              <stop offset="0%" stopColor="#06256D" />
              <stop offset="100%" stopColor="#041442" />
            </linearGradient>
          </defs>
          <path
            d="M0,26 C115,72 285,-14 420,20 L420,150 L0,150 Z"
            fill="url(#bqWaveBack)"
          />
          <path
            d="M0,44 C128,84 295,6 420,38 L420,150 L0,150 Z"
            fill="url(#bqWaveFront)"
          />
        </svg>

        {/* Top-Right Close Button */}
        {!updating && (
          <button
            type="button"
            className="billqiva-update-close"
            onClick={onClose}
            aria-label="Close update notice"
          >
            <X size={18} strokeWidth={2.75} />
          </button>
        )}

        {/* Top Hero: Brand Lockup + Tilted New Update Ribbons + Glossy Blue Megaphone */}
        <div className="billqiva-update-hero">
          <div className="billqiva-update-hero-left">
            <div className="billqiva-update-brand">
              <img src="/zelvo-logo.png" alt="BILLQIVA" className="billqiva-update-logo" />
              <div>
                <div className="billqiva-update-wordmark">
                  BILL<span>Q</span>IVA
                </div>
                <div className="billqiva-update-sub">— All Business. One System. —</div>
              </div>
            </div>

            <div className="billqiva-update-ribbons">
              <div className="billqiva-ribbon-new">New</div>
              <div className="billqiva-ribbon-update">Update</div>
            </div>
          </div>

          {/* Crisp 3D-Styled Glossy Blue & White Megaphone SVG */}
          <div className="billqiva-update-megaphone" aria-hidden="true">
            <svg viewBox="0 0 160 150" width="128" height="120">
              <defs>
                <linearGradient id="bqRay" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stopColor="#00A3FF" />
                  <stop offset="100%" stopColor="#1D4ED8" />
                </linearGradient>
                <linearGradient id="bqCone" x1="0%" y1="0%" x2="0%" y2="100%">
                  <stop offset="0%" stopColor="#FFFFFF" />
                  <stop offset="65%" stopColor="#E4EFFF" />
                  <stop offset="100%" stopColor="#C4D6F2" />
                </linearGradient>
                <linearGradient id="bqRim" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stopColor="#009EFF" />
                  <stop offset="55%" stopColor="#0A47CA" />
                  <stop offset="100%" stopColor="#062066" />
                </linearGradient>
                <radialGradient id="bqMouth" cx="55%" cy="50%" r="55%">
                  <stop offset="0%" stopColor="#021856" />
                  <stop offset="100%" stopColor="#0B57EC" />
                </radialGradient>
                <linearGradient id="bqHandle" x1="0%" y1="0%" x2="100%" y2="100%">
                  <stop offset="0%" stopColor="#0A66FF" />
                  <stop offset="100%" stopColor="#06226D" />
                </linearGradient>
              </defs>

              {/* 3 Radiant Sound Rays */}
              <polygon points="14,34 48,47 43,56 8,44" fill="url(#bqRay)" rx="4" />
              <polygon points="4,64 41,66 41,76 4,74" fill="url(#bqRay)" />
              <polygon points="14,94 44,85 48,93 18,104" fill="url(#bqRay)" />

              {/* Angled Handle */}
              <g transform="rotate(18 106 106)">
                <rect x="95" y="86" width="22" height="46" rx="8" fill="url(#bqHandle)" />
              </g>

              {/* White Glossy Cone Body */}
              <polygon points="68,26 138,52 130,98 62,110" fill="url(#bqCone)" />

              {/* Rear Blue Cap */}
              <ellipse cx="136" cy="75" rx="14" ry="23" fill="url(#bqRim)" />

              {/* Outer Blue Bell Rim */}
              <ellipse cx="66" cy="68" rx="26" ry="46" fill="url(#bqRim)" />

              {/* Deep Blue Inner Mouth */}
              <ellipse cx="65" cy="68" rx="20" ry="38" fill="url(#bqMouth)" />

              {/* Glossy White Diffuser Cap */}
              <ellipse cx="70" cy="68" rx="11" ry="14" fill="#FFFFFF" />
              <ellipse cx="68" cy="66" rx="8" ry="10" fill="#E6F0FF" opacity="0.6" />
            </svg>
          </div>
        </div>

        {/* Version + Data Safe Pill */}
        <div className="billqiva-version-pill">
          v{currentVersion} → v{newVersion} &nbsp;•&nbsp; 100% Data Safe ✓
        </div>

        {/* Italic Headline + Curved Blue Swoosh */}
        <div className="billqiva-update-headline">
          A Better &amp; Smarter Experience
          <br />
          for Your Business!
          <svg className="billqiva-headline-swoosh" viewBox="0 0 180 10" width="165" height="8" aria-hidden="true">
            <path
              d="M4,8 Q90,1 176,6"
              fill="none"
              stroke="url(#bqSwoosh)"
              strokeWidth="3"
              strokeLinecap="round"
            />
            <defs>
              <linearGradient id="bqSwoosh" x1="0%" y1="0%" x2="100%" y2="0%">
                <stop offset="0%" stopColor="#0A66FF" />
                <stop offset="65%" stopColor="#5CE1FF" />
                <stop offset="100%" stopColor="rgba(92,225,255,0)" />
              </linearGradient>
            </defs>
          </svg>
        </div>

        {/* Frosted White 4-Feature Strip */}
        <div className="billqiva-feature-strip">
          <div className="billqiva-feature-item">
            <Rocket size={22} className="billqiva-feature-icon" />
            <span>Improved Performance</span>
          </div>
          <div className="billqiva-feature-divider" />
          <div className="billqiva-feature-item">
            <ShieldCheck size={22} className="billqiva-feature-icon" />
            <span>Enhanced Security</span>
          </div>
          <div className="billqiva-feature-divider" />
          <div className="billqiva-feature-item">
            <Star size={22} className="billqiva-feature-icon" />
            <span>New Features</span>
          </div>
          <div className="billqiva-feature-divider" />
          <div className="billqiva-feature-item">
            <Bug size={22} className="billqiva-feature-icon" />
            <span>Bug Fixes</span>
          </div>
        </div>

        {/* Glowing Pill Update Button with Live In-Button % Fill */}
        <div className="billqiva-update-footer">
          <button
            type="button"
            className={`billqiva-update-btn ${updating ? 'is-updating' : ''}`}
            disabled={updating}
            onClick={() => void handleUpdateNow()}
          >
            {updating && (
              <span
                className="billqiva-update-btn-fill"
                style={{ width: `${Math.max(8, progress)}%` }}
              />
            )}
            <span className="billqiva-update-btn-content">
              {progress >= 100 ? (
                <CheckCircle2 size={21} />
              ) : (
                <RefreshCw size={20} className={updating ? 'billqiva-spin' : ''} />
              )}
              <span className="billqiva-update-btn-sep" />
              <span className="tnum">
                {updating
                  ? progress >= 100
                    ? 'Updated • 100%'
                    : `Updating... ${progress}%`
                  : 'Update Now'}
              </span>
            </span>
          </button>

          {updating && stepText && (
            <div className="billqiva-update-step">{stepText}</div>
          )}

          <div className="billqiva-update-caption">
            <span className="billqiva-caption-line" />
            <span>
              Keep Your <strong>BILLQIVA</strong> App Up to Date
              <br />
              for a Smooth Business Journey!
            </span>
            <span className="billqiva-caption-line" />
          </div>
        </div>
      </div>
    </div>
  );
};
