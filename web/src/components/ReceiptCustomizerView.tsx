import React, { useMemo, useRef, useState } from 'react';
import { Check, Image as ImageIcon, Printer, Trash2 } from 'lucide-react';
import type { CartItem, SaleDoc, ShopDoc } from '../types';
import { formatDateTime, formatMoney, formatPlain } from '../utils';
import type { PrinterWorkMode } from '../printEngine';
import { getCustomLogoDataUrl, setCustomLogoDataUrl, smartPrintReceipt } from '../webThermalPrinter';

interface Props {
  shop: ShopDoc;
  printerWorkMode: PrinterWorkMode;
  onSaveShop: (shop: ShopDoc) => Promise<void>;
  onNotify: (msg: string) => void;
}

const FOOTER_PRESETS = [
  'ස්තූතියි! නැවත එන්න.\nThank you! Come again.',
  'Thank you! Come again.',
  'நன்றி! மீண்டும் வருக.',
  'No returns after 7 days.',
];

export const ReceiptCustomizerView: React.FC<Props> = ({
  shop,
  printerWorkMode,
  onSaveShop,
  onNotify,
}) => {
  const [draft, setDraft] = useState<ShopDoc>(shop);
  const [logoData, setLogoData] = useState<string>(() => getCustomLogoDataUrl());
  const fileRef = useRef<HTMLInputElement>(null);

  const sampleSale: SaleDoc = useMemo(() => {
    const taxCents = draft.taxEnabled ? Math.round((180000 * (draft.taxRate || 0)) / 100) : 0;
    const grand = 180000 + taxCents;
    return {
      id: 'sample',
      shopId: draft.id,
      ownerUid: draft.ownerUid,
      invoiceNumber: `${draft.invoicePrefix || 'INV'}-261225-0001`,
      status: 'COMPLETED',
      customerId: '',
      customerName: 'Kasun Perera',
      cashierName: 'Admin',
      branchName: 'Main',
      subtotalCents: 185000,
      itemDiscountCents: 5000,
      billDiscountCents: 0,
      taxCents,
      grandTotalCents: grand,
      totalCostCents: 140000,
      profitCents: 40000,
      returnedTotalCents: 0,
      paymentMethod: 'CASH',
      cashPaidCents: 200000,
      cardPaidCents: 0,
      bankPaidCents: 0,
      paidAmountCents: grand,
      creditAmountCents: 0,
      changeAmountCents: Math.max(0, 200000 - grand),
      notes: 'Samba Rice 5kg (1 bag), Ceylon Tea 200g (1 pkt)',
      createdAt: Date.now(),
      updatedAt: Date.now(),
    };
  }, [draft]);

  const sampleItems: CartItem[] = useMemo(
    () => [
      { productId: 's1', name: 'Samba Rice 5kg', barcode: '', unit: 'bag', qty: 1, purchasePriceCents: 110000, unitPriceCents: 135000, discountCents: 5000 },
      { productId: 's2', name: 'Ceylon Tea 200g', barcode: '', unit: 'pkt', qty: 1, purchasePriceCents: 30000, unitPriceCents: 50000, discountCents: 0 },
    ],
    []
  );

  const handleUploadLogo = (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    if (!file) return;
    const reader = new FileReader();
    reader.onload = () => {
      const img = new Image();
      img.onload = () => {
        const maxSide = 260;
        const scale = Math.min(1, maxSide / Math.max(img.width, img.height));
        const c = document.createElement('canvas');
        c.width = Math.max(40, Math.round(img.width * scale));
        c.height = Math.max(40, Math.round(img.height * scale));
        const ctx = c.getContext('2d')!;
        ctx.fillStyle = '#ffffff';
        ctx.fillRect(0, 0, c.width, c.height);
        ctx.drawImage(img, 0, 0, c.width, c.height);
        const compressed = c.toDataURL('image/png');
        setCustomLogoDataUrl(compressed);
        setLogoData(compressed);
        setDraft((d) => ({ ...d, showLogo: true }));
        onNotify('Shop logo updated! Tap Save Receipt Design to sync ✓');
      };
      img.src = String(reader.result || '');
    };
    reader.readAsDataURL(file);
  };

  const toggleItems: [keyof ShopDoc, string][] = [
    ['showLogo', 'Shop Logo'],
    ['showAddress', 'Shop Address'],
    ['showPhone', 'Phone Number'],
    ['showBrn', 'BRN Number'],
    ['showTin', 'TIN Number'],
    ['showDateTime', 'Date & Time'],
    ['showCashier', 'Cashier Name'],
    ['showCustomer', 'Customer Name'],
    ['showDiscounts', 'Discounts Breakdown'],
    ['showPaymentBreakdown', 'Payment / Change / Balance'],
    ['showAppBranding', '"Powered by BILLQIVA" Footer'],
  ];

  const cur = draft.currency || 'LKR';
  const fontPx = draft.receiptFontSize === 'COMPACT' ? 11 : draft.receiptFontSize === 'LARGE' ? 14 : 12.5;
  const logoH = draft.logoSize === 'SMALL' ? 32 : draft.logoSize === 'LARGE' ? 62 : 46;

  return (
    <div className="col" style={{ gap: 12 }}>
      <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Receipt &amp; Logo Customizer</h2>

      {/* LIVE THERMAL RECEIPT PREVIEW */}
      <div className="col" style={{ alignItems: 'center', gap: 6 }}>
        <span style={{ fontSize: 11.5, fontWeight: 800, color: 'var(--text-subtle)' }}>
          LIVE RECEIPT PREVIEW ({draft.paperWidthMm}mm)
        </span>
        <div
          style={{
            width: '100%',
            maxWidth: draft.paperWidthMm === 80 ? 340 : 280,
            background: '#ffffff',
            color: '#0f172a',
            border: '1px solid #cbd5e1',
            borderTop: '4px solid var(--blue)',
            borderRadius: 14,
            boxShadow: '0 8px 24px rgba(15,23,42,0.08)',
            fontSize: fontPx,
            padding: `${draft.showLogo ? 18 : 22}px 18px 18px`,
            lineHeight: 1.4,
          }}
        >
          <div style={{ textAlign: draft.headerAlign === 'LEFT' ? 'left' : 'center' }}>
            {draft.showLogo && (
              <img
                src={logoData || '/zelvo-logo.png'}
                alt="Logo"
                style={{
                  maxHeight: logoH,
                  maxWidth: '68%',
                  width: 'auto',
                  height: 'auto',
                  objectFit: 'contain',
                  marginBottom: 6,
                  display: draft.headerAlign === 'LEFT' ? 'inline-block' : 'block',
                  marginLeft: draft.headerAlign === 'LEFT' ? 0 : 'auto',
                  marginRight: draft.headerAlign === 'LEFT' ? 0 : 'auto',
                }}
              />
            )}
            <div style={{ fontSize: (draft.name || '').length > 24 ? fontPx + 2.5 : fontPx + 4, fontWeight: 900 }}>{draft.name || 'ZELVO'}</div>
            {draft.headerNote && <div>{draft.headerNote}</div>}
            {draft.showAddress && draft.address && <div>{draft.address}</div>}
            {draft.showPhone && draft.phone && <div>Tel: {draft.phone}</div>}
            {((draft.showBrn && draft.brn) || (draft.showTin && draft.tin)) && (
              <div style={{ fontSize: fontPx - 1.5, color: '#475569' }}>
                {[draft.showBrn && draft.brn ? `BRN: ${draft.brn}` : '', draft.showTin && draft.tin ? `TIN: ${draft.tin}` : '']
                  .filter(Boolean)
                  .join('  •  ')}
              </div>
            )}
          </div>
          <div style={{ borderTop: '1px dashed #94a3b8', margin: '8px 0' }} />
          <div className="row-between" style={{ alignItems: 'center' }}>
            <span><strong>Invoice:</strong> {sampleSale.invoiceNumber}</span>
            <span style={{ background: '#ecfdf5', color: '#047857', borderRadius: 999, padding: '1px 7px', fontSize: 10, fontWeight: 800 }}>✓ PAID</span>
          </div>
          {draft.showDateTime && <div>Date: {formatDateTime(sampleSale.createdAt)}</div>}
          {draft.showCashier && <div>Cashier: {sampleSale.cashierName}</div>}
          {draft.showCustomer && <div>Customer: {sampleSale.customerName}</div>}
          <div style={{ borderTop: '1px dashed #94a3b8', margin: '8px 0' }} />
          {sampleItems.map((it) => (
            <div key={it.productId} style={{ marginBottom: 5 }}>
              <div className="row-between" style={{ fontWeight: 700 }}>
                <span>{it.name}</span>
                <span className="tnum">{formatPlain(it.qty * it.unitPriceCents - it.discountCents)}</span>
              </div>
              <div style={{ fontSize: fontPx - 1.5, color: '#475569' }}>
                {it.qty} {it.unit} × {formatPlain(it.unitPriceCents)}
                {draft.showDiscounts && it.discountCents > 0 ? ` (-${formatPlain(it.discountCents)})` : ''}
              </div>
            </div>
          ))}
          <div style={{ borderTop: '1px dashed #94a3b8', margin: '8px 0' }} />
          <div className="row-between"><span>Subtotal</span><span className="tnum">{formatMoney(sampleSale.subtotalCents, cur)}</span></div>
          {draft.showDiscounts && (
            <div className="row-between"><span>Discount</span><span className="tnum">-{formatMoney(5000, cur)}</span></div>
          )}
          {sampleSale.taxCents > 0 && (
            <div className="row-between"><span>Tax ({draft.taxRate}%)</span><span className="tnum">{formatMoney(sampleSale.taxCents, cur)}</span></div>
          )}
          <div className="row-between" style={{ fontWeight: 900, fontSize: fontPx + 2.5, marginTop: 4, background: '#f8fafc', padding: '6px 8px', borderRadius: 8 }}>
            <span>TOTAL</span>
            <span className="tnum">{formatMoney(sampleSale.grandTotalCents, cur)}</span>
          </div>
          {draft.showPaymentBreakdown && (
            <>
              <div style={{ borderTop: '1px dashed #94a3b8', margin: '8px 0' }} />
              <div className="row-between"><span>Cash (CASH)</span><span className="tnum">{formatMoney(sampleSale.cashPaidCents, cur)}</span></div>
              <div style={{ fontWeight: 700 }} className="row-between"><span>Change</span><span className="tnum">{formatMoney(sampleSale.changeAmountCents, cur)}</span></div>
            </>
          )}
          {draft.showDiscounts && (
            <div style={{ textAlign: 'center', marginTop: 7 }}>
              <span style={{ background: '#ecfdf5', color: '#047857', borderRadius: 999, padding: '2px 10px', fontSize: 10.5, fontWeight: 800 }}>
                ★ You Saved {formatMoney(5000, cur)} today!
              </span>
            </div>
          )}
          <div style={{ borderTop: '1px dashed #cbd5e1', margin: '8px 0 6px' }} />
          <div style={{ textAlign: 'center', fontSize: fontPx - 1.5, color: '#64748b' }}>Items: 2 • Qty: 2</div>
          <div style={{ textAlign: 'center', marginTop: 4, whiteSpace: 'pre-line', fontWeight: 600 }}>
            {!draft.receiptFooter || draft.receiptFooter.trim() === 'Thank you! Come again.'
              ? 'ස්තූතියි! නැවත එන්න.\nThank you! Come again.'
              : draft.receiptFooter}
          </div>
          {draft.showAppBranding && (
            <div style={{ textAlign: 'center', fontSize: 10, color: '#64748b', marginTop: 4 }}>Powered by BILLQIVA</div>
          )}
        </div>
      </div>

      {/* SHOP LOGO UPLOAD */}
      <div className="card col" style={{ gap: 10 }}>
        <div style={{ fontWeight: 800 }}>Shop Logo</div>
        <input ref={fileRef} type="file" accept="image/*" style={{ display: 'none' }} onChange={handleUploadLogo} />
        <div className="row">
          <button className="btn btn-primary" style={{ flex: 1 }} onClick={() => fileRef.current?.click()}>
            <ImageIcon size={16} /> {logoData ? 'Change Logo' : 'Upload Logo'}
          </button>
          {logoData && (
            <button
              className="btn btn-outline"
              style={{ color: 'var(--rose)' }}
              onClick={() => {
                setCustomLogoDataUrl('');
                setLogoData('');
                onNotify('Custom logo removed');
              }}
            >
              <Trash2 size={15} /> Remove
            </button>
          )}
        </div>
        <div className="chip-bar">
          {(['SMALL', 'MEDIUM', 'LARGE'] as const).map((sz) => (
            <button key={sz} className={`chip ${draft.logoSize === sz ? 'active' : ''}`} onClick={() => setDraft({ ...draft, logoSize: sz })}>
              {sz === 'SMALL' ? 'Small Logo' : sz === 'MEDIUM' ? 'Medium Logo' : 'Large Logo'}
            </button>
          ))}
        </div>
      </div>

      {/* LAYOUT, PAPER & TEXT */}
      <div className="card col" style={{ gap: 10 }}>
        <div style={{ fontWeight: 800 }}>Paper, Alignment &amp; Text Size</div>
        <div className="chip-bar">
          <button className={`chip ${draft.paperWidthMm === 58 ? 'active' : ''}`} onClick={() => setDraft({ ...draft, paperWidthMm: 58 })}>58mm Paper</button>
          <button className={`chip ${draft.paperWidthMm === 80 ? 'active' : ''}`} onClick={() => setDraft({ ...draft, paperWidthMm: 80 })}>80mm Paper</button>
        </div>
        <div className="chip-bar">
          <button className={`chip ${draft.headerAlign === 'CENTER' ? 'active' : ''}`} onClick={() => setDraft({ ...draft, headerAlign: 'CENTER' })}>Center Header</button>
          <button className={`chip ${draft.headerAlign === 'LEFT' ? 'active' : ''}`} onClick={() => setDraft({ ...draft, headerAlign: 'LEFT' })}>Left Header</button>
        </div>
        <div className="chip-bar">
          {(['COMPACT', 'NORMAL', 'LARGE'] as const).map((fs) => (
            <button key={fs} className={`chip ${draft.receiptFontSize === fs ? 'active' : ''}`} onClick={() => setDraft({ ...draft, receiptFontSize: fs })}>
              {fs === 'COMPACT' ? 'Small Font' : fs === 'NORMAL' ? 'Normal' : 'Large Font'}
            </button>
          ))}
        </div>
        <div>
          <label className="label">Header Tagline (optional)</label>
          <input className="input" placeholder="e.g. Quality Grocery Since 2010" value={draft.headerNote} onChange={(e) => setDraft({ ...draft, headerNote: e.target.value.slice(0, 200) })} />
        </div>
        <div>
          <label className="label">Footer Message</label>
          <input className="input" value={draft.receiptFooter} onChange={(e) => setDraft({ ...draft, receiptFooter: e.target.value.slice(0, 500) })} />
        </div>
        <div className="chip-bar">
          {FOOTER_PRESETS.map((preset) => (
            <button key={preset} className={`chip ${draft.receiptFooter === preset ? 'active' : ''}`} onClick={() => setDraft({ ...draft, receiptFooter: preset })}>
              {preset.slice(0, 20)}
            </button>
          ))}
        </div>
      </div>

      {/* SHOW / HIDE RECEIPT SECTIONS */}
      <div className="card col" style={{ gap: 6 }}>
        <div style={{ fontWeight: 800, marginBottom: 4 }}>Show / Hide Receipt Sections</div>
        {toggleItems.map(([key, label]) => (
          <label key={key} className="row-between" style={{ padding: '5px 0', borderBottom: '1px solid var(--border)', cursor: 'pointer' }}>
            <span style={{ fontSize: 13.5, fontWeight: 600 }}>{label}</span>
            <input
              type="checkbox"
              checked={Boolean(draft[key])}
              onChange={(e) => setDraft({ ...draft, [key]: e.target.checked })}
              style={{ width: 19, height: 19, accentColor: 'var(--blue)' }}
            />
          </label>
        ))}
      </div>

      {/* ACTIONS */}
      <div className="col" style={{ gap: 8 }}>
        <button
          className="btn btn-primary"
          style={{ width: '100%', height: 50 }}
          onClick={async () => {
            await onSaveShop(draft);
            onNotify('Receipt design saved & synced to Android + iOS ✓');
          }}
        >
          <Check size={18} /> Save Receipt Design
        </button>
        <button
          className="btn btn-outline"
          style={{ width: '100%', height: 46 }}
          onClick={async () => {
            await onSaveShop(draft);
            await smartPrintReceipt(draft, sampleSale, sampleItems, printerWorkMode);
            onNotify('Sample receipt sent to printer ✓');
          }}
        >
          <Printer size={16} /> Test Print Sample Receipt
        </button>
      </div>
    </div>
  );
};
