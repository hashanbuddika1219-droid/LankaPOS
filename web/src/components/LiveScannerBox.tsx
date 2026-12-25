import React, { useEffect, useRef, useState } from 'react';
import {
  Camera,
  CameraOff,
  CheckCircle2,
  AlertCircle,
  Flashlight,
  FlashlightOff,
  LayoutGrid,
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

function playWebBeep() {
  try {
    const Ctx = window.AudioContext || (window as unknown as { webkitAudioContext: typeof AudioContext }).webkitAudioContext;
    if (!Ctx) return;
    const ctx = new Ctx();
    const osc = ctx.createOscillator();
    const gain = ctx.createGain();
    osc.type = 'sine';
    osc.frequency.value = 1320;
    gain.gain.value = 0.08;
    osc.connect(gain);
    gain.connect(ctx.destination);
    osc.start();
    osc.stop(ctx.currentTime + 0.075);
    setTimeout(() => {
      ctx.close().catch(() => {});
    }, 180);
  } catch {
    // Audio playback optional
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

  const lastCodeRef = useRef('');
  const lastTimeRef = useRef(0);

  const [cameraActive, setCameraActive] = useState(true);
  const [status, setStatus] = useState<'starting' | 'ready' | 'error' | 'off'>('starting');
  const [errorMsg, setErrorMsg] = useState('');
  const [torchSupported, setTorchSupported] = useState(false);
  const [torchOn, setTorchOn] = useState(false);
  const [showFeedback, setShowFeedback] = useState(false);

  useEffect(() => {
    if (!feedback) {
      setShowFeedback(false);
      return;
    }
    setShowFeedback(true);
    const t = setTimeout(() => setShowFeedback(false), 3400);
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
      if (code === lastCodeRef.current && now - lastTimeRef.current < 1350) return;
      lastCodeRef.current = code;
      lastTimeRef.current = now;
      playWebBeep();
      if (navigator.vibrate) {
        try {
          navigator.vibrate(35);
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

        // Fast Path: Native hardware BarcodeDetector (Chrome / Edge / Android)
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
              if (!isPausedRef.current && video.readyState >= 2) {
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
          // Universal Fallback: ZXing Multi-Format Reader (iPhone Safari / iPad / Firefox)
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

  return (
    <div className="scanner-box">
      <video
        ref={videoRef}
        className="scanner-video"
        playsInline
        muted
        autoPlay
        style={{ opacity: status === 'ready' ? 1 : 0.25 }}
      />

      {/* Corner Reticle */}
      {status === 'ready' && (
        <div className={`scanner-reticle ${showFeedback && feedback?.found ? 'matched' : ''}`}>
          <span className="rc tl" />
          <span className="rc tr" />
          <span className="rc bl" />
          <span className="rc br" />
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
                setCameraActive(false);
                setTimeout(() => setCameraActive(true), 60);
              }}
            >
              <Camera size={14} /> Start Camera
            </button>
          )}
        </div>
      )}

      {/* Bottom Live Scanned Item Banner */}
      <div className="scanner-bottom-bar">
        {showFeedback && feedback ? (
          <div className={`scanner-feedback-pill ${feedback.found ? 'ok' : 'err'}`}>
            {feedback.found ? <CheckCircle2 size={15} /> : <AlertCircle size={15} />}
            <span style={{ overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
              {feedback.title}
              {feedback.subtitle ? ` • ${feedback.subtitle}` : ''}
            </span>
          </div>
        ) : (
          <span className="scanner-hint">Scan barcode or QR — items appear below</span>
        )}
      </div>
    </div>
  );
};
