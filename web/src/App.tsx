import React, { useEffect, useMemo, useState } from 'react';
import { onAuthStateChanged, type User } from 'firebase/auth';
import { collection, doc, onSnapshot, orderBy, query, where } from 'firebase/firestore';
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
  ChevronDown,
  BadgeCheck,
  GraduationCap,
  Download,
  Bell,
} from 'lucide-react';
import {
  ADMIN_APP_VERSION,
  APP_VERSION,
  auth,
  db,
  isSuperAdminEmail,
  signOutUser,
} from './firebase';
import {
  addCashDrawerEntryDoc,
  addExpenseDoc,
  adminDeactivateAndRemoveShop,
  adminDeleteSalesRepDoc,
  adminFetchAllRegisteredShopsNow,
  adminSaveGlobalConfig,
  adminSaveSalesRepDoc,
  adminUpdateRegisteredShop,
  bindShopRepCode,
  buildDefaultShop,
  bulkImportProductsBatch,
  createPurchaseOrderDoc,
  createStockTransferDoc,
  deleteBatchDoc,
  deleteBranchDoc,
  deleteExpenseDoc,
  deleteShopDoc,
  deleteStaffDoc,
  generateMissingBarcodesBatch,
  getShopSubcollection,
  recordReturnForSale,
  recordSaleAtomic,
  resolveUserActiveShop,
  saveBatchDoc,
  saveBranchDoc,
  saveCustomerDoc,
  saveProductDoc,
  saveShopDoc,
  saveStaffDoc,
  saveSupplierDoc,
  setStoredActiveShopIdForUid,
  syncShopRegistryHeartbeat,
} from './firestoreService';
import { STRINGS, type LangCode } from './i18n';
import { evaluateActivationCycle } from './activationCountdown';
import { BUSINESS_PROFILES, resolveBusinessProfile } from './businessProfiles';
import {
  getStoredPrinterWorkMode,
  setStoredPrinterWorkMode,
  type PrinterWorkMode,
} from './printEngine';
import { smartPrintReceipt, subscribeLivePrinter, type LivePrinterState } from './webThermalPrinter';
import { resolveReceiptItems } from './saleItemsCodec';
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
  SalesRepDoc,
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
import { ManufacturingErpWorkspace } from './components/ManufacturingErpWorkspace';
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
import {
  CompanyAttendanceWorkspaceView,
  SalesRepPortalView,
  TuitionWorkspaceView,
} from './components/WorkspaceModulesView';
import { WelcomeAuthView } from './components/WelcomeAuthView';
import { UpdateModalCard } from './components/UpdateModalCard';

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
  const [authSkippedOffline, setAuthSkippedOffline] = useState<boolean>(() => {
    try {
      return localStorage.getItem('billqiva_web_offline_skip') === '1';
    } catch {
      return false;
    }
  });
  const [showLoginGate, setShowLoginGate] = useState(false);
  const [pendingRepCode, setPendingRepCode] = useState<string>(() => {
    try {
      return localStorage.getItem('billqiva_pending_rep_code') || '';
    } catch {
      return '';
    }
  });
  const [pendingBusinessType, setPendingBusinessType] = useState<string>(() => {
    try {
      return localStorage.getItem('billqiva_pending_btype') || 'Grocery & Retail';
    } catch {
      return 'Grocery & Retail';
    }
  });
  const [popupBlocked, setPopupBlocked] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const [updateAvailable, setUpdateAvailable] = useState<string | null>(null);
  const [showUpdateModal, setShowUpdateModal] = useState(false);
  const [showIosBanner, setShowIosBanner] = useState(false);
  const [activeShopId, setActiveShopId] = useState<string>('');
  const [resolvedShopUid, setResolvedShopUid] = useState<string | null>(null);

  // Owner PIN Lock Screen with persistent exponential brute-force lockout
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
  const [pinFails, setPinFails] = useState<number>(() => {
    try {
      return Number(localStorage.getItem('billqiva_pin_fails') || '0') || 0;
    } catch {
      return 0;
    }
  });
  const [pinLockUntil, setPinLockUntil] = useState<number>(() => {
    try {
      return Number(localStorage.getItem('billqiva_pin_lock_until') || '0') || 0;
    } catch {
      return 0;
    }
  });
  const [nowTick, setNowTick] = useState(() => Date.now());

  // Live Firestore synced states
  const [allShops, setAllShops] = useState<ShopDoc[]>([]);
  const [shop, setShop] = useState<ShopDoc>(() => buildDefaultShop('preview', 'BILLQIVA'));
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
  const [adminShopsError, setAdminShopsError] = useState<string | null>(null);
  const [allSalesReps, setAllSalesReps] = useState<SalesRepDoc[]>([]);
  const [myRepProfile, setMyRepProfile] = useState<SalesRepDoc | null>(null);
  const [myReferredShops, setMyReferredShops] = useState<RegisteredShopDoc[]>([]);
  const [repCodeInput, setRepCodeInput] = useState('');
  const [showDay28Notif, setShowDay28Notif] = useState(false);
  const [entryTick, setEntryTick] = useState(1);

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

  const [shopDraft, setShopDraft] = useState<ShopDoc>(() => buildDefaultShop('preview', 'BILLQIVA'));
  const [printerWorkMode, setPrinterWorkMode] = useState<PrinterWorkMode>(() => getStoredPrinterWorkMode());
  const [livePrinter, setLivePrinter] = useState<LivePrinterState>({ status: 'disconnected', label: '', transport: null });

  const s = STRINGS[lang];
  const isSuperAdmin = isSuperAdminEmail(user?.email);
  const businessProfile = useMemo(() => resolveBusinessProfile(shop.businessType), [shop.businessType]);
  const activationInfo = useMemo(
    () =>
      user && myRegistry
        ? evaluateActivationCycle({
            status: myRegistry.status,
            plan: myRegistry.plan,
            expiresAt: myRegistry.expiresAt,
            createdAt: myRegistry.createdAt,
            isSuperAdmin,
            nowMs: nowTick,
          })
        : null,
    [user, myRegistry, isSuperAdmin, nowTick]
  );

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
  // Shows the BILLQIVA New Update card on every app open / tab re-entry until user updates!
  useEffect(() => {
    const checkVersion = async (forceReopen: boolean) => {
      try {
        const res = await fetch('/api/version', { cache: 'no-store' });
        if (!res.ok) return;
        const data = await res.json();
        let nextVer: string | null = null;
        const isTargetedErpOrAdmin = isSuperAdmin || businessProfile.mode === 'MANUFACTURING_ERP';
        const targetedRemoteVer = data?.erpVersion || data?.adminVersion;
        if (data?.version && data.version !== APP_VERSION) {
          nextVer = String(data.version);
        } else if (isTargetedErpOrAdmin && targetedRemoteVer && targetedRemoteVer !== ADMIN_APP_VERSION) {
          nextVer = String(targetedRemoteVer);
        }
        if (nextVer) {
          setUpdateAvailable(nextVer);
          if (forceReopen) setShowUpdateModal(true);
        } else {
          setUpdateAvailable(null);
          setShowUpdateModal(false);
        }
      } catch {
        // offline
      }
    };
    void checkVersion(true);
    const timer = window.setInterval(() => void checkVersion(false), 5 * 60 * 1000);
    const onVis = () => {
      if (document.visibilityState === 'visible') {
        void checkVersion(true);
      }
    };
    document.addEventListener('visibilitychange', onVis);
    return () => {
      window.clearInterval(timer);
      document.removeEventListener('visibilitychange', onVis);
    };
  }, [isSuperAdmin, businessProfile.mode]);

  // Auth listener
  useEffect(() => {
    const unsub = onAuthStateChanged(auth, (u) => {
      setUser(u);
      setAuthReady(true);
      if (u) {
        setShowLoginGate(false);
      } else {
        setResolvedShopUid(null);
        setActiveShopId('');
        const fallback = buildDefaultShop('preview', 'BILLQIVA');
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

  // Step 1 on Sign-In: Resolve this Gmail account's REAL existing Firestore shop (matching Android!)
  useEffect(() => {
    if (!user) return;
    let cancelled = false;
    setResolvedShopUid(null);
    setProducts([]);
    setCustomers([]);
    setSales([]);
    setExpenses([]);
    let pendingSignupName = '';
    try {
      pendingSignupName = (localStorage.getItem('billqiva_pending_signup_name') || '').trim();
    } catch {
      // ignore
    }
    void resolveUserActiveShop(
      user.uid,
      user.displayName || pendingSignupName || user.email?.split('@')[0],
      pendingBusinessType || 'Grocery & Retail'
    ).then((res) => {
      if (cancelled) return;
      setAllShops(res.shops);
      setShop(res.shop);
      setShopDraft(res.shop);
      setActiveShopId(res.shopId);
      setResolvedShopUid(user.uid);
    });
    return () => {
      cancelled = true;
    };
  }, [user?.uid]);

  // Step 2: Scoped Firestore Realtime Listeners for active user & resolved activeShopId
  useEffect(() => {
    if (!user || resolvedShopUid !== user.uid || !activeShopId) return;
    const uid = user.uid;
    const shopId = activeShopId;
    const unsubs: (() => void)[] = [];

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
          const list = snap.docs.map((d) => {
            const data = d.data() as ShopDoc;
            return { ...data, id: data.id || d.id, ownerUid: uid };
          });
          if (list.length > 0) setAllShops(list);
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
            const normalized = { ...d, id: d.id || shopId, ownerUid: uid };
            setShop(normalized);
            setShopDraft(normalized);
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
            setAdminShopsError(null);
            const list = snap.docs.map((d) => d.data() as RegisteredShopDoc);
            list.sort((a, b) => Math.max(b.lastSeenAt || 0, b.createdAt || 0) - Math.max(a.lastSeenAt || 0, a.createdAt || 0));
            setAllRegShops(list);
          },
          (err) => {
            console.warn('Admin shops listener:', err.message);
            setAdminShopsError(err.message || 'Sign in with verified Google account (hashanbuddika1219@gmail.com) to load all shops.');
          }
        )
      );
      unsubs.push(
        onSnapshot(
          collection(db, 'sales_reps'),
          (snap) => {
            const list = snap.docs.map((d) => d.data() as SalesRepDoc);
            list.sort((a, b) => (b.createdAt || 0) - (a.createdAt || 0));
            setAllSalesReps(list);
          },
          (err) => console.warn('Admin reps listener:', err.message)
        )
      );
    }

    // Detect if this signed-in account is an active BILLQIVA Sales Rep
    const myEmail = (user.email || '').trim().toLowerCase();
    if (myEmail) {
      unsubs.push(
        onSnapshot(
          doc(db, 'sales_reps', myEmail),
          (snap) => {
            if (snap.exists()) {
              setMyRepProfile(snap.data() as SalesRepDoc);
            } else {
              setMyRepProfile(null);
            }
          },
          () => setMyRepProfile(null)
        )
      );
    }

    return () => unsubs.forEach((u) => u());
  }, [user, activeShopId, resolvedShopUid]);

  // Watch shops referred by this Sales Rep (if active)
  useEffect(() => {
    if (!user || !myRepProfile?.active || !myRepProfile.repCode) {
      setMyReferredShops([]);
      return;
    }
    const qRef = query(collection(db, 'registered_shops'), where('repCode', '==', myRepProfile.repCode));
    const unsub = onSnapshot(
      qRef,
      (snap) => {
        const list = snap.docs.map((d) => d.data() as RegisteredShopDoc);
        list.sort((a, b) => (b.lastSeenAt || 0) - (a.lastSeenAt || 0));
        setMyReferredShops(list);
      },
      () => setMyReferredShops([])
    );
    return () => unsub();
  }, [user, myRepProfile?.active, myRepProfile?.repCode]);

  // Trigger non-blocking top activation reminder on entry / tab focus after Day 28 (auto-hides in 5.5s)
  useEffect(() => {
    const onVis = () => {
      if (document.visibilityState === 'visible') {
        setNowTick(Date.now());
        setEntryTick((n) => n + 1);
      }
    };
    document.addEventListener('visibilitychange', onVis);
    return () => document.removeEventListener('visibilitychange', onVis);
  }, []);

  useEffect(() => {
    if (activationInfo?.isDay28Warning) {
      setShowDay28Notif(true);
      const t = window.setTimeout(() => setShowDay28Notif(false), 5500);
      return () => window.clearTimeout(t);
    }
    setShowDay28Notif(false);
    return undefined;
  }, [entryTick, user?.uid, activationInfo?.isDay28Warning]);

  // Live 1s ticker while PIN lockout cooldown is active
  useEffect(() => {
    if (pinLockUntil <= Date.now()) return;
    const id = window.setInterval(() => setNowTick(Date.now()), 500);
    return () => window.clearInterval(id);
  }, [pinLockUntil]);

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
    if (!user || resolvedShopUid !== user.uid || !activeShopId || shop.id !== activeShopId) return;
    const pushBeat = (online: boolean) => {
      void syncShopRegistryHeartbeat(
        user,
        shop,
        {
          productCount: todayStats.productCount,
          salesCount: sales.length,
          todaySalesCents: todayStats.todaySalesCents,
          customerCount: customers.filter((c) => !c.isDeleted).length,
        },
        online,
        pendingRepCode
      ).then((linkedNotice) => {
        if (linkedNotice) {
          setPendingRepCode('');
          try {
            localStorage.removeItem('billqiva_pending_rep_code');
          } catch {
            // ignore
          }
          notify(linkedNotice);
        }
      });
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
  }, [user, resolvedShopUid, activeShopId, shop.id, shop.name, shop.businessType, todayStats.productCount, sales.length, todayStats.todaySalesCents, customers.length, pendingRepCode]);

  const categories = useMemo(() => {
    const set = new Set<string>();
    products.forEach((p) => {
      if (!p.isDeleted && p.category.trim()) set.add(p.category.trim());
    });
    return ['All', ...Array.from(set).sort()];
  }, [products]);

  const handleSignOut = async () => {
    setAuthSkippedOffline(false);
    setShowLoginGate(false);
    try {
      localStorage.removeItem('billqiva_web_offline_skip');
    } catch {
      // ignore
    }
    await signOutUser();
  };

  const ensureSignedIn = async (): Promise<User | null> => {
    if (user) return user;
    setPopupBlocked(false);
    setShowLoginGate(true);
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

  const isManufacturingErpMode = businessProfile.mode === 'MANUFACTURING_ERP';

  useEffect(() => {
    if (isManufacturingErpMode && tab !== 'dashboard' && tab !== 'more') {
      setTab('dashboard');
    }
  }, [isManufacturingErpMode, tab]);

  const navItems: { id: NavTab; label: string; icon: React.ReactNode }[] = isManufacturingErpMode
    ? [
        { id: 'dashboard', label: 'Manufacturing ERP', icon: <Building2 size={19} /> },
        { id: 'more', label: 'Account & Settings', icon: <MoreHorizontal size={19} /> },
      ]
    : [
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

  if (!authReady) {
    return (
      <div style={{ minHeight: '100dvh', background: 'var(--bg)', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 20 }}>
        <div className="col" style={{ alignItems: 'center', gap: 12 }}>
          <img src="/zelvo-logo.png" alt="BILLQIVA" style={{ width: 64, height: 64, borderRadius: 16, border: '1px solid var(--border)' }} />
          <div style={{ fontWeight: 800, fontSize: 18 }}>BILLQIVA</div>
          <div style={{ fontSize: 13, color: 'var(--text-subtle)' }}>Loading your workspace…</div>
        </div>
      </div>
    );
  }

  if (showLoginGate || (!user && !authSkippedOffline)) {
    return (
      <>
        <WelcomeAuthView
          lang={lang}
          onLangChange={setLang}
          pendingRepCode={pendingRepCode}
          onPendingRepCodeChange={(code) => {
            const clean = code.replace(/\D/g, '').slice(0, 4);
            setPendingRepCode(clean);
            try {
              if (clean) localStorage.setItem('billqiva_pending_rep_code', clean);
              else localStorage.removeItem('billqiva_pending_rep_code');
            } catch {
              // ignore
            }
          }}
          selectedBusinessType={pendingBusinessType}
          onSelectedBusinessTypeChange={(bType) => {
            setPendingBusinessType(bType);
            try {
              localStorage.setItem('billqiva_pending_btype', bType);
            } catch {
              // ignore
            }
          }}
          canClose={authSkippedOffline}
          onContinueOffline={() => {
            setAuthSkippedOffline(true);
            setShowLoginGate(false);
            try {
              localStorage.setItem('billqiva_web_offline_skip', '1');
            } catch {
              // ignore
            }
          }}
          onNotify={notify}
        />
        {toast && <div className="toast">{toast}</div>}
      </>
    );
  }

  if (blockedMode) {
    return (
      <div style={{ minHeight: '100dvh', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 20 }}>
        <div className="card col" style={{ maxWidth: 440, width: '100%', textAlign: 'center', gap: 14, padding: 26 }}>
          <img src="/zelvo-logo.png" alt="BILLQIVA" style={{ width: 64, height: 64, borderRadius: 16, margin: '0 auto' }} />
          <h2 style={{ margin: 0 }}>
            {blockedMode === 'MAINTENANCE' ? 'System Maintenance' : blockedMode === 'PENDING' ? 'Approval Pending' : blockedMode === 'EXPIRED' ? 'Plan Expired' : 'Account Deactivated'}
          </h2>
          <p style={{ margin: 0, color: 'var(--text-muted)', fontSize: 14 }}>
            {blockedMode === 'MAINTENANCE'
              ? globalConfig.maintenanceMessage || 'BILLQIVA is undergoing scheduled maintenance.'
              : myRegistry?.suspendedReason || 'Please contact the BILLQIVA owner to activate your shop.'}
          </p>
          <div style={{ fontSize: 13, fontWeight: 700, color: 'var(--blue)' }}>
            WhatsApp: {globalConfig.ownerSupportPhone} • {globalConfig.ownerSupportEmail}
          </div>
          <button className="btn btn-outline" onClick={() => void handleSignOut()}>
            <LogOut size={16} /> Sign Out
          </button>
        </div>
      </div>
    );
  }

  // PIN Lock Screen Overlay with persistent brute-force cooldown
  if (isLocked && ownerPin) {
    const cooldownSec = pinLockUntil > nowTick ? Math.ceil((pinLockUntil - nowTick) / 1000) : 0;
    return (
      <div style={{ minHeight: '100dvh', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 20 }}>
        <div className="card col" style={{ maxWidth: 360, width: '100%', textAlign: 'center', gap: 14, padding: 24 }}>
          <Lock size={36} color="var(--blue)" style={{ margin: '0 auto' }} />
          <h2 style={{ margin: 0 }}>{shop.name} Locked</h2>
          <div style={{ fontSize: 13, color: cooldownSec > 0 ? 'var(--amber)' : 'var(--text-subtle)', fontWeight: cooldownSec > 0 ? 700 : 400 }}>
            {cooldownSec > 0
              ? `Too many wrong PINs — wait ${cooldownSec}s`
              : 'Enter your Owner PIN to unlock BILLQIVA'}
          </div>
          <input
            className="input tnum"
            type="password"
            inputMode="numeric"
            maxLength={8}
            disabled={cooldownSec > 0}
            placeholder="Enter PIN"
            style={{ textAlign: 'center', fontSize: 22, letterSpacing: '0.25em' }}
            value={pinInput}
            onChange={(e) => setPinInput(e.target.value)}
          />
          <button
            className="btn btn-primary"
            style={{ height: 48 }}
            disabled={cooldownSec > 0}
            onClick={() => {
              if (cooldownSec > 0) return;
              if (pinInput === ownerPin) {
                setIsLocked(false);
                setPinInput('');
                setPinFails(0);
                setPinLockUntil(0);
                try {
                  localStorage.setItem('billqiva_pin_fails', '0');
                  localStorage.setItem('billqiva_pin_lock_until', '0');
                } catch {
                  // ignore
                }
              } else {
                const nextFails = pinFails + 1;
                const lockSec = nextFails >= 10 ? 300 : nextFails >= 8 ? 120 : nextFails >= 5 ? 30 : 0;
                const until = lockSec > 0 ? Date.now() + lockSec * 1000 : 0;
                setPinFails(nextFails);
                setPinLockUntil(until);
                setNowTick(Date.now());
                try {
                  localStorage.setItem('billqiva_pin_fails', String(nextFails));
                  localStorage.setItem('billqiva_pin_lock_until', String(until));
                } catch {
                  // ignore
                }
                notify(lockSec > 0 ? `Too many wrong PINs — locked for ${lockSec}s` : `Wrong PIN (${nextFails}/5)`);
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
  const userInitial = (user?.displayName || user?.email || 'U').trim().charAt(0).toUpperCase();

  const activeNavTitle =
    tab === 'more' && moreView !== 'hub'
      ? {
          printer: 'Thermal Printer Setup',
          receipt_design: 'Receipt & Logo Customizer',
          bills: 'Bills & Returns',
          suppliers: 'Suppliers & Purchases',
          drawer: 'Cash Drawer & Expenses',
          reports: 'Category Reports',
          branches: 'Branches & Transfers',
          batches: 'Batches & Expiry',
          staff: 'Staff Roles & Audit Logs',
          businesses: 'Business Profiles',
          status: 'System Status & Backup',
          settings: 'Business & App Settings',
          admin: s.ownerAdmin,
          tuition: 'Tuition Class & Academy',
          company_attendance: 'Company Attendance & HR',
          rep_portal: 'Sales Rep Portal',
        }[moreView] || s.navMore
      : navItems.find((n) => n.id === tab)?.label || 'BILLQIVA';

  return (
    <div className="app-shell">
      {/* Desktop / iPad Landscape Sidebar */}
      <aside className="sidebar">
        <div className="brand-header">
          <img src="/zelvo-logo.png" alt="BILLQIVA" className="brand-logo" />
          <div>
            <div className="brand-title">BILLQIVA</div>
            <div className="brand-sub">v{APP_VERSION} • Cloud POS</div>
          </div>
        </div>

        <button
          type="button"
          className="sidebar-shop-pill"
          title="Switch shop or business category"
          onClick={() => openMore('businesses')}
        >
          <div style={{ minWidth: 0, flex: 1 }}>
            <div style={{ fontWeight: 800, fontSize: 13.5, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
              {shop.name}
            </div>
            <div style={{ fontSize: 11.5, color: 'var(--text-subtle)', fontWeight: 600, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
              {businessProfile.iconEmoji} {businessProfile.displayName}
            </div>
          </div>
          <ChevronDown size={15} color="var(--text-subtle)" />
        </button>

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
          <a href="/download" className="btn btn-emerald btn-sm" style={{ textDecoration: 'none', justifyContent: 'center' }}>
            <Download size={14} /> Android APK
          </a>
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
            <button className="btn btn-outline btn-sm" onClick={() => void handleSignOut()}>
              <LogOut size={14} /> {s.signOut}
            </button>
          ) : (
            <button className="btn btn-primary btn-sm" onClick={() => setShowLoginGate(true)}>
              <LogIn size={14} /> Create Account / Sign In
            </button>
          )}
        </div>
      </aside>

      {/* Main Workspace (Sticky Desktop Topbar + Content) */}
      <div className="main-workspace">
        <header className="desktop-topbar">
          <div className="row" style={{ gap: 12, minWidth: 0 }}>
            <div style={{ fontWeight: 800, fontSize: 17, letterSpacing: '-0.015em', whiteSpace: 'nowrap' }}>
              {activeNavTitle}
            </div>
            <button
              type="button"
              className="exec-pill"
              style={{
                background: user ? 'var(--emerald-bg)' : 'var(--amber-bg)',
                color: user ? 'var(--emerald)' : 'var(--amber)',
                borderColor: user ? 'rgba(16,185,129,0.35)' : 'rgba(245,158,11,0.35)',
              }}
              onClick={() => (user ? openMore('status') : ensureSignedIn())}
            >
              <span style={{ width: 7, height: 7, borderRadius: 999, background: user ? 'var(--emerald)' : 'var(--amber)' }} />
              <span>{user ? s.synced : 'Sign in to Sync'}</span>
            </button>
            {activationInfo && (
              <button
                type="button"
                className="exec-pill"
                style={{
                  background: activationInfo.isDay28Warning || activationInfo.isExpired ? 'var(--amber-bg)' : 'var(--blue-soft)',
                  color: activationInfo.isDay28Warning || activationInfo.isExpired ? 'var(--amber)' : 'var(--blue)',
                  borderColor: activationInfo.isDay28Warning || activationInfo.isExpired ? 'rgba(245,158,11,0.45)' : 'var(--blue-tint)',
                }}
                onClick={() => openMore('status')}
              >
                <span style={{ width: 7, height: 7, borderRadius: 999, background: activationInfo.isDay28Warning ? 'var(--amber)' : 'var(--emerald)' }} />
                <span>{activationInfo.compactLabel}</span>
              </button>
            )}
          </div>

          <div className="row" style={{ gap: 8, flexShrink: 0 }}>
            {!isManufacturingErpMode && (
              <button
                type="button"
                className="exec-pill"
                onClick={() => openMore('printer')}
                title="Printer Setup"
              >
                <Printer size={13} color={livePrinter.status === 'connected' ? 'var(--emerald)' : 'var(--blue)'} />
                <span>
                  {livePrinter.status === 'connected'
                    ? livePrinter.label.slice(0, 14)
                    : printerWorkMode === 'LABEL'
                      ? 'Label (TSPL)'
                      : 'Printer'}
                </span>
              </button>
            )}

            {!isManufacturingErpMode && tab !== 'pos' && (
              <button type="button" className="btn btn-primary btn-sm" onClick={() => setTab('pos')}>
                <ShoppingBag size={14} /> {s.startBilling}
              </button>
            )}

            {isSuperAdmin && (
              <button
                type="button"
                className="exec-pill"
                style={{ background: '#0f172a', color: '#fff', borderColor: 'rgba(74,222,128,0.45)' }}
                onClick={() => openMore('admin')}
              >
                <ShieldCheck size={13} color="#4ade80" />
                <span>Admin</span>
              </button>
            )}

            {myRepProfile?.active && myRepProfile.repCode && (
              <button
                type="button"
                className="exec-pill"
                style={{ background: '#065f46', color: '#fff', borderColor: 'rgba(52,211,153,0.45)' }}
                onClick={() => openMore('rep_portal')}
              >
                <BadgeCheck size={13} color="#a7f3d0" />
                <span>#{myRepProfile.repCode}</span>
              </button>
            )}

            <button type="button" className="exec-icon-btn" title="Dark Mode" onClick={() => setDarkMode((d) => !d)}>
              {darkMode ? <Sun size={16} /> : <Moon size={16} />}
            </button>

            <button
              type="button"
              className="exec-icon-btn"
              title="Lock POS"
              onClick={() => {
                if (ownerPin) setIsLocked(true);
                else {
                  openMore('settings');
                  notify('Set a 4-digit Owner PIN in Settings first');
                }
              }}
            >
              <Lock size={16} />
            </button>

            {user ? (
              <button type="button" className="exec-avatar-btn" title={user.email || 'Account'} onClick={() => openMore('hub')}>
                {userInitial}
              </button>
            ) : authReady ? (
              <button type="button" className="btn btn-primary btn-sm" style={{ borderRadius: 999 }} onClick={() => ensureSignedIn()}>
                <LogIn size={14} /> Sign In
              </button>
            ) : null}
          </div>
        </header>

        {/* Main Content Area */}
        <main className="main-content">
        {updateAvailable && !showUpdateModal && (
          <div className="update-banner" style={{ marginBottom: 12 }}>
            <span>
              <RefreshCw size={15} style={{ verticalAlign: 'middle', marginRight: 6 }} />
              New BILLQIVA <strong>v{updateAvailable}</strong> ready — 100% Data Safe
            </span>
            <button
              className="btn btn-sm"
              style={{ background: '#0a66ff', color: '#fff', borderRadius: 999 }}
              onClick={() => setShowUpdateModal(true)}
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

        {/* MANUFACTURING ERP WORKSPACE (Dedicated Universal Multi-Company SaaS Workspace) */}
        {tab === 'dashboard' && isManufacturingErpMode && (
          user ? (
            <ManufacturingErpWorkspace
              uid={user.uid}
              shop={shop}
              actorName={user.displayName || user.email || shop.name}
              onNotify={notify}
              onOpenShopSettings={() => openMore('settings')}
            />
          ) : (
            <div className="card col" style={{ padding: 32, alignItems: 'center', textAlign: 'center', gap: 12 }}>
              <Building2 size={32} color="var(--blue)" />
              <div style={{ fontWeight: 900, fontSize: 18 }}>Sign In Required for Manufacturing ERP</div>
              <div style={{ fontSize: 13.5, color: 'var(--text-muted)', maxWidth: 440 }}>
                Strict multi-tenant data isolation requires an authenticated company account before accessing Manufacturing ERP records.
              </div>
              <button className="btn btn-primary" onClick={() => setShowLoginGate(true)}>
                <LogIn size={16} /> Sign In / Register Company
              </button>
            </div>
          )
        )}

        {/* TAB 1: DASHBOARD (Retail / Tuition / Company Attendance) */}
        {tab === 'dashboard' && !isManufacturingErpMode && (
          <div className="col" style={{ gap: 14 }}>
            {/* Mobile-only Executive 2-Row Top Header (Desktop uses sticky desktop-topbar) */}
            <div className="col mobile-only-header" style={{ gap: 10 }}>
              {/* Row 1: Framed Logo + Full Shop Name + Symmetric Action Icons */}
              <div className="row-between" style={{ gap: 10 }}>
                <div className="row" style={{ gap: 11, minWidth: 0, flex: 1 }}>
                  <img
                    src="/zelvo-logo.png"
                    alt="BILLQIVA"
                    className="brand-logo"
                    style={{ width: 44, height: 44, borderRadius: 12, background: '#fff', border: '1px solid var(--border)' }}
                  />
                  <div style={{ minWidth: 0, flex: 1 }}>
                    <h1 style={{ margin: 0, fontSize: 20, fontWeight: 800, whiteSpace: 'nowrap', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                      {shop.name}
                    </h1>
                    <div style={{ fontSize: 11.5, color: 'var(--text-subtle)', fontWeight: 600 }}>
                      BILLQIVA v{APP_VERSION}
                    </div>
                  </div>
                </div>
                <div className="row" style={{ gap: 7, flexShrink: 0 }}>
                  <button className="exec-icon-btn" title="Dark Mode" onClick={() => setDarkMode((d) => !d)}>
                    {darkMode ? <Sun size={16} /> : <Moon size={16} />}
                  </button>
                  {user ? (
                    <button className="exec-avatar-btn" title={user.email || 'Account'} onClick={() => openMore('hub')}>
                      {userInitial}
                    </button>
                  ) : authReady ? (
                    <button className="btn btn-primary btn-sm" style={{ borderRadius: 999 }} onClick={() => ensureSignedIn()}>
                      <LogIn size={14} /> Sign In
                    </button>
                  ) : null}
                  <button
                    className="exec-icon-btn"
                    title="Lock POS"
                    onClick={() => {
                      if (ownerPin) setIsLocked(true);
                      else {
                        openMore('settings');
                        notify('Set a 4-digit Owner PIN in Settings first');
                      }
                    }}
                  >
                    <Lock size={16} />
                  </button>
                </div>
              </div>

              {/* Row 2: Clean Horizontally Scrollable Status & Role Strip (zero truncation or clipping) */}
              <div className="exec-chip-strip">
                <button
                  className="exec-pill"
                  style={{ background: 'var(--blue-soft)', color: 'var(--blue)', borderColor: 'var(--blue-tint)' }}
                  onClick={() => openMore('businesses')}
                >
                  <span>{businessProfile.iconEmoji} {businessProfile.displayName}</span>
                  <ChevronDown size={13} />
                </button>

                <button
                  className="exec-pill"
                  style={{
                    background: user ? 'var(--emerald-bg)' : 'var(--amber-bg)',
                    color: user ? 'var(--emerald)' : 'var(--amber)',
                    borderColor: user ? 'rgba(16,185,129,0.35)' : 'rgba(245,158,11,0.35)',
                  }}
                  onClick={() => (user ? openMore('status') : ensureSignedIn())}
                >
                  <span style={{ width: 7, height: 7, borderRadius: 999, background: user ? 'var(--emerald)' : 'var(--amber)' }} />
                  <span>{user ? s.synced : 'Sign in to Sync'}</span>
                </button>

                {activationInfo && (
                  <button
                    className="exec-pill"
                    style={{
                      background: activationInfo.isDay28Warning || activationInfo.isExpired ? 'var(--amber-bg)' : 'var(--blue-soft)',
                      color: activationInfo.isDay28Warning || activationInfo.isExpired ? 'var(--amber)' : 'var(--blue)',
                      borderColor: activationInfo.isDay28Warning || activationInfo.isExpired ? 'rgba(245,158,11,0.45)' : 'var(--blue-tint)',
                    }}
                    onClick={() => openMore('status')}
                  >
                    <span style={{ width: 7, height: 7, borderRadius: 999, background: activationInfo.isDay28Warning ? 'var(--amber)' : 'var(--emerald)' }} />
                    <span>{activationInfo.compactLabel}</span>
                  </button>
                )}

                {isSuperAdmin && (
                  <button
                    className="exec-pill"
                    style={{ background: '#0f172a', color: '#fff', borderColor: 'rgba(74,222,128,0.45)' }}
                    onClick={() => openMore('admin')}
                  >
                    <ShieldCheck size={13} color="#4ade80" />
                    <span>Admin</span>
                  </button>
                )}

                {myRepProfile?.active && myRepProfile.repCode && (
                  <button
                    className="exec-pill"
                    style={{ background: '#065f46', color: '#fff', borderColor: 'rgba(52,211,153,0.45)' }}
                    onClick={() => openMore('rep_portal')}
                  >
                    <BadgeCheck size={13} color="#a7f3d0" />
                    <span>#{myRepProfile.repCode}</span>
                  </button>
                )}

                {(['en', 'si', 'ta'] as LangCode[]).map((lc) => (
                  <button
                    key={lc}
                    className="exec-pill"
                    style={
                      lang === lc
                        ? { background: 'var(--blue)', color: '#fff', borderColor: 'var(--blue)' }
                        : undefined
                    }
                    onClick={() => setLang(lc)}
                  >
                    {lc === 'en' ? 'EN' : lc === 'si' ? 'සිං' : 'தமி'}
                  </button>
                ))}
              </div>
            </div>

            {businessProfile.mode === 'TUITION' && (
              <button
                className="card row-between"
                style={{ background: 'linear-gradient(135deg,#065f46,#059669)', color: '#fff', border: 'none', cursor: 'pointer', width: '100%', textAlign: 'left' }}
                onClick={() => openMore('tuition')}
              >
                <div className="row" style={{ gap: 10 }}>
                  <GraduationCap size={24} />
                  <div>
                    <div style={{ fontWeight: 800, fontSize: 15 }}>Open Tuition &amp; Academy Workspace</div>
                    <div style={{ fontSize: 12, opacity: 0.88 }}>Classes • Students (Add / CSV Import) • Daily Attendance • Monthly Fees</div>
                  </div>
                </div>
                <ChevronRight size={18} />
              </button>
            )}

            {businessProfile.mode === 'COMPANY_ATTENDANCE' && (
              <button
                className="card row-between"
                style={{ background: 'linear-gradient(135deg,#0c4a6e,#0284c7)', color: '#fff', border: 'none', cursor: 'pointer', width: '100%', textAlign: 'left' }}
                onClick={() => openMore('company_attendance')}
              >
                <div className="row" style={{ gap: 10 }}>
                  <Building2 size={24} />
                  <div>
                    <div style={{ fontWeight: 800, fontSize: 15 }}>Open Company Attendance &amp; HR</div>
                    <div style={{ fontSize: 12, opacity: 0.88 }}>Auto-Calculated 3-Shift Punch • Late / Half-Day / OT • Monthly Excel Sheet</div>
                  </div>
                </div>
                <ChevronRight size={18} />
              </button>
            )}

            <div className="dashboard-desktop-grid">
              {/* Left Column: Iconic Blue Hero KPI Card + 7-Day Sales Trend */}
              <div className="col" style={{ gap: 14 }}>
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

                {/* 7-Day Sales Mini Bar Chart */}
                <div className="card col" style={{ gap: 8 }}>
                  <div className="row-between">
                    <span style={{ fontWeight: 800, fontSize: 14 }}>Last 7 Days Sales</span>
                    <button className="btn btn-outline btn-sm" onClick={() => openMore('reports')}>Full Report →</button>
                  </div>
                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(7, 1fr)', gap: 8, alignItems: 'end', height: 98, paddingTop: 10 }}>
                    {todayStats.weeklyDays.map((d, idx) => {
                      const pct = Math.max(8, Math.round((d.cents / maxWeekCents) * 100));
                      return (
                        <div key={idx} className="col" style={{ alignItems: 'center', gap: 5, height: '100%', justifyContent: 'flex-end' }}>
                          <div
                            title={`${d.label}: ${formatMoney(d.cents, shop.currency)}`}
                            style={{
                              width: '100%',
                              maxWidth: 32,
                              height: `${pct}%`,
                              borderRadius: '7px 7px 3px 3px',
                              background: idx === 6 ? 'var(--blue)' : 'var(--blue-tint)',
                            }}
                          />
                          <span style={{ fontSize: 11, fontWeight: 700, color: 'var(--text-subtle)' }}>{d.label}</span>
                        </div>
                      );
                    })}
                  </div>
                </div>
              </div>

              {/* Right Column: Quick Operations Panel */}
              <div className="card col" style={{ gap: 12 }}>
                <div className="row-between">
                  <div>
                    <div style={{ fontWeight: 800, fontSize: 15 }}>Quick Operations</div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>1-click POS, printer, labels &amp; reports</div>
                  </div>
                  <span className="badge badge-blue">{businessProfile.iconEmoji} {businessProfile.displayName}</span>
                </div>
                <div className="grid-2" style={{ gap: 10 }}>
                  <button className="btn btn-emerald" style={{ height: 54, fontSize: 14.5 }} onClick={() => setTab('pos')}>
                    <ShoppingBag size={18} /> {s.startBilling}
                  </button>
                  <button className="btn btn-primary" style={{ height: 54, fontSize: 14.5 }} onClick={() => openMore('printer')}>
                    <Printer size={18} /> Printer Search
                  </button>
                  <button className="btn btn-outline" style={{ height: 48 }} onClick={() => setTab('barcodes')}>
                    <QrCode size={16} /> Barcode Print
                  </button>
                  <button className="btn btn-outline" style={{ height: 48 }} onClick={() => openMore('reports')}>
                    <BarChart3 size={16} /> Reports
                  </button>
                  <button className="btn btn-outline" style={{ height: 44 }} onClick={() => openMore('bills')}>
                    <Receipt size={16} /> Bills ({sales.length})
                  </button>
                  <button className="btn btn-outline" style={{ height: 44 }} onClick={() => openMore('drawer')}>
                    <Wallet size={16} /> Cash Drawer
                  </button>
                </div>
              </div>
            </div>

            <div className="kpi-stat-grid">
              <div className="card" style={{ cursor: 'pointer' }} onClick={() => setTab('inventory')}>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>{s.lowStock}</div>
                <div className="tnum" style={{ fontSize: 22, fontWeight: 800, marginTop: 4, color: todayStats.lowStockCount > 0 ? 'var(--amber)' : 'var(--text)' }}>
                  {todayStats.lowStockCount} / {todayStats.productCount}
                </div>
              </div>
              <div className="card" style={{ cursor: 'pointer' }} onClick={() => setTab('customers')}>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>{s.creditDue}</div>
                <div className="tnum" style={{ fontSize: 20, fontWeight: 800, marginTop: 4, color: todayStats.customerDueCents > 0 ? 'var(--rose)' : 'var(--text)' }}>
                  {formatMoney(todayStats.customerDueCents, shop.currency)}
                </div>
              </div>
              <div className="card" style={{ cursor: 'pointer' }} onClick={() => openMore('batches')}>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>Expiring (30d)</div>
                <div className="tnum" style={{ fontSize: 22, fontWeight: 800, marginTop: 4, color: todayStats.expiringCount > 0 ? 'var(--amber)' : 'var(--emerald)' }}>
                  {todayStats.expiringCount}
                </div>
              </div>
              <div className="card" style={{ cursor: 'pointer' }} onClick={() => openMore('printer')}>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)', fontWeight: 700 }}>Thermal Printer</div>
                <div style={{ fontSize: 14, fontWeight: 800, color: livePrinter.status === 'connected' ? 'var(--emerald)' : 'var(--blue)', marginTop: 8 }}>
                  {livePrinter.status === 'connected' ? `✓ ${livePrinter.label.slice(0, 14)}` : printerWorkMode === 'LABEL' ? 'Label (TSPL)' : 'Receipt / AirPrint'}
                </div>
              </div>
            </div>

            {!user && authReady && (
              <div className="card row-between" style={{ flexWrap: 'wrap' }}>
                <div>
                  <div style={{ fontWeight: 800, fontSize: 15 }}>Sync with Your Android BILLQIVA Account</div>
                  <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
                    Sign in or create an account with Google or Email to sync items, bills, customers &amp; 30-day activation live.
                  </div>
                </div>
                <button className="btn btn-primary" onClick={() => setShowLoginGate(true)}>
                  <LogIn size={16} /> Create Account / Sign In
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
              <div className="desktop-card-grid">
                {filteredCustomers.map((c) => (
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
                    <div className="row" style={{ justifyContent: 'flex-end', gap: 6, marginTop: 'auto' }}>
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
                ))}
              </div>
            )}
          </div>
        )}

        {/* TAB 6: MORE HUB & ALL 14 ANDROID-PARITY SUB-VIEWS */}
        {tab === 'more' && (
          <div className="col" style={{ gap: 14 }}>
            {moreView !== 'hub' && (
              <button className="btn btn-outline btn-sm" style={{ alignSelf: 'flex-start' }} onClick={() => setMoreView('hub')}>
                ← Back to More
              </button>
            )}

            {moreView === 'hub' && (
              <>
                <div className="row-between mobile-only-header">
                  <div>
                    <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>{s.navMore}</h1>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{shop.name} • v{APP_VERSION}</div>
                  </div>
                  <button className="btn btn-outline btn-sm" onClick={() => setDarkMode((d) => !d)}>
                    {darkMode ? <Sun size={15} /> : <Moon size={15} />} {darkMode ? 'Light' : 'Dark'}
                  </button>
                </div>

                {/* Top 2-Column Account & Role/Shop Summary Row on Desktop */}
                <div className="more-top-grid">
                  <div className="card col" style={{ gap: 10 }}>
                    <div className="row-between" style={{ flexWrap: 'wrap' }}>
                      <div className="row" style={{ gap: 10, minWidth: 0 }}>
                        <div className="exec-avatar-btn" style={{ width: 40, height: 40, fontSize: 16 }}>
                          {userInitial}
                        </div>
                        <div style={{ minWidth: 0 }}>
                          <div style={{ fontWeight: 800, fontSize: 15 }}>{user ? user.displayName || user.email : 'Not signed in'}</div>
                          <div style={{ fontSize: 12, color: 'var(--text-subtle)', overflow: 'hidden', textOverflow: 'ellipsis' }}>
                            {user?.email || 'Sign in with Google to sync with Android'}
                          </div>
                        </div>
                      </div>
                      {user ? (
                        <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => void handleSignOut()}>
                          <LogOut size={14} /> {s.signOut}
                        </button>
                      ) : (
                        <button className="btn btn-primary btn-sm" onClick={() => setShowLoginGate(true)}>
                          <LogIn size={14} /> Create Account / Sign In
                        </button>
                      )}
                    </div>
                    {activationInfo && (
                      <div className="row-between" style={{ fontSize: 12.5, padding: '8px 11px', borderRadius: 10, background: activationInfo.isDay28Warning ? 'var(--amber-bg)' : 'var(--blue-soft)', color: activationInfo.isDay28Warning ? 'var(--amber)' : 'var(--blue)', fontWeight: 700 }}>
                        <span>30-Day Activation Status</span>
                        <span>{activationInfo.compactLabel}</span>
                      </div>
                    )}
                    {user && !isSuperAdmin && (
                      myRegistry?.repCode ? (
                        <div style={{ fontSize: 12, color: 'var(--emerald)', fontWeight: 700 }}>
                          <BadgeCheck size={14} style={{ verticalAlign: 'middle', marginRight: 4 }} />
                          Linked Sales Rep: {myRegistry.repName || 'Partner'} (#{myRegistry.repCode})
                        </div>
                      ) : (
                        <div className="row" style={{ gap: 6 }}>
                          <input
                            className="input tnum"
                            style={{ height: 36, fontSize: 13 }}
                            maxLength={4}
                            placeholder="4-Digit Sales Rep Code (optional)"
                            value={repCodeInput}
                            onChange={(e) => setRepCodeInput(e.target.value.replace(/\D/g, '').slice(0, 4))}
                          />
                          <button
                            className="btn btn-emerald btn-sm"
                            onClick={async () => {
                              try {
                                const res = await bindShopRepCode(user.uid, repCodeInput);
                                setRepCodeInput('');
                                notify(`Linked to Rep: ${res.repName} (#${res.code}) ✓`);
                              } catch (err) {
                                notify(err instanceof Error ? err.message : 'Invalid Rep code');
                              }
                            }}
                          >
                            Link Rep
                          </button>
                        </div>
                      )
                    )}
                  </div>

                  {/* Right Summary Card: Owner Admin / Sales Rep / Active Workspace */}
                  <div className="col" style={{ gap: 10 }}>
                    {isSuperAdmin && (
                      <button
                        className="card row-between"
                        style={{ background: '#0f172a', color: '#fff', borderColor: 'var(--blue)', cursor: 'pointer', width: '100%', flex: 1 }}
                        onClick={() => setMoreView('admin')}
                      >
                        <div className="row" style={{ gap: 10 }}>
                          <ShieldCheck size={22} color="#4ade80" />
                          <div style={{ textAlign: 'left' }}>
                            <div style={{ fontWeight: 800, fontSize: 15 }}>{s.ownerAdmin}</div>
                            <div style={{ fontSize: 12, color: '#94a3b8' }}>Manage all registered shops, activations &amp; sales reps</div>
                          </div>
                        </div>
                        <ChevronRight size={18} />
                      </button>
                    )}

                    {myRepProfile?.active && myRepProfile.repCode && (
                      <button
                        className="card row-between"
                        style={{ background: '#065f46', color: '#fff', borderColor: '#34d399', cursor: 'pointer', width: '100%', flex: 1 }}
                        onClick={() => setMoreView('rep_portal')}
                      >
                        <div className="row" style={{ gap: 10 }}>
                          <BadgeCheck size={22} color="#a7f3d0" />
                          <div style={{ textAlign: 'left' }}>
                            <div style={{ fontWeight: 800, fontSize: 15 }}>Sales Rep Portal (#{myRepProfile.repCode})</div>
                            <div style={{ fontSize: 12, color: '#a7f3d0' }}>{myReferredShops.length} referred shops under your code</div>
                          </div>
                        </div>
                        <ChevronRight size={18} />
                      </button>
                    )}

                    {!isSuperAdmin && !(myRepProfile?.active && myRepProfile.repCode) && (
                      <div className="card col" style={{ gap: 8, flex: 1, justifyContent: 'center' }}>
                        <div className="row-between">
                          <div>
                            <div style={{ fontSize: 11.5, fontWeight: 800, color: 'var(--text-subtle)', textTransform: 'uppercase', letterSpacing: '0.05em' }}>
                              Active Business Profile
                            </div>
                            <div style={{ fontWeight: 800, fontSize: 16, marginTop: 2 }}>{shop.name}</div>
                            <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
                              {businessProfile.iconEmoji} {businessProfile.displayName} • BILLQIVA v{APP_VERSION}
                            </div>
                          </div>
                          <button className="btn btn-outline btn-sm" onClick={() => setMoreView('businesses')}>
                            Switch
                          </button>
                        </div>
                      </div>
                    )}
                  </div>
                </div>

                {/* GROUP 0: Industry Workspace (shown ONLY for matching Business Category — identical to Android) */}
                {(businessProfile.mode === 'TUITION' || businessProfile.mode === 'COMPANY_ATTENDANCE') && (
                  <div className="hub-group">
                    <div className="hub-section-title">Industry Workspace</div>
                    {businessProfile.mode === 'TUITION' && (
                      <button className="hub-row" onClick={() => setMoreView('tuition')}>
                        <span className="hub-icon-box" style={{ background: 'var(--emerald-bg)', color: 'var(--emerald)' }}><GraduationCap size={18} /></span>
                        <span style={{ flex: 1 }}>Tuition Class &amp; Academy (Students, Attendance, Fees)</span>
                        <ChevronRight size={17} color="var(--text-subtle)" />
                      </button>
                    )}
                    {businessProfile.mode === 'COMPANY_ATTENDANCE' && (
                      <button className="hub-row" onClick={() => setMoreView('company_attendance')}>
                        <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Building2 size={18} /></span>
                        <span style={{ flex: 1 }}>Company Attendance &amp; HR (Auto 3-Shift &amp; Monthly Sheet)</span>
                        <ChevronRight size={17} color="var(--text-subtle)" />
                      </button>
                    )}
                  </div>
                )}

                {/* 3-Column Categorized Hub Grid on Desktop (1 col mobile, 2 cols tablet, 3 cols wide desktop) */}
                <div className="more-hub-grid">
                  {/* GROUP 1: Operations & Reports (Hidden in Manufacturing ERP mode which has its own ERP workspace & reports) */}
                  {!isManufacturingErpMode && (
                    <div className="hub-group">
                      <div className="hub-section-title">Operations &amp; Reports</div>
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
                  )}

                  {/* GROUP 2: Hardware, Printing, Stock & Team */}
                  <div className="hub-group">
                    <div className="hub-section-title">{isManufacturingErpMode ? 'Company & Team' : 'Hardware, Stock & Team'}</div>
                    {!isManufacturingErpMode && (
                      <>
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
                      </>
                    )}
                    <button className="hub-row" onClick={() => setMoreView('staff')}>
                      <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><UserCheck size={18} /></span>
                      <span style={{ flex: 1 }}>Staff Roles &amp; Audit Logs ({staff.length})</span>
                      <ChevronRight size={17} color="var(--text-subtle)" />
                    </button>
                    <button className="hub-row" onClick={() => setMoreView('businesses')}>
                      <span className="hub-icon-box" style={{ background: 'var(--blue-soft)', color: 'var(--blue)' }}><Building2 size={18} /></span>
                      <span style={{ flex: 1 }}>Business Profiles &amp; Category ({allShops.length})</span>
                      <ChevronRight size={17} color="var(--text-subtle)" />
                    </button>
                  </div>

                  {/* GROUP 3: Security, Status, Android APK & Settings */}
                  <div className="hub-group">
                    <div className="hub-section-title">Security, Backup &amp; App</div>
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
                    <a href="/download" className="hub-row" style={{ textDecoration: 'none' }}>
                      <span className="hub-icon-box" style={{ background: 'var(--emerald-bg)', color: 'var(--emerald)' }}><Download size={18} /></span>
                      <span style={{ flex: 1 }}>Download BILLQIVA Android App (APK)</span>
                      <ChevronRight size={17} color="var(--text-subtle)" />
                    </a>
                  </div>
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
                products={products}
                onPrintSale={async (sl) => {
                  const resolvedItems = resolveReceiptItems(sl, [], products);
                  await smartPrintReceipt(shop, sl, resolvedItems, printerWorkMode);
                  notify(`Printing ${sl.invoiceNumber}...`);
                }}
                onShareSale={shareReceiptWhatsApp}
                onReturnOrCancel={async (sl, refundCents, reason, cancelBill, returnedItems) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  const res = await recordReturnForSale(
                    u.uid,
                    shop.id,
                    sl,
                    refundCents,
                    reason,
                    u.displayName || 'Owner',
                    cancelBill,
                    products,
                    customers,
                    returnedItems
                  );
                  const qtyTxt = res.restoredUnits > 0 ? ` • Stock +${Number(res.restoredUnits.toFixed(3))} restored ✓` : ' ✓';
                  notify(cancelBill ? `Cancelled ${sl.invoiceNumber}${qtyTxt}` : `Return processed for ${sl.invoiceNumber}${qtyTxt}`);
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
                  if (user) setStoredActiveShopIdForUid(user.uid, id);
                }}
                onCreateShop={async (name, businessType) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  const newId = makeId('shop');
                  const newShop = { ...buildDefaultShop(u.uid, name, newId), name, businessType };
                  await saveShopDoc(u.uid, newShop);
                  setActiveShopId(newId);
                  setStoredActiveShopIdForUid(u.uid, newId);
                }}
                onUpdateBusinessType={async (targetShop, nextType) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  await saveShopDoc(u.uid, { ...targetShop, businessType: nextType, ownerUid: u.uid });
                }}
                onDeleteShop={async (targetShop) => {
                  const u = await ensureSignedIn();
                  if (!u) return;
                  const remaining = allShops.filter((x) => x.id !== targetShop.id);
                  if (remaining.length === 0) {
                    notify('You must keep at least 1 active business profile');
                    return;
                  }
                  if (activeShopId === targetShop.id) {
                    const next = remaining[0];
                    setActiveShopId(next.id);
                    setStoredActiveShopIdForUid(u.uid, next.id);
                  }
                  await deleteShopDoc(u.uid, targetShop.id);
                  notify(`Deleted '${targetShop.name}' ✓`);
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
                activationStatusLabel={activationInfo ? activationInfo.compactLabel : isSuperAdmin ? 'Owner (Unlimited)' : undefined}
                onExportJsonBackup={exportFullJsonBackup}
              />
            )}

            {moreView === 'tuition' && (
              <TuitionWorkspaceView shop={shop} onNotify={notify} />
            )}

            {moreView === 'company_attendance' && (
              <CompanyAttendanceWorkspaceView shop={shop} onNotify={notify} />
            )}

            {moreView === 'rep_portal' && myRepProfile && (
              <SalesRepPortalView repProfile={myRepProfile} referredShops={myReferredShops} />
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
                      <label className="label">Shop / Business Name</label>
                      <input className="input" value={shopDraft.name} onChange={(e) => setShopDraft({ ...shopDraft, name: e.target.value })} />
                    </div>
                    <div>
                      <label className="label">Business Category</label>
                      <select
                        className="input"
                        value={shopDraft.businessType}
                        onChange={(e) => setShopDraft({ ...shopDraft, businessType: e.target.value })}
                      >
                        {!BUSINESS_PROFILES.some((bp) => bp.displayName === shopDraft.businessType) && (
                          <option value={shopDraft.businessType}>{shopDraft.businessType}</option>
                        )}
                        {BUSINESS_PROFILES.map((bp) => (
                          <option key={bp.id} value={bp.displayName}>
                            {bp.iconEmoji} {bp.displayName}
                          </option>
                        ))}
                      </select>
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
                          localStorage.setItem('billqiva_pin_fails', '0');
                          localStorage.setItem('billqiva_pin_lock_until', '0');
                        } catch {
                          // ignore
                        }
                        setPinFails(0);
                        setPinLockUntil(0);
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
                salesReps={allSalesReps}
                globalConfig={globalConfig}
                adminError={adminShopsError}
                onRefreshShops={async () => {
                  try {
                    const fresh = await adminFetchAllRegisteredShopsNow();
                    setAllRegShops(fresh);
                    setAdminShopsError(null);
                    notify(`Refreshed ${fresh.length} registered shops ✓`);
                  } catch (err) {
                    const msg = err instanceof Error ? err.message : 'Failed to refresh registered shops';
                    setAdminShopsError(msg);
                    notify(msg);
                  }
                }}
                onRemoveShop={async (targetUid, createdAt) => {
                  await adminDeactivateAndRemoveShop(targetUid, createdAt);
                  notify('Shop deactivated & permanently removed ✓');
                }}
                onUpdateShop={async (targetUid, patch) => {
                  await adminUpdateRegisteredShop(targetUid, patch);
                  notify('Shop updated ✓');
                }}
                onSaveGlobalConfig={async (cfg) => {
                  await adminSaveGlobalConfig(cfg);
                  notify('Global BILLQIVA controls saved ✓');
                }}
                onSaveSalesRep={async (rep) => {
                  try {
                    await adminSaveSalesRepDoc(rep);
                    notify(`Saved Sales Rep #${rep.repCode} ✓`);
                  } catch (err) {
                    notify(err instanceof Error ? err.message : 'Failed to save Sales Rep');
                  }
                }}
                onDeleteSalesRep={async (email, code) => {
                  await adminDeleteSalesRepDoc(email, code);
                  notify(`Removed Sales Rep #${code}`);
                }}
              />
            )}
          </div>
        )}
        </main>
      </div>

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
                const isNew = !editingCustomer;
                try {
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
                  if (isNew) setCustSearch('');
                  setShowCustomerForm(false);
                  notify('Customer saved ✓');
                } catch (err) {
                  notify(err instanceof Error ? err.message : 'Failed to save customer — check internet');
                }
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

      {/* Non-blocking top heads-up notification after Day 28 (auto-dismisses after 5.5s, never blocks clicks) */}
      {showDay28Notif && activationInfo && (
        <div className="activation-notif-wrap">
          <div className="activation-notif-card" onClick={() => setShowDay28Notif(false)} role="status" aria-live="polite">
            <div style={{ width: 34, height: 34, borderRadius: 999, background: 'rgba(245,158,11,0.2)', display: 'flex', alignItems: 'center', justifyContent: 'center', flexShrink: 0 }}>
              <Bell size={17} color="#fbbf24" />
            </div>
            <div style={{ flex: 1, minWidth: 0 }}>
              <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                <span style={{ fontWeight: 800, fontSize: 13.5 }}>{s.activationReminderTitle}</span>
                <span style={{ background: 'rgba(245,158,11,0.25)', color: '#fde68a', fontSize: 10.5, fontWeight: 800, padding: '1px 7px', borderRadius: 999 }}>
                  {activationInfo.compactLabel}
                </span>
              </div>
              <div style={{ fontSize: 12, color: '#e2e8f0', marginTop: 2 }}>
                {s.activationReminderBody}
              </div>
            </div>
            <button
              type="button"
              aria-label="Dismiss"
              onClick={(e) => {
                e.stopPropagation();
                setShowDay28Notif(false);
              }}
              style={{ background: 'transparent', border: 'none', color: '#94a3b8', cursor: 'pointer', padding: 4 }}
            >
              <X size={16} />
            </button>
          </div>
        </div>
      )}

      {updateAvailable && showUpdateModal && (
        <UpdateModalCard
          currentVersion={APP_VERSION}
          newVersion={updateAvailable}
          onClose={() => setShowUpdateModal(false)}
        />
      )}

      {toast && <div className="toast">{toast}</div>}
    </div>
  );
}
export default App;
