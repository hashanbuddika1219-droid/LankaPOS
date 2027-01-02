import React, { useMemo, useState } from 'react';
import {
  CheckCircle2,
  ClipboardCheck,
  Cog,
  Factory,
  Layers,
  Plus,
  ShoppingBag,
  Trash2,
  Users,
  UserCheck,
  AlertTriangle,
} from 'lucide-react';
import type { ShopDoc } from '../types';
import type { ErpSettingsDoc } from '../erpTypes';
import {
  computeBomComparison,
  computeJobVarianceSummary,
  ERP_PURCHASE_PIPELINE,
  ERP_ROLE_PERMISSION_PRESETS,
  formatOrderStatusLabel,
  parseBomConfig,
  todayIsoDate,
  type ErpBomMaterialLine,
  type ErpInventoryItemDoc,
  type ErpJobLineDoc,
  type ErpJobLineStage,
  type ErpJobOrderDoc,
  type ErpSetupRecordDoc,
} from '../erpOpsTypes';
import { deleteErpSetupRecord, recordErpJobLine, saveErpSetupRecord } from '../erpOpsService';
import { formatMoney, formatPlain, formatQty, toCents } from '../utils';

interface SharedProps {
  uid: string;
  shop: ShopDoc;
  settings: ErpSettingsDoc | null;
  setupRecords: ErpSetupRecordDoc[];
  items: ErpInventoryItemDoc[];
  jobOrders: ErpJobOrderDoc[];
  jobLines: ErpJobLineDoc[];
  actor: { uid: string; name: string; role?: string };
  onNotify: (msg: string) => void;
}

// ============================================================================
// PRODUCTION, MACHINES & CONFIGURABLE BILL OF MATERIALS (BOM)
// ============================================================================
export const ErpProductionAndBomView: React.FC<SharedProps> = ({
  uid, shop, setupRecords, items, jobOrders, jobLines, actor, onNotify,
}) => {
  const [tab, setTab] = useState<'ORDERS' | 'BOM' | 'MACHINES'>('ORDERS');
  const boms = useMemo(() => setupRecords.filter((r) => r.kind === 'BOM' && r.isActive), [setupRecords]);
  const machines = useMemo(() => setupRecords.filter((r) => (r.kind === 'MACHINE' || r.kind === 'PRODUCTION_AREA') && r.isActive), [setupRecords]);

  // BOM Builder State
  const [bomProduct, setBomProduct] = useState('');
  const [bomUnit, setBomUnit] = useState('pcs');
  const [bomInstr, setBomInstr] = useState('');
  const [bomLines, setBomLines] = useState<ErpBomMaterialLine[]>([
    { materialName: '', qtyPerUnit: 1, unit: 'kg', expectedWastagePct: 2 },
  ]);
  const [compareBomId, setCompareBomId] = useState('');
  const [compareOrderId, setCompareOrderId] = useState('');

  // Machine / Production Line State
  const [machCode, setMachCode] = useState('');
  const [machName, setMachName] = useState('');
  const [machCap, setMachCap] = useState('');

  const handleSaveBom = async (e: React.FormEvent) => {
    e.preventDefault();
    const validLines = bomLines.filter((l) => l.materialName.trim() && l.qtyPerUnit > 0);
    if (!bomProduct.trim() || validLines.length === 0) {
      onNotify('Enter product name and at least one required material.');
      return;
    }
    await saveErpSetupRecord(
      uid, shop.id, null,
      {
        kind: 'BOM',
        code: bomProduct.trim().slice(0, 10).toUpperCase(),
        name: bomProduct.trim(),
        detailsJson: JSON.stringify({ outputUnit: bomUnit, instructions: bomInstr.trim(), materials: validLines }),
      },
      actor
    );
    setBomProduct('');
    setBomInstr('');
    setBomLines([{ materialName: '', qtyPerUnit: 1, unit: 'kg', expectedWastagePct: 2 }]);
    onNotify(`Saved BOM for "${bomProduct.trim()}"`);
  };

  const handleSaveMachine = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!machName.trim()) return;
    await saveErpSetupRecord(
      uid, shop.id, null,
      { kind: 'MACHINE', code: machCode.trim(), name: machName.trim(), detailsJson: JSON.stringify({ capacity: machCap.trim() }) },
      actor
    );
    setMachCode(''); setMachName(''); setMachCap('');
    onNotify(`Added production line/machine "${machName.trim()}"`);
  };

  const activeBomRec = boms.find((b) => b.id === compareBomId) || boms[0] || null;
  const activeOrder = jobOrders.find((j) => j.id === compareOrderId) || jobOrders[0] || null;
  const bomComparison = useMemo(() => {
    if (!activeBomRec || !activeOrder) return [];
    const cfg = parseBomConfig(activeBomRec);
    return computeBomComparison(cfg, activeOrder.plannedQty, jobLines.filter((l) => l.jobOrderId === activeOrder.id));
  }, [activeBomRec, activeOrder, jobLines]);

  return (
    <div className="col" style={{ gap: 14 }}>
      <div className="card row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
        <div>
          <h2 style={{ margin: 0, fontSize: 18, fontWeight: 900 }}>
            <Factory size={18} style={{ verticalAlign: -3, marginRight: 6, color: '#2563eb' }} />
            Production &amp; Bill of Materials (BOM)
          </h2>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
            Track Planned vs Actual production progress, configure Bill of Materials formulas, and register machines &amp; lines.
          </div>
        </div>
        <div className="chip-bar">
          <button type="button" className={tab === 'ORDERS' ? 'btn btn-primary btn-sm' : 'btn btn-outline btn-sm'} onClick={() => setTab('ORDERS')}>
            Production Orders ({jobOrders.length})
          </button>
          <button type="button" className={tab === 'BOM' ? 'btn btn-primary btn-sm' : 'btn btn-outline btn-sm'} onClick={() => setTab('BOM')}>
            <Layers size={14} /> Bill of Materials ({boms.length})
          </button>
          <button type="button" className={tab === 'MACHINES' ? 'btn btn-primary btn-sm' : 'btn btn-outline btn-sm'} onClick={() => setTab('MACHINES')}>
            <Cog size={14} /> Lines &amp; Machines ({machines.length})
          </button>
        </div>
      </div>

      {tab === 'ORDERS' && (
        <div className="card col" style={{ gap: 10 }}>
          <div style={{ fontWeight: 800, fontSize: 14.5 }}>Active &amp; Completed Production Progress</div>
          {jobOrders.length === 0 ? (
            <div style={{ padding: 24, textAlign: 'center', color: 'var(--text-subtle)' }}>No production orders yet. Create an order in the Orders section.</div>
          ) : (
            jobOrders.map((j) => {
              const v = computeJobVarianceSummary(j, jobLines.filter((l) => l.jobOrderId === j.id));
              const remaining = Math.max(0, j.plannedQty - v.producedQty);
              const pct = j.plannedQty > 0 ? Math.min(100, Math.round((v.producedQty / j.plannedQty) * 100)) : 0;
              return (
                <div key={j.id} style={{ padding: 12, borderRadius: 12, border: '1px solid var(--border)', background: 'var(--bg-soft)', display: 'flex', flexDirection: 'column', gap: 8 }}>
                  <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                    <div>
                      <strong style={{ fontSize: 15 }}>Order #{j.jobNumber}</strong>
                      <span style={{ fontSize: 12, color: 'var(--text-subtle)', marginLeft: 8 }}>
                        {j.batchOrBlendName || j.orderType} {j.productionAreaName ? `• Line: ${j.productionAreaName}` : ''} {j.supervisorName ? `• Lead: ${j.supervisorName}` : ''}
                      </span>
                    </div>
                    <span className="badge badge-blue" style={{ fontWeight: 800 }}>{formatOrderStatusLabel(j.status)} ({pct}%)</span>
                  </div>
                  <div style={{ height: 8, borderRadius: 99, background: 'rgba(15,23,42,0.08)', overflow: 'hidden' }}>
                    <div style={{ height: '100%', width: `${pct}%`, background: pct >= 100 ? '#059669' : '#2563eb', borderRadius: 99 }} />
                  </div>
                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(120px, 1fr))', gap: 8, fontSize: 12.5 }}>
                    <div><span style={{ color: 'var(--text-subtle)' }}>Planned:</span> <strong>{formatQty(j.plannedQty)} {j.unit}</strong></div>
                    <div><span style={{ color: 'var(--text-subtle)' }}>Produced:</span> <strong style={{ color: '#059669' }}>{formatQty(v.producedQty)} {j.unit}</strong></div>
                    <div><span style={{ color: 'var(--text-subtle)' }}>Remaining:</span> <strong>{formatQty(remaining)} {j.unit}</strong></div>
                    <div><span style={{ color: 'var(--text-subtle)' }}>Material Used:</span> <strong style={{ color: v.statusColor === 'RED' ? '#dc2626' : '#059669' }}>{formatQty(v.netConsumedQty)} {j.unit}</strong></div>
                  </div>
                </div>
              );
            })
          )}
        </div>
      )}

      {tab === 'BOM' && (
        <div className="col" style={{ gap: 14 }}>
          <form className="card col" style={{ gap: 10 }} onSubmit={handleSaveBom}>
            <div style={{ fontWeight: 800, fontSize: 14.5 }}>Define Product Bill of Materials (BOM)</div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 10 }}>
              <div>
                <label className="label">Finished Product Name *</label>
                <input className="input" required placeholder="e.g. Standard Product A" value={bomProduct} onChange={(e) => setBomProduct(e.target.value)} />
              </div>
              <div>
                <label className="label">Output Unit</label>
                <input className="input" placeholder="pcs / kg / box" value={bomUnit} onChange={(e) => setBomUnit(e.target.value)} />
              </div>
              <div>
                <label className="label">Production Instructions (Optional)</label>
                <input className="input" placeholder="Process notes..." value={bomInstr} onChange={(e) => setBomInstr(e.target.value)} />
              </div>
            </div>
            <div style={{ fontWeight: 700, fontSize: 12.5, color: 'var(--text-subtle)' }}>Required Materials per 1 Output Unit</div>
            {bomLines.map((line, idx) => (
              <div key={idx} style={{ display: 'grid', gridTemplateColumns: '2fr 1fr 1fr 1fr auto', gap: 8, alignItems: 'end' }}>
                <div>
                  <label className="label">Material</label>
                  <input
                    className="input"
                    list="erp-stock-items-list"
                    placeholder="Material name"
                    value={line.materialName}
                    onChange={(e) => {
                      const next = [...bomLines];
                      next[idx] = { ...next[idx], materialName: e.target.value };
                      setBomLines(next);
                    }}
                  />
                </div>
                <div>
                  <label className="label">Qty / Unit</label>
                  <input
                    className="input tnum"
                    type="number"
                    step="0.001"
                    value={line.qtyPerUnit}
                    onChange={(e) => {
                      const next = [...bomLines];
                      next[idx] = { ...next[idx], qtyPerUnit: parseFloat(e.target.value) || 0 };
                      setBomLines(next);
                    }}
                  />
                </div>
                <div>
                  <label className="label">Unit</label>
                  <input
                    className="input"
                    value={line.unit}
                    onChange={(e) => {
                      const next = [...bomLines];
                      next[idx] = { ...next[idx], unit: e.target.value };
                      setBomLines(next);
                    }}
                  />
                </div>
                <div>
                  <label className="label">Exp. Waste %</label>
                  <input
                    className="input tnum"
                    type="number"
                    step="0.1"
                    value={line.expectedWastagePct}
                    onChange={(e) => {
                      const next = [...bomLines];
                      next[idx] = { ...next[idx], expectedWastagePct: parseFloat(e.target.value) || 0 };
                      setBomLines(next);
                    }}
                  />
                </div>
                <button
                  type="button"
                  className="btn btn-outline btn-sm"
                  style={{ color: '#dc2626' }}
                  onClick={() => setBomLines(bomLines.filter((_, i) => i !== idx))}
                  disabled={bomLines.length <= 1}
                >
                  <Trash2 size={14} />
                </button>
              </div>
            ))}
            <datalist id="erp-stock-items-list">
              {items.filter((i) => !i.isArchived).map((i) => <option key={i.id} value={i.name} />)}
            </datalist>
            <div className="row-between">
              <button
                type="button"
                className="btn btn-outline btn-sm"
                onClick={() => setBomLines([...bomLines, { materialName: '', qtyPerUnit: 1, unit: 'kg', expectedWastagePct: 2 }])}
              >
                <Plus size={14} /> Add Material Row
              </button>
              <button type="submit" className="btn btn-primary btn-sm">Save BOM Formula</button>
            </div>
          </form>

          {/* BOM Standard vs Actual Comparison */}
          {boms.length > 0 && (
            <div className="card col" style={{ gap: 10 }}>
              <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                <div style={{ fontWeight: 800, fontSize: 14.5 }}>BOM Standard vs Actual Material Comparison</div>
                <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
                  <select className="input" style={{ width: 'auto' }} value={activeBomRec?.id || ''} onChange={(e) => setCompareBomId(e.target.value)}>
                    {boms.map((b) => <option key={b.id} value={b.id}>BOM: {b.name}</option>)}
                  </select>
                  {jobOrders.length > 0 && (
                    <select className="input" style={{ width: 'auto' }} value={activeOrder?.id || ''} onChange={(e) => setCompareOrderId(e.target.value)}>
                      {jobOrders.map((j) => <option key={j.id} value={j.id}>Order #{j.jobNumber} ({j.plannedQty} {j.unit})</option>)}
                    </select>
                  )}
                </div>
              </div>
              {bomComparison.length === 0 ? (
                <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>Create an order to compare expected BOM materials against actual issued quantities.</div>
              ) : (
                <div style={{ overflowX: 'auto' }}>
                  <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 12.5 }}>
                    <thead>
                      <tr style={{ background: '#0f172a', color: '#fff' }}>
                        <th style={{ padding: 8, textAlign: 'left' }}>Material</th>
                        <th style={{ padding: 8, textAlign: 'left' }}>Standard Required</th>
                        <th style={{ padding: 8, textAlign: 'left' }}>Max w/ Waste</th>
                        <th style={{ padding: 8, textAlign: 'left' }}>Actual Used</th>
                        <th style={{ padding: 8, textAlign: 'left' }}>Variance</th>
                        <th style={{ padding: 8, textAlign: 'left' }}>Status</th>
                      </tr>
                    </thead>
                    <tbody>
                      {bomComparison.map((row) => (
                        <tr key={row.materialName} style={{ borderBottom: '1px solid var(--border)' }}>
                          <td style={{ padding: 8, fontWeight: 700 }}>{row.materialName}</td>
                          <td style={{ padding: 8 }}>{formatQty(row.standardQty)} {row.unit}</td>
                          <td style={{ padding: 8 }}>{formatQty(row.expectedWithWastage)} {row.unit}</td>
                          <td style={{ padding: 8, fontWeight: 800 }}>{formatQty(row.actualUsedQty)} {row.unit}</td>
                          <td style={{ padding: 8 }}>{row.varianceQty >= 0 ? '+' : ''}{formatQty(row.varianceQty)} ({row.variancePct}%)</td>
                          <td style={{ padding: 8 }}>
                            <span
                              className="badge"
                              style={{
                                background: row.indicator === 'RED' ? '#fef2f2' : row.indicator === 'YELLOW' ? '#fffbeb' : '#ecfdf5',
                                color: row.indicator === 'RED' ? '#dc2626' : row.indicator === 'YELLOW' ? '#b45309' : '#047857',
                                fontWeight: 800,
                              }}
                            >
                              {row.indicator === 'RED' ? 'EXCESS' : row.indicator === 'YELLOW' ? 'ATTENTION' : 'ON TARGET'}
                            </span>
                          </td>
                        </tr>
                      ))}
                    </tbody>
                  </table>
                </div>
              )}
            </div>
          )}
        </div>
      )}

      {tab === 'MACHINES' && (
        <div className="col" style={{ gap: 12 }}>
          <form className="card" style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: 10, alignItems: 'end' }} onSubmit={handleSaveMachine}>
            <div><label className="label">Code</label><input className="input" placeholder="LINE-01 / MC-01" value={machCode} onChange={(e) => setMachCode(e.target.value)} /></div>
            <div><label className="label">Machine / Line / Workstation *</label><input className="input" required placeholder="e.g. Assembly Line 1" value={machName} onChange={(e) => setMachName(e.target.value)} /></div>
            <div><label className="label">Capacity / Notes</label><input className="input" placeholder="e.g. 500 units/day" value={machCap} onChange={(e) => setMachCap(e.target.value)} /></div>
            <button type="submit" className="btn btn-primary btn-sm"><Plus size={14} /> Add Machine / Line</button>
          </form>
          <div className="card col" style={{ gap: 8 }}>
            {machines.length === 0 ? (
              <div style={{ padding: 20, textAlign: 'center', color: 'var(--text-subtle)' }}>No machines or production lines registered yet.</div>
            ) : (
              machines.map((m) => (
                <div key={m.id} className="row-between" style={{ padding: '9px 12px', borderRadius: 10, background: 'var(--bg-soft)' }}>
                  <div>
                    <strong>{m.code ? `[${m.code}] ` : ''}{m.name}</strong>
                    <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{m.kind.replace(/_/g, ' ')}</div>
                  </div>
                  <button type="button" className="btn btn-outline btn-sm" style={{ color: '#dc2626' }} onClick={() => deleteErpSetupRecord(uid, shop.id, m, actor)}>
                    <Trash2 size={14} />
                  </button>
                </div>
              ))
            )}
          </div>
        </div>
      )}
    </div>
  );
};

// ============================================================================
// PURCHASING 6-STAGE WORKFLOW (PR -> Approval -> PO -> Received -> Inspected -> Invoiced)
// ============================================================================
export const ErpPurchasingPipelineView: React.FC<SharedProps> = ({
  uid, shop, settings, setupRecords, items, jobLines, actor, onNotify,
}) => {
  const cur = settings?.currency || shop.currency || 'LKR';
  const suppliers = useMemo(() => setupRecords.filter((r) => r.kind === 'SUPPLIER' && r.isActive), [setupRecords]);
  const poLines = useMemo(() => jobLines.filter((l) => l.lineCategory === 'PURCHASE_ORDER'), [jobLines]);

  const [stage, setStage] = useState<ErpJobLineStage>('PO_REQUEST');
  const [supplier, setSupplier] = useState('');
  const [itemId, setItemId] = useState('');
  const [itemName, setItemName] = useState('');
  const [qty, setQty] = useState('');
  const [unit, setUnit] = useState('pcs');
  const [unitCost, setUnitCost] = useState('');
  const [notes, setNotes] = useState('');

  const handleCreatePo = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!itemName.trim()) return;
    const picked = items.find((i) => i.id === itemId);
    await recordErpJobLine(
      uid, shop.id,
      {
        jobOrderId: '',
        jobNumber: '',
        lineCategory: 'PURCHASE_ORDER',
        stage,
        itemId: picked?.id || '',
        itemName: itemName.trim(),
        warehouseId: picked?.warehouseId || '',
        warehouseName: picked?.warehouseName || '',
        unit: unit || picked?.unit || 'pcs',
        eventDate: todayIsoDate(),
        qty: parseFloat(qty) || 0,
        unitCostCents: toCents(unitCost),
        approvalStatus: stage === 'PO_REQUEST' ? 'PENDING' : 'APPROVED',
        checkedOk: stage === 'PO_INSPECTED' || stage === 'PO_INVOICED',
        remarks: supplier ? `Supplier: ${supplier}${notes ? ` • ${notes}` : ''}` : notes,
        syncWarehouseStock: Boolean(picked && (stage === 'PO_RECEIVED' || stage === 'PO_ORDER')),
      },
      actor
    );
    setItemName(''); setQty(''); setUnitCost(''); setNotes('');
    onNotify(`Saved ${ERP_PURCHASE_PIPELINE.find((p) => p.stage === stage)?.label || 'Purchase Record'}`);
  };

  return (
    <div className="col" style={{ gap: 14 }}>
      <div className="card col" style={{ gap: 10 }}>
        <div>
          <h2 style={{ margin: 0, fontSize: 18, fontWeight: 900 }}>
            <ShoppingBag size={18} style={{ verticalAlign: -3, marginRight: 6, color: '#2563eb' }} />
            Purchasing Workflow
          </h2>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
            Purchase Request → Approval → Purchase Order → Goods Received → Inspection → Supplier Invoice
          </div>
        </div>
        <div className="chip-bar">
          {ERP_PURCHASE_PIPELINE.map((p) => {
            const cnt = poLines.filter((l) => l.stage === p.stage).length;
            return (
              <button key={p.stage} type="button" className={stage === p.stage ? 'btn btn-primary btn-sm' : 'btn btn-outline btn-sm'} onClick={() => setStage(p.stage)}>
                {p.label} ({cnt})
              </button>
            );
          })}
        </div>
      </div>

      <form className="card col" style={{ gap: 10 }} onSubmit={handleCreatePo}>
        <div style={{ fontWeight: 800, fontSize: 14 }}>New {ERP_PURCHASE_PIPELINE.find((p) => p.stage === stage)?.label}</div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(165px, 1fr))', gap: 10 }}>
          <div>
            <label className="label">Supplier</label>
            <input className="input" list="erp-suppliers-datalist" placeholder="Supplier name" value={supplier} onChange={(e) => setSupplier(e.target.value)} />
            <datalist id="erp-suppliers-datalist">{suppliers.map((s) => <option key={s.id} value={s.name} />)}</datalist>
          </div>
          <div>
            <label className="label">Stock Item (Optional)</label>
            <select
              className="input"
              value={itemId}
              onChange={(e) => {
                setItemId(e.target.value);
                const found = items.find((i) => i.id === e.target.value);
                if (found) { setItemName(found.name); setUnit(found.unit); if (found.unitCostCents) setUnitCost(formatPlain(found.unitCostCents)); }
              }}
            >
              <option value="">-- Type manually --</option>
              {items.filter((i) => !i.isArchived).map((i) => <option key={i.id} value={i.id}>{i.name} ({i.unit})</option>)}
            </select>
          </div>
          <div><label className="label">Material / Item *</label><input className="input" required value={itemName} onChange={(e) => setItemName(e.target.value)} /></div>
          <div><label className="label">Quantity *</label><input className="input tnum" type="number" step="0.001" required value={qty} onChange={(e) => setQty(e.target.value)} /></div>
          <div><label className="label">Unit</label><input className="input" value={unit} onChange={(e) => setUnit(e.target.value)} /></div>
          <div><label className="label">Unit Price ({cur})</label><input className="input tnum" type="number" step="0.01" value={unitCost} onChange={(e) => setUnitCost(e.target.value)} /></div>
          <div><label className="label">Invoice / Reference Note</label><input className="input" value={notes} onChange={(e) => setNotes(e.target.value)} /></div>
        </div>
        <button type="submit" className="btn btn-primary btn-sm" style={{ alignSelf: 'flex-end' }}><Plus size={14} /> Save Purchase Entry</button>
      </form>

      <div className="card col" style={{ gap: 8 }}>
        <div style={{ fontWeight: 800, fontSize: 14.5 }}>All Purchasing Records ({poLines.length})</div>
        {poLines.length === 0 ? (
          <div style={{ padding: 20, textAlign: 'center', color: 'var(--text-subtle)' }}>No purchasing records yet.</div>
        ) : (
          poLines.map((p) => (
            <div key={p.id} className="row-between" style={{ padding: '10px 12px', borderRadius: 10, background: 'var(--bg-soft)', flexWrap: 'wrap', gap: 8 }}>
              <div>
                <div className="row" style={{ gap: 8 }}>
                  <strong>{p.itemName}</strong>
                  <span className="badge badge-blue" style={{ fontSize: 10.5 }}>{ERP_PURCHASE_PIPELINE.find((x) => x.stage === p.stage)?.label || p.stage}</span>
                </div>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                  {p.eventDate} • Qty: {formatQty(p.qty)} {p.unit} • {p.remarks || 'No notes'}
                </div>
              </div>
              <strong style={{ color: '#2563eb' }}>{formatMoney(Math.round(p.qty * p.unitCostCents), cur)}</strong>
            </div>
          ))
        )}
      </div>
    </div>
  );
};

// ============================================================================
// CUSTOMERS DIRECTORY (Linked to Orders)
// ============================================================================
export const ErpCustomersView: React.FC<SharedProps> = ({
  uid, shop, settings, setupRecords, jobOrders, actor, onNotify,
}) => {
  const cur = settings?.currency || shop.currency || 'LKR';
  const customers = useMemo(() => setupRecords.filter((r) => r.kind === 'CUSTOMER' && r.isActive), [setupRecords]);
  const [name, setName] = useState('');
  const [phone, setPhone] = useState('');
  const [address, setAddress] = useState('');

  const handleAdd = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!name.trim()) return;
    await saveErpSetupRecord(
      uid, shop.id, null,
      { kind: 'CUSTOMER', code: phone.trim(), name: name.trim(), detailsJson: JSON.stringify({ phone: phone.trim(), address: address.trim() }) },
      actor
    );
    setName(''); setPhone(''); setAddress('');
    onNotify(`Added customer "${name.trim()}"`);
  };

  return (
    <div className="col" style={{ gap: 14 }}>
      <div className="card">
        <h2 style={{ margin: 0, fontSize: 18, fontWeight: 900 }}>
          <Users size={18} style={{ verticalAlign: -3, marginRight: 6, color: '#2563eb' }} />
          Customers ({customers.length})
        </h2>
        <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>Manage manufacturing customers and review linked production orders.</div>
      </div>
      <form className="card" style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 10, alignItems: 'end' }} onSubmit={handleAdd}>
        <div><label className="label">Customer / Company Name *</label><input className="input" required value={name} onChange={(e) => setName(e.target.value)} /></div>
        <div><label className="label">Contact Phone</label><input className="input" value={phone} onChange={(e) => setPhone(e.target.value)} /></div>
        <div><label className="label">Address / Notes</label><input className="input" value={address} onChange={(e) => setAddress(e.target.value)} /></div>
        <button type="submit" className="btn btn-primary btn-sm"><Plus size={14} /> Add Customer</button>
      </form>
      <div className="card col" style={{ gap: 8 }}>
        {customers.length === 0 ? (
          <div style={{ padding: 20, textAlign: 'center', color: 'var(--text-subtle)' }}>No customers registered yet.</div>
        ) : (
          customers.map((c) => {
            const linked = jobOrders.filter((j) => j.customerOrRef.trim().toLowerCase() === c.name.trim().toLowerCase());
            const totalRev = linked.reduce((a, j) => a + (j.orderRevenueCents || 0), 0);
            return (
              <div key={c.id} className="row-between" style={{ padding: '10px 12px', borderRadius: 10, background: 'var(--bg-soft)', flexWrap: 'wrap', gap: 8 }}>
                <div>
                  <strong>{c.name}</strong> {c.code && <span style={{ fontSize: 12, color: 'var(--text-subtle)' }}>• {c.code}</span>}
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                    Linked Orders: {linked.length} {totalRev > 0 ? `• Total Sales Value: ${formatMoney(totalRev, cur)}` : ''}
                  </div>
                </div>
                <button type="button" className="btn btn-outline btn-sm" style={{ color: '#dc2626' }} onClick={() => deleteErpSetupRecord(uid, shop.id, c, actor)}>
                  <Trash2 size={14} />
                </button>
              </div>
            );
          })
        )}
      </div>
    </div>
  );
};

// ============================================================================
// EMPLOYEES, DEPARTMENTS & 9-ROLE ACCESS CONTROL MATRIX
// ============================================================================
export const ErpEmployeesAndRolesView: React.FC<SharedProps> = ({
  uid, shop, setupRecords, actor, onNotify,
}) => {
  const employees = useMemo(() => setupRecords.filter((r) => r.kind === 'EMPLOYEE' && r.isActive), [setupRecords]);
  const departments = useMemo(() => setupRecords.filter((r) => r.kind === 'DEPARTMENT' && r.isActive), [setupRecords]);
  const [empName, setEmpName] = useState('');
  const [empRole, setEmpRole] = useState('Employee');
  const [empDept, setEmpDept] = useState('');

  const handleAddEmp = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!empName.trim()) return;
    await saveErpSetupRecord(
      uid, shop.id, null,
      { kind: 'EMPLOYEE', code: empRole, name: empName.trim(), detailsJson: JSON.stringify({ role: empRole, department: empDept.trim() }) },
      actor
    );
    setEmpName(''); setEmpDept('');
    onNotify(`Added employee "${empName.trim()}" (${empRole})`);
  };

  return (
    <div className="col" style={{ gap: 14 }}>
      <div className="card">
        <h2 style={{ margin: 0, fontSize: 18, fontWeight: 900 }}>
          <UserCheck size={18} style={{ verticalAlign: -3, marginRight: 6, color: '#2563eb' }} />
          Employees, Departments &amp; Role Permissions
        </h2>
        <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>Assign manufacturing roles so each employee accesses only permitted functions.</div>
      </div>

      <form className="card" style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 10, alignItems: 'end' }} onSubmit={handleAddEmp}>
        <div><label className="label">Employee Name *</label><input className="input" required value={empName} onChange={(e) => setEmpName(e.target.value)} /></div>
        <div>
          <label className="label">Role</label>
          <select className="input" value={empRole} onChange={(e) => setEmpRole(e.target.value)}>
            {ERP_ROLE_PERMISSION_PRESETS.map((r) => <option key={r.id} value={r.name}>{r.name}</option>)}
          </select>
        </div>
        <div>
          <label className="label">Department</label>
          <input className="input" list="erp-dept-list" placeholder="e.g. Production / Warehouse" value={empDept} onChange={(e) => setEmpDept(e.target.value)} />
          <datalist id="erp-dept-list">{departments.map((d) => <option key={d.id} value={d.name} />)}</datalist>
        </div>
        <button type="submit" className="btn btn-primary btn-sm"><Plus size={14} /> Add Employee</button>
      </form>

      <div className="card col" style={{ gap: 8 }}>
        <div style={{ fontWeight: 800, fontSize: 14.5 }}>Active Employees ({employees.length})</div>
        {employees.length === 0 ? (
          <div style={{ padding: 16, textAlign: 'center', color: 'var(--text-subtle)' }}>No employees added yet.</div>
        ) : (
          employees.map((e) => (
            <div key={e.id} className="row-between" style={{ padding: '9px 12px', borderRadius: 10, background: 'var(--bg-soft)' }}>
              <div>
                <strong>{e.name}</strong> <span className="badge badge-blue" style={{ marginLeft: 6, fontSize: 10.5 }}>{e.code || 'Employee'}</span>
              </div>
              <button type="button" className="btn btn-outline btn-sm" style={{ color: '#dc2626' }} onClick={() => deleteErpSetupRecord(uid, shop.id, e, actor)}>
                <Trash2 size={14} />
              </button>
            </div>
          ))
        )}
      </div>

      <div className="card col" style={{ gap: 8 }}>
        <div style={{ fontWeight: 800, fontSize: 14.5 }}>Role-Based Access Control Reference (9 Enterprise Roles)</div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(230px, 1fr))', gap: 8 }}>
          {ERP_ROLE_PERMISSION_PRESETS.map((r) => (
            <div key={r.id} style={{ padding: 10, borderRadius: 10, border: '1px solid var(--border)', background: 'var(--bg-soft)' }}>
              <div style={{ fontWeight: 800, fontSize: 13 }}>{r.name}</div>
              <div style={{ fontSize: 11.5, color: 'var(--text-subtle)', marginTop: 2 }}>{r.scope}</div>
            </div>
          ))}
        </div>
      </div>
    </div>
  );
};

// ============================================================================
// ORDER CLOSING VERIFICATION CHECKLIST BANNER (Reusable)
// ============================================================================
export const OrderClosingChecklistModal: React.FC<{
  orderNo: string;
  checks: { key: string; label: string; passed: boolean; detail: string; required: boolean }[];
  onConfirmClose: () => void;
  onCancel: () => void;
}> = ({ orderNo, checks, onConfirmClose, onCancel }) => {
  const requiredAllOk = checks.filter((c) => c.required).every((c) => c.passed);
  return (
    <div className="modal-backdrop" onClick={onCancel}>
      <div className="card col" style={{ width: 'min(480px, 94vw)', gap: 12, padding: 18 }} onClick={(e) => e.stopPropagation()}>
        <div className="row" style={{ gap: 8 }}>
          <ClipboardCheck size={20} color="#2563eb" />
          <h3 style={{ margin: 0, fontSize: 17, fontWeight: 900 }}>Order Closing Checklist — #{orderNo}</h3>
        </div>
        <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
          Verify completion, materials, returns, quality approval and final costing before permanently closing this order.
        </div>
        <div className="col" style={{ gap: 8 }}>
          {checks.map((c) => (
            <div
              key={c.key}
              className="row-between"
              style={{
                padding: '9px 11px',
                borderRadius: 10,
                background: c.passed ? '#ecfdf5' : c.required ? '#fef2f2' : '#fffbeb',
                border: `1px solid ${c.passed ? '#a7f3d0' : c.required ? '#fecaca' : '#fde68a'}`,
                gap: 10,
              }}
            >
              <div className="row" style={{ gap: 8 }}>
                {c.passed ? <CheckCircle2 size={16} color="#059669" /> : <AlertTriangle size={16} color={c.required ? '#dc2626' : '#d97706'} />}
                <div>
                  <div style={{ fontWeight: 800, fontSize: 13 }}>{c.label}{c.required ? ' *' : ''}</div>
                  <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{c.detail}</div>
                </div>
              </div>
              <span className="badge" style={{ fontSize: 10.5, fontWeight: 800, background: c.passed ? '#059669' : c.required ? '#dc2626' : '#d97706', color: '#fff' }}>
                {c.passed ? 'DONE' : c.required ? 'REQUIRED' : 'REVIEW'}
              </span>
            </div>
          ))}
        </div>
        <div className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>
          <button type="button" className="btn btn-outline btn-sm" onClick={onCancel}>Cancel</button>
          <button
            type="button"
            className="btn btn-primary btn-sm"
            style={{ background: '#0f172a', borderColor: '#0f172a' }}
            disabled={!requiredAllOk}
            onClick={onConfirmClose}
          >
            Confirm &amp; Close Order
          </button>
        </div>
      </div>
    </div>
  );
};
