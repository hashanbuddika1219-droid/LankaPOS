import React, { useMemo, useState } from 'react';
import { Plus, Search, QrCode, Edit3, Trash2, Sparkles, X, Star } from 'lucide-react';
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
import { printBarcodeLabelsAutoSize } from '../printEngine';

interface Props {
  shop: ShopDoc;
  uid: string;
  products: ProductDoc[];
  categories: string[];
  onSaveProduct: (p: ProductDoc) => Promise<void>;
  onOpenBarcodeStudio: () => void;
  onNotify: (msg: string) => void;
}

export const InventoryView: React.FC<Props> = ({
  shop,
  uid,
  products,
  categories,
  onSaveProduct,
  onOpenBarcodeStudio,
  onNotify,
}) => {
  const [search, setSearch] = useState('');
  const [filter, setFilter] = useState<'ALL' | 'PINNED' | 'LOW' | 'OUT'>('ALL');
  const [editing, setEditing] = useState<ProductDoc | null>(null);
  const [showEditor, setShowEditor] = useState(false);

  // Editor fields
  const [name, setName] = useState('');
  const [barcode, setBarcode] = useState('');
  const [category, setCategory] = useState('General');
  const [unit, setUnit] = useState('pcs');
  const [sellStr, setSellStr] = useState('');
  const [costStr, setCostStr] = useState('');
  const [stockStr, setStockStr] = useState('');
  const [minStockStr, setMinStockStr] = useState('5');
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
    setCategory('General');
    setUnit('pcs');
    setSellStr('');
    setCostStr('');
    setStockStr('');
    setMinStockStr('5');
    setShowEditor(true);
  };

  const openEdit = (p: ProductDoc) => {
    setEditing(p);
    setName(p.name);
    setBarcode(p.barcode);
    setCategory(p.category || 'General');
    setUnit(p.unit || 'pcs');
    setSellStr((p.sellingPriceCents / 100).toString());
    setCostStr(p.purchasePriceCents > 0 ? (p.purchasePriceCents / 100).toString() : '');
    setStockStr(p.stockQty.toString());
    setMinStockStr(p.minStock.toString());
    setShowEditor(true);
  };

  const saveForm = async (addAnother: boolean) => {
    if (!name.trim()) {
      onNotify('Enter product name');
      return;
    }
    const sellCents = toCents(sellStr);
    const doc: ProductDoc = {
      id: editing?.id || makeId('prd'),
      shopId: shop.id,
      ownerUid: uid,
      name: name.trim(),
      barcode: barcode.trim(),
      extraBarcodes: editing?.extraBarcodes || '',
      sku: editing?.sku || '',
      category: category.trim() || 'General',
      brand: editing?.brand || '',
      unit: unit.trim() || 'pcs',
      purchasePriceCents: toCents(costStr),
      sellingPriceCents: sellCents,
      wholesalePriceCents: editing?.wholesalePriceCents || 0,
      wholesaleMinQty: editing?.wholesaleMinQty || 0,
      stockQty: parseFloat(stockStr) || 0,
      minStock: Math.max(0, parseFloat(minStockStr) || 5),
      soldCount: editing?.soldCount || 0,
      batchNumber: editing?.batchNumber || '',
      expiryDateMillis: editing?.expiryDateMillis ?? null,
      isFavorite: Boolean(editing?.isFavorite),
      isDeleted: false,
      updatedAt: Date.now(),
    };
    await onSaveProduct(doc);
    if (addAnother) {
      setEditing(null);
      setName('');
      setBarcode('');
      setSellStr('');
      setCostStr('');
      setStockStr('');
    } else {
      setShowEditor(false);
    }
  };

  const breakdown = unitBreakdownSummary(unit, toCents(sellStr), cur);

  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="row-between" style={{ flexWrap: 'wrap' }}>
        <div>
          <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Inventory ({active.length})</h1>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
            Live synced across Android, iPhone, iPad &amp; Desktop
          </div>
        </div>
        <div className="row">
          <button className="btn btn-outline" onClick={onOpenBarcodeStudio}>
            <QrCode size={16} /> Barcodes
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
            style={{ paddingLeft: 36 }}
            placeholder="Search name, category, or barcode..."
            value={search}
            onChange={(e) => setSearch(e.target.value)}
          />
        </div>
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
          <div className="card" style={{ textAlign: 'center', padding: 30, color: 'var(--text-subtle)' }}>
            No products yet. Tap <strong>+ Add Item</strong> to add your first item!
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
                      {p.category} {p.barcode ? `• ${p.barcode}` : ''}
                    </div>
                    {bd && <div style={{ fontSize: 11.5, color: 'var(--blue)', fontWeight: 600, marginTop: 2 }}>{bd}</div>}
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
                <div className="row-between" style={{ marginTop: 8 }}>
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

      {/* Add / Edit Product Modal */}
      {showEditor && (
        <div className="modal-backdrop" onClick={() => setShowEditor(false)}>
          <div className="modal-sheet col" onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <div style={{ fontWeight: 800, fontSize: 18 }}>
                {editing ? 'Edit Product' : 'Add Product'}
              </div>
              <button className="btn btn-outline btn-sm" onClick={() => setShowEditor(false)}>
                <X size={16} />
              </button>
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

            <div>
              <label className="label">Barcode (EAN-13 / Code-128)</label>
              <div className="row">
                <input className="input" placeholder="Scan or auto-generate" value={barcode} onChange={(e) => setBarcode(e.target.value)} />
                <button className="btn btn-outline btn-sm" onClick={() => setBarcode(generateEan13())}>
                  <Sparkles size={14} /> Auto
                </button>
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
                  printBarcodeLabelsAutoSize(
                    shop,
                    [{ product: quickPrintTarget, barcodeValue: code, copies: quickCopies }],
                    { preset: 'AUTO', showShopName: true, showPrice: true, showUnit: true, showCodeText: true }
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
    </div>
  );
};
