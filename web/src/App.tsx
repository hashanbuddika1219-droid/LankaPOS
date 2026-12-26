import React, { useEffect, useMemo, useState } from 'react';
import { onAuthStateChanged, type User } from 'firebase/auth';
import { collection, doc, onSnapshot, orderBy, query } from 'firebase/firestore';
import {
  Home,
  ShoppingBag,
  Package,
  QrCode,
  Users,
  MoreHorizontal,
  LogIn,
  LogOut,
  ShieldCheck,
  Receipt,
  Settings,
  Wallet,
  Printer,
  Plus,
  RefreshCw,
  ExternalLink,
  Smartphone,
  X,
  Truck,
  BarChart3,
  Store,
  Calendar,
  Palette,
  UserCheck,
  Building2,
  Lock,
  Activity,
  Moon,
  Sun,
  Search,
  Edit3,
  Trash2,
  ChevronRight,
} from 'lucide-react';
import {
  APP_VERSION,
  auth,
  db,
  isSuperAdminEmail,
  signInWithGooglePopup,
  signOutUser,
} from './firebase';
import {
  addCashDrawerEntryDoc,
  addExpenseDoc,
  adminSaveGlobalConfig,
  adminUpdateRegisteredShop,
  buildDefaultShop,
  bulkImportProductsBatch,
  createPurchaseOrderDoc,
  createStockTransferDoc,
  deleteBatchDoc,
  deleteBranchDoc,
  deleteExpenseDoc,
  deleteStaffDoc,
  generateMissingBarcodesBatch,
  getShopSubcollection,
  recordReturnForSale,
  recordSaleAtomic,
  saveBatchDoc,
  saveBranchDoc,
  saveCustomerDoc,
  saveProductDoc,
  saveShopDoc,
  saveStaffDoc,
  saveSupplierDoc,
  syncShopRegistryHeartbeat,
} from './firestoreService';
import { STRINGS, type LangCode } from './i18n';
import {
  getStoredPrinterWorkMode,
  setStoredPrinterWorkMode,
  type PrinterWorkMode,
} from './printEngine';
import { smartPrintReceipt, subscribeLivePrinter, type LivePrinterState } from './webThermalPrinter';
import type {
  AuditLogDoc,
  BatchDoc,
  BranchDoc,
  CartItem,
  CashDrawerEntryDoc,
  CustomerDoc,
  ExpenseDoc,
  GlobalAppConfigDoc,
  MoreView,
  NavTab,
  ProductDoc,
  PurchaseDoc,
  RegisteredShopDoc,
  SaleDoc,
  ShopDoc,
  StaffDoc,
  StockTransferDoc,
  SupplierDoc,
} from './types';
import { formatDateTime, formatMoney, makeId, toCents } from './utils';
import { PosView } from './components/PosView';
import { InventoryView } from './components/InventoryView';
import { BarcodePrintView } from './components/BarcodePrintView';
import { AdminPanelView } from './components/AdminPanelView';
import { PrinterSetupView } from './components/PrinterSetupView';
import { ReceiptCustomizerView } from './components/ReceiptCustomizerView';
import { BillsReturnsView } from './components/BillsReturnsView';
import {
  BatchesExpiryView,
  BranchesView,
  BusinessProfilesView,
  CashDrawerExpensesView,
  ReportsView,
  StaffRolesView,
  SuppliersPurchasesView,
  SystemStatusView,
} from './components/MoreFeaturesViews';

const DEFAULT_GLOBAL_CFG: GlobalAppConfigDoc = {
  requireApprovalForNewShops: false,
  maintenanceMode: false,
  maintenanceMessage: '',
  globalBanner: '',
  ownerSupportPhone: '078 318 0598',
  ownerSupportEmail: 'hashanbuddika1219@gmail.com',
  minAppVersion: APP_VERSION,
  updatedAt: 0,
};

export function App() {
  const [lang, setLang] = useState<LangCode>(() => {
    try {
      const saved = localStorage.getItem('zelvo_lang');
      return saved === 'si' || saved === 'ta' ? saved : 'en';
    } catch {
      return 'en';
    }
  });
  const [darkMode, setDarkMode] = useState<boolean>(() => {
    try {
      return localStorage.getItem('zelvo_dark_mode') === '1';
    } catch {
      return false;
    }
  });
  const [tab, setTab] = useState<NavTab>('dashboard');
  const [moreView, setMoreView] = useState<MoreView>('hub');
  const [user, setUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [popupBlocked, setPopupBlocked] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const [updateAvailable, setUpdateAvailable] = useState<string | null>(null);
  const [showIosBanner, setShowIosBanner] = useState(false);
  const [activeShopId, setActiveShopId] = useState<string>(() => {
    try {
      return localStorage.getItem('zelvo_active_shop_id') || 'default_shop';
    } catch {
      return 'default_shop';
    }
  });

  // Owner PIN Lock Screen (local device lock)
  const [ownerPin, setOwnerPin] = useState<string>(() => {
    try {
      return localStorage.getItem('zelvo_owner_pin') || '';
    } catch {
      return '';
    }
  });
  const [isLocked, setIsLocked] = useState(false);
  const [pinInput, setPinInput] = useState('');
  const [newPinDraft, setNewPinDraft] = useState('');

  // Live Firestore synced states
  const [allShops, setAllShops] = useState<ShopDoc[]>([]);
  const [shop, setShop] = useState<ShopDoc>(() => buildDefaultShop('preview', 'ZELVO'));
  const [products, setProducts] = useState<ProductDoc[]>([]);
  const [customers, setCustomers] = useState<CustomerDoc[]>([]);
  const [sales, setSales] = useState<SaleDoc[]>([]);
  const [expenses, setExpenses] = useState<ExpenseDoc[]>([]);
  const [suppliers, setSuppliers] = useState<SupplierDoc[]>([]);
  const [purchases, setPurchases] = useState<PurchaseDoc[]>([]);
  const [drawerEntries, setDrawerEntries] = useState<CashDrawerEntryDoc[]>([]);
  const [branches, setBranches] = useState<BranchDoc[]>([]);
  const [batches, setBatches] = useState<BatchDoc[]>([]);
  const [transfers, setTransfers] = useState<StockTransferDoc[]>([]);
  const [staff, setStaff] = useState<StaffDoc[]>([]);
  const [auditLogs, setAuditLogs] = useState<AuditLogDoc[]>([]);
  const [myRegistry, setMyRegistry] = useState<RegisteredShopDoc | null>(null);
  const [globalConfig, setGlobalConfig] = useState<GlobalAppConfigDoc>(DEFAULT_GLOBAL_CFG);
  const [allRegShops, setAllRegShops] = useState<RegisteredShopDoc[]>([]);

  // Customer management modals
  const [custSearch, setCustSearch] = useState('');
  const [showCustomerForm, setShowCustomerForm] = useState(false);
  const [editingCustomer, setEditingCustomer] = useState<CustomerDoc | null>(null);
  const [custName, setCustName] = useState('');
  const [custPhone, setCustPhone] = useState('');
  const [custAddr, setCustAddr] = useState('');
  const [custLimit, setCustLimit] = useState('');
  const [custDisc, setCustDisc] = useState('');
  const [payDueCustomer, setPayDueCustomer] = useState<CustomerDoc | null>(null);
  const [payDueAmt, setPayDueAmt] = useState('');

  const [shopDraft, setShopDraft] = useState<ShopDoc>(() => buildDefaultShop('preview', 'ZELVO'));
  const [printerWorkMode, setPrinterWorkMode] = useState<PrinterWorkMode>(() => getStoredPrinterWorkMode());
  const [livePrinter, setLivePrinter] = useState<LivePrinterState>({ status: 'disconnected', label: '', transport: null });

  const s = STRINGS[lang];
  const isSuperAdmin = isSuperAdminEmail(user?.email);

  const notify = (msg: string) => {
    setToast(msg);
    setTimeout(() => setToast((cur) => (cur === msg ? null : cur)), 3400);
  };

  useEffect(() => {
    document.documentElement.setAttribute('data-theme', darkMode ? 'dark' : 'light');
    try {
      localStorage.setItem('zelvo_dark_mode', darkMode ? '1' : '0');
    } catch {
      // ignore
    }
  }, [darkMode]);

  useEffect(() => {
    try {
      localStorage.setItem('zelvo_lang', lang);
    } catch {
      // ignore
    }
  }, [lang]);

  useEffect(() => subscribeLivePrinter(setLivePrinter), []);

  const setPrinterMode = (next: PrinterWorkMode) => {
    setPrinterWorkMode(next);
    setStoredPrinterWorkMode(next);
    notify(
      next === 'LABEL'
        ? 'Switched → Label Mode (XP-365B • GAP 0 Bill & 40×30 Stickers) ✓'
        : 'Switched → Receipt Mode (POS 58/80mm Roll) ✓'
    );
  };

  const togglePrinterMode = () => {
    setPrinterMode(printerWorkMode === 'LABEL' ? 'RECEIPT' : 'LABEL');
  };

  // Detect iPhone/iPad Safari (non-standalone) to show helpful 1-line install tip
  useEffect(() => {
    const ua = navigator.userAgent || '';
    const isIos = /iPhone|iPad|iPod/i.test(ua);
    const isStandalone = window.matchMedia?.('(display-mode: standalone)')?.matches || (navigator as unknown as { standalone?: boolean }).standalone === true;
    if (isIos && !isStandalone) setShowIosBanner(true);
  }, []);

  // Automatic Update Checker: detects new server deployment immediately
  useEffect(() => {
    const checkVersion = async () => {
      try {
        const res = await fetch('/api/version', { cache: 'no-store' });
        if (!res.ok) return;
        const data = await res.json();
        if (data?.version && data.version !== APP_VERSION) {
          setUpdateAvailable(String(data.version));
        }
      } catch {
        // offline
      }
    };
    checkVersion();
    const timer = window.setInterval(checkVersion, 5 * 60 * 1000);
    const onVis = () => {
      if (document.visibilityState === 'visible') checkVersion();
    };
    document.addEventListener('visibilitychange', onVis);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', onVis);
    };
  }, []);

  // Auth listener
  useEffect(() => {
    const unsub = onAuthStateChanged(auth, (u) => {
      setUser(u);
      setAuthReady(true);
      if (!u) {
        const fallback = buildDefaultShop('preview', 'ZELVO');
        setAllShops([fallback]);
        setShop(fallback);
        setShopDraft(fallback);
        setProducts([]);
        setCustomers([]);
        setSales([]);
        setExpenses([]);
        setSuppliers([]);
        setPurchases([]);
        setDrawerEntries([]);
        setBranches([]);
        setBatches([]);
        setTransfers([]);
        setStaff([]);
        setAuditLogs([]);
        setMyRegistry(null);
        setAllRegShops([]);
      }
    });
    return () => unsub();
  }, []);

  // Scoped Firestore Realtime Listeners for active user & activeShopId
  useEffect(() => {
    if (!user) return;
    const uid = user.uid;
    const shopId = activeShopId || 'default_shop';
    const unsubs: (() => void)[] = [];

    const defaultShop = buildDefaultShop(uid, user.displayName || user.email?.split('@')[0], shopId);
    setShop(defaultShop);
    setShopDraft(defaultShop);

    unsubs.push(
      onSnapshot(
        doc(db, 'app_config', 'global'),
        (snap) => {
          if (snap.exists()) setGlobalConfig(snap.data() as GlobalAppConfigDoc);
        },
        (err) => console.warn('Global config listener:', err.message)
      )
    );

    unsubs.push(
      onSnapshot(
        doc(db, 'registered_shops', uid),
        (snap) => {
          if (snap.exists()) setMyRegistry(snap.data() as RegisteredShopDoc);
        },
        (err) => console.warn('Registry listener:', err.message)
      )
    );

    // All shops for Business Profiles
    unsubs.push(
      onSnapshot(
        collection(db, 'users', uid, 'shops'),
        (snap) => {
          const list = snap.docs.map((d) => d.data() as ShopDoc);
          setAllShops(list.length > 0 ? list : [defaultShop]);
        },
        (err) => console.warn('All shops listener:', err.message)
      )
    );

    // Active Shop doc
    unsubs.push(
      onSnapshot(
        doc(db, 'users', uid, 'shops', shopId),
        (snap) => {
          if (snap.exists()) {
            const d = snap.data() as ShopDoc;
            setShop(d);
            setShopDraft(d);
          } else {
            saveShopDoc(uid, defaultShop).catch(() => {});
          }
        },
        (err) => console.warn('Shop listener:', err.message)
      )
    );

    // Core + Extended subcollections
    const watch = <T,>(sub: string, setter: React.Dispatch<React.SetStateAction<T[]>>, orderField?: string) => {
      const colRef = getShopSubcollection(uid, shopId, sub);
      const qRef = orderField ? query(colRef, orderBy(orderField, 'desc')) : colRef;
      unsubs.push(
        onSnapshot(
          qRef,
          (snap) => setter(snap.docs.map((d) => d.data() as T)),
          (err) => console.warn(`${sub} listener:`, err.message)
        )
      );
    };

    watch<ProductDoc>('products', setProducts);
    watch<CustomerDoc>('customers', setCustomers);
    watch<SaleDoc>('sales', setSales, 'createdAt');
    watch<ExpenseDoc>('expenses', setExpenses, 'createdAt');
    watch<SupplierDoc>('suppliers', setSuppliers);
    watch<PurchaseDoc>('purchases', setPurchases, 'createdAt');
    watch<CashDrawerEntryDoc>('cashDrawerEntries', setDrawerEntries, 'createdAt');
    watch<BranchDoc>('branches', setBranches);
    watch<BatchDoc>('batches', setBatches);
    watch<StockTransferDoc>('stockTransfers', setTransfers, 'createdAt');
    watch<StaffDoc>('staff', setStaff);
    watch<AuditLogDoc>('auditLogs', setAuditLogs, 'createdAt');

    if (isSuperAdminEmail(user.email)) {
      unsubs.push(
        onSnapshot(
          collection(db, 'registered_shops'),
          (snap) => {
            const list = snap.docs.map((d) => d.data() as RegisteredShopDoc);
            list.sort((a, b) => (b.lastSeenAt || 0) - (a.lastSeenAt || 0));
            setAllRegShops(list);
          },
          (err) => console.warn('Admin shops listener:', err.message)
        )
      );
    }

    return () => unsubs.forEach((u) => u());
  }, [user, activeShopId]);

  const todayStats = useMemo(() => {
    const startOfDay = new Date().setHours(0, 0, 0, 0);
    const todaySales = sales.filter((sl) => sl.createdAt >= startOfDay && sl.status !== 'CANCELLED');
    const todaySalesCents = todaySales.reduce((sum, sl) => sum + sl.grandTotalCents - sl.returnedTotalCents, 0);
    const todayGrossProfit = todaySales.reduce((sum, sl) => sum + sl.profitCents, 0);
    const todayExpensesCents = expenses
      .filter((e) => e.createdAt >= startOfDay)
      .reduce((sum, e) => sum + e.amountCents, 0);
    const activeProds = products.filter((p) => !p.isDeleted);
    const lowStockCount = activeProds.filter((p) => p.stockQty <= p.minStock).length;
    const soon = Date.now() + 30 * 86_400_000;
    const expiringCount = activeProds.filter((p) => p.expiryDateMillis && p.expiryDateMillis <= soon).length;
    const customerDueCents = customers
      .filter((c) => !c.isDeleted)
      .reduce((sum, c) => sum + c.outstandingCents, 0);

    // 7-day sales chart buckets
    const days: { label: string; cents: number }[] = [];
    for (let i = 6; i >= 0; i--) {
      const d = new Date();
      d.setHours(0, 0, 0, 0);
      d.setDate(d.getDate() - i);
      const t0 = d.getTime();
      const t1 = t0 + 86_400_000;
      const sum = sales
        .filter((sl) => sl.createdAt >= t0 && sl.createdAt < t1 && sl.status !== 'CANCELLED')
        .reduce((acc, sl) => acc + sl.grandTotalCents - sl.returnedTotalCents, 0);
      days.push({ label: d.toLocaleDateString('en', { weekday: 'short' }), cents: sum });
    }

    return {
      todayBills: todaySales.length,
      todaySalesCents,
      todayExpensesCents,
      todayNetProfitCents: todayGrossProfit - todayExpensesCents,
      lowStockCount,
      expiringCount,
      productCount: activeProds.length,
      customerDueCents,
      weeklyDays: days,
    };
  }, [sales, expenses, products, customers]);

  useEffect(() => {
    if (!user) return;
    const pushBeat = (online: boolean) => {
      syncShopRegistryHeartbeat(
        user,
        shop,
        {
          productCount: todayStats.productCount,
          salesCount: sales.length,
          todaySalesCents: todayStats.todaySalesCents,
          customerCount: customers.filter((c) => !c.isDeleted).length,
        },
        online
      );
    };
    pushBeat(true);
    const timer = setInterval(() => pushBeat(true), 60_000);
    const onHide = () => {
      if (document.visibilityState === 'hidden') pushBeat(false);
    };
    document.addEventListener('visibilitychange', onHide);
    return () => {
      clearInterval(timer);
      document.removeEventListener('visibilitychange', onHide);
    };
  }, [user, shop.name, todayStats.productCount, sales.length, todayStats.todaySalesCents, customers.length]);

  const categories = useMemo(() => {
    const set = new Set<string>();
    products.forEach((p) => {
      if (!p.isDeleted && p.category.trim()) set.add(p.category.trim());
    });
    return ['All', ...Array.from(set).sort()];
  }, [products]);

  const ensureSignedIn = async (): Promise<User | null> => {
    if (user) return user;
    setPopupBlocked(false);
    const res = await signInWithGooglePopup();
    if (res.ok && auth.currentUser) {
      notify(`Signed in as ${auth.currentUser.email}`);
      return auth.currentUser;
    }
    if (res.errorCode === 'auth/popup-blocked' || res.errorCode === 'auth/operation-not-supported-in-this-environment') {
      setPopupBlocked(true);
    } else if (res.errorCode !== 'auth/popup-closed-by-user') {
      notify(res.message || 'Sign-in cancelled');
    }
    return null;
  };

  const handleSaveProduct = async (p: ProductDoc) => {
    const u = await ensureSignedIn();
    if (!u) return;
    await saveProductDoc(u.uid, shop.id, p);
    notify(p.isDeleted ? `Deleted ${p.name}` : `Saved ${p.name} ✓`);
  };

  const handleGenerateMissing = async (cat: string) => {
    const u = await ensureSignedIn();
    if (!u) return;
    const pool = cat === 'All' ? products : products.filter((p) => p.category === cat);
    const n = await generateMissingBarcodesBatch(u.uid, shop.id, pool);
    notify(n > 0 ? `Generated EAN-13 barcodes for ${n} items!` : `All items in ${cat} already have barcodes ✓`);
  };

  const handleCheckout = async (args: {
    cart: CartItem[];
    customer: CustomerDoc | null;
    paymentMethod: SaleDoc['paymentMethod'];
    cashPaidCents: number;
    cardPaidCents: number;
    bankPaidCents: number;
    billDiscountCents: number;
    shouldPrint: boolean;
  }): Promise<SaleDoc | null> => {
    const u = await ensureSignedIn();
    if (!u) return null;
    const prodMap = new Map<string, ProductDoc>();
    products.forEach((p) => prodMap.set(p.id, p));
    const sale = await recordSaleAtomic(
      u.uid,
      shop,
      args.cart,
      prodMap,
      args.customer,
      args.paymentMethod,
      args.cashPaidCents,
      args.cardPaidCents,
      args.bankPaidCents,
      args.billDiscountCents,
      u.displayName || 'Owner',
      branches.find((b) => b.isDefault)?.name || 'Main'
    );
    notify(`Bill ${sale.invoiceNumber} saved!`);
    if (args.shouldPrint) {
      void smartPrintReceipt(shop, sale, args.cart, printerWorkMode).catch(() => {
        notify('Bill saved — Printer offline (tap Print on receipt)');
      });
    }
    return sale;
  };

  const shareReceiptWhatsApp = (sale: SaleDoc) => {
    const txt = `*${shop.name}*\nInvoice: ${sale.invoiceNumber}\nDate: ${formatDateTime(sale.createdAt)}\nItems: ${sale.notes}\n*TOTAL: ${formatMoney(sale.grandTotalCents, shop.currency)}*\n${shop.receiptFooter}`;
    window.open(`https://wa.me/?text=${encodeURIComponent(txt)}`, '_blank', 'noopener,noreferrer');
  };

  const exportFullJsonBackup = () => {
    const dump = {
      exportedAt: new Date().toISOString(),
      appVersion: APP_VERSION,
      shop,
      products,
      customers,
      sales,
      expenses,
      suppliers,
      purchases,
      branches,
      batches,
      staff,
    };
    const blob = new Blob([JSON.stringify(dump, null, 2)], { type: 'application/json' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `ZELVO-Backup-${new Date().toISOString().slice(0, 10)}.json`;
    a.click();
    setTimeout(() => URL.revokeObjectURL(url), 1000);
    notify('Full JSON backup downloaded ✓');
  };

  const openMore = (v: MoreView) => {
    setTab('more');
    setMoreView(v);
  };

  const openCustomerEditor = (c: CustomerDoc | null) => {
    setEditingCustomer(c);
    setCustName(c?.name || '');
    setCustPhone(c?.phone || '');
    setCustAddr(c?.address || '');
    setCustLimit(c && c.creditLimitCents > 0 ? (c.creditLimitCents / 100).toString() : '');
    setCustDisc(c && c.discountPercent > 0 ? c.discountPercent.toString() : '');
    setShowCustomerForm(true);
  };

  const navItems: { id: NavTab; label: string; icon: React.ReactNode }[] = [
    { id: 'dashboard', label: s.navDashboard, icon: <Home size={19} /> },
    { id: 'pos', label: s.navPos, icon: <ShoppingBag size={19} /> },
    { id: 'inventory', label: s.navInventory, icon: <Package size={19} /> },
    { id: 'barcodes', label: s.navBarcodes, icon: <QrCode size={19} /> },
    { id: 'customers', label: s.navCustomers, icon: <Users size={19} /> },
    { id: 'more', label: s.navMore, icon: <MoreHorizontal size={19} /> },
  ];

  // Real-time Admin Enforcement Gate (NEVER blocks the Owner Super Admin!)
  const blockedMode = useMemo(() => {
    if (!user || isSuperAdmin) return null;
    if (globalConfig.maintenanceMode) return 'MAINTENANCE';
    if (myRegistry?.status === 'SUSPENDED') return 'SUSPENDED';
    if (myRegistry?.status === 'PENDING') return 'PENDING';
    if (myRegistry?.expiresAt && myRegistry.expiresAt > 0 && myRegistry.expiresAt < Date.now()) return 'EXPIRED';
    return null;
  }, [user, isSuperAdmin, globalConfig, myRegistry]);

  if (blockedMode) {
    return (
      <div style={{ minHeight: '100dvh', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 20 }}>
        <div className="card col" style={{ maxWidth: 440, width: '100%', textAlign: 'center', gap: 14, padding: 26 }}>
          <img src="/zelvo-logo.png" alt="ZELVO" style={{ width: 64, height: 64, borderRadius: 16, margin: '0 auto' }} />
          <h2 style={{ margin: 0 }}>
            {blockedMode === 'MAINTENANCE' ? 'System Maintenance' : blockedMode === 'PENDING' ? 'Approval Pending' : blockedMode === 'EXPIRED' ? 'Plan Expired' : 'Account Deactivated'}
          </h2>
          <p style={{ margin: 0, color: 'var(--text-muted)', fontSize: 14 }}>
            {blockedMode === 'MAINTENANCE'
              ? globalConfig.maintenanceMessage || 'ZELVO is undergoing scheduled maintenance.'
              : myRegistry?.suspendedReason || 'Please contact the ZELVO owner to activate your shop.'}
          </p>
          <div style={{ fontSize: 13, fontWeight: 700, color: 'var(--blue)' }}>
            WhatsApp: {globalConfig.ownerSupportPhone} • {globalConfig.ownerSupportEmail}
          </div>
          <button className="btn btn-outline" onClick={() => signOutUser()}>
            <LogOut size={16} /> Sign Out
          </button>
        </div>
      </div>
    );
  }

  // PIN Lock Screen Overlay
  if (isLocked && ownerPin) {
    return (
      <div style={{ minHeight: '100dvh', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 20 }}>
        <div className="card col" style={{ maxWidth: 360, width: '100%', textAlign: 'center', gap: 14, padding: 24 }}>
          <Lock size={36} color="var(--blue)" style={{ margin: '0 auto' }} />
          <h2 style={{ margin: 0 }}>{shop.name} Locked</h2>
          <div style={{ fontSize: 13, color: 'var(--text-subtle)' }}>Enter your Owner PIN to unlock POS</div>
          <input
            className="input tnum"
            type="password"
            inputMode="numeric"
            maxLength={8}
            placeholder="Enter PIN"
            style={{ textAlign: 'center', fontSize: 22, letterSpacing: '0.25em' }}
            value={pinInput}
            onChange={(e) => setPinInput(e.target.value)}
          />
          <button
            className="btn btn-primary"
            style={{ height: 48 }}
            onClick={() => {
              if (pinInput === ownerPin) {
                setIsLocked(false);
                setPinInput('');
              } else {
                notify('Wrong PIN!');
                setPinInput('');
              }
            }}
          >
            Unlock POS
          </button>
        </div>
        {toast && <div className="toast">{toast}</div>}
      </div>
    );
  }

  const standaloneHref = window.location.href.replace('://127.0.0.1', '://localhost');
  const activeCustomers = customers.filter((c) => !c.isDeleted);
  const filteredCustomers = activeCustomers.filter((c) => {
    const q = custSearch.trim().toLowerCase();
    return !q || c.name.toLowerCase().includes(q) || c.phone.toLowerCase().includes(q);
  });
  const maxWeekCents = Math.max(1, ...todayStats.weeklyDays.map((d) => d.cents));

  return (
    <div className="app-shell">
      {/* Desktop / iPad Landscape Sidebar */}
      <aside className="sidebar">
        <div className="brand-header">
          <img src="/zelvo-logo.png" alt="ZELVO" className="brand-logo" />
          <div>
            <div className="brand-title">ZELVO</div>
            <div className="brand-sub">v{APP_VERSION} • iOS &amp; Web</div>
          </div>
        </div>

        {navItems.map((it) => (
          <button
            key={it.id}
            className={`nav-btn ${tab === it.id ? 'active' : ''}`}
            onClick={() => {
              setTab(it.id);
              if (it.id === 'more') setMoreView('hub');
            }}
          >
            {it.icon}
            <span>{it.label}</span>
          </button>
        ))}

        <div style={{ marginTop: 'auto', paddingTop: 10, borderTop: '1px solid var(--border)' }} className="col">
          <div className="row" style={{ gap: 4 }}>
            {(['en', 'si', 'ta'] as LangCode[]).map((lc) => (
              <button
                key={lc}
                className={`chip ${lang === lc ? 'active' : ''}`}
                style={{ flex: 1, padding: '5px 4px', textAlign: 'center', fontSize: 11.5 }}
                onClick={() => setLang(lc)}
              >
                {lc === 'en' ? 'EN' : lc === 'si' ? 'සිං' : 'தமி'}
              </button>
            ))}
          </div>
          {user ? (
            <button className="btn btn-outline btn-sm" onClick={() => signOutUser()}>
              <LogOut size={14} /> {s.signOut}
            </button>
          ) : (
            <button className="btn btn-primary btn-sm" onClick={() => ensureSignedIn()}>
              <LogIn size={14} /> {s.signInGoogle}
            </button>
          )}
        </div>
      </aside>

      {/* Main Content Area */}
      <main className="main-content">
        {updateAvailable && (
          <div className="update-banner" style={{ marginBottom: 12 }}>
            <span>
              <RefreshCw size={15} style={{ verticalAlign: 'middle', marginRight: 6 }} />
              New ZELVO <strong>v{updateAvailable}</strong> ready — 100% Data Safe (දත්ත කිසිවක් නැති නොවේ)
            </span>
            <button
              className="btn btn-sm"
              style={{ background: '#fff', color: '#065f46' }}
              onClick={async () => {
                if ('serviceWorker' in navigator) {
                  const regs = await navigator.serviceWorker.getRegistrations().catch(() => []);
                  await Promise.all(regs.map((r) => r.update().catch(() => {})));
                }
                if ('caches' in window) {
                  const keys = await caches.keys();
                  await Promise.all(keys.map((k) => caches.delete(k)));
                }
                window.location.reload();
              }}
            >
              Update Now
            </button>
          </div>
        )}

        {showIosBanner && (
          <div className="ios-install-banner" style={{ marginBottom: 12 }}>
            <div className="row" style={{ gap: 8 }}>
              <Smartphone size={18} color="var(--blue)" />
              <span style={{ fontSize: 12.5, fontWeight: 600 }}>{s.installIosTip}</span>
            </div>
            <button className="btn btn-outline btn-sm" onClick={() => setShowIosBanner(false)}>
              <X size={14} />
            </button>
          </div>
        )}

        {popupBlocked && !user && (
          <div className="card row-between" style={{ marginBottom: 12, borderColor: 'var(--amber)' }}>
            <span style={{ fontSize: 13, fontWeight: 600 }}>Pop-up sign-in was blocked in this preview window.</span>
            <a href={standaloneHref} target="_blank" rel="noopener noreferrer" className="btn btn-primary btn-sm" style={{ textDecoration: 'none' }}>
              <ExternalLink size={14} /> Open in Browser to Sign In
            </a>
          </div>
        )}

        {globalConfig.globalBanner && (
          <div className="card" style={{ marginBottom: 12, background: 'var(--blue-soft)', borderColor: 'var(--blue-tint)', padding: '10px 14px', fontSize: 13, fontWeight: 600, color: 'var(--blue)' }}>
            {globalConfig.globalBanner}
          </div>
        )}

        {/* TAB 1: DASHBOARD */}
        {tab === 'dashboard' && (
          <div className="col" style={{ gap: 12 }}>
            <div className="row-between" style={{ flexWrap: 'wrap' }}>
              <div className="row">
                <img src="/zelvo-logo.png" alt="ZELVO" className="brand-logo" />
                <div>
                  <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800 }}>{shop.name}</h1>
                  <div className="row" style={{ gap: 6 }}>
                    <span className={`badge ${user ? 'badge-emerald' : 'badge-amber'}`}>
                      {user ? s.synced : 'Preview — Sign in to Sync'}
                    </span>
                    <span style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>v{APP_VERSION}</span>
                  </div>
                </div>
              </div>
              <div className="row" style={{ gap: 6 }}>
                <button className="btn btn-outline btn-sm" title="Dark Mode" onClick={() => setDarkMode((d) => !d)}>
                  {darkMode ? <Sun size={15} /> : <Moon size={15} />}
                </button>
                {ownerPin && (
                  <button className="btn btn-outline btn-sm" title="Lock POS" onClick={() => setIsLocked(true)}>
                    <Lock size={15} />
                  </button>
                )}
                {(['en', 'si', 'ta'] as LangCode[]).map((lc) => (
                  <button
                    key={lc}
                    className={`chip ${lang === lc ? 'active' : ''}`}
                    style={{ padding: '4px 9px', fontSize: 11.5 }}
                    onClick={() => setLang(lc)}
                  >
                    {lc === 'en' ? 'EN' : lc === 'si' ? 'සිං' : 'தமி'}
                  </button>
                ))}
                {!user && authReady && (
                  <button className="btn btn-primary btn-sm" onClick={() => ensureSignedIn()}>
                    <LogIn size={14} /> Sign In
                  </button>
                )}
              </div>
            </div>

            {isSuperAdmin && (
              <button
                className="card row-between"
                style={{ background: '#0f172a', color: '#fff', borderColor: 'var(--blue)', cursor: 'pointer', width: '100%', textAlign: 'left' }}
                onClick={() => openMore('admin')}
              >
                <div className="row">
                  <ShieldCheck size={24} color="#4ade80" />
                  <div>
                    <div style={{ fontWeight: 800, fontSize: 15 }}>ZELVO Owner Admin Panel</div>
                    <div style={{ fontSize: 12, opacity: 0.78 }}>{allRegShops.length} registered shops • Manage Activate / Deactivate</div>
                  </div>
                </div>
                <span className="badge badge-emerald">OPEN</span>
              </button>
            )}

            <div className="hero-card col" style={{ gap: 8 }}>
              <div className="row-between">
                <span style={{ fontSize: 13, fontWeight: 700, opacity: 0.85 }}>{s.todaySales}</span>
                <span style={{ fontSize: 13, fontWeight: 700, opacity: 0.85 }}>{todayStats.todayBills} {s.bills}</span>
              </div>
              <div className="tnum" style={{ fontSize: 32, fontWeight: 800, letterSpacing: '-0.02em' }}>
                {formatMoney(todayStats.todaySalesCents, shop.currency)}
              </div>
              <div style={{ fontSize: 13, opacity: 0.9 }}>
                {s.netProfit}: <strong className="tnum">{formatMoney(todayStats.todayNetProfitCents, shop.currency)}</strong>
                {todayStats.todayExpensesCents > 0 && ` • Exp: ${formatMoney(todayStats.todayExpensesCents, shop.currency)}`}
              </div>
            </div>

            <div className="grid-2">
              <button className="btn btn-emerald" style={{ height: 50, fontSize: 14.5 }} onClick={() => setTab('pos')}>
                <ShoppingBag size={18} /> {s.startBilling}
              </button>
              <button className="btn btn-primary" style={{ height: 50, fontSize: 14.5 }} onClick={() => openMore('printer')}>
                <Printer size={18} /> Printer Search
              </button>
              <button className="btn btn-outline" style={{ height: 44 }} onClick={() => setTab('barcodes')}>
                <QrCode size={16} /> Barcode Print
              </button>
              <button className="btn btn-outline" style={{ height: 44 }} onClick={() => openMore('reports')}>
                <BarChart3 size={16} /> Reports
              </button>
            </div>

            {/* 7-Day Sales Mini Bar Chart */}
            <div className="card col" style={{ gap: 8 }}>
              <div className="row-between">
                <span style={{ fontWeight: 800, fontSize: 14 }}>Last 7 Days Sales</span>
                <button className="btn btn-outline btn-sm" onClick={() => openMore('reports')}>Full Report →</button>
              </div>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(7, 1fr)', gap: 6, alignItems: 'end', height: 86, paddingTop: 10 }}>
                {todayStats.weeklyDays.map((d, idx) => {
                  const pct = Math.max(8, Math.round((d.cents / maxWeekCents) * 100));
                  return (
                    <div key={idx} className="col" style={{ alignItems: 'center', gap: 4, height: '100%', justifyContent: 'flex-end' }}>
                      <div
                        title={`${d.label}: ${formatMoney(d.cents, shop.currency)}`}
                        style={{
                          width: '100%',
                          maxWidth: 28,
                          height: `${pct}%`,
                          borderRadius: '6px 6px 2px 2px',
                          background: idx === 6 ? 'var(--blue)' : 'var(--blue-tint)',
                        }}
                      />
                      <span style={{ fontSize: 10.5, fontWeight: 700, color: 'var(--text-subtle)' }}>{d.label}</span>
                    </div>
                  );
                })}
              </div>
            </div>

            <div className="grid-2">
              <div className="card" style={{ cursor: 'pointer' }} onClick={() => setTab('inventory')}>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>{s.lowStock}</div>
                <div className="tnum" style={{ fontSize: 22, fontWeight: 800, color: todayStats.lowStockCount > 0 ? 'var(--amber)' : 'var(--text)' }}>
                  {todayStats.lowStockCount} / {todayStats.productCount}
                </div>
              </div>
              <div className="card" style={{ cursor: 'pointer' }} onClick={() => setTab('customers')}>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>{s.creditDue}</div>
                <div className="tnum" style={{ fontSize: 20, fontWeight: 800, color: todayStats.customerDueCents > 0 ? 'var(--rose)' : 'var(--text)' }}>
                  {formatMoney(todayStats.customerDueCents, shop.currency)}
                </div>
              </div>
              <div className="card" style={{ cursor: 'pointer' }} onClick={() => openMore('batches')}>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>Expiring (30d)</div>
                <div className="tnum" style={{ fontSize: 20, fontWeight: 800, color: todayStats.expiringCount > 0 ? 'var(--amber)' : 'var(--emerald)' }}>
                  {todayStats.expiringCount}
                </div>
              </div>
              <div className="card" style={{ cursor: 'pointer' }} onClick={() => openMore('printer')}>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>Thermal Printer</div>
                <div style={{ fontSize: 13.5, fontWeight: 800, color: livePrinter.status === 'connected' ? 'var(--emerald)' : 'var(--blue)', marginTop: 4 }}>
                  {livePrinter.status === 'connected' ? `✓ ${livePrinter.label.slice(0, 14)}` : printerWorkMode === 'LABEL' ? 'Label (TSPL)' : 'Receipt / AirPrint'}
                </div>
              </div>
            </div>

            {!user && authReady && (
              <div className="card row-between" style={{ flexWrap: 'wrap' }}>
                <div>
                  <div style={{ fontWeight: 800, fontSize: 15 }}>Sync with Your Android ZELVO Shop</div>
                  <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
                    Sign in with the same Google Account used on Android to load all items, bills &amp; customers live.
                  </div>
                </div>
                <button className="btn btn-primary" onClick={() => ensureSignedIn()}>
                  <LogIn size={16} /> {s.signInGoogle}
                </button>
              </div>
            )}
          </div>
        )}

        {/* TAB 2: POS */}
        {tab === 'pos' && (
          <PosView
            shop={shop}
            products={products}
            customers={customers}
            categories={categories}
            strings={s}
            isSignedIn={Boolean(user)}
            onCheckout={handleCheckout}
            onToggleFavorite={async (p) => {
              const next = !p.isFavorite;
              await handleSaveProduct({ ...p, isFavorite: next });
              notify(next ? `★ Pinned ${p.name}` : `Unpinned ${p.name}`);
            }}
            onPrintReceipt={async (sale, items) => {
              const m = await smartPrintReceipt(shop, sale, items, printerWorkMode);
              if (m === 'direct') notify('Receipt printed directly to thermal printer ✓');
            }}
            onShareReceipt={shareReceiptWhatsApp}
            onNotify={notify}
          />
        )}

        {/* TAB 3: INVENTORY */}
        {tab === 'inventory' && (
          <InventoryView
            shop={shop}
            uid={user?.uid || 'preview'}
            products={products}
            categories={categories}
            onSaveProduct={handleSaveProduct}
            onBulkImportProducts={async (drafts) => {
              const u = await ensureSignedIn();
              if (!u) return 0;
              return bulkImportProductsBatch(u.uid, shop.id, products, drafts);
            }}
            onOpenBarcodeStudio={() => setTab('barcodes')}
            onNotify={notify}
          />
        )}

        {/* TAB 4: CATEGORY BARCODE PRINT STUDIO */}
        {tab === 'barcodes' && (
          <BarcodePrintView
            shop={shop}
            products={products}
            categories={categories}
            printerWorkMode={printerWorkMode}
            onTogglePrinterMode={togglePrinterMode}
            onSaveProduct={handleSaveProduct}
            onGenerateMissingInCategory={handleGenerateMissing}
            onNotify={notify}
          />
        )}

        {/* TAB 5: CUSTOMERS (FULL CRUD + SEARCH + PARTIAL CREDIT PAY) */}
        {tab === 'customers' && (
          <div className="col" style={{ gap: 12 }}>
            <div className="row-between">
              <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Customers ({activeCustomers.length})</h1>
              <button className="btn btn-primary" onClick={() => openCustomerEditor(null)}>
                <Plus size={16} /> Add Customer
              </button>
            </div>
            <div style={{ position: 'relative' }}>
              <Search size={16} style={{ position: 'absolute', left: 12, top: 13, color: 'var(--blue)' }} />
              <input
                className="input"
                style={{ paddingLeft: 36 }}
                placeholder="Search customer name or phone..."
                value={custSearch}
                onChange={(e) => setCustSearch(e.target.value)}
              />
            </div>
            {filteredCustomers.length === 0 ? (
              <div className="card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-subtle)' }}>
                No customers found. Tap <strong>+ Add Customer</strong> to track credit &amp; discounts.
              </div>
            ) : (
              filteredCustomers.map((c) => (
                <div key={c.id} className="card col" style={{ gap: 8 }}>
                  <div className="row-between" style={{ alignItems: 'flex-start' }}>
                    <div>
                      <div style={{ fontWeight: 800, fontSize: 15 }}>
                        {c.name} {c.discountPercent > 0 && <span className="badge badge-blue">{c.discountPercent}% OFF</span>}
                      </div>
                      <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                        {c.phone || 'No phone'} {c.address ? `• ${c.address}` : ''}
                      </div>
                      <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                        Purchased: {formatMoney(c.totalPurchasesCents, shop.currency)}
                        {c.creditLimitCents > 0 ? ` • Limit: ${formatMoney(c.creditLimitCents, shop.currency)}` : ''}
                      </div>
                    </div>
                    <div className="tnum" style={{ fontWeight: 900, fontSize: 15.5, color: c.outstandingCents > 0 ? 'var(--rose)' : 'var(--emerald)' }}>
                      {formatMoney(c.outstandingCents, shop.currency)}
                    </div>
                  </div>
                  <div className="row" style={{ justifyContent: 'flex-end', gap: 6 }}>
                    {c.outstandingCents > 0 && (
                      <button
                        className="btn btn-emerald btn-sm"
                        onClick={() => {
                          setPayDueCustomer(c);
                          setPayDueAmt((c.outstandingCents / 100).toFixed(2));
                        }}
                      >
                        Receive Payment
                      </button>
                    )}
                    <button className="btn btn-outline btn-sm" onClick={() => openCustomerEditor(c)}>
                      <Edit3 size={13} /> Edit
                    </button>
                    <button
                      className="btn btn-outline btn-sm"
                      style={{ color: 'var(--rose)' }}
                      onClick={async () => {
                        const u = await ensureSignedIn();
                        if (!u) return;
                        await saveCustomerDoc(u.uid, shop.id, { ...c, isDeleted: true });
                        notify(`Removed ${c.name}`);
                      }}
                    >
                      <Trash2 size={13} />
                    </button>
                  </div>
                </div>
              ))
            )}
          </div>
        )}

        {/* TAB 6: MORE HUB & ALL 14 ANDROID-PARITY SUB-VIEWS */}
        {tab === 'more' && (
          <div className="col" style={{ gap: 12 }}>
            {moreView !== 'hub' && (
              <button className="btn btn-outline btn-sm" style={{ alignSelf: 'flex-start' }} onClick={() => setMoreView('hub')}>
                ← Back to More
              </button>
            )}

            {moreView === 'hub' && (
              <>
                <div className="row-between">
                  <div>
                    <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>{s.navMore}</h1>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{shop.name} • v{APP_VERSION}</div>
                  </div>
                  <button className="btn btn-outline btn-sm" onClick={() => setDarkMode((d) => !d)}>
                    {darkMode ? <Sun size={15} /> : <Moon size={15} />} {darkMode ? 'Light' : 'Dark'}
                  </button>
                </div>

                {isSuperAdmin && (
                  <button className="card row-between" style={{ background: '#0f172a', color: '#fff', borderColor: 'var(--blue)', cursor: 'pointer', width: '100%' }} onClick={() => setMoreView('admin')}>
                    <span className="row"><ShieldCheck size={20} color="#4ade80" /> <strong>{s.ownerAdmin}</strong></span>
                    <ChevronRight size={18} />
                  </button>
                )}

                <div className="card row-between" style={{ flexWrap: 'wrap' }}>
                  <div>
                    <div style={{ fontWeight: 800 }}>{user ? user.displayName || user.email : 'Not signed in'}</div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{user?.email || 'Sign in with Google to sync with Android'}</div>
                  </div>
                  {user ? (
                    <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => signOutUser()}>
                      <LogOut size={14} /> {s.signOut}
                    </button>
                  ) : (
                    <button className="btn btn-primary btn-sm" onClick={() => ensureSignedIn()}>
                      <LogIn size={14} /> {s.signInGoogle}
                    </button>
                  )}
                </div>

                {/* GROUP 1: Operations & Reports */}
                <div className="hub-group">
                  <button className="hub-row" onClick={() => setMoreView('bills')}>
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Receipt size={18} /></span>
                    <span style={{ flex: 1 }}>Bills &amp; Returns ({sales.length})</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('suppliers')}>
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Truck size={18} /></span>
                    <span style={{ flex: 1 }}>Suppliers &amp; Purchases ({suppliers.filter((x) => !x.isDeleted).length})</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('drawer')}>
                    <span className="hub-icon-box" style={{ background: 'var(--emerald-bg)', color: 'var(--emerald)' }}><Wallet size={18} /></span>
                    <span style={{ flex: 1 }}>Cash Drawer &amp; Expenses ({expenses.length})</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('reports')}>
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><BarChart3 size={18} /></span>
                    <span style={{ flex: 1 }}>Category Reports (Chart / PDF / Excel)</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                </div>

                {/* GROUP 2: Hardware, Printing, Stock & Team */}
                <div className="hub-group">
                  <button className="hub-row" onClick={() => setMoreView('printer')}>
                    <span className="hub-icon-box" style={{ background: 'var(--amber-bg)', color: 'var(--amber)' }}><Printer size={18} /></span>
                    <span style={{ flex: 1 }}>
                      Thermal Printer Setup &amp; Search
                      <div style={{ fontSize: 11.5, color: 'var(--text-subtle)', fontWeight: 500 }}>Bluetooth BLE • USB • iOS AirPrint • 1-Tap Bill/Label</div>
                    </span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('receipt_design')}>
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Palette size={18} /></span>
                    <span style={{ flex: 1 }}>Receipt &amp; Logo Customizer</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setTab('barcodes')}>
                    <span className="hub-icon-box" style={{ background: 'var(--emerald-bg)', color: 'var(--emerald)' }}><QrCode size={18} /></span>
                    <span style={{ flex: 1 }}>{s.barcodeStudio}</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('branches')}>
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Store size={18} /></span>
                    <span style={{ flex: 1 }}>Branches &amp; Stock Transfers ({branches.length})</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('batches')}>
                    <span className="hub-icon-box" style={{ background: 'var(--amber-bg)', color: 'var(--amber)' }}><Calendar size={18} /></span>
                    <span style={{ flex: 1 }}>Batches &amp; Expiry ({batches.length})</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('staff')}>
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><UserCheck size={18} /></span>
                    <span style={{ flex: 1 }}>Staff Roles &amp; Audit Logs ({staff.length})</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('businesses')}>
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Building2 size={18} /></span>
                    <span style={{ flex: 1 }}>Business Profiles ({allShops.length})</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                </div>

                {/* GROUP 3: Security, Status & Settings */}
                <div className="hub-group">
                  <button
                    className="hub-row"
                    onClick={() => {
                      if (!ownerPin) {
                        setMoreView('settings');
                        notify('Set a 4-digit Owner PIN in Settings first');
                      } else {
                        setIsLocked(true);
                      }
                    }}
                  >
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Lock size={18} /></span>
                    <span style={{ flex: 1 }}>Lock Screen {ownerPin ? '(PIN Set ✓)' : '(Set PIN)'}</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('status')}>
                    <span className="hub-icon-box" style={{ background: 'var(--emerald-bg)', color: 'var(--emerald)' }}><Activity size={18} /></span>
                    <span style={{ flex: 1 }}>System Status &amp; JSON Backup</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                  <button className="hub-row" onClick={() => setMoreView('settings')}>
                    <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Settings size={18} /></span>
                    <span style={{ flex: 1 }}>Business &amp; App Settings</span>
                    <ChevronRight size={17} color="var(--text-subtle)" />
                  </button>
                </div>
              </>
            )}

            {moreView === 'printer' && (
              <PrinterSetupView
                shop={shop}
                printerWorkMode={printerWorkMode}
                onTogglePrinterMode={togglePrinterMode}
                onSetPrinterMode={setPrinterMode}
                onSavePaperWidth={async (mm) => {
                  if (!user) return;
                  await saveShopDoc(user.uid, { ...shop, paperWidthMm: mm, ownerUid: user.uid });
                }}
                onOpenReceiptDesigner={() => setMoreView('receipt_design')}
                onOpenBarcodeStudio={() => setTab('barcodes')}
                onNotify={notify}
              />
            )}

            {moreView === 'receipt_design' && (
              <ReceiptCustomizerView
                shop={shop}
                printerWorkMode={printerWorkMode}
                onSaveShop={async (nextShop) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await saveShopDoc(u.uid, { ...nextShop, ownerUid: u.uid });
                }}
                onNotify={notify}
              />
            )}

            {moreView === 'bills' && (
              <BillsReturnsView
                shop={shop}
                sales={sales}
                onPrintSale={async (sl) => {
                  await smartPrintReceipt(shop, sl, [], printerWorkMode);
                  notify(`Printing ${sl.invoiceNumber}...`);
                }}
                onShareSale={shareReceiptWhatsApp}
                onReturnOrCancel={async (sl, refundCents, reason, cancelBill) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await recordReturnForSale(u.uid, shop.id, sl, refundCents, reason, u.displayName || 'Owner', cancelBill);
                  notify(cancelBill ? `Cancelled ${sl.invoiceNumber} ✓` : `Return processed for ${sl.invoiceNumber} ✓`);
                }}
              />
            )}

            {moreView === 'suppliers' && (
              <SuppliersPurchasesView
                shop={shop}
                uid={user?.uid || 'preview'}
                suppliers={suppliers}
                purchases={purchases}
                products={products}
                onSaveSupplier={async (sup) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await saveSupplierDoc(u.uid, shop.id, sup);
                }}
                onCreatePurchase={async (sup, tot, paid, notes, recv) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await createPurchaseOrderDoc(u.uid, shop.id, sup, tot, paid, notes, recv);
                }}
                onNotify={notify}
              />
            )}

            {moreView === 'drawer' && (
              <CashDrawerExpensesView
                shop={shop}
                sales={sales}
                expenses={expenses}
                drawerEntries={drawerEntries}
                onAddExpense={async (cat, desc, amt, ded) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await addExpenseDoc(u.uid, shop.id, cat, desc, amt, u.displayName || 'Owner', ded);
                }}
                onDeleteExpense={async (id) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await deleteExpenseDoc(u.uid, shop.id, id);
                  notify('Expense deleted');
                }}
                onAddDrawerEntry={async (sessId, type, amt, reason) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await addCashDrawerEntryDoc(u.uid, shop.id, sessId, type, amt, reason, u.displayName || 'Owner');
                }}
                onNotify={notify}
              />
            )}

            {moreView === 'reports' && (
              <ReportsView
                shop={shop}
                sales={sales}
                expenses={expenses}
                products={products}
                customers={customers}
                onNotify={notify}
              />
            )}

            {moreView === 'branches' && (
              <BranchesView
                shop={shop}
                uid={user?.uid || 'preview'}
                branches={branches}
                transfers={transfers}
                products={products}
                onSaveBranch={async (b) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await saveBranchDoc(u.uid, shop.id, b);
                }}
                onDeleteBranch={async (id) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await deleteBranchDoc(u.uid, shop.id, id);
                  notify('Branch deleted');
                }}
                onTransfer={async (f, t, p, qty, notes) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await createStockTransferDoc(u.uid, shop.id, f, t, p, qty, notes, u.displayName || 'Owner');
                }}
                onNotify={notify}
              />
            )}

            {moreView === 'batches' && (
              <BatchesExpiryView
                shop={shop}
                uid={user?.uid || 'preview'}
                batches={batches}
                products={products}
                onSaveBatch={async (b) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await saveBatchDoc(u.uid, shop.id, b);
                }}
                onDeleteBatch={async (id) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await deleteBatchDoc(u.uid, shop.id, id);
                  notify('Batch deleted');
                }}
                onNotify={notify}
              />
            )}

            {moreView === 'staff' && (
              <StaffRolesView
                shop={shop}
                uid={user?.uid || 'preview'}
                staff={staff}
                auditLogs={auditLogs}
                onSaveStaff={async (st) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await saveStaffDoc(u.uid, shop.id, st);
                }}
                onDeleteStaff={async (id) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await deleteStaffDoc(u.uid, shop.id, id);
                  notify('Staff removed');
                }}
                onNotify={notify}
              />
            )}

            {moreView === 'businesses' && (
              <BusinessProfilesView
                shops={allShops.length > 0 ? allShops : [shop]}
                activeShopId={shop.id}
                onSelectShop={(id) => {
                  setActiveShopId(id);
                  try {
                    localStorage.setItem('zelvo_active_shop_id', id);
                  } catch {
                    // ignore
                  }
                }}
                onCreateShop={async (name, businessType) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  const newId = makeId('shp');
                  const newShop = { ...buildDefaultShop(u.uid, name, newId), name, businessType };
                  await saveShopDoc(u.uid, newShop);
                  setActiveShopId(newId);
                  try {
                    localStorage.setItem('zelvo_active_shop_id', newId);
                  } catch {
                    // ignore
                  }
                }}
                onNotify={notify}
              />
            )}

            {moreView === 'status' && (
              <SystemStatusView
                shop={shop}
                userEmail={user?.email || ''}
                appVersion={APP_VERSION}
                productCount={todayStats.productCount}
                salesCount={sales.length}
                customerCount={activeCustomers.length}
                onExportJsonBackup={exportFullJsonBackup}
              />
            )}

            {moreView === 'settings' && (
              <div className="col" style={{ gap: 12 }}>
                <div className="card col" style={{ gap: 10 }}>
                  <h2 style={{ margin: 0 }}>Business &amp; App Settings</h2>
                  <div className="row-between">
                    <span style={{ fontWeight: 700 }}>Dark Mode</span>
                    <button className="btn btn-outline btn-sm" onClick={() => setDarkMode((d) => !d)}>
                      {darkMode ? <Sun size={14} /> : <Moon size={14} />} {darkMode ? 'Light Theme' : 'Dark Theme'}
                    </button>
                  </div>
                  <div>
                    <label className="label">Language</label>
                    <div className="chip-bar">
                      <button className={`chip ${lang === 'en' ? 'active' : ''}`} onClick={() => setLang('en')}>English</button>
                      <button className={`chip ${lang === 'si' ? 'active' : ''}`} onClick={() => setLang('si')}>සිංහල</button>
                      <button className={`chip ${lang === 'ta' ? 'active' : ''}`} onClick={() => setLang('ta')}>தமிழ்</button>
                    </div>
                  </div>
                  <div className="grid-2">
                    <div>
                      <label className="label">Shop Name</label>
                      <input className="input" value={shopDraft.name} onChange={(e) => setShopDraft({ ...shopDraft, name: e.target.value })} />
                    </div>
                    <div>
                      <label className="label">Business Type</label>
                      <input className="input" value={shopDraft.businessType} onChange={(e) => setShopDraft({ ...shopDraft, businessType: e.target.value })} />
                    </div>
                  </div>
                  <div className="grid-2">
                    <div>
                      <label className="label">Phone</label>
                      <input className="input" value={shopDraft.phone} onChange={(e) => setShopDraft({ ...shopDraft, phone: e.target.value })} />
                    </div>
                    <div>
                      <label className="label">Invoice Prefix</label>
                      <input className="input" value={shopDraft.invoicePrefix} onChange={(e) => setShopDraft({ ...shopDraft, invoicePrefix: e.target.value })} />
                    </div>
                  </div>
                  <div>
                    <label className="label">Address</label>
                    <input className="input" value={shopDraft.address} onChange={(e) => setShopDraft({ ...shopDraft, address: e.target.value })} />
                  </div>
                  <div className="grid-2">
                    <div>
                      <label className="label">BRN Number</label>
                      <input className="input" value={shopDraft.brn} onChange={(e) => setShopDraft({ ...shopDraft, brn: e.target.value })} />
                    </div>
                    <div>
                      <label className="label">TIN Number</label>
                      <input className="input" value={shopDraft.tin} onChange={(e) => setShopDraft({ ...shopDraft, tin: e.target.value })} />
                    </div>
                  </div>
                  <div className="grid-2">
                    <label className="row" style={{ cursor: 'pointer', fontWeight: 600 }}>
                      <input
                        type="checkbox"
                        checked={shopDraft.taxEnabled}
                        onChange={(e) => setShopDraft({ ...shopDraft, taxEnabled: e.target.checked })}
                      />
                      Enable VAT / Tax
                    </label>
                    <input
                      className="input tnum"
                      type="number"
                      placeholder="Tax %"
                      value={shopDraft.taxRate}
                      onChange={(e) => setShopDraft({ ...shopDraft, taxRate: Number(e.target.value) || 0 })}
                    />
                  </div>
                  <div>
                    <label className="label">Receipt Footer Message</label>
                    <input className="input" value={shopDraft.receiptFooter} onChange={(e) => setShopDraft({ ...shopDraft, receiptFooter: e.target.value })} />
                  </div>
                  <div className="grid-2">
                    <button className="btn btn-outline" onClick={() => setMoreView('printer')}>
                      <Printer size={15} /> Printer Setup
                    </button>
                    <button className="btn btn-outline" onClick={() => setMoreView('receipt_design')}>
                      <Palette size={15} /> Receipt Design
                    </button>
                  </div>
                  <button
                    className="btn btn-primary"
                    onClick={async () => {
                      const u = await ensureSignedIn();
                      if (!u) return;
                      await saveShopDoc(u.uid, { ...shopDraft, ownerUid: u.uid });
                      notify('Shop & App settings saved & synced ✓');
                    }}
                  >
                    Save Shop Settings
                  </button>
                </div>

                {/* Owner PIN Lock Setup */}
                <div className="card col" style={{ gap: 8 }}>
                  <div style={{ fontWeight: 800 }}>Owner Lock Screen PIN</div>
                  <div className="row">
                    <input
                      className="input tnum"
                      type="password"
                      inputMode="numeric"
                      maxLength={8}
                      placeholder={ownerPin ? 'Enter new 4-digit PIN' : 'Set 4-digit PIN'}
                      value={newPinDraft}
                      onChange={(e) => setNewPinDraft(e.target.value)}
                    />
                    <button
                      className="btn btn-primary btn-sm"
                      onClick={() => {
                        if (newPinDraft.trim().length < 4) return notify('PIN must be at least 4 digits');
                        setOwnerPin(newPinDraft.trim());
                        try {
                          localStorage.setItem('zelvo_owner_pin', newPinDraft.trim());
                        } catch {
                          // ignore
                        }
                        setNewPinDraft('');
                        notify('Owner PIN saved ✓');
                      }}
                    >
                      Save PIN
                    </button>
                    {ownerPin && (
                      <button
                        className="btn btn-outline btn-sm"
                        style={{ color: 'var(--rose)' }}
                        onClick={() => {
                          setOwnerPin('');
                          try {
                            localStorage.removeItem('zelvo_owner_pin');
                          } catch {
                            // ignore
                          }
                          notify('PIN Lock disabled');
                        }}
                      >
                        Disable
                      </button>
                    )}
                  </div>
                </div>
              </div>
            )}

            {moreView === 'admin' && isSuperAdmin && (
              <AdminPanelView
                shops={allRegShops}
                globalConfig={globalConfig}
                onUpdateShop={async (targetUid, patch) => {
                  await adminUpdateRegisteredShop(targetUid, patch);
                  notify('Shop updated!');
                }}
                onSaveGlobalConfig={async (cfg) => {
                  await adminSaveGlobalConfig(cfg);
                  notify('Global ZELVO controls saved ✓');
                }}
              />
            )}
          </div>
        )}
      </main>

      {/* Mobile Bottom Nav (iPhone / Android) */}
      <nav className="bottom-nav">
        {navItems.map((it) => (
          <button
            key={it.id}
            className={`bnav-item ${tab === it.id ? 'active' : ''}`}
            onClick={() => {
              setTab(it.id);
              if (it.id === 'more') setMoreView('hub');
            }}
          >
            {it.icon}
            <span>{it.label}</span>
          </button>
        ))}
      </nav>

      {/* Add / Edit Customer Modal */}
      {showCustomerForm && (
        <div className="modal-backdrop" onClick={() => setShowCustomerForm(false)}>
          <div className="modal-sheet col" onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <div style={{ fontWeight: 800, fontSize: 17 }}>{editingCustomer ? 'Edit Customer' : 'Add Customer'}</div>
              <button className="btn btn-outline btn-sm" onClick={() => setShowCustomerForm(false)}><X size={15} /></button>
            </div>
            <input className="input" placeholder="Customer Name *" value={custName} onChange={(e) => setCustName(e.target.value)} />
            <input className="input" placeholder="Phone Number" value={custPhone} onChange={(e) => setCustPhone(e.target.value)} />
            <input className="input" placeholder="Address" value={custAddr} onChange={(e) => setCustAddr(e.target.value)} />
            <div className="grid-2">
              <input className="input tnum" type="number" placeholder={`Credit Limit (${shop.currency})`} value={custLimit} onChange={(e) => setCustLimit(e.target.value)} />
              <input className="input tnum" type="number" placeholder="Default Discount %" value={custDisc} onChange={(e) => setCustDisc(e.target.value)} />
            </div>
            <button
              className="btn btn-primary"
              onClick={async () => {
                const u = await ensureSignedIn();
                if (!u) return;
                if (!custName.trim()) return notify('Enter customer name');
                await saveCustomerDoc(u.uid, shop.id, {
                  id: editingCustomer?.id || makeId('cus'),
                  shopId: shop.id,
                  ownerUid: u.uid,
                  name: custName.trim(),
                  phone: custPhone.trim(),
                  address: custAddr.trim(),
                  creditLimitCents: toCents(custLimit),
                  discountPercent: Math.min(100, Math.max(0, parseFloat(custDisc) || 0)),
                  totalPurchasesCents: editingCustomer?.totalPurchasesCents || 0,
                  totalPaidCents: editingCustomer?.totalPaidCents || 0,
                  outstandingCents: editingCustomer?.outstandingCents || 0,
                  isDeleted: false,
                  updatedAt: Date.now(),
                });
                setShowCustomerForm(false);
                notify('Customer saved ✓');
              }}
            >
              Save Customer
            </button>
          </div>
        </div>
      )}

      {/* Receive Partial / Full Credit Payment Modal */}
      {payDueCustomer && (
        <div className="modal-backdrop" onClick={() => setPayDueCustomer(null)}>
          <div className="modal-card col" style={{ gap: 10 }} onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <h3 style={{ margin: 0 }}>Receive Payment — {payDueCustomer.name}</h3>
              <button className="btn btn-outline btn-sm" onClick={() => setPayDueCustomer(null)}><X size={15} /></button>
            </div>
            <div style={{ fontSize: 13, color: 'var(--text-subtle)' }}>
              Current Balance Due: <strong style={{ color: 'var(--rose)' }}>{formatMoney(payDueCustomer.outstandingCents, shop.currency)}</strong>
            </div>
            <input className="input tnum" type="number" step="0.01" placeholder={`Amount (${shop.currency})`} value={payDueAmt} onChange={(e) => setPayDueAmt(e.target.value)} />
            <button
              className="btn btn-emerald"
              onClick={async () => {
                const u = await ensureSignedIn();
                if (!u) return;
                const amt = Math.min(payDueCustomer.outstandingCents, toCents(payDueAmt));
                if (amt <= 0) return notify('Enter valid payment amount');
                await saveCustomerDoc(u.uid, shop.id, {
                  ...payDueCustomer,
                  totalPaidCents: payDueCustomer.totalPaidCents + amt,
                  outstandingCents: Math.max(0, payDueCustomer.outstandingCents - amt),
                });
                setPayDueCustomer(null);
                notify(`Received ${formatMoney(amt, shop.currency)} from ${payDueCustomer.name} ✓`);
              }}
            >
              Confirm Payment
            </button>
          </div>
        </div>
      )}

      {toast && <div className="toast">{toast}</div>}
    </div>
  );
}
export default App;
