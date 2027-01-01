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

export interface SupplierDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  name: string;
  phone: string;
  address: string;
  totalPurchasedCents: number;
  totalPaidCents: number;
  outstandingCents: number;
  isDeleted: boolean;
  updatedAt: number;
}

export interface PurchaseDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  branchId: string;
  purchaseNumber: string;
  supplierId: string;
  supplierName: string;
  status: 'DRAFT' | 'ORDERED' | 'CONFIRMED' | 'RETURNED';
  totalCents: number;
  discountCents: number;
  paidCents: number;
  outstandingCents: number;
  notes: string;
  createdAt: number;
  updatedAt: number;
}

export interface CashDrawerEntryDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  sessionId: string;
  type: 'CASH_IN' | 'CASH_OUT' | 'EXPENSE' | 'REFUND';
  amountCents: number;
  reason: string;
  actorName: string;
  createdAt: number;
}

export interface BranchDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  name: string;
  address: string;
  phone: string;
  isDefault: boolean;
  updatedAt: number;
}

export interface BatchDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  branchId: string;
  productId: string;
  productName: string;
  batchNumber: string;
  qty: number;
  purchasePriceCents: number;
  manufacturingDateMillis: number | null;
  expiryDateMillis: number | null;
  updatedAt: number;
}

export interface StockTransferDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  fromBranchId: string;
  fromBranchName: string;
  toBranchId: string;
  toBranchName: string;
  productId: string;
  productName: string;
  qty: number;
  notes: string;
  actorName: string;
  createdAt: number;
}

export interface StaffDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  name: string;
  email: string;
  role: 'OWNER' | 'MANAGER' | 'CASHIER' | 'INVENTORY' | 'CUSTOM';
  canApplyDiscount: boolean;
  maxDiscountPercent: number;
  canOverridePrice: boolean;
  canRefundCancel: boolean;
  canManageStock: boolean;
  canViewReports: boolean;
  canManageExpenses: boolean;
  canManageSettings: boolean;
  active: boolean;
  updatedAt: number;
}

export interface AuditLogDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  actorName: string;
  action: string;
  details: string;
  createdAt: number;
}

export interface ReturnDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  saleId: string;
  invoiceNumber: string;
  refundCents: number;
  isExchange: boolean;
  reason: string;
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
  repCode?: string;
  repName?: string;
}

export interface SalesRepDoc {
  email: string;
  repCode: string;
  name: string;
  phone: string;
  area: string;
  commissionPerShopCents: number;
  active: boolean;
  notes: string;
  createdAt: number;
  updatedAt: number;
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

export interface HeldBillLocal {
  id: string;
  label: string;
  customerId: string;
  customerName: string;
  cart: CartItem[];
  billDiscount: string;
  createdAt: number;
}

export type BarcodeLabelPreset =
  | 'AUTO'
  | '25x15'
  | '30x15'
  | '30x20'
  | '35x25'
  | '38x25'
  | '40x20'
  | '40x30'
  | '50x25'
  | '50x30'
  | '50x40'
  | '60x40'
  | '70x40'
  | '58MM'
  | '80MM_2UP'
  | 'A4_SHEET'
  | 'CUSTOM';
export type NavTab = 'dashboard' | 'pos' | 'inventory' | 'barcodes' | 'customers' | 'more';
export type MoreView =
  | 'hub'
  | 'bills'
  | 'suppliers'
  | 'drawer'
  | 'reports'
  | 'branches'
  | 'batches'
  | 'receipt_design'
  | 'printer'
  | 'staff'
  | 'businesses'
  | 'status'
  | 'settings'
  | 'admin'
  | 'tuition'
  | 'company_attendance'
  | 'rep_portal';
