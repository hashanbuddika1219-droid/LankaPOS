export type ErpSetupKind =
  | 'DEPARTMENT'
  | 'WAREHOUSE'
  | 'PRODUCTION_AREA'
  | 'STORAGE_LOCATION'
  | 'ROLE'
  | 'EMPLOYEE'
  | 'CUSTOM_FIELD'
  | 'SUPPLIER';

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
export type ErpJobStatus = 'OPEN' | 'REQUESTED' | 'RECEIVED' | 'IN_PRODUCTION' | 'COMPLETED' | 'PCN_CLOSED';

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
  | 'PO_ORDER';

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
