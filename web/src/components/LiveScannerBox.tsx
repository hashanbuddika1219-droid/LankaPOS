import React, { useEffect, useRef, useState } from 'react';
import {
  Camera,
  CameraOff,
  CheckCircle2,
  AlertCircle,
  Flashlight,
  FlashlightOff,
  LayoutGrid,
  Volume2,
  VolumeX,
} from 'lucide-react';
import { BrowserMultiFormatReader } from '@zxing/browser';

export interface WebScanFeedback {
  barcode: string;
  title: string;
  subtitle?: string;
  found: boolean;
  timestampMs: number;
}

interface Props {
  isPaused: boolean;
  feedback: WebScanFeedback | null;
  onDetected: (code: string) => void;
  onOpenCatalog?: () => void;
  showCatalogToggle?: boolean;
}

const SCAN_COOLDOWN_MS = 2000;

let sharedAudioCtx: AudioContext | null = null;

function getUnlockedAudioCtx(): AudioContext | null {
  try {
    const Ctx =
      window.AudioContext ||
      (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    if (!Ctx) return null;
    if (!sharedAudioCtx) {
      sharedAudioCtx = new Ctx();
    }
    if (sharedAudioCtx.state === 'suspended') {
      sharedAudioCtx.resume().catch(() => {});
    }
    return sharedAudioCtx;
  } catch {
    return null;
  }
}

/**
 * Crisp loud supermarket laser-scanner "Tick-Beep" (sharp click + 2550Hz clean tone).
 * Unlocked on first tap so iPhone Safari & Android Chrome play immediately with zero delay.
 */
function playScannerTickBeep() {
  const ctx = getUnlockedAudioCtx();
  if (!ctx) return;
  try {
    const now = ctx.currentTime;

    // Sharp attack tick transient
    const clickOsc = ctx.createOscillator();
    const clickGain = ctx.createGain();
    clickOsc.type = 'triangle';
    clickOsc.frequency.setValueAtTime(3600, now);
    clickOsc.frequency.exponentialRampToValueAtTime(1800, now + 0.018);
    clickGain.gain.setValueAtTime(0.24, now);
    clickGain.gain.exponentialRampToValueAtTime(0.001, now + 0.02);
    clickOsc.connect(clickGain);
    clickGain.connect(ctx.destination);
    clickOsc.start(now);
    clickOsc.stop(now + 0.022);

    // Main crisp supermarket beep tone
    const beepOsc = ctx.createOscillator();
    const beepGain = ctx.createGain();
    beepOsc.type = 'sine';
    beepOsc.frequency.setValueAtTime(2550, now);
    beepGain.gain.setValueAtTime(0.001, now);
    beepGain.gain.linearRampToValueAtTime(0.28, now + 0.005);
    beepGain.gain.setValueAtTime(0.28, now + 0.048);
    beepGain.gain.exponentialRampToValueAtTime(0.001, now + 0.072);
    beepOsc.connect(beepGain);
    beepGain.connect(ctx.destination);
    beepOsc.start(now);
    beepOsc.stop(now + 0.075);
  } catch {
    // optional audio
  }
}

export const LiveScannerBox: React.FC<Props> = ({
  isPaused,
  feedback,
  onDetected,
  onOpenCatalog,
  showCatalogToggle = true,
}) => {
  const videoRef = useRef<HTMLVideoElement | null>(null);
  const streamRef = useRef<MediaStream | null>(null);
  const onDetectedRef = useRef(onDetected);
  onDetectedRef.current = onDetected;

  const isPausedRef = useRef(isPaused);
  isPausedRef.current = isPaused;

  const soundOnRef = useRef(true);
  const nextScanAllowedAtRef = useRef(0);

  const [cameraActive, setCameraActive] = useState(true);
  const [status, setStatus] = useState<'starting' | 'ready' | 'error' | 'off'>('starting');
  const [errorMsg, setErrorMsg] = useState('');
  const [torchSupported, setTorchSupported] = useState(false);
  const [torchOn, setTorchOn] = useState(false);
  const [soundOn, setSoundOn] = useState(true);
  const [showFeedback, setShowFeedback] = useState(false);
  const [cooldownEndsAt, setCooldownEndsAt] = useState(0);
  const [cooldownRemMs, setCooldownRemMs] = useState(0);

  soundOnRef.current = soundOn;

  // Unlock iOS Safari Web Audio on first user touch anywhere
  useEffect(() => {
    const unlock = () => {
      getUnlockedAudioCtx();
    };
    window.addEventListener('pointerdown', unlock, { once: true, passive: true });
    return () => window.removeEventListener('pointerdown', unlock);
  }, []);

  // Smooth 2.0-second cooldown countdown bar
  useEffect(() => {
    if (cooldownEndsAt <= 0) {
      setCooldownRemMs(0);
      return;
    }
    const tick = () => {
      const rem = Math.max(0, cooldownEndsAt - Date.now());
      setCooldownRemMs(rem);
      if (rem <= 0) clearInterval(iv);
    };
    tick();
    const iv = setInterval(tick, 50);
    return () => clearInterval(iv);
  }, [cooldownEndsAt]);

  useEffect(() => {
    if (!feedback) {
      setShowFeedback(false);
      return;
    }
    setShowFeedback(true);
    const t = setTimeout(() => setShowFeedback(false), 3200);
    return () => clearTimeout(t);
  }, [feedback?.timestampMs]);

  useEffect(() => {
    if (!cameraActive) {
      setStatus('off');
      return;
    }

    let cancelled = false;
    let rafId = 0;
    let zxingControls: { stop: () => void } | null = null;

    const triggerCode = (raw: string) => {
      const code = raw.trim();
      if (!code || cancelled || isPausedRef.current) return;
      const now = Date.now();
      // Instant scan on first detection, then strict 2.0-second lock preventing double/triple scans!
      if (now < nextScanAllowedAtRef.current) return;
      const lockUntil = now + SCAN_COOLDOWN_MS;
      nextScanAllowedAtRef.current = lockUntil;
      setCooldownEndsAt(lockUntil);

      if (soundOnRef.current) playScannerTickBeep();
      if (navigator.vibrate) {
        try {
          navigator.vibrate(40);
        } catch {
          // ignore
        }
      }
      onDetectedRef.current(code);
    };

    const start = async () => {
      setStatus('starting');
      setErrorMsg('');

      if (!navigator.mediaDevices?.getUserMedia) {
        setStatus('error');
        setErrorMsg('Camera not available in this browser — use USB scanner or Catalog.');
        return;
      }

      try {
        const stream = await navigator.mediaDevices.getUserMedia({
          video: {
            facingMode: { ideal: 'environment' },
            width: { ideal: 1280 },
            height: { ideal: 720 },
          },
          audio: false,
        });
        if (cancelled) {
          stream.getTracks().forEach((t) => t.stop());
          return;
        }
        streamRef.current = stream;

        const videoTrack = stream.getVideoTracks()[0];
        if (videoTrack && typeof videoTrack.getCapabilities === 'function') {
          const caps = videoTrack.getCapabilities() as { torch?: boolean };
          setTorchSupported(Boolean(caps?.torch));
        }

        const video = videoRef.current;
        if (!video) return;
        video.srcObject = stream;
        await video.play();
        if (cancelled) return;
        setStatus('ready');

        const NativeDetector = (window as unknown as {
          BarcodeDetector?: new (opts?: { formats?: string[] }) => {
            detect: (el: HTMLVideoElement) => Promise<{ rawValue?: string }[]>;
          };
        }).BarcodeDetector;

        if (NativeDetector) {
          const detector = new NativeDetector({
            formats: [
              'ean_13',
              'ean_8',
              'upc_a',
              'upc_e',
              'code_128',
              'code_39',
              'code_93',
              'itf',
              'codabar',
              'qr_code',
              'data_matrix',
            ],
          });
          const loop = async () => {
            if (cancelled) return;
            try {
              if (
                !isPausedRef.current &&
                Date.now() >= nextScanAllowedAtRef.current &&
                video.readyState >= 2
              ) {
                const hits = await detector.detect(video);
                if (hits.length > 0 && hits[0]?.rawValue) {
                  triggerCode(hits[0].rawValue);
                }
              }
            } catch {
              // skip frame
            }
            if (!cancelled) {
              rafId = requestAnimationFrame(() => {
                setTimeout(loop, 110);
              });
            }
          };
          loop();
        } else {
          const reader = new BrowserMultiFormatReader(undefined, {
            delayBetweenScanAttempts: 180,
          });
          zxingControls = await reader.decodeFromStream(stream, video, (result) => {
            if (result && !cancelled && !isPausedRef.current) {
              triggerCode(result.getText());
            }
          });
        }
      } catch (err: unknown) {
        if (cancelled) return;
        setStatus('error');
        const msg = err instanceof Error ? err.message : 'Camera permission required';
        setErrorMsg(
          msg.toLowerCase().includes('denied') || msg.toLowerCase().includes('permission')
            ? 'Tap "Start Camera" & allow camera permission to scan barcodes.'
            : 'Camera busy or unavailable. Tap retry or use Catalog.'
        );
      }
    };

    start();

    return () => {
      cancelled = true;
      if (rafId) cancelAnimationFrame(rafId);
      try {
        zxingControls?.stop();
      } catch {
        // ignore
      }
      if (streamRef.current) {
        streamRef.current.getTracks().forEach((t) => t.stop());
        streamRef.current = null;
      }
      setTorchOn(false);
      setTorchSupported(false);
    };
  }, [cameraActive]);

  const toggleTorch = async () => {
    const track = streamRef.current?.getVideoTracks()[0];
    if (!track) return;
    const next = !torchOn;
    try {
      await track.applyConstraints({
        advanced: [{ torch: next } as MediaTrackConstraintSet],
      });
      setTorchOn(next);
    } catch {
      // ignore if unsupported
    }
  };

  const isCoolingDown = cooldownRemMs > 0;
  const cooldownPct = Math.max(0, Math.min(100, (cooldownRemMs / SCAN_COOLDOWN_MS) * 100));
  const secStr = isCoolingDown ? `${(Math.ceil(cooldownRemMs / 100) / 10).toFixed(1)}s` : '';

  return (
    <div className="scanner-box" onClick={() => getUnlockedAudioCtx()}>
      <video
        ref={videoRef}
        className="scanner-video"
        playsInline
        muted
        autoPlay
        style={{ opacity: status === 'ready' ? 1 : 0.25 }}
      />

      {/* Corner Reticle + 2.0s Cooldown Progress Bar */}
      {status === 'ready' && (
        <div
          className={`scanner-reticle ${isCoolingDown ? (feedback?.found === false ? 'err' : 'matched') : ''}`}
        >
          <span className="rc tl" />
          <span className="rc tr" />
          <span className="rc bl" />
          <span className="rc br" />
          {isCoolingDown && (
            <div className="scanner-cooldown-track">
              <div className="scanner-cooldown-fill" style={{ width: `${cooldownPct}%` }} />
            </div>
          )}
        </div>
      )}

      {/* Top Controls */}
      <div className="scanner-top-bar">
        {showCatalogToggle && onOpenCatalog ? (
          <button className="scanner-pill-btn" onClick={onOpenCatalog}>
            <LayoutGrid size={14} /> Catalog
          </button>
        ) : (
          <span className="scanner-pill-btn" style={{ pointerEvents: 'none' }}>
            <Camera size={14} /> Live Scanner
          </span>
        )}
        <div className="row" style={{ gap: 7 }}>
          <button
            className="scanner-icon-btn"
            onClick={() => {
              getUnlockedAudioCtx();
              setSoundOn((v) => !v);
            }}
            title={soundOn ? 'Mute Scan Sound' : 'Unmute Scan Sound'}
            style={{ color: soundOn ? '#4ade80' : 'rgba(255,255,255,0.6)' }}
          >
            {soundOn ? <Volume2 size={17} /> : <VolumeX size={17} />}
          </button>
          {torchSupported && status === 'ready' && (
            <button
              className="scanner-icon-btn"
              onClick={toggleTorch}
              title="Flash"
              style={{ color: torchOn ? '#facc15' : '#fff' }}
            >
              {torchOn ? <Flashlight size={17} /> : <FlashlightOff size={17} />}
            </button>
          )}
          <button
            className="scanner-icon-btn"
            onClick={() => setCameraActive((v) => !v)}
            title={cameraActive ? 'Pause Camera' : 'Start Camera'}
          >
            {cameraActive ? <CameraOff size={17} /> : <Camera size={17} />}
          </button>
        </div>
      </div>

      {/* Center Message if starting / off / error */}
      {status !== 'ready' && (
        <div className="scanner-center-msg">
          <div style={{ fontSize: 13, fontWeight: 700, color: '#fff', textAlign: 'center' }}>
            {status === 'starting'
              ? 'Starting camera scanner...'
              : status === 'off'
                ? 'Camera scanner paused'
                : errorMsg}
          </div>
          {(status === 'off' || status === 'error') && (
            <button
              className="btn btn-primary btn-sm"
              style={{ borderRadius: 999 }}
              onClick={() => {
                getUnlockedAudioCtx();
                setCameraActive(false);
                setTimeout(() => setCameraActive(true), 60);
              }}
            >
              <Camera size={14} /> Start Camera
            </button>
          )}
        </div>
      )}

      {/* Bottom Live Scanned Item Banner with 2.0s Lock Badge */}
      <div className="scanner-bottom-bar">
        {showFeedback && feedback ? (
          <div className={`scanner-feedback-pill ${feedback.found ? 'ok' : 'err'}`}>
            {feedback.found ? <CheckCircle2 size={15} /> : <AlertCircle size={15} />}
            <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
              {feedback.title}
              {feedback.subtitle ? ` • ${feedback.subtitle}` : ''}
            </span>
            {secStr && feedback.found && (
              <span
                style={{
                  background: 'rgba(0,0,0,0.26)',
                  padding: '2px 7px',
                  borderRadius: 999,
                  fontSize: 11,
                  fontWeight: 800,
                }}
              >
                {secStr}
              </span>
            )}
          </div>
        ) : (
          <span className="scanner-hint">Ready — hold barcode to scan (2s anti-double-scan)</span>
        )}
      </div>
    </div>
  );
};
