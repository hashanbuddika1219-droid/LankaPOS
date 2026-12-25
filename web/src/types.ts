export interface ShopDoc {
  id: string;
  name: string;
  businessType: string;
  address: string;
  phone: string;
  brn: string;
  tin: string;
  currency: string;
  timeZone: string;
  invoicePrefix: string;
  lastBillNumber: number;
  taxEnabled: boolean;
  taxRate: number;
  ownerUid: string;
  updatedAt: number;
  headerNote: string;
  headerAlign: 'CENTER' | 'LEFT';
  logoSize: 'SMALL' | 'MEDIUM' | 'LARGE';
  receiptFontSize: 'COMPACT' | 'NORMAL' | 'LARGE';
  receiptFooter: string;
  paperWidthMm: 58 | 80;
  showLogo: boolean;
  showAddress: boolean;
  showPhone: boolean;
  showBrn: boolean;
  showTin: boolean;
  showDateTime: boolean;
  showCashier: boolean;
  showCustomer: boolean;
  showDiscounts: boolean;
  showPaymentBreakdown: boolean;
  showBarcode: boolean;
  showAppBranding: boolean;
}

export interface ProductDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  name: string;
  barcode: string;
  extraBarcodes: string;
  sku: string;
  category: string;
  brand: string;
  unit: string;
  purchasePriceCents: number;
  sellingPriceCents: number;
  wholesalePriceCents: number;
  wholesaleMinQty: number;
  stockQty: number;
  minStock: number;
  soldCount: number;
  batchNumber: string;
  expiryDateMillis: number | null;
  isFavorite?: boolean;
  isDeleted: boolean;
  updatedAt: number;
}

export interface CustomerDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  name: string;
  phone: string;
  address: string;
  creditLimitCents: number;
  discountPercent: number;
  totalPurchasesCents: number;
  totalPaidCents: number;
  outstandingCents: number;
  isDeleted: boolean;
  updatedAt: number;
}

export interface SaleDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  invoiceNumber: string;
  status: 'COMPLETED' | 'PARTIAL' | 'CREDIT' | 'PARTIAL_RETURN' | 'RETURNED' | 'CANCELLED';
  customerId: string;
  customerName: string;
  cashierName: string;
  branchName: string;
  subtotalCents: number;
  itemDiscountCents: number;
  billDiscountCents: number;
  taxCents: number;
  grandTotalCents: number;
  totalCostCents: number;
  profitCents: number;
  returnedTotalCents: number;
  paymentMethod: 'CASH' | 'CARD' | 'BANK' | 'CREDIT' | 'SPLIT';
  cashPaidCents: number;
  cardPaidCents: number;
  bankPaidCents: number;
  paidAmountCents: number;
  creditAmountCents: number;
  changeAmountCents: number;
  notes: string;
  createdAt: number;
  updatedAt: number;
}

export interface ExpenseDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  category: 'RENT' | 'UTILITIES' | 'SALARY' | 'TRANSPORT' | 'SUPPLIES' | 'MAINTENANCE' | 'OTHER';
  description: string;
  amountCents: number;
  deductFromDrawer: boolean;
  actorName: string;
  createdAt: number;
}

export interface RegisteredShopDoc {
  uid: string;
  email: string;
  displayName: string;
  shopId: string;
  shopName: string;
  businessType: string;
  phone: string;
  address: string;
  isOnline: boolean;
  lastSeenAt: number;
  lastSyncAt: number;
  productCount: number;
  salesCount: number;
  todaySalesCents: number;
  customerCount: number;
  appVersion: string;
  deviceModel: string;
  createdAt: number;
  updatedAt: number;
  status: 'ACTIVE' | 'SUSPENDED' | 'PENDING';
  plan: 'FREE' | 'TRIAL' | 'MONTHLY' | 'YEARLY' | 'LIFETIME';
  expiresAt: number | null;
  suspendedReason: string;
  adminNotice: string;
  cloudSyncAllowed: boolean;
  forceSignOutAt: number;
}

export interface GlobalAppConfigDoc {
  requireApprovalForNewShops: boolean;
  maintenanceMode: boolean;
  maintenanceMessage: string;
  globalBanner: string;
  ownerSupportPhone: string;
  ownerSupportEmail: string;
  minAppVersion: string;
  updatedAt: number;
}

export interface CartItem {
  productId: string;
  name: string;
  barcode: string;
  unit: string;
  qty: number;
  purchasePriceCents: number;
  unitPriceCents: number;
  discountCents: number;
}

export type BarcodeLabelPreset = 'AUTO' | '58MM' | '80MM_2UP' | '40x30' | '50x30' | 'A4_SHEET';
export type NavTab = 'dashboard' | 'pos' | 'inventory' | 'barcodes' | 'customers' | 'more';
export type MoreView = 'hub' | 'bills' | 'expenses' | 'settings' | 'admin';
