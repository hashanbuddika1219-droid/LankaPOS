import React, { useMemo, useState } from 'react';
import { Printer, Sparkles, Plus, Minus, Search, Trash2, CheckSquare, ArrowLeftRight, Camera, X, Save, Check } from 'lucide-react';
import type { BarcodeLabelPreset, ProductDoc, ShopDoc } from '../types';
import { formatMoney, formatQty, generateEan13 } from '../utils';
import {
  BARCODE_SIZE_OPTIONS,
  clampCustomLabelMm,
  loadSavedBarcodePrintOptions,
  renderBarcodeSvgDataUrl,
  resolveWebBarcodeDimensions,
  saveBarcodePrintOptions,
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
  const [savedOpts, setSavedOpts] = useState<BarcodePrintOptions>(() => loadSavedBarcodePrintOptions());
  const [opts, setOpts] = useState<BarcodePrintOptions>(() => loadSavedBarcodePrintOptions());
  const [customWText, setCustomWText] = useState<string>(() => String(loadSavedBarcodePrintOptions().customWidthMm ?? 30));
  const [customHText, setCustomHText] = useState<string>(() => String(loadSavedBarcodePrintOptions().customHeightMm ?? 15));

  const effectiveDims = useMemo(
    () => resolveWebBarcodeDimensions(shop, opts, printerWorkMode),
    [shop, opts, printerWorkMode]
  );

  const hasUnsaved =
    opts.preset !== savedOpts.preset ||
    (opts.customWidthMm ?? 30) !== (savedOpts.customWidthMm ?? 30) ||
    (opts.customHeightMm ?? 15) !== (savedOpts.customHeightMm ?? 15) ||
    opts.showShopName !== savedOpts.showShopName ||
    opts.showPrice !== savedOpts.showPrice ||
    opts.showUnit !== savedOpts.showUnit ||
    opts.showCodeText !== savedOpts.showCodeText;

  const handleSaveOpts = (silent = false) => {
    const normalized = saveBarcodePrintOptions(opts);
    setOpts(normalized);
    setSavedOpts(normalized);
    setCustomWText(String(normalized.customWidthMm ?? 30));
    setCustomHText(String(normalized.customHeightMm ?? 15));
    if (!silent) {
      const dims = resolveWebBarcodeDimensions(shop, normalized, printerWorkMode);
      onNotify(`Saved Barcode Size: ${dims.displayLabel} ✓`);
    }
  };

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

  const ultraCompactPreview = effectiveDims.isGapLabel && effectiveDims.heightMm <= 17;
  const compactPreview = effectiveDims.isGapLabel && effectiveDims.heightMm > 17 && effectiveDims.heightMm <= 22;
  const previewAspect = Math.max(1.2, Math.min(2.5, effectiveDims.widthMm / Math.max(1, effectiveDims.heightMm)));
  const previewSvg = useMemo(
    () => renderBarcodeSvgDataUrl(previewCode, ultraCompactPreview ? 28 : compactPreview ? 36 : 44),
    [previewCode, ultraCompactPreview, compactPreview]
  );

  const handlePrint = async () => {
    if (jobs.length === 0) return;
    if (hasUnsaved) handleSaveOpts(true);
    // Save auto-generated barcodes to Firestore first
    for (const j of jobs) {
      if (!j.product.barcode.trim() && j.barcodeValue) {
        await onSaveProduct({ ...j.product, barcode: j.barcodeValue });
      }
    }
    const mode = await smartPrintBarcodeLabels(shop, jobs, opts, printerWorkMode);
    onNotify(
      mode === 'direct'
        ? `Printed ${totalLabels} labels (${effectiveDims.displayLabel}) directly to printer ✓`
        : `Ready to print ${totalLabels} labels (${effectiveDims.displayLabel})!`
    );
  };

  const autoResolvedLabel =
    printerWorkMode === 'LABEL' ? '40×30 mm' : shop.paperWidthMm === 80 ? '80mm (2-Up)' : '58mm Roll';

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="row-between" style={{ flexWrap: 'wrap' }}>
        <div>
          <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Barcode Labels &amp; Print</h1>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
            Category batch printing • Auto-customize for 30×15mm, Thermal Stickers, AirPrint &amp; A4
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
          flexWrap: 'wrap',
          gap: 8,
          padding: '10px 13px',
          borderRadius: 12,
          cursor: 'pointer',
          background: printerWorkMode === 'LABEL' ? 'var(--amber-bg)' : 'var(--blue-soft)',
          border: `1px solid ${printerWorkMode === 'LABEL' ? 'var(--amber)' : 'var(--blue-tint)'}`,
          color: printerWorkMode === 'LABEL' ? 'var(--amber)' : 'var(--blue)',
          fontWeight: 800,
          fontSize: 13,
          textAlign: 'left',
        }}
      >
        <span style={{ flex: '1 1 180px' }}>
          {printerWorkMode === 'LABEL'
            ? `🏷️ Label Mode (${effectiveDims.displayLabel} • XP-365B / TSPL)`
            : `🧾 Receipt Mode (${shop.paperWidthMm === 80 ? '80mm 2-Up' : '58mm'} Roll)`}
        </span>
        <span
          style={{
            display: 'inline-flex',
            alignItems: 'center',
            gap: 4,
            background: printerWorkMode === 'LABEL' ? '#d97706' : '#2563eb',
            color: '#fff',
            padding: '5px 11px',
            borderRadius: 999,
            fontSize: 11.5,
            flexShrink: 0,
          }}
        >
          <ArrowLeftRight size={13} /> {printerWorkMode === 'LABEL' ? 'Switch → Bill' : 'Switch → Label'}
        </span>
      </button>

      {/* Size Dropdown + Save + Auto-Customized Live Preview Card */}
      <div className="card col" style={{ gap: 10 }}>
        <div className="row-between" style={{ flexWrap: 'wrap', gap: 6 }}>
          <span className="badge badge-emerald">
            Active Size: {effectiveDims.displayLabel} ({effectiveDims.widthMm}×{effectiveDims.heightMm}mm)
          </span>
          <span style={{ fontSize: 11.5, color: 'var(--text-subtle)', fontWeight: 700 }}>AUTO-FIT LIVE PREVIEW</span>
        </div>

        {/* Arrow Dropdown Size Selector + Persistent Save Button */}
        <div className="row" style={{ gap: 8, alignItems: 'flex-end', flexWrap: 'wrap' }}>
          <div style={{ flex: '1 1 210px', minWidth: 0 }}>
            <label style={{ display: 'block', fontSize: 11.5, fontWeight: 700, color: 'var(--text-subtle)', marginBottom: 4 }}>
              Sticker / Label Size (▼ තෝරන්න)
            </label>
            <select
              className="select"
              value={opts.preset}
              onChange={(e) => setOpts((o) => ({ ...o, preset: e.target.value as BarcodeLabelPreset }))}
              style={{ width: '100%', fontWeight: 700, textOverflow: 'ellipsis' }}
            >
              {BARCODE_SIZE_OPTIONS.map((sz) => (
                <option key={sz.id} value={sz.id}>
                  {sz.id === 'AUTO' ? `Auto (${autoResolvedLabel})` : `${sz.label} (${sz.subtitle})`}
                </option>
              ))}
            </select>
          </div>
          <button
            type="button"
            className={`btn ${hasUnsaved ? 'btn-primary' : 'btn-outline'}`}
            onClick={() => handleSaveOpts(false)}
            style={{
              height: 42,
              flexShrink: 0,
              borderColor: hasUnsaved ? undefined : 'var(--emerald)',
              color: hasUnsaved ? '#fff' : 'var(--emerald)',
              background: hasUnsaved ? undefined : 'var(--emerald-bg)',
            }}
          >
            {hasUnsaved ? <Save size={15} /> : <Check size={15} />}
            {hasUnsaved ? 'Save Size' : 'Saved ✓'}
          </button>
        </div>

        {/* Custom Width × Height (mm) Inputs when CUSTOM is chosen */}
        {opts.preset === 'CUSTOM' && (
          <div className="row" style={{ gap: 8 }}>
            <div style={{ flex: 1, minWidth: 0 }}>
              <label style={{ display: 'block', fontSize: 11, fontWeight: 700, color: 'var(--text-subtle)', marginBottom: 3 }}>
                Width (20–80 mm)
              </label>
              <input
                className="input tnum"
                type="number"
                min={20}
                max={80}
                value={customWText}
                onChange={(e) => {
                  setCustomWText(e.target.value);
                  const n = parseInt(e.target.value, 10);
                  if (!Number.isNaN(n)) {
                    const c = clampCustomLabelMm(n, opts.customHeightMm);
                    setOpts((o) => ({ ...o, customWidthMm: c.widthMm }));
                  }
                }}
              />
            </div>
            <div style={{ flex: 1, minWidth: 0 }}>
              <label style={{ display: 'block', fontSize: 11, fontWeight: 700, color: 'var(--text-subtle)', marginBottom: 3 }}>
                Height (12–60 mm)
              </label>
              <input
                className="input tnum"
                type="number"
                min={12}
                max={60}
                value={customHText}
                onChange={(e) => {
                  setCustomHText(e.target.value);
                  const n = parseInt(e.target.value, 10);
                  if (!Number.isNaN(n)) {
                    const c = clampCustomLabelMm(opts.customWidthMm, n);
                    setOpts((o) => ({ ...o, customHeightMm: c.heightMm }));
                  }
                }}
              />
            </div>
          </div>
        )}

        {previewProd && (
          <div
            style={{
              maxWidth: ultraCompactPreview ? 235 : 285,
              aspectRatio: `${previewAspect}`,
              margin: '4px auto',
              width: '100%',
              background: '#ffffff',
              color: '#0f172a',
              border: '1.5px dashed #cbd5e1',
              borderRadius: 12,
              padding: ultraCompactPreview ? '6px 10px' : compactPreview ? '8px 10px' : '10px 12px',
              textAlign: 'center',
              display: 'flex',
              flexDirection: 'column',
              justifyContent: 'center',
              alignItems: 'center',
              gap: ultraCompactPreview ? 1 : 2,
              overflow: 'hidden',
              boxSizing: 'border-box',
            }}
          >
            {opts.showShopName && (
              <div
                style={{
                  fontSize: ultraCompactPreview ? 9.5 : compactPreview ? 10.5 : 11,
                  fontWeight: 700,
                  color: '#334155',
                  maxWidth: '100%',
                  overflow: 'hidden',
                  textOverflow: 'ellipsis',
                  whiteSpace: 'nowrap',
                }}
              >
                {shop.name}
              </div>
            )}
            <div
              style={{
                fontSize: ultraCompactPreview ? (opts.showShopName ? 11 : 12) : compactPreview ? 12.5 : 13.5,
                fontWeight: 800,
                color: '#0f172a',
                maxWidth: '100%',
                overflow: 'hidden',
                textOverflow: 'ellipsis',
                whiteSpace: 'nowrap',
              }}
            >
              {previewProd.name}
            </div>
            <img
              src={previewSvg}
              alt="Barcode Preview"
              style={{
                maxWidth: '95%',
                height: ultraCompactPreview ? (opts.showShopName && opts.showCodeText && opts.showPrice ? 34 : 42) : compactPreview ? 42 : 48,
                objectFit: 'contain',
              }}
            />
            {opts.showCodeText && (
              <div style={{ fontSize: ultraCompactPreview ? 9.5 : 11, fontFamily: 'monospace', color: '#334155', fontWeight: 600 }}>
                {previewCode}
              </div>
            )}
            {opts.showPrice && (
              <div style={{ fontSize: ultraCompactPreview ? 12 : compactPreview ? 13.5 : 15, fontWeight: 900, color: '#0f172a' }}>
                {formatMoney(previewProd.sellingPriceCents, shop.currency)}
                {opts.showUnit && previewProd.unit ? ` / ${previewProd.unit}` : ''}
              </div>
            )}
          </div>
        )}

        <div className="row" style={{ flexWrap: 'wrap', gap: 6 }}>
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

        <div className="row" style={{ flexWrap: 'wrap', gap: 6 }}>
          <button
            className="btn btn-outline btn-sm"
            onClick={() => {
              activeProducts.forEach((p) => setCopies(p, (queue[p.id]?.copies || 0) + 1));
              onNotify(`Added +1 label for ${activeProducts.length} items in ${selectedCat}`);
            }}
          >
            <CheckSquare size={14} /> +1 All ({selectedCat})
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
            <Sparkles size={14} /> Auto-Gen Missing
          </button>
        </div>
      </div>

      {/* Product Rows with Quantity Stepper */}
      {activeProducts.length === 0 ? (
        <div className="card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-subtle)' }}>
          No products in <strong>{selectedCat}</strong>. Add items in Inventory first.
        </div>
      ) : (
        <div className="desktop-card-grid">
          {activeProducts.map((p) => {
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
          })}
        </div>
      )}
    </div>
  );
};
