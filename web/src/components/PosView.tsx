import React, { useEffect, useMemo, useRef, useState } from 'react';
import {
  Search,
  Trash2,
  Plus,
  Minus,
  Printer,
  CheckCircle2,
  Scale,
  X,
  ArrowLeft,
  ArrowRight,
  QrCode,
  Banknote,
  CreditCard,
  Share2,
  Package,
  Delete,
  LayoutGrid,
  ScanBarcode,
  Star,
  PauseCircle,
  Tag,
  Camera,
} from 'lucide-react';
import type { CartItem, CustomerDoc, HeldBillLocal, ProductDoc, SaleDoc, ShopDoc } from '../types';
import type { Strings } from '../i18n';
import {
  formatDateTime,
  formatMoney,
  formatPlain,
  formatQty,
  getUnitQuickPresets,
  isFractionalUnit,
  makeId,
  toCents,
} from '../utils';
import { LiveScannerBox, type WebScanFeedback } from './LiveScannerBox';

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
  }) => Promise<SaleDoc | null>;
  onToggleFavorite: (p: ProductDoc) => Promise<void>;
  onPrintReceipt: (sale: SaleDoc, items: CartItem[]) => void;
  onShareReceipt: (sale: SaleDoc) => void;
  onNotify: (msg: string) => void;
}

type PosStage = 'order' | 'payment' | 'receipt';

export const PosView: React.FC<Props> = ({
  shop,
  products,
  customers,
  categories,
  strings,
  onCheckout,
  onToggleFavorite,
  onPrintReceipt,
  onShareReceipt,
  onNotify,
}) => {
  const [stage, setStage] = useState<PosStage>('order');
  const [mobileMode, setMobileMode] = useState<'scan' | 'catalog'>('scan');
  const [isDesktopViewport, setIsDesktopViewport] = useState<boolean>(() =>
    typeof window !== 'undefined' ? window.matchMedia('(min-width: 960px)').matches : false
  );
  const [showDesktopCamera, setShowDesktopCamera] = useState(false);
  const [search, setSearch] = useState('');

  useEffect(() => {
    if (typeof window === 'undefined') return;
    const mq = window.matchMedia('(min-width: 960px)');
    const onChange = (e: MediaQueryListEvent) => setIsDesktopViewport(e.matches);
    setIsDesktopViewport(mq.matches);
    if (mq.addEventListener) {
      mq.addEventListener('change', onChange);
      return () => mq.removeEventListener('change', onChange);
    }
    mq.addListener(onChange);
    return () => mq.removeListener(onChange);
  }, []);
  const [cat, setCat] = useState('All');
  const [cart, setCart] = useState<CartItem[]>([]);
  const [selectedCustomerId, setSelectedCustomerId] = useState('');
  const [billDiscountStr, setBillDiscountStr] = useState('');
  const [showDiscInput, setShowDiscInput] = useState(false);
  const [paymentMethod, setPaymentMethod] = useState<SaleDoc['paymentMethod']>('CASH');
  const [tenderedStr, setTenderedStr] = useState('');
  const [unitModalProd, setUnitModalProd] = useState<ProductDoc | null>(null);
  const [bulkEntryMode, setBulkEntryMode] = useState(false);
  const [bulkModalTarget, setBulkModalTarget] = useState<
    { kind: 'product'; product: ProductDoc } | { kind: 'cart'; idx: number } | null
  >(null);
  const [bulkQtyStr, setBulkQtyStr] = useState('1');
  const [bulkByAmountMode, setBulkByAmountMode] = useState(false);
  const [bulkByAmountStr, setBulkByAmountStr] = useState('');
  const [bulkShowPrice, setBulkShowPrice] = useState(false);
  const [bulkUnitPriceStr, setBulkUnitPriceStr] = useState('');
  const [bulkDiscMode, setBulkDiscMode] = useState<'pct' | 'total' | 'unit'>('pct');
  const [bulkDiscStr, setBulkDiscStr] = useState('');
  const [customWeightQty, setCustomWeightQty] = useState('');
  const [byAmountStr, setByAmountStr] = useState('');
  const [busy, setBusy] = useState(false);

  const [lastScan, setLastScan] = useState<WebScanFeedback | null>(null);
  const [highlightedId, setHighlightedId] = useState<string | null>(null);
  const [completedSale, setCompletedSale] = useState<{ sale: SaleDoc; items: CartItem[] } | null>(null);
  const [wholesaleMode, setWholesaleMode] = useState(false);
  const [heldBills, setHeldBills] = useState<HeldBillLocal[]>(() => {
    try {
      const raw = localStorage.getItem(`zelvo_held_${shop.id}`);
      return raw ? JSON.parse(raw) : [];
    } catch {
      return [];
    }
  });
  const [showHeldModal, setShowHeldModal] = useState(false);
  const [showManualModal, setShowManualModal] = useState(false);
  const [manualName, setManualName] = useState('');
  const [manualPrice, setManualPrice] = useState('');
  const [manualQty, setManualQty] = useState('1');

  const persistHeld = (next: HeldBillLocal[]) => {
    setHeldBills(next);
    try {
      localStorage.setItem(`zelvo_held_${shop.id}`, JSON.stringify(next));
    } catch {
      // ignore
    }
  };

  const holdCurrentBill = () => {
    if (cart.length === 0) return;
    const cust = customers.find((c) => c.id === selectedCustomerId);
    const entry: HeldBillLocal = {
      id: makeId('hld'),
      label: cust?.name || `Bill #${heldBills.length + 1} (${cart.length} items)`,
      customerId: selectedCustomerId,
      customerName: cust?.name || '',
      cart,
      billDiscount: billDiscountStr,
      createdAt: Date.now(),
    };
    persistHeld([entry, ...heldBills]);
    setCart([]);
    setSelectedCustomerId('');
    setBillDiscountStr('');
    setLastScan(null);
    onNotify('Bill held! Tap Held Bills anytime to resume ✓');
  };

  const itemRefs = useRef<Record<string, HTMLDivElement | null>>({});

  const cur = shop.currency || 'LKR';

  const pinnedProducts = useMemo(
    () =>
      products
        .filter((p) => !p.isDeleted && Boolean(p.isFavorite))
        .sort((a, b) => (b.soldCount || 0) - (a.soldCount || 0) || a.name.localeCompare(b.name)),
    [products]
  );

  const visibleProducts = useMemo(() => {
    const q = search.trim().toLowerCase();
    return products
      .filter((p) => {
        if (p.isDeleted) return false;
        const catOk =
          cat === 'All' ||
          (cat === '★ Pinned' && Boolean(p.isFavorite)) ||
          p.category === cat;
        const qOk =
          !q ||
          p.name.toLowerCase().includes(q) ||
          p.barcode.toLowerCase().includes(q) ||
          p.sku.toLowerCase().includes(q);
        return catOk && qOk;
      })
      .sort(
        (a, b) =>
          Number(Boolean(b.isFavorite)) - Number(Boolean(a.isFavorite)) ||
          (b.soldCount || 0) - (a.soldCount || 0) ||
          a.name.localeCompare(b.name)
      );
  }, [products, search, cat]);

  const addToCart = (p: ProductDoc, qty = 1, fromScan = false) => {
    const cleanQty = Math.round(qty * 1000) / 1000;
    if (cleanQty <= 0) return;
    const unitRate = wholesaleMode && p.wholesalePriceCents > 0 ? p.wholesalePriceCents : p.sellingPriceCents;

    let nextQtyForFeedback = cleanQty;
    setCart((prev) => {
      const idx = prev.findIndex((l) => l.productId === p.id);
      if (idx >= 0) {
        nextQtyForFeedback = Math.round((prev[idx].qty + cleanQty) * 1000) / 1000;
        const rate =
          (wholesaleMode || (p.wholesaleMinQty > 0 && nextQtyForFeedback >= p.wholesaleMinQty)) &&
          p.wholesalePriceCents > 0
            ? p.wholesalePriceCents
            : p.sellingPriceCents;
        return prev.map((l, i) => (i === idx ? { ...l, qty: nextQtyForFeedback, unitPriceCents: rate } : l));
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
          unitPriceCents: unitRate,
          discountCents: 0,
        },
      ];
    });

    if (fromScan) {
      setHighlightedId(p.id);
      setLastScan({
        barcode: p.barcode || p.sku,
        title: p.name,
        subtitle: `${formatMoney(p.sellingPriceCents, cur)} (×${formatQty(nextQtyForFeedback)})`,
        found: true,
        timestampMs: Date.now(),
      });
    }
  };

  useEffect(() => {
    if (!highlightedId) return;
    const el = itemRefs.current[highlightedId];
    if (el) {
      el.scrollIntoView({ behavior: 'smooth', block: 'nearest' });
    }
    const t = setTimeout(() => setHighlightedId(null), 2800);
    return () => clearTimeout(t);
  }, [highlightedId, lastScan?.timestampMs]);

  const handleLiveBarcode = (rawCode: string) => {
    const code = rawCode.trim().toLowerCase();
    if (!code) return;
    const exact = products.find(
      (p) =>
        !p.isDeleted &&
        (p.barcode.trim().toLowerCase() === code || p.sku.trim().toLowerCase() === code)
    );
    if (exact) {
      addToCart(exact, 1, true);
    } else {
      setLastScan({
        barcode: rawCode.trim(),
        title: `Not found: ${rawCode.trim()}`,
        found: false,
        timestampMs: Date.now(),
      });
      onNotify(`Barcode ${rawCode.trim()} not in inventory`);
    }
  };

  const openBulkModalForProduct = (p: ProductDoc) => {
    const existing = cart.find((l) => l.productId === p.id);
    const defaultRate =
      existing?.unitPriceCents ??
      (wholesaleMode && p.wholesalePriceCents > 0 ? p.wholesalePriceCents : p.sellingPriceCents);
    setBulkModalTarget({ kind: 'product', product: p });
    setBulkQtyStr(formatQty(existing ? existing.qty : 1));
    setBulkByAmountMode(false);
    setBulkByAmountStr('');
    setBulkShowPrice(false);
    setBulkUnitPriceStr(formatPlain(defaultRate));
    if (existing && existing.discountCents > 0) {
      setBulkDiscMode('total');
      setBulkDiscStr(formatPlain(existing.discountCents));
    } else {
      setBulkDiscMode('pct');
      setBulkDiscStr('');
    }
  };

  const openBulkModalForCart = (idx: number) => {
    const line = cart[idx];
    if (!line) return;
    setBulkModalTarget({ kind: 'cart', idx });
    setBulkQtyStr(formatQty(line.qty));
    setBulkByAmountMode(false);
    setBulkByAmountStr('');
    setBulkShowPrice(false);
    setBulkUnitPriceStr(formatPlain(line.unitPriceCents));
    if (line.discountCents > 0) {
      setBulkDiscMode('total');
      setBulkDiscStr(formatPlain(line.discountCents));
    } else {
      setBulkDiscMode('pct');
      setBulkDiscStr('');
    }
  };

  const handleProductClick = (p: ProductDoc) => {
    if (bulkEntryMode) {
      openBulkModalForProduct(p);
    } else if (isFractionalUnit(p.unit)) {
      setUnitModalProd(p);
      setCustomWeightQty('');
      setByAmountStr('');
    } else {
      addToCart(p, 1, false);
    }
  };

  const handleBarcodeEnter = (e: React.KeyboardEvent<HTMLInputElement>) => {
    if (e.key !== 'Enter') return;
    const code = search.trim();
    if (!code) return;
    const exact = products.find(
      (p) =>
        !p.isDeleted &&
        (p.barcode.trim().toLowerCase() === code.toLowerCase() ||
          p.sku.trim().toLowerCase() === code.toLowerCase())
    );
    if (exact) {
      addToCart(exact, 1, true);
      setSearch('');
    }
  };

  const updateCartQty = (idx: number, nextQty: number) => {
    const r = Math.round(nextQty * 1000) / 1000;
    setCart((prev) =>
      r <= 0 ? prev.filter((_, i) => i !== idx) : prev.map((l, i) => (i === idx ? { ...l, qty: r } : l))
    );
  };

  const updateCartLine = (idx: number, nextQty: number, unitPriceCents: number, discountCents: number) => {
    const r = Math.round(nextQty * 1000) / 1000;
    const safePrice = Math.max(0, Math.round(unitPriceCents));
    const gross = Math.round(r * safePrice);
    const safeDisc = Math.max(0, Math.min(gross, Math.round(discountCents)));
    setCart((prev) =>
      r <= 0
        ? prev.filter((_, i) => i !== idx)
        : prev.map((l, i) =>
            i === idx ? { ...l, qty: r, unitPriceCents: safePrice, discountCents: safeDisc } : l
          )
    );
  };

  const setProductInCart = (p: ProductDoc, nextQty: number, unitPriceCents?: number, discountCents = 0) => {
    const r = Math.round(nextQty * 1000) / 1000;
    setCart((prev) => {
      const idx = prev.findIndex((l) => l.productId === p.id);
      if (r <= 0) {
        return idx >= 0 ? prev.filter((_, i) => i !== idx) : prev;
      }
      const autoRate =
        (wholesaleMode || (p.wholesaleMinQty > 0 && r >= p.wholesaleMinQty)) &&
        p.wholesalePriceCents > 0
          ? p.wholesalePriceCents
          : p.sellingPriceCents;
      const safePrice = Math.max(0, Math.round(unitPriceCents ?? autoRate));
      const gross = Math.round(r * safePrice);
      const safeDisc = Math.max(0, Math.min(gross, Math.round(discountCents)));
      if (idx >= 0) {
        return prev.map((l, i) =>
          i === idx ? { ...l, qty: r, unitPriceCents: safePrice, discountCents: safeDisc } : l
        );
      }
      return [
        ...prev,
        {
          productId: p.id,
          name: p.name,
          barcode: p.barcode,
          unit: p.unit || 'pcs',
          qty: r,
          purchasePriceCents: p.purchasePriceCents,
          unitPriceCents: safePrice,
          discountCents: safeDisc,
        },
      ];
    });
  };

  const subtotalCents = cart.reduce((s, l) => s + Math.round(l.qty * l.unitPriceCents), 0);
  const itemDiscountCents = cart.reduce((s, l) => s + Math.max(0, Math.round(l.discountCents || 0)), 0);
  const afterItemDiscountCents = Math.max(0, subtotalCents - itemDiscountCents);
  const billDiscountCents = Math.min(afterItemDiscountCents, toCents(billDiscountStr));
  const taxable = Math.max(0, afterItemDiscountCents - billDiscountCents);
  const taxCents = shop.taxEnabled ? Math.round((taxable * (shop.taxRate || 0)) / 100) : 0;
  const grandTotalCents = Math.max(0, taxable + taxCents);
  const totalQtyCount = cart.reduce((s, l) => s + l.qty, 0);

  const tenderedCents =
    paymentMethod === 'CREDIT'
      ? 0
      : tenderedStr.trim() === ''
        ? grandTotalCents
        : toCents(tenderedStr);

  const changeCents = Math.max(0, tenderedCents - grandTotalCents);
  const creditDueCents = Math.max(0, grandTotalCents - tenderedCents);

  const selectedCustomer = customers.find((c) => c.id === selectedCustomerId) || null;

  const openPaymentStage = () => {
    if (cart.length === 0) return;
    setPaymentMethod('CASH');
    setTenderedStr(formatPlain(grandTotalCents));
    setStage('payment');
  };

  const submitSale = async () => {
    if (cart.length === 0 || busy) return;
    if (creditDueCents > 0 && !selectedCustomer) {
      onNotify('Select a customer for Credit / Partial bill');
      return;
    }
    setBusy(true);
    try {
      const itemsSnapshot = [...cart];
      const savedSale = await onCheckout({
        cart: itemsSnapshot,
        customer: selectedCustomer,
        paymentMethod,
        cashPaidCents: paymentMethod === 'CASH' ? tenderedCents : 0,
        cardPaidCents: paymentMethod === 'CARD' ? tenderedCents : 0,
        bankPaidCents: paymentMethod === 'BANK' ? tenderedCents : 0,
        billDiscountCents,
        shouldPrint: false,
      });
      if (savedSale) {
        setCompletedSale({ sale: savedSale, items: itemsSnapshot });
        setCart([]);
        setBillDiscountStr('');
        setShowDiscInput(false);
        setTenderedStr('');
        setSelectedCustomerId('');
        setStage('receipt');
      }
    } finally {
      setBusy(false);
    }
  };

  // =========================================================================
  // STAGE 3: INSTANT RECEIPT PREVIEW SCREEN (Photo 3)
  // =========================================================================
  if (stage === 'receipt' && completedSale) {
    const { sale, items } = completedSale;
    const payLabel =
      sale.paymentMethod === 'BANK'
        ? 'LankaQR'
        : sale.paymentMethod === 'CASH'
          ? 'Cash'
          : sale.paymentMethod === 'CARD'
            ? 'Card'
            : sale.paymentMethod === 'CREDIT'
              ? 'Credit'
              : sale.paymentMethod;
    const receiptTotalQty = items.reduce((sum, i) => sum + i.qty, 0);

    return (
      <div className="receipt-screen col">
        <div className="row-between" style={{ padding: '4px 0' }}>
          <span style={{ width: 32 }} />
          <h2 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Receipt</h2>
          <button
            className="btn btn-outline btn-sm"
            style={{ padding: 6 }}
            onClick={() => {
              setCompletedSale(null);
              setStage('order');
            }}
          >
            <X size={16} />
          </button>
        </div>

        {/* Crisp Paper Receipt Card */}
        <div className="receipt-paper" style={{ overflow: 'hidden', padding: 0 }}>
          <div style={{ height: 4, background: 'var(--blue)', width: '100%' }} />
          <div style={{ padding: '16px 16px 18px' }}>
            <div style={{ textAlign: 'center', marginBottom: 10 }}>
              <div style={{ fontWeight: 900, fontSize: 18, color: '#0f172a' }}>{shop.name}</div>
              {shop.address && <div style={{ fontSize: 12, color: '#475569' }}>{shop.address}</div>}
              {shop.phone && <div style={{ fontSize: 12, color: '#475569' }}>Tel: {shop.phone}</div>}
            </div>

            <div className="receipt-hr" />

            <div className="row-between" style={{ fontSize: 12, marginBottom: 6, alignItems: 'center' }}>
              <div>
                <div className="receipt-meta-label">BILL</div>
                <div className="receipt-mono" style={{ fontWeight: 700 }}>#{sale.invoiceNumber}</div>
              </div>
              <span
                style={{
                  background: sale.creditAmountCents <= 0 ? '#ecfdf5' : '#fef2f2',
                  color: sale.creditAmountCents <= 0 ? '#047857' : '#dc2626',
                  border: `1px solid ${sale.creditAmountCents <= 0 ? '#a7f3d0' : '#fecaca'}`,
                  borderRadius: 999,
                  padding: '3px 9px',
                  fontSize: 10.5,
                  fontWeight: 800,
                }}
              >
                {sale.creditAmountCents <= 0 ? '✓ PAID' : 'CREDIT DUE'}
              </span>
            </div>

            <div className="row-between" style={{ fontSize: 12 }}>
              <div>
                <div className="receipt-meta-label">DATE &amp; TIME</div>
                <div className="receipt-mono">{formatDateTime(sale.createdAt)}</div>
              </div>
              <div style={{ textAlign: 'right' }}>
                <div className="receipt-meta-label">PAYMENT</div>
                <div style={{ fontWeight: 700 }}>{payLabel}{sale.cashierName ? ` • ${sale.cashierName}` : ''}</div>
              </div>
            </div>

            <div className="receipt-hr" />

            <div className="row-between" style={{ fontSize: 11, fontWeight: 800, color: '#475569', marginBottom: 6 }}>
              <span>ITEM</span>
              <span>AMOUNT ({cur})</span>
            </div>

            <div className="col" style={{ gap: 7 }}>
              {items.map((it, i) => {
                const lineDisc = Math.max(0, Math.round(it.discountCents || 0));
                const lineNet = Math.max(0, Math.round(it.qty * it.unitPriceCents) - lineDisc);
                return (
                  <div key={`${it.productId}_${i}`}>
                    <div style={{ fontWeight: 700, fontSize: 13.5, color: '#0f172a' }}>{it.name}</div>
                    <div className="row-between receipt-mono" style={{ fontSize: 12, color: '#475569' }}>
                      <span>
                        {formatQty(it.qty)} {it.unit !== 'pcs' ? `${it.unit} ` : ''}× {formatPlain(it.unitPriceCents)}
                      </span>
                      <span style={{ fontWeight: 800, color: '#0f172a' }}>
                        {formatPlain(lineNet)}
                      </span>
                    </div>
                    {lineDisc > 0 && (
                      <div className="row-between receipt-mono" style={{ fontSize: 11, color: '#047857', fontWeight: 700 }}>
                        <span>Item Disc</span>
                        <span>-{formatPlain(lineDisc)}</span>
                      </div>
                    )}
                  </div>
                );
              })}
            </div>

            <div className="receipt-hr-bold" />

            {sale.itemDiscountCents + sale.billDiscountCents > 0 && (
              <div className="row-between receipt-mono" style={{ fontSize: 12.5, marginBottom: 4 }}>
                <span>Discount</span>
                <span>-{formatPlain(sale.itemDiscountCents + sale.billDiscountCents)}</span>
              </div>
            )}
            <div
              className="row-between"
              style={{
                fontSize: 18.5,
                fontWeight: 900,
                color: '#0f172a',
                background: '#f8fafc',
                border: '1px solid #e2e8f0',
                borderRadius: 10,
                padding: '8px 10px',
                marginBottom: 8,
              }}
            >
              <span>TOTAL</span>
              <span className="tnum">{formatMoney(sale.grandTotalCents, cur)}</span>
            </div>

            {sale.cashPaidCents > 0 && (
              <div className="row-between receipt-mono" style={{ fontSize: 13, color: '#334155', marginBottom: 3 }}>
                <span>Cash tendered</span>
                <span>{formatPlain(sale.cashPaidCents)}</span>
              </div>
            )}
            {sale.bankPaidCents > 0 && (
              <div className="row-between receipt-mono" style={{ fontSize: 13, color: '#334155', marginBottom: 3 }}>
                <span>LankaQR / Bank</span>
                <span>{formatPlain(sale.bankPaidCents)}</span>
              </div>
            )}
            {sale.changeAmountCents > 0 && (
              <div className="row-between receipt-mono" style={{ fontSize: 15, fontWeight: 900, color: '#0f172a' }}>
                <span>Change</span>
                <span>{formatPlain(sale.changeAmountCents)}</span>
              </div>
            )}
            {sale.creditAmountCents > 0 && (
              <div className="row-between receipt-mono" style={{ fontSize: 15, fontWeight: 900, color: 'var(--rose)' }}>
                <span>Balance Due</span>
                <span>{formatPlain(sale.creditAmountCents)}</span>
              </div>
            )}

            {sale.itemDiscountCents + sale.billDiscountCents > 0 && (
              <div style={{ textAlign: 'center', marginTop: 8 }}>
                <span
                  style={{
                    display: 'inline-block',
                    background: '#ecfdf5',
                    color: '#047857',
                    borderRadius: 999,
                    padding: '4px 12px',
                    fontSize: 11.5,
                    fontWeight: 800,
                  }}
                >
                  ★ You Saved {formatMoney(sale.itemDiscountCents + sale.billDiscountCents, cur)} today!
                </span>
              </div>
            )}

            <div style={{ borderTop: '1px dashed #cbd5e1', margin: '10px 0 8px' }} />
            <div style={{ textAlign: 'center', fontSize: 11.5, color: '#64748b' }}>
              Items: {items.length} &nbsp;•&nbsp; Qty: {formatQty(receiptTotalQty)}
            </div>
            <div style={{ textAlign: 'center', fontSize: 12, fontWeight: 600, color: '#1e293b', marginTop: 5, whiteSpace: 'pre-line' }}>
              {!shop.receiptFooter || shop.receiptFooter.trim() === 'Thank you! Come again.'
                ? 'ස්තූතියි! නැවත එන්න.\nThank you! Come again.'
                : shop.receiptFooter}
            </div>
            {shop.showAppBranding && (
              <div style={{ textAlign: 'center', fontSize: 10, color: '#94a3b8', marginTop: 4 }}>Powered by BILLQIVA</div>
            )}
          </div>
        </div>

        {/* Order Saved Confirmation Pill */}
        <div style={{ display: 'flex', justifyContent: 'center' }}>
          <span
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: 6,
              background: '#1e293b',
              color: '#fff',
              padding: '7px 16px',
              borderRadius: 999,
              fontSize: 13,
              fontWeight: 700,
            }}
          >
            <CheckCircle2 size={15} color="#4ade80" /> Order saved
          </span>
        </div>

        {/* Bottom Actions: Print Receipt + Share Receipt & New Sale */}
        <div className="col" style={{ gap: 10 }}>
          <button
            className="btn btn-primary"
            style={{ width: '100%', height: 50, borderRadius: 999, fontSize: 15.5 }}
            onClick={() => onPrintReceipt(sale, items)}
          >
            <Printer size={18} /> Print Receipt
          </button>
          <div className="grid-2">
            <button
              className="btn btn-outline"
              style={{ height: 48, borderRadius: 999 }}
              onClick={() => onShareReceipt(sale)}
            >
              <Share2 size={16} /> Share Receipt
            </button>
            <button
              className="btn btn-primary"
              style={{ height: 48, borderRadius: 999, background: '#1e40af' }}
              onClick={() => {
                setCompletedSale(null);
                setStage('order');
              }}
            >
              New Sale
            </button>
          </div>
        </div>
      </div>
    );
  }

  // =========================================================================
  // STAGE 2: PAYMENT SETTLEMENT SCREEN (Photo 2)
  // =========================================================================
  if (stage === 'payment') {
    return (
      <div className="payment-screen col" style={{ gap: 13 }}>
        <div className="row-between">
          <div className="row" style={{ gap: 10 }}>
            <button
              className="btn btn-outline btn-sm"
              style={{ borderRadius: 999, padding: 8 }}
              onClick={() => setStage('order')}
            >
              <ArrowLeft size={17} />
            </button>
            <div>
              <h2 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Payment Settlement</h2>
              <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                {shop.name} • Current order ({cart.length} {cart.length === 1 ? 'item' : 'items'})
              </div>
            </div>
          </div>
        </div>

        {/* Big Primary Payment Cards: Cash & LankaQR */}
        <div className="grid-2">
          <button
            className={`pay-big-card ${paymentMethod === 'CASH' ? 'active' : ''}`}
            onClick={() => {
              setPaymentMethod('CASH');
              setTenderedStr(formatPlain(grandTotalCents));
            }}
          >
            <Banknote size={24} />
            <span>Cash</span>
          </button>
          <button
            className={`pay-big-card ${paymentMethod === 'BANK' ? 'active' : ''}`}
            onClick={() => {
              setPaymentMethod('BANK');
              setTenderedStr(formatPlain(grandTotalCents));
            }}
          >
            <QrCode size={24} />
            <span>LankaQR</span>
          </button>
        </div>

        <div className="row" style={{ gap: 8 }}>
          <button
            className={`chip ${paymentMethod === 'CARD' ? 'active' : ''}`}
            onClick={() => {
              setPaymentMethod('CARD');
              setTenderedStr(formatPlain(grandTotalCents));
            }}
          >
            <CreditCard size={13} style={{ verticalAlign: -2, marginRight: 4 }} />
            {strings.card}
          </button>
          <button
            className={`chip ${paymentMethod === 'CREDIT' ? 'active' : ''}`}
            onClick={() => {
              setPaymentMethod('CREDIT');
              setTenderedStr('');
            }}
          >
            {strings.credit}
          </button>
        </div>

        {/* Summary Card: Subtotal / Item Discounts / Bill Discount / Total */}
        <div className="payment-summary-box">
          <div className="row-between" style={{ fontSize: 14, color: 'var(--text-muted)' }}>
            <span>{strings.subtotal}</span>
            <span className="tnum" style={{ fontWeight: 700, color: 'var(--text)' }}>
              {formatMoney(subtotalCents, cur)}
            </span>
          </div>
          {itemDiscountCents > 0 && (
            <div className="row-between" style={{ fontSize: 14, color: '#059669', marginTop: 6 }}>
              <span style={{ fontWeight: 700 }}>Item Discounts</span>
              <span className="tnum" style={{ fontWeight: 800 }}>
                -{formatMoney(itemDiscountCents, cur)}
              </span>
            </div>
          )}
          <div
            className="row-between"
            style={{ fontSize: 14, color: 'var(--blue)', cursor: 'pointer', marginTop: 6 }}
            onClick={() => setShowDiscInput((v) => !v)}
          >
            <span>{strings.discount} (tap to edit)</span>
            <span className="tnum" style={{ fontWeight: 700 }}>
              {billDiscountCents > 0 ? `-${formatMoney(billDiscountCents, cur)}` : formatMoney(0, cur)}
            </span>
          </div>
          {taxCents > 0 && (
            <div className="row-between" style={{ fontSize: 14, color: 'var(--text-muted)', marginTop: 6 }}>
              <span>Tax ({shop.taxRate}%)</span>
              <span className="tnum">{formatMoney(taxCents, cur)}</span>
            </div>
          )}
          <div className="divider" style={{ margin: '10px 0' }} />
          <div className="row-between" style={{ alignItems: 'center' }}>
            <span style={{ fontSize: 16, fontWeight: 800 }}>{strings.total}</span>
            <span className="tnum" style={{ fontSize: 24, fontWeight: 900, color: 'var(--blue)' }}>
              {formatMoney(grandTotalCents, cur)}
            </span>
          </div>
        </div>

        {showDiscInput && (
          <div>
            <label className="label">Bill Discount ({cur})</label>
            <input
              className="input tnum"
              type="number"
              min={0}
              placeholder="0.00"
              value={billDiscountStr}
              onChange={(e) => setBillDiscountStr(e.target.value)}
            />
          </div>
        )}

        {/* Cash Tendered + Clear + Quick Presets */}
        {paymentMethod !== 'CREDIT' && (
          <div className="col" style={{ gap: 8 }}>
            <div className="row-between">
              <label className="label" style={{ margin: 0, fontSize: 14, color: 'var(--text)' }}>
                {paymentMethod === 'CASH' ? 'Cash tendered' : 'Amount received'}
              </label>
              <button
                type="button"
                className="btn btn-outline btn-sm"
                style={{ border: 'none', color: 'var(--blue)', background: 'transparent' }}
                onClick={() => setTenderedStr('')}
              >
                <Delete size={15} /> Clear
              </button>
            </div>
            <div style={{ position: 'relative' }}>
              <span
                style={{
                  position: 'absolute',
                  left: 14,
                  top: '50%',
                  transform: 'translateY(-50%)',
                  fontWeight: 800,
                  fontSize: 17,
                  color: 'var(--text-muted)',
                }}
              >
                {cur}
              </span>
              <input
                className="input tnum"
                type="number"
                min={0}
                inputMode="decimal"
                placeholder={formatPlain(grandTotalCents)}
                value={tenderedStr}
                onChange={(e) => setTenderedStr(e.target.value)}
                style={{ paddingLeft: 56, fontSize: 20, fontWeight: 800, height: 54 }}
              />
            </div>

            {paymentMethod === 'CASH' && (() => {
              const totalRs = Math.max(1, Math.ceil(grandTotalCents / 100));
              const round100 = Math.ceil(totalRs / 100) * 100;
              const round500 = Math.ceil(totalRs / 500) * 500;
              const round1000 = Math.ceil(totalRs / 1000) * 1000;
              const round5000 = Math.ceil(totalRs / 5000) * 5000;
              const smartNotes = Array.from(
                new Set([100, 200, 500, 1000, 2000, 5000, 10000, round100, round500, round1000, round5000])
              )
                .filter((n) => n > totalRs)
                .sort((a, b) => a - b)
                .slice(0, 5);
              return (
                <>
                  <div style={{ fontSize: 12, fontWeight: 700, color: 'var(--text-subtle)' }}>Quick presets</div>
                  <div className="chip-bar">
                    <button className="chip" onClick={() => setTenderedStr(formatPlain(grandTotalCents))}>
                      Exact
                    </button>
                    {smartNotes.map((note) => (
                      <button key={note} className="chip" onClick={() => setTenderedStr(String(note))}>
                        {cur} {note}
                      </button>
                    ))}
                  </div>
                </>
              );
            })()}
          </div>
        )}

        {/* Live Change or Balance Due */}
        {changeCents > 0 && (
          <div
            className="row-between"
            style={{ background: 'var(--emerald-bg)', color: 'var(--emerald)', padding: '13px 16px', borderRadius: 14 }}
          >
            <span style={{ fontWeight: 800, fontSize: 15 }}>Change (ඉතිරි මුදල)</span>
            <span className="tnum" style={{ fontWeight: 900, fontSize: 22 }}>
              {formatMoney(changeCents, cur)}
            </span>
          </div>
        )}
        {creditDueCents > 0 && (
          <div
            className="row-between"
            style={{ background: 'var(--rose-bg)', color: 'var(--rose)', padding: '13px 16px', borderRadius: 14 }}
          >
            <span style={{ fontWeight: 800, fontSize: 15 }}>{strings.balanceDue}</span>
            <span className="tnum" style={{ fontWeight: 900, fontSize: 20 }}>
              {formatMoney(creditDueCents, cur)}
            </span>
          </div>
        )}

        <div>
          <label className="label">
            {creditDueCents > 0 && !selectedCustomer ? 'Customer (Required for Credit)*' : 'Customer (Optional)'}
          </label>
          <select
            className="select"
            value={selectedCustomerId}
            onChange={(e) => setSelectedCustomerId(e.target.value)}
            style={creditDueCents > 0 && !selectedCustomer ? { borderColor: 'var(--rose)' } : undefined}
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

        <button
          className="btn btn-primary"
          style={{ width: '100%', height: 54, borderRadius: 999, fontSize: 16, marginTop: 4 }}
          disabled={cart.length === 0 || busy || (creditDueCents > 0 && !selectedCustomer)}
          onClick={submitSale}
        >
          {busy
            ? 'Saving...'
            : creditDueCents > 0 && !selectedCustomer
              ? 'Select Customer for Credit'
              : `Complete Sale • ${formatMoney(grandTotalCents, cur)}`}
        </button>
      </div>
    );
  }

  // =========================================================================
  // STAGE 1: SPLIT-SCREEN LIVE SCANNER + CURRENT ACTIVE ORDER (Photo 1)
  // =========================================================================
  const ActiveOrderCard = (
    <div className="active-order-sheet col">
      <div className="sheet-handle" />
      <div className="row-between">
        <div>
          <h2 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>Current Active Order</h2>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', fontWeight: 600 }}>
            {cart.length === 0
              ? 'Ready to scan items'
              : `${cart.length} ${cart.length === 1 ? 'item' : 'items'} • Qty ${formatQty(totalQtyCount)}`}
          </div>
        </div>
        <div className="row" style={{ gap: 6 }}>
          <button
            className="btn btn-outline btn-sm mobile-only-btn"
            style={{ borderRadius: 999 }}
            onClick={() => setMobileMode(mobileMode === 'scan' ? 'catalog' : 'scan')}
          >
            {mobileMode === 'scan' ? <LayoutGrid size={14} /> : <ScanBarcode size={14} />}
            {mobileMode === 'scan' ? 'Catalog' : 'Scan'}
          </button>
          {cart.length > 0 && (
            <button
              className="btn btn-outline btn-sm"
              style={{ padding: '7px 9px', borderRadius: 10 }}
              title="Clear Order"
              onClick={() => {
                if (cart.length >= 2 && !window.confirm(`Clear all ${cart.length} items from this bill?`)) return;
                setCart([]);
                setLastScan(null);
              }}
            >
              <Trash2 size={16} />
            </button>
          )}
        </div>
      </div>

      {/* Quick POS Controls: Wholesale, Custom Item, Hold / Resume Bill */}
      <div className="chip-bar">
        <button
          className={`chip ${wholesaleMode ? 'active' : ''}`}
          style={{ padding: '4px 10px', fontSize: 11.5 }}
          onClick={() => {
            setWholesaleMode((w) => !w);
            onNotify(!wholesaleMode ? 'Wholesale Price Mode ON ✓' : 'Retail Price Mode ON');
          }}
        >
          <Tag size={12} style={{ verticalAlign: 'middle', marginRight: 4 }} />
          {wholesaleMode ? 'Wholesale ON' : 'Wholesale'}
        </button>
        <button
          className="chip"
          style={{ padding: '4px 10px', fontSize: 11.5 }}
          onClick={() => {
            setManualName('');
            setManualPrice('');
            setManualQty('1');
            setShowManualModal(true);
          }}
        >
          <Plus size={12} style={{ verticalAlign: 'middle', marginRight: 3 }} />
          Custom Item
        </button>
        {cart.length > 0 && (
          <button
            className="chip"
            style={{ padding: '4px 10px', fontSize: 11.5, borderColor: 'var(--amber)', color: 'var(--amber)' }}
            onClick={holdCurrentBill}
          >
            <PauseCircle size={12} style={{ verticalAlign: 'middle', marginRight: 4 }} />
            Hold Bill
          </button>
        )}
        {heldBills.length > 0 && (
          <button
            className="chip active"
            style={{ padding: '4px 10px', fontSize: 11.5, background: '#f59e0b', borderColor: '#f59e0b' }}
            onClick={() => setShowHeldModal(true)}
          >
            Held ({heldBills.length})
          </button>
        )}
      </div>

      {/* ⭐ Pinned Fast-Moving Items Strip — 1-tap add even while live scanning! */}
      {pinnedProducts.length > 0 && (
        <div className="pinned-strip">
          {pinnedProducts.map((p) => {
            const inCart = cart.find((l) => l.productId === p.id)?.qty || 0;
            const shortPrice =
              p.sellingPriceCents % 100 === 0
                ? String(p.sellingPriceCents / 100)
                : formatPlain(p.sellingPriceCents);
            return (
              <button
                key={`pin_${p.id}`}
                className={`pinned-pill ${inCart > 0 ? 'in-cart' : ''}`}
                onClick={() => handleProductClick(p)}
              >
                <Star
                  size={13}
                  fill={inCart > 0 ? '#fde047' : '#f59e0b'}
                  color={inCart > 0 ? '#fde047' : '#f59e0b'}
                />
                <span style={{ maxWidth: 115, overflow: 'hidden', textOverflow: 'ellipsis' }}>{p.name}</span>
                <span style={{ opacity: 0.9 }}>• {shortPrice}</span>
              </button>
            );
          })}
        </div>
      )}

      {cart.length === 0 ? (
        <div style={{ textAlign: 'center', padding: '28px 14px', color: 'var(--text-subtle)', margin: 'auto 0' }}>
          <div style={{ fontWeight: 700, color: 'var(--text)', fontSize: 14.5, marginBottom: 4 }}>
            {isDesktopViewport ? 'Scan USB barcode or click items to start billing' : 'Scan barcode above or tap ⭐ pinned items'}
          </div>
          <div style={{ fontSize: 12.5, marginBottom: 12 }}>
            Every scanned or selected product appears right here with price &amp; quick quantity controls.
          </div>
          <button
            className="btn btn-outline btn-sm mobile-only-btn"
            style={{ borderRadius: 999 }}
            onClick={() => setMobileMode('catalog')}
          >
            <LayoutGrid size={14} /> Browse Catalog
          </button>
        </div>
      ) : (
        <div className="col active-order-list">
          {cart.map((line, i) => {
            const isHighlighted = highlightedId === line.productId;
            const lineDisc = Math.max(0, Math.round(line.discountCents || 0));
            const lineNet = Math.max(0, Math.round(line.qty * line.unitPriceCents) - lineDisc);
            return (
              <div
                key={`${line.productId}_${i}`}
                ref={(el) => {
                  itemRefs.current[line.productId] = el;
                }}
                className={`active-order-item ${isHighlighted ? 'highlighted' : ''}`}
              >
                <div
                  className="active-order-icon"
                  style={{ cursor: 'pointer' }}
                  onClick={() => openBulkModalForCart(i)}
                  title="Edit Qty & Item Discount"
                >
                  <Package size={19} />
                </div>
                <div
                  style={{ minWidth: 0, flex: 1, cursor: 'pointer' }}
                  onClick={() => openBulkModalForCart(i)}
                  title="Tap to edit Qty, Discount & Price"
                >
                  <div className="active-order-name">{line.name}</div>
                  <div className="active-order-price tnum">
                    {line.qty === 1 && lineDisc === 0 && line.unit === 'pcs'
                      ? formatMoney(line.unitPriceCents, cur)
                      : `${formatMoney(line.unitPriceCents, cur)} • ${formatMoney(lineNet, cur)}`}
                  </div>
                  {lineDisc > 0 && (
                    <div style={{ fontSize: 11.5, fontWeight: 800, color: '#059669' }}>
                      Disc: -{formatMoney(lineDisc, cur)}
                    </div>
                  )}
                </div>
                <div className="row" style={{ gap: 6 }}>
                  <button
                    className="qty-minus-btn"
                    onClick={() => updateCartQty(i, line.qty - 1)}
                    aria-label="Decrease quantity"
                  >
                    <Minus size={17} />
                  </button>
                  <button
                    className="qty-pill-btn tnum"
                    title="Tap to enter bulk quantity & item discount"
                    onClick={() => openBulkModalForCart(i)}
                  >
                    {line.unit === 'pcs' ? formatQty(line.qty) : `${formatQty(line.qty)}${line.unit}`}
                  </button>
                  <button
                    className="qty-plus-circle"
                    onClick={() => updateCartQty(i, line.qty + 1)}
                    aria-label="Increase quantity"
                  >
                    <Plus size={18} />
                  </button>
                </div>
              </div>
            );
          })}
        </div>
      )}

      <div className="pos-order-footer">
        <div className="divider" style={{ margin: '2px 0' }} />

        <div className="row-between" style={{ padding: '2px 2px 4px' }}>
          <span style={{ fontSize: 13, fontWeight: 700, color: 'var(--text-subtle)' }}>
            {cart.length} {cart.length === 1 ? 'item' : 'items'}
            {itemDiscountCents > 0 ? ` • Saved ${formatMoney(itemDiscountCents, cur)}` : ''}
          </span>
          <span className="tnum" style={{ fontSize: 25, fontWeight: 900, color: 'var(--text)' }}>
            {formatMoney(grandTotalCents, cur)}
          </span>
        </div>

        <button
          className="btn btn-primary"
          style={{ width: '100%', height: 52, borderRadius: 999, fontSize: 16 }}
          disabled={cart.length === 0}
          onClick={openPaymentStage}
        >
          {cart.length === 0 ? 'Scan or select items to start billing' : `Checkout • ${formatMoney(grandTotalCents, cur)}`}
          {cart.length > 0 && <ArrowRight size={18} />}
        </button>
      </div>
    </div>
  );

  return (
    <>
      <div className={`pos-split-layout ${mobileMode === 'scan' ? 'mode-scan' : 'mode-catalog'}`}>
        {/* Left / Top Zone: Search + Catalog (and on-demand Camera Scanner on desktop, Live Scanner on mobile) */}
        <div className="col pos-left-zone" style={{ gap: 12 }}>
          {/* Embedded Live Camera Scanner: always mounted in mobile Scan mode, toggleable on Desktop so USB scanners & catalog fill the screen */}
          {((!isDesktopViewport && mobileMode === 'scan') || (isDesktopViewport && showDesktopCamera)) && (
            <div>
              <LiveScannerBox
                isPaused={stage !== 'order' || Boolean(unitModalProd) || Boolean(bulkModalTarget)}
                feedback={lastScan}
                onDetected={handleLiveBarcode}
                onOpenCatalog={() => {
                  if (isDesktopViewport) setShowDesktopCamera(false);
                  else setMobileMode('catalog');
                }}
                showCatalogToggle={true}
              />
            </div>
          )}

          {/* Search & Catalog (shown in Catalog mode on mobile, and immediately at the top on desktop!) */}
          <div className={!isDesktopViewport && mobileMode === 'scan' ? 'desktop-only-block' : ''}>
            <div className="card col" style={{ gap: 10, padding: 14 }}>
              <div className="row" style={{ gap: 8 }}>
                <div style={{ position: 'relative', flex: 1 }}>
                  <Search size={16} style={{ position: 'absolute', left: 12, top: 13, color: 'var(--blue)' }} />
                  <input
                    className="input"
                    style={{ paddingLeft: 36 }}
                    placeholder="Scan USB barcode or search item name..."
                    value={search}
                    onChange={(e) => setSearch(e.target.value)}
                    onKeyDown={handleBarcodeEnter}
                  />
                </div>
                <button
                  type="button"
                  className={`btn ${showDesktopCamera ? 'btn-primary' : 'btn-outline'} desktop-only-inline`}
                  onClick={() => setShowDesktopCamera((v) => !v)}
                  style={{ height: 42 }}
                  title="Toggle webcam barcode scanner"
                >
                  <Camera size={16} /> {showDesktopCamera ? 'Hide Camera' : 'Camera Scan'}
                </button>
                <button
                  className="btn btn-primary mobile-only-btn"
                  onClick={() => setMobileMode('scan')}
                  style={{ height: 42 }}
                >
                  <ScanBarcode size={17} /> Scan
                </button>
              </div>
              <div className="chip-bar">
                <button
                  type="button"
                  className={`chip ${bulkEntryMode ? 'active' : ''}`}
                  style={
                    bulkEntryMode
                      ? { background: '#059669', borderColor: '#059669', color: '#fff', fontWeight: 800 }
                      : { borderColor: 'var(--blue)', color: 'var(--blue)', fontWeight: 700 }
                  }
                  onClick={() => setBulkEntryMode((v) => !v)}
                  title="When ON, tapping any item opens Bulk Quantity & Per-Item Discount dialog"
                >
                  {bulkEntryMode ? 'Qty & Disc ✓' : 'Qty & Disc'}
                </button>
                <button
                  className={`chip ${cat === '★ Pinned' ? 'active' : ''}`}
                  onClick={() => setCat(cat === '★ Pinned' ? 'All' : '★ Pinned')}
                >
                  ★ Pinned{pinnedProducts.length > 0 ? ` (${pinnedProducts.length})` : ''}
                </button>
                {categories.map((c) => (
                  <button key={c} className={`chip ${cat === c ? 'active' : ''}`} onClick={() => setCat(c)}>
                    {c}
                  </button>
                ))}
              </div>
            </div>

            {visibleProducts.length === 0 ? (
              <div className="card" style={{ textAlign: 'center', padding: 26, color: 'var(--text-subtle)', marginTop: 10 }}>
                {cat === '★ Pinned'
                  ? 'Tap the ★ star icon on any fast-moving item to pin it here for instant access.'
                  : 'No matching items. Add items in the Items tab to start billing!'}
              </div>
            ) : (
              <div className="grid-pos" style={{ marginTop: 10 }}>
                {visibleProducts.slice(0, 120).map((p) => {
                  const frac = isFractionalUnit(p.unit);
                  const cartMatch = cart.find((l) => l.productId === p.id);
                  const inCart = cartMatch?.qty || 0;
                  const inCartDisc = Math.max(0, Math.round(cartMatch?.discountCents || 0));
                  return (
                    <div
                      key={p.id}
                      role="button"
                      tabIndex={0}
                      className="pos-tile"
                      style={
                        inCart > 0
                          ? { borderColor: 'var(--blue)', borderWidth: 2 }
                          : p.isFavorite
                            ? { borderColor: '#f59e0b' }
                            : undefined
                      }
                      onClick={() => handleProductClick(p)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter' || e.key === ' ') {
                          e.preventDefault();
                          handleProductClick(p);
                        }
                      }}
                    >
                      <div className="row-between" style={{ width: '100%' }}>
                        <div className="row" style={{ gap: 3 }}>
                          <button
                            type="button"
                            className="star-pin-btn"
                            title={p.isFavorite ? 'Unpin item' : 'Pin fast-moving item'}
                            onClick={(e) => {
                              e.stopPropagation();
                              onToggleFavorite(p);
                            }}
                          >
                            <Star
                              size={16}
                              fill={p.isFavorite ? '#f59e0b' : 'none'}
                              color={p.isFavorite ? '#f59e0b' : '#94a3b8'}
                            />
                          </button>
                          <span className="badge badge-blue" style={{ fontSize: 10.5 }}>
                            {p.unit || 'pcs'}
                          </span>
                        </div>
                        {inCart > 0 ? (
                          <button
                            type="button"
                            className="badge"
                            title="Tap to change bulk Qty or add Item Discount"
                            style={{
                              background: 'var(--blue)',
                              color: '#fff',
                              border: 'none',
                              cursor: 'pointer',
                              fontWeight: 800,
                            }}
                            onClick={(e) => {
                              e.stopPropagation();
                              openBulkModalForProduct(p);
                            }}
                          >
                            ×{formatQty(inCart)} ✎
                          </button>
                        ) : (
                          <button
                            type="button"
                            className="badge"
                            title="Tap to enter bulk Qty & Item Discount"
                            style={{
                              background: 'var(--surface-2, rgba(37,99,235,0.08))',
                              color: 'var(--blue)',
                              border: '1px solid rgba(37,99,235,0.28)',
                              cursor: 'pointer',
                              fontSize: 10.5,
                              fontWeight: 800,
                              padding: '2px 7px',
                            }}
                            onClick={(e) => {
                              e.stopPropagation();
                              openBulkModalForProduct(p);
                            }}
                          >
                            Qty
                          </button>
                        )}
                      </div>
                      <div className="pos-tile-name">{p.name}</div>
                      {inCartDisc > 0 && (
                        <div style={{ fontSize: 11, fontWeight: 800, color: '#059669', width: '100%' }}>
                          -{formatMoney(inCartDisc, cur)}
                        </div>
                      )}
                      <div className="row-between" style={{ width: '100%' }}>
                        <span className="pos-tile-price">{formatMoney(p.sellingPriceCents, cur)}</span>
                        {frac ? (
                          <Scale size={14} color="var(--blue)" />
                        ) : (
                          <span
                            style={{
                              fontSize: 10.5,
                              color: p.stockQty <= p.minStock ? 'var(--rose)' : 'var(--text-subtle)',
                              fontWeight: 700,
                            }}
                          >
                            {formatQty(p.stockQty)}
                          </span>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            )}
          </div>
        </div>

        {/* Right / Bottom Zone: Current Active Order (Photo 1!) */}
        <div className="pos-right-zone">{ActiveOrderCard}</div>
      </div>

      {/* Unified Bulk Quantity + Per-Item Discount Modal */}
      {bulkModalTarget && (() => {
        const isProductTarget = bulkModalTarget.kind === 'product';
        const targetProduct = isProductTarget ? bulkModalTarget.product : null;
        const targetCartLine = !isProductTarget
          ? cart[bulkModalTarget.idx]
          : cart.find((l) => l.productId === bulkModalTarget.product.id) || null;
        if (!isProductTarget && !targetCartLine) return null;

        const itemName = targetCartLine?.name || targetProduct!.name;
        const itemUnit = targetCartLine?.unit || targetProduct!.unit || 'pcs';
        const defaultRate =
          targetCartLine?.unitPriceCents ??
          (wholesaleMode && targetProduct!.wholesalePriceCents > 0
            ? targetProduct!.wholesalePriceCents
            : targetProduct!.sellingPriceCents);
        const frac = isFractionalUnit(itemUnit);
        const hasExisting = Boolean(targetCartLine);

        const effectiveUnitPrice = bulkShowPrice ? Math.max(0, toCents(bulkUnitPriceStr)) : defaultRate;
        const amtCents = toCents(bulkByAmountStr);
        const parsedQty =
          bulkByAmountMode && frac
            ? effectiveUnitPrice > 0
              ? Math.round((amtCents / effectiveUnitPrice) * 1000) / 1000
              : 0
            : Math.max(0, parseFloat(bulkQtyStr) || 0);
        const grossCents =
          bulkByAmountMode && frac ? amtCents : Math.round(parsedQty * effectiveUnitPrice);

        let computedDiscountCents = 0;
        if (parsedQty > 0 && bulkDiscStr.trim() !== '') {
          if (bulkDiscMode === 'pct') {
            const pct = Math.max(0, Math.min(100, parseFloat(bulkDiscStr) || 0));
            computedDiscountCents = Math.min(grossCents, Math.round((grossCents * pct) / 100));
          } else if (bulkDiscMode === 'total') {
            computedDiscountCents = Math.min(grossCents, Math.max(0, toCents(bulkDiscStr)));
          } else {
            computedDiscountCents = Math.min(grossCents, Math.round(parsedQty * Math.max(0, toCents(bulkDiscStr))));
          }
        }
        const netLineTotal = Math.max(0, grossCents - computedDiscountCents);

        const discPresets =
          bulkDiscMode === 'pct'
            ? [
                { v: '', label: 'No Disc' },
                { v: '2', label: '2%' },
                { v: '5', label: '5%' },
                { v: '10', label: '10%' },
                { v: '15', label: '15%' },
                { v: '20', label: '20%' },
              ]
            : bulkDiscMode === 'total'
              ? [
                  { v: '', label: 'No Disc' },
                  { v: '50', label: '50' },
                  { v: '100', label: '100' },
                  { v: '250', label: '250' },
                  { v: '500', label: '500' },
                  { v: '1000', label: '1000' },
                ]
              : [
                  { v: '', label: 'No Disc' },
                  { v: '5', label: '5' },
                  { v: '10', label: '10' },
                  { v: '25', label: '25' },
                  { v: '50', label: '50' },
                  { v: '100', label: '100' },
                ];

        const applyBulkSave = () => {
          if (parsedQty <= 0) return;
          if (isProductTarget && targetProduct) {
            setProductInCart(targetProduct, parsedQty, effectiveUnitPrice, computedDiscountCents);
          } else if (!isProductTarget) {
            updateCartLine(bulkModalTarget.idx, parsedQty, effectiveUnitPrice, computedDiscountCents);
          }
          setBulkModalTarget(null);
        };

        const applyBulkRemove = () => {
          if (isProductTarget && targetProduct) {
            setProductInCart(targetProduct, 0);
          } else if (!isProductTarget) {
            updateCartQty(bulkModalTarget.idx, 0);
          }
          setBulkModalTarget(null);
        };

        return (
          <div className="modal-backdrop" onClick={() => setBulkModalTarget(null)}>
            <div className="modal-sheet col" style={{ gap: 12 }} onClick={(e) => e.stopPropagation()}>
              <div className="row-between" style={{ gap: 8 }}>
                <div style={{ minWidth: 0, flex: 1 }}>
                  <div style={{ fontWeight: 800, fontSize: 17, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
                    {itemName}
                  </div>
                  <div style={{ fontSize: 13, color: 'var(--blue)', fontWeight: 700 }}>
                    {formatMoney(effectiveUnitPrice, cur)} / 1 {itemUnit}
                    {targetProduct ? ` • Stock: ${formatQty(targetProduct.stockQty)}` : ''}
                  </div>
                </div>
                <div className="row" style={{ gap: 6 }}>
                  <button
                    type="button"
                    className="btn btn-outline btn-sm"
                    onClick={() => setBulkShowPrice((v) => !v)}
                  >
                    {bulkShowPrice ? 'Hide Price' : 'Edit Price'}
                  </button>
                  <button className="btn btn-outline btn-sm" onClick={() => setBulkModalTarget(null)}>
                    <X size={16} />
                  </button>
                </div>
              </div>

              {/* Quick Bulk Quantity Presets */}
              <div>
                <div className="label" style={{ marginBottom: 6 }}>
                  {frac ? `Quick Measure (${itemUnit})` : 'Quick Bulk Quantity'}
                </div>
                <div className="chip-bar">
                  {frac
                    ? getUnitQuickPresets(itemUnit).map((pr) => (
                        <button
                          key={pr.label}
                          type="button"
                          className={`chip ${!bulkByAmountMode && Math.abs(parsedQty - pr.baseQty) < 0.001 ? 'active' : ''}`}
                          onClick={() => {
                            setBulkByAmountMode(false);
                            setBulkQtyStr(formatQty(pr.baseQty));
                          }}
                        >
                          {pr.label} • {formatPlain(Math.round(pr.baseQty * effectiveUnitPrice))}
                        </button>
                      ))
                    : [1, 2, 5, 10, 20, 25, 50, 100].map((q) => (
                        <button
                          key={q}
                          type="button"
                          className={`chip ${Math.abs(parsedQty - q) < 0.001 ? 'active' : ''}`}
                          onClick={() => setBulkQtyStr(String(q))}
                        >
                          {q}
                        </button>
                      ))}
                </div>
              </div>

              {frac && (
                <div className="grid-2" style={{ gap: 8 }}>
                  <button
                    type="button"
                    className={`chip ${!bulkByAmountMode ? 'active' : ''}`}
                    style={{ justifyContent: 'center' }}
                    onClick={() => setBulkByAmountMode(false)}
                  >
                    By {itemUnit}
                  </button>
                  <button
                    type="button"
                    className={`chip ${bulkByAmountMode ? 'active' : ''}`}
                    style={{ justifyContent: 'center' }}
                    onClick={() => setBulkByAmountMode(true)}
                  >
                    By Amount ({cur})
                  </button>
                </div>
              )}

              {/* Direct Numeric Input + Stepper */}
              {bulkByAmountMode && frac ? (
                <div>
                  <label className="label">Customer Amount ({cur})</label>
                  <input
                    className="input tnum"
                    type="number"
                    step="0.01"
                    inputMode="decimal"
                    autoFocus
                    placeholder="e.g. 250"
                    value={bulkByAmountStr}
                    onChange={(e) => setBulkByAmountStr(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') applyBulkSave();
                    }}
                    style={{ fontSize: 20, fontWeight: 800, height: 48 }}
                  />
                </div>
              ) : (
                <div>
                  <label className="label">Quantity ({itemUnit})</label>
                  <div className="row" style={{ gap: 8 }}>
                    <button
                      type="button"
                      className="btn btn-outline"
                      style={{ width: 48, height: 48, padding: 0 }}
                      onClick={() => {
                        const step = frac ? 0.25 : 1;
                        const next = Math.max(frac ? 0.05 : 1, parsedQty - step);
                        setBulkQtyStr(formatQty(next));
                      }}
                      aria-label="Decrease quantity"
                    >
                      <Minus size={18} />
                    </button>
                    <input
                      className="input tnum"
                      type="number"
                      step={frac ? '0.01' : '1'}
                      inputMode="decimal"
                      autoFocus
                      placeholder="e.g. 100"
                      value={bulkQtyStr}
                      onChange={(e) => setBulkQtyStr(e.target.value)}
                      onKeyDown={(e) => {
                        if (e.key === 'Enter') applyBulkSave();
                      }}
                      style={{ fontSize: 22, fontWeight: 900, height: 48, textAlign: 'center', flex: 1 }}
                    />
                    <button
                      type="button"
                      className="btn btn-primary"
                      style={{ width: 48, height: 48, padding: 0 }}
                      onClick={() => {
                        const step = frac ? 0.25 : 1;
                        setBulkQtyStr(formatQty(parsedQty + step));
                      }}
                      aria-label="Increase quantity"
                    >
                      <Plus size={18} />
                    </button>
                  </div>
                </div>
              )}

              {/* Optional Unit Price Override */}
              {bulkShowPrice && (
                <div>
                  <label className="label">Unit Price ({cur} / 1 {itemUnit})</label>
                  <input
                    className="input tnum"
                    type="number"
                    step="0.01"
                    inputMode="decimal"
                    value={bulkUnitPriceStr}
                    onChange={(e) => setBulkUnitPriceStr(e.target.value)}
                  />
                </div>
              )}

              {/* Per-Item Discount Section */}
              <div className="divider" style={{ margin: '2px 0' }} />
              <div className="col" style={{ gap: 8 }}>
                <div className="label" style={{ margin: 0 }}>Item Discount (Optional)</div>
                <div style={{ display: 'grid', gridTemplateColumns: 'repeat(3, minmax(0, 1fr))', gap: 6 }}>
                  <button
                    type="button"
                    className={`chip ${bulkDiscMode === 'pct' ? 'active' : ''}`}
                    style={{ justifyContent: 'center' }}
                    onClick={() => {
                      if (bulkDiscMode !== 'pct') {
                        setBulkDiscMode('pct');
                        setBulkDiscStr('');
                      }
                    }}
                  >
                    % Off
                  </button>
                  <button
                    type="button"
                    className={`chip ${bulkDiscMode === 'total' ? 'active' : ''}`}
                    style={{ justifyContent: 'center' }}
                    onClick={() => {
                      if (bulkDiscMode !== 'total') {
                        setBulkDiscMode('total');
                        setBulkDiscStr('');
                      }
                    }}
                  >
                    {cur} Total
                  </button>
                  <button
                    type="button"
                    className={`chip ${bulkDiscMode === 'unit' ? 'active' : ''}`}
                    style={{ justifyContent: 'center' }}
                    onClick={() => {
                      if (bulkDiscMode !== 'unit') {
                        setBulkDiscMode('unit');
                        setBulkDiscStr('');
                      }
                    }}
                  >
                    {cur}/unit
                  </button>
                </div>
                <div className="chip-bar">
                  {discPresets.map((dp) => {
                    const isActive =
                      dp.v === ''
                        ? bulkDiscStr.trim() === '' || Number(bulkDiscStr) === 0
                        : bulkDiscStr === dp.v;
                    return (
                      <button
                        key={dp.label}
                        type="button"
                        className={`chip ${isActive ? 'active' : ''}`}
                        onClick={() => setBulkDiscStr(dp.v)}
                      >
                        {dp.label}
                      </button>
                    );
                  })}
                </div>
                <input
                  className="input tnum"
                  type="number"
                  step="0.01"
                  min={0}
                  inputMode="decimal"
                  placeholder={
                    bulkDiscMode === 'pct'
                      ? 'Discount % (e.g. 5)'
                      : bulkDiscMode === 'total'
                        ? `Total item discount (${cur})`
                        : `Discount per ${itemUnit} (${cur})`
                  }
                  value={bulkDiscStr}
                  onChange={(e) => setBulkDiscStr(e.target.value)}
                  onKeyDown={(e) => {
                    if (e.key === 'Enter') applyBulkSave();
                  }}
                />
              </div>

              {/* Live Breakdown Box */}
              {parsedQty > 0 && (
                <div
                  style={{
                    background: 'var(--surface-2, rgba(37,99,235,0.08))',
                    border: '1px solid rgba(37,99,235,0.22)',
                    borderRadius: 12,
                    padding: '10px 12px',
                    display: 'flex',
                    flexDirection: 'column',
                    gap: 4,
                  }}
                >
                  <div className="row-between" style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>
                    <span>
                      {formatQty(parsedQty)} {itemUnit} × {formatMoney(effectiveUnitPrice, cur)}
                    </span>
                    <span className="tnum" style={{ fontWeight: 700, color: 'var(--text)' }}>
                      {formatMoney(grossCents, cur)}
                    </span>
                  </div>
                  {computedDiscountCents > 0 && (
                    <div className="row-between" style={{ fontSize: 12.5, color: '#059669', fontWeight: 800 }}>
                      <span>Item Discount</span>
                      <span className="tnum">-{formatMoney(computedDiscountCents, cur)}</span>
                    </div>
                  )}
                  <div className="divider" style={{ margin: '3px 0' }} />
                  <div className="row-between" style={{ alignItems: 'center' }}>
                    <span style={{ fontSize: 14, fontWeight: 800 }}>Line Total</span>
                    <span className="tnum" style={{ fontSize: 18, fontWeight: 900, color: 'var(--blue)' }}>
                      {formatMoney(netLineTotal, cur)}
                    </span>
                  </div>
                </div>
              )}

              <div className="row" style={{ gap: 8 }}>
                {hasExisting && (
                  <button
                    type="button"
                    className="btn btn-outline"
                    style={{ flex: 1, color: 'var(--rose)' }}
                    onClick={applyBulkRemove}
                  >
                    Remove
                  </button>
                )}
                <button
                  type="button"
                  className="btn btn-primary"
                  style={{ flex: 1.8, height: 46, fontWeight: 800 }}
                  disabled={parsedQty <= 0}
                  onClick={applyBulkSave}
                >
                  {hasExisting
                    ? `Update • ${formatMoney(netLineTotal, cur)}`
                    : `Add • ${formatMoney(netLineTotal, cur)}`}
                </button>
              </div>
            </div>
          </div>
        );
      })()}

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

      {/* HELD BILLS RESUME MODAL */}
      {showHeldModal && (
        <div className="modal-backdrop" onClick={() => setShowHeldModal(false)}>
          <div className="modal-sheet col" onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <div style={{ fontWeight: 800, fontSize: 17 }}>Held Bills ({heldBills.length})</div>
              <button className="btn btn-outline btn-sm" onClick={() => setShowHeldModal(false)}><X size={16} /></button>
            </div>
            {heldBills.length === 0 ? (
              <div style={{ textAlign: 'center', padding: 20, color: 'var(--text-subtle)' }}>No held bills.</div>
            ) : (
              heldBills.map((hb) => {
                const hbTotal = hb.cart.reduce((s, l) => s + Math.round(l.qty * l.unitPriceCents - l.discountCents), 0);
                return (
                  <div key={hb.id} className="card row-between">
                    <div>
                      <div style={{ fontWeight: 800 }}>{hb.label}</div>
                      <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                        {hb.cart.length} items • {formatMoney(hbTotal, cur)} • {formatDateTime(hb.createdAt)}
                      </div>
                    </div>
                    <div className="row" style={{ gap: 6 }}>
                      <button
                        className="btn btn-primary btn-sm"
                        onClick={() => {
                          setCart(hb.cart);
                          setSelectedCustomerId(hb.customerId);
                          setBillDiscountStr(hb.billDiscount);
                          persistHeld(heldBills.filter((x) => x.id !== hb.id));
                          setShowHeldModal(false);
                          onNotify('Resumed held bill ✓');
                        }}
                      >
                        Resume
                      </button>
                      <button
                        className="btn btn-outline btn-sm"
                        style={{ color: 'var(--rose)' }}
                        onClick={() => persistHeld(heldBills.filter((x) => x.id !== hb.id))}
                      >
                        <Trash2 size={13} />
                      </button>
                    </div>
                  </div>
                );
              })
            )}
          </div>
        </div>
      )}

      {/* MANUAL / CUSTOM ITEM MODAL */}
      {showManualModal && (
        <div className="modal-backdrop" onClick={() => setShowManualModal(false)}>
          <div className="modal-sheet col" onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <div style={{ fontWeight: 800, fontSize: 17 }}>Add Custom / Manual Item</div>
              <button className="btn btn-outline btn-sm" onClick={() => setShowManualModal(false)}><X size={16} /></button>
            </div>
            <div>
              <label className="label">Item Name *</label>
              <input className="input" placeholder="e.g. Delivery / Loose Item" value={manualName} onChange={(e) => setManualName(e.target.value)} />
            </div>
            <div className="grid-2">
              <div>
                <label className="label">Unit Price ({cur}) *</label>
                <input className="input tnum" type="number" step="0.01" placeholder="250" value={manualPrice} onChange={(e) => setManualPrice(e.target.value)} />
              </div>
              <div>
                <label className="label">Qty</label>
                <input className="input tnum" type="number" step="0.01" value={manualQty} onChange={(e) => setManualQty(e.target.value)} />
              </div>
            </div>
            <button
              className="btn btn-primary"
              onClick={() => {
                const priceCents = toCents(manualPrice);
                const qty = Math.max(0.01, parseFloat(manualQty) || 1);
                if (!manualName.trim() || priceCents <= 0) {
                  onNotify('Enter item name and price');
                  return;
                }
                setCart((prev) => [
                  ...prev,
                  {
                    productId: makeId('man'),
                    name: manualName.trim(),
                    barcode: '',
                    unit: 'pcs',
                    qty,
                    purchasePriceCents: 0,
                    unitPriceCents: priceCents,
                    discountCents: 0,
                  },
                ]);
                setShowManualModal(false);
                onNotify(`Added ${manualName.trim()} ✓`);
              }}
            >
              Add to Bill
            </button>
          </div>
        </div>
      )}
    </>
  );
};
