import React, { useEffect, useMemo, useState } from 'react';
import { onAuthStateChanged, type User } from 'firebase/auth';
import { collection, doc, onSnapshot, query } from 'firebase/firestore';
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
  RefreshCw,
  Printer,
  Share2,
  Plus,
  ExternalLink,
  X,
} from 'lucide-react';
import {
  APP_VERSION,
  auth,
  db,
  handleFirestoreError,
  isSuperAdminEmail,
  OperationType,
  signInWithGooglePopup,
  signOutUser,
} from './firebase';
import {
  addExpenseDoc,
  adminSaveGlobalConfig,
  adminUpdateRegisteredShop,
  buildDefaultShop,
  generateMissingBarcodesBatch,
  getShopSubcollection,
  recordSaleAtomic,
  saveCustomerDoc,
  saveProductDoc,
  saveShopDoc,
  syncShopRegistryHeartbeat,
} from './firestoreService';
import { STRINGS, type LangCode } from './i18n';
import {
  getStoredPrinterWorkMode,
  printReceiptAutoSize,
  setStoredPrinterWorkMode,
  type PrinterWorkMode,
} from './printEngine';
import type {
  CartItem,
  CustomerDoc,
  ExpenseDoc,
  GlobalAppConfigDoc,
  MoreView,
  NavTab,
  ProductDoc,
  RegisteredShopDoc,
  SaleDoc,
  ShopDoc,
} from './types';
import {
  formatDateTime,
  formatMoney,
  isTodayMs,
  makeId,
  toCents,
} from './utils';
import { PosView } from './components/PosView';
import { InventoryView } from './components/InventoryView';
import { BarcodePrintView } from './components/BarcodePrintView';
import { AdminPanelView } from './components/AdminPanelView';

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
  const [lang, setLang] = useState<LangCode>('en');
  const [tab, setTab] = useState<NavTab>('dashboard');
  const [moreView, setMoreView] = useState<MoreView>('hub');
  const [user, setUser] = useState<User | null>(null);
  const [authReady, setAuthReady] = useState(false);
  const [popupBlocked, setPopupBlocked] = useState(false);
  const [toast, setToast] = useState<string | null>(null);
  const [updateAvailable, setUpdateAvailable] = useState<string | null>(null);
  const [showIosBanner, setShowIosBanner] = useState(false);

  // Live Firestore synced states
  const [shop, setShop] = useState<ShopDoc>(() => buildDefaultShop('preview', 'ZELVO'));
  const [products, setProducts] = useState<ProductDoc[]>([]);
  const [customers, setCustomers] = useState<CustomerDoc[]>([]);
  const [sales, setSales] = useState<SaleDoc[]>([]);
  const [expenses, setExpenses] = useState<ExpenseDoc[]>([]);
  const [myRegistry, setMyRegistry] = useState<RegisteredShopDoc | null>(null);
  const [globalConfig, setGlobalConfig] = useState<GlobalAppConfigDoc>(DEFAULT_GLOBAL_CFG);
  const [allRegShops, setAllRegShops] = useState<RegisteredShopDoc[]>([]);

  // Quick modals for Customers / Expenses / Settings
  const [showCustomerForm, setShowCustomerForm] = useState(false);
  const [custName, setCustName] = useState('');
  const [custPhone, setCustPhone] = useState('');
  const [expCat, setExpCat] = useState<ExpenseDoc['category']>('OTHER');
  const [expDesc, setExpDesc] = useState('');
  const [expAmt, setExpAmt] = useState('');
  const [shopDraft, setShopDraft] = useState<ShopDoc>(() => buildDefaultShop('preview', 'ZELVO'));
  const [printerWorkMode, setPrinterWorkMode] = useState<PrinterWorkMode>(() => getStoredPrinterWorkMode());

  const s = STRINGS[lang];
  const isSuperAdmin = isSuperAdminEmail(user?.email);

  const notify = (msg: string) => {
    setToast(msg);
    setTimeout(() => setToast((cur) => (cur === msg ? null : cur)), 3200);
  };

  const togglePrinterMode = () => {
    setPrinterWorkMode((prev) => {
      const next: PrinterWorkMode = prev === 'LABEL' ? 'RECEIPT' : 'LABEL';
      setStoredPrinterWorkMode(next);
      notify(
        next === 'LABEL'
          ? 'Switched → Label Mode (XP-365B • 76mm Bill & 40×30 Stickers) ✓'
          : 'Switched → Receipt Mode (POS 58/80mm Roll) ✓'
      );
      return next;
    });
  };

  // Detect iPhone/iPad Safari (non-standalone) to show helpful 1-line install tip
  useEffect(() => {
    const ua = navigator.userAgent || '';
    const isIos = /iPhone|iPad|iPod/i.test(ua);
    const isStandalone =
      (window.navigator as unknown as { standalone?: boolean }).standalone === true ||
      window.matchMedia('(display-mode: standalone)').matches;
    if (isIos && !isStandalone) setShowIosBanner(true);
  }, []);

  // Auto-Update Checker: whenever a new version deploys, alert/reload cleanly on iOS/Desktop!
  useEffect(() => {
    const checkVersion = async () => {
      try {
        const res = await fetch('/api/version', { cache: 'no-store' });
        if (!res.ok) return;
        const data = (await res.json()) as { version?: string };
        if (data.version && data.version !== APP_VERSION) {
          setUpdateAvailable(data.version);
        }
      } catch {
        // offline
      }
    };
    checkVersion();
    const onVis = () => {
      if (document.visibilityState === 'visible') checkVersion();
    };
    document.addEventListener('visibilitychange', onVis);
    return () => document.removeEventListener('visibilitychange', onVis);
  }, []);

  // Auth listener + Scoped Firestore Realtime Listeners (ZERO unauthenticated reads!)
  useEffect(() => {
    let unsubs: (() => void)[] = [];
    const clearListeners = () => {
      unsubs.forEach((u) => u());
      unsubs = [];
    };

    const unsubAuth = onAuthStateChanged(auth, (u) => {
      clearListeners();
      setUser(u);
      setAuthReady(true);

      if (!u) {
        const fallback = buildDefaultShop('preview', 'ZELVO');
        setShop(fallback);
        setShopDraft(fallback);
        setProducts([]);
        setCustomers([]);
        setSales([]);
        setExpenses([]);
        setMyRegistry(null);
        setAllRegShops([]);
        return;
      }

      const uid = u.uid;
      const shopId = 'default_shop';
      const defaultShop = buildDefaultShop(uid, u.displayName || u.email?.split('@')[0]);
      setShop(defaultShop);
      setShopDraft(defaultShop);

      // 1. Global config
      unsubs.push(
        onSnapshot(
          doc(db, 'app_config', 'global'),
          (snap) => {
            if (snap.exists()) setGlobalConfig(snap.data() as GlobalAppConfigDoc);
          },
          (err) => console.warn('Global config listener:', err.message)
        )
      );

      // 2. Own shop registry status
      unsubs.push(
        onSnapshot(
          doc(db, 'registered_shops', uid),
          (snap) => {
            if (snap.exists()) setMyRegistry(snap.data() as RegisteredShopDoc);
          },
          (err) => console.warn('Registry listener:', err.message)
        )
      );

      // 3. Shop document (creates default doc if first time on cloud)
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
          (err) => console.warn('Shop doc listener:', err.message)
        )
      );

      // 4. Products (realtime sync with Android!)
      unsubs.push(
        onSnapshot(
          query(getShopSubcollection(uid, shopId, 'products')),
          (snap) => setProducts(snap.docs.map((d) => d.data() as ProductDoc)),
          (err) => console.warn('Products listener:', err.message)
        )
      );

      // 5. Customers
      unsubs.push(
        onSnapshot(
          query(getShopSubcollection(uid, shopId, 'customers')),
          (snap) => setCustomers(snap.docs.map((d) => d.data() as CustomerDoc)),
          (err) => console.warn('Customers listener:', err.message)
        )
      );

      // 6. Sales
      unsubs.push(
        onSnapshot(
          query(getShopSubcollection(uid, shopId, 'sales')),
          (snap) => {
            const list = snap.docs
              .map((d) => d.data() as SaleDoc)
              .sort((a, b) => b.createdAt - a.createdAt);
            setSales(list);
          },
          (err) => console.warn('Sales listener:', err.message)
        )
      );

      // 7. Expenses
      unsubs.push(
        onSnapshot(
          query(getShopSubcollection(uid, shopId, 'expenses')),
          (snap) => {
            const list = snap.docs
              .map((d) => d.data() as ExpenseDoc)
              .sort((a, b) => b.createdAt - a.createdAt);
            setExpenses(list);
          },
          (err) => console.warn('Expenses listener:', err.message)
        )
      );

      // 8. Owner Super Admin Panel live shop list (ONLY for hashanbuddika1219@gmail.com)
      if (isSuperAdminEmail(u.email)) {
        unsubs.push(
          onSnapshot(
            collection(db, 'registered_shops'),
            (snap) => {
              const list = snap.docs
                .map((d) => d.data() as RegisteredShopDoc)
                .sort((a, b) => (b.lastSeenAt || 0) - (a.lastSeenAt || 0));
              setAllRegShops(list);
            },
            (err) => handleFirestoreError(err, OperationType.LIST, 'registered_shops')
          )
        );
      }
    });

    return () => {
      clearListeners();
      unsubAuth();
    };
  }, []);

  // Live online presence heartbeat (synced to Owner Admin Panel every 45s)
  const todayStats = useMemo(() => {
    const activeSales = sales.filter((sl) => sl.status !== 'CANCELLED' && sl.status !== 'RETURNED' && isTodayMs(sl.createdAt));
    const todaySalesCents = activeSales.reduce((acc, x) => acc + x.grandTotalCents, 0);
    const todayProfitCents = activeSales.reduce((acc, x) => acc + x.profitCents, 0);
    const todayExpensesCents = expenses.filter((e) => isTodayMs(e.createdAt)).reduce((acc, x) => acc + x.amountCents, 0);
    const activeProds = products.filter((p) => !p.isDeleted);
    const lowStockCount = activeProds.filter((p) => p.stockQty <= p.minStock).length;
    const customerDueCents = customers.filter((c) => !c.isDeleted).reduce((acc, x) => acc + x.outstandingCents, 0);
    return {
      todaySalesCents,
      todayNetProfitCents: todayProfitCents - todayExpensesCents,
      todayBills: activeSales.length,
      productCount: activeProds.length,
      lowStockCount,
      customerDueCents,
      customerCount: customers.filter((c) => !c.isDeleted).length,
    };
  }, [sales, expenses, products, customers]);

  useEffect(() => {
    if (!user) return;
    const pushBeat = (online: boolean) =>
      syncShopRegistryHeartbeat(
        user,
        shop,
        {
          productCount: todayStats.productCount,
          salesCount: sales.length,
          todaySalesCents: todayStats.todaySalesCents,
          customerCount: todayStats.customerCount,
        },
        online
      );
    pushBeat(true);
    const iv = setInterval(() => pushBeat(true), 45_000);
    const onHide = () => pushBeat(false);
    window.addEventListener('beforeunload', onHide);
    return () => {
      clearInterval(iv);
      window.removeEventListener('beforeunload', onHide);
    };
  }, [user, shop.name, todayStats.productCount, sales.length, todayStats.todaySalesCents]);

  const categories = useMemo(() => {
    const set = new Set<string>();
    products.filter((p) => !p.isDeleted).forEach((p) => {
      if (p.category) set.add(p.category);
    });
    return ['All', ...Array.from(set).sort()];
  }, [products]);

  const ensureSignedIn = async (): Promise<User | null> => {
    if (auth.currentUser) return auth.currentUser;
    const res = await signInWithGooglePopup();
    if (!res.ok) {
      if (
        res.errorCode === 'auth/popup-blocked' ||
        res.errorCode === 'auth/popup-closed-by-user' ||
        res.errorCode === 'auth/cancelled-popup-request' ||
        res.errorCode === 'auth/unauthorized-domain' ||
        window.self !== window.top
      ) {
        setPopupBlocked(true);
      }
      notify(res.message || 'Sign in with Google to save & sync your shop');
      return null;
    }
    setPopupBlocked(false);
    return auth.currentUser;
  };

  // Real-time Admin Enforcement Gate (matches Android — NEVER blocks Owner Super Admin!)
  const blockedMode = useMemo(() => {
    if (!user || isSuperAdmin) return null;
    if (globalConfig.maintenanceMode) return 'MAINTENANCE';
    if (myRegistry?.status === 'SUSPENDED') return 'SUSPENDED';
    if (myRegistry?.status === 'PENDING') return 'PENDING';
    if (myRegistry?.expiresAt && myRegistry.expiresAt > 0 && myRegistry.expiresAt < Date.now()) return 'EXPIRED';
    return null;
  }, [user, isSuperAdmin, globalConfig.maintenanceMode, myRegistry]);

  if (blockedMode) {
    return (
      <div style={{ minHeight: '100dvh', display: 'flex', alignItems: 'center', justifyContent: 'center', padding: 20 }}>
        <div className="card col" style={{ maxWidth: 420, textAlign: 'center', padding: 28 }}>
          <img src="/zelvo-logo.png" alt="ZELVO" style={{ width: 64, height: 64, margin: '0 auto', borderRadius: 16 }} />
          <h2 style={{ margin: '6px 0 0' }}>
            {blockedMode === 'MAINTENANCE'
              ? 'ZELVO Maintenance'
              : blockedMode === 'PENDING'
                ? 'Waiting for Activation'
                : 'Account Inactive'}
          </h2>
          <p style={{ color: 'var(--text-muted)', fontSize: 14, margin: 0 }}>
            {blockedMode === 'MAINTENANCE'
              ? globalConfig.maintenanceMessage || 'System maintenance is in progress.'
              : myRegistry?.suspendedReason ||
                `Please contact ZELVO support on WhatsApp: ${globalConfig.ownerSupportPhone || '078 318 0598'}`}
          </p>
          <button className="btn btn-outline" onClick={() => signOutUser()}>
            <LogOut size={16} /> Sign Out
          </button>
        </div>
      </div>
    );
  }

  const standaloneHref = (() => {
    const u = new URL(window.location.href);
    if (u.hostname === '127.0.0.1') u.hostname = 'localhost';
    return u.toString();
  })();

  const handleSaveProduct = async (p: ProductDoc) => {
    const u = await ensureSignedIn();
    if (!u) return;
    await saveProductDoc(u.uid, shop.id, { ...p, ownerUid: u.uid, shopId: shop.id });
    notify(p.isDeleted ? 'Product removed' : `Saved ${p.name}`);
  };

  const handleGenerateMissing = async (catName: string) => {
    const u = await ensureSignedIn();
    if (!u) return;
    const targets = products.filter(
      (p) => !p.isDeleted && (catName === 'All' || p.category === catName)
    );
    const n = await generateMissingBarcodesBatch(u.uid, shop.id, targets);
    notify(n > 0 ? `Generated EAN-13 barcodes for ${n} items!` : `All items in ${catName} already have barcodes ✓`);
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
    const map = new Map(products.map((p) => [p.id, p]));
    const sale = await recordSaleAtomic(
      u.uid,
      { ...shop, ownerUid: u.uid },
      args.cart,
      map,
      args.customer,
      args.paymentMethod,
      args.cashPaidCents,
      args.cardPaidCents,
      args.bankPaidCents,
      args.billDiscountCents,
      u.displayName || 'Owner'
    );
    notify(`Bill ${sale.invoiceNumber} saved!`);
    if (args.shouldPrint) {
      printReceiptAutoSize(shop, sale, args.cart, 'AUTO', printerWorkMode);
    }
    return sale;
  };

  const shareReceiptWhatsApp = (sale: SaleDoc) => {
    const txt = `*${shop.name}*\nInvoice: ${sale.invoiceNumber}\nDate: ${formatDateTime(sale.createdAt)}\nItems: ${sale.notes}\n*TOTAL: ${formatMoney(sale.grandTotalCents, shop.currency)}*\n${shop.receiptFooter}`;
    window.open(`https://wa.me/?text=${encodeURIComponent(txt)}`, '_blank', 'noopener,noreferrer');
  };

  const navItems: { id: NavTab; label: string; icon: React.ReactNode }[] = [
    { id: 'dashboard', label: s.navDashboard, icon: <Home size={19} /> },
    { id: 'pos', label: s.navPos, icon: <ShoppingBag size={19} /> },
    { id: 'inventory', label: s.navInventory, icon: <Package size={19} /> },
    { id: 'barcodes', label: s.navBarcodes, icon: <QrCode size={19} /> },
    { id: 'customers', label: s.navCustomers, icon: <Users size={19} /> },
    { id: 'more', label: s.navMore, icon: <MoreHorizontal size={19} /> },
  ];

  return (
    <div className="app-shell">
      {/* Desktop / iPad Sidebar */}
      <aside className="sidebar">
        <div className="brand-header">
          <img src="/zelvo-logo.png" alt="ZELVO" className="brand-logo" />
          <div style={{ minWidth: 0 }}>
            <div className="brand-title">ZELVO</div>
            <div className="brand-sub">v{APP_VERSION} • Smart POS</div>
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
        {isSuperAdmin && (
          <button
            className="nav-btn"
            style={{ marginTop: 6, background: '#0f172a', color: '#fff' }}
            onClick={() => {
              setTab('more');
              setMoreView('admin');
            }}
          >
            <ShieldCheck size={18} color="#4ade80" />
            <span>{s.ownerAdmin}</span>
          </button>
        )}
        <div style={{ marginTop: 'auto', paddingTop: 12, borderTop: '1px solid var(--border)' }}>
          <div className="row" style={{ gap: 4, marginBottom: 8 }}>
            {(['en', 'si', 'ta'] as LangCode[]).map((lc) => (
              <button
                key={lc}
                className={`chip ${lang === lc ? 'active' : ''}`}
                style={{ padding: '4px 9px', fontSize: 11 }}
                onClick={() => setLang(lc)}
              >
                {lc === 'en' ? 'EN' : lc === 'si' ? 'සිං' : 'தமி'}
              </button>
            ))}
          </div>
          {user ? (
            <button className="btn btn-outline" style={{ width: '100%' }} onClick={() => signOutUser()}>
              <LogOut size={15} /> {s.signOut}
            </button>
          ) : (
            <button className="btn btn-primary" style={{ width: '100%' }} onClick={() => ensureSignedIn()}>
              <LogIn size={15} /> {s.signInGoogle}
            </button>
          )}
        </div>
      </aside>

      {/* Main Content */}
      <main className="main-content">
        {/* Auto-Update Banner */}
        {updateAvailable && (
          <div className="update-banner">
            <span style={{ fontSize: 13, fontWeight: 700 }}>
              New ZELVO v{updateAvailable} update available!
            </span>
            <button
              className="btn btn-emerald btn-sm"
              onClick={() => window.location.reload()}
            >
              <RefreshCw size={14} /> Update Now
            </button>
          </div>
        )}

        {/* iPhone / iPad Safari Home Screen Install Banner */}
        {showIosBanner && (
          <div className="ios-tip">
            <span>{s.installIosTip}</span>
            <button
              className="btn btn-outline btn-sm"
              style={{ padding: '3px 6px' }}
              onClick={() => setShowIosBanner(false)}
            >
              <X size={13} />
            </button>
          </div>
        )}

        {/* Popup-Blocked / Embedded Webview Fallback */}
        {popupBlocked && !user && (
          <div className="card row-between" style={{ marginBottom: 12, borderColor: 'var(--amber)' }}>
            <span style={{ fontSize: 13, fontWeight: 600 }}>
              Pop-up sign-in was blocked in this preview window.
            </span>
            <a
              href={standaloneHref}
              target="_blank"
              rel="noopener noreferrer"
              className="btn btn-primary btn-sm"
              style={{ textDecoration: 'none' }}
            >
              <ExternalLink size={14} /> Open in Browser to Sign In
            </a>
          </div>
        )}

        {/* Global Admin Broadcast Banner */}
        {globalConfig.globalBanner && (
          <div className="card" style={{ marginBottom: 12, background: 'var(--blue-soft)', borderColor: 'var(--blue-tint)', padding: '10px 14px', fontSize: 13, fontWeight: 600, color: '#1e3a8a' }}>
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
                onClick={() => {
                  setTab('more');
                  setMoreView('admin');
                }}
              >
                <div className="row">
                  <ShieldCheck size={24} color="#4ade80" />
                  <div>
                    <div style={{ fontWeight: 800, fontSize: 15 }}>ZELVO Owner Admin Panel</div>
                    <div style={{ fontSize: 12, opacity: 0.78 }}>
                      {allRegShops.length} registered shops • Manage Activate / Deactivate
                    </div>
                  </div>
                </div>
                <span className="badge badge-emerald">OPEN</span>
              </button>
            )}

            <div className="hero-card col" style={{ gap: 8 }}>
              <div className="row-between">
                <span style={{ fontSize: 13, fontWeight: 700, opacity: 0.85 }}>{s.todaySales}</span>
                <span style={{ fontSize: 13, fontWeight: 700, opacity: 0.85 }}>
                  {todayStats.todayBills} {s.bills}
                </span>
              </div>
              <div className="tnum" style={{ fontSize: 32, fontWeight: 800, letterSpacing: '-0.02em' }}>
                {formatMoney(todayStats.todaySalesCents, shop.currency)}
              </div>
              <div style={{ fontSize: 13, opacity: 0.9 }}>
                {s.netProfit}: <strong className="tnum">{formatMoney(todayStats.todayNetProfitCents, shop.currency)}</strong>
              </div>
            </div>

            <div className="grid-2">
              <button className="btn btn-emerald" style={{ height: 52, fontSize: 15 }} onClick={() => setTab('pos')}>
                <ShoppingBag size={18} /> {s.startBilling}
              </button>
              <button className="btn btn-primary" style={{ height: 52, fontSize: 15 }} onClick={() => setTab('barcodes')}>
                <QrCode size={18} /> {s.navBarcodes}
              </button>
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
            printerWorkMode={printerWorkMode}
            onTogglePrinterMode={togglePrinterMode}
            onCheckout={handleCheckout}
            onToggleFavorite={async (p) => {
              const next = !p.isFavorite;
              await handleSaveProduct({ ...p, isFavorite: next });
              notify(next ? `★ Pinned ${p.name}` : `Unpinned ${p.name}`);
            }}
            onPrintReceipt={(sale, items) => printReceiptAutoSize(shop, sale, items, 'AUTO', printerWorkMode)}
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

        {/* TAB 5: CUSTOMERS */}
        {tab === 'customers' && (
          <div className="col" style={{ gap: 12 }}>
            <div className="row-between">
              <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>Customers ({customers.filter((c) => !c.isDeleted).length})</h1>
              <button className="btn btn-primary" onClick={() => setShowCustomerForm(true)}>
                <Plus size={16} /> Add Customer
              </button>
            </div>
            {customers.filter((c) => !c.isDeleted).length === 0 ? (
              <div className="card" style={{ textAlign: 'center', padding: 28, color: 'var(--text-subtle)' }}>
                No customers yet. Add customers to track credit balances.
              </div>
            ) : (
              customers
                .filter((c) => !c.isDeleted)
                .map((c) => (
                  <div key={c.id} className="card row-between">
                    <div>
                      <div style={{ fontWeight: 800, fontSize: 15 }}>{c.name}</div>
                      <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{c.phone || 'No phone'} • Purchased: {formatMoney(c.totalPurchasesCents, shop.currency)}</div>
                    </div>
                    <div style={{ textAlign: 'right' }}>
                      <div className="tnum" style={{ fontWeight: 800, color: c.outstandingCents > 0 ? 'var(--rose)' : 'var(--emerald)' }}>
                        {formatMoney(c.outstandingCents, shop.currency)}
                      </div>
                      {c.outstandingCents > 0 && (
                        <button
                          className="btn btn-outline btn-sm"
                          style={{ marginTop: 4 }}
                          onClick={async () => {
                            const u = await ensureSignedIn();
                            if (!u) return;
                            await saveCustomerDoc(u.uid, shop.id, {
                              ...c,
                              totalPaidCents: c.totalPaidCents + c.outstandingCents,
                              outstandingCents: 0,
                            });
                            notify(`Marked ${c.name} paid!`);
                          }}
                        >
                          Mark Paid
                        </button>
                      )}
                    </div>
                  </div>
                ))
            )}
          </div>
        )}

        {/* TAB 6: MORE HUB & SUB-VIEWS */}
        {tab === 'more' && (
          <div className="col" style={{ gap: 12 }}>
            {moreView !== 'hub' && (
              <button className="btn btn-outline btn-sm" style={{ alignSelf: 'flex-start' }} onClick={() => setMoreView('hub')}>
                ← Back to More
              </button>
            )}

            {moreView === 'hub' && (
              <>
                <h1 style={{ margin: 0, fontSize: 22, fontWeight: 800 }}>{s.navMore}</h1>
                <div className="card row-between" style={{ flexWrap: 'wrap' }}>
                  <div>
                    <div style={{ fontWeight: 800 }}>{user ? user.displayName || user.email : 'Not signed in'}</div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{user?.email || 'Sign in with Google to sync with Android'}</div>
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

                {isSuperAdmin && (
                  <button className="card row-between" style={{ background: '#0f172a', color: '#fff', cursor: 'pointer', width: '100%' }} onClick={() => setMoreView('admin')}>
                    <span className="row"><ShieldCheck size={20} color="#4ade80" /> <strong>{s.ownerAdmin}</strong></span>
                    <span>→</span>
                  </button>
                )}

                <div className="col" style={{ gap: 8 }}>
                  <button className="card row-between" style={{ cursor: 'pointer', width: '100%' }} onClick={() => setMoreView('bills')}>
                    <span className="row"><Receipt size={18} color="var(--blue)" /> <strong>Bills &amp; Invoices ({sales.length})</strong></span>
                    <span>→</span>
                  </button>
                  <button className="card row-between" style={{ cursor: 'pointer', width: '100%' }} onClick={() => setTab('barcodes')}>
                    <span className="row"><QrCode size={18} color="var(--emerald)" /> <strong>{s.barcodeStudio}</strong></span>
                    <span>→</span>
                  </button>
                  <button className="card row-between" style={{ cursor: 'pointer', width: '100%' }} onClick={() => setMoreView('expenses')}>
                    <span className="row"><Wallet size={18} color="var(--amber)" /> <strong>{s.expenses} ({expenses.length})</strong></span>
                    <span>→</span>
                  </button>
                  <button className="card row-between" style={{ cursor: 'pointer', width: '100%' }} onClick={() => setMoreView('settings')}>
                    <span className="row"><Settings size={18} color="var(--blue)" /> <strong>{s.receiptSettings}</strong></span>
                    <span>→</span>
                  </button>
                </div>
              </>
            )}

            {moreView === 'bills' && (
              <div className="col" style={{ gap: 8 }}>
                <h2 style={{ margin: 0 }}>Bills &amp; Invoices ({sales.length})</h2>
                {sales.length === 0 ? (
                  <div className="card" style={{ textAlign: 'center', color: 'var(--text-subtle)' }}>No bills yet.</div>
                ) : (
                  sales.slice(0, 60).map((sl) => (
                    <div key={sl.id} className="card col" style={{ gap: 6 }}>
                      <div className="row-between">
                        <strong>{sl.invoiceNumber}</strong>
                        <span className="badge badge-emerald">{sl.status}</span>
                      </div>
                      <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                        {sl.customerName || 'Walk-in'} • {formatDateTime(sl.createdAt)} • {sl.paymentMethod}
                      </div>
                      <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>{sl.notes}</div>
                      <div className="row-between">
                        <strong className="tnum" style={{ color: 'var(--blue)', fontSize: 16 }}>
                          {formatMoney(sl.grandTotalCents, shop.currency)}
                        </strong>
                        <div className="row">
                          <button className="btn btn-outline btn-sm" onClick={() => printReceiptAutoSize(shop, sl, [], 'AUTO', printerWorkMode)}>
                            <Printer size={13} /> Print
                          </button>
                          <button className="btn btn-outline btn-sm" onClick={() => shareReceiptWhatsApp(sl)}>
                            <Share2 size={13} /> WhatsApp
                          </button>
                        </div>
                      </div>
                    </div>
                  ))
                )}
              </div>
            )}

            {moreView === 'expenses' && (
              <div className="col" style={{ gap: 10 }}>
                <h2 style={{ margin: 0 }}>Shop Expenses</h2>
                <div className="card col" style={{ gap: 8 }}>
                  <div className="grid-2">
                    <select className="select" value={expCat} onChange={(e) => setExpCat(e.target.value as ExpenseDoc['category'])}>
                      {(['RENT', 'UTILITIES', 'SALARY', 'TRANSPORT', 'SUPPLIES', 'MAINTENANCE', 'OTHER'] as const).map((c) => (
                        <option key={c} value={c}>{c}</option>
                      ))}
                    </select>
                    <input className="input tnum" type="number" placeholder={`Amount (${shop.currency})`} value={expAmt} onChange={(e) => setExpAmt(e.target.value)} />
                  </div>
                  <input className="input" placeholder="Description (e.g. Electricity bill)" value={expDesc} onChange={(e) => setExpDesc(e.target.value)} />
                  <button
                    className="btn btn-primary"
                    onClick={async () => {
                      const u = await ensureSignedIn();
                      if (!u) return;
                      const cents = toCents(expAmt);
                      if (cents <= 0) {
                        notify('Enter expense amount');
                        return;
                      }
                      await addExpenseDoc(u.uid, shop.id, expCat, expDesc, cents, u.displayName || 'Owner');
                      setExpDesc('');
                      setExpAmt('');
                      notify('Expense recorded!');
                    }}
                  >
                    + Add Expense
                  </button>
                </div>
                {expenses.slice(0, 50).map((ex) => (
                  <div key={ex.id} className="card row-between">
                    <div>
                      <div style={{ fontWeight: 700 }}>{ex.description || ex.category}</div>
                      <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{ex.category} • {formatDateTime(ex.createdAt)}</div>
                    </div>
                    <strong className="tnum" style={{ color: 'var(--rose)' }}>{formatMoney(ex.amountCents, shop.currency)}</strong>
                  </div>
                ))}
              </div>
            )}

            {moreView === 'settings' && (
              <div className="card col" style={{ gap: 10 }}>
                <h2 style={{ margin: 0 }}>Shop &amp; Receipt Settings</h2>
                <div>
                  <label className="label">Shop Name</label>
                  <input className="input" value={shopDraft.name} onChange={(e) => setShopDraft({ ...shopDraft, name: e.target.value })} />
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
                <div>
                  <label className="label">1-Tap Printer Mode (බිල් ↔ ස්ටිකර්)</label>
                  <button
                    type="button"
                    className="btn btn-primary"
                    style={{
                      width: '100%',
                      background: printerWorkMode === 'LABEL' ? '#d97706' : 'var(--blue)',
                    }}
                    onClick={togglePrinterMode}
                  >
                    {printerWorkMode === 'LABEL'
                      ? '🏷️ Label Mode (XP-365B) — Tap to Switch → Receipt Mode'
                      : '🧾 Receipt Mode (POS) — Tap to Switch → Label Mode'}
                  </button>
                  <div style={{ fontSize: 12, color: 'var(--text-subtle)', marginTop: 6 }}>
                    XP-365B Hardware Switch: Printer OFF → Hold <strong>PAUSE</strong> + Power ON → 2 Beeps → Press <strong>FEED</strong> → Restart.
                  </div>
                </div>
                <div>
                  <label className="label">Paper Width (Bills &amp; Barcodes)</label>
                  <div className="row">
                    <button className={`chip ${shopDraft.paperWidthMm === 58 ? 'active' : ''}`} onClick={() => setShopDraft({ ...shopDraft, paperWidthMm: 58 })}>
                      58mm Standard
                    </button>
                    <button className={`chip ${shopDraft.paperWidthMm === 80 ? 'active' : ''}`} onClick={() => setShopDraft({ ...shopDraft, paperWidthMm: 80 })}>
                      80mm Wide (2-Up)
                    </button>
                  </div>
                </div>
                <div>
                  <label className="label">Receipt Footer Message</label>
                  <input className="input" value={shopDraft.receiptFooter} onChange={(e) => setShopDraft({ ...shopDraft, receiptFooter: e.target.value })} />
                </div>
                <button
                  className="btn btn-primary"
                  onClick={async () => {
                    const u = await ensureSignedIn();
                    if (!u) return;
                    await saveShopDoc(u.uid, { ...shopDraft, ownerUid: u.uid });
                    notify('Shop & Receipt settings saved & synced!');
                  }}
                >
                  Save Shop Settings
                </button>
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

      {/* Add Customer Modal */}
      {showCustomerForm && (
        <div className="modal-backdrop" onClick={() => setShowCustomerForm(false)}>
          <div className="modal-sheet col" onClick={(e) => e.stopPropagation()}>
            <div className="row-between">
              <strong style={{ fontSize: 17 }}>Add Customer</strong>
              <button className="btn btn-outline btn-sm" onClick={() => setShowCustomerForm(false)}><X size={16} /></button>
            </div>
            <div>
              <label className="label">Customer Name *</label>
              <input className="input" value={custName} onChange={(e) => setCustName(e.target.value)} />
            </div>
            <div>
              <label className="label">Phone</label>
              <input className="input" value={custPhone} onChange={(e) => setCustPhone(e.target.value)} />
            </div>
            <button
              className="btn btn-primary"
              onClick={async () => {
                if (!custName.trim()) return;
                const u = await ensureSignedIn();
                if (!u) return;
                await saveCustomerDoc(u.uid, shop.id, {
                  id: makeId('cus'),
                  shopId: shop.id,
                  ownerUid: u.uid,
                  name: custName.trim(),
                  phone: custPhone.trim(),
                  address: '',
                  creditLimitCents: 0,
                  discountPercent: 0,
                  totalPurchasesCents: 0,
                  totalPaidCents: 0,
                  outstandingCents: 0,
                  isDeleted: false,
                  updatedAt: Date.now(),
                });
                setCustName('');
                setCustPhone('');
                setShowCustomerForm(false);
                notify('Customer saved!');
              }}
            >
              Save Customer
            </button>
          </div>
        </div>
      )}

      {toast && <div className="toast">{toast}</div>}
    </div>
  );
}
