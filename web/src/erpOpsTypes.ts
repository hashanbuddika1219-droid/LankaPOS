export type ErpSetupKind =
  | 'DEPARTMENT'
  | 'WAREHOUSE'
  | 'PRODUCTION_AREA'
  | 'STORAGE_LOCATION'
  | 'ROLE'
  | 'EMPLOYEE'
  | 'CUSTOM_FIELD'
  | 'SUPPLIER'
  | 'CUSTOMER'
  | 'MACHINE'
  | 'BOM'
  | 'QC_CHECKLIST'
  | 'ITEM_CATEGORY'
  | 'TOOL_TOGGLE';

export interface ErpSetupRecordDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  kind: ErpSetupKind;
  code: string;
  name: string;
  parentId: string;
  detailsJson: string;
  isActive: boolean;
  isSample: boolean;
  createdAt: number;
  updatedAt: number;
}

export const ERP_INVENTORY_TYPES = [
  'Raw Material',
  'Packaging Material',
  'Semi-Finished Product',
  'Finished Product',
  'Consumable',
  'Spare Parts',
  'Custom',
] as const;

export const ERP_CUSTOM_FIELD_TYPES = [
  'TEXT',
  'NUMBER',
  'DECIMAL',
  'DATE',
  'TIME',
  'DROPDOWN',
  'MULTI_SELECT',
  'CHECKBOX',
  'FILE',
  'IMAGE',
  'BARCODE',
  'QR',
] as const;

export const ERP_CUSTOM_FIELD_TARGETS = [
  'ITEM',
  'JOB_ORDER',
  'MATERIAL_REQUEST',
  'PRODUCTION',
  'QC',
  'SUPPLIER',
  'PURCHASE',
  'WAREHOUSE',
  'EMPLOYEE',
] as const;

export interface ErpInventoryItemDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  code: string;
  name: string;
  itemType: string;
  unit: string;
  barcode: string;
  qrCode: string;
  warehouseId: string;
  warehouseName: string;
  locationName: string;
  batchNumber: string;
  serialNumber: string;
  expiryDate: string;
  currentStock: number;
  minStock: number;
  maxStock: number;
  unitCostCents: number;
  customValuesJson: string;
  isArchived: boolean;
  isSample: boolean;
  createdAt: number;
  updatedAt: number;
}

export type ErpStockTxnType = 'RECEIVE' | 'ISSUE' | 'RETURN' | 'TRANSFER' | 'ADJUSTMENT';

export interface ErpStockTxnDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  itemId: string;
  itemName: string;
  warehouseId: string;
  warehouseName: string;
  txnType: ErpStockTxnType;
  qtyDelta: number;
  balanceAfter: number;
  unit: string;
  unitCostCents: number;
  jobOrderId: string;
  jobNumber: string;
  batchNumber: string;
  txnDate: string;
  actorName: string;
  notes: string;
  createdAt: number;
}

export type ErpJobPriority = 'LOW' | 'NORMAL' | 'HIGH' | 'URGENT';
export type ErpJobStatus =
  | 'DRAFT'
  | 'PENDING_APPROVAL'
  | 'APPROVED'
  | 'MATERIALS_PENDING'
  | 'READY_FOR_PRODUCTION'
  | 'IN_PRODUCTION'
  | 'QUALITY_CHECKING'
  | 'COMPLETED'
  | 'DELIVERED'
  | 'CLOSED'
  | 'CANCELLED'
  | 'OPEN'
  | 'REQUESTED'
  | 'RECEIVED'
  | 'PCN_CLOSED';

export const ERP_ORDER_STATUS_LIST: { key: ErpJobStatus; label: string; color: string; bg: string }[] = [
  { key: 'DRAFT', label: 'Draft', color: '#475569', bg: '#f1f5f9' },
  { key: 'PENDING_APPROVAL', label: 'Pending Approval', color: '#b45309', bg: '#fef3c7' },
  { key: 'APPROVED', label: 'Approved', color: '#1d4ed8', bg: '#eff6ff' },
  { key: 'MATERIALS_PENDING', label: 'Materials Pending', color: '#b45309', bg: '#fffbeb' },
  { key: 'READY_FOR_PRODUCTION', label: 'Ready for Production', color: '#0369a1', bg: '#e0f2fe' },
  { key: 'IN_PRODUCTION', label: 'In Production', color: '#2563eb', bg: '#dbeafe' },
  { key: 'QUALITY_CHECKING', label: 'Quality Checking', color: '#7c3aed', bg: '#f3e8ff' },
  { key: 'COMPLETED', label: 'Completed', color: '#059669', bg: '#ecfdf5' },
  { key: 'DELIVERED', label: 'Delivered', color: '#0d9488', bg: '#ccfbf1' },
  { key: 'CLOSED', label: 'Closed', color: '#0f172a', bg: '#e2e8f0' },
  { key: 'CANCELLED', label: 'Cancelled', color: '#dc2626', bg: '#fef2f2' },
];

export function isOrderClosedStatus(status: string): boolean {
  return status === 'CLOSED' || status === 'PCN_CLOSED' || status === 'CANCELLED';
}

export function formatOrderStatusLabel(status: string): string {
  if (status === 'PCN_CLOSED') return 'Closed';
  if (status === 'OPEN') return 'Approved';
  if (status === 'REQUESTED') return 'Materials Pending';
  if (status === 'RECEIVED') return 'Ready for Production';
  return ERP_ORDER_STATUS_LIST.find((s) => s.key === status)?.label || status.replace(/_/g, ' ');
}

export interface ErpJobOrderDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  jobNumber: string;
  orderType: string;
  customerOrRef: string;
  departmentName: string;
  productionAreaName: string;
  supervisorName: string;
  batchOrBlendNo: string;
  batchOrBlendName: string;
  description: string;
  plannedQty: number;
  unit: string;
  allowancePercent: number;
  priority: ErpJobPriority;
  startDate: string;
  expectedDate: string;
  completedDate: string;
  status: ErpJobStatus;
  orderRevenueCents: number;
  labourCostCents: number;
  packagingCostCents: number;
  machineCostCents: number;
  electricityCostCents: number;
  otherCostCents: number;
  notes: string;
  customValuesJson: string;
  isSample: boolean;
  createdAt: number;
  updatedAt: number;
}

export type ErpJobLineCategory =
  | 'MATERIAL'
  | 'BATCH_INPUT'
  | 'PRODUCTION_OUTPUT'
  | 'QUALITY_CHECK'
  | 'PURCHASE_ORDER';

export type ErpJobLineStage =
  | 'REQUESTED'
  | 'RECEIVED'
  | 'ISSUED'
  | 'EXTRA_REQUEST'
  | 'WASTAGE_LOG'
  | 'RETURN_TO_WAREHOUSE'
  | 'QC_INSPECTION'
  | 'PRODUCTION_RUN'
  | 'PO_REQUEST'
  | 'PO_APPROVED'
  | 'PO_ORDER'
  | 'PO_RECEIVED'
  | 'PO_INSPECTED'
  | 'PO_INVOICED';

export type ErpApprovalStatus = 'PENDING' | 'APPROVED' | 'REJECTED';

export interface ErpJobLineDoc {
  id: string;
  shopId: string;
  ownerUid: string;
  jobOrderId: string;
  jobNumber: string;
  lineCategory: ErpJobLineCategory;
  stage: ErpJobLineStage;
  itemId: string;
  itemName: string;
  batchRef: string;
  warehouseId: string;
  warehouseName: string;
  unit: string;
  eventDate: string;
  plannedQty: number;
  qty: number;
  allowancePercent: number;
  sweepingLossQty: number;
  processLossQty: number;
  sampleQty: number;
  damagedQty: number;
  returnQty: number;
  approvedQty: number;
  rejectedQty: number;
  unitCostCents: number;
  checkedOk: boolean;
  approvalStatus: ErpApprovalStatus;
  performedBy: string;
  receivedBy: string;
  remarks: string;
  createdAt: number;
  updatedAt: number;
}

export interface ErpVarianceSummary {
  baseQty: number;
  allowancePercent: number;
  allowedMaxQty: number;
  requestedQty: number;
  receivedQty: number;
  issuedQty: number;
  extraRequestedQty: number;
  sweepingLossQty: number;
  processLossQty: number;
  sampleQty: number;
  damagedQty: number;
  totalWastageAndSamplesQty: number;
  returnedToWarehouseQty: number;
  netConsumedQty: number;
  extraUsedQty: number;
  extraUsedPercent: number;
  statusColor: 'GREEN' | 'RED' | 'NEUTRAL';
  indicatorLabel: 'WITHIN_ALLOWANCE' | 'SAVINGS' | 'EXCESS_USAGE' | 'NO_USAGE';
  materialCostCents: number;
  totalCostCents: number;
  producedQty: number;
  rejectedOutputQty: number;
  efficiencyPercent: number;
  costPerUnitCents: number;
  profitOrLossCents: number | null;
}

/**
 * Pure, deterministic Order-wise Material & Batch Consumption + Variance + Costing calculator.
 * Implements exact GREEN (within configured tolerance, e.g. <= 2%) vs RED (excess usage > tolerance) indicators,
 * plus separate financial Profit / Loss ONLY when order revenue is provided (never conflating usage variance with P&L).
 */
export function computeJobVarianceSummary(
  job: ErpJobOrderDoc,
  lines: ErpJobLineDoc[],
  categoryFilter?: 'MATERIAL' | 'BATCH_INPUT'
): ErpVarianceSummary {
  const relevant = lines.filter((l) =>
    categoryFilter
      ? l.lineCategory === categoryFilter
      : l.lineCategory === 'MATERIAL' || l.lineCategory === 'BATCH_INPUT'
  );
  const prodLines = lines.filter((l) => l.lineCategory === 'PRODUCTION_OUTPUT');

  let requestedQty = 0;
  let receivedQty = 0;
  let issuedQty = 0;
  let extraRequestedQty = 0;
  let sweepingLossQty = 0;
  let processLossQty = 0;
  let sampleQty = 0;
  let damagedQty = 0;
  let returnedToWarehouseQty = 0;
  let materialCostCents = 0;
  let plannedFromLines = 0;

  for (const l of relevant) {
    if (l.plannedQty > 0) plannedFromLines += l.plannedQty;
    switch (l.stage) {
      case 'REQUESTED':
        requestedQty += l.qty;
        break;
      case 'RECEIVED':
        receivedQty += l.qty;
        break;
      case 'ISSUED':
        issuedQty += l.qty;
        materialCostCents += Math.round(l.qty * l.unitCostCents);
        break;
      case 'EXTRA_REQUEST':
        extraRequestedQty += l.qty;
        materialCostCents += Math.round(l.qty * l.unitCostCents);
        break;
      case 'WASTAGE_LOG':
        sweepingLossQty += l.sweepingLossQty;
        processLossQty += l.processLossQty;
        sampleQty += l.sampleQty;
        damagedQty += l.damagedQty;
        if (l.returnQty > 0) returnedToWarehouseQty += l.returnQty;
        break;
      case 'RETURN_TO_WAREHOUSE':
        returnedToWarehouseQty += l.returnQty > 0 ? l.returnQty : l.qty;
        materialCostCents -= Math.round((l.returnQty > 0 ? l.returnQty : l.qty) * l.unitCostCents);
        break;
      default:
        break;
    }
  }

  materialCostCents = Math.max(0, materialCostCents);
  const totalWastageAndSamplesQty = sweepingLossQty + processLossQty + sampleQty + damagedQty;
  const totalGrossIssued = issuedQty + extraRequestedQty;
  const netConsumedQty = Math.max(0, totalGrossIssued - returnedToWarehouseQty);

  // Base planned quantity: use job.plannedQty (Ship Qty) if > 0, else received/requested/plannedFromLines
  const baseQty =
    job.plannedQty > 0
      ? job.plannedQty
      : plannedFromLines > 0
        ? plannedFromLines
        : receivedQty > 0
          ? receivedQty
          : requestedQty;

  const allowancePercent = Math.max(0, job.allowancePercent || 0);
  const allowedMaxQty = baseQty * (1 + allowancePercent / 100);
  const extraUsedQty = netConsumedQty - baseQty;
  const extraUsedPercent =
    baseQty > 0 ? Math.round(((netConsumedQty - baseQty) / baseQty) * 10000) / 100 : 0;

  let statusColor: 'GREEN' | 'RED' | 'NEUTRAL' = 'NEUTRAL';
  let indicatorLabel: 'WITHIN_ALLOWANCE' | 'SAVINGS' | 'EXCESS_USAGE' | 'NO_USAGE' = 'NO_USAGE';

  if (totalGrossIssued > 0 || totalWastageAndSamplesQty > 0) {
    if (extraRequestedQty > 0 && netConsumedQty > allowedMaxQty + 0.0001) {
      statusColor = 'RED';
      indicatorLabel = 'EXCESS_USAGE';
    } else if (baseQty > 0 && netConsumedQty > allowedMaxQty + 0.0001) {
      statusColor = 'RED';
      indicatorLabel = 'EXCESS_USAGE';
    } else if (baseQty > 0 && netConsumedQty < baseQty - 0.0001) {
      statusColor = 'GREEN';
      indicatorLabel = 'SAVINGS';
    } else {
      statusColor = 'GREEN';
      indicatorLabel = 'WITHIN_ALLOWANCE';
    }
  }

  const producedQty = prodLines.reduce((s, l) => s + l.qty, 0);
  const rejectedOutputQty = prodLines.reduce((s, l) => s + l.rejectedQty + l.damagedQty, 0);
  const efficiencyPercent =
    job.plannedQty > 0 && producedQty > 0
      ? Math.round((producedQty / job.plannedQty) * 1000) / 10
      : 0;

  const totalCostCents =
    materialCostCents +
    Math.max(0, job.labourCostCents || 0) +
    Math.max(0, job.packagingCostCents || 0) +
    Math.max(0, job.machineCostCents || 0) +
    Math.max(0, job.electricityCostCents || 0) +
    Math.max(0, job.otherCostCents || 0);

  const unitBasis = producedQty > 0 ? producedQty : job.plannedQty > 0 ? job.plannedQty : 0;
  const costPerUnitCents = unitBasis > 0 ? Math.round(totalCostCents / unitBasis) : 0;
  const profitOrLossCents =
    job.orderRevenueCents > 0 && totalCostCents > 0 ? job.orderRevenueCents - totalCostCents : null;

  return {
    baseQty,
    allowancePercent,
    allowedMaxQty,
    requestedQty,
    receivedQty,
    issuedQty,
    extraRequestedQty,
    sweepingLossQty,
    processLossQty,
    sampleQty,
    damagedQty,
    totalWastageAndSamplesQty,
    returnedToWarehouseQty,
    netConsumedQty,
    extraUsedQty,
    extraUsedPercent,
    statusColor,
    indicatorLabel,
    materialCostCents,
    totalCostCents,
    producedQty,
    rejectedOutputQty,
    efficiencyPercent,
    costPerUnitCents,
    profitOrLossCents,
  };
}

export function todayIsoDate(): string {
  const d = new Date();
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

// ==================== BOM (BILL OF MATERIALS) ENGINE ====================

export interface ErpBomMaterialLine {
  materialName: string;
  qtyPerUnit: number;
  unit: string;
  expectedWastagePct: number;
}

export interface ErpBomConfig {
  productName: string;
  outputUnit: string;
  instructions: string;
  materials: ErpBomMaterialLine[];
}

export function parseBomConfig(rec: ErpSetupRecordDoc): ErpBomConfig {
  try {
    const raw = JSON.parse(rec.detailsJson || '{}');
    const materials: ErpBomMaterialLine[] = Array.isArray(raw.materials)
      ? raw.materials
          .filter((m: Record<string, unknown>) => m && typeof m.materialName === 'string' && String(m.materialName).trim())
          .map((m: Record<string, unknown>) => ({
            materialName: String(m.materialName).trim(),
            qtyPerUnit: Number(m.qtyPerUnit) || 0,
            unit: String(m.unit || 'kg'),
            expectedWastagePct: Number(m.expectedWastagePct) || 0,
          }))
      : [];
    return {
      productName: rec.name,
      outputUnit: String(raw.outputUnit || 'pcs'),
      instructions: String(raw.instructions || ''),
      materials,
    };
  } catch {
    return { productName: rec.name, outputUnit: 'pcs', instructions: '', materials: [] };
  }
}

export interface BomComparisonRow {
  materialName: string;
  unit: string;
  standardQty: number;
  expectedWithWastage: number;
  actualUsedQty: number;
  varianceQty: number;
  variancePct: number;
  indicator: 'GREEN' | 'YELLOW' | 'RED';
}

export function computeBomComparison(
  bom: ErpBomConfig,
  orderQty: number,
  jobLines: ErpJobLineDoc[]
): BomComparisonRow[] {
  return bom.materials.map((m) => {
    const standardQty = Math.round(m.qtyPerUnit * orderQty * 1000) / 1000;
    const expectedWithWastage = Math.round(standardQty * (1 + m.expectedWastagePct / 100) * 1000) / 1000;
    const matched = jobLines.filter(
      (l) =>
        (l.lineCategory === 'MATERIAL' || l.lineCategory === 'BATCH_INPUT') &&
        l.itemName.trim().toLowerCase() === m.materialName.trim().toLowerCase()
    );
    const issued = matched
      .filter((l) => l.stage === 'ISSUED' || l.stage === 'EXTRA_REQUEST')
      .reduce((s, l) => s + l.qty, 0);
    const returned = matched
      .filter((l) => l.stage === 'RETURN_TO_WAREHOUSE')
      .reduce((s, l) => s + (l.returnQty > 0 ? l.returnQty : l.qty), 0);
    const actualUsedQty = Math.max(0, Math.round((issued - returned) * 1000) / 1000);
    const varianceQty = Math.round((actualUsedQty - standardQty) * 1000) / 1000;
    const variancePct = standardQty > 0 ? Math.round((varianceQty / standardQty) * 1000) / 10 : 0;
    const indicator: 'GREEN' | 'YELLOW' | 'RED' =
      actualUsedQty > expectedWithWastage + 0.0001
        ? 'RED'
        : actualUsedQty > standardQty + 0.0001
          ? 'YELLOW'
          : 'GREEN';
    return {
      materialName: m.materialName,
      unit: m.unit,
      standardQty,
      expectedWithWastage,
      actualUsedQty,
      varianceQty,
      variancePct,
      indicator,
    };
  });
}

// ==================== ORDER CLOSING VERIFICATION CHECKLIST ====================

export interface OrderCloseCheckItem {
  key: string;
  label: string;
  passed: boolean;
  detail: string;
  required: boolean;
}

export function computeOrderCloseChecklist(
  job: ErpJobOrderDoc,
  lines: ErpJobLineDoc[],
  summary: ErpVarianceSummary
): OrderCloseCheckItem[] {
  const qcLines = lines.filter((l) => l.lineCategory === 'QUALITY_CHECK');
  const qcPassed = qcLines.some((l) => l.checkedOk || l.approvalStatus === 'APPROVED');
  const qcFailed = qcLines.some((l) => l.approvalStatus === 'REJECTED');
  const pendingApprovals = lines.filter((l) => l.approvalStatus === 'PENDING').length;

  return [
    {
      key: 'materials',
      label: 'Material consumption recorded',
      passed: summary.issuedQty + summary.extraRequestedQty > 0,
      detail:
        summary.issuedQty + summary.extraRequestedQty > 0
          ? `Net used: ${summary.netConsumedQty} ${job.unit}`
          : 'No materials issued yet',
      required: true,
    },
    {
      key: 'approvals',
      label: 'All pending approvals resolved',
      passed: pendingApprovals === 0,
      detail: pendingApprovals === 0 ? 'Zero pending requests' : `${pendingApprovals} pending request(s)`,
      required: true,
    },
    {
      key: 'production',
      label: 'Production output recorded',
      passed: summary.producedQty > 0 || job.status === 'COMPLETED' || job.status === 'DELIVERED',
      detail:
        summary.producedQty > 0
          ? `Produced: ${summary.producedQty} / ${job.plannedQty} ${job.unit}`
          : 'Log finished production output',
      required: false,
    },
    {
      key: 'returns',
      label: 'Remaining materials & returns reviewed',
      passed: summary.returnedToWarehouseQty > 0 || summary.statusColor !== 'RED',
      detail:
        summary.returnedToWarehouseQty > 0
          ? `Returned: ${summary.returnedToWarehouseQty} ${job.unit}`
          : summary.statusColor === 'RED'
            ? `Over allowance (+${summary.extraUsedPercent}%) — verify leftover return or reason`
            : 'Within expected allowance',
      required: false,
    },
    {
      key: 'quality',
      label: 'Quality control inspection passed',
      passed: qcPassed && !qcFailed,
      detail: qcPassed
        ? `${qcLines.length} inspection(s) recorded`
        : qcFailed
          ? 'Failed QC inspection requires rework'
          : 'No QC check recorded yet',
      required: false,
    },
    {
      key: 'costing',
      label: 'Final costing reviewed',
      passed: summary.totalCostCents > 0,
      detail: summary.totalCostCents > 0 ? 'Production costs calculated' : 'Enter material or labour costs',
      required: false,
    },
  ];
}

export const ERP_PURCHASE_PIPELINE: { stage: ErpJobLineStage; label: string }[] = [
  { stage: 'PO_REQUEST', label: '1. Purchase Request' },
  { stage: 'PO_APPROVED', label: '2. Approved' },
  { stage: 'PO_ORDER', label: '3. Purchase Order' },
  { stage: 'PO_RECEIVED', label: '4. Goods Received' },
  { stage: 'PO_INSPECTED', label: '5. Inspected' },
  { stage: 'PO_INVOICED', label: '6. Supplier Invoice' },
];

export const ERP_ROLE_PERMISSION_PRESETS = [
  { id: 'owner', name: 'Owner', scope: 'Full access to all modules, approvals, costing, reports & settings' },
  { id: 'admin', name: 'Administrator', scope: 'System configuration, users, roles, workflows & audit logs' },
  { id: 'manager', name: 'Manager', scope: 'Order approvals, production planning, reports & order closing' },
  { id: 'production_manager', name: 'Production Manager', scope: 'Production orders, BOM, lines/machines, output & wastage' },
  { id: 'warehouse_officer', name: 'Warehouse Officer', scope: 'Warehouses, stock transfers, receiving & stock balances' },
  { id: 'storekeeper', name: 'Storekeeper', scope: 'Material issuing, returns, adjustments & low-stock monitoring' },
  { id: 'quality_controller', name: 'Quality Controller', scope: 'Incoming, in-process & finished goods inspections, rework & pass/fail' },
  { id: 'accountant', name: 'Accountant', scope: 'Production costing, overheads, supplier invoices & financial reports' },
  { id: 'employee', name: 'Employee', scope: 'Daily production entries, material requests & assigned tasks' },
] as const;

