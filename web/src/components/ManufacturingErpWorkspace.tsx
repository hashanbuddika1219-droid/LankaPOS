import React, { useEffect, useMemo, useState } from 'react';
import {
  Plus,
  LayoutDashboard,
  Boxes,
  Warehouse,
  Layers,
  ClipboardList,
  FileInput,
  PackageCheck,
  PackageMinus,
  Undo2,
  Factory,
  Package,
  ShieldCheck,
  Gauge,
  Truck,
  ShoppingBag,
  Calculator,
  Users,
  BarChart3,
  Settings,
  Folder,
  ArrowUp,
  ArrowDown,
  Edit3,
  Trash2,
  RotateCcw,
  CheckCircle2,
  AlertTriangle,
  Lock,
  Menu as MenuIcon,
  X,
  History,
  Sliders,
  Sparkles,
  Search,
  ChevronRight,
  Eye,
  EyeOff,
} from 'lucide-react';
import type { ShopDoc } from '../types';
import {
  ERP_DEFAULT_ROLES,
  ERP_ICON_OPTIONS,
  ERP_MODULE_CATALOG,
  type ErpAuditLogDoc,
  type ErpMenuDoc,
  type ErpModuleDoc,
  type ErpModuleKey,
  type ErpSettingsDoc,
  getErpModuleMeta,
} from '../erpTypes';
import {
  archiveErpMenu,
  clearAllSampleMenus,
  createErpMenu,
  createOptionalSampleMenu,
  ensureErpInitialized,
  permanentlyDeleteErpMenu,
  reorderErpMenus,
  restoreErpMenu,
  subscribeErpAuditLogs,
  subscribeErpMenus,
  subscribeErpModules,
  subscribeErpSettings,
  toggleErpModule,
  updateErpMenu,
} from '../erpService';
import { formatDateTime } from '../utils';
import {
  computeJobVarianceSummary,
  formatOrderStatusLabel,
  isOrderClosedStatus,
  todayIsoDate,
  type ErpInventoryItemDoc,
  type ErpJobLineDoc,
  type ErpJobOrderDoc,
  type ErpSetupRecordDoc,
  type ErpStockTxnDoc,
} from '../erpOpsTypes';
import {
  subscribeErpInventoryItems,
  subscribeErpJobLines,
  subscribeErpJobOrders,
  subscribeErpSetupRecords,
  subscribeErpStockTxns,
} from '../erpOpsService';
import { ManufacturingErpModuleRenderer } from './ManufacturingErpModules';

interface Props {
  uid: string;
  shop: ShopDoc;
  actorName: string;
  onNotify: (msg: string) => void;
  onOpenShopSettings: () => void;
}

type SystemView =
  | 'home'
  | 'jobs'
  | 'stock'
  | 'materials'
  | 'production'
  | 'quality'
  | 'warehouse'
  | 'purchasing'
  | 'suppliers'
  | 'customers'
  | 'employees'
  | 'finance'
  | 'reports'
  | 'setup'
  | 'menu_view'
  | 'menu_manager'
  | 'module_manager'
  | 'audit_logs';

function ErpIcon({ name, size = 16 }: { name: string; size?: number }) {
  switch (name) {
    case 'layout-dashboard':
      return <LayoutDashboard size={size} />;
    case 'boxes':
      return <Boxes size={size} />;
    case 'warehouse':
      return <Warehouse size={size} />;
    case 'layers':
      return <Layers size={size} />;
    case 'clipboard-list':
      return <ClipboardList size={size} />;
    case 'file-input':
      return <FileInput size={size} />;
    case 'package-check':
      return <PackageCheck size={size} />;
    case 'package-minus':
      return <PackageMinus size={size} />;
    case 'undo-2':
      return <Undo2 size={size} />;
    case 'factory':
      return <Factory size={size} />;
    case 'package':
      return <Package size={size} />;
    case 'shield-check':
      return <ShieldCheck size={size} />;
    case 'gauge':
      return <Gauge size={size} />;
    case 'truck':
      return <Truck size={size} />;
    case 'shopping-bag':
      return <ShoppingBag size={size} />;
    case 'calculator':
      return <Calculator size={size} />;
    case 'users':
      return <Users size={size} />;
    case 'bar-chart-3':
      return <BarChart3 size={size} />;
    case 'settings':
      return <Settings size={size} />;
    default:
      return <Folder size={size} />;
  }
}

export const ManufacturingErpWorkspace: React.FC<Props> = ({
  uid,
  shop,
  actorName,
  onNotify,
  onOpenShopSettings,
}) => {
  const [settings, setSettings] = useState<ErpSettingsDoc | null>(null);
  const [menus, setMenus] = useState<ErpMenuDoc[]>([]);
  const [modules, setModules] = useState<ErpModuleDoc[]>([]);
  const [auditLogs, setAuditLogs] = useState<ErpAuditLogDoc[]>([]);
  const [setupRecords, setSetupRecords] = useState<ErpSetupRecordDoc[]>([]);
  const [inventoryItems, setInventoryItems] = useState<ErpInventoryItemDoc[]>([]);
  const [stockTxns, setStockTxns] = useState<ErpStockTxnDoc[]>([]);
  const [jobOrders, setJobOrders] = useState<ErpJobOrderDoc[]>([]);
  const [jobLines, setJobLines] = useState<ErpJobLineDoc[]>([]);
  const [loading, setLoading] = useState(true);
  const [initError, setInitError] = useState<string | null>(null);

  const [systemView, setSystemView] = useState<SystemView>('home');
  const [selectedMenuId, setSelectedMenuId] = useState<string | null>(null);
  const [mobileNavOpen, setMobileNavOpen] = useState(false);
  const [manageOpen, setManageOpen] = useState(false);

  // Add / Edit Menu Modal State
  const [menuModalOpen, setMenuModalOpen] = useState(false);
  const [editingMenu, setEditingMenu] = useState<ErpMenuDoc | null>(null);
  const [formName, setFormName] = useState('');
  const [formIcon, setFormIcon] = useState('layout-dashboard');
  const [formDesc, setFormDesc] = useState('');
  const [formOrder, setFormOrder] = useState('1');
  const [formParentId, setFormParentId] = useState('');
  const [formModuleKey, setFormModuleKey] = useState<ErpModuleKey>('dashboard');
  const [formRoles, setFormRoles] = useState<string[]>(ERP_DEFAULT_ROLES.map((r) => r.id));
  const [formActive, setFormActive] = useState(true);
  const [savingMenu, setSavingMenu] = useState(false);

  // Confirmation Dialog State
  const [deleteTarget, setDeleteTarget] = useState<{ menu: ErpMenuDoc; permanent: boolean } | null>(null);
  const [confirmClearSample, setConfirmClearSample] = useState(false);
  const [moduleSearch, setModuleSearch] = useState('');
  const [auditSearch, setAuditSearch] = useState('');

  const actor = useMemo(
    () => ({ uid, name: actorName || shop.name || 'Company Admin', role: 'Company Owner' }),
    [uid, actorName, shop.name]
  );

  useEffect(() => {
    let cancelled = false;
    setLoading(true);
    setInitError(null);

    ensureErpInitialized(uid, shop.id, { currency: shop.currency, timeZone: shop.timeZone }, actor)
      .catch((err) => {
        if (!cancelled) {
          console.error('ERP init error:', err);
          setInitError(err instanceof Error ? err.message : 'Unable to initialize ERP tenant.');
        }
      })
      .finally(() => {
        if (!cancelled) setLoading(false);
      });

    const unsubSettings = subscribeErpSettings(uid, shop.id, setSettings);
    const unsubMenus = subscribeErpMenus(uid, shop.id, (list) => {
      setMenus(list);
      setSelectedMenuId((prev) => {
        if (prev && list.some((m) => m.id === prev && !m.isArchived && m.isActive)) return prev;
        const firstActive = list.find((m) => !m.isArchived && m.isActive);
        return firstActive ? firstActive.id : null;
      });
    });
    const unsubModules = subscribeErpModules(uid, shop.id, setModules);
    const unsubLogs = subscribeErpAuditLogs(uid, shop.id, setAuditLogs);
    const unsubSetup = subscribeErpSetupRecords(uid, shop.id, setSetupRecords);
    const unsubItems = subscribeErpInventoryItems(uid, shop.id, setInventoryItems);
    const unsubTxns = subscribeErpStockTxns(uid, shop.id, setStockTxns);
    const unsubJobs = subscribeErpJobOrders(uid, shop.id, setJobOrders);
    const unsubJobLines = subscribeErpJobLines(uid, shop.id, setJobLines);

    return () => {
      cancelled = true;
      unsubSettings();
      unsubMenus();
      unsubModules();
      unsubLogs();
      unsubSetup();
      unsubItems();
      unsubTxns();
      unsubJobs();
      unsubJobLines();
    };
  }, [uid, shop.id]);

  const moduleEnabledMap = useMemo(() => {
    const map = new Map<string, boolean>();
    modules.forEach((m) => map.set(m.moduleKey, m.isEnabled));
    return map;
  }, [modules]);

  const liveMenus = useMemo(
    () => menus.filter((m) => !m.isArchived).sort((a, b) => a.displayOrder - b.displayOrder || a.createdAt - b.createdAt),
    [menus]
  );
  const archivedMenus = useMemo(() => menus.filter((m) => m.isArchived), [menus]);
  const activeNavMenus = useMemo(() => liveMenus.filter((m) => m.isActive), [liveMenus]);
  const topLevelNavMenus = useMemo(
    () => activeNavMenus.filter((m) => !m.parentMenuId || !activeNavMenus.some((p) => p.id === m.parentMenuId)),
    [activeNavMenus]
  );
  const childrenByParent = useMemo(() => {
    const map = new Map<string, ErpMenuDoc[]>();
    activeNavMenus.forEach((m) => {
      if (m.parentMenuId) {
        const list = map.get(m.parentMenuId) || [];
        list.push(m);
        map.set(m.parentMenuId, list);
      }
    });
    return map;
  }, [activeNavMenus]);

  const hasSampleMenus = useMemo(() => menus.some((m) => m.isSample), [menus]);
  const enabledModulesCount = useMemo(() => modules.filter((m) => m.isEnabled).length, [modules]);
  const selectedMenu = useMemo(
    () => liveMenus.find((m) => m.id === selectedMenuId) || null,
    [liveMenus, selectedMenuId]
  );

  const openCreateMenuModal = (presetModuleKey?: ErpModuleKey, presetParentId = '') => {
    const modMeta = getErpModuleMeta(presetModuleKey || 'dashboard');
    setEditingMenu(null);
    setFormName(presetModuleKey ? modMeta.defaultName : '');
    setFormIcon(presetModuleKey ? modMeta.defaultIcon : 'layout-dashboard');
    setFormDesc('');
    setFormOrder(String(liveMenus.length + 1));
    setFormParentId(presetParentId);
    setFormModuleKey(presetModuleKey || 'dashboard');
    setFormRoles(ERP_DEFAULT_ROLES.map((r) => r.id));
    setFormActive(true);
    setMenuModalOpen(true);
  };

  const openEditMenuModal = (menu: ErpMenuDoc) => {
    setEditingMenu(menu);
    setFormName(menu.name);
    setFormIcon(menu.icon);
    setFormDesc(menu.description);
    setFormOrder(String(menu.displayOrder));
    setFormParentId(menu.parentMenuId);
    setFormModuleKey(menu.moduleKey);
    setFormRoles(menu.allowedRoleIds.length > 0 ? menu.allowedRoleIds : ERP_DEFAULT_ROLES.map((r) => r.id));
    setFormActive(menu.isActive);
    setMenuModalOpen(true);
  };

  const handleSaveMenu = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!formName.trim()) {
      onNotify('Menu name is required.');
      return;
    }
    setSavingMenu(true);
    try {
      const orderNum = Math.max(1, parseInt(formOrder, 10) || liveMenus.length + 1);
      if (editingMenu) {
        await updateErpMenu(
          uid,
          shop.id,
          editingMenu,
          {
            name: formName.trim(),
            icon: formIcon,
            description: formDesc.trim(),
            displayOrder: orderNum,
            parentMenuId: formParentId,
            moduleKey: formModuleKey,
            allowedRoleIds: formRoles,
            isActive: formActive,
          },
          actor
        );
        onNotify(`Updated menu "${formName.trim()}"`);
      } else {
        const created = await createErpMenu(
          uid,
          shop.id,
          {
            name: formName.trim(),
            icon: formIcon,
            description: formDesc.trim(),
            displayOrder: orderNum,
            parentMenuId: formParentId,
            moduleKey: formModuleKey,
            allowedRoleIds: formRoles,
            isActive: formActive,
            isSample: false,
          },
          actor
        );
        setSelectedMenuId(created.id);
        setSystemView('menu_view');
        onNotify(`Added menu "${created.name}"`);
      }
      setMenuModalOpen(false);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to save menu');
    } finally {
      setSavingMenu(false);
    }
  };

  const handleMoveMenu = async (menuId: string, direction: -1 | 1) => {
    const idx = liveMenus.findIndex((m) => m.id === menuId);
    const swapIdx = idx + direction;
    if (idx < 0 || swapIdx < 0 || swapIdx >= liveMenus.length) return;
    const next = [...liveMenus];
    const [moved] = next.splice(idx, 1);
    next.splice(swapIdx, 0, moved);
    try {
      await reorderErpMenus(uid, shop.id, next, actor);
      onNotify('Menu order updated');
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to reorder menus');
    }
  };

  const handleToggleMenuActive = async (menu: ErpMenuDoc) => {
    try {
      await updateErpMenu(
        uid,
        shop.id,
        menu,
        { isActive: !menu.isActive },
        actor,
        `${!menu.isActive ? 'Enabled' : 'Disabled'} menu "${menu.name}".`
      );
      onNotify(`${menu.name} ${!menu.isActive ? 'enabled' : 'disabled'}`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to update menu status');
    }
  };

  const handleConfirmDeleteMenu = async () => {
    if (!deleteTarget) return;
    const { menu, permanent } = deleteTarget;
    try {
      if (permanent) {
        await permanentlyDeleteErpMenu(uid, shop.id, menu, actor);
        onNotify(`Permanently deleted menu "${menu.name}" (business records untouched)`);
      } else {
        await archiveErpMenu(uid, shop.id, menu, actor);
        onNotify(`Archived menu "${menu.name}" — restore anytime from Archived Menus`);
      }
      if (selectedMenuId === menu.id) setSelectedMenuId(null);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to remove menu');
    } finally {
      setDeleteTarget(null);
    }
  };

  const handleRestoreMenu = async (menu: ErpMenuDoc) => {
    try {
      await restoreErpMenu(uid, shop.id, menu, actor);
      onNotify(`Restored menu "${menu.name}"`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to restore menu');
    }
  };

  const handleToggleModule = async (mod: ErpModuleDoc) => {
    try {
      await toggleErpModule(uid, shop.id, mod, !mod.isEnabled, actor);
      onNotify(`${mod.displayName} ${!mod.isEnabled ? 'enabled' : 'disabled'}`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Unable to toggle module');
    }
  };

  const handleClearSampleData = async () => {
    try {
      const removed = await clearAllSampleMenus(uid, shop.id, actor);
      onNotify(`Cleared ${removed} SAMPLE / DEMO item(s). Clean workspace ready.`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to clear sample data');
    } finally {
      setConfirmClearSample(false);
    }
  };

  const filteredModules = useMemo(() => {
    const q = moduleSearch.trim().toLowerCase();
    return modules.filter((m) => {
      if (!q) return true;
      const meta = getErpModuleMeta(m.moduleKey);
      return (
        m.displayName.toLowerCase().includes(q) ||
        meta.category.toLowerCase().includes(q) ||
        meta.description.toLowerCase().includes(q)
      );
    });
  }, [modules, moduleSearch]);

  const filteredAuditLogs = useMemo(() => {
    const q = auditSearch.trim().toLowerCase();
    if (!q) return auditLogs;
    return auditLogs.filter(
      (l) =>
        l.action.toLowerCase().includes(q) ||
        l.summary.toLowerCase().includes(q) ||
        l.actorName.toLowerCase().includes(q) ||
        l.entityType.toLowerCase().includes(q)
    );
  }, [auditLogs, auditSearch]);

  const activeJobsCount = useMemo(() => jobOrders.filter((j) => j.status !== 'PCN_CLOSED').length, [jobOrders]);
  const activeStockItems = useMemo(() => inventoryItems.filter((i) => !i.isArchived), [inventoryItems]);
  const lowStockItemsCount = useMemo(() => activeStockItems.filter((i) => i.minStock > 0 && i.currentStock <= i.minStock).length, [activeStockItems]);
  const redVarianceCount = useMemo(
    () => jobOrders.filter((j) => computeJobVarianceSummary(j, jobLines.filter((l) => l.jobOrderId === j.id)).statusColor === 'RED').length,
    [jobOrders, jobLines]
  );

  const navBtnStyle = (active: boolean): React.CSSProperties => ({
    display: 'flex',
    alignItems: 'center',
    gap: 9,
    width: '100%',
    textAlign: 'left',
    padding: '9px 11px',
    borderRadius: 10,
    border: active ? '1px solid rgba(37,99,235,0.35)' : '1px solid transparent',
    background: active ? 'rgba(37,99,235,0.1)' : 'transparent',
    color: active ? '#2563eb' : 'var(--text, #0f172a)',
    fontWeight: active ? 800 : 600,
    fontSize: 13.5,
    cursor: 'pointer',
  });

  const SidebarContent = (
    <div style={{ display: 'flex', flexDirection: 'column', height: '100%', gap: 10 }}>
      {/* Company Header */}
      <div
        style={{
          padding: '10px 12px',
          borderRadius: 12,
          background: 'var(--bg-soft, #f8fafc)',
          border: '1px solid var(--border, #e2e8f0)',
        }}
      >
        <div style={{ display: 'flex', alignItems: 'center', gap: 8 }}>
          <div
            style={{
              width: 34,
              height: 34,
              borderRadius: 10,
              background: 'rgba(37,99,235,0.1)',
              color: '#2563eb',
              display: 'flex',
              alignItems: 'center',
              justifyContent: 'center',
              flexShrink: 0,
            }}
          >
            <Factory size={18} />
          </div>
          <div style={{ minWidth: 0 }}>
            <div style={{ fontWeight: 800, fontSize: 13.5, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>
              {shop.name}
            </div>
            <div style={{ fontSize: 11, color: 'var(--text-subtle, #64748b)', fontWeight: 600 }}>
              Manufacturing ERP
            </div>
          </div>
        </div>
      </div>

      {/* Organized 14-Section Enterprise Navigation */}
      <div style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
        <div style={{ fontSize: 10, fontWeight: 800, letterSpacing: '0.06em', textTransform: 'uppercase', color: 'var(--text-subtle, #64748b)', padding: '2px 6px' }}>
          Daily Operations
        </div>
        <button type="button" style={navBtnStyle(systemView === 'home')} onClick={() => { setSystemView('home'); setMobileNavOpen(false); }}>
          <LayoutDashboard size={15} /><span style={{ flex: 1 }}>1. Dashboard</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'jobs')} onClick={() => { setSystemView('jobs'); setMobileNavOpen(false); }}>
          <ClipboardList size={15} /><span style={{ flex: 1 }}>2. Orders</span>
          {activeJobsCount > 0 && <span className="badge badge-blue" style={{ fontSize: 10 }}>{activeJobsCount}</span>}
        </button>
        <button type="button" style={navBtnStyle(systemView === 'stock')} onClick={() => { setSystemView('stock'); setMobileNavOpen(false); }}>
          <Boxes size={15} /><span style={{ flex: 1 }}>3. Inventory</span>
          {lowStockItemsCount > 0 && <span className="badge" style={{ fontSize: 10, background: '#fef2f2', color: '#dc2626', fontWeight: 800 }}>{lowStockItemsCount} low</span>}
        </button>
        <button type="button" style={navBtnStyle(systemView === 'materials')} onClick={() => { setSystemView('materials'); setMobileNavOpen(false); }}>
          <Layers size={15} /><span style={{ flex: 1 }}>4. Materials</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'production')} onClick={() => { setSystemView('production'); setMobileNavOpen(false); }}>
          <Factory size={15} /><span style={{ flex: 1 }}>5. Production &amp; BOM</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'quality')} onClick={() => { setSystemView('quality'); setMobileNavOpen(false); }}>
          <ShieldCheck size={15} /><span style={{ flex: 1 }}>6. Quality Control</span>
        </button>

        <div style={{ fontSize: 10, fontWeight: 800, letterSpacing: '0.06em', textTransform: 'uppercase', color: 'var(--text-subtle, #64748b)', padding: '8px 6px 2px' }}>
          Supply Chain &amp; People
        </div>
        <button type="button" style={navBtnStyle(systemView === 'warehouse')} onClick={() => { setSystemView('warehouse'); setMobileNavOpen(false); }}>
          <Warehouse size={15} /><span style={{ flex: 1 }}>7. Warehouse</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'purchasing')} onClick={() => { setSystemView('purchasing'); setMobileNavOpen(false); }}>
          <ShoppingBag size={15} /><span style={{ flex: 1 }}>8. Purchasing</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'suppliers')} onClick={() => { setSystemView('suppliers'); setMobileNavOpen(false); }}>
          <Truck size={15} /><span style={{ flex: 1 }}>9. Suppliers</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'customers')} onClick={() => { setSystemView('customers'); setMobileNavOpen(false); }}>
          <Users size={15} /><span style={{ flex: 1 }}>10. Customers</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'employees')} onClick={() => { setSystemView('employees'); setMobileNavOpen(false); }}>
          <Users size={15} /><span style={{ flex: 1 }}>11. Employees</span>
        </button>

        <div style={{ fontSize: 10, fontWeight: 800, letterSpacing: '0.06em', textTransform: 'uppercase', color: 'var(--text-subtle, #64748b)', padding: '8px 6px 2px' }}>
          Finance, Reports &amp; Setup
        </div>
        <button type="button" style={navBtnStyle(systemView === 'finance')} onClick={() => { setSystemView('finance'); setMobileNavOpen(false); }}>
          <Calculator size={15} /><span style={{ flex: 1 }}>12. Finance</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'reports')} onClick={() => { setSystemView('reports'); setMobileNavOpen(false); }}>
          <BarChart3 size={15} /><span style={{ flex: 1 }}>13. Reports</span>
          <span className="badge" style={{ fontSize: 10 }}>7 Cats</span>
        </button>
        <button type="button" style={navBtnStyle(systemView === 'setup')} onClick={() => { setSystemView('setup'); setMobileNavOpen(false); }}>
          <Settings size={15} /><span style={{ flex: 1 }}>14. Settings</span>
        </button>
      </div>

      {/* Custom Extra Menus + Single + ADD MENU */}
      <div style={{ flex: 1, overflowY: 'auto', borderTop: '1px solid var(--border, #e2e8f0)', paddingTop: 10, display: 'flex', flexDirection: 'column', gap: 4 }}>
        <div className="row-between" style={{ padding: '0 4px 4px' }}>
          <span style={{ fontSize: 10.5, fontWeight: 800, letterSpacing: '0.05em', textTransform: 'uppercase', color: 'var(--text-subtle, #64748b)' }}>
            Extra Menus ({activeNavMenus.length})
          </span>
        </div>
        <button
          type="button"
          className="btn btn-outline btn-sm"
          style={{ width: '100%', justifyContent: 'center', gap: 6, fontWeight: 800, borderStyle: 'dashed' }}
          onClick={() => {
            setMobileNavOpen(false);
            openCreateMenuModal();
          }}
        >
          <Plus size={15} /> + ADD MENU
        </button>

        {topLevelNavMenus.map((menu) => {
          const submenus = childrenByParent.get(menu.id) || [];
          const isSelected = systemView === 'menu_view' && selectedMenuId === menu.id;
          return (
            <div key={menu.id} style={{ display: 'flex', flexDirection: 'column', gap: 2 }}>
              <button
                type="button"
                onClick={() => {
                  setSelectedMenuId(menu.id);
                  setSystemView('menu_view');
                  setMobileNavOpen(false);
                }}
                style={navBtnStyle(isSelected)}
              >
                <ErpIcon name={menu.icon} size={15} />
                <span style={{ flex: 1, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{menu.name}</span>
                {menu.isSample && (
                  <span style={{ fontSize: 9.5, fontWeight: 800, padding: '1px 6px', borderRadius: 999, background: '#fef3c7', color: '#b45309' }}>
                    DEMO
                  </span>
                )}
              </button>
              {submenus.length > 0 && (
                <div style={{ paddingLeft: 18, display: 'flex', flexDirection: 'column', gap: 2 }}>
                  {submenus.map((sub) => {
                    const subSelected = systemView === 'menu_view' && selectedMenuId === sub.id;
                    return (
                      <button
                        key={sub.id}
                        type="button"
                        onClick={() => {
                          setSelectedMenuId(sub.id);
                          setSystemView('menu_view');
                          setMobileNavOpen(false);
                        }}
                        style={{ ...navBtnStyle(subSelected), fontSize: 12.5, padding: '6px 9px' }}
                      >
                        <ChevronRight size={12} />
                        <ErpIcon name={sub.icon} size={13} />
                        <span style={{ flex: 1, overflow: 'hidden', textOverflow: 'ellipsis', whiteSpace: 'nowrap' }}>{sub.name}</span>
                      </button>
                    );
                  })}
                </div>
              )}
            </div>
          );
        })}
      </div>

      {/* Collapsible Manage Accordion (Hidden by default so daily workflow stays clean) */}
      <div style={{ borderTop: '1px solid var(--border, #e2e8f0)', paddingTop: 8, display: 'flex', flexDirection: 'column', gap: 4 }}>
        <button
          type="button"
          onClick={() => setManageOpen((o) => !o)}
          style={{
            display: 'flex',
            alignItems: 'center',
            gap: 8,
            padding: '7px 10px',
            borderRadius: 8,
            border: 'none',
            background: 'var(--bg-soft, #f8fafc)',
            color: 'var(--text-muted, #475569)',
            fontWeight: 800,
            fontSize: 12.5,
            cursor: 'pointer',
            textAlign: 'left',
          }}
        >
          <Settings size={14} />
          <span style={{ flex: 1 }}>Manage &amp; Setup</span>
          <span style={{ fontSize: 11 }}>{manageOpen ? '▲' : '▼'}</span>
        </button>
        {manageOpen && (
          <div style={{ display: 'flex', flexDirection: 'column', gap: 2, paddingLeft: 4 }}>
            <button type="button" style={{ ...navBtnStyle(systemView === 'setup'), fontSize: 12.5, padding: '7px 10px' }} onClick={() => { setSystemView('setup'); setMobileNavOpen(false); }}>
              <Sliders size={14} /> Company Setup &amp; Fields
            </button>
            <button type="button" style={{ ...navBtnStyle(systemView === 'menu_manager'), fontSize: 12.5, padding: '7px 10px' }} onClick={() => { setSystemView('menu_manager'); setMobileNavOpen(false); }}>
              <MenuIcon size={14} /> Menu Manager
            </button>
            <button type="button" style={{ ...navBtnStyle(systemView === 'module_manager'), fontSize: 12.5, padding: '7px 10px' }} onClick={() => { setSystemView('module_manager'); setMobileNavOpen(false); }}>
              <Boxes size={14} /> Modules ({enabledModulesCount}/{ERP_MODULE_CATALOG.length})
            </button>
            <button type="button" style={{ ...navBtnStyle(systemView === 'audit_logs'), fontSize: 12.5, padding: '7px 10px' }} onClick={() => { setSystemView('audit_logs'); setMobileNavOpen(false); }}>
              <History size={14} /> Activity Log
            </button>
            <button type="button" style={{ ...navBtnStyle(false), fontSize: 12.5, padding: '7px 10px' }} onClick={() => { setMobileNavOpen(false); onOpenShopSettings(); }}>
              <Settings size={14} /> Company Profile
            </button>
          </div>
        )}
      </div>
    </div>
  );

  return (
    <div style={{ display: 'flex', flexDirection: 'column', gap: 14 }}>
      {/* Mobile Drawer Toggle Header */}
      <div
        className="card row-between"
        style={{
          padding: '10px 14px',
          display: 'flex',
          alignItems: 'center',
          gap: 10,
          flexWrap: 'wrap',
        }}
      >
        <div className="row" style={{ gap: 10, minWidth: 0 }}>
          <button
            type="button"
            className="btn btn-outline btn-sm mobile-only-btn"
            onClick={() => setMobileNavOpen(true)}
            aria-label="Open ERP Navigation"
          >
            <MenuIcon size={17} /> Menu
          </button>
          <div>
            <div style={{ fontWeight: 900, fontSize: 16 }}>
              Manufacturing ERP &amp; Inventory Management System
            </div>
            <div style={{ fontSize: 12, color: 'var(--text-subtle, #64748b)' }}>
              {shop.name} • Isolated Multi-Tenant Workspace • Currency: {settings?.currency || shop.currency}
            </div>
          </div>
        </div>
        <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
          <span
            style={{
              display: 'inline-flex',
              alignItems: 'center',
              gap: 5,
              fontSize: 11.5,
              fontWeight: 700,
              padding: '4px 10px',
              borderRadius: 999,
              background: 'rgba(16,185,129,0.1)',
              color: '#059669',
            }}
          >
            <Lock size={12} /> Tenant Isolated
          </span>
          {hasSampleMenus && (
            <button
              type="button"
              className="btn btn-outline btn-sm"
              style={{ color: '#b45309', borderColor: '#fcd34d' }}
              onClick={() => setConfirmClearSample(true)}
            >
              <Trash2 size={13} /> Remove SAMPLE / DEMO
            </button>
          )}
        </div>
      </div>

      {initError && (
        <div
          className="card"
          style={{
            borderColor: '#fca5a5',
            background: '#fef2f2',
            color: '#991b1b',
            fontSize: 13,
            fontWeight: 600,
          }}
        >
          {initError}
        </div>
      )}

      {/* Main Split Workspace: Enterprise Left Sidebar + Content */}
      <div
        style={{
          display: 'grid',
          gridTemplateColumns: 'minmax(0, 1fr)',
          gap: 14,
        }}
        className="erp-shell-grid"
      >
        <style>{`
          @media (min-width: 960px) {
            .erp-shell-grid {
              grid-template-columns: 268px minmax(0, 1fr) !important;
              align-items: start;
            }
          }
        `}</style>

        {/* Desktop Sidebar */}
        <aside
          className="card desktop-only-block"
          style={{
            padding: 14,
            position: 'sticky',
            top: 76,
            maxHeight: 'calc(100vh - 100px)',
            display: 'flex',
            flexDirection: 'column',
          }}
        >
          {SidebarContent}
        </aside>

        {/* Mobile Drawer */}
        {mobileNavOpen && (
          <div className="modal-backdrop" onClick={() => setMobileNavOpen(false)}>
            <div
              className="card"
              onClick={(e) => e.stopPropagation()}
              style={{
                position: 'fixed',
                left: 0,
                top: 0,
                bottom: 0,
                width: 'min(300px, 86vw)',
                borderRadius: 0,
                padding: 16,
                overflowY: 'auto',
                zIndex: 1000,
              }}
            >
              <div className="row-between" style={{ marginBottom: 10 }}>
                <span style={{ fontWeight: 800, fontSize: 14 }}>ERP Navigation</span>
                <button className="btn btn-outline btn-sm" onClick={() => setMobileNavOpen(false)}>
                  <X size={16} />
                </button>
              </div>
              {SidebarContent}
            </div>
          </div>
        )}

        {/* Primary Right Content Area */}
        <section style={{ display: 'flex', flexDirection: 'column', gap: 14, minWidth: 0 }}>
          {loading ? (
            <div className="card" style={{ padding: 36, textAlign: 'center', color: 'var(--text-subtle)' }}>
              Initializing secure Manufacturing ERP workspace...
            </div>
          ) : systemView === 'home' ? (
            (() => {
              const today = todayIsoDate();
              const pendingOrders = jobOrders.filter((j) => ['DRAFT', 'PENDING_APPROVAL', 'MATERIALS_PENDING', 'OPEN', 'REQUESTED'].includes(j.status)).length;
              const inProdOrders = jobOrders.filter((j) => j.status === 'IN_PRODUCTION' || j.status === 'QUALITY_CHECKING').length;
              const completedOrders = jobOrders.filter((j) => j.status === 'COMPLETED' || j.status === 'DELIVERED' || isOrderClosedStatus(j.status)).length;
              const rawMaterialStockCount = activeStockItems.filter((i) => i.itemType === 'Raw Material').length;
              const todayProduced = jobLines.filter((l) => l.lineCategory === 'PRODUCTION_OUTPUT' && l.eventDate === today).reduce((a, l) => a + l.qty, 0);
              const totalPlanned = jobOrders.reduce((a, j) => a + j.plannedQty, 0);
              const totalProducedAll = jobLines.filter((l) => l.lineCategory === 'PRODUCTION_OUTPUT').reduce((a, l) => a + l.qty, 0);
              const prodPct = totalPlanned > 0 ? Math.min(100, Math.round((totalProducedAll / totalPlanned) * 100)) : 0;
              const todayMatUsed = jobLines.filter((l) => (l.stage === 'ISSUED' || l.stage === 'EXTRA_REQUEST') && l.eventDate === today).reduce((a, l) => a + l.qty, 0);
              const totalWastage = jobLines.reduce((a, l) => a + (l.sweepingLossQty || 0) + (l.processLossQty || 0) + (l.sampleQty || 0) + (l.damagedQty || 0), 0);
              const pendingPurchaseReqs = jobLines.filter((l) => l.lineCategory === 'PURCHASE_ORDER' && (l.stage === 'PO_REQUEST' || l.approvalStatus === 'PENDING')).length;
              const qcIssues = jobLines.filter((l) => l.lineCategory === 'QUALITY_CHECK' && (l.rejectedQty > 0 || l.approvalStatus === 'REJECTED')).length;

              const kpis: { label: string; value: string; sub: string; color: string; bg?: string; target: SystemView }[] = [
                { label: 'ACTIVE ORDERS', value: String(activeJobsCount), sub: `${jobOrders.length} total orders`, color: '#2563eb', target: 'jobs' },
                { label: 'PENDING ORDERS', value: String(pendingOrders), sub: 'Draft / awaiting materials', color: pendingOrders > 0 ? '#d97706' : '#059669', target: 'jobs' },
                { label: 'IN PRODUCTION', value: String(inProdOrders), sub: 'Running on lines', color: '#2563eb', target: 'production' },
                { label: 'COMPLETED ORDERS', value: String(completedOrders), sub: 'Finished / closed', color: '#059669', target: 'jobs' },
                { label: 'RAW MATERIAL STOCK', value: String(rawMaterialStockCount || activeStockItems.length), sub: `${activeStockItems.length} total SKUs`, color: '#0f766e', target: 'stock' },
                { label: 'LOW STOCK ALERTS', value: String(lowStockItemsCount), sub: lowStockItemsCount > 0 ? 'Reorder needed' : 'All healthy', color: lowStockItemsCount > 0 ? '#dc2626' : '#059669', bg: lowStockItemsCount > 0 ? '#fef2f2' : undefined, target: 'stock' },
                { label: "TODAY'S PRODUCTION", value: String(todayProduced), sub: `Target vs Actual: ${prodPct}%`, color: '#2563eb', target: 'production' },
                { label: "TODAY'S MATERIAL USE", value: String(todayMatUsed), sub: 'Issued today', color: '#475569', target: 'materials' },
                { label: 'WASTAGE & LOSS', value: String(Math.round(totalWastage * 100) / 100), sub: redVarianceCount > 0 ? `${redVarianceCount} order(s) over limit` : 'Within limits', color: redVarianceCount > 0 ? '#dc2626' : '#d97706', bg: redVarianceCount > 0 ? '#fef2f2' : undefined, target: 'reports' },
                { label: 'PENDING PURCHASES', value: String(pendingPurchaseReqs), sub: 'Awaiting approval / PO', color: pendingPurchaseReqs > 0 ? '#d97706' : '#059669', target: 'purchasing' },
                { label: 'QUALITY ISSUES', value: String(qcIssues), sub: qcIssues > 0 ? 'Rejections / rework' : 'All QC passed', color: qcIssues > 0 ? '#dc2626' : '#059669', bg: qcIssues > 0 ? '#fef2f2' : undefined, target: 'quality' },
                { label: 'EXCEL & PDF REPORTS', value: '7 Categories', sub: 'Orders to Finance (.xlsx)', color: '#0f766e', target: 'reports' },
              ];

              return (
                <div className="col" style={{ gap: 14 }}>
                  <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(175px, 1fr))', gap: 10 }}>
                    {kpis.map((k) => (
                      <button
                        key={k.label}
                        type="button"
                        className="card"
                        style={{ textAlign: 'left', cursor: 'pointer', background: k.bg || undefined, borderColor: k.bg ? '#fecaca' : undefined }}
                        onClick={() => setSystemView(k.target)}
                      >
                        <div style={{ fontSize: 10.5, fontWeight: 800, color: 'var(--text-subtle)', letterSpacing: '0.03em' }}>{k.label}</div>
                        <div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: k.color, marginTop: 4 }}>{k.value}</div>
                        <div style={{ fontSize: 11.5, color: 'var(--text-subtle)', marginTop: 2 }}>{k.sub}</div>
                      </button>
                    ))}
                  </div>

                  {/* Production Target vs Actual Progress Bar */}
                  <div className="card col" style={{ gap: 8 }}>
                    <div className="row-between">
                      <div style={{ fontWeight: 800, fontSize: 14 }}>Production Target vs Actual Progress</div>
                      <span className="badge badge-blue" style={{ fontWeight: 800 }}>{prodPct}% ({totalProducedAll} / {totalPlanned})</span>
                    </div>
                    <div style={{ height: 10, borderRadius: 99, background: 'rgba(15,23,42,0.08)', overflow: 'hidden' }}>
                      <div style={{ height: '100%', width: `${prodPct}%`, background: prodPct >= 100 ? '#059669' : '#2563eb', borderRadius: 99 }} />
                    </div>
                  </div>

                  {/* Clear 1 → 4 Guided Daily Flow */}
                  <div className="card col" style={{ gap: 10 }}>
                    <div style={{ fontWeight: 900, fontSize: 14.5 }}>Simple Daily Workflow (Follow 1 → 4)</div>
                    <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(210px, 1fr))', gap: 10 }}>
                      {[
                        { num: '1', title: 'Register Inventory & BOM', desc: 'Add raw materials, packaging, products & optional BOM formulas', done: activeStockItems.length > 0, target: 'stock' as SystemView, color: '#059669' },
                        { num: '2', title: 'Create & Approve Order', desc: 'Create order with quantity, unit, customer & delivery date', done: jobOrders.length > 0, target: 'jobs' as SystemView, color: '#2563eb' },
                        { num: '3', title: 'Issue, Produce & QC Check', desc: 'Issue materials, record output, wastage, returns & quality check', done: jobLines.length > 0, target: 'jobs' as SystemView, color: '#7c3aed' },
                        { num: '4', title: 'Export Excel (.xlsx) & PDF', desc: 'Download 7 category reports or 8-sheet Executive Excel workbook', done: false, target: 'reports' as SystemView, color: '#0f766e' },
                      ].map((st) => (
                        <button
                          key={st.num}
                          type="button"
                          onClick={() => setSystemView(st.target)}
                          style={{
                            display: 'flex',
                            flexDirection: 'column',
                            gap: 5,
                            padding: 11,
                            borderRadius: 11,
                            border: `1px solid ${st.done ? '#a7f3d0' : 'var(--border)'}`,
                            background: st.done ? 'rgba(16,185,129,0.06)' : 'var(--bg-soft)',
                            textAlign: 'left',
                            cursor: 'pointer',
                          }}
                        >
                          <div className="row" style={{ gap: 8 }}>
                            <span style={{ width: 22, height: 22, borderRadius: 999, background: st.done ? '#059669' : st.color, color: '#fff', display: 'inline-flex', alignItems: 'center', justifyContent: 'center', fontWeight: 900, fontSize: 11.5 }}>
                              {st.done ? '✓' : st.num}
                            </span>
                            <strong style={{ fontSize: 13 }}>{st.title}</strong>
                          </div>
                          <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{st.desc}</div>
                        </button>
                      ))}
                    </div>
                  </div>

                  {/* Recent Orders */}
                  {jobOrders.length > 0 && (
                    <div className="card col" style={{ gap: 8 }}>
                      <div className="row-between">
                        <div style={{ fontWeight: 800, fontSize: 14.5 }}>Recent Orders ({jobOrders.length})</div>
                        <button type="button" className="btn btn-outline btn-sm" onClick={() => setSystemView('jobs')}>Open All Orders →</button>
                      </div>
                      {jobOrders.slice(0, 6).map((j) => {
                        const v = computeJobVarianceSummary(j, jobLines.filter((l) => l.jobOrderId === j.id));
                        return (
                          <button
                            key={j.id}
                            type="button"
                            onClick={() => setSystemView('jobs')}
                            style={{
                              display: 'flex',
                              alignItems: 'center',
                              justifyContent: 'space-between',
                              padding: '10px 12px',
                              borderRadius: 10,
                              border: '1px solid var(--border)',
                              background: 'var(--bg-soft)',
                              cursor: 'pointer',
                              textAlign: 'left',
                              gap: 10,
                            }}
                          >
                            <div>
                              <div style={{ fontWeight: 800, fontSize: 14 }}>Order #{j.jobNumber} • {j.orderType}</div>
                              <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                                Planned: {j.plannedQty} {j.unit} • Net Used: {v.netConsumedQty} {j.unit} • {formatOrderStatusLabel(j.status)}
                              </div>
                            </div>
                            <span
                              className="badge"
                              style={{
                                background: v.statusColor === 'RED' ? '#dc2626' : v.statusColor === 'GREEN' ? '#059669' : '#64748b',
                                color: '#fff',
                                fontWeight: 800,
                              }}
                            >
                              {v.statusColor === 'RED' ? `OVER +${v.extraUsedPercent}%` : v.statusColor === 'GREEN' ? `OK ${v.extraUsedPercent}%` : formatOrderStatusLabel(j.status)}
                            </span>
                          </button>
                        );
                      })}
                    </div>
                  )}
                </div>
              );
            })()
          ) : systemView === 'jobs' ||
            systemView === 'stock' ||
            systemView === 'materials' ||
            systemView === 'production' ||
            systemView === 'quality' ||
            systemView === 'warehouse' ||
            systemView === 'purchasing' ||
            systemView === 'suppliers' ||
            systemView === 'customers' ||
            systemView === 'employees' ||
            systemView === 'finance' ||
            systemView === 'reports' ||
            systemView === 'setup' ? (
            <ManufacturingErpModuleRenderer
              uid={uid}
              shop={shop}
              moduleKey={
                systemView === 'jobs' ? 'job_orders'
                  : systemView === 'stock' ? 'inventory'
                    : systemView === 'materials' ? 'material_requests'
                      : systemView === 'production' ? 'production'
                        : systemView === 'quality' ? 'quality_control'
                          : systemView === 'warehouse' ? 'warehouses'
                            : systemView === 'purchasing' ? 'purchases'
                              : systemView === 'suppliers' ? 'suppliers'
                                : systemView === 'customers' ? 'customers'
                                  : systemView === 'employees' ? 'employees'
                                    : systemView === 'finance' ? 'costing'
                                      : systemView === 'reports' ? 'reports'
                                        : 'settings'
              }
              settings={settings}
              setupRecords={setupRecords}
              items={inventoryItems}
              stockTxns={stockTxns}
              jobOrders={jobOrders}
              jobLines={jobLines}
              actor={actor}
              onNotify={onNotify}
            />
          ) : systemView === 'menu_manager' ? (
            /* ==================== DYNAMIC MENU MANAGER ==================== */
            <div className="col" style={{ gap: 14 }}>
              <div className="card row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
                <div>
                  <h2 style={{ margin: 0, fontSize: 18, fontWeight: 800 }}>Dynamic Menu Management</h2>
                  <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 2 }}>
                    Configure your company navigation freely: rename, reorder, create submenus, assign roles, archive &amp; restore without deleting business data.
                  </div>
                </div>
                <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
                  {!hasSampleMenus && liveMenus.length === 0 && (
                    <button
                      type="button"
                      className="btn btn-outline btn-sm"
                      onClick={() => createOptionalSampleMenu(uid, shop.id, actor).then(() => onNotify('Added optional SAMPLE / DEMO menu'))}
                    >
                      <Sparkles size={14} /> Add Optional Sample Menu
                    </button>
                  )}
                </div>
              </div>

              {/* Active & Inactive Menus Table */}
              <div className="card col" style={{ gap: 10 }}>
                <div className="row-between">
                  <div style={{ fontWeight: 800, fontSize: 14.5 }}>
                    Company Menus ({liveMenus.length})
                  </div>
                  <span style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                    Deleting a menu never deletes underlying business records.
                  </span>
                </div>

                {liveMenus.length === 0 ? (
                  <div
                    style={{
                      padding: 28,
                      textAlign: 'center',
                      border: '1px dashed var(--border)',
                      borderRadius: 12,
                      color: 'var(--text-subtle)',
                    }}
                  >
                    <div style={{ fontWeight: 700, color: 'var(--text)', marginBottom: 6 }}>
                      No menus configured yet
                    </div>
                    <div style={{ fontSize: 12.5 }}>
                      Click <strong>+ ADD MENU</strong> in the navigation panel to create your first custom menu linked to any active ERP module.
                    </div>
                  </div>
                ) : (
                  <div style={{ display: 'flex', flexDirection: 'column', gap: 8 }}>
                    {liveMenus.map((m, idx) => {
                      const modMeta = getErpModuleMeta(m.moduleKey);
                      const parentMenu = m.parentMenuId ? liveMenus.find((p) => p.id === m.parentMenuId) : null;
                      return (
                        <div
                          key={m.id}
                          style={{
                            display: 'flex',
                            alignItems: 'center',
                            justifyContent: 'space-between',
                            gap: 10,
                            flexWrap: 'wrap',
                            padding: '10px 12px',
                            borderRadius: 10,
                            border: '1px solid var(--border, #e2e8f0)',
                            background: m.isActive ? 'var(--surface, #fff)' : 'var(--bg-soft, #f8fafc)',
                            opacity: m.isActive ? 1 : 0.72,
                          }}
                        >
                          <div className="row" style={{ gap: 10, minWidth: 0, flex: '1 1 240px' }}>
                            <div
                              style={{
                                width: 34,
                                height: 34,
                                borderRadius: 9,
                                background: 'rgba(37,99,235,0.08)',
                                color: '#2563eb',
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'center',
                                flexShrink: 0,
                              }}
                            >
                              <ErpIcon name={m.icon} size={17} />
                            </div>
                            <div style={{ minWidth: 0 }}>
                              <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                                <span style={{ fontWeight: 800, fontSize: 14 }}>
                                  #{m.displayOrder} {m.name}
                                </span>
                                {m.isSample && (
                                  <span style={{ fontSize: 10, fontWeight: 800, padding: '2px 7px', borderRadius: 999, background: '#fef3c7', color: '#b45309' }}>
                                    SAMPLE / DEMO
                                  </span>
                                )}
                                {parentMenu && (
                                  <span className="badge" style={{ fontSize: 10.5 }}>
                                    Submenu of {parentMenu.name}
                                  </span>
                                )}
                                <span className="badge badge-blue" style={{ fontSize: 10.5 }}>
                                  {modMeta.defaultName}
                                </span>
                              </div>
                              <div style={{ fontSize: 12, color: 'var(--text-subtle)', marginTop: 2 }}>
                                {m.description || `Module: ${modMeta.defaultName} • ${m.allowedRoleIds.length} role(s) permitted`}
                              </div>
                            </div>
                          </div>

                          <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                            <button
                              type="button"
                              className="btn btn-outline btn-sm"
                              disabled={idx === 0}
                              title="Move Up"
                              onClick={() => handleMoveMenu(m.id, -1)}
                            >
                              <ArrowUp size={14} />
                            </button>
                            <button
                              type="button"
                              className="btn btn-outline btn-sm"
                              disabled={idx === liveMenus.length - 1}
                              title="Move Down"
                              onClick={() => handleMoveMenu(m.id, 1)}
                            >
                              <ArrowDown size={14} />
                            </button>
                            <button
                              type="button"
                              className="btn btn-outline btn-sm"
                              title={m.isActive ? 'Disable menu' : 'Enable menu'}
                              onClick={() => handleToggleMenuActive(m)}
                            >
                              {m.isActive ? <Eye size={14} /> : <EyeOff size={14} />}
                              {m.isActive ? 'Active' : 'Hidden'}
                            </button>
                            <button
                              type="button"
                              className="btn btn-outline btn-sm"
                              title="Add Submenu"
                              onClick={() => openCreateMenuModal(m.moduleKey, m.id)}
                            >
                              <Plus size={14} /> Submenu
                            </button>
                            <button
                              type="button"
                              className="btn btn-outline btn-sm"
                              onClick={() => openEditMenuModal(m)}
                            >
                              <Edit3 size={14} /> Edit
                            </button>
                            <button
                              type="button"
                              className="btn btn-outline btn-sm"
                              style={{ color: 'var(--rose)' }}
                              onClick={() => setDeleteTarget({ menu: m, permanent: false })}
                            >
                              <Trash2 size={14} /> Delete
                            </button>
                          </div>
                        </div>
                      );
                    })}
                  </div>
                )}
              </div>

              {/* Archived Menus (Restore Support) */}
              {archivedMenus.length > 0 && (
                <div className="card col" style={{ gap: 10 }}>
                  <div style={{ fontWeight: 800, fontSize: 14.5 }}>
                    Archived Menus ({archivedMenus.length}) — Restore or Permanently Delete
                  </div>
                  {archivedMenus.map((m) => (
                    <div
                      key={m.id}
                      className="row-between"
                      style={{
                        padding: '9px 12px',
                        borderRadius: 10,
                        border: '1px dashed var(--border)',
                        gap: 8,
                        flexWrap: 'wrap',
                      }}
                    >
                      <div className="row" style={{ gap: 8 }}>
                        <ErpIcon name={m.icon} size={15} />
                        <div>
                          <div style={{ fontWeight: 700, fontSize: 13.5 }}>{m.name}</div>
                          <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>
                            Linked to {getErpModuleMeta(m.moduleKey).defaultName}
                          </div>
                        </div>
                      </div>
                      <div className="row" style={{ gap: 6 }}>
                        <button
                          type="button"
                          className="btn btn-primary btn-sm"
                          onClick={() => handleRestoreMenu(m)}
                        >
                          <RotateCcw size={13} /> Restore
                        </button>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          style={{ color: 'var(--rose)' }}
                          onClick={() => setDeleteTarget({ menu: m, permanent: true })}
                        >
                          <Trash2 size={13} /> Permanent Delete
                        </button>
                      </div>
                    </div>
                  ))}
                </div>
              )}
            </div>
          ) : systemView === 'module_manager' ? (
            /* ==================== DYNAMIC MODULE MANAGER (19 CAPABILITIES) ==================== */
            <div className="col" style={{ gap: 14 }}>
              <div className="card row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
                <div>
                  <h2 style={{ margin: 0, fontSize: 18, fontWeight: 800 }}>Dynamic Module Management</h2>
                  <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 2 }}>
                    Activate only the universal capabilities your company requires. Disabling a module preserves 100% of stored records.
                  </div>
                </div>
                <div style={{ position: 'relative', minWidth: 230 }}>
                  <Search size={15} style={{ position: 'absolute', left: 11, top: 12, color: 'var(--text-subtle)' }} />
                  <input
                    className="input"
                    style={{ paddingLeft: 34, height: 38 }}
                    placeholder="Filter 19 ERP modules..."
                    value={moduleSearch}
                    onChange={(e) => setModuleSearch(e.target.value)}
                  />
                </div>
              </div>

              <div
                style={{
                  display: 'grid',
                  gridTemplateColumns: 'repeat(auto-fill, minmax(280px, 1fr))',
                  gap: 12,
                }}
              >
                {filteredModules.map((mod) => {
                  const meta = getErpModuleMeta(mod.moduleKey);
                  const linkedCount = liveMenus.filter((m) => m.moduleKey === mod.moduleKey).length;
                  return (
                    <div
                      key={mod.moduleKey}
                      className="card col"
                      style={{
                        gap: 10,
                        justifyContent: 'space-between',
                        borderColor: mod.isEnabled ? 'rgba(37,99,235,0.25)' : 'var(--border)',
                        opacity: mod.isEnabled ? 1 : 0.72,
                      }}
                    >
                      <div className="col" style={{ gap: 6 }}>
                        <div className="row-between" style={{ gap: 8 }}>
                          <div className="row" style={{ gap: 8 }}>
                            <div
                              style={{
                                width: 34,
                                height: 34,
                                borderRadius: 9,
                                background: mod.isEnabled ? 'rgba(37,99,235,0.1)' : 'var(--bg-soft)',
                                color: mod.isEnabled ? '#2563eb' : 'var(--text-subtle)',
                                display: 'flex',
                                alignItems: 'center',
                                justifyContent: 'center',
                              }}
                            >
                              <ErpIcon name={meta.defaultIcon} size={17} />
                            </div>
                            <div>
                              <div style={{ fontWeight: 800, fontSize: 14 }}>{mod.displayName}</div>
                              <div style={{ fontSize: 11, color: 'var(--text-subtle)', fontWeight: 600 }}>
                                {meta.category} • {linkedCount} menu{linkedCount === 1 ? '' : 's'}
                              </div>
                            </div>
                          </div>
                          <span
                            style={{
                              fontSize: 10.5,
                              fontWeight: 800,
                              padding: '3px 8px',
                              borderRadius: 999,
                              background: mod.isEnabled ? 'rgba(16,185,129,0.12)' : '#f1f5f9',
                              color: mod.isEnabled ? '#059669' : '#64748b',
                            }}
                          >
                            {mod.isEnabled ? 'ACTIVE' : 'DISABLED'}
                          </span>
                        </div>
                        <div style={{ fontSize: 12.5, color: 'var(--text-muted)', lineHeight: 1.45 }}>
                          {meta.description}
                        </div>
                      </div>

                      <div className="row-between" style={{ gap: 8, paddingTop: 4, borderTop: '1px solid var(--border)' }}>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          disabled={meta.protectedCore}
                          onClick={() => handleToggleModule(mod)}
                        >
                          {meta.protectedCore ? 'Protected Core' : mod.isEnabled ? 'Disable Module' : 'Enable Module'}
                        </button>
                        {mod.isEnabled && (
                          <button
                            type="button"
                            className="btn btn-primary btn-sm"
                            onClick={() => openCreateMenuModal(mod.moduleKey)}
                          >
                            <Plus size={13} /> Link to Menu
                          </button>
                        )}
                      </div>
                    </div>
                  );
                })}
              </div>
            </div>
          ) : systemView === 'audit_logs' ? (
            /* ==================== APPEND-ONLY AUDIT TRAIL ==================== */
            <div className="col" style={{ gap: 12 }}>
              <div className="card row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
                <div>
                  <h2 style={{ margin: 0, fontSize: 18, fontWeight: 800 }}>Tenant Audit Trail (Append-Only)</h2>
                  <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 2 }}>
                    Every configuration and operational change records actor, role, entity, and timestamp. Updates and deletes are blocked server-side.
                  </div>
                </div>
                <input
                  className="input"
                  style={{ maxWidth: 260, height: 38 }}
                  placeholder="Search audit events..."
                  value={auditSearch}
                  onChange={(e) => setAuditSearch(e.target.value)}
                />
              </div>

              <div className="card col" style={{ gap: 8 }}>
                {filteredAuditLogs.length === 0 ? (
                  <div style={{ padding: 28, textAlign: 'center', color: 'var(--text-subtle)', fontSize: 13 }}>
                    No matching audit events recorded yet.
                  </div>
                ) : (
                  filteredAuditLogs.map((log) => (
                    <div
                      key={log.id}
                      style={{
                        display: 'flex',
                        justifyContent: 'space-between',
                        gap: 10,
                        flexWrap: 'wrap',
                        padding: '10px 12px',
                        borderRadius: 10,
                        border: '1px solid var(--border)',
                        background: 'var(--bg-soft, #f8fafc)',
                      }}
                    >
                      <div style={{ minWidth: 0, flex: '1 1 280px' }}>
                        <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                          <span className="badge badge-blue" style={{ fontSize: 10.5, fontWeight: 800 }}>
                            {log.action}
                          </span>
                          <span style={{ fontSize: 12, fontWeight: 700, color: 'var(--text)' }}>
                            {log.actorName} ({log.actorRole})
                          </span>
                        </div>
                        <div style={{ fontSize: 13, color: 'var(--text-muted)', marginTop: 4 }}>
                          {log.summary}
                        </div>
                      </div>
                      <div style={{ fontSize: 11.5, color: 'var(--text-subtle)', fontWeight: 600 }}>
                        {formatDateTime(log.createdAt)}
                      </div>
                    </div>
                  ))
                )}
              </div>
            </div>
          ) : (
            /* ==================== ACTIVE DYNAMIC MENU VIEW ==================== */
            <div className="col" style={{ gap: 14 }}>
              {!selectedMenu ? (
                <div className="card col" style={{ padding: 36, alignItems: 'center', textAlign: 'center', gap: 12 }}>
                  <div
                    style={{
                      width: 56,
                      height: 56,
                      borderRadius: 16,
                      background: 'rgba(37,99,235,0.1)',
                      color: '#2563eb',
                      display: 'flex',
                      alignItems: 'center',
                      justifyContent: 'center',
                    }}
                  >
                    <Factory size={28} />
                  </div>
                  <h2 style={{ margin: 0, fontSize: 20, fontWeight: 900 }}>Clean Manufacturing ERP Workspace</h2>
                  <div style={{ maxWidth: 520, fontSize: 13.5, color: 'var(--text-muted)', lineHeight: 1.55 }}>
                    Your company workspace starts completely clean — zero forced factory categories and zero fake numbers. Use <strong>+ ADD MENU</strong> in the navigation panel to add only the menus and modules your operation uses.
                  </div>
                  <div className="row" style={{ gap: 10, flexWrap: 'wrap', justifyContent: 'center', marginTop: 4 }}>
                    <button type="button" className="btn btn-outline" onClick={() => setSystemView('module_manager')}>
                      <Boxes size={16} /> Browse 19 Universal Modules
                    </button>
                    <button type="button" className="btn btn-outline" onClick={() => setSystemView('menu_manager')}>
                      <Sliders size={16} /> Open Menu Manager
                    </button>
                  </div>
                </div>
              ) : (
                (() => {
                  const modMeta = getErpModuleMeta(selectedMenu.moduleKey);
                  const isModEnabled = moduleEnabledMap.get(selectedMenu.moduleKey) !== false;
                  return (
                    <>
                      {/* Active Menu Header */}
                      <div className="card row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
                        <div className="row" style={{ gap: 12 }}>
                          <div
                            style={{
                              width: 42,
                              height: 42,
                              borderRadius: 12,
                              background: 'rgba(37,99,235,0.1)',
                              color: '#2563eb',
                              display: 'flex',
                              alignItems: 'center',
                              justifyContent: 'center',
                            }}
                          >
                            <ErpIcon name={selectedMenu.icon} size={21} />
                          </div>
                          <div>
                            <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
                              <h2 style={{ margin: 0, fontSize: 19, fontWeight: 900 }}>{selectedMenu.name}</h2>
                              {selectedMenu.isSample && (
                                <span
                                  style={{
                                    fontSize: 10.5,
                                    fontWeight: 800,
                                    padding: '2px 9px',
                                    borderRadius: 999,
                                    background: '#fef3c7',
                                    color: '#b45309',
                                  }}
                                >
                                  SAMPLE / DEMO MENU
                                </span>
                              )}
                            </div>
                            <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 2 }}>
                              {selectedMenu.description || modMeta.description}
                            </div>
                          </div>
                        </div>
                        <div className="row" style={{ gap: 8 }}>
                          <button
                            type="button"
                            className="btn btn-outline btn-sm"
                            onClick={() => openEditMenuModal(selectedMenu)}
                          >
                            <Edit3 size={14} /> Edit Menu
                          </button>
                          <button
                            type="button"
                            className="btn btn-outline btn-sm"
                            style={{ color: 'var(--rose)' }}
                            onClick={() => setDeleteTarget({ menu: selectedMenu, permanent: false })}
                          >
                            <Trash2 size={14} /> Remove Menu
                          </button>
                        </div>
                      </div>

                      {!isModEnabled ? (
                        <div
                          className="card row-between"
                          style={{
                            borderColor: '#fcd34d',
                            background: '#fffbeb',
                            gap: 10,
                            flexWrap: 'wrap',
                          }}
                        >
                          <div className="row" style={{ gap: 10 }}>
                            <AlertTriangle size={20} color="#d97706" />
                            <div>
                              <div style={{ fontWeight: 800, fontSize: 14, color: '#92400e' }}>
                                Module "{modMeta.defaultName}" is currently disabled
                              </div>
                              <div style={{ fontSize: 12.5, color: '#b45309' }}>
                                All existing company records remain safe. Re-enable this module anytime in Module Management.
                              </div>
                            </div>
                          </div>
                          <button
                            type="button"
                            className="btn btn-primary btn-sm"
                            onClick={() => setSystemView('module_manager')}
                          >
                            Open Modules
                          </button>
                        </div>
                      ) : selectedMenu.moduleKey === 'dashboard' ? (
                        /* Live Zero-Fake-Data Enterprise Dashboard */
                        (() => {
                          const activeItems = inventoryItems.filter((i) => !i.isArchived);
                          const lowStockCount = activeItems.filter((i) => i.minStock > 0 && i.currentStock <= i.minStock).length;
                          const activeJobs = jobOrders.filter((j) => j.status !== 'PCN_CLOSED');
                          const pendingReqs = jobLines.filter((l) => l.approvalStatus === 'PENDING').length;
                          const redVarianceJobs = jobOrders.filter(
                            (j) => computeJobVarianceSummary(j, jobLines.filter((l) => l.jobOrderId === j.id)).statusColor === 'RED'
                          ).length;
                          const warehouseCount = setupRecords.filter((r) => r.kind === 'WAREHOUSE' && r.isActive).length;
                          return (
                            <div className="col" style={{ gap: 14 }}>
                              <div
                                style={{
                                  display: 'grid',
                                  gridTemplateColumns: 'repeat(auto-fit, minmax(175px, 1fr))',
                                  gap: 12,
                                }}
                              >
                                <div className="card">
                                  <div style={{ fontSize: 11, fontWeight: 700, color: 'var(--text-subtle)' }}>ACTIVE JOB ORDERS</div>
                                  <div className="tnum" style={{ fontSize: 28, fontWeight: 900, color: '#2563eb', marginTop: 4 }}>
                                    {activeJobs.length}
                                  </div>
                                  <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>
                                    {jobOrders.length} total • {jobOrders.filter((j) => j.status === 'PCN_CLOSED').length} PCN Closed
                                  </div>
                                </div>
                                <div className="card">
                                  <div style={{ fontSize: 11, fontWeight: 700, color: 'var(--text-subtle)' }}>INVENTORY ITEMS</div>
                                  <div className="tnum" style={{ fontSize: 28, fontWeight: 900, color: '#059669', marginTop: 4 }}>
                                    {activeItems.length}
                                  </div>
                                  <div style={{ fontSize: 11.5, color: lowStockCount > 0 ? '#dc2626' : 'var(--text-subtle)', fontWeight: lowStockCount > 0 ? 700 : 400 }}>
                                    {lowStockCount > 0 ? `${lowStockCount} Low Stock Alert(s)` : `${warehouseCount} Warehouses`}
                                  </div>
                                </div>
                                <div className="card">
                                  <div style={{ fontSize: 11, fontWeight: 700, color: 'var(--text-subtle)' }}>PENDING REQUESTS</div>
                                  <div className="tnum" style={{ fontSize: 28, fontWeight: 900, color: pendingReqs > 0 ? '#d97706' : undefined, marginTop: 4 }}>
                                    {pendingReqs}
                                  </div>
                                  <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>Material / Extra approvals</div>
                                </div>
                                <div className="card" style={redVarianceJobs > 0 ? { borderColor: '#fca5a5', background: '#fef2f2' } : undefined}>
                                  <div style={{ fontSize: 11, fontWeight: 700, color: redVarianceJobs > 0 ? '#dc2626' : 'var(--text-subtle)' }}>VARIANCE ALERTS</div>
                                  <div className="tnum" style={{ fontSize: 28, fontWeight: 900, color: redVarianceJobs > 0 ? '#dc2626' : '#059669', marginTop: 4 }}>
                                    {redVarianceJobs}
                                  </div>
                                  <div style={{ fontSize: 11.5, color: redVarianceJobs > 0 ? '#b91c1c' : 'var(--text-subtle)' }}>
                                    {redVarianceJobs > 0 ? 'Job(s) over allowance (RED)' : 'All jobs within allowance (GREEN)'}
                                  </div>
                                </div>
                              </div>

                              {/* Quick Launchers into Real Working Modules */}
                              <div className="card col" style={{ gap: 10 }}>
                                <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                                  <div style={{ fontWeight: 800, fontSize: 14.5 }}>Quick Start Workflows</div>
                                  <span style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>
                                    {enabledModulesCount}/{ERP_MODULE_CATALOG.length} modules active • {auditLogs.length} audit events
                                  </span>
                                </div>
                                <div className="chip-bar">
                                  {(
                                    [
                                      ['job_orders', 'Job Orders & Variance'],
                                      ['inventory', 'Inventory & Warehouses'],
                                      ['material_requests', 'Material Requests'],
                                      ['quality_control', 'Quality Control'],
                                      ['suppliers', 'Suppliers & Purchases'],
                                      ['costing', 'Cost Management'],
                                      ['settings', 'Company Setup & Custom Fields'],
                                      ['reports', 'Reports & Export'],
                                    ] as [ErpModuleKey, string][]
                                  ).map(([mk, label]) => (
                                    <button
                                      key={mk}
                                      type="button"
                                      className="btn btn-outline btn-sm"
                                      onClick={() => {
                                        const existingMenu = activeNavMenus.find((m) => m.moduleKey === mk);
                                        if (existingMenu) {
                                          setSelectedMenuId(existingMenu.id);
                                        } else {
                                          openCreateMenuModal(mk);
                                        }
                                      }}
                                    >
                                      {label}
                                    </button>
                                  ))}
                                </div>
                              </div>

                              <div className="card col" style={{ gap: 10 }}>
                                <div className="row-between">
                                  <div style={{ fontWeight: 800, fontSize: 14.5 }}>Recent Tenant Activity</div>
                                  <button className="btn btn-outline btn-sm" onClick={() => setSystemView('audit_logs')}>
                                    View Full Audit Trail
                                  </button>
                                </div>
                                {auditLogs.slice(0, 6).map((log) => (
                                  <div
                                    key={log.id}
                                    className="row-between"
                                    style={{
                                      padding: '8px 10px',
                                      borderRadius: 8,
                                      background: 'var(--bg-soft, #f8fafc)',
                                      gap: 8,
                                      flexWrap: 'wrap',
                                    }}
                                  >
                                    <div style={{ fontSize: 12.5 }}>
                                      <strong style={{ color: '#2563eb' }}>{log.action}</strong> — {log.summary}
                                    </div>
                                    <span style={{ fontSize: 11, color: 'var(--text-subtle)' }}>
                                      {formatDateTime(log.createdAt)}
                                    </span>
                                  </div>
                                ))}
                              </div>
                            </div>
                          );
                        })()
                      ) : (
                        /* REAL WORKING OPERATIONAL ERP MODULE */
                        <ManufacturingErpModuleRenderer
                          uid={uid}
                          shop={shop}
                          moduleKey={selectedMenu.moduleKey}
                          settings={settings}
                          setupRecords={setupRecords}
                          items={inventoryItems}
                          stockTxns={stockTxns}
                          jobOrders={jobOrders}
                          jobLines={jobLines}
                          actor={actor}
                          onNotify={onNotify}
                        />
                      )}
                    </>
                  );
                })()
              )}
            </div>
          )}
        </section>
      </div>

      {/* ADD / EDIT DYNAMIC MENU MODAL */}
      {menuModalOpen && (
        <div className="modal-backdrop" onClick={() => setMenuModalOpen(false)}>
          <form
            className="modal-sheet col"
            style={{ maxWidth: 540, gap: 12 }}
            onClick={(e) => e.stopPropagation()}
            onSubmit={handleSaveMenu}
          >
            <div className="row-between">
              <div>
                <div style={{ fontWeight: 900, fontSize: 17 }}>
                  {editingMenu ? `Edit Menu: ${editingMenu.name}` : 'Add New Menu'}
                </div>
                <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
                  Link this menu to any active Manufacturing ERP module and assign permitted roles.
                </div>
              </div>
              <button type="button" className="btn btn-outline btn-sm" onClick={() => setMenuModalOpen(false)}>
                <X size={16} />
              </button>
            </div>

            <div>
              <label className="label">Menu Name *</label>
              <input
                className="input"
                required
                maxLength={100}
                placeholder="e.g. Raw Materials Store, Production Floor, Job Tracking..."
                value={formName}
                onChange={(e) => setFormName(e.target.value)}
              />
            </div>

            <div className="grid-2" style={{ gap: 10 }}>
              <div>
                <label className="label">Target Module *</label>
                <select
                  className="input"
                  value={formModuleKey}
                  onChange={(e) => {
                    const nextKey = e.target.value as ErpModuleKey;
                    setFormModuleKey(nextKey);
                    if (!editingMenu) {
                      const meta = getErpModuleMeta(nextKey);
                      setFormIcon(meta.defaultIcon);
                      if (!formName.trim()) setFormName(meta.defaultName);
                    }
                  }}
                >
                  {ERP_MODULE_CATALOG.map((m) => (
                    <option key={m.key} value={m.key}>
                      {m.defaultName} {moduleEnabledMap.get(m.key) === false ? '(Disabled)' : ''}
                    </option>
                  ))}
                </select>
              </div>
              <div>
                <label className="label">Menu Icon</label>
                <select className="input" value={formIcon} onChange={(e) => setFormIcon(e.target.value)}>
                  {ERP_ICON_OPTIONS.map((ic) => (
                    <option key={ic.id} value={ic.id}>
                      {ic.label}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            <div className="grid-2" style={{ gap: 10 }}>
              <div>
                <label className="label">Parent Menu (Optional Submenu)</label>
                <select className="input" value={formParentId} onChange={(e) => setFormParentId(e.target.value)}>
                  <option value="">None (Top-Level Menu)</option>
                  {liveMenus
                    .filter((m) => !editingMenu || m.id !== editingMenu.id)
                    .map((m) => (
                      <option key={m.id} value={m.id}>
                        {m.name}
                      </option>
                    ))}
                </select>
              </div>
              <div>
                <label className="label">Display Order</label>
                <input
                  className="input tnum"
                  type="number"
                  min={1}
                  max={100000}
                  value={formOrder}
                  onChange={(e) => setFormOrder(e.target.value)}
                />
              </div>
            </div>

            <div>
              <label className="label">Description (Optional)</label>
              <input
                className="input"
                maxLength={300}
                placeholder="Short description shown in menu header..."
                value={formDesc}
                onChange={(e) => setFormDesc(e.target.value)}
              />
            </div>

            <div>
              <label className="label">User Role Access ({formRoles.length} selected)</label>
              <div style={{ display: 'flex', flexWrap: 'wrap', gap: 6 }}>
                {ERP_DEFAULT_ROLES.map((r) => {
                  const selected = formRoles.includes(r.id);
                  return (
                    <button
                      key={r.id}
                      type="button"
                      className={`chip ${selected ? 'active' : ''}`}
                      onClick={() =>
                        setFormRoles((prev) =>
                          prev.includes(r.id) ? prev.filter((x) => x !== r.id) : [...prev, r.id]
                        )
                      }
                    >
                      {r.label}
                    </button>
                  );
                })}
              </div>
            </div>

            <label className="row" style={{ gap: 8, cursor: 'pointer', fontSize: 13.5, fontWeight: 700 }}>
              <input
                type="checkbox"
                checked={formActive}
                onChange={(e) => setFormActive(e.target.checked)}
              />
              Menu Active (visible in company navigation)
            </label>

            <div className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>
              <button type="button" className="btn btn-outline" onClick={() => setMenuModalOpen(false)}>
                Cancel
              </button>
              <button type="submit" className="btn btn-primary" disabled={savingMenu}>
                {savingMenu ? 'Saving...' : editingMenu ? 'Save Changes' : 'Create Menu'}
              </button>
            </div>
          </form>
        </div>
      )}

      {/* DELETE / ARCHIVE MENU CONFIRMATION MODAL */}
      {deleteTarget && (
        <div className="modal-backdrop" onClick={() => setDeleteTarget(null)}>
          <div className="modal-sheet col" style={{ maxWidth: 440, gap: 12 }} onClick={(e) => e.stopPropagation()}>
            <div style={{ fontWeight: 900, fontSize: 17 }}>
              {deleteTarget.permanent ? 'Permanently Delete Menu?' : 'Remove Menu from Navigation?'}
            </div>
            <div style={{ fontSize: 13.5, color: 'var(--text-muted)', lineHeight: 1.5 }}>
              {deleteTarget.permanent
                ? `Permanently delete "${deleteTarget.menu.name}" from your menu list? Your underlying business records will NOT be deleted.`
                : `Move "${deleteTarget.menu.name}" to Archived Menus? You can restore it anytime, and all underlying business records remain 100% intact.`}
            </div>
            <div className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>
              <button type="button" className="btn btn-outline" onClick={() => setDeleteTarget(null)}>
                Cancel
              </button>
              <button
                type="button"
                className="btn btn-primary"
                style={{ background: '#dc2626', borderColor: '#dc2626' }}
                onClick={handleConfirmDeleteMenu}
              >
                {deleteTarget.permanent ? 'Delete Permanently' : 'Archive Menu'}
              </button>
            </div>
          </div>
        </div>
      )}

      {/* CLEAR SAMPLE / DEMO CONFIRMATION MODAL */}
      {confirmClearSample && (
        <div className="modal-backdrop" onClick={() => setConfirmClearSample(false)}>
          <div className="modal-sheet col" style={{ maxWidth: 440, gap: 12 }} onClick={(e) => e.stopPropagation()}>
            <div style={{ fontWeight: 900, fontSize: 17 }}>Remove All SAMPLE / DEMO Items?</div>
            <div style={{ fontSize: 13.5, color: 'var(--text-muted)', lineHeight: 1.5 }}>
              This deletes only demonstration menu items marked <strong>SAMPLE / DEMO</strong> so you can start with a completely clean workspace. Real menus and business records are never affected.
            </div>
            <div className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>
              <button type="button" className="btn btn-outline" onClick={() => setConfirmClearSample(false)}>
                Cancel
              </button>
              <button
                type="button"
                className="btn btn-primary"
                style={{ background: '#d97706', borderColor: '#d97706' }}
                onClick={handleClearSampleData}
              >
                Clear Sample Data
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
};
