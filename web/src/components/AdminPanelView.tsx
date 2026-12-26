import React, { useEffect, useState } from 'react';
import { ShieldCheck, Radio, Ban, CheckCircle2, Save, Download, Copy, Check } from 'lucide-react';
import { APP_VERSION } from '../firebase';
import type { GlobalAppConfigDoc, RegisteredShopDoc } from '../types';
import { formatDateTime, formatMoney } from '../utils';

interface Props {
  shops: RegisteredShopDoc[];
  globalConfig: GlobalAppConfigDoc;
  onUpdateShop: (
    uid: string,
    patch: Partial<Pick<RegisteredShopDoc, 'status' | 'plan' | 'expiresAt' | 'suspendedReason' | 'adminNotice' | 'cloudSyncAllowed'>>
  ) => Promise<void>;
  onSaveGlobalConfig: (cfg: GlobalAppConfigDoc) => Promise<void>;
}

const PERMANENT_APK_URL = 'https://zelvo-pos-opsmiuckhq-as.a.run.app/download';

function compareSemver(a: string, b: string): number {
  const parse = (raw: string) =>
    String(raw || '')
      .trim()
      .replace(/^v/i, '')
      .split('-')[0]
      .split('.')
      .map((n) => parseInt(n, 10) || 0);
  const pa = parse(a);
  const pb = parse(b);
  const len = Math.max(pa.length, pb.length);
  for (let i = 0; i < len; i++) {
    const d = (pa[i] || 0) - (pb[i] || 0);
    if (d !== 0) return d;
  }
  return 0;
}

export const AdminPanelView: React.FC<Props> = ({
  shops,
  globalConfig,
  onUpdateShop,
  onSaveGlobalConfig,
}) => {
  const [cfgDraft, setCfgDraft] = useState<GlobalAppConfigDoc>(globalConfig);
  const [filter, setFilter] = useState<'ALL' | 'ONLINE' | 'ACTIVE' | 'PENDING' | 'SUSPENDED' | 'OUTDATED'>('ALL');
  const [copiedLink, setCopiedLink] = useState(false);

  useEffect(() => {
    setCfgDraft(globalConfig);
  }, [globalConfig]);

  const now = Date.now();
  const isLiveOnline = (s: RegisteredShopDoc) => s.isOnline && now - s.lastSeenAt <= 5 * 60 * 1000;
  const isOutdated = (s: RegisteredShopDoc) => !s.appVersion || compareSemver(s.appVersion, APP_VERSION) < 0;

  const onlineCount = shops.filter(isLiveOnline).length;
  const activeCount = shops.filter((s) => s.status === 'ACTIVE').length;
  const outdatedCount = shops.filter(isOutdated).length;
  const upToDateCount = Math.max(0, shops.length - outdatedCount);

  const filtered = shops.filter((s) => {
    if (filter === 'ONLINE') return isLiveOnline(s);
    if (filter === 'ACTIVE') return s.status === 'ACTIVE';
    if (filter === 'SUSPENDED') return s.status === 'SUSPENDED';
    if (filter === 'PENDING') return s.status === 'PENDING';
    if (filter === 'OUTDATED') return isOutdated(s);
    return true;
  });

  const copyDownloadLink = async () => {
    try {
      await navigator.clipboard.writeText(PERMANENT_APK_URL);
      setCopiedLink(true);
      setTimeout(() => setCopiedLink(false), 2000);
    } catch {
      // ignore clipboard errors on restricted contexts
    }
  };

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="hero-card" style={{ background: 'linear-gradient(135deg,#0f172a,#1e293b)' }}>
        <div className="row" style={{ marginBottom: 10 }}>
          <ShieldCheck size={24} color="#4ade80" />
          <div>
            <div style={{ fontSize: 18, fontWeight: 800 }}>ZELVO Owner Super Admin</div>
            <div style={{ fontSize: 12, opacity: 0.78 }}>
              Live control &amp; fleet update tracker for all Android &amp; iOS/Web shops
            </div>
          </div>
        </div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4,1fr)', gap: 8 }}>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Total</div><div style={{ fontSize: 20, fontWeight: 800 }}>{shops.length}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Online</div><div style={{ fontSize: 20, fontWeight: 800, color: '#4ade80' }}>{onlineCount}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>v{APP_VERSION}+</div><div style={{ fontSize: 20, fontWeight: 800, color: '#93c5fd' }}>{upToDateCount}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Outdated</div><div style={{ fontSize: 20, fontWeight: 800, color: outdatedCount > 0 ? '#fde68a' : '#fff' }}>{outdatedCount}</div></div>
        </div>
      </div>

      {/* Fleet Auto-Update Control */}
      <div className="card col" style={{ gap: 10, borderColor: 'rgba(37,99,235,0.35)' }}>
        <div className="row-between">
          <div style={{ fontWeight: 800, fontSize: 15, color: 'var(--brand-dark)' }}>
            <Download size={16} style={{ verticalAlign: 'middle', marginRight: 6 }} />
            Fleet Auto-Update Control (100+ Shops)
          </div>
          <span className="badge badge-emerald">{upToDateCount}/{shops.length} Updated</span>
        </div>
        <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>
          New ZELVO updates appear automatically inside every shop&apos;s app with automatic pre-update backup &amp; 100% data safety. Set a Minimum Required Version below to make updates mandatory for older devices.
        </div>
        <div>
          <label className="label">Minimum Required Version (Force Update — empty = Optional)</label>
          <input
            className="input"
            placeholder={`Empty = Optional • e.g. ${APP_VERSION}`}
            value={cfgDraft.minAppVersion}
            onChange={(e) => setCfgDraft({ ...cfgDraft, minAppVersion: e.target.value })}
          />
          <div className="row" style={{ marginTop: 6, gap: 6, flexWrap: 'wrap' }}>
            <button
              type="button"
              className={`chip ${!cfgDraft.minAppVersion.trim() ? 'active' : ''}`}
              onClick={() => setCfgDraft({ ...cfgDraft, minAppVersion: '' })}
            >
              Off (Optional)
            </button>
            <button
              type="button"
              className={`chip ${cfgDraft.minAppVersion.trim() === APP_VERSION ? 'active' : ''}`}
              onClick={() => setCfgDraft({ ...cfgDraft, minAppVersion: APP_VERSION })}
            >
              Force v{APP_VERSION}+
            </button>
          </div>
        </div>
        <div
          style={{
            background: 'var(--brand-soft)',
            borderRadius: 10,
            padding: '8px 10px',
            display: 'flex',
            alignItems: 'center',
            justifyContent: 'space-between',
            gap: 8,
            flexWrap: 'wrap',
          }}
        >
          <div style={{ fontSize: 12 }}>
            <div style={{ fontWeight: 700, color: 'var(--brand-dark)' }}>Permanent Latest APK Link:</div>
            <div style={{ color: 'var(--brand)', wordBreak: 'break-all' }}>{PERMANENT_APK_URL}</div>
          </div>
          <button type="button" className="btn btn-sm btn-outline" onClick={copyDownloadLink}>
            {copiedLink ? <><Check size={14} /> Copied</> : <><Copy size={14} /> Copy Link</>}
          </button>
        </div>
      </div>

      {/* Global Controls */}
      <div className="card col" style={{ gap: 10 }}>
        <div style={{ fontWeight: 800, fontSize: 15 }}>Global Controls</div>
        <label className="row-between" style={{ cursor: 'pointer' }}>
          <span style={{ fontSize: 13.5, fontWeight: 600 }}>Require Admin Approval for New Shops</span>
          <input
            type="checkbox"
            checked={cfgDraft.requireApprovalForNewShops}
            onChange={(e) => setCfgDraft({ ...cfgDraft, requireApprovalForNewShops: e.target.checked })}
          />
        </label>
        <label className="row-between" style={{ cursor: 'pointer' }}>
          <span style={{ fontSize: 13.5, fontWeight: 600, color: 'var(--rose)' }}>Global Maintenance Mode</span>
          <input
            type="checkbox"
            checked={cfgDraft.maintenanceMode}
            onChange={(e) => setCfgDraft({ ...cfgDraft, maintenanceMode: e.target.checked })}
          />
        </label>
        <div>
          <label className="label">Global Broadcast Banner</label>
          <input
            className="input"
            placeholder="Announcement shown to all shops..."
            value={cfgDraft.globalBanner}
            onChange={(e) => setCfgDraft({ ...cfgDraft, globalBanner: e.target.value })}
          />
        </div>
        <div>
          <label className="label">Support WhatsApp Phone</label>
          <input
            className="input"
            value={cfgDraft.ownerSupportPhone}
            onChange={(e) => setCfgDraft({ ...cfgDraft, ownerSupportPhone: e.target.value })}
          />
        </div>
        <button
          className="btn btn-primary"
          onClick={() => onSaveGlobalConfig({ ...cfgDraft, minAppVersion: cfgDraft.minAppVersion.trim() })}
        >
          <Save size={15} /> Save Updates &amp; Global Controls
        </button>
      </div>

      {/* Filter Chips */}
      <div className="chip-bar">
        {(
          [
            ['ALL', `All (${shops.length})`],
            ['ONLINE', `Online (${onlineCount})`],
            ['ACTIVE', `Active (${activeCount})`],
            ['OUTDATED', `Outdated (${outdatedCount})`],
            ['PENDING', 'Pending'],
            ['SUSPENDED', 'Suspended'],
          ] as const
        ).map(([f, label]) => (
          <button key={f} className={`chip ${filter === f ? 'active' : ''}`} onClick={() => setFilter(f)}>
            {label}
          </button>
        ))}
      </div>

      {/* Shop Registry Cards */}
      <div className="col" style={{ gap: 8 }}>
        {filtered.length === 0 ? (
          <div className="card" style={{ textAlign: 'center', color: 'var(--text-subtle)' }}>No shops in this filter.</div>
        ) : (
          filtered.map((s) => {
            const online = isLiveOnline(s);
            const old = isOutdated(s);
            return (
              <div key={s.uid} className="card col" style={{ gap: 8 }}>
                <div className="row-between">
                  <div>
                    <div className="row" style={{ gap: 6 }}>
                      <Radio size={14} color={online ? '#10b981' : '#94a3b8'} />
                      <span style={{ fontWeight: 800, fontSize: 15 }}>{s.shopName || 'Unnamed Shop'}</span>
                    </div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                      {s.email} • {s.deviceModel || 'Device'}
                    </div>
                  </div>
                  <div className="row" style={{ gap: 6 }}>
                    {s.appVersion && (
                      <span className={`badge ${old ? 'badge-amber' : 'badge-emerald'}`}>
                        v{s.appVersion} {old ? 'Old' : '✓'}
                      </span>
                    )}
                    <span className={`badge ${s.status === 'ACTIVE' ? 'badge-emerald' : s.status === 'SUSPENDED' ? 'badge-rose' : 'badge-amber'}`}>
                      {s.status}
                    </span>
                  </div>
                </div>
                <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>
                  Today: <strong>{formatMoney(s.todaySalesCents)}</strong> • Items: {s.productCount} • Bills: {s.salesCount} • Last seen: {formatDateTime(s.lastSeenAt)}
                </div>
                <div className="row" style={{ flexWrap: 'wrap' }}>
                  {s.status !== 'ACTIVE' ? (
                    <button
                      className="btn btn-emerald btn-sm"
                      onClick={() => onUpdateShop(s.uid, { status: 'ACTIVE', suspendedReason: '', cloudSyncAllowed: true })}
                    >
                      <CheckCircle2 size={14} /> Activate Shop
                    </button>
                  ) : (
                    <button
                      className="btn btn-danger btn-sm"
                      onClick={() =>
                        onUpdateShop(s.uid, {
                          status: 'SUSPENDED',
                          suspendedReason: 'Account deactivated by ZELVO Admin. Contact 078 318 0598.',
                          cloudSyncAllowed: false,
                        })
                      }
                    >
                      <Ban size={14} /> Deactivate Shop
                    </button>
                  )}
                  <select
                    className="select"
                    style={{ width: 'auto', padding: '5px 10px', fontSize: 12 }}
                    value={s.plan}
                    onChange={(e) => onUpdateShop(s.uid, { plan: e.target.value as RegisteredShopDoc['plan'] })}
                  >
                    {['FREE', 'TRIAL', 'MONTHLY', 'YEARLY', 'LIFETIME'].map((pl) => (
                      <option key={pl} value={pl}>{pl}</option>
                    ))}
                  </select>
                </div>
              </div>
            );
          })
        )}
      </div>
    </div>
  );
};
