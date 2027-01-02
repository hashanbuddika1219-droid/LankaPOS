import {
  collection,
  deleteDoc,
  doc,
  limit,
  onSnapshot,
  orderBy,
  query,
  runTransaction,
  setDoc,
} from 'firebase/firestore';
import { db } from './firebase';
import { makeId } from './utils';
import { writeErpAuditLog, type ErpActor } from './erpService';
import type { ErpSettingsDoc } from './erpTypes';
import type {
  ErpApprovalStatus,
  ErpInventoryItemDoc,
  ErpJobLineCategory,
  ErpJobLineDoc,
  ErpJobLineStage,
  ErpJobOrderDoc,
  ErpJobPriority,
  ErpJobStatus,
  ErpSetupKind,
  ErpSetupRecordDoc,
  ErpStockTxnDoc,
  ErpStockTxnType,
} from './erpOpsTypes';
import { todayIsoDate } from './erpOpsTypes';

const setupCol = (uid: string, shopId: string) =>
  collection(db, 'users', uid, 'shops', shopId, 'erpSetupRecords');
const itemsCol = (uid: string, shopId: string) =>
  collection(db, 'users', uid, 'shops', shopId, 'erpInventoryItems');
const txnsCol = (uid: string, shopId: string) =>
  collection(db, 'users', uid, 'shops', shopId, 'erpStockTxns');
const jobsCol = (uid: string, shopId: string) =>
  collection(db, 'users', uid, 'shops', shopId, 'erpJobOrders');
const jobLinesCol = (uid: string, shopId: string) =>
  collection(db, 'users', uid, 'shops', shopId, 'erpJobLines');

// ==================== REAL-TIME SUBSCRIPTIONS ====================

export function subscribeErpSetupRecords(
  uid: string,
  shopId: string,
  onData: (rows: ErpSetupRecordDoc[]) => void
) {
  return onSnapshot(query(setupCol(uid, shopId), orderBy('createdAt', 'desc')), (snap) => {
    onData(snap.docs.map((d) => d.data() as ErpSetupRecordDoc));
  });
}

export function subscribeErpInventoryItems(
  uid: string,
  shopId: string,
  onData: (rows: ErpInventoryItemDoc[]) => void
) {
  return onSnapshot(query(itemsCol(uid, shopId), orderBy('updatedAt', 'desc')), (snap) => {
    onData(snap.docs.map((d) => d.data() as ErpInventoryItemDoc));
  });
}

export function subscribeErpStockTxns(
  uid: string,
  shopId: string,
  onData: (rows: ErpStockTxnDoc[]) => void
) {
  return onSnapshot(query(txnsCol(uid, shopId), orderBy('createdAt', 'desc'), limit(200)), (snap) => {
    onData(snap.docs.map((d) => d.data() as ErpStockTxnDoc));
  });
}

export function subscribeErpJobOrders(
  uid: string,
  shopId: string,
  onData: (rows: ErpJobOrderDoc[]) => void
) {
  return onSnapshot(query(jobsCol(uid, shopId), orderBy('createdAt', 'desc')), (snap) => {
    onData(snap.docs.map((d) => d.data() as ErpJobOrderDoc));
  });
}

export function subscribeErpJobLines(
  uid: string,
  shopId: string,
  onData: (rows: ErpJobLineDoc[]) => void
) {
  return onSnapshot(query(jobLinesCol(uid, shopId), orderBy('createdAt', 'desc'), limit(400)), (snap) => {
    onData(snap.docs.map((d) => d.data() as ErpJobLineDoc));
  });
}

// ==================== COMPANY SETTINGS UPDATE ====================

export async function saveErpSettings(
  uid: string,
  shopId: string,
  existing: ErpSettingsDoc,
  patch: Partial<ErpSettingsDoc>,
  actor: ErpActor
): Promise<void> {
  const payload: ErpSettingsDoc = {
    ...existing,
    ...patch,
    id: 'default',
    shopId,
    ownerUid: uid,
    currency: (patch.currency ?? existing.currency ?? 'LKR').slice(0, 10),
    timeZone: (patch.timeZone ?? existing.timeZone ?? 'Asia/Colombo').slice(0, 64),
    dateFormat: (patch.dateFormat ?? existing.dateFormat ?? 'YYYY-MM-DD').slice(0, 32),
    language: (patch.language ?? existing.language ?? 'en').slice(0, 16),
    companyLogoUrl: (patch.companyLogoUrl ?? existing.companyLogoUrl ?? '').slice(0, 500),
    registrationDetails: (patch.registrationDetails ?? existing.registrationDetails ?? '').slice(0, 200),
    measurementUnits: (patch.measurementUnits ?? existing.measurementUnits ?? []).slice(0, 50),
    orderTypes: (patch.orderTypes ?? existing.orderTypes ?? []).slice(0, 30),
    orderStatuses: (patch.orderStatuses ?? existing.orderStatuses ?? []).slice(0, 30),
    productionStages: (patch.productionStages ?? existing.productionStages ?? []).slice(0, 30),
    inventoryTypes: (patch.inventoryTypes ?? existing.inventoryTypes ?? []).slice(0, 30),
    dashboardWidgets: (patch.dashboardWidgets ?? existing.dashboardWidgets ?? []).slice(0, 30),
    updatedAt: Date.now(),
  };
  await setDoc(doc(db, 'users', uid, 'shops', shopId, 'erpSettings', 'default'), payload);
  await writeErpAuditLog(uid, shopId, actor, 'SETTINGS_UPDATE', 'erpSettings', 'default', 'Updated Manufacturing ERP company setup and workflow rules.');
}

// ==================== SETUP RECORDS (DEPTS, WAREHOUSES, ROLES, EMPLOYEES, CUSTOM FIELDS, SUPPLIERS) ====================

export async function saveErpSetupRecord(
  uid: string,
  shopId: string,
  existing: ErpSetupRecordDoc | null,
  input: {
    kind: ErpSetupKind;
    code?: string;
    name: string;
    parentId?: string;
    detailsJson?: string;
    isActive?: boolean;
  },
  actor: ErpActor
): Promise<ErpSetupRecordDoc> {
  const cleanName = input.name.trim().slice(0, 160);
  if (!cleanName) throw new Error('Name is required');
  const now = Date.now();
  const id = existing?.id || makeId('setup');
  const payload: ErpSetupRecordDoc = {
    id,
    shopId,
    ownerUid: uid,
    kind: input.kind,
    code: (input.code ?? existing?.code ?? '').trim().slice(0, 64),
    name: cleanName,
    parentId: (input.parentId ?? existing?.parentId ?? '').trim().slice(0, 128),
    detailsJson: (input.detailsJson ?? existing?.detailsJson ?? '{}').slice(0, 4000),
    isActive: input.isActive ?? existing?.isActive ?? true,
    isSample: existing?.isSample ?? false,
    createdAt: existing?.createdAt ?? now,
    updatedAt: Math.max(now, existing?.createdAt ?? now),
  };
  await setDoc(doc(setupCol(uid, shopId), id), payload);
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    existing ? `${input.kind}_UPDATE` : `${input.kind}_CREATE`,
    'erpSetupRecords',
    id,
    `${existing ? 'Updated' : 'Created'} ${input.kind.toLowerCase().replace(/_/g, ' ')} "${cleanName}".`
  );
  return payload;
}

export async function deleteErpSetupRecord(
  uid: string,
  shopId: string,
  record: ErpSetupRecordDoc,
  actor: ErpActor
): Promise<void> {
  await deleteDoc(doc(setupCol(uid, shopId), record.id));
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    `${record.kind}_DELETE`,
    'erpSetupRecords',
    record.id,
    `Deleted ${record.kind.toLowerCase().replace(/_/g, ' ')} "${record.name}".`
  );
}

// ==================== UNIVERSAL INVENTORY + ATOMIC STOCK TRANSACTIONS ====================

export async function saveErpInventoryItem(
  uid: string,
  shopId: string,
  existing: ErpInventoryItemDoc | null,
  input: Partial<ErpInventoryItemDoc> & { name: string },
  actor: ErpActor
): Promise<ErpInventoryItemDoc> {
  const cleanName = input.name.trim().slice(0, 200);
  if (!cleanName) throw new Error('Item name is required');
  const now = Date.now();
  const id = existing?.id || makeId('erpitem');
  const code = (input.code ?? existing?.code ?? `ITM-${Math.floor(1000 + Math.random() * 9000)}`).trim().slice(0, 64);
  const payload: ErpInventoryItemDoc = {
    id,
    shopId,
    ownerUid: uid,
    code,
    name: cleanName,
    itemType: (input.itemType ?? existing?.itemType ?? 'Raw Material').trim().slice(0, 64),
    unit: (input.unit ?? existing?.unit ?? 'pcs').trim().slice(0, 32),
    barcode: (input.barcode ?? existing?.barcode ?? code).trim().slice(0, 128),
    qrCode: (input.qrCode ?? existing?.qrCode ?? `ERP:${code}`).trim().slice(0, 256),
    warehouseId: (input.warehouseId ?? existing?.warehouseId ?? '').trim().slice(0, 128),
    warehouseName: (input.warehouseName ?? existing?.warehouseName ?? '').trim().slice(0, 160),
    locationName: (input.locationName ?? existing?.locationName ?? '').trim().slice(0, 160),
    batchNumber: (input.batchNumber ?? existing?.batchNumber ?? '').trim().slice(0, 100),
    serialNumber: (input.serialNumber ?? existing?.serialNumber ?? '').trim().slice(0, 100),
    expiryDate: (input.expiryDate ?? existing?.expiryDate ?? '').trim().slice(0, 32),
    currentStock: Number.isFinite(input.currentStock) ? Number(input.currentStock) : (existing?.currentStock ?? 0),
    minStock: Math.max(0, Number(input.minStock ?? existing?.minStock ?? 0) || 0),
    maxStock: Math.max(0, Number(input.maxStock ?? existing?.maxStock ?? 0) || 0),
    unitCostCents: Math.max(0, Math.round(Number(input.unitCostCents ?? existing?.unitCostCents ?? 0) || 0)),
    customValuesJson: (input.customValuesJson ?? existing?.customValuesJson ?? '{}').slice(0, 4000),
    isArchived: Boolean(input.isArchived ?? existing?.isArchived ?? false),
    isSample: Boolean(existing?.isSample ?? false),
    createdAt: existing?.createdAt ?? now,
    updatedAt: Math.max(now, existing?.createdAt ?? now),
  };
  await setDoc(doc(itemsCol(uid, shopId), id), payload);
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    existing ? 'ITEM_UPDATE' : 'ITEM_CREATE',
    'erpInventoryItems',
    id,
    `${existing ? 'Updated' : 'Added'} ${payload.itemType} "${cleanName}" (${payload.currentStock} ${payload.unit}).`
  );
  return payload;
}

export async function recordAtomicStockTxn(
  uid: string,
  shopId: string,
  args: {
    itemId: string;
    txnType: ErpStockTxnType;
    qtyDelta: number;
    warehouseId?: string;
    warehouseName?: string;
    unitCostCents?: number;
    jobOrderId?: string;
    jobNumber?: string;
    batchNumber?: string;
    txnDate?: string;
    notes?: string;
    allowNegativeStock: boolean;
  },
  actor: ErpActor
): Promise<ErpStockTxnDoc> {
  const itemRef = doc(itemsCol(uid, shopId), args.itemId);
  const txnId = makeId('stx');
  const txnRef = doc(txnsCol(uid, shopId), txnId);
  const now = Date.now();

  const savedTxn = await runTransaction(db, async (tx) => {
    const snap = await tx.get(itemRef);
    if (!snap.exists()) throw new Error('Inventory item not found');
    const item = snap.data() as ErpInventoryItemDoc;
    const nextStock = Math.round((item.currentStock + args.qtyDelta) * 1000) / 1000;
    if (!args.allowNegativeStock && nextStock < -0.0001) {
      throw new Error(
        `Insufficient stock for "${item.name}". Available: ${item.currentStock} ${item.unit}. Enable negative stock in Settings if authorized.`
      );
    }
    const updatedItem: ErpInventoryItemDoc = {
      ...item,
      currentStock: nextStock,
      warehouseId: args.warehouseId ? args.warehouseId.slice(0, 128) : item.warehouseId,
      warehouseName: args.warehouseName ? args.warehouseName.slice(0, 160) : item.warehouseName,
      updatedAt: Math.max(now, item.createdAt),
    };
    const txnDoc: ErpStockTxnDoc = {
      id: txnId,
      shopId,
      ownerUid: uid,
      itemId: item.id,
      itemName: item.name.slice(0, 200),
      warehouseId: (args.warehouseId || item.warehouseId || '').slice(0, 128),
      warehouseName: (args.warehouseName || item.warehouseName || '').slice(0, 160),
      txnType: args.txnType,
      qtyDelta: Math.round(args.qtyDelta * 1000) / 1000,
      balanceAfter: nextStock,
      unit: item.unit.slice(0, 32),
      unitCostCents: Math.max(0, Math.round(args.unitCostCents ?? item.unitCostCents ?? 0)),
      jobOrderId: (args.jobOrderId || '').slice(0, 128),
      jobNumber: (args.jobNumber || '').slice(0, 64),
      batchNumber: (args.batchNumber || item.batchNumber || '').slice(0, 100),
      txnDate: (args.txnDate || todayIsoDate()).slice(0, 32),
      actorName: (actor.name || 'Company Admin').slice(0, 120),
      notes: (args.notes || '').trim().slice(0, 500),
      createdAt: now,
    };
    tx.set(itemRef, updatedItem);
    tx.set(txnRef, txnDoc);
    return txnDoc;
  });

  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    `STOCK_${args.txnType}`,
    'erpStockTxns',
    savedTxn.id,
    `${args.txnType} ${savedTxn.qtyDelta >= 0 ? '+' : ''}${savedTxn.qtyDelta} ${savedTxn.unit} of "${savedTxn.itemName}" (Balance: ${savedTxn.balanceAfter}).`
  );
  return savedTxn;
}

// ==================== JOB ORDERS & ORDER-WISE WORKFLOW ====================

export async function saveErpJobOrder(
  uid: string,
  shopId: string,
  existing: ErpJobOrderDoc | null,
  input: Partial<ErpJobOrderDoc> & { jobNumber: string },
  actor: ErpActor
): Promise<ErpJobOrderDoc> {
  const cleanJobNo = input.jobNumber.trim().slice(0, 64);
  if (!cleanJobNo) throw new Error('Job Number is required');
  const now = Date.now();
  const id = existing?.id || makeId('job');
  const payload: ErpJobOrderDoc = {
    id,
    shopId,
    ownerUid: uid,
    jobNumber: cleanJobNo,
    orderType: (input.orderType ?? existing?.orderType ?? 'Company Order').trim().slice(0, 80),
    customerOrRef: (input.customerOrRef ?? existing?.customerOrRef ?? '').trim().slice(0, 160),
    departmentName: (input.departmentName ?? existing?.departmentName ?? '').trim().slice(0, 120),
    productionAreaName: (input.productionAreaName ?? existing?.productionAreaName ?? '').trim().slice(0, 120),
    supervisorName: (input.supervisorName ?? existing?.supervisorName ?? '').trim().slice(0, 120),
    batchOrBlendNo: (input.batchOrBlendNo ?? existing?.batchOrBlendNo ?? '').trim().slice(0, 100),
    batchOrBlendName: (input.batchOrBlendName ?? existing?.batchOrBlendName ?? '').trim().slice(0, 160),
    description: (input.description ?? existing?.description ?? '').trim().slice(0, 500),
    plannedQty: Math.max(0, Number(input.plannedQty ?? existing?.plannedQty ?? 0) || 0),
    unit: (input.unit ?? existing?.unit ?? 'pcs').trim().slice(0, 32),
    allowancePercent: Math.max(0, Math.min(100, Number(input.allowancePercent ?? existing?.allowancePercent ?? 2) || 0)),
    priority: (input.priority ?? existing?.priority ?? 'NORMAL') as ErpJobPriority,
    startDate: (input.startDate ?? existing?.startDate ?? todayIsoDate()).trim().slice(0, 32),
    expectedDate: (input.expectedDate ?? existing?.expectedDate ?? '').trim().slice(0, 32),
    completedDate: (input.completedDate ?? existing?.completedDate ?? '').trim().slice(0, 32),
    status: (input.status ?? existing?.status ?? 'OPEN') as ErpJobStatus,
    orderRevenueCents: Math.max(0, Math.round(Number(input.orderRevenueCents ?? existing?.orderRevenueCents ?? 0) || 0)),
    labourCostCents: Math.max(0, Math.round(Number(input.labourCostCents ?? existing?.labourCostCents ?? 0) || 0)),
    packagingCostCents: Math.max(0, Math.round(Number(input.packagingCostCents ?? existing?.packagingCostCents ?? 0) || 0)),
    machineCostCents: Math.max(0, Math.round(Number(input.machineCostCents ?? existing?.machineCostCents ?? 0) || 0)),
    electricityCostCents: Math.max(0, Math.round(Number(input.electricityCostCents ?? existing?.electricityCostCents ?? 0) || 0)),
    otherCostCents: Math.max(0, Math.round(Number(input.otherCostCents ?? existing?.otherCostCents ?? 0) || 0)),
    notes: (input.notes ?? existing?.notes ?? '').trim().slice(0, 1000),
    customValuesJson: (input.customValuesJson ?? existing?.customValuesJson ?? '{}').slice(0, 4000),
    isSample: Boolean(existing?.isSample ?? false),
    createdAt: existing?.createdAt ?? now,
    updatedAt: Math.max(now, existing?.createdAt ?? now),
  };
  await setDoc(doc(jobsCol(uid, shopId), id), payload);
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    existing ? 'JOB_UPDATE' : 'JOB_CREATE',
    'erpJobOrders',
    id,
    `${existing ? 'Updated' : 'Created'} Job Order "${cleanJobNo}" (${payload.orderType} • Status: ${payload.status}).`
  );
  return payload;
}

export async function recordErpJobLine(
  uid: string,
  shopId: string,
  input: {
    jobOrderId?: string;
    jobNumber?: string;
    lineCategory: ErpJobLineCategory;
    stage: ErpJobLineStage;
    itemId?: string;
    itemName: string;
    batchRef?: string;
    warehouseId?: string;
    warehouseName?: string;
    unit?: string;
    eventDate: string;
    plannedQty?: number;
    qty?: number;
    allowancePercent?: number;
    sweepingLossQty?: number;
    processLossQty?: number;
    sampleQty?: number;
    damagedQty?: number;
    returnQty?: number;
    approvedQty?: number;
    rejectedQty?: number;
    unitCostCents?: number;
    checkedOk?: boolean;
    approvalStatus?: ErpApprovalStatus;
    performedBy?: string;
    receivedBy?: string;
    remarks?: string;
    syncWarehouseStock?: boolean;
    allowNegativeStock?: boolean;
  },
  actor: ErpActor
): Promise<ErpJobLineDoc> {
  const cleanItemName = input.itemName.trim().slice(0, 200);
  if (!cleanItemName) throw new Error('Material / Item name is required');
  if (!input.eventDate.trim()) throw new Error('Date is required');

  const now = Date.now();
  const id = makeId('jline');
  const qty = Math.max(0, Number(input.qty || 0));
  const returnQty = Math.max(0, Number(input.returnQty || 0));

  // Optional atomic inventory update when linked to an inventory item
  if (input.syncWarehouseStock && input.itemId) {
    if (input.stage === 'ISSUED' || input.stage === 'EXTRA_REQUEST') {
      if (qty > 0) {
        await recordAtomicStockTxn(
          uid,
          shopId,
          {
            itemId: input.itemId,
            txnType: 'ISSUE',
            qtyDelta: -qty,
            warehouseId: input.warehouseId,
            warehouseName: input.warehouseName,
            unitCostCents: input.unitCostCents,
            jobOrderId: input.jobOrderId,
            jobNumber: input.jobNumber,
            batchNumber: input.batchRef,
            txnDate: input.eventDate,
            notes: `${input.stage} for Job ${input.jobNumber || ''} ${input.remarks || ''}`.trim(),
            allowNegativeStock: Boolean(input.allowNegativeStock),
          },
          actor
        );
      }
    } else if (input.stage === 'RETURN_TO_WAREHOUSE') {
      const ret = returnQty > 0 ? returnQty : qty;
      if (ret > 0) {
        await recordAtomicStockTxn(
          uid,
          shopId,
          {
            itemId: input.itemId,
            txnType: 'RETURN',
            qtyDelta: ret,
            warehouseId: input.warehouseId,
            warehouseName: input.warehouseName,
            unitCostCents: input.unitCostCents,
            jobOrderId: input.jobOrderId,
            jobNumber: input.jobNumber,
            batchNumber: input.batchRef,
            txnDate: input.eventDate,
            notes: `Return to warehouse from Job ${input.jobNumber || ''} ${input.remarks || ''}`.trim(),
            allowNegativeStock: true,
          },
          actor
        );
      }
    } else if (input.stage === 'RECEIVED' || input.stage === 'PO_ORDER' || input.stage === 'PRODUCTION_RUN') {
      if (qty > 0) {
        await recordAtomicStockTxn(
          uid,
          shopId,
          {
            itemId: input.itemId,
            txnType: 'RECEIVE',
            qtyDelta: qty,
            warehouseId: input.warehouseId,
            warehouseName: input.warehouseName,
            unitCostCents: input.unitCostCents,
            jobOrderId: input.jobOrderId,
            jobNumber: input.jobNumber,
            batchNumber: input.batchRef,
            txnDate: input.eventDate,
            notes: `${input.stage} ${input.jobNumber ? `Job ${input.jobNumber}` : ''} ${input.remarks || ''}`.trim(),
            allowNegativeStock: true,
          },
          actor
        );
      }
    }
  }

  const payload: ErpJobLineDoc = {
    id,
    shopId,
    ownerUid: uid,
    jobOrderId: (input.jobOrderId || '').slice(0, 128),
    jobNumber: (input.jobNumber || '').slice(0, 64),
    lineCategory: input.lineCategory,
    stage: input.stage,
    itemId: (input.itemId || '').slice(0, 128),
    itemName: cleanItemName,
    batchRef: (input.batchRef || '').trim().slice(0, 120),
    warehouseId: (input.warehouseId || '').slice(0, 128),
    warehouseName: (input.warehouseName || '').trim().slice(0, 160),
    unit: (input.unit || 'pcs').trim().slice(0, 32),
    eventDate: input.eventDate.trim().slice(0, 32),
    plannedQty: Math.max(0, Number(input.plannedQty || 0)),
    qty,
    allowancePercent: Math.max(0, Math.min(100, Number(input.allowancePercent || 0))),
    sweepingLossQty: Math.max(0, Number(input.sweepingLossQty || 0)),
    processLossQty: Math.max(0, Number(input.processLossQty || 0)),
    sampleQty: Math.max(0, Number(input.sampleQty || 0)),
    damagedQty: Math.max(0, Number(input.damagedQty || 0)),
    returnQty,
    approvedQty: Math.max(0, Number(input.approvedQty || 0)),
    rejectedQty: Math.max(0, Number(input.rejectedQty || 0)),
    unitCostCents: Math.max(0, Math.round(Number(input.unitCostCents || 0))),
    checkedOk: Boolean(input.checkedOk),
    approvalStatus: input.approvalStatus || 'APPROVED',
    performedBy: (input.performedBy || actor.name || 'Admin').trim().slice(0, 120),
    receivedBy: (input.receivedBy || '').trim().slice(0, 120),
    remarks: (input.remarks || '').trim().slice(0, 1000),
    createdAt: now,
    updatedAt: now,
  };
  await setDoc(doc(jobLinesCol(uid, shopId), id), payload);
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    `JOB_${input.stage}`,
    'erpJobLines',
    id,
    `${input.stage.replace(/_/g, ' ')} on ${input.eventDate}: ${cleanItemName} (${qty || returnQty} ${payload.unit})${input.jobNumber ? ` [Job ${input.jobNumber}]` : ''}.`
  );
  return payload;
}

export async function updateErpJobLineApproval(
  uid: string,
  shopId: string,
  line: ErpJobLineDoc,
  approvalStatus: ErpApprovalStatus,
  checkedOk: boolean,
  actor: ErpActor
): Promise<void> {
  const payload: ErpJobLineDoc = {
    ...line,
    approvalStatus,
    checkedOk,
    approvedQty: approvalStatus === 'APPROVED' ? (line.approvedQty || line.qty) : 0,
    updatedAt: Math.max(Date.now(), line.createdAt),
  };
  await setDoc(doc(jobLinesCol(uid, shopId), line.id), payload);
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    `LINE_${approvalStatus}`,
    'erpJobLines',
    line.id,
    `${approvalStatus} ${line.stage} for "${line.itemName}"${line.jobNumber ? ` [Job ${line.jobNumber}]` : ''}.`
  );
}

export async function deleteErpJobLine(
  uid: string,
  shopId: string,
  line: ErpJobLineDoc,
  actor: ErpActor
): Promise<void> {
  await deleteDoc(doc(jobLinesCol(uid, shopId), line.id));
  await writeErpAuditLog(
    uid,
    shopId,
    actor,
    'JOB_LINE_DELETE',
    'erpJobLines',
    line.id,
    `Removed ${line.stage} entry for "${line.itemName}"${line.jobNumber ? ` [Job ${line.jobNumber}]` : ''}.`
  );
}
