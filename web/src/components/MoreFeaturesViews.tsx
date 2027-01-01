import React, { useMemo, useState } from 'react';
import {
  Plus,
  Trash2,
  Download,
  Store,
  ArrowRightLeft,
  Calendar,
  Users,
  CheckCircle2,
  Building2,
  Activity,
  DollarSign,
  Wallet,
  PackagePlus,
  Share2,
  FileText,
  FileSpreadsheet,
  BarChart3,
} from 'lucide-react';
import type {
  AuditLogDoc,
  BatchDoc,
  BranchDoc,
  CashDrawerEntryDoc,
  CustomerDoc,
  ExpenseDoc,
  ProductDoc,
  PurchaseDoc,
  SaleDoc,
  ShopDoc,
  StaffDoc,
  StockTransferDoc,
  SupplierDoc,
} from '../types';
import { formatDateTime, formatMoney, formatPlain, formatQty, makeId, toCents } from '../utils';
import {
  CATEGORY_CHART_COLORS,
  buildWhatsAppCategorySummary,
  computeWebCategoryReport,
  printCategoryReportPdf,
} from '../reportAnalytics';
import { downloadCategoryReportExcel } from '../xlsxCodec';

// =========================================================================
// 1. SUPPLIERS & PURCHASES (STOCK-IN)
// =========================================================================
export const SuppliersPurchasesView: React.FC<{
  shop: ShopDoc;
  uid: string;
  suppliers: SupplierDoc[];
  purchases: PurchaseDoc[];
  products: ProductDoc[];
  onSaveSupplier: (s: SupplierDoc) => Promise<void>;
  onCreatePurchase: (
    supplier: SupplierDoc,
    totalCents: number,
    paidCents: number,
    notes: string,
    receiveProduct?: { product: ProductDoc; qty: number; costCents: number } | null
  ) => Promise<void>;
  onNotify: (msg: string) => void;
}> = ({ shop, uid, suppliers, purchases, products, onSaveSupplier, onCreatePurchase, onNotify }) => {
  const [subTab, setSubTab] = useState<'suppliers' | 'purchases'>('suppliers');
  const [supName, setSupName] = useState('');
  const [supPhone, setSupPhone] = useState('');
  const [supAddr, setSupAddr] = useState('');

  // Purchase Order form
  const [poSupId, setPoSupId] = useState('');
  const [poProdId, setPoProdId] = useState('');
  const [poQty, setPoQty] = useState('10');
  const [poTotal, setPoTotal] = useState('');
  const [poPaid, setPoPaid] = useState('');
  const [poNotes, setPoNotes] = useState('');

  const cur = shop.currency || 'LKR';
  const activeSups = suppliers.filter((s) => !s.isDeleted);
  const activeProds = products.filter((p) => !p.isDeleted);

  return (
    <div className="col" style={{ gap: 12 }}>
      <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Suppliers &amp; Purchases</h2>
      <div className="chip-bar">
        <button className={`chip ${subTab === 'suppliers' ? 'active' : ''}`} onClick={() => setSubTab('suppliers')}>
          Suppliers ({activeSups.length})
        </button>
        <button className={`chip ${subTab === 'purchases' ? 'active' : ''}`} onClick={() => setSubTab('purchases')}>
          Purchase Orders ({purchases.length})
        </button>
      </div>

      {subTab === 'suppliers' ? (
        <>
          <div className="card col" style={{ gap: 8 }}>
            <div style={{ fontWeight: 800 }}>Add Supplier</div>
            <div className="grid-2">
              <input className="input" placeholder="Supplier / Company Name *" value={supName} onChange={(e) => setSupName(e.target.value)} />
              <input className="input" placeholder="Phone" value={supPhone} onChange={(e) => setSupPhone(e.target.value)} />
            </div>
            <input className="input" placeholder="Address (optional)" value={supAddr} onChange={(e) => setSupAddr(e.target.value)} />
            <button
              className="btn btn-primary"
              onClick={async () => {
                if (!supName.trim()) return onNotify('Enter supplier name');
                await onSaveSupplier({
                  id: makeId('sup'),
                  shopId: shop.id,
                  ownerUid: uid,
                  name: supName.trim(),
                  phone: supPhone.trim(),
                  address: supAddr.trim(),
                  totalPurchasedCents: 0,
                  totalPaidCents: 0,
                  outstandingCents: 0,
                  isDeleted: false,
                  updatedAt: Date.now(),
                });
                setSupName('');
                setSupPhone('');
                setSupAddr('');
                onNotify('Supplier saved ✓');
              }}
            >
              <Plus size={15} /> Save Supplier
            </button>
          </div>

          {activeSups.length === 0 ? (
            <div className="card" style={{ textAlign: 'center', color: 'var(--text-subtle)' }}>No suppliers yet.</div>
          ) : (
            activeSups.map((s) => (
              <div key={s.id} className="card row-between" style={{ flexWrap: 'wrap' }}>
                <div>
                  <div style={{ fontWeight: 800, fontSize: 15 }}>{s.name}</div>
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                    {s.phone || 'No phone'} • Purchased: {formatMoney(s.totalPurchasedCents, cur)}
                  </div>
                </div>
                <div className="row" style={{ gap: 8 }}>
                  <div style={{ textAlign: 'right' }}>
                    <div className="tnum" style={{ fontWeight: 800, color: s.outstandingCents > 0 ? 'var(--rose)' : 'var(--emerald)' }}>
                      Due: {formatMoney(s.outstandingCents, cur)}
                    </div>
                  </div>
                  {s.outstandingCents > 0 && (
                    <button
                      className="btn btn-outline btn-sm"
                      onClick={async () => {
                        await onSaveSupplier({ ...s, totalPaidCents: s.totalPaidCents + s.outstandingCents, outstandingCents: 0 });
                        onNotify(`Paid supplier ${s.name} ✓`);
                      }}
                    >
                      Mark Paid
                    </button>
                  )}
                  <button
                    className="btn btn-outline btn-sm"
                    style={{ color: 'var(--rose)' }}
                    onClick={() => onSaveSupplier({ ...s, isDeleted: true })}
                  >
                    <Trash2 size={13} />
                  </button>
                </div>
              </div>
            ))
          )}
        </>
      ) : (
        <>
          <div className="card col" style={{ gap: 8 }}>
            <div style={{ fontWeight: 800 }}>Receive Stock / Purchase Order</div>
            <select className="select" value={poSupId} onChange={(e) => setPoSupId(e.target.value)}>
              <option value="">Select Supplier *</option>
              {activeSups.map((s) => (
                <option key={s.id} value={s.id}>{s.name}</option>
              ))}
            </select>
            <div className="grid-2">
              <select className="select" value={poProdId} onChange={(e) => setPoProdId(e.target.value)}>
                <option value="">Product to Add Stock (Optional)</option>
                {activeProds.map((p) => (
                  <option key={p.id} value={p.id}>{p.name} ({formatQty(p.stockQty)} {p.unit})</option>
                ))}
              </select>
              <input className="input tnum" type="number" placeholder="Qty Received" value={poQty} onChange={(e) => setPoQty(e.target.value)} />
            </div>
            <div className="grid-2">
              <input className="input tnum" type="number" placeholder={`Total Bill (${cur}) *`} value={poTotal} onChange={(e) => setPoTotal(e.target.value)} />
              <input className="input tnum" type="number" placeholder={`Paid Now (${cur})`} value={poPaid} onChange={(e) => setPoPaid(e.target.value)} />
            </div>
            <input className="input" placeholder="Notes / Invoice Ref" value={poNotes} onChange={(e) => setPoNotes(e.target.value)} />
            <button
              className="btn btn-primary"
              onClick={async () => {
                const sup = activeSups.find((x) => x.id === poSupId);
                if (!sup) return onNotify('Select a supplier first');
                const tot = toCents(poTotal);
                if (tot <= 0) return onNotify('Enter valid purchase total');
                const paid = poPaid ? toCents(poPaid) : tot;
                const prod = activeProds.find((p) => p.id === poProdId);
                const qty = Math.max(0, parseFloat(poQty) || 0);
                await onCreatePurchase(
                  sup,
                  tot,
                  paid,
                  poNotes || (prod ? `${prod.name} × ${qty}` : 'Stock purchase'),
                  prod && qty > 0 ? { product: prod, qty, costCents: Math.round(tot / qty) } : null
                );
                setPoTotal('');
                setPoPaid('');
                setPoNotes('');
                onNotify('Purchase recorded & stock updated ✓');
              }}
            >
              <PackagePlus size={15} /> Confirm Purchase &amp; Add Stock
            </button>
          </div>

          {purchases.map((po) => (
            <div key={po.id} className="card col" style={{ gap: 4 }}>
              <div className="row-between">
                <strong>{po.purchaseNumber}</strong>
                <span className="badge badge-emerald">{po.status}</span>
              </div>
              <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                {po.supplierName} • {formatDateTime(po.createdAt)}
              </div>
              {po.notes && <div style={{ fontSize: 12.5 }}>{po.notes}</div>}
              <div className="row-between">
                <strong className="tnum" style={{ color: 'var(--blue)' }}>{formatMoney(po.totalCents, cur)}</strong>
                <span className="tnum" style={{ fontSize: 12, color: po.outstandingCents > 0 ? 'var(--rose)' : 'var(--emerald)', fontWeight: 700 }}>
                  {po.outstandingCents > 0 ? `Due: ${formatMoney(po.outstandingCents, cur)}` : 'Paid ✓'}
                </span>
              </div>
            </div>
          ))}
        </>
      )}
    </div>
  );
};

// =========================================================================
// 2. CASH DRAWER & EXPENSES
// =========================================================================
export const CashDrawerExpensesView: React.FC<{
  shop: ShopDoc;
  sales: SaleDoc[];
  expenses: ExpenseDoc[];
  drawerEntries: CashDrawerEntryDoc[];
  onAddExpense: (cat: ExpenseDoc['category'], desc: string, amtCents: number, deduct: boolean) => Promise<void>;
  onDeleteExpense: (id: string) => Promise<void>;
  onAddDrawerEntry: (sessionId: string, type: CashDrawerEntryDoc['type'], amtCents: number, reason: string) => Promise<void>;
  onNotify: (msg: string) => void;
}> = ({ shop, sales, expenses, drawerEntries, onAddExpense, onDeleteExpense, onAddDrawerEntry, onNotify }) => {
  const [tab, setTab] = useState<'drawer' | 'expenses'>('drawer');
  const [shiftState, setShiftState] = useState<{ open: boolean; sessionId: string; floatCents: number; openedAt: number }>(() => {
    try {
      const raw = localStorage.getItem(`zelvo_shift_${shop.id}`);
      if (raw) return JSON.parse(raw);
    } catch {
      // ignore
    }
    return { open: false, sessionId: '', floatCents: 0, openedAt: 0 };
  });
  const [floatStr, setFloatStr] = useState('5000');
  const [moveType, setMoveType] = useState<'CASH_IN' | 'CASH_OUT'>('CASH_IN');
  const [moveAmt, setMoveAmt] = useState('');
  const [moveReason, setMoveReason] = useState('');

  const [expCat, setExpCat] = useState<ExpenseDoc['category']>('OTHER');
  const [expAmt, setExpAmt] = useState('');
  const [expDesc, setExpDesc] = useState('');
  const [deduct, setDeduct] = useState(true);

  const cur = shop.currency || 'LKR';
  const startOfDay = new Date().setHours(0, 0, 0, 0);
  const todayCashSales = sales
    .filter((s) => s.createdAt >= (shiftState.open ? shiftState.openedAt : startOfDay) && s.status !== 'CANCELLED')
    .reduce((sum, s) => sum + s.cashPaidCents - s.changeAmountCents, 0);

  const sessionEntries = shiftState.open
    ? drawerEntries.filter((e) => e.sessionId === shiftState.sessionId)
    : drawerEntries.filter((e) => e.createdAt >= startOfDay);

  const cashInTotal = sessionEntries.filter((e) => e.type === 'CASH_IN').reduce((s, e) => s + e.amountCents, 0);
  const cashOutTotal = sessionEntries.filter((e) => e.type !== 'CASH_IN').reduce((s, e) => s + e.amountCents, 0);
  const expectedCash = shiftState.floatCents + todayCashSales + cashInTotal - cashOutTotal;

  const saveShift = (next: typeof shiftState) => {
    setShiftState(next);
    try {
      localStorage.setItem(`zelvo_shift_${shop.id}`, JSON.stringify(next));
    } catch {
      // ignore
    }
  };

  return (
    <div className="col" style={{ gap: 12 }}>
      <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Cash Drawer &amp; Expenses</h2>
      <div className="chip-bar">
        <button className={`chip ${tab === 'drawer' ? 'active' : ''}`} onClick={() => setTab('drawer')}>
          <DollarSign size={13} style={{ verticalAlign: 'middle', marginRight: 4 }} />
          Cash Drawer {shiftState.open ? '(OPEN)' : ''}
        </button>
        <button className={`chip ${tab === 'expenses' ? 'active' : ''}`} onClick={() => setTab('expenses')}>
          <Wallet size={13} style={{ verticalAlign: 'middle', marginRight: 4 }} />
          Expenses ({expenses.length})
        </button>
      </div>

      {tab === 'drawer' ? (
        <>
          <div className="hero-card col" style={{ gap: 6 }}>
            <div className="row-between">
              <span style={{ fontSize: 12.5, opacity: 0.85 }}>Expected Cash in Drawer</span>
              <span className="badge" style={{ background: shiftState.open ? '#10b981' : '#64748b', color: '#fff' }}>
                {shiftState.open ? 'SHIFT OPEN' : 'SHIFT CLOSED'}
              </span>
            </div>
            <div className="tnum" style={{ fontSize: 28, fontWeight: 900 }}>{formatMoney(expectedCash, cur)}</div>
            <div style={{ fontSize: 12, opacity: 0.88 }}>
              Float: {formatMoney(shiftState.floatCents, cur)} • Cash Sales: {formatMoney(todayCashSales, cur)} • In: +{formatMoney(cashInTotal, cur)} • Out: -{formatMoney(cashOutTotal, cur)}
            </div>
          </div>

          {!shiftState.open ? (
            <div className="card col" style={{ gap: 8 }}>
              <div style={{ fontWeight: 800 }}>Open Cash Drawer Shift</div>
              <input className="input tnum" type="number" placeholder={`Opening Cash Float (${cur})`} value={floatStr} onChange={(e) => setFloatStr(e.target.value)} />
              <button
                className="btn btn-emerald"
                onClick={() => {
                  saveShift({ open: true, sessionId: makeId('shf'), floatCents: toCents(floatStr), openedAt: Date.now() });
                  onNotify('Cash drawer shift opened ✓');
                }}
              >
                Open Shift Now
              </button>
            </div>
          ) : (
            <div className="card col" style={{ gap: 8 }}>
              <div className="row-between">
                <div style={{ fontWeight: 800 }}>Cash In / Cash Out</div>
                <button
                  className="btn btn-rose btn-sm"
                  onClick={() => {
                    saveShift({ open: false, sessionId: '', floatCents: 0, openedAt: 0 });
                    onNotify(`Shift closed! Final expected cash: ${formatMoney(expectedCash, cur)}`);
                  }}
                >
                  Close Shift
                </button>
              </div>
              <div className="chip-bar">
                <button className={`chip ${moveType === 'CASH_IN' ? 'active' : ''}`} onClick={() => setMoveType('CASH_IN')}>+ Cash In</button>
                <button className={`chip ${moveType === 'CASH_OUT' ? 'active' : ''}`} onClick={() => setMoveType('CASH_OUT')}>- Cash Out</button>
              </div>
              <div className="grid-2">
                <input className="input tnum" type="number" placeholder={`Amount (${cur})`} value={moveAmt} onChange={(e) => setMoveAmt(e.target.value)} />
                <input className="input" placeholder="Reason" value={moveReason} onChange={(e) => setMoveReason(e.target.value)} />
              </div>
              <button
                className="btn btn-primary"
                onClick={async () => {
                  const amt = toCents(moveAmt);
                  if (amt <= 0) return onNotify('Enter valid amount');
                  await onAddDrawerEntry(shiftState.sessionId, moveType, amt, moveReason || moveType);
                  setMoveAmt('');
                  setMoveReason('');
                  onNotify('Cash movement recorded ✓');
                }}
              >
                Save Movement
              </button>
            </div>
          )}

          {sessionEntries.slice(0, 30).map((e) => (
            <div key={e.id} className="card row-between">
              <div>
                <div style={{ fontWeight: 700 }}>{e.reason}</div>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{e.type} • {formatDateTime(e.createdAt)}</div>
              </div>
              <strong className="tnum" style={{ color: e.type === 'CASH_IN' ? 'var(--emerald)' : 'var(--rose)' }}>
                {e.type === 'CASH_IN' ? '+' : '-'}{formatMoney(e.amountCents, cur)}
              </strong>
            </div>
          ))}
        </>
      ) : (
        <>
          <div className="card col" style={{ gap: 8 }}>
            <div style={{ fontWeight: 800 }}>Record Shop Expense</div>
            <div className="grid-2">
              <select className="select" value={expCat} onChange={(e) => setExpCat(e.target.value as ExpenseDoc['category'])}>
                {(['RENT', 'UTILITIES', 'SALARY', 'TRANSPORT', 'SUPPLIES', 'MAINTENANCE', 'OTHER'] as const).map((c) => (
                  <option key={c} value={c}>{c}</option>
                ))}
              </select>
              <input className="input tnum" type="number" placeholder={`Amount (${cur})`} value={expAmt} onChange={(e) => setExpAmt(e.target.value)} />
            </div>
            <input className="input" placeholder="Description (e.g. Electricity bill)" value={expDesc} onChange={(e) => setExpDesc(e.target.value)} />
            <label className="row" style={{ fontSize: 13, cursor: 'pointer' }}>
              <input type="checkbox" checked={deduct} onChange={(e) => setDeduct(e.target.checked)} />
              Deduct from cash drawer
            </label>
            <button
              className="btn btn-primary"
              onClick={async () => {
                const cents = toCents(expAmt);
                if (cents <= 0) return onNotify('Enter valid amount');
                await onAddExpense(expCat, expDesc || expCat, cents, deduct);
                if (deduct && shiftState.open) {
                  await onAddDrawerEntry(shiftState.sessionId, 'EXPENSE', cents, expDesc || expCat);
                }
                setExpAmt('');
                setExpDesc('');
                onNotify('Expense saved ✓');
              }}
            >
              Add Expense
            </button>
          </div>
          {expenses.slice(0, 60).map((ex) => (
            <div key={ex.id} className="card row-between">
              <div>
                <div style={{ fontWeight: 700 }}>{ex.description || ex.category}</div>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{ex.category} • {formatDateTime(ex.createdAt)}</div>
              </div>
              <div className="row" style={{ gap: 8 }}>
                <strong className="tnum" style={{ color: 'var(--rose)' }}>{formatMoney(ex.amountCents, cur)}</strong>
                <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => onDeleteExpense(ex.id)}>
                  <Trash2 size={13} />
                </button>
              </div>
            </div>
          ))}
        </>
      )}
    </div>
  );
};

// =========================================================================
// 3. CATEGORY-WISE EXECUTIVE REPORTS (CHART + TABLE + WHATSAPP / PDF / EXCEL)
// =========================================================================
function toDateInputValue(d: Date): string {
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

function parseLocalDateStart(ymd: string): number {
  const [y, m, d] = ymd.split('-').map((x) => parseInt(x, 10));
  if (!y || !m || !d) return new Date().setHours(0, 0, 0, 0);
  return new Date(y, m - 1, d, 0, 0, 0, 0).getTime();
}

function parseLocalDateEnd(ymd: string): number {
  const [y, m, d] = ymd.split('-').map((x) => parseInt(x, 10));
  if (!y || !m || !d) return new Date().setHours(23, 59, 59, 999);
  return new Date(y, m - 1, d, 23, 59, 59, 999).getTime();
}

export const ReportsView: React.FC<{
  shop: ShopDoc;
  sales: SaleDoc[];
  expenses: ExpenseDoc[];
  products: ProductDoc[];
  customers: CustomerDoc[];
  onNotify: (msg: string) => void;
}> = ({ shop, sales, expenses, products, customers, onNotify }) => {
  const todayStr = useMemo(() => toDateInputValue(new Date()), []);
  const monthStartStr = useMemo(() => {
    const d = new Date();
    d.setDate(1);
    return toDateInputValue(d);
  }, []);

  const [mode, setMode] = useState<'TODAY' | 'YESTERDAY' | '7D' | 'MONTH' | 'ALL' | 'DAY' | 'RANGE'>('MONTH');
  const [singleDay, setSingleDay] = useState(todayStr);
  const [fromDate, setFromDate] = useState(monthStartStr);
  const [toDate, setToDate] = useState(todayStr);
  const [subTab, setSubTab] = useState<'CATEGORY' | 'PL' | 'TOP'>('CATEGORY');
  const cur = shop.currency || 'LKR';

  const { startMs, endMs, periodLabel } = useMemo(() => {
    const now = new Date();
    const todayStart = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 0, 0, 0, 0).getTime();
    const todayEnd = new Date(now.getFullYear(), now.getMonth(), now.getDate(), 23, 59, 59, 999).getTime();

    if (mode === 'TODAY') return { startMs: todayStart, endMs: todayEnd, periodLabel: `Today (${todayStr})` };
    if (mode === 'YESTERDAY') {
      const y = new Date(now);
      y.setDate(y.getDate() - 1);
      const ys = toDateInputValue(y);
      return { startMs: parseLocalDateStart(ys), endMs: parseLocalDateEnd(ys), periodLabel: `Yesterday (${ys})` };
    }
    if (mode === '7D') {
      const s = new Date(now);
      s.setDate(s.getDate() - 6);
      const ss = toDateInputValue(s);
      return { startMs: parseLocalDateStart(ss), endMs: todayEnd, periodLabel: `Last 7 Days (${ss} → ${todayStr})` };
    }
    if (mode === 'MONTH') {
      return { startMs: parseLocalDateStart(monthStartStr), endMs: todayEnd, periodLabel: `This Month (${monthStartStr} → ${todayStr})` };
    }
    if (mode === 'DAY') {
      return { startMs: parseLocalDateStart(singleDay), endMs: parseLocalDateEnd(singleDay), periodLabel: singleDay };
    }
    if (mode === 'RANGE') {
      const lo = Math.min(parseLocalDateStart(fromDate), parseLocalDateStart(toDate));
      const hi = Math.max(parseLocalDateEnd(fromDate), parseLocalDateEnd(toDate));
      return { startMs: lo, endMs: hi, periodLabel: `${fromDate} → ${toDate}` };
    }
    return { startMs: 0, endMs: Number.MAX_SAFE_INTEGER, periodLabel: 'All Time' };
  }, [mode, singleDay, fromDate, toDate, todayStr, monthStartStr]);

  const report = useMemo(
    () => computeWebCategoryReport(periodLabel, startMs, endMs, sales, products, expenses),
    [periodLabel, startMs, endMs, sales, products, expenses]
  );

  const inventoryStats = useMemo(() => {
    const activeProds = products.filter((p) => !p.isDeleted);
    return {
      stockCostVal: activeProds.reduce((s, p) => s + Math.max(0, p.stockQty) * p.purchasePriceCents, 0),
      stockRetailVal: activeProds.reduce((s, p) => s + Math.max(0, p.stockQty) * p.sellingPriceCents, 0),
      topSelling: [...activeProds].filter((p) => p.soldCount > 0).sort((a, b) => b.soldCount - a.soldCount).slice(0, 12),
      totalCustDue: customers.filter((c) => !c.isDeleted).reduce((s, c) => s + c.outstandingCents, 0),
    };
  }, [products, customers]);

  const maxCatRev = Math.max(1, ...report.categories.map((c) => c.revenueCents));

  const shareWhatsApp = () => {
    const text = buildWhatsAppCategorySummary(shop, report);
    window.open(`https://wa.me/?text=${encodeURIComponent(text)}`, '_blank', 'noopener,noreferrer');
  };

  const exportPdf = () => {
    printCategoryReportPdf(shop, report);
    onNotify('PDF print view opened — choose Save as PDF ✓');
  };

  const exportExcel = () => {
    downloadCategoryReportExcel(shop, report);
    onNotify(`Downloaded Excel Report (.xlsx) for ${report.periodLabel} ✓`);
  };

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
        <div>
          <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Category Reports &amp; Analytics</h2>
          <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{periodLabel}</div>
        </div>
      </div>

      {/* Date Filter Card: Quick Presets + Single Day + Date Range + WhatsApp/PDF/Excel */}
      <div className="card col" style={{ gap: 10 }}>
        <div className="chip-bar">
          {([
            ['TODAY', 'Today'],
            ['YESTERDAY', 'Yesterday'],
            ['7D', '7 Days'],
            ['MONTH', 'This Month'],
            ['ALL', 'All Time'],
          ] as const).map(([k, lbl]) => (
            <button key={k} className={`chip ${mode === k ? 'active' : ''}`} onClick={() => setMode(k)}>
              {lbl}
            </button>
          ))}
        </div>

        <div className="grid-2" style={{ gap: 8 }}>
          <div>
            <label className="label">Single Day / දිනයක් තෝරන්න</label>
            <input
              type="date"
              className="input"
              style={{ borderColor: mode === 'DAY' ? 'var(--blue)' : undefined }}
              value={singleDay}
              onChange={(e) => {
                setSingleDay(e.target.value);
                setMode('DAY');
              }}
            />
          </div>
          <div className="grid-2" style={{ gap: 6 }}>
            <div>
              <label className="label">From / සිට</label>
              <input
                type="date"
                className="input"
                style={{ borderColor: mode === 'RANGE' ? 'var(--blue)' : undefined }}
                value={fromDate}
                onChange={(e) => {
                  setFromDate(e.target.value);
                  setMode('RANGE');
                }}
              />
            </div>
            <div>
              <label className="label">To / දක්වා</label>
              <input
                type="date"
                className="input"
                style={{ borderColor: mode === 'RANGE' ? 'var(--blue)' : undefined }}
                value={toDate}
                onChange={(e) => {
                  setToDate(e.target.value);
                  setMode('RANGE');
                }}
              />
            </div>
          </div>
        </div>

        {/* Save / Share Bar: WhatsApp | PDF | Excel (.xlsx) */}
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, 1fr)', gap: 8 }}>
          <button
            className="btn"
            style={{ background: '#16a34a', color: '#fff', fontWeight: 800 }}
            onClick={shareWhatsApp}
          >
            <Share2 size={15} /> WhatsApp
          </button>
          <button
            className="btn"
            style={{ background: '#dc2626', color: '#fff', fontWeight: 800 }}
            onClick={exportPdf}
          >
            <FileText size={15} /> PDF
          </button>
          <button
            className="btn btn-primary"
            style={{ fontWeight: 800 }}
            onClick={exportExcel}
          >
            <FileSpreadsheet size={15} /> Excel (.xlsx)
          </button>
        </div>
      </div>

      {/* Executive KPI Summary Strip */}
      <div className="grid-2">
        <div className="card">
          <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>Net Sales ({report.billsCount} bills)</div>
          <div className="tnum" style={{ fontSize: 20, fontWeight: 900, color: 'var(--blue)' }}>
            {formatMoney(report.netRevenueCents, cur)}
          </div>
        </div>
        <div className="card">
          <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>Net Profit</div>
          <div className="tnum" style={{ fontSize: 20, fontWeight: 900, color: report.netProfitCents >= 0 ? 'var(--emerald)' : 'var(--rose)' }}>
            {formatMoney(report.netProfitCents, cur)}
          </div>
        </div>
        <div className="card">
          <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>
            Gross Profit ({report.marginPercent.toFixed(1)}%)
          </div>
          <div className="tnum" style={{ fontSize: 18, fontWeight: 800 }}>
            {formatMoney(report.grossProfitCents, cur)}
          </div>
        </div>
        <div className="card">
          <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>Expenses</div>
          <div className="tnum" style={{ fontSize: 18, fontWeight: 800, color: 'var(--rose)' }}>
            {formatMoney(report.expensesCents, cur)}
          </div>
        </div>
      </div>

      {/* Sub-Tabs */}
      <div className="chip-bar">
        <button className={`chip ${subTab === 'CATEGORY' ? 'active' : ''}`} onClick={() => setSubTab('CATEGORY')}>
          By Category (Chart &amp; Table)
        </button>
        <button className={`chip ${subTab === 'PL' ? 'active' : ''}`} onClick={() => setSubTab('PL')}>
          Payments &amp; Valuation
        </button>
        <button className={`chip ${subTab === 'TOP' ? 'active' : ''}`} onClick={() => setSubTab('TOP')}>
          Top Selling Items
        </button>
      </div>

      {subTab === 'CATEGORY' && (
        <>
          {/* Visual Category Horizontal Bar Chart */}
          <div className="card col" style={{ gap: 11 }}>
            <div className="row-between">
              <div className="row" style={{ gap: 6, fontWeight: 800, fontSize: 15 }}>
                <BarChart3 size={17} color="var(--blue)" /> Category Sales Chart
              </div>
              <span className="badge badge-blue">{report.categories.length} Categories</span>
            </div>

            {report.categories.length === 0 ? (
              <div style={{ fontSize: 13, color: 'var(--text-subtle)', padding: '12px 0' }}>
                No sales recorded for the selected date period.
              </div>
            ) : (
              report.categories.map((cat, idx) => {
                const barColor = CATEGORY_CHART_COLORS[idx % CATEGORY_CHART_COLORS.length];
                const barWidth = Math.max(3, Math.round((cat.revenueCents / maxCatRev) * 100));
                return (
                  <div key={cat.category} className="col" style={{ gap: 4 }}>
                    <div className="row-between" style={{ fontSize: 13 }}>
                      <span className="row" style={{ gap: 6, fontWeight: 800 }}>
                        <span style={{ width: 10, height: 10, borderRadius: 99, background: barColor, display: 'inline-block' }} />
                        {cat.category}
                        <span style={{ fontSize: 11.5, color: barColor }}>{cat.sharePercent.toFixed(1)}%</span>
                      </span>
                      <strong className="tnum">{formatMoney(cat.revenueCents, cur)}</strong>
                    </div>
                    <div style={{ width: '100%', height: 11, background: 'var(--bg-subtle, #e2e8f0)', borderRadius: 999, overflow: 'hidden' }}>
                      <div style={{ width: `${barWidth}%`, height: '100%', background: barColor, borderRadius: 999, transition: 'width .25s ease' }} />
                    </div>
                    <div className="row-between" style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>
                      <span>Qty: {formatQty(cat.qtySold)} • {cat.itemCount} items</span>
                      <span style={{ color: cat.profitCents >= 0 ? 'var(--emerald)' : 'var(--rose)', fontWeight: 700 }}>
                        Profit: {formatMoney(cat.profitCents, cur)} ({cat.marginPercent.toFixed(0)}%)
                      </span>
                    </div>
                  </div>
                );
              })
            )}
          </div>

          {/* Structured Category Table */}
          <div className="card" style={{ padding: 0, overflow: 'hidden' }}>
            <div className="row-between" style={{ padding: '12px 14px' }}>
              <strong style={{ fontSize: 15 }}>Category Breakdown Table</strong>
              <span style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>Currency: {cur}</span>
            </div>
            <div style={{ overflowX: 'auto' }}>
              <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 12.5 }}>
                <thead>
                  <tr style={{ background: 'var(--blue)', color: '#fff' }}>
                    <th style={{ padding: '9px 10px', textAlign: 'left' }}>Category</th>
                    <th style={{ padding: '9px 8px', textAlign: 'right' }}>Qty</th>
                    <th style={{ padding: '9px 8px', textAlign: 'right' }}>Sales</th>
                    <th style={{ padding: '9px 8px', textAlign: 'right' }}>Cost</th>
                    <th style={{ padding: '9px 8px', textAlign: 'right' }}>Profit</th>
                    <th style={{ padding: '9px 10px', textAlign: 'right' }}>Share</th>
                  </tr>
                </thead>
                <tbody>
                  {report.categories.length === 0 ? (
                    <tr>
                      <td colSpan={6} style={{ padding: 16, textAlign: 'center', color: 'var(--text-subtle)' }}>
                        No category sales in selected period.
                      </td>
                    </tr>
                  ) : (
                    report.categories.map((cat, idx) => (
                      <tr
                        key={cat.category}
                        style={{
                          background: idx % 2 === 1 ? 'rgba(148,163,184,0.08)' : 'transparent',
                          borderBottom: '1px solid var(--border)',
                        }}
                      >
                        <td style={{ padding: '9px 10px', fontWeight: 800 }}>{cat.category}</td>
                        <td className="tnum" style={{ padding: '9px 8px', textAlign: 'right' }}>{formatQty(cat.qtySold)}</td>
                        <td className="tnum" style={{ padding: '9px 8px', textAlign: 'right', fontWeight: 800 }}>
                          {formatPlain(cat.revenueCents)}
                        </td>
                        <td className="tnum" style={{ padding: '9px 8px', textAlign: 'right', color: 'var(--text-subtle)' }}>
                          {formatPlain(cat.costCents)}
                        </td>
                        <td
                          className="tnum"
                          style={{
                            padding: '9px 8px',
                            textAlign: 'right',
                            fontWeight: 800,
                            color: cat.profitCents >= 0 ? 'var(--emerald)' : 'var(--rose)',
                          }}
                        >
                          {formatPlain(cat.profitCents)}
                        </td>
                        <td className="tnum" style={{ padding: '9px 10px', textAlign: 'right', color: 'var(--text-subtle)' }}>
                          {cat.sharePercent.toFixed(1)}%
                        </td>
                      </tr>
                    ))
                  )}
                </tbody>
                {report.categories.length > 0 && (
                  <tfoot>
                    <tr style={{ background: 'var(--blue-soft)', fontWeight: 900 }}>
                      <td style={{ padding: '10px', color: 'var(--blue)' }}>TOTAL ({report.categories.length})</td>
                      <td className="tnum" style={{ padding: '10px 8px', textAlign: 'right' }}>{formatQty(report.totalQtySold)}</td>
                      <td className="tnum" style={{ padding: '10px 8px', textAlign: 'right', color: 'var(--blue)' }}>
                        {formatPlain(report.netRevenueCents)}
                      </td>
                      <td className="tnum" style={{ padding: '10px 8px', textAlign: 'right' }}>
                        {formatPlain(report.totalCostCents)}
                      </td>
                      <td
                        className="tnum"
                        style={{
                          padding: '10px 8px',
                          textAlign: 'right',
                          color: report.grossProfitCents >= 0 ? 'var(--emerald)' : 'var(--rose)',
                        }}
                      >
                        {formatPlain(report.grossProfitCents)}
                      </td>
                      <td className="tnum" style={{ padding: '10px', textAlign: 'right' }}>100%</td>
                    </tr>
                  </tfoot>
                )}
              </table>
            </div>
          </div>
        </>
      )}

      {subTab === 'PL' && (
        <>
          <div className="card col" style={{ gap: 6 }}>
            <div style={{ fontWeight: 800 }}>Payment Method Breakdown</div>
            <div className="row-between"><span>Cash</span><strong className="tnum">{formatMoney(report.cashCents, cur)}</strong></div>
            <div className="row-between"><span>LankaQR / Bank Transfer</span><strong className="tnum">{formatMoney(report.bankCents, cur)}</strong></div>
            <div className="row-between"><span>Card</span><strong className="tnum">{formatMoney(report.cardCents, cur)}</strong></div>
            <div className="row-between"><span>Credit Issued</span><strong className="tnum" style={{ color: 'var(--rose)' }}>{formatMoney(report.creditCents, cur)}</strong></div>
          </div>

          <div className="card col" style={{ gap: 6 }}>
            <div style={{ fontWeight: 800 }}>Inventory Valuation &amp; Receivables</div>
            <div className="row-between"><span>Stock Value (Cost)</span><strong className="tnum">{formatMoney(inventoryStats.stockCostVal, cur)}</strong></div>
            <div className="row-between"><span>Stock Value (Retail)</span><strong className="tnum" style={{ color: 'var(--emerald)' }}>{formatMoney(inventoryStats.stockRetailVal, cur)}</strong></div>
            <div className="row-between"><span>Total Customer Credit Due</span><strong className="tnum" style={{ color: 'var(--rose)' }}>{formatMoney(inventoryStats.totalCustDue, cur)}</strong></div>
          </div>
        </>
      )}

      {subTab === 'TOP' && (
        <div className="card col" style={{ gap: 8 }}>
          <div style={{ fontWeight: 800 }}>Top Selling Items (All-Time)</div>
          {inventoryStats.topSelling.length === 0 ? (
            <div style={{ fontSize: 13, color: 'var(--text-subtle)' }}>No sales data yet.</div>
          ) : (
            inventoryStats.topSelling.map((p, idx) => (
              <div key={p.id} className="row-between" style={{ fontSize: 13.5 }}>
                <span>
                  {idx + 1}. <strong>{p.name}</strong>{' '}
                  <span style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>({p.category || 'General'})</span>
                </span>
                <span className="badge badge-blue">{formatQty(p.soldCount)} {p.unit} sold</span>
              </div>
            ))
          )}
        </div>
      )}
    </div>
  );
};

// =========================================================================
// 4. BRANCHES & TRANSFERS + BATCHES & EXPIRY
// =========================================================================
export const BranchesView: React.FC<{
  shop: ShopDoc;
  uid: string;
  branches: BranchDoc[];
  transfers: StockTransferDoc[];
  products: ProductDoc[];
  onSaveBranch: (b: BranchDoc) => Promise<void>;
  onDeleteBranch: (id: string) => Promise<void>;
  onTransfer: (from: BranchDoc, to: BranchDoc, product: ProductDoc, qty: number, notes: string) => Promise<void>;
  onNotify: (msg: string) => void;
}> = ({ shop, uid, branches, transfers, products, onSaveBranch, onDeleteBranch, onTransfer, onNotify }) => {
  const [name, setName] = useState('');
  const [addr, setAddr] = useState('');
  const [phone, setPhone] = useState('');
  const [fromId, setFromId] = useState('');
  const [toId, setToId] = useState('');
  const [prodId, setProdId] = useState('');
  const [qty, setQty] = useState('1');

  const activeProds = products.filter((p) => !p.isDeleted);

  return (
    <div className="col" style={{ gap: 12 }}>
      <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Branches &amp; Stock Transfers</h2>

      <div className="card col" style={{ gap: 8 }}>
        <div style={{ fontWeight: 800 }}><Store size={15} style={{ verticalAlign: 'middle', marginRight: 5 }} />Add Branch</div>
        <div className="grid-2">
          <input className="input" placeholder="Branch Name *" value={name} onChange={(e) => setName(e.target.value)} />
          <input className="input" placeholder="Phone" value={phone} onChange={(e) => setPhone(e.target.value)} />
        </div>
        <input className="input" placeholder="Address" value={addr} onChange={(e) => setAddr(e.target.value)} />
        <button
          className="btn btn-primary"
          onClick={async () => {
            if (!name.trim()) return onNotify('Enter branch name');
            await onSaveBranch({
              id: makeId('brn'),
              shopId: shop.id,
              ownerUid: uid,
              name: name.trim(),
              address: addr.trim(),
              phone: phone.trim(),
              isDefault: branches.length === 0,
              updatedAt: Date.now(),
            });
            setName('');
            setAddr('');
            setPhone('');
            onNotify('Branch saved ✓');
          }}
        >
          <Plus size={15} /> Add Branch
        </button>
      </div>

      {branches.map((b) => (
        <div key={b.id} className="card row-between">
          <div>
            <div style={{ fontWeight: 800 }}>{b.name} {b.isDefault && <span className="badge badge-blue">Main</span>}</div>
            <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{b.address || 'No address'} {b.phone ? `• ${b.phone}` : ''}</div>
          </div>
          {!b.isDefault && (
            <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => onDeleteBranch(b.id)}>
              <Trash2 size={13} />
            </button>
          )}
        </div>
      ))}

      {branches.length >= 2 && (
        <div className="card col" style={{ gap: 8 }}>
          <div style={{ fontWeight: 800 }}><ArrowRightLeft size={15} style={{ verticalAlign: 'middle', marginRight: 5 }} />Transfer Stock Between Branches</div>
          <div className="grid-2">
            <select className="select" value={fromId} onChange={(e) => setFromId(e.target.value)}>
              <option value="">From Branch</option>
              {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
            </select>
            <select className="select" value={toId} onChange={(e) => setToId(e.target.value)}>
              <option value="">To Branch</option>
              {branches.map((b) => <option key={b.id} value={b.id}>{b.name}</option>)}
            </select>
          </div>
          <div className="grid-2">
            <select className="select" value={prodId} onChange={(e) => setProdId(e.target.value)}>
              <option value="">Select Product</option>
              {activeProds.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
            </select>
            <input className="input tnum" type="number" placeholder="Qty" value={qty} onChange={(e) => setQty(e.target.value)} />
          </div>
          <button
            className="btn btn-emerald"
            onClick={async () => {
              const f = branches.find((b) => b.id === fromId);
              const t = branches.find((b) => b.id === toId);
              const p = activeProds.find((x) => x.id === prodId);
              if (!f || !t || !p || f.id === t.id) return onNotify('Select two different branches and a product');
              await onTransfer(f, t, p, parseFloat(qty) || 1, '');
              onNotify('Stock transfer logged ✓');
            }}
          >
            Transfer Stock
          </button>
        </div>
      )}

      {transfers.slice(0, 20).map((tr) => (
        <div key={tr.id} className="card row-between">
          <div>
            <div style={{ fontWeight: 700 }}>{tr.productName} ({formatQty(tr.qty)})</div>
            <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{tr.fromBranchName} → {tr.toBranchName} • {formatDateTime(tr.createdAt)}</div>
          </div>
        </div>
      ))}
    </div>
  );
};

export const BatchesExpiryView: React.FC<{
  shop: ShopDoc;
  uid: string;
  batches: BatchDoc[];
  products: ProductDoc[];
  onSaveBatch: (b: BatchDoc) => Promise<void>;
  onDeleteBatch: (id: string) => Promise<void>;
  onNotify: (msg: string) => void;
}> = ({ shop, uid, batches, products, onSaveBatch, onDeleteBatch, onNotify }) => {
  const [prodId, setProdId] = useState('');
  const [batchNo, setBatchNo] = useState('');
  const [qty, setQty] = useState('10');
  const [expDate, setExpDate] = useState('');

  const now = Date.now();
  const soon = now + 30 * 86_400_000;
  const activeProds = products.filter((p) => !p.isDeleted);
  const expiringProds = activeProds.filter((p) => p.expiryDateMillis && p.expiryDateMillis <= soon);

  return (
    <div className="col" style={{ gap: 12 }}>
      <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Batches &amp; Expiry Tracking</h2>

      <div className="card col" style={{ gap: 8 }}>
        <div style={{ fontWeight: 800 }}><Calendar size={15} style={{ verticalAlign: 'middle', marginRight: 5 }} />Add Batch Record</div>
        <select className="select" value={prodId} onChange={(e) => setProdId(e.target.value)}>
          <option value="">Select Product *</option>
          {activeProds.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
        </select>
        <div className="grid-2">
          <input className="input" placeholder="Batch # (e.g. B-2026-01)" value={batchNo} onChange={(e) => setBatchNo(e.target.value)} />
          <input className="input tnum" type="number" placeholder="Qty" value={qty} onChange={(e) => setQty(e.target.value)} />
        </div>
        <div>
          <label className="label">Expiry Date</label>
          <input className="input" type="date" value={expDate} onChange={(e) => setExpDate(e.target.value)} />
        </div>
        <button
          className="btn btn-primary"
          onClick={async () => {
            const p = activeProds.find((x) => x.id === prodId);
            if (!p || !batchNo.trim()) return onNotify('Select product and enter batch number');
            const expMs = expDate ? new Date(expDate).getTime() : null;
            await onSaveBatch({
              id: makeId('bat'),
              shopId: shop.id,
              ownerUid: uid,
              branchId: 'main',
              productId: p.id,
              productName: p.name,
              batchNumber: batchNo.trim(),
              qty: Math.max(0, parseFloat(qty) || 0),
              purchasePriceCents: p.purchasePriceCents,
              manufacturingDateMillis: null,
              expiryDateMillis: Number.isFinite(expMs as number) ? expMs : null,
              updatedAt: Date.now(),
            });
            setBatchNo('');
            setExpDate('');
            onNotify('Batch saved ✓');
          }}
        >
          <Plus size={15} /> Save Batch
        </button>
      </div>

      {expiringProds.length > 0 && (
        <div className="card col" style={{ gap: 6, borderColor: 'var(--amber)' }}>
          <div style={{ fontWeight: 800, color: 'var(--amber)' }}>Expiring / Expired Products ({expiringProds.length})</div>
          {expiringProds.map((p) => (
            <div key={p.id} className="row-between" style={{ fontSize: 13 }}>
              <span>{p.name} ({p.batchNumber || 'No batch'})</span>
              <span className={`badge ${(p.expiryDateMillis || 0) < now ? 'badge-rose' : 'badge-amber'}`}>
                {new Date(p.expiryDateMillis!).toLocaleDateString()}
              </span>
            </div>
          ))}
        </div>
      )}

      {batches.map((b) => {
        const isExp = Boolean(b.expiryDateMillis && b.expiryDateMillis < now);
        const isSoon = Boolean(b.expiryDateMillis && !isExp && b.expiryDateMillis <= soon);
        return (
          <div key={b.id} className="card row-between">
            <div>
              <div style={{ fontWeight: 800 }}>{b.productName}</div>
              <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                Batch: {b.batchNumber} • Qty: {formatQty(b.qty)} {b.expiryDateMillis ? `• Exp: ${new Date(b.expiryDateMillis).toLocaleDateString()}` : ''}
              </div>
            </div>
            <div className="row" style={{ gap: 6 }}>
              {isExp && <span className="badge badge-rose">EXPIRED</span>}
              {isSoon && <span className="badge badge-amber">SOON</span>}
              <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => onDeleteBatch(b.id)}>
                <Trash2 size={13} />
              </button>
            </div>
          </div>
        );
      })}
    </div>
  );
};

// =========================================================================
// 5. STAFF & ROLES + AUDIT LOGS
// =========================================================================
export const StaffRolesView: React.FC<{
  shop: ShopDoc;
  uid: string;
  staff: StaffDoc[];
  auditLogs: AuditLogDoc[];
  onSaveStaff: (s: StaffDoc) => Promise<void>;
  onDeleteStaff: (id: string) => Promise<void>;
  onNotify: (msg: string) => void;
}> = ({ shop, uid, staff, auditLogs, onSaveStaff, onDeleteStaff, onNotify }) => {
  const [name, setName] = useState('');
  const [role, setRole] = useState<StaffDoc['role']>('CASHIER');
  const [canDisc, setCanDisc] = useState(true);
  const [canRefund, setCanRefund] = useState(false);
  const [canReports, setCanReports] = useState(false);

  return (
    <div className="col" style={{ gap: 12 }}>
      <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Staff &amp; Roles</h2>
      <div className="card col" style={{ gap: 8 }}>
        <div style={{ fontWeight: 800 }}><Users size={15} style={{ verticalAlign: 'middle', marginRight: 5 }} />Add Staff Member</div>
        <div className="grid-2">
          <input className="input" placeholder="Staff Name *" value={name} onChange={(e) => setName(e.target.value)} />
          <select className="select" value={role} onChange={(e) => setRole(e.target.value as StaffDoc['role'])}>
            <option value="CASHIER">Cashier</option>
            <option value="MANAGER">Manager</option>
            <option value="INVENTORY">Inventory Clerk</option>
            <option value="OWNER">Owner</option>
          </select>
        </div>
        <div className="chip-bar">
          <button className={`chip ${canDisc ? 'active' : ''}`} onClick={() => setCanDisc((v) => !v)}>Can Discount</button>
          <button className={`chip ${canRefund ? 'active' : ''}`} onClick={() => setCanRefund((v) => !v)}>Can Refund</button>
          <button className={`chip ${canReports ? 'active' : ''}`} onClick={() => setCanReports((v) => !v)}>Can View Reports</button>
        </div>
        <button
          className="btn btn-primary"
          onClick={async () => {
            if (!name.trim()) return onNotify('Enter staff name');
            await onSaveStaff({
              id: makeId('stf'),
              shopId: shop.id,
              ownerUid: uid,
              name: name.trim(),
              email: '',
              role,
              canApplyDiscount: canDisc,
              maxDiscountPercent: role === 'OWNER' || role === 'MANAGER' ? 100 : 15,
              canOverridePrice: role === 'OWNER' || role === 'MANAGER',
              canRefundCancel: canRefund,
              canManageStock: role !== 'CASHIER',
              canViewReports: canReports,
              canManageExpenses: role === 'OWNER' || role === 'MANAGER',
              canManageSettings: role === 'OWNER',
              active: true,
              updatedAt: Date.now(),
            });
            setName('');
            onNotify('Staff member saved ✓');
          }}
        >
          <Plus size={15} /> Save Staff
        </button>
      </div>

      {staff.map((st) => (
        <div key={st.id} className="card row-between">
          <div>
            <div style={{ fontWeight: 800 }}>{st.name} <span className="badge badge-blue">{st.role}</span></div>
            <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
              {[st.canApplyDiscount && 'Discount', st.canRefundCancel && 'Refund', st.canViewReports && 'Reports'].filter(Boolean).join(' • ') || 'Basic POS'}
            </div>
          </div>
          <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => onDeleteStaff(st.id)}>
            <Trash2 size={13} />
          </button>
        </div>
      ))}

      {auditLogs.length > 0 && (
        <div className="card col" style={{ gap: 6 }}>
          <div style={{ fontWeight: 800 }}>Recent Audit Trail</div>
          {auditLogs.slice(0, 20).map((lg) => (
            <div key={lg.id} style={{ fontSize: 12, borderBottom: '1px solid var(--border)', paddingBottom: 4 }}>
              <strong>{lg.action}</strong> ({lg.actorName}) — {lg.details}
              <div style={{ fontSize: 11, color: 'var(--text-subtle)' }}>{formatDateTime(lg.createdAt)}</div>
            </div>
          ))}
        </div>
      )}
    </div>
  );
};

// =========================================================================
// 6. BUSINESS PROFILES & SYSTEM STATUS
// =========================================================================
export const BusinessProfilesView: React.FC<{
  shops: ShopDoc[];
  activeShopId: string;
  onSelectShop: (shopId: string) => void;
  onCreateShop: (name: string, businessType: string) => Promise<void>;
  onUpdateBusinessType?: (shop: ShopDoc, businessType: string) => Promise<void>;
  onDeleteShop?: (shop: ShopDoc) => Promise<void>;
  onNotify: (msg: string) => void;
}> = ({ shops, activeShopId, onSelectShop, onCreateShop, onUpdateBusinessType, onDeleteShop, onNotify }) => {
  const [name, setName] = useState('');
  const [bType, setBType] = useState('Grocery & Retail');
  const [confirmDelete, setConfirmDelete] = useState<ShopDoc | null>(null);
  const activeShop = shops.find((x) => x.id === activeShopId);

  return (
    <div className="col" style={{ gap: 12 }}>
      <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Business Profiles &amp; Category</h2>

      {activeShop && onUpdateBusinessType && (
        <div className="card col" style={{ gap: 8, borderColor: 'rgba(37,99,235,0.35)' }}>
          <div style={{ fontWeight: 800 }}>Current Business Category ({activeShop.name})</div>
          <select
            className="input"
            value={activeShop.businessType}
            onChange={async (e) => {
              await onUpdateBusinessType(activeShop, e.target.value);
              onNotify(`Updated Business Category → ${e.target.value} ✓`);
            }}
          >
            {!['Grocery & Retail', 'Supermarket / Mini Mart', 'Pharmacy & Medical', 'Hardware & Building', 'Clothing & Fashion', 'Electronics & Mobile', 'Restaurant & Cafe', 'Bakery & Pastry', 'Bookshop & Stationery', 'Salon, Barber & Spa', 'Auto Parts & Garage', 'Jewelry & Gems', 'Wholesale & Distribution', 'Agriculture & Agro Shop', 'Medical Clinic & Lab', 'Optical & Eyewear', 'Furniture & Homeware', 'Communication & Printing', 'Laundry & Dry Cleaning', 'Hotel & Guest House', 'Pet Shop & Vet', 'Tuition Class / Academy', 'Gym & Fitness Center', 'Company Attendance / HR', 'Factory / Shift Attendance', 'Construction / Site Workforce', 'General Business'].includes(activeShop.businessType) && (
              <option value={activeShop.businessType}>{activeShop.businessType}</option>
            )}
            <option value="Grocery & Retail">🛒 Grocery &amp; Retail</option>
            <option value="Supermarket / Mini Mart">🏬 Supermarket / Mini Mart</option>
            <option value="Pharmacy & Medical">💊 Pharmacy &amp; Medical</option>
            <option value="Hardware & Building">🛠️ Hardware &amp; Building</option>
            <option value="Clothing & Fashion">👕 Clothing &amp; Fashion</option>
            <option value="Electronics & Mobile">📱 Electronics &amp; Mobile</option>
            <option value="Restaurant & Cafe">🍽️ Restaurant &amp; Cafe</option>
            <option value="Bakery & Pastry">🥐 Bakery &amp; Pastry</option>
            <option value="Bookshop & Stationery">📚 Bookshop &amp; Stationery</option>
            <option value="Salon, Barber & Spa">💇 Salon, Barber &amp; Spa</option>
            <option value="Auto Parts & Garage">🔧 Auto Parts &amp; Garage</option>
            <option value="Jewelry & Gems">💍 Jewelry &amp; Gems</option>
            <option value="Wholesale & Distribution">📦 Wholesale &amp; Distribution</option>
            <option value="Agriculture & Agro Shop">🌾 Agriculture &amp; Agro Shop</option>
            <option value="Medical Clinic & Lab">🏥 Medical Clinic &amp; Lab</option>
            <option value="Optical & Eyewear">👓 Optical &amp; Eyewear</option>
            <option value="Furniture & Homeware">🛋️ Furniture &amp; Homeware</option>
            <option value="Communication & Printing">🖨️ Communication &amp; Printing</option>
            <option value="Laundry & Dry Cleaning">🧺 Laundry &amp; Dry Cleaning</option>
            <option value="Hotel & Guest House">🏨 Hotel &amp; Guest House</option>
            <option value="Pet Shop & Vet">🐾 Pet Shop &amp; Vet</option>
            <option value="Tuition Class / Academy">🎓 Tuition Class / Academy</option>
            <option value="Gym & Fitness Center">🏋️ Gym &amp; Fitness Center</option>
            <option value="Company Attendance / HR">🏢 Company Attendance / HR</option>
            <option value="Factory / Shift Attendance">🏭 Factory / Shift Attendance</option>
            <option value="Construction / Site Workforce">👷 Construction / Site Workforce</option>
            <option value="General Business">🏪 General Business</option>
          </select>
        </div>
      )}

      <div className="card col" style={{ gap: 8 }}>
        <div style={{ fontWeight: 800 }}><Building2 size={15} style={{ verticalAlign: 'middle', marginRight: 5 }} />Create New Business / Shop</div>
        <input className="input" placeholder="New Business / Shop Name *" value={name} onChange={(e) => setName(e.target.value)} />
        <select className="input" value={bType} onChange={(e) => setBType(e.target.value)}>
          <option value="Grocery & Retail">🛒 Grocery &amp; Retail</option>
          <option value="Supermarket / Mini Mart">🏬 Supermarket / Mini Mart</option>
          <option value="Pharmacy & Medical">💊 Pharmacy &amp; Medical</option>
          <option value="Hardware & Building">🛠️ Hardware &amp; Building</option>
          <option value="Clothing & Fashion">👕 Clothing &amp; Fashion</option>
          <option value="Electronics & Mobile">📱 Electronics &amp; Mobile</option>
          <option value="Restaurant & Cafe">🍽️ Restaurant &amp; Cafe</option>
          <option value="Bakery & Pastry">🥐 Bakery &amp; Pastry</option>
          <option value="Bookshop & Stationery">📚 Bookshop &amp; Stationery</option>
          <option value="Salon, Barber & Spa">💇 Salon, Barber &amp; Spa</option>
          <option value="Auto Parts & Garage">🔧 Auto Parts &amp; Garage</option>
          <option value="Jewelry & Gems">💍 Jewelry &amp; Gems</option>
          <option value="Wholesale & Distribution">📦 Wholesale &amp; Distribution</option>
          <option value="Tuition Class / Academy">🎓 Tuition Class / Academy</option>
          <option value="Gym & Fitness Center">🏋️ Gym &amp; Fitness Center</option>
          <option value="Company Attendance / HR">🏢 Company Attendance / HR</option>
          <option value="Factory / Shift Attendance">🏭 Factory / Shift Attendance</option>
          <option value="General Business">🏪 General Business</option>
        </select>
        <button
          className="btn btn-primary"
          onClick={async () => {
            if (!name.trim()) return onNotify('Enter shop name');
            await onCreateShop(name.trim(), bType.trim() || 'Grocery & Retail');
            setName('');
            onNotify('New business created & switched ✓');
          }}
        >
          <Plus size={15} /> Create Business
        </button>
      </div>
      {shops.map((sh) => (
        <div
          key={sh.id}
          className="card row-between"
          style={{ width: '100%', textAlign: 'left', borderColor: sh.id === activeShopId ? 'var(--blue)' : undefined, gap: 10 }}
        >
          <div
            style={{ flex: 1, cursor: 'pointer' }}
            onClick={() => {
              onSelectShop(sh.id);
              onNotify(`Switched to ${sh.name}`);
            }}
          >
            <div style={{ fontWeight: 800 }}>{sh.name}</div>
            <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{sh.businessType} • {sh.currency}</div>
          </div>
          <div className="row" style={{ gap: 6, flexShrink: 0 }}>
            {sh.id === activeShopId && <span className="badge badge-emerald"><CheckCircle2 size={13} /> Active</span>}
            {shops.length > 1 && onDeleteShop && (
              <button
                className="btn btn-outline btn-sm"
                style={{ color: 'var(--rose)', borderColor: 'rgba(225,29,72,0.35)' }}
                onClick={() => setConfirmDelete(sh)}
                title="Delete Business Profile"
              >
                <Trash2 size={14} /> Delete
              </button>
            )}
          </div>
        </div>
      ))}

      {confirmDelete && onDeleteShop && (
        <div className="modal-backdrop" onClick={() => setConfirmDelete(null)}>
          <div className="modal-card col" style={{ gap: 12, maxWidth: 400 }} onClick={(e) => e.stopPropagation()}>
            <h3 style={{ margin: 0, color: 'var(--rose)' }}>Delete Business Profile?</h3>
            <div style={{ fontWeight: 800 }}>{confirmDelete.name}</div>
            <div style={{ fontSize: 13, color: 'var(--text-muted)' }}>
              This removes this business profile ({confirmDelete.businessType}). Your other business profiles stay safe.
            </div>
            <div className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>
              <button className="btn btn-outline btn-sm" onClick={() => setConfirmDelete(null)}>Cancel</button>
              <button
                className="btn btn-sm"
                style={{ background: 'var(--rose)', color: '#fff' }}
                onClick={async () => {
                  const target = confirmDelete;
                  setConfirmDelete(null);
                  await onDeleteShop(target);
                }}
              >
                Delete
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};

export const SystemStatusView: React.FC<{
  shop: ShopDoc;
  userEmail: string;
  appVersion: string;
  productCount: number;
  salesCount: number;
  customerCount: number;
  activationStatusLabel?: string;
  onExportJsonBackup: () => void;
}> = ({ shop, userEmail, appVersion, productCount, salesCount, customerCount, activationStatusLabel, onExportJsonBackup }) => (
  <div className="col" style={{ gap: 12 }}>
    <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>System Status &amp; Backup</h2>
    <div className="card col" style={{ gap: 8 }}>
      <div className="row-between"><span><Activity size={14} style={{ verticalAlign: 'middle', marginRight: 4 }} />App Version</span><strong>BILLQIVA v{appVersion} (Web / Desktop / iOS)</strong></div>
      <div className="row-between"><span>Cloud Sync Engine</span><span className="badge badge-emerald">{userEmail ? 'LIVE REALTIME' : 'OFFLINE PREVIEW'}</span></div>
      {activationStatusLabel && (
        <div className="row-between"><span>30-Day Activation</span><span className="badge badge-blue">{activationStatusLabel}</span></div>
      )}
      <div className="row-between"><span>Signed-In Account</span><strong>{userEmail || 'Not signed in'}</strong></div>
      <div className="row-between"><span>Active Business</span><strong>{shop.name} ({shop.businessType})</strong></div>
      <div className="row-between"><span>Synced Products</span><strong className="tnum">{productCount}</strong></div>
      <div className="row-between"><span>Synced Invoices</span><strong className="tnum">{salesCount}</strong></div>
      <div className="row-between"><span>Synced Customers</span><strong className="tnum">{customerCount}</strong></div>
    </div>
    <button className="btn btn-primary" style={{ width: '100%', height: 48 }} onClick={onExportJsonBackup}>
      <Download size={16} /> Download Full Shop JSON Backup
    </button>
    <a href="/download" className="btn btn-emerald" style={{ width: '100%', height: 46, textDecoration: 'none', justifyContent: 'center' }}>
      <Download size={16} /> Download BILLQIVA Android App (APK)
    </a>
  </div>
);
