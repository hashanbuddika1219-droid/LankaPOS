import React, { useMemo, useState } from 'react';
import { Printer, Sparkles, Plus, Minus, Search, Trash2, CheckSquare, ArrowLeftRight, Camera, X } from 'lucide-react';
import type { BarcodeLabelPreset, ProductDoc, ShopDoc } from '../types';
import { formatMoney, formatQty, generateEan13 } from '../utils';
import {
  renderBarcodeSvgDataUrl,
  type BarcodePrintJob,
  type BarcodePrintOptions,
  type PrinterWorkMode,
} from '../printEngine';
import { smartPrintBarcodeLabels } from '../webThermalPrinter';
import { LiveScannerBox } from './LiveScannerBox';

interface Props {
  shop: ShopDoc;
  products: ProductDoc[];
  categories: string[];
  printerWorkMode: PrinterWorkMode;
  onTogglePrinterMode: () => void;
  onSaveProduct: (p: ProductDoc) => Promise<void>;
  onGenerateMissingInCategory: (cat: string) => Promise<void>;
  onNotify: (msg: string) => void;
}

const SIZE_OPTIONS: { id: BarcodeLabelPreset; label: string }[] = [
  { id: 'AUTO', label: 'Auto (Smart)' },
  { id: 'A4_SHEET', label: 'A4 Sticker (3×8)' },
  { id: '58MM', label: '58mm Roll' },
  { id: '80MM_2UP', label: '80mm (2-Up)' },
  { id: '40x30', label: '40×30mm Label' },
  { id: '50x30', label: '50×30mm Label' },
];

export const BarcodePrintView: React.FC<Props> = ({
  shop,
  products,
  categories,
  printerWorkMode,
  onTogglePrinterMode,
  onSaveProduct,
  onGenerateMissingInCategory,
  onNotify,
}) => {
  const [selectedCat, setSelectedCat] = useState('All');
  const [search, setSearch] = useState('');
  const [showSearchScan, setShowSearchScan] = useState(false);
  const [queue, setQueue] = useState<Record<string, BarcodePrintJob>>({});
  const [previewId, setPreviewId] = useState<string | null>(null);
  const [opts, setOpts] = useState<BarcodePrintOptions>({
    preset: 'AUTO',
    showShopName: true,
    showPrice: true,
    showUnit: true,
    showCodeText: true,
  });

  const activeProducts = useMemo(() => {
    const q = search.trim().toLowerCase();
    return products.filter((p) => {
      if (p.isDeleted) return false;
      const catOk = selectedCat === 'All' || p.category === selectedCat;
      const qOk =
        !q ||
        p.name.toLowerCase().includes(q) ||
        p.barcode.toLowerCase().includes(q) ||
        p.sku.toLowerCase().includes(q);
      return catOk && qOk;
    });
  }, [products, selectedCat, search]);

  const setCopies = (p: ProductDoc, count: number) => {
    const clamped = Math.max(0, Math.min(500, Math.round(count)));
    setPreviewId(p.id);
    setQueue((prev) => {
      const next = { ...prev };
      if (clamped <= 0) {
        delete next[p.id];
      } else {
        const code = p.barcode.trim() || prev[p.id]?.barcodeValue || generateEan13();
        next[p.id] = { product: p, barcodeValue: code, copies: clamped };
      }
      return next;
    });
  };

  const jobs = Object.values(queue);
  const totalLabels = jobs.reduce((s, j) => s + j.copies, 0);

  const previewProd =
    activeProducts.find((p) => p.id === previewId) ||
    jobs[0]?.product ||
    activeProducts[0] ||
    null;

  const previewCode = previewProd
    ? previewProd.barcode.trim() || queue[previewProd.id]?.barcodeValue || '2001234567893'
    : '2001234567893';

  const previewSvg = useMemo(() => renderBarcodeSvgDataUrl(previewCode, 44), [previewCode]);

  const handlePrint = async () => {
    if (jobs.length === 0) return;
    // Save auto-generated barcodes to Firestore first
    for (const j of jobs) {
      if (!j.product.barcode.trim() && j.barcodeValue) {
        await onSaveProduct({ ...j.product, barcode: j.barcodeValue });
      }
    }
    const mode = await smartPrintBarcodeLabels(shop, jobs, opts, printerWorkMode);
    onNotify(
      mode === 'direct'
        ? `Printed ${totalLabels} barcode labels directly to thermal printer ✓`
        : `Ready to print ${totalLabels} barcode labels!`
    );
  };

  const autoResolvedLabel =
    printerWorkMode === 'LABEL' ? '40×30mm Label' : shop.paperWidthMm === 80 ? '80mm (2-Up)' : '58mm Roll';

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="row-between" style={{ flexWrap: 'wrap' }}>
        <div>
          <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Barcode Labels &amp; Print</h1>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
            Category batch printing • Auto-size for AirPrint, Thermal &amp; A4 sticker sheets
          </div>
        </div>
        {totalLabels > 0 && (
          <div className="row">
            <button className="btn btn-outline btn-sm" onClick={() => setQueue({})}>
              <Trash2 size={14} /> Clear
            </button>
            <button className="btn btn-primary" onClick={handlePrint}>
              <Printer size={16} /> Print {totalLabels} Labels
            </button>
          </div>
        )}
      </div>

      {/* 1-Tap Printer Mode Toggle */}
      <button
        type="button"
        onClick={onTogglePrinterMode}
        style={{
          width: '100%',
          display: 'flex',
          alignItems: 'center',
          justifyContent: 'space-between',
          gap: 10,
          padding: '10px 13px',
          borderRadius: 12,
          cursor: 'pointer',
          background: printerWorkMode === 'LABEL' ? '#fffbeb' : '#eff6ff',
          border: `1px solid ${printerWorkMode === 'LABEL' ? '#f59e0b' : '#93c5fd'}`,
          color: printerWorkMode === 'LABEL' ? '#b45309' : '#1d4ed8',
          fontWeight: 800,
          fontSize: 13,
        }}
      >
        <span>
          {printerWorkMode === 'LABEL'
            ? '🏷️ Label Mode (40×30mm Stickers • XP-365B)'
            : `🧾 Receipt Mode (${shop.paperWidthMm === 80 ? '80mm 2-Up' : '58mm'} Roll)`}
        </span>
        <span
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: 4,
            background: printerWorkMode === 'LABEL' ? '#d97706' : '#2563eb',
            color: '#fff',
            padding: '4px 10px',
            borderRadius: 999,
            fontSize: 11.5,
          }}
        >
          <ArrowLeftRight size={13} /> {printerWorkMode === 'LABEL' ? 'Switch → Bill' : 'Switch → Label'}
        </span>
      </button>

      {/* Size & Live Preview Card */}
      <div className="card col" style={{ gap: 10 }}>
        <div className="row-between">
          <span className="badge badge-emerald">
            Auto Size: {opts.preset === 'AUTO' ? autoResolvedLabel : SIZE_OPTIONS.find((s) => s.id === opts.preset)?.label}
          </span>
          <span style={{ fontSize: 11.5, color: 'var(--text-subtle)', fontWeight: 700 }}>LIVE STICKER PREVIEW</span>
        </div>

        <div className="chip-bar">
          {SIZE_OPTIONS.map((sz) => (
            <button
              key={sz.id}
              className={`chip ${opts.preset === sz.id ? 'active' : ''}`}
              onClick={() => setOpts((o) => ({ ...o, preset: sz.id }))}
            >
              {sz.label}
            </button>
          ))}
        </div>

        {previewProd && (
          <div
            style={{
              maxWidth: 280,
              margin: '4px auto',
              width: '100%',
              background: '#fff',
              border: '1.5px dashed #cbd5e1',
              borderRadius: 12,
              padding: '10px 12px',
              textAlign: 'center',
            }}
          >
            {opts.showShopName && (
              <div style={{ fontSize: 11, fontWeight: 700, color: '#334155' }}>{shop.name}</div>
            )}
            <div style={{ fontSize: 13.5, fontWeight: 800, margin: '2px 0 4px' }}>{previewProd.name}</div>
            <img src={previewSvg} alt="Barcode Preview" style={{ maxWidth: '95%', height: 48, objectFit: 'contain' }} />
            {opts.showCodeText && (
              <div style={{ fontSize: 11, fontFamily: 'monospace', color: '#334155' }}>{previewCode}</div>
            )}
            {opts.showPrice && (
              <div style={{ fontSize: 15, fontWeight: 800, marginTop: 2 }}>
                {formatMoney(previewProd.sellingPriceCents, shop.currency)}
                {opts.showUnit && previewProd.unit ? ` / ${previewProd.unit}` : ''}
              </div>
            )}
          </div>
        )}

        <div className="chip-bar">
          <button className={`chip ${opts.showShopName ? 'active' : ''}`} onClick={() => setOpts((o) => ({ ...o, showShopName: !o.showShopName }))}>
            Shop Name
          </button>
          <button className={`chip ${opts.showPrice ? 'active' : ''}`} onClick={() => setOpts((o) => ({ ...o, showPrice: !o.showPrice }))}>
            Price
          </button>
          <button className={`chip ${opts.showUnit ? 'active' : ''}`} onClick={() => setOpts((o) => ({ ...o, showUnit: !o.showUnit }))}>
            Unit
          </button>
          <button className={`chip ${opts.showCodeText ? 'active' : ''}`} onClick={() => setOpts((o) => ({ ...o, showCodeText: !o.showCodeText }))}>
            Code #
          </button>
        </div>
      </div>

      {/* Category Filter + Search + Batch Actions */}
      <div className="card col" style={{ gap: 10 }}>
        <div style={{ position: 'relative' }}>
          <Search size={16} style={{ position: 'absolute', left: 12, top: 13, color: 'var(--blue)' }} />
          <input
            className="input"
            style={{ paddingLeft: 36, paddingRight: search ? 78 : 44 }}
            placeholder="Search product name, barcode or SKU..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
          {search && (
            <button
              type="button"
              title="Clear search"
              onClick={() => setSearch('')}
              style={{
                position: 'absolute',
                right: 40,
                top: 6,
                height: 30,
                width: 30,
                border: 'none',
                background: 'transparent',
                color: 'var(--text-subtle)',
                cursor: 'pointer',
                display: 'inline-flex',
                alignItems: 'center',
                justifyContent: 'center',
              }}
            >
              <X size={16} />
            </button>
          )}
          <button
            type="button"
            title="Scan Barcode to Search"
            onClick={() => setShowSearchScan((v) => !v)}
            style={{
              position: 'absolute',
              right: 6,
              top: 5,
              height: 32,
              width: 32,
              borderRadius: 9,
              border: 'none',
              background: showSearchScan ? 'var(--blue)' : 'var(--blue-soft)',
              color: showSearchScan ? '#fff' : 'var(--blue)',
              cursor: 'pointer',
              display: 'inline-flex',
              alignItems: 'center',
              justifyContent: 'center',
            }}
          >
            <Camera size={16} />
          </button>
        </div>
        {showSearchScan && (
          <div style={{ borderRadius: 12, overflow: 'hidden', border: '1.5px solid var(--blue)' }}>
            <LiveScannerBox
              isPaused={false}
              feedback={null}
              onDetected={(code) => {
                const clean = code.trim();
                if (clean) {
                  setSelectedCat('All');
                  setSearch(clean);
                  setShowSearchScan(false);
                  onNotify(`Found barcode: ${clean}`);
                }
              }}
            />
          </div>
        )}

        <div className="chip-bar">
          {categories.map((cat) => (
            <button
              key={cat}
              className={`chip ${selectedCat === cat ? 'active' : ''}`}
              onClick={() => setSelectedCat(cat)}
            >
              {cat}
            </button>
          ))}
        </div>

        <div className="chip-bar">
          <button
            className="btn btn-outline btn-sm"
            onClick={() => {
              activeProducts.forEach((p) => setCopies(p, (queue[p.id]?.copies || 0) + 1));
              onNotify(`Added +1 label for ${activeProducts.length} items in ${selectedCat}`);
            }}
          >
            <CheckSquare size={14} /> +1 All in {selectedCat}
          </button>
          <button
            className="btn btn-outline btn-sm"
            onClick={() => {
              let sum = 0;
              activeProducts.forEach((p) => {
                const q = Math.min(200, Math.max(0, Math.round(p.stockQty)));
                if (q > 0) {
                  setCopies(p, q);
                  sum += q;
                }
              });
              onNotify(sum > 0 ? `Queued ${sum} labels matching stock qty` : 'No positive stock in category');
            }}
          >
            Match Stock Qty
          </button>
          <button
            className="btn btn-outline btn-sm"
            onClick={() => onGenerateMissingInCategory(selectedCat)}
          >
            <Sparkles size={14} /> Auto-Gen Missing Barcodes
          </button>
        </div>
      </div>

      {/* Product Rows with Quantity Stepper */}
      <div className="col" style={{ gap: 8 }}>
        {activeProducts.length === 0 ? (
          <div className="card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-subtle)' }}>
            No products in <strong>{selectedCat}</strong>. Add items in Inventory first.
          </div>
        ) : (
          activeProducts.map((p) => {
            const qty = queue[p.id]?.copies || 0;
            const code = p.barcode.trim() || queue[p.id]?.barcodeValue || '';
            return (
              <div
                key={p.id}
                className="card"
                style={{
                  borderColor: qty > 0 ? 'var(--blue)' : undefined,
                  padding: 12,
                }}
                onClick={() => setPreviewId(p.id)}
              >
                <div className="row-between" style={{ marginBottom: 8 }}>
                  <div style={{ minWidth: 0, flex: 1 }}>
                    <div style={{ fontWeight: 700, fontSize: 14.5 }}>{p.name}</div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                      {p.category} • Stock: {formatQty(p.stockQty)} {p.unit} •{' '}
                      <span style={{ color: code ? 'var(--blue)' : 'var(--amber)', fontWeight: 600 }}>
                        {code || 'Auto EAN-13 on print'}
                      </span>
                    </div>
                  </div>
                  <div className="tnum" style={{ fontWeight: 800, color: 'var(--blue)', fontSize: 14 }}>
                    {formatMoney(p.sellingPriceCents, shop.currency)}
                  </div>
                </div>

                <div className="row-between" style={{ flexWrap: 'wrap', gap: 6 }}>
                  <div className="row" style={{ gap: 5 }}>
                    {[1, 5, 10, 20].map((preset) => (
                      <button
                        key={preset}
                        className={`chip ${qty === preset ? 'active' : ''}`}
                        style={{ padding: '4px 10px', fontSize: 11.5 }}
                        onClick={(e) => {
                          e.stopPropagation();
                          setCopies(p, preset);
                        }}
                      >
                        {preset}x
                      </button>
                    ))}
                  </div>
                  <div className="row" style={{ gap: 6 }}>
                    <button
                      className="btn btn-outline btn-sm"
                      disabled={qty <= 0}
                      onClick={(e) => {
                        e.stopPropagation();
                        setCopies(p, qty - 1);
                      }}
                    >
                      <Minus size={14} />
                    </button>
                    <input
                      type="number"
                      min={0}
                      max={500}
                      value={qty}
                      onClick={(e) => e.stopPropagation()}
                      onChange={(e) => setCopies(p, parseInt(e.target.value || '0', 10) || 0)}
                      className="input tnum"
                      style={{ width: 64, textAlign: 'center', padding: '5px 6px', fontWeight: 800 }}
                    />
                    <button
                      className="btn btn-outline btn-sm"
                      onClick={(e) => {
                        e.stopPropagation();
                        setCopies(p, qty + 1);
                      }}
                    >
                      <Plus size={14} />
                    </button>
                  </div>
                </div>
              </div>
            );
          })
        )}
      </div>
    </div>
  );
};
