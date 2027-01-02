import React, { useEffect, useState } from 'react';
import {
  ShieldCheck,
  Radio,
  Ban,
  CheckCircle2,
  Save,
  Download,
  Copy,
  Check,
  BadgeCheck,
  Calendar,
  Search,
  Plus,
  Trash2,
  RefreshCw,
} from 'lucide-react';
import { APP_VERSION, ERP_APP_VERSION } from '../firebase';
import type { GlobalAppConfigDoc, RegisteredShopDoc, SalesRepDoc } from '../types';
import { formatDateTime, formatMoney, toCents } from '../utils';
import { evaluateActivationCycle, thirtyDaysFrom } from '../activationCountdown';
import { resolveBusinessProfile } from '../businessProfiles';

interface Props {
  shops: RegisteredShopDoc[];
  salesReps: SalesRepDoc[];
  globalConfig: GlobalAppConfigDoc;
  adminError?: string | null;
  onRefreshShops?: () => Promise<void>;
  onRemoveShop?: (uid: string, createdAt: number) => Promise<void>;
  onUpdateShop: (
    uid: string,
    patch: Partial<Pick<RegisteredShopDoc, 'status' | 'plan' | 'expiresAt' | 'suspendedReason' | 'adminNotice' | 'cloudSyncAllowed'>>
  ) => Promise<void>;
  onSaveGlobalConfig: (cfg: GlobalAppConfigDoc) => Promise<void>;
  onSaveSalesRep: (rep: {
    email: string;
    repCode: string;
    name: string;
    phone: string;
    area: string;
    commissionPerShopCents: number;
    active: boolean;
    notes: string;
    createdAt?: number;
  }) => Promise<void>;
  onDeleteSalesRep: (email: string, repCode: string) => Promise<void>;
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
  salesReps,
  globalConfig,
  adminError,
  onRefreshShops,
  onRemoveShop,
  onUpdateShop,
  onSaveGlobalConfig,
  onSaveSalesRep,
  onDeleteSalesRep,
}) => {
  const [section, setSection] = useState<'shops' | 'reps' | 'controls'>('shops');
  const [cfgDraft, setCfgDraft] = useState<GlobalAppConfigDoc>(globalConfig);
  const [filter, setFilter] = useState<'ALL' | 'ONLINE' | 'ACTIVE' | 'EXPIRING' | 'EXPIRED' | 'PENDING' | 'SUSPENDED' | 'OUTDATED' | 'UNUSED'>('ALL');
  const [sortBy, setSortBy] = useState<'ACTIVE' | 'NEWEST'>('ACTIVE');
  const [refreshing, setRefreshing] = useState(false);
  const [removeTarget, setRemoveTarget] = useState<RegisteredShopDoc | null>(null);
  const [removing, setRemoving] = useState(false);
  const [search, setSearch] = useState('');
  const [copiedLink, setCopiedLink] = useState(false);

  // Add Rep form
  const [repEmail, setRepEmail] = useState('');
  const [repCode, setRepCode] = useState('');
  const [repName, setRepName] = useState('');
  const [repPhone, setRepPhone] = useState('');
  const [repArea, setRepArea] = useState('');
  const [repComm, setRepComm] = useState('');

  useEffect(() => {
    setCfgDraft(globalConfig);
  }, [globalConfig]);

  const now = Date.now();
  const publicLatestVer = APP_VERSION;
  const isLiveOnline = (s: RegisteredShopDoc) => s.isOnline && now - s.lastSeenAt <= 5 * 60 * 1000;
  const isOutdated = (s: RegisteredShopDoc) => {
    if (!s.appVersion) return true;
    const isTargetErpOrAdmin =
      s.email?.toLowerCase() === 'hashanbuddika1219@gmail.com' ||
      resolveBusinessProfile(s.businessType).mode === 'MANUFACTURING_ERP';
    const expectedVer = isTargetErpOrAdmin ? ERP_APP_VERSION : publicLatestVer;
    return compareSemver(s.appVersion, expectedVer) < 0;
  };
  const getCycle = (s: RegisteredShopDoc) =>
    evaluateActivationCycle({
      status: s.status,
      plan: s.plan,
      expiresAt: s.expiresAt,
      createdAt: s.createdAt,
      isSuperAdmin: s.email?.toLowerCase() === 'hashanbuddika1219@gmail.com',
      nowMs: now,
    });
  const isUnusedShop = (s: RegisteredShopDoc) => {
    if (s.email?.toLowerCase() === 'hashanbuddika1219@gmail.com') return false;
    const online = isLiveOnline(s);
    const idle7d = !online && (s.lastSeenAt || 0) > 0 && now - s.lastSeenAt > 7 * 86_400_000;
    const zeroAct = !online && (s.salesCount || 0) === 0 && (s.productCount || 0) === 0;
    return zeroAct || idle7d || s.status === 'SUSPENDED' || Boolean(getCycle(s)?.isHardExpired);
  };

  const onlineCount = shops.filter(isLiveOnline).length;
  const activeCount = shops.filter((s) => s.status === 'ACTIVE').length;
  const expiringCount = shops.filter((s) => getCycle(s)?.isDay28Warning).length;
  const expiredCount = shops.filter((s) => getCycle(s)?.isHardExpired).length;
  const outdatedCount = shops.filter(isOutdated).length;
  const unusedCount = shops.filter(isUnusedShop).length;
  const upToDateCount = Math.max(0, shops.length - outdatedCount);

  const filtered = shops
    .filter((s) => {
      const q = search.trim().toLowerCase();
      if (q) {
        const hit =
          (s.shopName || '').toLowerCase().includes(q) ||
          (s.displayName || '').toLowerCase().includes(q) ||
          (s.email || '').toLowerCase().includes(q) ||
          (s.businessType || '').toLowerCase().includes(q) ||
          (s.repCode || '').includes(q);
        if (!hit) return false;
      }
      if (filter === 'ONLINE') return isLiveOnline(s);
      if (filter === 'ACTIVE') return s.status === 'ACTIVE';
      if (filter === 'EXPIRING') return Boolean(getCycle(s)?.isDay28Warning);
      if (filter === 'EXPIRED') return Boolean(getCycle(s)?.isHardExpired);
      if (filter === 'SUSPENDED') return s.status === 'SUSPENDED';
      if (filter === 'PENDING') return s.status === 'PENDING';
      if (filter === 'OUTDATED') return isOutdated(s);
      if (filter === 'UNUSED') return isUnusedShop(s);
      return true;
    })
    .sort((a, b) =>
      sortBy === 'NEWEST'
        ? (b.createdAt || 0) - (a.createdAt || 0)
        : Math.max(b.lastSeenAt || 0, b.createdAt || 0) - Math.max(a.lastSeenAt || 0, a.createdAt || 0)
    );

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
        <div className="row-between" style={{ marginBottom: 10, gap: 8 }}>
          <div className="row">
            <ShieldCheck size={24} color="#4ade80" />
            <div>
              <div style={{ fontSize: 18, fontWeight: 800 }}>BILLQIVA Owner Super Admin</div>
              <div style={{ fontSize: 12, opacity: 0.78 }}>
                30-day activation tracker, Sales Reps &amp; live fleet control across Android &amp; Web
              </div>
            </div>
          </div>
          {onRefreshShops && (
            <button
              type="button"
              className="btn btn-outline btn-sm"
              style={{ color: '#fff', borderColor: 'rgba(255,255,255,0.3)', background: 'rgba(255,255,255,0.08)' }}
              disabled={refreshing}
              onClick={async () => {
                setRefreshing(true);
                try {
                  await onRefreshShops();
                } finally {
                  setRefreshing(false);
                }
              }}
            >
              <RefreshCw size={14} /> {refreshing ? 'Loading...' : 'Refresh'}
            </button>
          )}
        </div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4,1fr)', gap: 8 }}>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Total</div><div style={{ fontSize: 20, fontWeight: 800 }}>{shops.length}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Online</div><div style={{ fontSize: 20, fontWeight: 800, color: '#4ade80' }}>{onlineCount}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Day 29–30</div><div style={{ fontSize: 20, fontWeight: 800, color: expiringCount > 0 ? '#fde68a' : '#fff' }}>{expiringCount}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Reps</div><div style={{ fontSize: 20, fontWeight: 800, color: '#a7f3d0' }}>{salesReps.length}</div></div>
        </div>
      </div>

      {adminError && (
        <div className="card" style={{ borderColor: 'var(--rose)', background: 'var(--rose-bg)', color: 'var(--rose)', fontSize: 12.5 }}>
          <strong>Admin Sync Notice:</strong> {adminError}
        </div>
      )}

      {/* Section Tabs */}
      <div className="chip-bar">
        <button className={`chip ${section === 'shops' ? 'active' : ''}`} onClick={() => setSection('shops')}>
          Shops ({shops.length})
        </button>
        <button className={`chip ${section === 'reps' ? 'active' : ''}`} onClick={() => setSection('reps')}>
          Sales Reps ({salesReps.length})
        </button>
        <button className={`chip ${section === 'controls' ? 'active' : ''}`} onClick={() => setSection('controls')}>
          Updates &amp; Global Controls
        </button>
        {section === 'shops' && (
          <button
            className={`chip ${sortBy === 'NEWEST' ? 'active' : ''}`}
            onClick={() => setSortBy((s) => (s === 'NEWEST' ? 'ACTIVE' : 'NEWEST'))}
          >
            {sortBy === 'NEWEST' ? 'Sorted: Newest Registered' : 'Sort: Newest Registered'}
          </button>
        )}
      </div>

      {section === 'shops' && (
        <>
          <div style={{ position: 'relative' }}>
            <Search size={16} style={{ position: 'absolute', left: 12, top: 13, color: 'var(--blue)' }} />
            <input
              className="input"
              style={{ paddingLeft: 36 }}
              placeholder="Search shop name, owner, business category, email or Rep #..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
          </div>

          <div className="chip-bar">
            {(
              [
                ['ALL', `All (${shops.length})`],
                ['ONLINE', `Online (${onlineCount})`],
                ['ACTIVE', `Active (${activeCount})`],
                ['UNUSED', `Unused (${unusedCount})`],
                ['EXPIRING', `Expiring ≤2d (${expiringCount})`],
                ['EXPIRED', `Expired (${expiredCount})`],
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

          {filtered.length === 0 ? (
            <div className="card" style={{ textAlign: 'center', color: 'var(--text-subtle)' }}>No shops in this filter.</div>
          ) : (
            <div className="desktop-card-grid">
              {filtered.map((s) => {
                const online = isLiveOnline(s);
                const old = isOutdated(s);
                const cycle = getCycle(s);
                const bp = resolveBusinessProfile(s.businessType);
                const isSelf = s.email?.toLowerCase() === 'hashanbuddika1219@gmail.com';
                return (
                  <div key={s.uid} className="card col" style={{ gap: 8 }}>
                    <div className="row-between" style={{ alignItems: 'flex-start', gap: 8 }}>
                      <div style={{ minWidth: 0 }}>
                        <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                          <Radio size={14} color={online ? '#10b981' : '#94a3b8'} />
                          <span style={{ fontWeight: 800, fontSize: 15 }}>{s.shopName || s.displayName || 'Unnamed Shop'}</span>
                          <span className="badge badge-blue">{bp.iconEmoji} {s.businessType || bp.displayName}</span>
                        </div>
                        <div style={{ fontSize: 12, color: 'var(--text-subtle)', marginTop: 2 }}>
                          {s.displayName ? `${s.displayName} • ` : ''}{s.email} • {s.deviceModel || 'Device'}
                        </div>
                      </div>
                      <div className="row" style={{ gap: 5, flexWrap: 'wrap', justifyContent: 'flex-end' }}>
                        {s.appVersion && (
                          <span className={`badge ${old ? 'badge-amber' : 'badge-emerald'}`}>
                            v{s.appVersion} {old ? 'Old' : '✓'}
                          </span>
                        )}
                        <span className={`badge ${s.status === 'ACTIVE' && !cycle?.isHardExpired ? 'badge-emerald' : s.status === 'SUSPENDED' || cycle?.isHardExpired ? 'badge-rose' : 'badge-amber'}`}>
                          {cycle?.isHardExpired ? 'EXPIRED' : s.status}
                        </span>
                      </div>
                    </div>

                    <div className="row-between" style={{ flexWrap: 'wrap', gap: 6, fontSize: 12, background: 'var(--surface-soft, rgba(148,163,184,0.1))', padding: '6px 10px', borderRadius: 10 }}>
                      <span>
                        <Calendar size={13} style={{ verticalAlign: 'middle', marginRight: 4 }} />
                        <strong style={{ color: cycle?.isHardExpired ? 'var(--rose)' : cycle?.isDay28Warning ? 'var(--amber)' : 'var(--emerald)' }}>
                          {cycle ? cycle.compactLabel : isSelf ? 'OWNER • Unlimited' : `${s.plan} • Unlimited`}
                        </strong>
                      </span>
                      {s.repCode && (
                        <span className="badge badge-emerald">
                          <BadgeCheck size={12} /> Rep: {s.repName || 'Partner'} (#{s.repCode})
                        </span>
                      )}
                    </div>

                    <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>
                      Today: <strong>{formatMoney(s.todaySalesCents)}</strong> • Items: {s.productCount} • Bills: {s.salesCount} • Last seen: {formatDateTime(s.lastSeenAt)}
                    </div>

                    {!isSelf && (
                      <div className="row" style={{ flexWrap: 'wrap', gap: 6 }}>
                        {s.status !== 'ACTIVE' || cycle?.isHardExpired ? (
                          <button
                            className="btn btn-emerald btn-sm"
                            onClick={() =>
                              onUpdateShop(s.uid, {
                                status: 'ACTIVE',
                                plan: s.plan === 'FREE' ? 'MONTHLY' : s.plan,
                                expiresAt: thirtyDaysFrom(Date.now()),
                                suspendedReason: '',
                                cloudSyncAllowed: true,
                              })
                            }
                          >
                            <CheckCircle2 size={14} /> Activate 30d
                          </button>
                        ) : (
                          <>
                            <button
                              className="btn btn-emerald btn-sm"
                              onClick={() =>
                                onUpdateShop(s.uid, {
                                  status: 'ACTIVE',
                                  plan: s.plan === 'FREE' || s.plan === 'TRIAL' ? 'MONTHLY' : s.plan,
                                  expiresAt: thirtyDaysFrom(Date.now()),
                                  suspendedReason: '',
                                  cloudSyncAllowed: true,
                                })
                              }
                            >
                              <Calendar size={14} /> +30d Renew
                            </button>
                            <button
                              className="btn btn-outline btn-sm"
                              style={{ color: 'var(--rose)', borderColor: 'var(--rose)' }}
                              onClick={() =>
                                onUpdateShop(s.uid, {
                                  status: 'SUSPENDED',
                                  suspendedReason: 'Account deactivated by BILLQIVA Admin. Contact 078 318 0598.',
                                })
                              }
                            >
                              <Ban size={14} /> Deactivate
                            </button>
                          </>
                        )}
                        {onRemoveShop && (
                          <button
                            className="btn btn-rose btn-sm"
                            onClick={() => setRemoveTarget(s)}
                          >
                            <Trash2 size={14} /> Deactivate &amp; Remove
                          </button>
                        )}
                      </div>
                    )}
                  </div>
                );
              })}
            </div>
          )}

          {removeTarget && onRemoveShop && (
            <div className="modal-backdrop" onClick={() => !removing && setRemoveTarget(null)}>
              <div className="modal-card col" style={{ gap: 10 }} onClick={(e) => e.stopPropagation()}>
                <h3 style={{ margin: 0, color: 'var(--rose)' }}>
                  Deactivate &amp; Remove {removeTarget.shopName || removeTarget.email}?
                </h3>
                <div style={{ fontSize: 13, color: 'var(--text-muted)' }}>
                  This immediately deactivates &amp; signs out this shop and permanently removes it from your BILLQIVA Admin list.
                </div>
                <div className="card" style={{ padding: 10, background: 'var(--rose-bg)', fontSize: 12.5 }}>
                  <div><strong>{removeTarget.shopName || 'Unnamed Shop'}</strong></div>
                  <div>{removeTarget.email || removeTarget.uid}</div>
                  <div>Items: {removeTarget.productCount} • Bills: {removeTarget.salesCount}</div>
                </div>
                <div className="grid-2">
                  <button
                    className="btn btn-outline"
                    disabled={removing}
                    onClick={() => setRemoveTarget(null)}
                  >
                    Cancel
                  </button>
                  <button
                    className="btn btn-rose"
                    disabled={removing}
                    onClick={async () => {
                      setRemoving(true);
                      try {
                        await onRemoveShop(removeTarget.uid, removeTarget.createdAt || 0);
                        setRemoveTarget(null);
                      } finally {
                        setRemoving(false);
                      }
                    }}
                  >
                    <Trash2 size={14} /> {removing ? 'Removing...' : 'Deactivate & Remove'}
                  </button>
                </div>
              </div>
            </div>
          )}
        </>
      )}

      {section === 'reps' && (
        <div className="col" style={{ gap: 10 }}>
          <div className="card col" style={{ gap: 8 }}>
            <div style={{ fontWeight: 800, fontSize: 15 }}>Add / Update Sales Rep (4-Digit Referral Code)</div>
            <div className="grid-2">
              <input className="input" placeholder="Rep Google Email *" value={repEmail} onChange={(e) => setRepEmail(e.target.value)} />
              <input className="input tnum" placeholder="4-Digit Code (e.g. 1042) *" maxLength={4} value={repCode} onChange={(e) => setRepCode(e.target.value.replace(/\D/g, '').slice(0, 4))} />
            </div>
            <div className="grid-2">
              <input className="input" placeholder="Rep Full Name *" value={repName} onChange={(e) => setRepName(e.target.value)} />
              <input className="input" placeholder="Phone" value={repPhone} onChange={(e) => setRepPhone(e.target.value)} />
            </div>
            <div className="grid-2">
              <input className="input" placeholder="Area / District" value={repArea} onChange={(e) => setRepArea(e.target.value)} />
              <input className="input tnum" type="number" placeholder="Commission / Shop (LKR)" value={repComm} onChange={(e) => setRepComm(e.target.value)} />
            </div>
            <button
              className="btn btn-emerald"
              onClick={async () => {
                await onSaveSalesRep({
                  email: repEmail,
                  repCode,
                  name: repName,
                  phone: repPhone,
                  area: repArea,
                  commissionPerShopCents: toCents(repComm),
                  active: true,
                  notes: '',
                });
                setRepEmail(''); setRepCode(''); setRepName(''); setRepPhone(''); setRepArea(''); setRepComm('');
              }}
            >
              <Plus size={15} /> Save Sales Rep
            </button>
          </div>

          {salesReps.map((r) => {
            const refShops = shops.filter((sh) => sh.repCode === r.repCode);
            return (
              <div key={r.email} className="card row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                <div>
                  <div style={{ fontWeight: 800 }}>
                    {r.name} <span className="badge badge-emerald">#{r.repCode}</span>
                  </div>
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                    {r.email} {r.area ? `• ${r.area}` : ''} • Referred Shops: <strong>{refShops.length}</strong>
                  </div>
                </div>
                <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => onDeleteSalesRep(r.email, r.repCode)}>
                  <Trash2 size={14} />
                </button>
              </div>
            );
          })}
        </div>
      )}

      {section === 'controls' && (
        <div className="col" style={{ gap: 12 }}>
          <div className="card col" style={{ gap: 10, borderColor: 'rgba(37,99,235,0.35)' }}>
            <div className="row-between">
              <div style={{ fontWeight: 800, fontSize: 15, color: 'var(--blue)' }}>
                <Download size={16} style={{ verticalAlign: 'middle', marginRight: 6 }} />
                Fleet Auto-Update Control
              </div>
              <span className="badge badge-emerald">{upToDateCount}/{shops.length} Updated</span>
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
                <button type="button" className={`chip ${!cfgDraft.minAppVersion.trim() ? 'active' : ''}`} onClick={() => setCfgDraft({ ...cfgDraft, minAppVersion: '' })}>
                  Off (Optional)
                </button>
                <button type="button" className={`chip ${cfgDraft.minAppVersion.trim() === APP_VERSION ? 'active' : ''}`} onClick={() => setCfgDraft({ ...cfgDraft, minAppVersion: APP_VERSION })}>
                  Force v{APP_VERSION}+
                </button>
              </div>
            </div>
            <div style={{ background: 'var(--blue-soft)', borderRadius: 10, padding: '8px 10px', display: 'flex', alignItems: 'center', justifyContent: 'space-between', gap: 8, flexWrap: 'wrap' }}>
              <div style={{ fontSize: 12 }}>
                <div style={{ fontWeight: 700 }}>Permanent Latest Android APK Link:</div>
                <div style={{ color: 'var(--blue)', wordBreak: 'break-all' }}>{PERMANENT_APK_URL}</div>
              </div>
              <button type="button" className="btn btn-sm btn-outline" onClick={copyDownloadLink}>
                {copiedLink ? <><Check size={14} /> Copied</> : <><Copy size={14} /> Copy Link</>}
              </button>
            </div>
          </div>

          <div className="card col" style={{ gap: 10 }}>
            <div style={{ fontWeight: 800, fontSize: 15 }}>Global Controls</div>
            <label className="row-between" style={{ cursor: 'pointer' }}>
              <span style={{ fontSize: 13.5, fontWeight: 600 }}>Require Admin Approval for New Shops</span>
              <input type="checkbox" checked={cfgDraft.requireApprovalForNewShops} onChange={(e) => setCfgDraft({ ...cfgDraft, requireApprovalForNewShops: e.target.checked })} />
            </label>
            <label className="row-between" style={{ cursor: 'pointer' }}>
              <span style={{ fontSize: 13.5, fontWeight: 600, color: 'var(--rose)' }}>Global Maintenance Mode</span>
              <input type="checkbox" checked={cfgDraft.maintenanceMode} onChange={(e) => setCfgDraft({ ...cfgDraft, maintenanceMode: e.target.checked })} />
            </label>
            <div>
              <label className="label">Global Broadcast Banner</label>
              <input className="input" placeholder="Announcement shown to all shops..." value={cfgDraft.globalBanner} onChange={(e) => setCfgDraft({ ...cfgDraft, globalBanner: e.target.value })} />
            </div>
            <div>
              <label className="label">Support WhatsApp Phone</label>
              <input className="input" value={cfgDraft.ownerSupportPhone} onChange={(e) => setCfgDraft({ ...cfgDraft, ownerSupportPhone: e.target.value })} />
            </div>
            <button className="btn btn-primary" onClick={() => onSaveGlobalConfig({ ...cfgDraft, minAppVersion: cfgDraft.minAppVersion.trim() })}>
              <Save size={15} /> Save Updates &amp; Global Controls
            </button>
          </div>
        </div>
      )}
    </div>
  );
};
