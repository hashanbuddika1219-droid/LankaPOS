import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  setDoc,
  updateDoc,
  writeBatch,
} from 'firebase/firestore';
import type { User } from 'firebase/auth';
import {
  APP_VERSION,
  ERP_APP_VERSION,
  db,
  handleFirestoreError,
  isSuperAdminEmail,
  OperationType,
} from './firebase';
import { resolveBusinessProfile } from './businessProfiles';
import type {
  AuditLogDoc,
  BatchDoc,
  BranchDoc,
  CartItem,
  CashDrawerEntryDoc,
  CustomerDoc,
  ExpenseDoc,
  GlobalAppConfigDoc,
  ProductDoc,
  PurchaseDoc,
  RegisteredShopDoc,
  ReturnDoc,
  SaleDoc,
  ShopDoc,
  StaffDoc,
  StockTransferDoc,
  SupplierDoc,
} from './types';
import { detectDeviceLabel, generateEan13, makeId } from './utils';
import { encodeSaleItemsNote, findMatchingProductDoc, resolveReceiptItems } from './saleItemsCodec';

/** Deterministic primary shop ID matching Android AccountIsolation.primaryShopIdForUid(uid). */
export function primaryShopIdForUid(uid: string): string {
  const safe = uid.trim().replace(/[^A-Za-z0-9_-]/g, '').slice(0, 24);
  return safe ? `shop_u_${safe}` : 'default_shop';
}

export function stripCollisionShopPrefix(shopId: string): string {
  const m = /^u_[A-Za-z0-9]{1,10}_(.+)$/.exec(shopId.trim());
  return m?.[1] || shopId.trim();
}

export function getStoredActiveShopIdForUid(uid: string): string {
  if (!uid) return '';
  try {
    return localStorage.getItem(`billqiva_active_shop_${uid}`) || '';
  } catch {
    return '';
  }
}

export function setStoredActiveShopIdForUid(uid: string, shopId: string): void {
  if (!uid || !shopId) return;
  try {
    localStorage.setItem(`billqiva_active_shop_${uid}`, shopId);
  } catch {
    // ignore
  }
}

/**
 * Resolves the exact existing Firestore shop for a signed-in Gmail account before attaching
 * realtime subcollection listeners — ensuring Web and Android ALWAYS open the same shop
 * for the same Gmail without ever creating duplicate empty `default_shop` profiles.
 */
export async function resolveUserActiveShop(
  uid: string,
  displayName?: string | null,
  fallbackBusinessType = 'Grocery & Retail'
): Promise<{ shopId: string; shop: ShopDoc; shops: ShopDoc[] }> {
  const remembered = getStoredActiveShopIdForUid(uid);
  const [shopsSnap, regSnap] = await Promise.all([
    getDocs(collection(db, 'users', uid, 'shops')).catch(() => null),
    getDoc(doc(db, 'registered_shops', uid)).catch(() => null),
  ]);

  const remoteShops: ShopDoc[] = shopsSnap
    ? shopsSnap.docs.map((d) => {
        const data = d.data() as ShopDoc;
        return { ...data, id: data.id || d.id, ownerUid: uid };
      })
    : [];

  const registryShopIdRaw = regSnap?.exists() ? String((regSnap.data() as RegisteredShopDoc)?.shopId || '').trim() : '';
  const registryShopId = registryShopIdRaw ? stripCollisionShopPrefix(registryShopIdRaw) : '';

  if (remoteShops.length > 0) {
    const byId = new Map(remoteShops.map((s) => [s.id, s]));
    const byStripped = new Map(remoteShops.map((s) => [stripCollisionShopPrefix(s.id), s]));
    const sortedByRecent = [...remoteShops].sort((a, b) => (b.updatedAt || 0) - (a.updatedAt || 0));

    const picked =
      (remembered ? byId.get(remembered) : undefined) ||
      (registryShopId ? byId.get(registryShopId) || byStripped.get(registryShopId) : undefined) ||
      sortedByRecent[0];

    setStoredActiveShopIdForUid(uid, picked.id);
    return { shopId: picked.id, shop: picked, shops: sortedByRecent };
  }

  // Truly brand-new Gmail account with zero remote shops -> create deterministic shop matching Android
  const freshId = registryShopId || primaryShopIdForUid(uid);
  const freshShop: ShopDoc = {
    ...buildDefaultShop(uid, displayName, freshId),
    businessType: fallbackBusinessType || 'Grocery & Retail',
  };
  await saveShopDoc(uid, freshShop).catch(() => {});
  setStoredActiveShopIdForUid(uid, freshShop.id);
  return { shopId: freshShop.id, shop: freshShop, shops: [freshShop] };
}

export function buildDefaultShop(uid: string, label?: string | null, shopId = 'default_shop'): ShopDoc {
  const now = Date.now();
  return {
    id: shopId,
    name: label ? label : 'My BILLQIVA Shop',
    businessType: 'Grocery & Retail',
    address: '',
    phone: '',
    brn: '',
    tin: '',
    currency: 'LKR',
    timeZone: 'Asia/Colombo',
    invoicePrefix: 'INV',
    lastBillNumber: 0,
    taxEnabled: false,
    taxRate: 0,
    ownerUid: uid,
    updatedAt: now,
    headerNote: '',
    headerAlign: 'CENTER',
    logoSize: 'MEDIUM',
    receiptFontSize: 'NORMAL',
    receiptFooter: 'Thank you! Come again.',
    paperWidthMm: 58,
    showLogo: true,
    showAddress: true,
    showPhone: true,
    showBrn: true,
    showTin: true,
    showDateTime: true,
    showCashier: true,
    showCustomer: true,
    showDiscounts: true,
    showPaymentBreakdown: true,
    showBarcode: false,
    showAppBranding: true,
  };
}

export async function deleteShopDoc(uid: string, shopId: string): Promise<void> {
  const path = `users/${uid}/shops/${shopId}`;
  try {
    await deleteDoc(doc(db, 'users', uid, 'shops', shopId));
  } catch (err) {
    handleFirestoreError(err, OperationType.DELETE, path);
  }
}

export async function saveShopDoc(uid: string, shop: ShopDoc): Promise<void> {
  const path = `users/${uid}/shops/${shop.id}`;
  const safePaper: 58 | 80 = shop.paperWidthMm === 80 ? 80 : 58;
  const payload: ShopDoc = {
    id: shop.id,
    name: (shop.name || 'My ZELVO Shop').trim().slice(0, 160),
    businessType: (shop.businessType || 'Grocery / Retail').slice(0, 100),
    address: (shop.address || '').slice(0, 400),
    phone: (shop.phone || '').slice(0, 40),
    brn: (shop.brn || '').slice(0, 80),
    tin: (shop.tin || '').slice(0, 80),
    currency: (shop.currency || 'LKR').slice(0, 10),
    timeZone: (shop.timeZone || 'Asia/Colombo').slice(0, 64),
    invoicePrefix: (shop.invoicePrefix || 'INV').trim().slice(0, 20) || 'INV',
    lastBillNumber: Math.max(0, Math.round(shop.lastBillNumber || 0)),
    taxEnabled: Boolean(shop.taxEnabled),
    taxRate: Math.min(100, Math.max(0, Number(shop.taxRate) || 0)),
    ownerUid: uid,
    updatedAt: Date.now(),
    headerNote: (shop.headerNote || '').slice(0, 200),
    headerAlign: shop.headerAlign === 'LEFT' ? 'LEFT' : 'CENTER',
    logoSize: ['SMALL', 'MEDIUM', 'LARGE'].includes(shop.logoSize) ? shop.logoSize : 'MEDIUM',
    receiptFontSize: ['COMPACT', 'NORMAL', 'LARGE'].includes(shop.receiptFontSize)
      ? shop.receiptFontSize
      : 'NORMAL',
    receiptFooter: (shop.receiptFooter || '').slice(0, 500),
    paperWidthMm: safePaper,
    showLogo: Boolean(shop.showLogo),
    showAddress: Boolean(shop.showAddress),
    showPhone: Boolean(shop.showPhone),
    showBrn: Boolean(shop.showBrn),
    showTin: Boolean(shop.showTin),
    showDateTime: Boolean(shop.showDateTime),
    showCashier: Boolean(shop.showCashier),
    showCustomer: Boolean(shop.showCustomer),
    showDiscounts: Boolean(shop.showDiscounts),
    showPaymentBreakdown: Boolean(shop.showPaymentBreakdown),
    showBarcode: Boolean(shop.showBarcode),
    showAppBranding: Boolean(shop.showAppBranding),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shop.id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, path);
  }
}

export async function saveProductDoc(uid: string, shopId: string, product: ProductDoc): Promise<void> {
  const id = product.id || makeId('prd');
  const path = `users/${uid}/shops/${shopId}/products/${id}`;
  const payload: ProductDoc = {
    id,
    shopId,
    ownerUid: uid,
    name: product.name.trim().slice(0, 200),
    barcode: (product.barcode || '').trim().slice(0, 128),
    extraBarcodes: (product.extraBarcodes || '').slice(0, 1000),
    sku: (product.sku || '').trim().slice(0, 128),
    category: (product.category || 'General').trim().slice(0, 100) || 'General',
    brand: (product.brand || '').trim().slice(0, 100),
    unit: (product.unit || 'pcs').trim().slice(0, 40) || 'pcs',
    purchasePriceCents: Math.max(0, Math.round(product.purchasePriceCents || 0)),
    sellingPriceCents: Math.max(0, Math.round(product.sellingPriceCents || 0)),
    wholesalePriceCents: Math.max(0, Math.round(product.wholesalePriceCents || 0)),
    wholesaleMinQty: Math.max(0, Number(product.wholesaleMinQty) || 0),
    stockQty: Number.isFinite(product.stockQty) ? product.stockQty : 0,
    minStock: Math.max(0, Number(product.minStock) || 0),
    soldCount: Math.max(0, Number(product.soldCount) || 0),
    batchNumber: (product.batchNumber || '').slice(0, 100),
    expiryDateMillis: product.expiryDateMillis ?? null,
    isFavorite: Boolean(product.isFavorite),
    isDeleted: Boolean(product.isDeleted),
    updatedAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'products', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, path);
  }
}

export async function generateMissingBarcodesBatch(
  uid: string,
  shopId: string,
  products: ProductDoc[]
): Promise<number> {
  const targets = products.filter((p) => !p.isDeleted && !p.barcode.trim());
  if (targets.length === 0) return 0;
  const now = Date.now();
  const batch = writeBatch(db);
  targets.slice(0, 400).forEach((p, idx) => {
    const updated: ProductDoc = {
      ...p,
      ownerUid: uid,
      shopId,
      barcode: generateEan13(now + idx * 17),
      updatedAt: now,
    };
    batch.set(doc(db, 'users', uid, 'shops', shopId, 'products', p.id), updated);
  });
  try {
    await batch.commit();
    return Math.min(targets.length, 400);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shopId}/products`);
  }
}

export async function bulkImportProductsBatch(
  uid: string,
  shopId: string,
  existingProducts: ProductDoc[],
  drafts: Array<{
    name: string;
    barcode: string;
    sku: string;
    category: string;
    brand: string;
    unit: string;
    purchasePriceCents: number;
    sellingPriceCents: number;
    wholesalePriceCents: number;
    stockQty: number;
    minStock: number;
  }>
): Promise<number> {
  if (drafts.length === 0) return 0;
  const now = Date.now();
  const active = existingProducts.filter((p) => !p.isDeleted);
  const byBarcode = new Map<string, ProductDoc>();
  const bySku = new Map<string, ProductDoc>();
  const byName = new Map<string, ProductDoc>();
  active.forEach((p) => {
    if (p.barcode.trim()) byBarcode.set(p.barcode.trim().toLowerCase(), p);
    if (p.sku.trim()) bySku.set(p.sku.trim().toLowerCase(), p);
    byName.set(p.name.trim().toLowerCase(), p);
  });

  const payloads: ProductDoc[] = drafts.map((d) => {
    const match =
      (d.barcode.trim() ? byBarcode.get(d.barcode.trim().toLowerCase()) : undefined) ||
      (d.sku.trim() ? bySku.get(d.sku.trim().toLowerCase()) : undefined) ||
      byName.get(d.name.trim().toLowerCase());
    const id = match?.id || makeId('prd');
    return {
      id,
      shopId,
      ownerUid: uid,
      name: d.name.trim().slice(0, 160),
      barcode: d.barcode.trim().slice(0, 80),
      extraBarcodes: match?.extraBarcodes || '',
      sku: d.sku.trim().slice(0, 80),
      category: (d.category || 'General').trim().slice(0, 80) || 'General',
      brand: (d.brand || '').trim().slice(0, 80),
      unit: (d.unit || 'pcs').trim().slice(0, 24) || 'pcs',
      purchasePriceCents: Math.max(0, Math.round(d.purchasePriceCents || 0)),
      sellingPriceCents: Math.max(0, Math.round(d.sellingPriceCents || 0)),
      wholesalePriceCents: Math.max(0, Math.round(d.wholesalePriceCents || 0)),
      wholesaleMinQty: match?.wholesaleMinQty || 0,
      stockQty: Number.isFinite(d.stockQty) ? d.stockQty : 0,
      minStock: Math.max(0, Number(d.minStock) || 5),
      soldCount: match?.soldCount || 0,
      batchNumber: match?.batchNumber || '',
      expiryDateMillis: match?.expiryDateMillis ?? null,
      isFavorite: Boolean(match?.isFavorite),
      isDeleted: false,
      updatedAt: now,
    };
  });

  const CHUNK = 350;
  try {
    for (let i = 0; i < payloads.length; i += CHUNK) {
      const slice = payloads.slice(i, i + CHUNK);
      const batch = writeBatch(db);
      slice.forEach((p) => {
        batch.set(doc(db, 'users', uid, 'shops', shopId, 'products', p.id), p);
      });
      await batch.commit();
    }
    return payloads.length;
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shopId}/products`);
  }
}

export async function saveCustomerDoc(uid: string, shopId: string, customer: CustomerDoc): Promise<void> {
  const id = customer.id || makeId('cus');
  const path = `users/${uid}/shops/${shopId}/customers/${id}`;
  const payload: CustomerDoc = {
    id,
    shopId,
    ownerUid: uid,
    name: customer.name.trim().slice(0, 160),
    phone: (customer.phone || '').trim().slice(0, 40),
    address: (customer.address || '').trim().slice(0, 400),
    creditLimitCents: Math.max(0, Math.round(customer.creditLimitCents || 0)),
    discountPercent: Math.min(100, Math.max(0, Number(customer.discountPercent) || 0)),
    totalPurchasesCents: Math.max(0, Math.round(customer.totalPurchasesCents || 0)),
    totalPaidCents: Math.max(0, Math.round(customer.totalPaidCents || 0)),
    outstandingCents: Math.max(0, Math.round(customer.outstandingCents || 0)),
    isDeleted: Boolean(customer.isDeleted),
    updatedAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'customers', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, path);
  }
}

export async function recordSaleAtomic(
  uid: string,
  shop: ShopDoc,
  cart: CartItem[],
  productsMap: Map<string, ProductDoc>,
  customer: CustomerDoc | null,
  paymentMethod: SaleDoc['paymentMethod'],
  cashPaidCents: number,
  cardPaidCents: number,
  bankPaidCents: number,
  billDiscountCents: number,
  cashierName: string,
  branchName = 'Main'
): Promise<SaleDoc> {
  const now = Date.now();
  const nextBillNo = Math.max(0, Math.round(shop.lastBillNumber || 0)) + 1;
  const datePart = new Date(now).toISOString().slice(2, 10).replace(/-/g, '');
  const invoiceNumber = `${(shop.invoicePrefix || 'INV').trim() || 'INV'}-${datePart}-${String(nextBillNo).padStart(4, '0')}`;

  const subtotalCents = cart.reduce((s, l) => s + Math.round(l.qty * l.unitPriceCents), 0);
  const itemDiscountCents = cart.reduce((s, l) => s + Math.max(0, Math.round(l.discountCents)), 0);
  const afterItem = Math.max(0, subtotalCents - itemDiscountCents);
  const safeBillDisc = Math.min(afterItem, Math.max(0, Math.round(billDiscountCents)));
  const taxable = Math.max(0, afterItem - safeBillDisc);
  const taxCents = shop.taxEnabled ? Math.round((taxable * (shop.taxRate || 0)) / 100) : 0;
  const grandTotalCents = Math.max(0, taxable + taxCents);
  const totalCostCents = cart.reduce((s, l) => s + Math.round(l.qty * l.purchasePriceCents), 0);
  const profitCents = taxable - totalCostCents;

  const tenderedTotal = Math.max(0, Math.round(cashPaidCents)) + Math.max(0, Math.round(cardPaidCents)) + Math.max(0, Math.round(bankPaidCents));
  const paidAmountCents = Math.min(grandTotalCents, tenderedTotal);
  const creditAmountCents = Math.max(0, grandTotalCents - paidAmountCents);
  const changeAmountCents = Math.max(0, tenderedTotal - grandTotalCents);

  const status: SaleDoc['status'] =
    creditAmountCents <= 0 ? 'COMPLETED' : paidAmountCents > 0 ? 'PARTIAL' : 'CREDIT';

  const itemSummary = encodeSaleItemsNote(cart);

  const saleId = makeId('sal');
  const sale: SaleDoc = {
    id: saleId,
    shopId: shop.id,
    ownerUid: uid,
    invoiceNumber,
    status,
    customerId: customer?.id ?? '',
    customerName: customer?.name ?? '',
    cashierName: (cashierName || 'Owner').slice(0, 120),
    branchName: (branchName || 'Main').slice(0, 120),
    subtotalCents,
    itemDiscountCents,
    billDiscountCents: safeBillDisc,
    taxCents,
    grandTotalCents,
    totalCostCents,
    profitCents,
    returnedTotalCents: 0,
    paymentMethod,
    cashPaidCents: Math.max(0, Math.round(cashPaidCents)),
    cardPaidCents: Math.max(0, Math.round(cardPaidCents)),
    bankPaidCents: Math.max(0, Math.round(bankPaidCents)),
    paidAmountCents,
    creditAmountCents,
    changeAmountCents,
    notes: itemSummary,
    createdAt: now,
    updatedAt: now,
  };

  const batch = writeBatch(db);
  batch.set(doc(db, 'users', uid, 'shops', shop.id, 'sales', saleId), sale);

  const updatedShop: ShopDoc = { ...shop, lastBillNumber: nextBillNo, ownerUid: uid, updatedAt: now };
  batch.set(doc(db, 'users', uid, 'shops', shop.id), updatedShop);

  for (const line of cart) {
    const existing = productsMap.get(line.productId);
    if (existing) {
      const updatedProd: ProductDoc = {
        ...existing,
        ownerUid: uid,
        shopId: shop.id,
        stockQty: Math.round((existing.stockQty - line.qty) * 1000) / 1000,
        soldCount: Math.round((existing.soldCount + line.qty) * 1000) / 1000,
        updatedAt: now,
      };
      batch.set(doc(db, 'users', uid, 'shops', shop.id, 'products', existing.id), updatedProd);
    }
  }

  if (customer) {
    const updatedCustomer: CustomerDoc = {
      ...customer,
      ownerUid: uid,
      shopId: shop.id,
      totalPurchasesCents: Math.round(customer.totalPurchasesCents + grandTotalCents),
      totalPaidCents: Math.round(customer.totalPaidCents + paidAmountCents),
      outstandingCents: Math.round(customer.outstandingCents + creditAmountCents),
      updatedAt: now,
    };
    batch.set(doc(db, 'users', uid, 'shops', shop.id, 'customers', customer.id), updatedCustomer);
  }

  try {
    await batch.commit();
    return sale;
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shop.id}/sales/${saleId}`);
  }
}

export async function recordReturnForSale(
  uid: string,
  shopId: string,
  sale: SaleDoc,
  refundCents: number,
  reason: string,
  actorName: string,
  cancelBill: boolean,
  products: ProductDoc[] = [],
  customers: CustomerDoc[] = [],
  returnedItems?: { productId?: string; name: string; barcode?: string; qty: number }[]
): Promise<{ restoredUnits: number }> {
  if (sale.status === 'CANCELLED' || sale.status === 'RETURNED') {
    return { restoredUnits: 0 };
  }
  const now = Math.max(Date.now(), sale.createdAt);
  const remainingRefundable = Math.max(0, sale.grandTotalCents - sale.returnedTotalCents);
  const safeRefund = cancelBill
    ? remainingRefundable
    : Math.min(remainingRefundable, Math.max(0, Math.round(refundCents)));
  const newReturnedTotal = Math.min(sale.grandTotalCents, sale.returnedTotalCents + safeRefund);
  const nextStatus: SaleDoc['status'] = cancelBill
    ? 'CANCELLED'
    : newReturnedTotal >= sale.grandTotalCents - 1
    ? 'RETURNED'
    : 'PARTIAL_RETURN';

  const retId = makeId('ret');
  const retDoc: ReturnDoc = {
    id: retId,
    shopId,
    ownerUid: uid,
    saleId: sale.id,
    invoiceNumber: sale.invoiceNumber,
    refundCents: safeRefund,
    isExchange: false,
    reason: (reason || 'Customer return').trim().slice(0, 500),
    actorName: (actorName || 'Owner').slice(0, 120),
    createdAt: now,
  };

  const updatedSale: SaleDoc = {
    ...sale,
    ownerUid: uid,
    shopId,
    status: nextStatus,
    returnedTotalCents: cancelBill ? sale.grandTotalCents : newReturnedTotal,
    updatedAt: now,
  };

  // Resolve items to add back to inventory stock (explicitly selected items or all items from sale.notes)
  const linesToRestore =
    returnedItems && returnedItems.length > 0
      ? returnedItems
      : cancelBill || newReturnedTotal >= sale.grandTotalCents - 1
      ? resolveReceiptItems(sale, [], products).map((it) => ({
          productId: it.productId,
          name: it.name,
          barcode: it.barcode,
          qty: it.qty,
        }))
      : [];

  const restoreByProductId = new Map<string, { product: ProductDoc; qty: number }>();
  let restoredUnits = 0;
  for (const line of linesToRestore) {
    const q = Number(line.qty) || 0;
    if (q <= 0.0001) continue;
    const matched = findMatchingProductDoc(line, products);
    if (!matched) continue;
    const prev = restoreByProductId.get(matched.id);
    if (prev) {
      prev.qty += q;
    } else {
      restoreByProductId.set(matched.id, { product: matched, qty: q });
    }
    restoredUnits += q;
  }

  const batch = writeBatch(db);
  batch.set(doc(db, 'users', uid, 'shops', shopId, 'returns', retId), retDoc);
  batch.set(doc(db, 'users', uid, 'shops', shopId, 'sales', sale.id), updatedSale);

  restoreByProductId.forEach(({ product, qty }) => {
    const updatedProduct: ProductDoc = {
      ...product,
      ownerUid: uid,
      shopId,
      stockQty: Math.min(100_000_000, Math.max(-100_000_000, Number(product.stockQty || 0) + qty)),
      soldCount: Math.max(0, Number(product.soldCount || 0) - qty),
      updatedAt: now,
    };
    batch.set(doc(db, 'users', uid, 'shops', shopId, 'products', product.id), updatedProduct);
  });

  // Also reduce customer credit balance if this was a credit / partial bill
  if (sale.customerId && sale.creditAmountCents > 0 && safeRefund > 0) {
    const cust = customers.find((c) => c.id === sale.customerId && !c.isDeleted);
    if (cust) {
      const reduceDue = Math.min(safeRefund, sale.creditAmountCents, cust.outstandingCents);
      if (reduceDue > 0) {
        const updatedCustomer: CustomerDoc = {
          ...cust,
          ownerUid: uid,
          shopId,
          outstandingCents: Math.max(0, Math.round(cust.outstandingCents - reduceDue)),
          updatedAt: now,
        };
        batch.set(doc(db, 'users', uid, 'shops', shopId, 'customers', cust.id), updatedCustomer);
      }
    }
  }

  try {
    await batch.commit();
    await appendAuditLogDoc(
      uid,
      shopId,
      actorName,
      cancelBill ? 'CANCEL_BILL' : 'RETURN_BILL',
      `${sale.invoiceNumber}: ${reason || 'Return'}${restoredUnits > 0 ? ` (+${restoredUnits} stock restored)` : ''}`
    );
    return { restoredUnits };
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shopId}/returns/${retId}`);
    return { restoredUnits: 0 };
  }
}

export async function addExpenseDoc(
  uid: string,
  shopId: string,
  category: ExpenseDoc['category'],
  description: string,
  amountCents: number,
  actorName: string,
  deductFromDrawer = true
): Promise<void> {
  const id = makeId('exp');
  const path = `users/${uid}/shops/${shopId}/expenses/${id}`;
  const payload: ExpenseDoc = {
    id,
    shopId,
    ownerUid: uid,
    category,
    description: description.trim().slice(0, 500),
    amountCents: Math.max(0, Math.round(amountCents)),
    deductFromDrawer: Boolean(deductFromDrawer),
    actorName: (actorName || 'Owner').slice(0, 120),
    createdAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'expenses', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.CREATE, path);
  }
}

export async function deleteExpenseDoc(uid: string, shopId: string, expenseId: string): Promise<void> {
  try {
    await deleteDoc(doc(db, 'users', uid, 'shops', shopId, 'expenses', expenseId));
  } catch (err) {
    handleFirestoreError(err, OperationType.DELETE, `users/${uid}/shops/${shopId}/expenses/${expenseId}`);
  }
}

export async function addCashDrawerEntryDoc(
  uid: string,
  shopId: string,
  sessionId: string,
  type: CashDrawerEntryDoc['type'],
  amountCents: number,
  reason: string,
  actorName: string
): Promise<void> {
  const id = makeId('drw');
  const payload: CashDrawerEntryDoc = {
    id,
    shopId,
    ownerUid: uid,
    sessionId: sessionId.slice(0, 128),
    type,
    amountCents: Math.max(0, Math.round(amountCents)),
    reason: (reason || type).trim().slice(0, 500),
    actorName: (actorName || 'Owner').slice(0, 120),
    createdAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'cashDrawerEntries', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.CREATE, `users/${uid}/shops/${shopId}/cashDrawerEntries/${id}`);
  }
}

export async function saveSupplierDoc(uid: string, shopId: string, supplier: SupplierDoc): Promise<void> {
  const id = supplier.id || makeId('sup');
  const payload: SupplierDoc = {
    id,
    shopId,
    ownerUid: uid,
    name: supplier.name.trim().slice(0, 160),
    phone: (supplier.phone || '').trim().slice(0, 40),
    address: (supplier.address || '').trim().slice(0, 400),
    totalPurchasedCents: Math.max(0, Math.round(supplier.totalPurchasedCents || 0)),
    totalPaidCents: Math.max(0, Math.round(supplier.totalPaidCents || 0)),
    outstandingCents: Math.max(0, Math.round(supplier.outstandingCents || 0)),
    isDeleted: Boolean(supplier.isDeleted),
    updatedAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'suppliers', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shopId}/suppliers/${id}`);
  }
}

export async function createPurchaseOrderDoc(
  uid: string,
  shopId: string,
  supplier: SupplierDoc,
  totalCents: number,
  paidCents: number,
  notes: string,
  receiveProduct?: { product: ProductDoc; qty: number; costCents: number } | null
): Promise<void> {
  const now = Date.now();
  const id = makeId('po');
  const safeTotal = Math.max(0, Math.round(totalCents));
  const safePaid = Math.min(safeTotal, Math.max(0, Math.round(paidCents)));
  const safeDue = Math.max(0, safeTotal - safePaid);
  const poNumber = `PO-${new Date(now).toISOString().slice(2, 10).replace(/-/g, '')}-${String(now % 10000).padStart(4, '0')}`;

  const po: PurchaseDoc = {
    id,
    shopId,
    ownerUid: uid,
    branchId: 'main',
    purchaseNumber: poNumber,
    supplierId: supplier.id,
    supplierName: supplier.name.slice(0, 160),
    status: 'CONFIRMED',
    totalCents: safeTotal,
    discountCents: 0,
    paidCents: safePaid,
    outstandingCents: safeDue,
    notes: notes.trim().slice(0, 1000),
    createdAt: now,
    updatedAt: now,
  };

  const batch = writeBatch(db);
  batch.set(doc(db, 'users', uid, 'shops', shopId, 'purchases', id), po);
  batch.set(doc(db, 'users', uid, 'shops', shopId, 'suppliers', supplier.id), {
    ...supplier,
    ownerUid: uid,
    shopId,
    totalPurchasedCents: supplier.totalPurchasedCents + safeTotal,
    totalPaidCents: supplier.totalPaidCents + safePaid,
    outstandingCents: supplier.outstandingCents + safeDue,
    updatedAt: now,
  });
  if (receiveProduct && receiveProduct.qty > 0) {
    const p = receiveProduct.product;
    batch.set(doc(db, 'users', uid, 'shops', shopId, 'products', p.id), {
      ...p,
      ownerUid: uid,
      shopId,
      stockQty: Math.round((p.stockQty + receiveProduct.qty) * 1000) / 1000,
      purchasePriceCents: receiveProduct.costCents > 0 ? Math.round(receiveProduct.costCents) : p.purchasePriceCents,
      updatedAt: now,
    });
  }
  try {
    await batch.commit();
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shopId}/purchases/${id}`);
  }
}

export async function saveBranchDoc(uid: string, shopId: string, branch: BranchDoc): Promise<void> {
  const id = branch.id || makeId('brn');
  const payload: BranchDoc = {
    id,
    shopId,
    ownerUid: uid,
    name: branch.name.trim().slice(0, 120),
    address: (branch.address || '').trim().slice(0, 400),
    phone: (branch.phone || '').trim().slice(0, 40),
    isDefault: Boolean(branch.isDefault),
    updatedAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'branches', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shopId}/branches/${id}`);
  }
}

export async function deleteBranchDoc(uid: string, shopId: string, branchId: string): Promise<void> {
  try {
    await deleteDoc(doc(db, 'users', uid, 'shops', shopId, 'branches', branchId));
  } catch (err) {
    handleFirestoreError(err, OperationType.DELETE, `users/${uid}/shops/${shopId}/branches/${branchId}`);
  }
}

export async function createStockTransferDoc(
  uid: string,
  shopId: string,
  fromBranch: BranchDoc,
  toBranch: BranchDoc,
  product: ProductDoc,
  qty: number,
  notes: string,
  actorName: string
): Promise<void> {
  const id = makeId('trf');
  const payload: StockTransferDoc = {
    id,
    shopId,
    ownerUid: uid,
    fromBranchId: fromBranch.id,
    fromBranchName: fromBranch.name.slice(0, 120),
    toBranchId: toBranch.id,
    toBranchName: toBranch.name.slice(0, 120),
    productId: product.id,
    productName: product.name.slice(0, 200),
    qty: Math.max(0.001, Number(qty) || 1),
    notes: (notes || '').trim().slice(0, 1000),
    actorName: (actorName || 'Owner').slice(0, 120),
    createdAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'stockTransfers', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.CREATE, `users/${uid}/shops/${shopId}/stockTransfers/${id}`);
  }
}

export async function saveBatchDoc(uid: string, shopId: string, b: BatchDoc): Promise<void> {
  const id = b.id || makeId('bat');
  const payload: BatchDoc = {
    id,
    shopId,
    ownerUid: uid,
    branchId: (b.branchId || 'main').slice(0, 128),
    productId: b.productId.slice(0, 128),
    productName: b.productName.trim().slice(0, 200),
    batchNumber: b.batchNumber.trim().slice(0, 100),
    qty: Math.max(0, Number(b.qty) || 0),
    purchasePriceCents: Math.max(0, Math.round(b.purchasePriceCents || 0)),
    manufacturingDateMillis: b.manufacturingDateMillis ?? null,
    expiryDateMillis: b.expiryDateMillis ?? null,
    updatedAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'batches', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shopId}/batches/${id}`);
  }
}

export async function deleteBatchDoc(uid: string, shopId: string, batchId: string): Promise<void> {
  try {
    await deleteDoc(doc(db, 'users', uid, 'shops', shopId, 'batches', batchId));
  } catch (err) {
    handleFirestoreError(err, OperationType.DELETE, `users/${uid}/shops/${shopId}/batches/${batchId}`);
  }
}

export async function saveStaffDoc(uid: string, shopId: string, st: StaffDoc): Promise<void> {
  const id = st.id || makeId('stf');
  const payload: StaffDoc = {
    id,
    shopId,
    ownerUid: uid,
    name: st.name.trim().slice(0, 120),
    email: (st.email || '').trim().slice(0, 160),
    role: st.role,
    canApplyDiscount: Boolean(st.canApplyDiscount),
    maxDiscountPercent: Math.min(100, Math.max(0, Number(st.maxDiscountPercent) || 0)),
    canOverridePrice: Boolean(st.canOverridePrice),
    canRefundCancel: Boolean(st.canRefundCancel),
    canManageStock: Boolean(st.canManageStock),
    canViewReports: Boolean(st.canViewReports),
    canManageExpenses: Boolean(st.canManageExpenses),
    canManageSettings: Boolean(st.canManageSettings),
    active: Boolean(st.active),
    updatedAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'staff', id), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, `users/${uid}/shops/${shopId}/staff/${id}`);
  }
}

export async function deleteStaffDoc(uid: string, shopId: string, staffId: string): Promise<void> {
  try {
    await deleteDoc(doc(db, 'users', uid, 'shops', shopId, 'staff', staffId));
  } catch (err) {
    handleFirestoreError(err, OperationType.DELETE, `users/${uid}/shops/${shopId}/staff/${staffId}`);
  }
}

export async function appendAuditLogDoc(
  uid: string,
  shopId: string,
  actorName: string,
  action: string,
  details: string
): Promise<void> {
  const id = makeId('aud');
  const payload: AuditLogDoc = {
    id,
    shopId,
    ownerUid: uid,
    actorName: (actorName || 'Owner').slice(0, 120),
    action: action.slice(0, 64),
    details: details.slice(0, 1000),
    createdAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'users', uid, 'shops', shopId, 'auditLogs', id), payload);
  } catch {
    // non-fatal audit log write
  }
}

export async function syncShopRegistryHeartbeat(
  user: User,
  shop: ShopDoc,
  counts: { productCount: number; salesCount: number; todaySalesCents: number; customerCount: number },
  isOnline: boolean,
  pendingRepCode?: string
): Promise<string | null> {
  const uid = user.uid;
  const email = (user.email || '').trim();
  const isAdmin = isSuperAdminEmail(email);
  const regRef = doc(db, 'registered_shops', uid);
  const now = Date.now();
  const cleanPendingCode = (pendingRepCode || '').replace(/\D/g, '').slice(0, 4);
  let pendingSignupName = '';
  try {
    pendingSignupName = (localStorage.getItem('billqiva_pending_signup_name') || '').trim().slice(0, 120);
  } catch {
    // ignore
  }
  const resolvedDisplayName = (user.displayName || pendingSignupName || '').trim().slice(0, 120);
  const resolvedShopName = (
    shop.name && shop.name !== 'My BILLQIVA Shop' && shop.name !== 'My ZELVO Shop'
      ? shop.name
      : resolvedDisplayName || email.split('@')[0] || 'My BILLQIVA Shop'
  )
    .trim()
    .slice(0, 160);
  let linkedNotice: string | null = null;
  try {
    const snap = await getDoc(regRef);
    if (!snap.exists()) {
      let initialStatus: RegisteredShopDoc['status'] = 'ACTIVE';
      if (!isAdmin) {
        const cfgSnap = await getDoc(doc(db, 'app_config', 'global'));
        if (cfgSnap.exists() && cfgSnap.data()?.requireApprovalForNewShops === true) {
          initialStatus = 'PENDING';
        }
      }
      let boundRepCode = '';
      let boundRepName = '';
      if (cleanPendingCode.length === 4 && !isAdmin) {
        const codeSnap = await getDoc(doc(db, 'rep_codes', cleanPendingCode));
        if (codeSnap.exists() && codeSnap.data()?.active === true) {
          boundRepCode = cleanPendingCode;
          boundRepName = String(codeSnap.data()?.repName || `Rep #${cleanPendingCode}`).slice(0, 120);
          linkedNotice = `Linked to Rep: ${boundRepName} (#${boundRepCode}) ✓`;
        }
      }
      const docData: RegisteredShopDoc = {
        uid,
        email,
        displayName: resolvedDisplayName,
        shopId: shop.id,
        shopName: resolvedShopName || 'My BILLQIVA Shop',
        businessType: (shop.businessType || 'Grocery & Retail').slice(0, 100),
        phone: (shop.phone || '').slice(0, 40),
        address: (shop.address || '').slice(0, 400),
        isOnline,
        lastSeenAt: now,
        lastSyncAt: now,
        productCount: Math.max(0, counts.productCount),
        salesCount: Math.max(0, counts.salesCount),
        todaySalesCents: Math.max(0, Math.round(counts.todaySalesCents)),
        customerCount: Math.max(0, counts.customerCount),
        appVersion: `${isAdmin || resolveBusinessProfile(shop.businessType).mode === 'MANUFACTURING_ERP' ? ERP_APP_VERSION : APP_VERSION}-web`,
        deviceModel: detectDeviceLabel().slice(0, 120),
        createdAt: now,
        updatedAt: now,
        status: initialStatus,
        plan: 'FREE',
        expiresAt: null,
        suspendedReason: '',
        adminNotice: '',
        cloudSyncAllowed: true,
        forceSignOutAt: 0,
        repCode: boundRepCode,
        repName: boundRepName,
      };
      await setDoc(regRef, docData);
    } else {
      const existingData = snap.data() || {};
      const existingRepCode = String(existingData.repCode || '');
      const existingCreatedAt = Number(existingData.createdAt || 0);
      const safeUpdated = Math.max(now, existingCreatedAt);
      const existingDisplay = String(existingData.displayName || '').trim();
      const updatePayload: Record<string, unknown> = {
        displayName: (resolvedDisplayName || existingDisplay).slice(0, 120),
        shopId: shop.id,
        shopName: resolvedShopName || 'My BILLQIVA Shop',
        businessType: (shop.businessType || 'Grocery & Retail').slice(0, 100),
        phone: (shop.phone || '').slice(0, 40),
        address: (shop.address || '').slice(0, 400),
        isOnline,
        lastSeenAt: now,
        lastSyncAt: now,
        productCount: Math.max(0, counts.productCount),
        salesCount: Math.max(0, counts.salesCount),
        todaySalesCents: Math.max(0, Math.round(counts.todaySalesCents)),
        customerCount: Math.max(0, counts.customerCount),
        appVersion: `${isAdmin || resolveBusinessProfile(shop.businessType).mode === 'MANUFACTURING_ERP' ? ERP_APP_VERSION : APP_VERSION}-web`,
        deviceModel: detectDeviceLabel().slice(0, 120),
        updatedAt: safeUpdated,
      };
      if (!existingRepCode && cleanPendingCode.length === 4 && !isAdmin) {
        const codeSnap = await getDoc(doc(db, 'rep_codes', cleanPendingCode));
        if (codeSnap.exists() && codeSnap.data()?.active === true) {
          const rName = String(codeSnap.data()?.repName || `Rep #${cleanPendingCode}`).slice(0, 120);
          updatePayload.repCode = cleanPendingCode;
          updatePayload.repName = rName;
          linkedNotice = `Linked to Rep: ${rName} (#${cleanPendingCode}) ✓`;
        }
      }
      await updateDoc(regRef, updatePayload);
    }
    if (pendingSignupName) {
      try {
        localStorage.removeItem('billqiva_pending_signup_name');
      } catch {
        // ignore
      }
    }
  } catch (err) {
    console.warn('Heartbeat sync skipped:', err);
  }
  return linkedNotice;
}

export async function adminFetchAllRegisteredShopsNow(): Promise<RegisteredShopDoc[]> {
  const snap = await getDocs(collection(db, 'registered_shops'));
  const list = snap.docs.map((d) => d.data() as RegisteredShopDoc);
  list.sort((a, b) => Math.max(b.lastSeenAt || 0, b.createdAt || 0) - Math.max(a.lastSeenAt || 0, a.createdAt || 0));
  return list;
}

export async function adminUpdateRegisteredShop(
  targetUid: string,
  patch: Partial<Pick<RegisteredShopDoc, 'status' | 'plan' | 'expiresAt' | 'suspendedReason' | 'adminNotice' | 'cloudSyncAllowed'>>
): Promise<void> {
  const path = `registered_shops/${targetUid}`;
  try {
    await updateDoc(doc(db, 'registered_shops', targetUid), {
      ...patch,
      updatedAt: Date.now(),
    });
  } catch (err) {
    handleFirestoreError(err, OperationType.UPDATE, path);
  }
}

export async function adminDeactivateAndRemoveShop(targetUid: string, createdAt = 0): Promise<void> {
  const path = `registered_shops/${targetUid}`;
  const now = Date.now();
  const safeUpdated = Math.max(now, Number(createdAt || 0));
  try {
    await updateDoc(doc(db, 'registered_shops', targetUid), {
      status: 'SUSPENDED',
      cloudSyncAllowed: false,
      forceSignOutAt: now,
      suspendedReason: 'Shop deactivated and removed by BILLQIVA Admin.',
      updatedAt: safeUpdated,
    }).catch(() => {});
    await new Promise((r) => setTimeout(r, 250));
    await deleteDoc(doc(db, 'registered_shops', targetUid));
    await deleteDoc(doc(db, 'registered_shops_private', targetUid)).catch(() => {});
  } catch (err) {
    handleFirestoreError(err, OperationType.DELETE, path);
  }
}

export async function adminSaveGlobalConfig(cfg: GlobalAppConfigDoc): Promise<void> {
  const path = 'app_config/global';
  const payload: GlobalAppConfigDoc = {
    requireApprovalForNewShops: Boolean(cfg.requireApprovalForNewShops),
    maintenanceMode: Boolean(cfg.maintenanceMode),
    maintenanceMessage: (cfg.maintenanceMessage || '').slice(0, 400),
    globalBanner: (cfg.globalBanner || '').slice(0, 400),
    ownerSupportPhone: (cfg.ownerSupportPhone || '').slice(0, 40),
    ownerSupportEmail: (cfg.ownerSupportEmail || '').slice(0, 160),
    minAppVersion: (cfg.minAppVersion || '1.5.0').slice(0, 40),
    updatedAt: Date.now(),
  };
  try {
    await setDoc(doc(db, 'app_config', 'global'), payload);
  } catch (err) {
    handleFirestoreError(err, OperationType.WRITE, path);
  }
}

export async function adminSaveSalesRepDoc(rep: {
  email: string;
  repCode: string;
  name: string;
  phone: string;
  area: string;
  commissionPerShopCents: number;
  active: boolean;
  notes: string;
  createdAt?: number;
}): Promise<void> {
  const email = rep.email.trim().toLowerCase();
  const code = rep.repCode.replace(/\D/g, '').slice(0, 4);
  if (!email || !email.includes('@')) throw new Error('Enter a valid Sales Rep email');
  if (code.length !== 4) throw new Error('Rep code must be exactly 4 digits (e.g. 1042)');
  const now = Date.now();
  const created = rep.createdAt && rep.createdAt > 0 ? rep.createdAt : now;
  const payload = {
    email,
    repCode: code,
    name: rep.name.trim().slice(0, 120),
    phone: rep.phone.trim().slice(0, 40),
    area: rep.area.trim().slice(0, 100),
    commissionPerShopCents: Math.max(0, Math.round(rep.commissionPerShopCents || 0)),
    active: Boolean(rep.active),
    notes: rep.notes.trim().slice(0, 400),
    createdAt: created,
    updatedAt: Math.max(now, created),
  };
  await setDoc(doc(db, 'sales_reps', email), payload);
  await setDoc(doc(db, 'rep_codes', code), {
    code,
    repName: payload.name || `Rep #${code}`,
    active: payload.active,
    updatedAt: now,
  });
}

export async function adminDeleteSalesRepDoc(email: string, repCode: string): Promise<void> {
  const cleanEmail = email.trim().toLowerCase();
  const cleanCode = repCode.replace(/\D/g, '').slice(0, 4);
  if (cleanEmail) await deleteDoc(doc(db, 'sales_reps', cleanEmail));
  if (cleanCode.length === 4) {
    try {
      await deleteDoc(doc(db, 'rep_codes', cleanCode));
    } catch {
      // ignore if already removed
    }
  }
}

export async function bindShopRepCode(uid: string, rawCode: string): Promise<{ code: string; repName: string }> {
  const code = rawCode.replace(/\D/g, '').slice(0, 4);
  if (code.length !== 4) throw new Error('Enter a valid 4-digit Sales Rep code');
  const codeSnap = await getDoc(doc(db, 'rep_codes', code));
  if (!codeSnap.exists() || codeSnap.data()?.active !== true) {
    throw new Error(`Sales Rep code #${code} is not active or not found`);
  }
  const repName = String(codeSnap.data()?.repName || `Rep #${code}`);
  await updateDoc(doc(db, 'registered_shops', uid), {
    repCode: code,
    repName,
    updatedAt: Date.now(),
  });
  return { code, repName };
}

export function getShopSubcollection(uid: string, shopId: string, sub: string) {
  return collection(db, 'users', uid, 'shops', shopId, sub);
}
