import {
  collection,
  deleteDoc,
  doc,
  getDoc,
  getDocs,
  limit,
  onSnapshot,
  orderBy,
  query,
  setDoc,
  writeBatch,
} from 'firebase/firestore';
import { db } from './firebase';
import {
  ERP_DEFAULT_ROLES,
  ERP_MODULE_CATALOG,
  type ErpAuditLogDoc,
  type ErpMenuDoc,
  type ErpModuleDoc,
  type ErpModuleKey,
  type ErpSettingsDoc,
  getErpModuleMeta,
} from './erpTypes';
import { makeId } from './utils';

const erpSettingsRef = (uid: string, shopId: string) =>
  doc(db, 'users', uid, 'shops', shopId, 'erpSettings', 'default');

const erpMenusCol = (uid: string, shopId: string) =>
  collection(db, 'users', uid, 'shops', shopId, 'erpMenus');

const erpModulesCol = (uid: string, shopId: string) =>
  collection(db, 'users', uid, 'shops', shopId, 'erpModules');

const erpAuditLogsCol = (uid: string, shopId: string) =>
  collection(db, 'users', uid, 'shops', shopId, 'erpAuditLogs');

export interface ErpActor {
  uid: string;
  name: string;
  role?: string;
}

export async function writeErpAuditLog(
  uid: string,
  shopId: string,
  actor: ErpActor,
  action: string,
  entityType: string,
  entityId: string,
  summary: string
): Promise<void> {
  const id = makeId('erplog');
  const now = Date.now();
  const payload: ErpAuditLogDoc = {
    id,
    shopId,
    ownerUid: uid,
    actorUid: uid,
    actorName: (actor.name || 'Company Admin').slice(0, 120),
    actorRole: (actor.role || 'Company Owner').slice(0, 80),
    action: action.slice(0, 64),
    entityType: entityType.slice(0, 64),
    entityId: entityId.slice(0, 128),
    summary: summary.slice(0, 500),
    createdAt: now,
  };
  await setDoc(doc(erpAuditLogsCol(uid, shopId), id), payload);
}

/**
 * Ensures clean initial Manufacturing ERP configuration exists for a tenant.
 * Never prefills fake factory data; creates 1 optional removable SAMPLE / DEMO menu on first open.
 */
export async function ensureErpInitialized(
  uid: string,
  shopId: string,
  defaults: { currency?: string; timeZone?: string },
  actor: ErpActor
): Promise<void> {
  const settingsDocRef = erpSettingsRef(uid, shopId);
  const existing = await getDoc(settingsDocRef);
  const now = Date.now();

  if (!existing.exists()) {
    const batch = writeBatch(db);
    const settingsPayload: ErpSettingsDoc = {
      id: 'default',
      shopId,
      ownerUid: uid,
      companyLogoUrl: '',
      registrationDetails: '',
      currency: (defaults.currency || 'LKR').slice(0, 10),
      timeZone: (defaults.timeZone || 'Asia/Colombo').slice(0, 64),
      dateFormat: 'YYYY-MM-DD',
      language: 'en',
      measurementUnits: ['pcs', 'kg', 'g', 'L', 'ml', 'm', 'box', 'roll', 'set', 'ton'],
      allowNegativeStock: false,
      orderTypes: ['Customer Order', 'Internal Order'],
      orderStatuses: ['Draft', 'Planned', 'In Progress', 'Completed', 'Closed'],
      productionStages: [],
      inventoryTypes: [
        'Raw Material',
        'Semi-Finished Product',
        'Finished Product',
        'Consumable',
        'Packaging Material',
      ],
      dashboardWidgets: [
        'active_menus',
        'enabled_modules',
        'inventory_overview',
        'job_orders',
        'material_requests',
        'recent_audit',
      ],
      sampleInitialized: true,
      updatedAt: now,
    };
    batch.set(settingsDocRef, settingsPayload);

    // Register all 19 universal capabilities (clean defaults; company enables/disables freely)
    ERP_MODULE_CATALOG.forEach((m) => {
      const modPayload: ErpModuleDoc = {
        id: m.key,
        shopId,
        ownerUid: uid,
        moduleKey: m.key,
        displayName: m.defaultName,
        isEnabled: true,
        configJson: '{}',
        updatedAt: now,
      };
      batch.set(doc(erpModulesCol(uid, shopId), m.key), modPayload);
    });

    // Provide ONE optional editable & completely removable SAMPLE / DEMO menu
    const sampleMenuId = 'sample_erp_overview';
    const sampleMenu: ErpMenuDoc = {
      id: sampleMenuId,
      shopId,
      ownerUid: uid,
      name: 'Sample Overview',
      icon: 'layout-dashboard',
      description: 'Optional demonstration menu (SAMPLE / DEMO). Edit or delete anytime without affecting business records.',
      displayOrder: 1,
      parentMenuId: '',
      moduleKey: 'dashboard',
      allowedRoleIds: ERP_DEFAULT_ROLES.map((r) => r.id),
      isActive: true,
      isArchived: false,
      isSample: true,
      createdAt: now,
      updatedAt: now,
    };
    batch.set(doc(erpMenusCol(uid, shopId), sampleMenuId), sampleMenu);
    await batch.commit();

    await writeErpAuditLog(
      uid,
      shopId,
      actor,
      'ERP_INIT',
      'erpSettings',
      'default',
      'Initialized clean Manufacturing ERP tenant with 19 configurable modules and 1 removable sample menu.'
    );
  }
}

export function subscribeErpSettings(
  uid: string,
  shopId: string,
  onData: (settings: ErpSettingsDoc | null) => void,
  onError?: (err: unknown) => void
) {
  return onSnapshot(
    erpSettingsRef(uid, shopId),
    (snap) => {
      onData(snap.exists() ? (snap.data() as ErpSettingsDoc) : null);
    },
    (err) => onError?.(err)
  );
}

export function subscribeErpMenus(
  uid: string,
  shopId: string,
  onData: (menus: ErpMenuDoc[]) => void,
  onError?: (err: unknown) => void
) {
  const q = query(erpMenusCol(uid, shopId), orderBy('displayOrder', 'asc'));
  return onSnapshot(
    q,
    (snap) => {
      const list = snap.docs.map((d) => d.data() as ErpMenuDoc);
      list.sort((a, b) => a.displayOrder - b.displayOrder || a.createdAt - b.createdAt);
      onData(list);
    },
    (err) => onError?.(err)
  );
}

export function subscribeErpModules(
  uid: string,
  shopId: string,
  onData: (modules: ErpModuleDoc[]) => void,
  onError?: (err: unknown) => void
) {
  return onSnapshot(
    erpModulesCol(uid, shopId),
    (snap) => {
      const byKey = new Map<string, ErpModuleDoc>();
      snap.docs.forEach((d) => {
        const item = d.data() as ErpModuleDoc;
        byKey.set(item.moduleKey, item);
      });
      const ordered = ERP_MODULE_CATALOG.map((meta) => {
        const existing = byKey.get(meta.key);
        return (
          existing || {
            id: meta.key,
            shopId,
            ownerUid: uid,
            moduleKey: meta.key,
            displayName: meta.defaultName,
            isEnabled: true,
            configJson: '{}',
            updatedAt: 0,
          }
        );
      });
      onData(ordered);
    },
    (err) => onError?.(err)
  );
}

export function subscribeErpAuditLogs(
  uid: string,
  shopId: string,
  onData: (logs: ErpAuditLogDoc[]) => void,
  onError?: (err: unknown) => void
) {
  const q = query(erpAuditLogsCol(uid, shopId), orderBy('createdAt', 'desc'), limit(120));
  return onSnapshot(
    q,
    (snap) => {
      onData(snap.docs.map((d) => d.data() as ErpAuditLogDoc));
    },
    (err) => onError?.(err)
  );
}

export async function createErpMenu(
  uid: string,
  shopId: string,
  input: {
    name: string;
    icon: string;
    description: string;
    displayOrder: number;
    parentMenuId: string;
    moduleKey: ErpModuleKey;
    allowedRoleIds: string[];
    isActive: boolean;
    isSample?: boolean;
  },
  actor: ErpActor
): Promise<ErpMenuDoc> {
  const cleanName = input.name.trim().slice(0, 100);
  if (!cleanName) throw new Error('Menu name is required');
  const now = Date.now();
  const id = makeId('menu');
  const payload: ErpMenuDoc = {
    id,
    shopId,
    ownerUid: uid,
    name: cleanName,
    icon: (input.icon || 'folder').slice(0, 64),
    description: (input.description || '').trim().slice(0, 300),
    displayOrder: Math.max(0, Math.min(100000, Math.round(input.displayOrder || 0))),
    parentMenuId: (input.parentMenuId || '').trim().slice(0, 128),
    moduleKey: input.moduleKey,
    allowedRoleIds: input.allowedRoleIds.slice(0, 50),
    isActive: Boolean(input.isActive),
    isArchived: false,
    isSample: Boolean(input.isSample),
    createdAt: now,
    updatedAt: now,
  };
  await setDoc(doc(erpMenusCol(uid, shopId), id), payload);
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    'MENU_CREATE',
    'erpMenus',
    id,
    `Created menu "${cleanName}" linked to module "${getErpModuleMeta(input.moduleKey).defaultName}"${payload.parentMenuId ? ' (submenu)' : ''}.`
  );
  return payload;
}

export async function updateErpMenu(
  uid: string,
  shopId: string,
  existing: ErpMenuDoc,
  patch: Partial<
    Pick<
      ErpMenuDoc,
      'name' | 'icon' | 'description' | 'displayOrder' | 'parentMenuId' | 'moduleKey' | 'allowedRoleIds' | 'isActive'
    >
  >,
  actor: ErpActor,
  auditSummary?: string
): Promise<void> {
  const cleanName = (patch.name ?? existing.name).trim().slice(0, 100);
  if (!cleanName) throw new Error('Menu name is required');
  const nextParent = (patch.parentMenuId ?? existing.parentMenuId).trim().slice(0, 128);
  if (nextParent === existing.id) throw new Error('A menu cannot be its own parent');
  const now = Math.max(Date.now(), existing.createdAt);
  const payload: ErpMenuDoc = {
    ...existing,
    name: cleanName,
    icon: (patch.icon ?? existing.icon).slice(0, 64),
    description: (patch.description ?? existing.description).trim().slice(0, 300),
    displayOrder: Math.max(0, Math.min(100000, Math.round(patch.displayOrder ?? existing.displayOrder))),
    parentMenuId: nextParent,
    moduleKey: patch.moduleKey ?? existing.moduleKey,
    allowedRoleIds: (patch.allowedRoleIds ?? existing.allowedRoleIds).slice(0, 50),
    isActive: patch.isActive ?? existing.isActive,
    updatedAt: now,
  };
  await setDoc(doc(erpMenusCol(uid, shopId), existing.id), payload);
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    'MENU_UPDATE',
    'erpMenus',
    existing.id,
    auditSummary || `Updated menu "${cleanName}" (module: ${getErpModuleMeta(payload.moduleKey).defaultName}, active: ${payload.isActive ? 'Yes' : 'No'}).`
  );
}

export async function reorderErpMenus(
  uid: string,
  shopId: string,
  orderedMenus: ErpMenuDoc[],
  actor: ErpActor
): Promise<void> {
  const batch = writeBatch(db);
  const now = Date.now();
  orderedMenus.forEach((m, idx) => {
    const nextOrder = idx + 1;
    if (m.displayOrder !== nextOrder) {
      batch.set(doc(erpMenusCol(uid, shopId), m.id), {
        ...m,
        displayOrder: nextOrder,
        updatedAt: Math.max(now, m.createdAt),
      });
    }
  });
  await batch.commit();
  await writeErpAuditLog(uid, shopId, actor, 'MENU_REORDER', 'erpMenus', 'order', `Reordered ${orderedMenus.length} navigation menus.`);
}

export async function archiveErpMenu(
  uid: string,
  shopId: string,
  menu: ErpMenuDoc,
  actor: ErpActor
): Promise<void> {
  const now = Math.max(Date.now(), menu.createdAt);
  await setDoc(doc(erpMenusCol(uid, shopId), menu.id), {
    ...menu,
    isActive: false,
    isArchived: true,
    updatedAt: now,
  });
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    'MENU_ARCHIVE',
    'erpMenus',
    menu.id,
    `Archived menu "${menu.name}" (underlying business records preserved; menu can be restored).`
  );
}

export async function restoreErpMenu(
  uid: string,
  shopId: string,
  menu: ErpMenuDoc,
  actor: ErpActor
): Promise<void> {
  const now = Math.max(Date.now(), menu.createdAt);
  await setDoc(doc(erpMenusCol(uid, shopId), menu.id), {
    ...menu,
    isActive: true,
    isArchived: false,
    updatedAt: now,
  });
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    'MENU_RESTORE',
    'erpMenus',
    menu.id,
    `Restored menu "${menu.name}" back to active navigation.`
  );
}

export async function permanentlyDeleteErpMenu(
  uid: string,
  shopId: string,
  menu: ErpMenuDoc,
  actor: ErpActor
): Promise<void> {
  await deleteDoc(doc(erpMenusCol(uid, shopId), menu.id));
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    'MENU_DELETE',
    'erpMenus',
    menu.id,
    `Permanently deleted menu "${menu.name}" (zero underlying business data deleted).`
  );
}

export async function clearAllSampleMenus(
  uid: string,
  shopId: string,
  actor: ErpActor
): Promise<number> {
  const snap = await getDocs(erpMenusCol(uid, shopId));
  const sampleDocs = snap.docs.filter((d) => Boolean((d.data() as ErpMenuDoc).isSample));
  const batch = writeBatch(db);
  sampleDocs.forEach((d) => batch.delete(d.ref));
  const settingsSnap = await getDoc(erpSettingsRef(uid, shopId));
  if (settingsSnap.exists()) {
    batch.set(erpSettingsRef(uid, shopId), {
      ...(settingsSnap.data() as ErpSettingsDoc),
      sampleInitialized: false,
      updatedAt: Date.now(),
    });
  }
  await batch.commit();
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    'SAMPLE_CLEAR',
    'erpMenus',
    'sample',
    `Removed ${sampleDocs.length} SAMPLE / DEMO menu item(s). Clean empty workspace active.`
  );
  return sampleDocs.length;
}

export async function createOptionalSampleMenu(
  uid: string,
  shopId: string,
  actor: ErpActor
): Promise<void> {
  const now = Date.now();
  const sampleMenuId = 'sample_erp_overview';
  const payload: ErpMenuDoc = {
    id: sampleMenuId,
    shopId,
    ownerUid: uid,
    name: 'Sample Overview',
    icon: 'layout-dashboard',
    description: 'Optional demonstration menu (SAMPLE / DEMO). Edit or delete anytime without affecting business records.',
    displayOrder: 1,
    parentMenuId: '',
    moduleKey: 'dashboard',
    allowedRoleIds: ERP_DEFAULT_ROLES.map((r) => r.id),
    isActive: true,
    isArchived: false,
    isSample: true,
    createdAt: now,
    updatedAt: now,
  };
  await setDoc(doc(erpMenusCol(uid, shopId), sampleMenuId), payload);
  await writeErpAuditLog(uid, shopId, actor, 'SAMPLE_RESTORE', 'erpMenus', sampleMenuId, 'Added optional removable SAMPLE / DEMO menu.');
}

export async function toggleErpModule(
  uid: string,
  shopId: string,
  mod: ErpModuleDoc,
  isEnabled: boolean,
  actor: ErpActor
): Promise<void> {
  const meta = getErpModuleMeta(mod.moduleKey);
  if (meta.protectedCore && !isEnabled) {
    throw new Error('Core Settings module is protected and cannot be disabled.');
  }
  const payload: ErpModuleDoc = {
    ...mod,
    id: mod.moduleKey,
    shopId,
    ownerUid: uid,
    isEnabled,
    updatedAt: Date.now(),
  };
  await setDoc(doc(erpModulesCol(uid, shopId), mod.moduleKey), payload);
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    isEnabled ? 'MODULE_ENABLE' : 'MODULE_DISABLE',
    'erpModules',
    mod.moduleKey,
    `${isEnabled ? 'Enabled' : 'Disabled'} module "${mod.displayName}" (existing data preserved).`
  );
}
