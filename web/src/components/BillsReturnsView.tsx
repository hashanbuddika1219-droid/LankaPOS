import React, { useMemo, useState } from 'react';
import { Eye, Minus, Plus, Printer, RotateCcw, Search, Share2, X } from 'lucide-react';
import type { CartItem, ProductDoc, SaleDoc, ShopDoc } from '../types';
import { formatDateTime, formatMoney, formatQty, toCents } from '../utils';
import { resolveReceiptItems } from '../saleItemsCodec';

export interface ReturnedLinePayload {
  productId?: string;
  name: string;
  barcode?: string;
  qty: number;
}

interface Props {
  shop: ShopDoc;
  sales: SaleDoc[];
  products: ProductDoc[];
  onPrintSale: (sale: SaleDoc) => void;
  onShareSale: (sale: SaleDoc) => void;
  onReturnOrCancel: (
    sale: SaleDoc,
    refundCents: number,
    reason: string,
    cancelBill: boolean,
    returnedItems?: ReturnedLinePayload[]
  ) => Promise<void>;
}

export const BillsReturnsView: React.FC<Props> = ({
  shop,
  sales,
  products,
  onPrintSale,
  onShareSale,
  onReturnOrCancel,
}) => {
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<'ALL' | 'COMPLETED' | 'CREDIT' | 'RETURNED'>('ALL');
  const [previewSale, setPreviewSale] = useState<SaleDoc | null>(null);
  const [returnTarget, setReturnTarget] = useState<SaleDoc | null>(null);
  const [returnLines, setReturnLines] = useState<CartItem[]>([]);
  const [selectedQtyByIdx, setSelectedQtyByIdx] = useState<Record<number, number>>({});
  const [refundStr, setRefundStr] = useState('');
  const [returnReason, setReturnReason] = useState('Customer return');
  const [busy, setBusy] = useState(false);

  const cur = shop.currency || 'LKR';

  const openReturnDialog = (sl: SaleDoc) => {
    const parsed = resolveReceiptItems(sl, [], products);
    setReturnTarget(sl);
    setReturnLines(parsed);
    const initialMap: Record<number, number> = {};
    parsed.forEach((it, idx) => {
      initialMap[idx] = it.qty;
    });
    setSelectedQtyByIdx(initialMap);
    const remCents = Math.max(0, sl.grandTotalCents - sl.returnedTotalCents);
    setRefundStr((remCents / 100).toFixed(2));
    setReturnReason('Customer return');
  };

  const recalcRefundFromSelection = (lines: CartItem[], sel: Record<number, number>, sl: SaleDoc) => {
    if (lines.length === 0) return;
    const allFull = lines.every((it, idx) => (sel[idx] || 0) >= it.qty - 0.0001);
    if (allFull) {
      const rem = Math.max(0, sl.grandTotalCents - sl.returnedTotalCents);
      setRefundStr((rem / 100).toFixed(2));
      return;
    }
    const calc = lines.reduce((sum, it, idx) => {
      const q = Math.min(it.qty, Math.max(0, sel[idx] || 0));
      if (q <= 0) return sum;
      const lineNet = Math.max(0, Math.round(it.qty * it.unitPriceCents - it.discountCents));
      const ratio = it.qty > 0 ? q / it.qty : 0;
      return sum + Math.round(lineNet * ratio);
    }, 0);
    setRefundStr((Math.min(sl.grandTotalCents - sl.returnedTotalCents, calc) / 100).toFixed(2));
  };

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return sales.filter((s) => {
      const fOk =
        filter === 'ALL' ||
        (filter === 'COMPLETED' && s.status === 'COMPLETED') ||
        (filter === 'CREDIT' && (s.status === 'CREDIT' || s.status === 'PARTIAL')) ||
        (filter === 'RETURNED' && (s.status === 'RETURNED' || s.status === 'PARTIAL_RETURN' || s.status === 'CANCELLED'));
      const qOk =
        !q ||
        s.invoiceNumber.toLowerCase().includes(q) ||
        s.customerName.toLowerCase().includes(q) ||
        s.notes.toLowerCase().includes(q);
      return fOk && qOk;
    });
  }, [sales, search, filter]);

  const statusBadgeClass = (st: SaleDoc['status']) => {
    if (st === 'RETURNED' || st === 'CANCELLED') return 'badge-rose';
    if (st === 'CREDIT' || st === 'PARTIAL' || st === 'PARTIAL_RETURN') return 'badge-amber';
    return 'badge-emerald';
  };

  const selectedReturnedPayload = (): ReturnedLinePayload[] =>
    returnLines
      .map((it, idx) => ({
        productId: it.productId,
        name: it.name,
        barcode: it.barcode,
        qty: Math.min(it.qty, Math.max(0, selectedQtyByIdx[idx] || 0)),
      }))
      .filter((x) => x.qty > 0.0001);

  return (
    <div className="col" style={{ gap: 10 }}>
      <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Bills &amp; Returns ({filtered.length})</h2>

      <div className="card col" style={{ gap: 8, padding: 12 }}>
        <div style={{ position: 'relative' }}>
          <Search size={16} style={{ position: 'absolute', left: 12, top: 13, color: 'var(--blue)' }} />
          <input
            className="input"
            style={{ paddingLeft: 36 }}
            placeholder="Search invoice #, customer, or item..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
        </div>
        <div className="chip-bar">
          {(['ALL', 'COMPLETED', 'CREDIT', 'RETURNED'] as const).map((f) => (
            <button key={f} className={`chip ${filter === f ? 'active' : ''}`} onClick={() => setFilter(f)}>
              {f === 'ALL' ? `All (${sales.length})` : f === 'COMPLETED' ? 'Paid' : f === 'CREDIT' ? 'Credit' : 'Returned'}
            </button>
          ))}
        </div>
      </div>

      {filtered.length === 0 ? (
        <div className="card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-subtle)' }}>
          No matching bills found.
        </div>
      ) : (
        <div className="desktop-card-grid">
          {filtered.slice(0, 120).map((sl) => (
            <div key={sl.id} className="card col" style={{ gap: 6 }}>
              <div className="row-between">
                <strong style={{ fontSize: 15 }}>{sl.invoiceNumber}</strong>
                <span className={`badge ${statusBadgeClass(sl.status)}`}>{sl.status}</span>
              </div>
              <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                {sl.customerName || 'Walk-in'} • {formatDateTime(sl.createdAt)} • {sl.paymentMethod}
              </div>
              {sl.notes && <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>{sl.notes}</div>}
              <div className="row-between" style={{ flexWrap: 'wrap', marginTop: 'auto', paddingTop: 4 }}>
                <strong className="tnum" style={{ color: 'var(--blue)', fontSize: 16 }}>
                  {formatMoney(sl.grandTotalCents, cur)}
                </strong>
                <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                  <button className="btn btn-outline btn-sm" onClick={() => setPreviewSale(sl)}>
                    <Eye size={13} /> Preview
                  </button>
                  <button className="btn btn-outline btn-sm" onClick={() => onPrintSale(sl)}>
                    <Printer size={13} /> Print
                  </button>
                  <button className="btn btn-outline btn-sm" onClick={() => onShareSale(sl)}>
                    <Share2 size={13} /> WhatsApp
                  </button>
                  {sl.status !== 'RETURNED' && sl.status !== 'CANCELLED' && (
                    <button
                      className="btn btn-outline btn-sm"
                      style={{ color: 'var(--rose)' }}
                      onClick={() => openReturnDialog(sl)}
                    >
                      <RotateCcw size={13} /> Return / Cancel
                    </button>
                  )}
                </div>
              </div>
            </div>
          ))}
        </div>
      )}

      {/* RECEIPT PREVIEW MODAL */}
      {previewSale && (
        <div className="modal-backdrop" onClick={() => setPreviewSale(null)}>
          <div className="modal-card col" style={{ gap: 12 }} onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <h3 style={{ margin: 0 }}>Receipt Preview</h3>
              <button className="btn btn-outline btn-sm" onClick={() => setPreviewSale(null)}><X size={15} /></button>
            </div>
            <div style={{ background: '#fff', color: '#0f172a', border: '1px dashed #94a3b8', borderRadius: 12, padding: 14, fontSize: 13, lineHeight: 1.45 }}>
              <div style={{ textAlign: 'center', fontWeight: 900, fontSize: 16 }}>{shop.name}</div>
              {shop.address && <div style={{ textAlign: 'center', fontSize: 12 }}>{shop.address}</div>}
              {shop.phone && <div style={{ textAlign: 'center', fontSize: 12 }}>Tel: {shop.phone}</div>}
              <div style={{ borderTop: '1px dashed #94a3b8', margin: '8px 0' }} />
              <div><strong>Invoice:</strong> {previewSale.invoiceNumber}</div>
              <div>Date: {formatDateTime(previewSale.createdAt)}</div>
              <div>Customer: {previewSale.customerName || 'Walk-in'}</div>
              <div style={{ borderTop: '1px dashed #94a3b8', margin: '8px 0' }} />
              <div>{previewSale.notes || 'Sale items'}</div>
              <div style={{ borderTop: '1px dashed #94a3b8', margin: '8px 0' }} />
              <div className="row-between"><span>Subtotal</span><span className="tnum">{formatMoney(previewSale.subtotalCents, cur)}</span></div>
              {(previewSale.itemDiscountCents + previewSale.billDiscountCents) > 0 && (
                <div className="row-between"><span>Discount</span><span className="tnum">-{formatMoney(previewSale.itemDiscountCents + previewSale.billDiscountCents, cur)}</span></div>
              )}
              <div className="row-between" style={{ fontWeight: 900, fontSize: 15, marginTop: 4 }}>
                <span>TOTAL</span><span className="tnum">{formatMoney(previewSale.grandTotalCents, cur)}</span>
              </div>
              <div className="row-between"><span>Paid ({previewSale.paymentMethod})</span><span className="tnum">{formatMoney(previewSale.paidAmountCents, cur)}</span></div>
              {previewSale.changeAmountCents > 0 && <div className="row-between"><span>Change</span><span className="tnum">{formatMoney(previewSale.changeAmountCents, cur)}</span></div>}
              {previewSale.creditAmountCents > 0 && <div className="row-between" style={{ color: '#dc2626', fontWeight: 800 }}><span>Balance Due</span><span className="tnum">{formatMoney(previewSale.creditAmountCents, cur)}</span></div>}
            </div>
            <div className="grid-2">
              <button className="btn btn-primary" onClick={() => onPrintSale(previewSale)}><Printer size={15} /> Print</button>
              <button className="btn btn-outline" onClick={() => onShareSale(previewSale)}><Share2 size={15} /> WhatsApp</button>
            </div>
          </div>
        </div>
      )}

      {/* RETURN / CANCEL MODAL (AUTO-RESTORES STOCK!) */}
      {returnTarget && (
        <div className="modal-backdrop" onClick={() => setReturnTarget(null)}>
          <div className="modal-card col" style={{ gap: 10, maxHeight: '88dvh', overflowY: 'auto' }} onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <h3 style={{ margin: 0 }}>Return / Cancel {returnTarget.invoiceNumber}</h3>
              <button className="btn btn-outline btn-sm" onClick={() => setReturnTarget(null)}><X size={15} /></button>
            </div>
            <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
              Bill Total: <strong>{formatMoney(returnTarget.grandTotalCents, cur)}</strong> • Stock automatically adds back to inventory ✓
            </div>

            {returnLines.length > 0 && (
              <div className="col" style={{ gap: 6, background: 'var(--surface-soft, rgba(148,163,184,0.08))', padding: 10, borderRadius: 12 }}>
                <div className="row-between">
                  <span style={{ fontSize: 12, fontWeight: 700 }}>Items to Return &amp; Restore to Stock</span>
                  <button
                    type="button"
                    className="btn btn-outline btn-sm"
                    onClick={() => {
                      const allSel = returnLines.every((it, i) => (selectedQtyByIdx[i] || 0) >= it.qty - 0.0001);
                      const next: Record<number, number> = {};
                      if (!allSel) returnLines.forEach((it, i) => { next[i] = it.qty; });
                      setSelectedQtyByIdx(next);
                      recalcRefundFromSelection(returnLines, next, returnTarget);
                    }}
                  >
                    {returnLines.every((it, i) => (selectedQtyByIdx[i] || 0) >= it.qty - 0.0001) ? 'Clear' : 'Select All'}
                  </button>
                </div>
                {returnLines.map((it, idx) => {
                  const curSel = selectedQtyByIdx[idx] || 0;
                  return (
                    <div key={`${it.productId}_${idx}`} className="row-between" style={{ gap: 8, padding: '4px 0', borderTop: idx > 0 ? '1px solid var(--border)' : 'none' }}>
                      <label className="row" style={{ gap: 8, flex: 1, cursor: 'pointer', minWidth: 0 }}>
                        <input
                          type="checkbox"
                          checked={curSel > 0}
                          onChange={(e) => {
                            const next = { ...selectedQtyByIdx, [idx]: e.target.checked ? it.qty : 0 };
                            setSelectedQtyByIdx(next);
                            recalcRefundFromSelection(returnLines, next, returnTarget);
                          }}
                        />
                        <div style={{ minWidth: 0 }}>
                          <div style={{ fontWeight: 700, fontSize: 13 }}>{it.name}</div>
                          <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>
                            Billed: {formatQty(it.qty)} {it.unit}
                          </div>
                        </div>
                      </label>
                      {curSel > 0 && it.qty > 1 && (
                        <div className="row" style={{ gap: 4 }}>
                          <button
                            type="button"
                            className="btn btn-outline btn-sm"
                            onClick={() => {
                              const next = { ...selectedQtyByIdx, [idx]: Math.max(0, curSel - 1) };
                              setSelectedQtyByIdx(next);
                              recalcRefundFromSelection(returnLines, next, returnTarget);
                            }}
                          >
                            <Minus size={12} />
                          </button>
                          <span className="tnum" style={{ fontWeight: 800, minWidth: 24, textAlign: 'center' }}>{formatQty(curSel)}</span>
                          <button
                            type="button"
                            className="btn btn-outline btn-sm"
                            onClick={() => {
                              const next = { ...selectedQtyByIdx, [idx]: Math.min(it.qty, curSel + 1) };
                              setSelectedQtyByIdx(next);
                              recalcRefundFromSelection(returnLines, next, returnTarget);
                            }}
                          >
                            <Plus size={12} />
                          </button>
                        </div>
                      )}
                    </div>
                  );
                })}
              </div>
            )}

            <div>
              <label className="label">Refund Amount ({cur})</label>
              <input className="input tnum" type="number" step="0.01" value={refundStr} onChange={(e) => setRefundStr(e.target.value)} />
            </div>
            <div>
              <label className="label">Reason</label>
              <input className="input" value={returnReason} onChange={(e) => setReturnReason(e.target.value)} />
            </div>
            <div className="col" style={{ gap: 8, marginTop: 4 }}>
              <button
                className="btn btn-primary"
                style={{ width: '100%', minHeight: 44 }}
                disabled={busy}
                onClick={async () => {
                  setBusy(true);
                  try {
                    const selItems = selectedReturnedPayload();
                    await onReturnOrCancel(returnTarget, toCents(refundStr), returnReason, false, selItems);
                    setReturnTarget(null);
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                <RotateCcw size={15} /> Refund &amp; Restore Stock
              </button>
              <button
                className="btn btn-rose"
                style={{ width: '100%', minHeight: 44 }}
                disabled={busy}
                onClick={async () => {
                  setBusy(true);
                  try {
                    const allItems: ReturnedLinePayload[] = returnLines.map((it) => ({
                      productId: it.productId,
                      name: it.name,
                      barcode: it.barcode,
                      qty: it.qty,
                    }));
                    await onReturnOrCancel(returnTarget, returnTarget.grandTotalCents, returnReason || 'Bill cancelled', true, allItems);
                    setReturnTarget(null);
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                <X size={15} /> Cancel / Delete Bill &amp; Restore Stock
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
