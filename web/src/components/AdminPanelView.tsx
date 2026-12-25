import React, { useState } from 'react';
import { ShieldCheck, Radio, Ban, CheckCircle2, Save } from 'lucide-react';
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

export const AdminPanelView: React.FC<Props> = ({
  shops,
  globalConfig,
  onUpdateShop,
  onSaveGlobalConfig,
}) => {
  const [cfgDraft, setCfgDraft] = useState<GlobalAppConfigDoc>(globalConfig);
  const [filter, setFilter] = useState<'ALL' | 'ONLINE' | 'ACTIVE' | 'SUSPENDED' | 'PENDING'>('ALL');

  const now = Date.now();
  const isLiveOnline = (s: RegisteredShopDoc) => s.isOnline && now - s.lastSeenAt <= 5 * 60 * 1000;

  const onlineCount = shops.filter(isLiveOnline).length;
  const activeCount = shops.filter((s) => s.status === 'ACTIVE').length;
  const suspendedCount = shops.filter((s) => s.status === 'SUSPENDED').length;

  const filtered = shops.filter((s) => {
    if (filter === 'ONLINE') return isLiveOnline(s);
    if (filter === 'ACTIVE') return s.status === 'ACTIVE';
    if (filter === 'SUSPENDED') return s.status === 'SUSPENDED';
    if (filter === 'PENDING') return s.status === 'PENDING';
    return true;
  });

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="hero-card" style={{ background: 'linear-gradient(135deg,#0f172a,#1e293b)' }}>
        <div className="row" style={{ marginBottom: 10 }}>
          <ShieldCheck size={24} color="#4ade80" />
          <div>
            <div style={{ fontSize: 18, fontWeight: 800 }}>ZELVO Owner Super Admin</div>
            <div style={{ fontSize: 12, opacity: 0.78 }}>
              Live control for all Android &amp; iOS/Web registered shops
            </div>
          </div>
        </div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4,1fr)', gap: 8 }}>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Total</div><div style={{ fontSize: 20, fontWeight: 800 }}>{shops.length}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Online</div><div style={{ fontSize: 20, fontWeight: 800, color: '#4ade80' }}>{onlineCount}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Active</div><div style={{ fontSize: 20, fontWeight: 800 }}>{activeCount}</div></div>
          <div><div style={{ fontSize: 11, opacity: 0.7 }}>Suspended</div><div style={{ fontSize: 20, fontWeight: 800, color: '#f87171' }}>{suspendedCount}</div></div>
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
        <button className="btn btn-primary" onClick={() => onSaveGlobalConfig(cfgDraft)}>
          <Save size={15} /> Save Global Controls
        </button>
      </div>

      {/* Filter Chips */}
      <div className="chip-bar">
        {(['ALL', 'ONLINE', 'ACTIVE', 'PENDING', 'SUSPENDED'] as const).map((f) => (
          <button key={f} className={`chip ${filter === f ? 'active' : ''}`} onClick={() => setFilter(f)}>
            {f}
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
            return (
              <div key={s.uid} className="card col" style={{ gap: 8 }}>
                <div className="row-between">
                  <div>
                    <div className="row" style={{ gap: 6 }}>
                      <Radio size={14} color={online ? '#10b981' : '#94a3b8'} />
                      <span style={{ fontWeight: 800, fontSize: 15 }}>{s.shopName || 'Unnamed Shop'}</span>
                    </div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{s.email} • {s.deviceModel || 'Device'} • v{s.appVersion}</div>
                  </div>
                  <span className={`badge ${s.status === 'ACTIVE' ? 'badge-emerald' : s.status === 'SUSPENDED' ? 'badge-rose' : 'badge-amber'}`}>
                    {s.status}
                  </span>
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
