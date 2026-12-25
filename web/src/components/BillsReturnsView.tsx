import React, { useMemo, useState } from 'react';
import { Eye, Printer, RotateCcw, Search, Share2, X } from 'lucide-react';
import type { SaleDoc, ShopDoc } from '../types';
import { formatDateTime, formatMoney, toCents } from '../utils';

interface Props {
  shop: ShopDoc;
  sales: SaleDoc[];
  onPrintSale: (sale: SaleDoc) => void;
  onShareSale: (sale: SaleDoc) => void;
  onReturnOrCancel: (sale: SaleDoc, refundCents: number, reason: string, cancelBill: boolean) => Promise<void>;
}

export const BillsReturnsView: React.FC<Props> = ({
  shop,
  sales,
  onPrintSale,
  onShareSale,
  onReturnOrCancel,
}) => {
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<'ALL' | 'COMPLETED' | 'CREDIT' | 'RETURNED'>('ALL');
  const [previewSale, setPreviewSale] = useState<SaleDoc | null>(null);
  const [returnTarget, setReturnTarget] = useState<SaleDoc | null>(null);
  const [refundStr, setRefundStr] = useState('');
  const [returnReason, setReturnReason] = useState('Customer return');
  const [busy, setBusy] = useState(false);

  const cur = shop.currency || 'LKR';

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
        filtered.slice(0, 120).map((sl) => (
          <div key={sl.id} className="card col" style={{ gap: 6 }}>
            <div className="row-between">
              <strong style={{ fontSize: 15 }}>{sl.invoiceNumber}</strong>
              <span className={`badge ${statusBadgeClass(sl.status)}`}>{sl.status}</span>
            </div>
            <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
              {sl.customerName || 'Walk-in'} • {formatDateTime(sl.createdAt)} • {sl.paymentMethod}
            </div>
            {sl.notes && <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>{sl.notes}</div>}
            <div className="row-between" style={{ flexWrap: 'wrap', marginTop: 2 }}>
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
                    onClick={() => {
                      setReturnTarget(sl);
                      setRefundStr(((sl.grandTotalCents - sl.returnedTotalCents) / 100).toFixed(2));
                      setReturnReason('Customer return');
                    }}
                  >
                    <RotateCcw size={13} /> Return
                  </button>
                )}
              </div>
            </div>
          </div>
        ))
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

      {/* RETURN / CANCEL MODAL */}
      {returnTarget && (
        <div className="modal-backdrop" onClick={() => setReturnTarget(null)}>
          <div className="modal-card col" style={{ gap: 10 }} onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <h3 style={{ margin: 0 }}>Return / Cancel {returnTarget.invoiceNumber}</h3>
              <button className="btn btn-outline btn-sm" onClick={() => setReturnTarget(null)}><X size={15} /></button>
            </div>
            <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
              Bill Total: <strong>{formatMoney(returnTarget.grandTotalCents, cur)}</strong>
            </div>
            <div>
              <label className="label">Refund Amount ({cur})</label>
              <input className="input tnum" type="number" step="0.01" value={refundStr} onChange={(e) => setRefundStr(e.target.value)} />
            </div>
            <div>
              <label className="label">Reason</label>
              <input className="input" value={returnReason} onChange={(e) => setReturnReason(e.target.value)} />
            </div>
            <div className="grid-2">
              <button
                className="btn btn-primary"
                disabled={busy}
                onClick={async () => {
                  setBusy(true);
                  try {
                    await onReturnOrCancel(returnTarget, toCents(refundStr), returnReason, false);
                    setReturnTarget(null);
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                Process Return
              </button>
              <button
                className="btn btn-rose"
                disabled={busy}
                onClick={async () => {
                  setBusy(true);
                  try {
                    await onReturnOrCancel(returnTarget, returnTarget.grandTotalCents, returnReason || 'Bill cancelled', true);
                    setReturnTarget(null);
                  } finally {
                    setBusy(false);
                  }
                }}
              >
                Cancel Full Bill
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
