import React, { useState } from 'react';
import { BadgeCheck, Download, LogIn, Mail, ShieldCheck, UserPlus, WifiOff, X } from 'lucide-react';
import {
  APP_VERSION,
  createAccountWithEmail,
  signInWithEmail,
  signInWithGooglePopup,
} from '../firebase';
import type { LangCode } from '../i18n';
import { BUSINESS_PROFILES } from '../businessProfiles';

interface Props {
  lang: LangCode;
  onLangChange: (lc: LangCode) => void;
  pendingRepCode: string;
  onPendingRepCodeChange: (code: string) => void;
  selectedBusinessType: string;
  onSelectedBusinessTypeChange: (bType: string) => void;
  canClose: boolean;
  onContinueOffline: () => void;
  onNotify: (msg: string) => void;
}

export const WelcomeAuthView: React.FC<Props> = ({
  lang,
  onLangChange,
  pendingRepCode,
  onPendingRepCodeChange,
  selectedBusinessType,
  onSelectedBusinessTypeChange,
  canClose,
  onContinueOffline,
  onNotify,
}) => {
  const [mode, setMode] = useState<'signup' | 'signin'>('signup');
  const [fullName, setFullName] = useState('');
  const [email, setEmail] = useState('');
  const [password, setPassword] = useState('');
  const [busy, setBusy] = useState(false);
  const [errorMsg, setErrorMsg] = useState<string | null>(null);

  const repClean = pendingRepCode.replace(/\D/g, '').slice(0, 4);
  const repReady = repClean.length === 4;

  const handleGoogle = async () => {
    setBusy(true);
    setErrorMsg(null);
    const res = await signInWithGooglePopup();
    setBusy(false);
    if (!res.ok) {
      if (res.errorCode === 'auth/popup-blocked') {
        setErrorMsg('Pop-up was blocked by browser. Allow pop-ups or use Email & Password below.');
      } else if (res.errorCode !== 'auth/popup-closed-by-user') {
        setErrorMsg(res.message || 'Google Sign-In failed');
      }
    } else {
      onNotify('Signed in to BILLQIVA ✓');
    }
  };

  const handleEmailSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    setErrorMsg(null);
    if (!email.trim() || !email.includes('@')) {
      setErrorMsg('Please enter a valid email address.');
      return;
    }
    if (password.length < 6) {
      setErrorMsg('Password must be at least 6 characters.');
      return;
    }
    if (mode === 'signup' && !fullName.trim()) {
      setErrorMsg('Please enter your Business / Owner Name.');
      return;
    }
    setBusy(true);
    const res =
      mode === 'signup'
        ? await createAccountWithEmail(email, password, fullName)
        : await signInWithEmail(email, password);
    setBusy(false);
    if (!res.ok) {
      setErrorMsg(res.message || 'Authentication failed');
    } else {
      onNotify(mode === 'signup' ? 'BILLQIVA account created ✓' : 'Signed in to BILLQIVA ✓');
    }
  };

  return (
    <div style={{ minHeight: '100dvh', background: 'var(--bg)', display: 'flex', justifyContent: 'center', padding: '16px 14px 32px' }}>
      <div className="col" style={{ maxWidth: 460, width: '100%', gap: 14 }}>
        {/* Language & Optional Close */}
        <div className="row-between">
          <div className="row" style={{ gap: 6 }}>
            {(['en', 'si', 'ta'] as LangCode[]).map((lc) => (
              <button
                key={lc}
                type="button"
                className={`chip ${lang === lc ? 'active' : ''}`}
                onClick={() => onLangChange(lc)}
              >
                {lc === 'en' ? 'English' : lc === 'si' ? 'සිංහල' : 'தமிழ்'}
              </button>
            ))}
          </div>
          {canClose && (
            <button type="button" className="exec-icon-btn" onClick={onContinueOffline} aria-label="Close">
              <X size={16} />
            </button>
          )}
        </div>

        {/* BILLQIVA Brand Hero */}
        <div className="hero-card" style={{ display: 'flex', alignItems: 'center', gap: 14, padding: 18 }}>
          <img
            src="/zelvo-logo.png"
            alt="BILLQIVA"
            style={{ width: 60, height: 60, borderRadius: 15, background: '#fff', flexShrink: 0 }}
          />
          <div style={{ minWidth: 0 }}>
            <div className="row" style={{ gap: 8 }}>
              <span style={{ fontSize: 24, fontWeight: 900, letterSpacing: '-0.02em' }}>BILLQIVA</span>
              <span style={{ background: 'rgba(255,255,255,0.2)', padding: '2px 8px', borderRadius: 999, fontSize: 11, fontWeight: 700 }}>
                v{APP_VERSION}
              </span>
            </div>
            <div style={{ fontSize: 12.5, opacity: 0.9, marginTop: 2 }}>
              Smart POS, Billing, Inventory, Tuition &amp; Attendance • 100% Cloud Synced
            </div>
          </div>
        </div>

        {/* Customer Sign In / Create Account Card */}
        <div className="card col" style={{ gap: 12, padding: 18 }}>
          <div>
            <div style={{ fontWeight: 800, fontSize: 17 }}>Sign In / Create Account</div>
            <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 2 }}>
              Sign in with Google or Email for automatic cloud backup &amp; Android + Web sync.
            </div>
          </div>

          {/* 4-Digit Sales Rep Referral Code (Optional — identical to Android WelcomeLoginScreen) */}
          <div
            className="col"
            style={{
              gap: 6,
              padding: 12,
              borderRadius: 12,
              background: repReady ? 'var(--emerald-bg)' : 'var(--blue-soft)',
              border: `1px solid ${repReady ? 'rgba(16,185,129,0.5)' : 'var(--blue-tint)'}`,
            }}
          >
            <div className="row-between">
              <span className="row" style={{ gap: 6, fontSize: 12.5, fontWeight: 800, color: repReady ? 'var(--emerald)' : 'var(--blue)' }}>
                <BadgeCheck size={16} />
                Sales Rep Referral Code (Optional)
              </span>
              {repReady && <span className="badge badge-emerald">✓ #{repClean} Ready</span>}
            </div>
            <input
              className="input tnum"
              inputMode="numeric"
              maxLength={4}
              placeholder="Enter 4-digit Rep code (e.g. 1042)"
              value={repClean}
              onChange={(e) => onPendingRepCodeChange(e.target.value.replace(/\D/g, '').slice(0, 4))}
            />
          </div>

          {/* Business Category Picker for New Customer Setup */}
          <div>
            <label className="label">Business Category</label>
            <select
              className="input"
              value={selectedBusinessType}
              onChange={(e) => onSelectedBusinessTypeChange(e.target.value)}
            >
              {BUSINESS_PROFILES.map((bp) => (
                <option key={bp.id} value={bp.displayName}>
                  {bp.iconEmoji} {bp.displayName}
                </option>
              ))}
            </select>
          </div>

          {/* 1-Tap Google Sign-In */}
          <button
            type="button"
            className="btn btn-primary"
            style={{ height: 48, fontSize: 14.5, width: '100%', justifyContent: 'center' }}
            disabled={busy}
            onClick={handleGoogle}
          >
            <LogIn size={17} /> {busy ? 'Please wait...' : 'Continue with Google'}
          </button>

          <div style={{ display: 'flex', alignItems: 'center', gap: 10, color: 'var(--text-subtle)', fontSize: 12 }}>
            <div style={{ flex: 1, height: 1, background: 'var(--border)' }} />
            <span>OR EMAIL &amp; PASSWORD</span>
            <div style={{ flex: 1, height: 1, background: 'var(--border)' }} />
          </div>

          {/* Mode Toggle: Create Account vs Sign In */}
          <div className="grid-2" style={{ gap: 6 }}>
            <button
              type="button"
              className={`chip ${mode === 'signup' ? 'active' : ''}`}
              style={{ justifyContent: 'center', padding: '8px 10px' }}
              onClick={() => { setMode('signup'); setErrorMsg(null); }}
            >
              <UserPlus size={14} style={{ marginRight: 5 }} /> Create Account
            </button>
            <button
              type="button"
              className={`chip ${mode === 'signin' ? 'active' : ''}`}
              style={{ justifyContent: 'center', padding: '8px 10px' }}
              onClick={() => { setMode('signin'); setErrorMsg(null); }}
            >
              <Mail size={14} style={{ marginRight: 5 }} /> Sign In
            </button>
          </div>

          <form className="col" style={{ gap: 9 }} onSubmit={handleEmailSubmit}>
            {mode === 'signup' && (
              <input
                className="input"
                placeholder="Your Name / Shop Name *"
                value={fullName}
                onChange={(e) => setFullName(e.target.value)}
              />
            )}
            <input
              className="input"
              type="email"
              placeholder="Email Address *"
              value={email}
              onChange={(e) => setEmail(e.target.value)}
            />
            <input
              className="input"
              type="password"
              placeholder="Password (min 6 characters) *"
              value={password}
              onChange={(e) => setPassword(e.target.value)}
            />
            {errorMsg && (
              <div style={{ fontSize: 12.5, color: 'var(--rose)', background: 'var(--rose-bg)', padding: '8px 10px', borderRadius: 10, fontWeight: 600 }}>
                {errorMsg}
              </div>
            )}
            <button
              type="submit"
              className="btn btn-emerald"
              style={{ height: 46, width: '100%', justifyContent: 'center' }}
              disabled={busy}
            >
              <ShieldCheck size={16} /> {mode === 'signup' ? 'Create Customer Account' : 'Sign In with Email'}
            </button>
          </form>
        </div>

        {/* Continue Offline & Android APK Download */}
        <div className="col" style={{ gap: 8 }}>
          <button
            type="button"
            className="btn btn-outline"
            style={{ height: 46, width: '100%', justifyContent: 'center' }}
            onClick={onContinueOffline}
          >
            <WifiOff size={16} /> Continue Offline Preview
          </button>
          <a
            href="/download"
            className="btn btn-outline"
            style={{ height: 44, width: '100%', justifyContent: 'center', textDecoration: 'none', color: 'var(--emerald)', borderColor: 'rgba(16,185,129,0.4)' }}
          >
            <Download size={16} /> Download BILLQIVA Android App (APK)
          </a>
        </div>
      </div>
    </div>
  );
};
