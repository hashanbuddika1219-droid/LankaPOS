import React, { useMemo, useRef, useState } from 'react';
import { Plus, Search, QrCode, Edit3, Trash2, Sparkles, X, Star, Camera, Download, FileSpreadsheet, Upload, Smartphone } from 'lucide-react';
import type { ProductDoc, ShopDoc } from '../types';
import {
  DEFAULT_CATEGORIES,
  DEFAULT_UNITS,
  formatMoney,
  formatQty,
  generateEan13,
  makeId,
  toCents,
  unitBreakdownSummary,
} from '../utils';
import { loadSavedBarcodePrintOptions } from '../printEngine';
import { smartPrintBarcodeLabels } from '../webThermalPrinter';
import {
  downloadExcelFullSampleTemplate,
  downloadInventoryExcel,
  downloadPhoneCompactExcelTemplate,
  downloadPhoneEasyFillHtmlForm,
  parseProductImportFile,
  type ImportedProductDraft,
} from '../xlsxCodec';
import { LiveScannerBox } from './LiveScannerBox';

interface Props {
  shop: ShopDoc;
  uid: string;
  products: ProductDoc[];
  categories: string[];
  onSaveProduct: (p: ProductDoc) => Promise<void>;
  onBulkImportProducts: (drafts: ImportedProductDraft[]) => Promise<number>;
  onOpenBarcodeStudio: () => void;
  onNotify: (msg: string) => void;
}

export const InventoryView: React.FC<Props> = ({
  shop,
  uid,
  products,
  categories,
  onSaveProduct,
  onBulkImportProducts,
  onOpenBarcodeStudio,
  onNotify,
}) => {
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<'ALL' | 'PINNED' | 'LOW' | 'OUT'>('ALL');
  const [editing, setEditing] = useState<ProductDoc | null>(null);
  const [showEditor, setShowEditor] = useState(false);
  const [showCamScan, setShowCamScan] = useState(false);
  const [showSearchScan, setShowSearchScan] = useState(false);
  const [showImportModal, setShowImportModal] = useState(false);
  const [pendingImport, setPendingImport] = useState<{ fileName: string; items: ImportedProductDraft[]; skipped: number } | null>(null);
  const [importingBusy, setImportingBusy] = useState(false);
  const fileInputRef = useRef<HTMLInputElement | null>(null);

  // Editor fields (full Android parity)
  const [name, setName] = useState('');
  const [barcode, setBarcode] = useState('');
  const [sku, setSku] = useState('');
  const [brand, setBrand] = useState('');
  const [category, setCategory] = useState('General');
  const [unit, setUnit] = useState('pcs');
  const [sellStr, setSellStr] = useState('');
  const [costStr, setCostStr] = useState('');
  const [wsPriceStr, setWsPriceStr] = useState('');
  const [wsMinStr, setWsMinStr] = useState('');
  const [stockStr, setStockStr] = useState('');
  const [minStockStr, setMinStockStr] = useState('5');
  const [batchNo, setBatchNo] = useState('');
  const [expiryDate, setExpiryDate] = useState('');
  const [quickPrintTarget, setQuickPrintTarget] = useState<ProductDoc | null>(null);
  const [quickCopies, setQuickCopies] = useState(5);

  const cur = shop.currency || 'LKR';
  const active = useMemo(() => products.filter((p) => !p.isDeleted), [products]);

  const filtered = useMemo(() => {
    const q = search.trim().toLowerCase();
    return active
      .filter((p) => {
        const fOk =
          filter === 'ALL' ||
          (filter === 'PINNED' && Boolean(p.isFavorite)) ||
          (filter === 'LOW' && p.stockQty > 0 && p.stockQty <= p.minStock) ||
          (filter === 'OUT' && p.stockQty <= 0);
        const qOk =
          !q ||
          p.name.toLowerCase().includes(q) ||
          p.barcode.toLowerCase().includes(q) ||
          p.sku.toLowerCase().includes(q) ||
          p.category.toLowerCase().includes(q);
        return fOk && qOk;
      })
      .sort((a, b) => Number(Boolean(b.isFavorite)) - Number(Boolean(a.isFavorite)) || a.name.localeCompare(b.name));
  }, [active, search, filter]);

  const allCategoryChoices = useMemo(
    () => Array.from(new Set([...categories.filter((c) => c !== 'All'), ...DEFAULT_CATEGORIES])),
    [categories]
  );

  const openNew = () => {
    setEditing(null);
    setName('');
    setBarcode('');
    setSku('');
    setBrand('');
    setCategory('General');
    setUnit('pcs');
    setSellStr('');
    setCostStr('');
    setWsPriceStr('');
    setWsMinStr('');
    setStockStr('');
    setMinStockStr('5');
    setBatchNo('');
    setExpiryDate('');
    setShowCamScan(false);
    setShowEditor(true);
  };

  const openEdit = (p: ProductDoc) => {
    setEditing(p);
    setName(p.name);
    setBarcode(p.barcode);
    setSku(p.sku || '');
    setBrand(p.brand || '');
    setCategory(p.category || 'General');
    setUnit(p.unit || 'pcs');
    setSellStr((p.sellingPriceCents / 100).toString());
    setCostStr(p.purchasePriceCents > 0 ? (p.purchasePriceCents / 100).toString() : '');
    setWsPriceStr(p.wholesalePriceCents > 0 ? (p.wholesalePriceCents / 100).toString() : '');
    setWsMinStr(p.wholesaleMinQty > 0 ? p.wholesaleMinQty.toString() : '');
    setStockStr(p.stockQty.toString());
    setMinStockStr(p.minStock.toString());
    setBatchNo(p.batchNumber || '');
    setExpiryDate(p.expiryDateMillis ? new Date(p.expiryDateMillis).toISOString().slice(0, 10) : '');
    setShowCamScan(false);
    setShowEditor(true);
  };

  const saveForm = async (addAnother: boolean) => {
    if (!name.trim()) {
      onNotify('Enter product name');
      return;
    }
    const sellCents = toCents(sellStr);
    const expMs = expiryDate ? new Date(expiryDate).getTime() : null;
    const doc: ProductDoc = {
      id: editing?.id || makeId('prd'),
      shopId: shop.id,
      ownerUid: uid,
      name: name.trim(),
      barcode: barcode.trim(),
      extraBarcodes: editing?.extraBarcodes || '',
      sku: sku.trim(),
      category: category.trim() || 'General',
      brand: brand.trim(),
      unit: unit.trim() || 'pcs',
      purchasePriceCents: toCents(costStr),
      sellingPriceCents: sellCents,
      wholesalePriceCents: toCents(wsPriceStr),
      wholesaleMinQty: Math.max(0, parseFloat(wsMinStr) || 0),
      stockQty: parseFloat(stockStr) || 0,
      minStock: Math.max(0, parseFloat(minStockStr) || 5),
      soldCount: editing?.soldCount || 0,
      batchNumber: batchNo.trim(),
      expiryDateMillis: Number.isFinite(expMs as number) ? expMs : null,
      isFavorite: Boolean(editing?.isFavorite),
      isDeleted: false,
      updatedAt: Date.now(),
    };
    await onSaveProduct(doc);
    if (addAnother) {
      setEditing(null);
      setName('');
      setBarcode('');
      setSku('');
      setSellStr('');
      setCostStr('');
      setWsPriceStr('');
      setStockStr('');
      setBatchNo('');
      setExpiryDate('');
      onNotify('Saved! Ready for next item ✓');
    } else {
      setShowCamScan(false);
      setShowEditor(false);
    }
  };

  const handlePickImportFile = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    const parsed = await parseProductImportFile(file);
    if (parsed.items.length === 0) {
      onNotify(parsed.errors[0] || 'No valid products found in file');
      return;
    }
    setPendingImport({ fileName: file.name, items: parsed.items, skipped: parsed.skipped });
  };

  const confirmBulkImport = async () => {
    if (!pendingImport || importingBusy) return;
    setImportingBusy(true);
    try {
      const saved = await onBulkImportProducts(pendingImport.items);
      if (saved > 0) {
        onNotify(
          `Imported ${saved} products successfully!${pendingImport.skipped > 0 ? ` (${pendingImport.skipped} skipped)` : ''} ✓`
        );
        setPendingImport(null);
        setShowImportModal(false);
      }
    } finally {
      setImportingBusy(false);
    }
  };

  const breakdown = unitBreakdownSummary(unit, toCents(sellStr), cur);

  return (
    <div className="col" style={{ gap: 12 }}>
      <input
        ref={fileInputRef}
        type="file"
        accept=".xlsx,.csv,.tsv,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet,text/csv"
        style={{ display: 'none' }}
        onChange={handlePickImportFile}
      />
      <div className="row-between" style={{ flexWrap: 'wrap' }}>
        <div>
          <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Inventory ({active.length})</h1>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
            Live synced across Android, iPhone, iPad &amp; Desktop
          </div>
        </div>
        <div className="row" style={{ flexWrap: 'wrap' }}>
          <button
            className="btn btn-outline btn-sm"
            style={{ borderColor: 'var(--blue)', color: 'var(--blue)', fontWeight: 800 }}
            onClick={() => {
              setPendingImport(null);
              setShowImportModal(true);
            }}
          >
            <FileSpreadsheet size={14} /> Excel / Import
          </button>
          <button className="btn btn-outline btn-sm" onClick={onOpenBarcodeStudio}>
            <QrCode size={14} /> Barcodes
          </button>
          <button className="btn btn-primary" onClick={openNew}>
            <Plus size={16} /> Add Item
          </button>
        </div>
      </div>

      <div className="card col" style={{ gap: 8, padding: 12 }}>
        <div style={{ position: 'relative' }}>
          <Search size={16} style={{ position: 'absolute', left: 12, top: 13, color: 'var(--blue)' }} />
          <input
            className="input"
            style={{ paddingLeft: 36, paddingRight: search ? 78 : 44 }}
            placeholder="Search name, category, SKU, or barcode..."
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
                  setFilter('ALL');
                  setSearch(clean);
                  setShowSearchScan(false);
                  onNotify(`Searched barcode: ${clean}`);
                }
              }}
            />
          </div>
        )}
        <div className="chip-bar">
          <button className={`chip ${filter === 'ALL' ? 'active' : ''}`} onClick={() => setFilter('ALL')}>
            All ({active.length})
          </button>
          <button className={`chip ${filter === 'PINNED' ? 'active' : ''}`} onClick={() => setFilter('PINNED')}>
            ★ Pinned ({active.filter((p) => p.isFavorite).length})
          </button>
          <button className={`chip ${filter === 'LOW' ? 'active' : ''}`} onClick={() => setFilter('LOW')}>
            Low Stock ({active.filter((p) => p.stockQty > 0 && p.stockQty <= p.minStock).length})
          </button>
          <button className={`chip ${filter === 'OUT' ? 'active' : ''}`} onClick={() => setFilter('OUT')}>
            Out of Stock ({active.filter((p) => p.stockQty <= 0).length})
          </button>
        </div>
      </div>

      <div className="col" style={{ gap: 8 }}>
        {filtered.length === 0 ? (
          <div className="card col" style={{ textAlign: 'center', alignItems: 'center', gap: 10, padding: 28, color: 'var(--text-subtle)' }}>
            {search.trim() ? (
              <>
                <div>No item matches <strong>&ldquo;{search.trim()}&rdquo;</strong></div>
                <button
                  className="btn btn-primary"
                  onClick={() => {
                    const q = search.trim();
                    openNew();
                    if (/^\d{4,}$/.test(q)) setBarcode(q);
                    else setName(q);
                  }}
                >
                  <Plus size={16} /> Add New Product ({search.trim()})
                </button>
              </>
            ) : (
              <div>No products yet. Tap <strong>+ Add Item</strong> to add your first item!</div>
            )}
          </div>
        ) : (
          filtered.map((p) => {
            const bd = unitBreakdownSummary(p.unit, p.sellingPriceCents, cur);
            return (
              <div key={p.id} className="card" style={{ padding: 13, borderColor: p.isFavorite ? '#f59e0b' : undefined }}>
                <div className="row-between" style={{ alignItems: 'flex-start' }}>
                  <div style={{ minWidth: 0, flex: 1 }}>
                    <div style={{ fontWeight: 800, fontSize: 15 }}>{p.name}</div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                      {p.category} {p.barcode ? `• ${p.barcode}` : ''} {p.brand ? `• ${p.brand}` : ''}
                    </div>
                    {p.wholesalePriceCents > 0 && (
                      <div style={{ fontSize: 11.5, color: 'var(--emerald)', fontWeight: 700 }}>
                        Wholesale: {formatMoney(p.wholesalePriceCents, cur)} {p.wholesaleMinQty > 0 ? `(min ${p.wholesaleMinQty})` : ''}
                      </div>
                    )}
                  </div>
                  <div style={{ textAlign: 'right' }}>
                    <div className="tnum" style={{ fontWeight: 800, color: 'var(--blue)', fontSize: 15 }}>
                      {formatMoney(p.sellingPriceCents, cur)}/{p.unit}
                    </div>
                    <span
                      className={`badge ${
                        p.stockQty <= 0 ? 'badge-rose' : p.stockQty <= p.minStock ? 'badge-amber' : 'badge-emerald'
                      }`}
                    >
                      {formatQty(p.stockQty)} {p.unit}
                    </span>
                  </div>
                </div>
                {bd && (
                  <div
                    style={{
                      fontSize: 11.5,
                      color: 'var(--blue)',
                      background: 'var(--blue-soft)',
                      borderRadius: 8,
                      padding: '4px 8px',
                      fontWeight: 700,
                      marginTop: 6,
                    }}
                  >
                    {bd}
                  </div>
                )}
                <div className="row-between" style={{ marginTop: 8, flexWrap: 'wrap', gap: 6 }}>
                  <div className="row" style={{ gap: 5 }}>
                    <button
                      className="btn btn-outline btn-sm"
                      style={{
                        color: p.isFavorite ? '#d97706' : 'var(--text-muted)',
                        borderColor: p.isFavorite ? '#fde68a' : undefined,
                        background: p.isFavorite ? '#fffbeb' : undefined,
                      }}
                      onClick={() => onSaveProduct({ ...p, isFavorite: !p.isFavorite })}
                    >
                      <Star size={14} fill={p.isFavorite ? '#f59e0b' : 'none'} color={p.isFavorite ? '#f59e0b' : 'currentColor'} />
                      {p.isFavorite ? 'Pinned' : 'Pin'}
                    </button>
                    <button
                      className="btn btn-outline btn-sm"
                      onClick={() => onSaveProduct({ ...p, stockQty: Math.round((p.stockQty + 10) * 1000) / 1000 })}
                    >
                      +10 Stock
                    </button>
                  </div>
                  <div className="row" style={{ gap: 6 }}>
                    <button
                      className="btn btn-outline btn-sm"
                      onClick={() => {
                        setQuickPrintTarget(p);
                        setQuickCopies(5);
                      }}
                    >
                      <QrCode size={13} /> Barcode
                    </button>
                    <button className="btn btn-outline btn-sm" onClick={() => openEdit(p)}>
                      <Edit3 size={13} /> Edit
                    </button>
                    <button
                      className="btn btn-outline btn-sm"
                      style={{ color: 'var(--rose)' }}
                      onClick={() => onSaveProduct({ ...p, isDeleted: true })}
                    >
                      <Trash2 size={13} />
                    </button>
                  </div>
                </div>
              </div>
            );
          })
        )}
      </div>

      {/* Add / Edit Product Modal (with Built-In Live Camera Barcode Scan!) */}
      {showEditor && (
        <div className="modal-backdrop" onClick={() => { setShowCamScan(false); setShowEditor(false); }}>
          <div className="modal-sheet col" style={{ maxHeight: '92dvh', overflowY: 'auto' }} onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <div style={{ fontWeight: 800, fontSize: 18 }}>
                {editing ? 'Edit Product' : 'Add Product (Scan & Add)'}
              </div>
              <button className="btn btn-outline btn-sm" onClick={() => { setShowCamScan(false); setShowEditor(false); }}>
                <X size={16} />
              </button>
            </div>

            {showCamScan && (
              <LiveScannerBox
                isPaused={!showCamScan}
                feedback={null}
                showCatalogToggle={false}
                onDetected={(code) => {
                  setBarcode(code);
                  setShowCamScan(false);
                  onNotify(`Scanned barcode: ${code} ✓`);
                }}
              />
            )}

            <div>
              <label className="label">Barcode (EAN-13 / Code-128)</label>
              <div className="row" style={{ gap: 6 }}>
                <input className="input" placeholder="Scan or auto-generate" value={barcode} onChange={(e) => setBarcode(e.target.value)} />
                <button className="btn btn-primary btn-sm" onClick={() => setShowCamScan((v) => !v)}>
                  <Camera size={14} /> {showCamScan ? 'Hide' : 'Scan'}
                </button>
                <button className="btn btn-outline btn-sm" onClick={() => setBarcode(generateEan13())}>
                  <Sparkles size={14} /> Auto
                </button>
              </div>
            </div>

            <div>
              <label className="label">Product Name *</label>
              <input className="input" placeholder="e.g. Samba Rice / සම්බා හාල්" value={name} onChange={(e) => setName(e.target.value)} />
            </div>

            <div className="grid-2">
              <div>
                <label className="label">Selling Price ({cur}) *</label>
                <input className="input tnum" type="number" step="0.01" placeholder="400" value={sellStr} onChange={(e) => setSellStr(e.target.value)} />
              </div>
              <div>
                <label className="label">Unit (Auto Calc)</label>
                <select className="select" value={unit} onChange={(e) => setUnit(e.target.value)}>
                  {DEFAULT_UNITS.map((u) => (
                    <option key={u} value={u}>{u}</option>
                  ))}
                </select>
              </div>
            </div>

            {breakdown && (
              <div style={{ background: 'var(--blue-soft)', color: 'var(--blue)', padding: '7px 10px', borderRadius: 10, fontSize: 12, fontWeight: 700 }}>
                Auto Rates: {breakdown}
              </div>
            )}

            <div className="grid-2">
              <div>
                <label className="label">Purchase Cost ({cur})</label>
                <input className="input tnum" type="number" step="0.01" placeholder="320" value={costStr} onChange={(e) => setCostStr(e.target.value)} />
              </div>
              <div>
                <label className="label">Stock Qty</label>
                <input className="input tnum" type="number" step="0.01" placeholder="50" value={stockStr} onChange={(e) => setStockStr(e.target.value)} />
              </div>
            </div>

            <div className="grid-2">
              <div>
                <label className="label">Wholesale Price ({cur})</label>
                <input className="input tnum" type="number" step="0.01" placeholder="Optional" value={wsPriceStr} onChange={(e) => setWsPriceStr(e.target.value)} />
              </div>
              <div>
                <label className="label">Wholesale Min Qty</label>
                <input className="input tnum" type="number" placeholder="e.g. 5" value={wsMinStr} onChange={(e) => setWsMinStr(e.target.value)} />
              </div>
            </div>

            <div className="grid-2">
              <div>
                <label className="label">Category</label>
                <select className="select" value={category} onChange={(e) => setCategory(e.target.value)}>
                  {allCategoryChoices.map((c) => (
                    <option key={c} value={c}>{c}</option>
                  ))}
                </select>
              </div>
              <div>
                <label className="label">Low Stock Alert</label>
                <input className="input tnum" type="number" value={minStockStr} onChange={(e) => setMinStockStr(e.target.value)} />
              </div>
            </div>

            <div className="grid-2">
              <div>
                <label className="label">Brand</label>
                <input className="input" placeholder="Optional" value={brand} onChange={(e) => setBrand(e.target.value)} />
              </div>
              <div>
                <label className="label">SKU Code</label>
                <input className="input" placeholder="Optional" value={sku} onChange={(e) => setSku(e.target.value)} />
              </div>
            </div>

            <div className="grid-2">
              <div>
                <label className="label">Batch Number</label>
                <input className="input" placeholder="Optional" value={batchNo} onChange={(e) => setBatchNo(e.target.value)} />
              </div>
              <div>
                <label className="label">Expiry Date</label>
                <input className="input" type="date" value={expiryDate} onChange={(e) => setExpiryDate(e.target.value)} />
              </div>
            </div>

            <div className="row">
              {!editing && (
                <button className="btn btn-outline" style={{ flex: 1 }} onClick={() => saveForm(true)}>
                  + Save &amp; Next
                </button>
              )}
              <button className="btn btn-primary" style={{ flex: 1 }} onClick={() => saveForm(false)}>
                Save Product
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Quick Single-Item Barcode Print Modal */}
      {quickPrintTarget && (
        <div className="modal-backdrop" onClick={() => setQuickPrintTarget(null)}>
          <div className="modal-sheet col" onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <div style={{ fontWeight: 800, fontSize: 17 }}>Print Barcode — {quickPrintTarget.name}</div>
              <button className="btn btn-outline btn-sm" onClick={() => setQuickPrintTarget(null)}>
                <X size={16} />
              </button>
            </div>
            <div>
              <label className="label">Copies Quantity (1 - 500)</label>
              <input
                className="input tnum"
                type="number"
                min={1}
                max={500}
                value={quickCopies}
                onChange={(e) => setQuickCopies(Math.max(1, Math.min(500, parseInt(e.target.value || '1', 10) || 1)))}
              />
            </div>
            <div className="chip-bar">
              {[1, 5, 10, 20, 50].map((q) => (
                <button key={q} className={`chip ${quickCopies === q ? 'active' : ''}`} onClick={() => setQuickCopies(q)}>
                  {q}x
                </button>
              ))}
            </div>
            <div className="row">
              <button className="btn btn-outline" style={{ flex: 1 }} onClick={() => { setQuickPrintTarget(null); onOpenBarcodeStudio(); }}>
                Batch by Category
              </button>
              <button
                className="btn btn-primary"
                style={{ flex: 1.2 }}
                onClick={async () => {
                  let code = quickPrintTarget.barcode.trim();
                  if (!code) {
                    code = generateEan13();
                    await onSaveProduct({ ...quickPrintTarget, barcode: code });
                  }
                  await smartPrintBarcodeLabels(
                    shop,
                    [{ product: quickPrintTarget, barcodeValue: code, copies: quickCopies }],
                    loadSavedBarcodePrintOptions()
                  );
                  setQuickPrintTarget(null);
                }}
              >
                Print ({quickCopies})
              </button>
            </div>
          </div>
        </div>
      )}

      {/* Bulk Product Import & Separate Excel / Phone Sample Templates Modal */}
      {showImportModal && (
        <div className="modal-backdrop" onClick={() => !importingBusy && setShowImportModal(false)}>
          <div className="modal-sheet col" style={{ gap: 12, maxHeight: '88vh', overflowY: 'auto' }} onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <div className="row" style={{ gap: 8 }}>
                <FileSpreadsheet size={20} color="var(--blue)" />
                <div>
                  <div style={{ fontWeight: 800, fontSize: 17 }}>Bulk Import &amp; Sample Templates</div>
                  <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>Excel හා Phone මගින් එක පාර බඩු ඇඩ් කරන්න</div>
                </div>
              </div>
              <button className="btn btn-outline btn-sm" onClick={() => !importingBusy && setShowImportModal(false)}>
                <X size={16} />
              </button>
            </div>

            {/* 1. IMPORT FILLED FILE */}
            <div
              className="card col"
              style={{ gap: 8, background: 'var(--blue-soft)', borderColor: 'var(--blue-tint)' }}
            >
              <div style={{ fontWeight: 800, fontSize: 14, color: 'var(--blue)' }}>
                1. Import Filled File (.xlsx / .csv)
              </div>
              <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                Excel / Google Sheets / Numbers හෝ Phone Fill Form එකෙන් save කළ file එක තෝරන්න.
              </div>
              <button className="btn btn-primary" onClick={() => fileInputRef.current?.click()}>
                <Upload size={16} /> Choose Filled File (.xlsx / .csv)
              </button>

              {pendingImport && (
                <div className="card col" style={{ gap: 8, background: 'var(--surface)', marginTop: 4 }}>
                  <div className="row-between">
                    <strong style={{ fontSize: 13 }}>{pendingImport.fileName}</strong>
                    <span className="badge badge-emerald">{pendingImport.items.length} products ready</span>
                  </div>
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                    Preview (first {Math.min(5, pendingImport.items.length)} items):
                  </div>
                  {pendingImport.items.slice(0, 5).map((it, idx) => (
                    <div key={idx} className="row-between" style={{ fontSize: 12.5, borderBottom: '1px solid var(--border)', paddingBottom: 4 }}>
                      <span>
                        <strong>{it.name}</strong> ({it.category} • {it.unit})
                      </span>
                      <span className="tnum" style={{ fontWeight: 700, color: 'var(--blue)' }}>
                        {formatMoney(it.sellingPriceCents, cur)} | Qty {formatQty(it.stockQty)}
                      </span>
                    </div>
                  ))}
                  <button
                    className="btn btn-emerald"
                    disabled={importingBusy}
                    onClick={confirmBulkImport}
                  >
                    {importingBusy ? 'Importing to Cloud...' : `✓ Confirm & Import All ${pendingImport.items.length} Items`}
                  </button>
                </div>
              )}
            </div>

            {/* 2. EXCEL FULL SAMPLE (.xlsx) */}
            <div className="card col" style={{ gap: 6 }}>
              <div style={{ fontWeight: 800, fontSize: 14 }}>2. Excel Sample File (PC / Excel / Sheets)</div>
              <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                Computer හෝ Excel වලින් බඩු Type කරන්න උදාහරණ 5ක් + සිංහල Guide සහිත සම්පූර්ණ Sample .xlsx file එක.
              </div>
              <button
                className="btn btn-outline"
                onClick={() => {
                  downloadExcelFullSampleTemplate();
                  onNotify('Downloaded ZELVO-Excel-Product-Template.xlsx ✓');
                }}
              >
                <Download size={15} /> Download Excel Sample (.xlsx)
              </button>
            </div>

            {/* 3. PHONE SAMPLE FILL FILES */}
            <div className="card col" style={{ gap: 6 }}>
              <div style={{ fontWeight: 800, fontSize: 14 }}>3. Phone Sample Fill (පෝන් එකෙන් Fill කරන්න)</div>
              <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                Excel නැතුව iPhone / Android Browser එකෙන්ම බඩු Type කරලා Import file එක හදාගන්න (හෝ Compact Mobile Sheet එක ගන්න).
              </div>
              <button
                className="btn btn-emerald"
                onClick={() => {
                  downloadPhoneEasyFillHtmlForm(shop, categories);
                  onNotify('Downloaded ZELVO-Phone-Product-Fill.html — open it to fill products! ✓');
                }}
              >
                <Smartphone size={15} /> Download Phone Easy-Fill Form (.html)
              </button>
              <button
                className="btn btn-outline"
                onClick={() => {
                  downloadPhoneCompactExcelTemplate();
                  onNotify('Downloaded ZELVO-Phone-Sheet-Template.xlsx ✓');
                }}
              >
                <Download size={15} /> Phone Compact Sheet (.xlsx • 7 Cols)
              </button>
            </div>

            {/* 4. EXPORT CURRENT INVENTORY TO EXCEL (.xlsx) */}
            <button
              className="btn btn-outline"
              onClick={() => {
                downloadInventoryExcel(products);
                onNotify(`Exported ${active.length} items to Excel (.xlsx) ✓`);
              }}
            >
              <Download size={15} /> Export All Inventory to Excel (.xlsx)
            </button>
          </div>
        </div>
      )}
    </div>
  );
};
