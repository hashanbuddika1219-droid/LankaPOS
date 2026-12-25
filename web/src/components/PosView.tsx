import React, { useMemo, useState } from 'react';
import {
  Search,
  ShoppingCart,
  Trash2,
  Plus,
  Minus,
  Printer,
  CheckCircle2,
  Scale,
  X,
} from 'lucide-react';
import type { CartItem, CustomerDoc, ProductDoc, SaleDoc, ShopDoc } from '../types';
import type { Strings } from '../i18n';
import {
  formatMoney,
  formatPlain,
  formatQty,
  getUnitQuickPresets,
  isFractionalUnit,
  toCents,
} from '../utils';

interface Props {
  shop: ShopDoc;
  products: ProductDoc[];
  customers: CustomerDoc[];
  categories: string[];
  strings: Strings;
  isSignedIn: boolean;
  onCheckout: (args: {
    cart: CartItem[];
    customer: CustomerDoc | null;
    paymentMethod: SaleDoc['paymentMethod'];
    cashPaidCents: number;
    cardPaidCents: number;
    bankPaidCents: number;
    billDiscountCents: number;
    shouldPrint: boolean;
  }) => Promise<boolean>;
  onNotify: (msg: string) => void;
}

export const PosView: React.FC<Props> = ({
  shop,
  products,
  customers,
  categories,
  strings,
  onCheckout,
  onNotify,
}) => {
  const [search, setSearch] = useState('');
  const [cat, setCat] = useState('All');
  const [cart, setCart] = useState<CartItem[]>([]);
  const [selectedCustomerId, setSelectedCustomerId] = useState('');
  const [billDiscountStr, setBillDiscountStr] = useState('');
  const [paymentMethod, setPaymentMethod] = useState<SaleDoc['paymentMethod']>('CASH');
  const [tenderedStr, setTenderedStr] = useState('');
  const [unitModalProd, setUnitModalProd] = useState<ProductDoc | null>(null);
  const [customWeightQty, setCustomWeightQty] = useState('');
  const [byAmountStr, setByAmountStr] = useState('');
  const [busy, setBusy] = useState(false);

  const cur = shop.currency || 'LKR';

  const visibleProducts = useMemo(() => {
    const q = search.trim().toLowerCase();
    return products
      .filter((p) => {
        if (p.isDeleted) return false;
        const catOk = cat === 'All' || p.category === cat;
        const qOk =
          !q ||
          p.name.toLowerCase().includes(q) ||
          p.barcode.toLowerCase().includes(q) ||
          p.sku.toLowerCase().includes(q);
        return catOk && qOk;
      })
      .sort((a, b) => (b.soldCount || 0) - (a.soldCount || 0) || a.name.localeCompare(b.name));
  }, [products, search, cat]);

  const addToCart = (p: ProductDoc, qty = 1) => {
    const cleanQty = Math.round(qty * 1000) / 1000;
    if (cleanQty <= 0) return;
    setCart((prev) => {
      const idx = prev.findIndex((l) => l.productId === p.id);
      if (idx >= 0) {
        return prev.map((l, i) =>
          i === idx ? { ...l, qty: Math.round((l.qty + cleanQty) * 1000) / 1000 } : l
        );
      }
      return [
        ...prev,
        {
          productId: p.id,
          name: p.name,
          barcode: p.barcode,
          unit: p.unit || 'pcs',
          qty: cleanQty,
          purchasePriceCents: p.purchasePriceCents,
          unitPriceCents: p.sellingPriceCents,
          discountCents: 0,
        },
      ];
    });
  };

  const handleProductClick = (p: ProductDoc) => {
    if (isFractionalUnit(p.unit)) {
      setUnitModalProd(p);
      setCustomWeightQty('');
      setByAmountStr('');
    } else {
      addToCart(p, 1);
    }
  };

  const handleBarcodeEnter = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key !== 'Enter') return;
    const code = search.trim().toLowerCase();
    if (!code) return;
    const exact = products.find(
      (p) =>
        !p.isDeleted &&
        (p.barcode.toLowerCase() === code || p.sku.toLowerCase() === code)
    );
    if (exact) {
      addToCart(exact, 1);
      setSearch('');
      onNotify(`Added ${exact.name}`);
    }
  };

  const updateCartQty = (idx: number, nextQty: number) => {
    const r = Math.round(nextQty * 1000) / 1000;
    setCart((prev) => (r <= 0 ? prev.filter((_, i) => i !== idx) : prev.map((l, i) => (i === idx ? { ...l, qty: r } : l))));
  };

  const subtotalCents = cart.reduce((s, l) => s + Math.round(l.qty * l.unitPriceCents), 0);
  const billDiscountCents = Math.min(subtotalCents, toCents(billDiscountStr));
  const taxable = Math.max(0, subtotalCents - billDiscountCents);
  const taxCents = shop.taxEnabled ? Math.round((taxable * (shop.taxRate || 0)) / 100) : 0;
  const grandTotalCents = Math.max(0, taxable + taxCents);

  const tenderedCents =
    paymentMethod === 'CREDIT'
      ? 0
      : tenderedStr.trim() === ''
        ? grandTotalCents
        : toCents(tenderedStr);

  const changeCents = Math.max(0, tenderedCents - grandTotalCents);
  const creditDueCents = Math.max(0, grandTotalCents - tenderedCents);

  const selectedCustomer = customers.find((c) => c.id === selectedCustomerId) || null;

  const submitSale = async (shouldPrint: boolean) => {
    if (cart.length === 0 || busy) return;
    if (creditDueCents > 0 && !selectedCustomer) {
      onNotify('Select a customer for Credit / Partial bill');
      return;
    }
    setBusy(true);
    try {
      const ok = await onCheckout({
        cart,
        customer: selectedCustomer,
        paymentMethod,
        cashPaidCents: paymentMethod === 'CASH' ? tenderedCents : 0,
        cardPaidCents: paymentMethod === 'CARD' ? tenderedCents : 0,
        bankPaidCents: paymentMethod === 'BANK' ? tenderedCents : 0,
        billDiscountCents,
        shouldPrint,
      });
      if (ok) {
        setCart([]);
        setBillDiscountStr('');
        setTenderedStr('');
        setSelectedCustomerId('');
      }
    } finally {
      setBusy(false);
    }
  };

  return (
    <div className="pos-layout">
      {/* Left: Catalog */}
      <div className="col" style={{ gap: 10 }}>
        <div className="card col" style={{ gap: 8, padding: 12 }}>
          <div style={{ position: 'relative' }}>
            <Search size={16} style={{ position: 'absolute', left: 12, top: 13, color: 'var(--blue)' }} />
            <input
              className="input"
              style={{ paddingLeft: 36 }}
              placeholder="Scan barcode or search item name..."
              value={search}
              onChange={(e) => setSearch(e.target.value)}
              onKeyDown={handleBarcodeEnter}
            />
          </div>
          <div className="chip-bar">
            {categories.map((c) => (
              <button key={c} className={`chip ${cat === c ? 'active' : ''}`} onClick={() => setCat(c)}>
                {c}
              </button>
            ))}
          </div>
        </div>

        {visibleProducts.length === 0 ? (
          <div className="card" style={{ textAlign: 'center', padding: 30, color: 'var(--text-subtle)' }}>
            No matching items. Add items in the <strong>Items</strong> tab to start billing!
          </div>
        ) : (
          <div className="grid-pos">
            {visibleProducts.slice(0, 120).map((p) => {
              const frac = isFractionalUnit(p.unit);
              return (
                <button key={p.id} className="pos-tile" onClick={() => handleProductClick(p)}>
                  <div className="row-between" style={{ width: '100%' }}>
                    <span className="badge badge-blue" style={{ fontSize: 10.5 }}>
                      {p.unit || 'pcs'}
                    </span>
                    <span style={{ fontSize: 11, color: p.stockQty <= p.minStock ? 'var(--rose)' : 'var(--text-subtle)', fontWeight: 700 }}>
                      {formatQty(p.stockQty)}
                    </span>
                  </div>
                  <div className="pos-tile-name">{p.name}</div>
                  <div className="row-between" style={{ width: '100%' }}>
                    <span className="pos-tile-price">{formatMoney(p.sellingPriceCents, cur)}</span>
                    {frac && <Scale size={14} color="var(--blue)" />}
                  </div>
                </button>
              );
            })}
          </div>
        )}
      </div>

      {/* Right: Cart & Checkout */}
      <div className="card col" style={{ gap: 10, marginTop: 10 }}>
        <div className="row-between">
          <div className="row" style={{ gap: 7 }}>
            <ShoppingCart size={18} color="var(--blue)" />
            <span style={{ fontWeight: 800, fontSize: 16 }}>Bill Cart ({cart.length})</span>
          </div>
          {cart.length > 0 && (
            <button className="btn btn-outline btn-sm" onClick={() => setCart([])}>
              <Trash2 size={13} /> Clear
            </button>
          )}
        </div>

        {cart.length === 0 ? (
          <div style={{ textAlign: 'center', padding: '20px 8px', color: 'var(--text-subtle)', fontSize: 13 }}>
            Tap items or scan a barcode to add to bill
          </div>
        ) : (
          <div className="col" style={{ gap: 7, maxHeight: 280, overflowY: 'auto' }}>
            {cart.map((line, i) => (
              <div
                key={`${line.productId}_${i}`}
                style={{
                  background: 'var(--surface-alt)',
                  borderRadius: 11,
                  padding: '8px 10px',
                  display: 'flex',
                  justifyContent: 'space-between',
                  alignItems: 'center',
                  gap: 8,
                }}
              >
                <div style={{ minWidth: 0, flex: 1 }}>
                  <div style={{ fontWeight: 700, fontSize: 13.5, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                    {line.name}
                  </div>
                  <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>
                    {formatQty(line.qty)} {line.unit} × {formatPlain(line.unitPriceCents)}
                  </div>
                </div>
                <div className="row" style={{ gap: 5 }}>
                  <button className="btn btn-outline btn-sm" style={{ padding: '4px 7px' }} onClick={() => updateCartQty(i, line.qty - 1)}>
                    <Minus size={12} />
                  </button>
                  <span className="tnum" style={{ fontWeight: 800, fontSize: 13, minWidth: 56, textAlign: 'right' }}>
                    {formatPlain(Math.round(line.qty * line.unitPriceCents))}
                  </span>
                  <button className="btn btn-outline btn-sm" style={{ padding: '4px 7px' }} onClick={() => updateCartQty(i, line.qty + 1)}>
                    <Plus size={12} />
                  </button>
                </div>
              </div>
            ))}
          </div>
        )}

        <div className="divider" />

        {/* Customer & Discount */}
        <div className="grid-2">
          <div>
            <label className="label">Customer</label>
            <select
              className="select"
              value={selectedCustomerId}
              onChange={(e) => setSelectedCustomerId(e.target.value)}
            >
              <option value="">{strings.walkIn}</option>
              {customers
                .filter((c) => !c.isDeleted)
                .map((c) => (
                  <option key={c.id} value={c.id}>
                    {c.name}
                  </option>
                ))}
            </select>
          </div>
          <div>
            <label className="label">{strings.discount} ({cur})</label>
            <input
              className="input tnum"
              type="number"
              min={0}
              placeholder="0.00"
              value={billDiscountStr}
              onChange={(e) => setBillDiscountStr(e.target.value)}
            />
          </div>
        </div>

        {/* Payment Method */}
        <div className="chip-bar">
          {(['CASH', 'CARD', 'BANK', 'CREDIT'] as const).map((m) => (
            <button key={m} className={`chip ${paymentMethod === m ? 'active' : ''}`} onClick={() => setPaymentMethod(m)}>
              {m === 'CASH' ? strings.cash : m === 'CARD' ? strings.card : m === 'BANK' ? strings.bank : strings.credit}
            </button>
          ))}
        </div>

        {paymentMethod !== 'CREDIT' && (
          <div>
            <label className="label">Received ({cur}) — leave blank for exact</label>
            <input
              className="input tnum"
              type="number"
              min={0}
              placeholder={formatPlain(grandTotalCents)}
              value={tenderedStr}
              onChange={(e) => setTenderedStr(e.target.value)}
            />
          </div>
        )}

        {/* Totals */}
        <div style={{ background: 'var(--blue-soft)', borderRadius: 12, padding: 12 }}>
          <div className="row-between" style={{ fontSize: 13 }}>
            <span>{strings.subtotal}</span>
            <span className="tnum">{formatMoney(subtotalCents, cur)}</span>
          </div>
          {taxCents > 0 && (
            <div className="row-between" style={{ fontSize: 13 }}>
              <span>Tax ({shop.taxRate}%)</span>
              <span className="tnum">{formatMoney(taxCents, cur)}</span>
            </div>
          )}
          <div className="row-between" style={{ fontSize: 19, fontWeight: 800, color: 'var(--blue)', marginTop: 4 }}>
            <span>{strings.total}</span>
            <span className="tnum">{formatMoney(grandTotalCents, cur)}</span>
          </div>
          {changeCents > 0 && (
            <div className="row-between" style={{ fontSize: 13, fontWeight: 700, color: 'var(--emerald)', marginTop: 3 }}>
              <span>{strings.change}</span>
              <span className="tnum">{formatMoney(changeCents, cur)}</span>
            </div>
          )}
          {creditDueCents > 0 && (
            <div className="row-between" style={{ fontSize: 13, fontWeight: 700, color: 'var(--rose)', marginTop: 3 }}>
              <span>{strings.balanceDue}</span>
              <span className="tnum">{formatMoney(creditDueCents, cur)}</span>
            </div>
          )}
        </div>

        <div className="row">
          <button
            className="btn btn-outline"
            style={{ flex: 1 }}
            disabled={cart.length === 0 || busy}
            onClick={() => submitSale(false)}
          >
            <CheckCircle2 size={16} /> Save Bill
          </button>
          <button
            className="btn btn-emerald"
            style={{ flex: 1.3 }}
            disabled={cart.length === 0 || busy}
            onClick={() => submitSale(true)}
          >
            <Printer size={16} /> {strings.pay}
          </button>
        </div>
      </div>

      {/* Auto Unit & Weight Calculator Modal (kg/g, L/ml, m/cm/ft, doz/pcs + By Amount Rs.) */}
      {unitModalProd && (
        <div className="modal-backdrop" onClick={() => setUnitModalProd(null)}>
          <div className="modal-sheet col" onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <div>
                <div style={{ fontWeight: 800, fontSize: 17 }}>{unitModalProd.name}</div>
                <div style={{ fontSize: 13, color: 'var(--blue)', fontWeight: 700 }}>
                  1 {unitModalProd.unit} = {formatMoney(unitModalProd.sellingPriceCents, cur)}
                </div>
              </div>
              <button className="btn btn-outline btn-sm" onClick={() => setUnitModalProd(null)}>
                <X size={16} />
              </button>
            </div>

            <div style={{ fontSize: 12.5, fontWeight: 700, color: 'var(--text-muted)' }}>
              1-Tap Auto Weight / Unit Calculator
            </div>
            <div className="grid-2">
              {getUnitQuickPresets(unitModalProd.unit).map((pr) => (
                <button
                  key={pr.label}
                  className="btn btn-outline"
                  style={{ flexDirection: 'column', padding: '10px 8px', gap: 2 }}
                  onClick={() => {
                    addToCart(unitModalProd, pr.baseQty);
                    setUnitModalProd(null);
                  }}
                >
                  <span style={{ fontWeight: 800, fontSize: 14 }}>{pr.label}</span>
                  <span className="tnum" style={{ color: 'var(--blue)', fontSize: 12.5 }}>
                    {formatMoney(Math.round(pr.baseQty * unitModalProd.sellingPriceCents), cur)}
                  </span>
                </button>
              ))}
            </div>

            <div className="divider" />
            <div className="grid-2">
              <div>
                <label className="label">Custom Qty ({unitModalProd.unit})</label>
                <input
                  className="input tnum"
                  type="number"
                  step="0.01"
                  placeholder="e.g. 0.35"
                  value={customWeightQty}
                  onChange={(e) => {
                    setCustomWeightQty(e.target.value);
                    setByAmountStr('');
                  }}
                />
              </div>
              <div>
                <label className="label">OR By Amount ({cur})</label>
                <input
                  className="input tnum"
                  type="number"
                  placeholder="e.g. 100"
                  value={byAmountStr}
                  onChange={(e) => {
                    setByAmountStr(e.target.value);
                    setCustomWeightQty('');
                  }}
                />
              </div>
            </div>

            {(() => {
              const amtCents = toCents(byAmountStr);
              const qtyFromAmt =
                amtCents > 0 && unitModalProd.sellingPriceCents > 0
                  ? Math.round((amtCents / unitModalProd.sellingPriceCents) * 1000) / 1000
                  : 0;
              const finalQty = qtyFromAmt > 0 ? qtyFromAmt : parseFloat(customWeightQty) || 0;
              const finalTotal = Math.round(finalQty * unitModalProd.sellingPriceCents);
              return (
                <button
                  className="btn btn-primary"
                  disabled={finalQty <= 0}
                  onClick={() => {
                    addToCart(unitModalProd, finalQty);
                    setUnitModalProd(null);
                  }}
                >
                  Add {finalQty > 0 ? `${formatQty(finalQty)} ${unitModalProd.unit} (${formatMoney(finalTotal, cur)})` : 'to Bill'}
                </button>
              );
            })()}
          </div>
        </div>
      )}
    </div>
  );
};
