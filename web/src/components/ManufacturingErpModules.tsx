import React, { useMemo, useState } from 'react';
import {
  Plus,
  CheckCircle2,
  AlertTriangle,
  Download,
  Printer,
  Trash2,
  ArrowRightLeft,
  Lock,
  Check,
  X,
  ClipboardList,
  Boxes,
  ShieldCheck,
  Truck,
  Calculator,
  Settings,
  Users,
  BarChart3,
  PackageCheck,
} from 'lucide-react';
import type { ShopDoc } from '../types';
import type { ErpModuleKey, ErpSettingsDoc } from '../erpTypes';
import type { ErpActor } from '../erpService';
import {
  computeJobVarianceSummary,
  ERP_CUSTOM_FIELD_TARGETS,
  ERP_CUSTOM_FIELD_TYPES,
  ERP_INVENTORY_TYPES,
  todayIsoDate,
  type ErpInventoryItemDoc,
  type ErpJobLineCategory,
  type ErpJobLineDoc,
  type ErpJobLineStage,
  type ErpJobOrderDoc,
  type ErpJobPriority,
  type ErpJobStatus,
  type ErpSetupKind,
  type ErpSetupRecordDoc,
  type ErpStockTxnDoc,
  type ErpStockTxnType,
} from '../erpOpsTypes';
import {
  deleteErpJobLine,
  deleteErpSetupRecord,
  recordAtomicStockTxn,
  recordErpJobLine,
  saveErpInventoryItem,
  saveErpJobOrder,
  saveErpSettings,
  saveErpSetupRecord,
  updateErpJobLineApproval,
} from '../erpOpsService';
import { formatMoney, formatPlain, formatQty, toCents } from '../utils';
import { downloadEnterpriseXlsx } from '../erpExcelExport';
import {
  computeOrderCloseChecklist,
  ERP_ORDER_STATUS_LIST,
  formatOrderStatusLabel,
  isOrderClosedStatus,
} from '../erpOpsTypes';
import { ErpReportsCenter } from './ErpReportsCenter';
import {
  ErpCustomersView,
  ErpEmployeesAndRolesView,
  ErpProductionAndBomView,
  ErpPurchasingPipelineView,
  OrderClosingChecklistModal,
} from './ErpEnterpriseViews';

export interface ErpModuleViewProps {
  uid: string;
  shop: ShopDoc;
  moduleKey: ErpModuleKey | 'customers';
  settings: ErpSettingsDoc | null;
  setupRecords: ErpSetupRecordDoc[];
  items: ErpInventoryItemDoc[];
  stockTxns: ErpStockTxnDoc[];
  jobOrders: ErpJobOrderDoc[];
  jobLines: ErpJobLineDoc[];
  actor: ErpActor;
  onNotify: (msg: string) => void;
}

const ROLE_PERMISSIONS = [
  'view',
  'create',
  'edit',
  'delete',
  'approve',
  'reject',
  'export',
  'manageSettings',
] as const;

function escapeXmlCell(val: unknown): string {
  return String(val ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function downloadMultiSheetExcelFile(
  filename: string,
  sheets: { name: string; headers: string[]; rows: (string | number)[][]; numericCols?: number[] }[]
) {
  const worksheetsXml = sheets
    .map((s) => {
      const safeSheet = s.name.replace(/[\\/?*\[\]:]/g, ' ').slice(0, 31) || 'Sheet';
      const headerRow =
        '<Row>' +
        s.headers
          .map((h) => `<Cell ss:StyleID="hdr"><Data ss:Type="String">${escapeXmlCell(h)}</Data></Cell>`)
          .join('') +
        '</Row>';
      const bodyRows = s.rows
        .map(
          (r) =>
            '<Row>' +
            r
              .map((cell, idx) => {
                const isNum = s.numericCols?.includes(idx) && cell !== '' && !Number.isNaN(Number(cell));
                return `<Cell><Data ss:Type="${isNum ? 'Number' : 'String'}">${escapeXmlCell(cell)}</Data></Cell>`;
              })
              .join('') +
            '</Row>'
        )
        .join('');
      return `<Worksheet ss:Name="${escapeXmlCell(safeSheet)}"><Table>${headerRow}${bodyRows}</Table></Worksheet>`;
    })
    .join('');

  const xml = `<?xml version="1.0" encoding="UTF-8"?>
<?mso-application progid="Excel.Sheet"?>
<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet"
 xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">
 <Styles>
  <Style ss:ID="hdr"><Font ss:Bold="1" ss:Color="#FFFFFF"/><Interior ss:Color="#0F172A" ss:Pattern="Solid"/></Style>
 </Styles>
 ${worksheetsXml}
</Workbook>`;
  const blob = new Blob([xml], { type: 'application/vnd.ms-excel;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

function downloadCsvFile(filename: string, headers: string[], rows: (string | number)[][]) {
  const esc = (v: string | number) => {
    const s = String(v ?? '');
    return /[",\n]/.test(s) ? `"${s.replace(/"/g, '""')}"` : s;
  };
  const csv = [headers.map(esc).join(','), ...rows.map((r) => r.map(esc).join(','))].join('\n');
  const blob = new Blob([`\uFEFF${csv}`], { type: 'text/csv;charset=utf-8;' });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
}

const STANDARD_MEASUREMENT_UNITS = [
  'pcs',
  'kg',
  'g',
  'mg',
  'ton',
  'L',
  'ml',
  'm',
  'cm',
  'mm',
  'ft',
  'box',
  'carton',
  'pack',
  'bag',
  'roll',
  'sheet',
  'bundle',
  'bottle',
  'jar',
  'drum',
  'tray',
  'set',
  'pair',
  'dozen',
  'pallet',
  'unit',
] as const;

const UnitSelect: React.FC<{
  value: string;
  onChange: (next: string) => void;
  companyUnits?: string[] | null;
}> = ({ value, onChange, companyUnits }) => {
  const options = useMemo(() => {
    const merged: string[] = [];
    const seen = new Set<string>();
    const add = (raw: string) => {
      const clean = raw.trim();
      if (!clean) return;
      const key = clean.toLowerCase();
      if (!seen.has(key)) {
        seen.add(key);
        merged.push(clean);
      }
    };
    (companyUnits || []).forEach(add);
    STANDARD_MEASUREMENT_UNITS.forEach(add);
    if (value && !seen.has(value.trim().toLowerCase())) {
      add(value);
    }
    return merged;
  }, [companyUnits, value]);

  const [customMode, setCustomMode] = useState(false);

  if (customMode) {
    return (
      <div className="row" style={{ gap: 4 }}>
        <input
          className="input"
          autoFocus
          placeholder="Custom unit..."
          value={value}
          onChange={(e) => onChange(e.target.value)}
        />
        <button
          type="button"
          className="btn btn-outline btn-sm"
          title="Back to unit list"
          onClick={() => setCustomMode(false)}
        >
          ✓
        </button>
      </div>
    );
  }

  return (
    <select
      className="input"
      value={value}
      onChange={(e) => {
        if (e.target.value === '__CUSTOM__') {
          setCustomMode(true);
        } else {
          onChange(e.target.value);
        }
      }}
    >
      {options.map((u) => (
        <option key={u} value={u}>
          {u}
        </option>
      ))}
      <option value="__CUSTOM__">+ Custom unit...</option>
    </select>
  );
};

export const ManufacturingErpModuleRenderer: React.FC<ErpModuleViewProps> = (props) => {
  const { moduleKey } = props;
  if (
    moduleKey === 'job_orders' ||
    moduleKey === 'material_requests' ||
    moduleKey === 'material_receiving' ||
    moduleKey === 'material_issuing' ||
    moduleKey === 'material_returns' ||
    moduleKey === 'wastage'
  ) {
    return <JobOrdersAndWorkflowModule {...props} />;
  }
  if (moduleKey === 'production') {
    return <ErpProductionAndBomView {...props} />;
  }
  if (
    moduleKey === 'inventory' ||
    moduleKey === 'warehouses' ||
    moduleKey === 'materials' ||
    moduleKey === 'products'
  ) {
    return <InventoryAndWarehouseModule {...props} />;
  }
  if (moduleKey === 'quality_control') {
    return <QualityControlModule {...props} />;
  }
  if (moduleKey === 'purchases') {
    return <ErpPurchasingPipelineView {...props} />;
  }
  if (moduleKey === 'suppliers') {
    return <SuppliersAndPurchasingModule {...props} />;
  }
  if (moduleKey === 'customers') {
    return <ErpCustomersView {...props} />;
  }
  if (moduleKey === 'employees') {
    return <ErpEmployeesAndRolesView {...props} />;
  }
  if (moduleKey === 'costing') {
    return <CostingModule {...props} />;
  }
  if (moduleKey === 'settings') {
    return <CompanySetupAndCustomFieldsModule {...props} />;
  }
  if (moduleKey === 'reports') {
    return <ErpReportsCenter {...props} />;
  }
  return null;
};

// ============================================================================
// 1. JOB ORDERS, MATERIAL/BATCH LIFECYCLE, WASTAGE, GREEN/RED VARIANCE & PCN CLOSE
// ============================================================================

const JobOrdersAndWorkflowModule: React.FC<ErpModuleViewProps> = ({
  uid,
  shop,
  moduleKey,
  settings,
  setupRecords,
  items,
  jobOrders,
  jobLines,
  actor,
  onNotify,
}) => {
  const cur = settings?.currency || shop.currency || 'LKR';
  const warehouses = useMemo(() => setupRecords.filter((r) => r.kind === 'WAREHOUSE' && r.isActive), [setupRecords]);
  const departments = useMemo(() => setupRecords.filter((r) => r.kind === 'DEPARTMENT' && r.isActive), [setupRecords]);
  const prodAreas = useMemo(() => setupRecords.filter((r) => r.kind === 'PRODUCTION_AREA' && r.isActive), [setupRecords]);
  const orderTypes = useMemo(() => {
    const base = settings?.orderTypes?.length ? settings.orderTypes : ['Company Order', 'Contract Packing', 'Customer Order', 'Internal Order'];
    return Array.from(new Set([...base, 'Company Order', 'Contract Packing']));
  }, [settings]);

  const [selectedJobId, setSelectedJobId] = useState<string | null>(null);
  const [statusFilter, setStatusFilter] = useState<string>('ALL');
  const [showCreateJob, setShowCreateJob] = useState(false);

  // Create Job Form
  const [jobNumber, setJobNumber] = useState('');
  const [orderType, setOrderType] = useState(orderTypes[0] || 'Company Order');
  const [customerOrRef, setCustomerOrRef] = useState('');
  const [departmentName, setDepartmentName] = useState('');
  const [productionAreaName, setProductionAreaName] = useState('');
  const [supervisorName, setSupervisorName] = useState('');
  const [batchOrBlendNo, setBatchOrBlendNo] = useState('');
  const [batchOrBlendName, setBatchOrBlendName] = useState('');
  const [plannedQty, setPlannedQty] = useState('');
  const [unit, setUnit] = useState(settings?.measurementUnits?.[0] || 'pcs');
  const [allowancePercent, setAllowancePercent] = useState('2');
  const [priority, setPriority] = useState<ErpJobPriority>('NORMAL');
  const [startDate, setStartDate] = useState(todayIsoDate());
  const [expectedDate, setExpectedDate] = useState('');
  const [description, setDescription] = useState('');
  const [savingJob, setSavingJob] = useState(false);

  // Active Job Action Drawer
  const defaultStage: ErpJobLineStage =
    moduleKey === 'material_receiving'
      ? 'RECEIVED'
      : moduleKey === 'material_issuing'
        ? 'ISSUED'
        : moduleKey === 'material_returns'
          ? 'RETURN_TO_WAREHOUSE'
          : moduleKey === 'wastage'
            ? 'WASTAGE_LOG'
            : moduleKey === 'production'
              ? 'PRODUCTION_RUN'
              : 'REQUESTED';

  const [lineStage, setLineStage] = useState<ErpJobLineStage>(defaultStage);
  const [lineCat, setLineCat] = useState<ErpJobLineCategory>(
    moduleKey === 'production' ? 'PRODUCTION_OUTPUT' : 'MATERIAL'
  );
  const [lineItemId, setLineItemId] = useState('');
  const [lineItemName, setLineItemName] = useState('');
  const [lineBatchRef, setLineBatchRef] = useState('');
  const [lineWarehouseId, setLineWarehouseId] = useState('');
  const [lineWarehouseName, setLineWarehouseName] = useState('');
  const [lineUnit, setLineUnit] = useState('pcs');
  const [lineDate, setLineDate] = useState(todayIsoDate());
  const [lineQty, setLineQty] = useState('');
  const [lineAllowance, setLineAllowance] = useState('2');
  const [lineSweeping, setLineSweeping] = useState('');
  const [lineProcessLoss, setLineProcessLoss] = useState('');
  const [lineSample, setLineSample] = useState('');
  const [lineDamaged, setLineDamaged] = useState('');
  const [lineReturn, setLineReturn] = useState('');
  const [lineRejected, setLineRejected] = useState('');
  const [lineUnitCost, setLineUnitCost] = useState('');
  const [lineCheckedOk, setLineCheckedOk] = useState(true);
  const [lineSyncStock, setLineSyncStock] = useState(true);
  const [lineRemarks, setLineRemarks] = useState('');
  const [showLineMore, setShowLineMore] = useState(false);
  const [savingLine, setSavingLine] = useState(false);

  // Costing edit fields on selected job
  const [editRevenue, setEditRevenue] = useState('');
  const [editLabour, setEditLabour] = useState('');
  const [editPackaging, setEditPackaging] = useState('');
  const [editMachine, setEditMachine] = useState('');
  const [editElec, setEditElec] = useState('');
  const [editOtherCost, setEditOtherCost] = useState('');
  const [showCostForm, setShowCostForm] = useState(false);
  const [showCloseChecklist, setShowCloseChecklist] = useState(false);

  const selectedJob = useMemo(
    () => jobOrders.find((j) => j.id === selectedJobId) || null,
    [jobOrders, selectedJobId]
  );

  const selectedJobLines = useMemo(
    () => (selectedJob ? jobLines.filter((l) => l.jobOrderId === selectedJob.id) : []),
    [jobLines, selectedJob]
  );

  const overallSummary = useMemo(
    () => (selectedJob ? computeJobVarianceSummary(selectedJob, selectedJobLines) : null),
    [selectedJob, selectedJobLines]
  );
  const materialSummary = useMemo(
    () => (selectedJob ? computeJobVarianceSummary(selectedJob, selectedJobLines, 'MATERIAL') : null),
    [selectedJob, selectedJobLines]
  );
  const batchSummary = useMemo(
    () => (selectedJob ? computeJobVarianceSummary(selectedJob, selectedJobLines, 'BATCH_INPUT') : null),
    [selectedJob, selectedJobLines]
  );

  const filteredJobs = useMemo(
    () => jobOrders.filter((j) => statusFilter === 'ALL' || j.status === statusFilter),
    [jobOrders, statusFilter]
  );

  const handleCreateJob = async (e: React.FormEvent) => {
    e.preventDefault();
    const autoNo = `JOB-${String(jobOrders.length + 1001)}`;
    const finalNo = jobNumber.trim() || autoNo;
    setSavingJob(true);
    try {
      const created = await saveErpJobOrder(
        uid,
        shop.id,
        null,
        {
          jobNumber: finalNo,
          orderType,
          customerOrRef,
          departmentName,
          productionAreaName,
          supervisorName,
          batchOrBlendNo,
          batchOrBlendName,
          description,
          plannedQty: parseFloat(plannedQty) || 0,
          unit,
          allowancePercent: parseFloat(allowancePercent) || 0,
          priority,
          startDate: startDate || todayIsoDate(),
          expectedDate,
          status: 'OPEN',
        },
        actor
      );
      setSelectedJobId(created.id);
      setShowCreateJob(false);
      setJobNumber('');
      setBatchOrBlendNo('');
      setBatchOrBlendName('');
      setPlannedQty('');
      setDescription('');
      onNotify(`Created Job Order ${created.jobNumber}`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to create job order');
    } finally {
      setSavingJob(false);
    }
  };

  const handleAddJobLine = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedJob) return;
    const pickedItem = items.find((i) => i.id === lineItemId);
    const resolvedName = lineItemName.trim() || pickedItem?.name || (lineCat === 'BATCH_INPUT' ? selectedJob.batchOrBlendName || selectedJob.batchOrBlendNo : '');
    if (!resolvedName) {
      onNotify('Select or type a material / item name.');
      return;
    }
    if (!lineDate.trim()) {
      onNotify('Date is required for every material & production step.');
      return;
    }
    setSavingLine(true);
    try {
      const pickedWh = warehouses.find((w) => w.id === lineWarehouseId);
      await recordErpJobLine(
        uid,
        shop.id,
        {
          jobOrderId: selectedJob.id,
          jobNumber: selectedJob.jobNumber,
          lineCategory: lineStage === 'PRODUCTION_RUN' ? 'PRODUCTION_OUTPUT' : lineCat,
          stage: lineStage,
          itemId: pickedItem?.id || '',
          itemName: resolvedName,
          batchRef: lineBatchRef.trim() || selectedJob.batchOrBlendNo || pickedItem?.batchNumber || '',
          warehouseId: pickedWh?.id || pickedItem?.warehouseId || '',
          warehouseName: lineWarehouseName.trim() || pickedWh?.name || pickedItem?.warehouseName || '',
          unit: lineUnit || pickedItem?.unit || selectedJob.unit || 'pcs',
          eventDate: lineDate,
          plannedQty: selectedJob.plannedQty,
          qty: parseFloat(lineQty) || 0,
          allowancePercent: parseFloat(lineAllowance) || selectedJob.allowancePercent,
          sweepingLossQty: parseFloat(lineSweeping) || 0,
          processLossQty: parseFloat(lineProcessLoss) || 0,
          sampleQty: parseFloat(lineSample) || 0,
          damagedQty: parseFloat(lineDamaged) || 0,
          returnQty: parseFloat(lineReturn) || 0,
          rejectedQty: parseFloat(lineRejected) || 0,
          unitCostCents: lineUnitCost.trim() ? toCents(lineUnitCost) : (pickedItem?.unitCostCents || 0),
          checkedOk: lineCheckedOk,
          approvalStatus: lineStage === 'REQUESTED' || lineStage === 'EXTRA_REQUEST' ? 'PENDING' : 'APPROVED',
          remarks: lineRemarks,
          syncWarehouseStock: Boolean(lineSyncStock && pickedItem),
          allowNegativeStock: Boolean(settings?.allowNegativeStock),
        },
        actor
      );

      // Auto-advance job status cleanly when appropriate
      const nextStatus: ErpJobStatus | null =
        selectedJob.status === 'OPEN' && lineStage === 'REQUESTED'
          ? 'REQUESTED'
          : (selectedJob.status === 'OPEN' || selectedJob.status === 'REQUESTED') && lineStage === 'RECEIVED'
            ? 'RECEIVED'
            : selectedJob.status !== 'COMPLETED' && selectedJob.status !== 'PCN_CLOSED' && (lineStage === 'ISSUED' || lineStage === 'PRODUCTION_RUN')
              ? 'IN_PRODUCTION'
              : null;
      if (nextStatus) {
        await saveErpJobOrder(uid, shop.id, selectedJob, { jobNumber: selectedJob.jobNumber, status: nextStatus }, actor);
      }

      setLineQty('');
      setLineSweeping('');
      setLineProcessLoss('');
      setLineSample('');
      setLineDamaged('');
      setLineReturn('');
      setLineRejected('');
      setLineRemarks('');
      onNotify(`Recorded ${lineStage.replace(/_/g, ' ')} for ${selectedJob.jobNumber}`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to record movement');
    } finally {
      setSavingLine(false);
    }
  };

  const handleSetJobStatus = async (job: ErpJobOrderDoc, nextStatus: ErpJobStatus) => {
    try {
      await saveErpJobOrder(
        uid,
        shop.id,
        job,
        {
          jobNumber: job.jobNumber,
          status: nextStatus,
          completedDate: nextStatus === 'COMPLETED' || nextStatus === 'PCN_CLOSED' ? todayIsoDate() : job.completedDate,
        },
        actor
      );
      onNotify(`Job ${job.jobNumber} → ${nextStatus.replace(/_/g, ' ')}`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Unable to update status');
    }
  };

  const handleSaveJobCosts = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!selectedJob) return;
    try {
      await saveErpJobOrder(
        uid,
        shop.id,
        selectedJob,
        {
          jobNumber: selectedJob.jobNumber,
          orderRevenueCents: toCents(editRevenue),
          labourCostCents: toCents(editLabour),
          packagingCostCents: toCents(editPackaging),
          machineCostCents: toCents(editMachine),
          electricityCostCents: toCents(editElec),
          otherCostCents: toCents(editOtherCost),
        },
        actor
      );
      setShowCostForm(false);
      onNotify(`Updated cost sheet for ${selectedJob.jobNumber}`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to save costs');
    }
  };

  if (selectedJob && overallSummary) {
    const isClosed = isOrderClosedStatus(selectedJob.status);
    const badgeStyle =
      overallSummary.statusColor === 'RED'
        ? { background: '#fef2f2', color: '#dc2626', border: '1px solid #fecaca' }
        : overallSummary.statusColor === 'GREEN'
          ? { background: '#ecfdf5', color: '#047857', border: '1px solid #a7f3d0' }
          : { background: 'var(--bg-soft)', color: 'var(--text-muted)', border: '1px solid var(--border)' };

    return (
      <div className="col" style={{ gap: 14 }}>
        {/* Job Header + PCN Close Bar */}
        <div className="card row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
          <div>
            <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
              <button type="button" className="btn btn-outline btn-sm" onClick={() => setSelectedJobId(null)}>
                ← All Job Orders
              </button>
              <h3 style={{ margin: 0, fontSize: 18, fontWeight: 900 }}>Job #{selectedJob.jobNumber}</h3>
              <span className="badge badge-blue">{selectedJob.orderType}</span>
              <span
                className="badge"
                style={
                  isClosed
                    ? { background: '#0f172a', color: '#fff' }
                    : selectedJob.status === 'COMPLETED'
                      ? { background: '#ecfdf5', color: '#047857' }
                      : { background: '#eff6ff', color: '#1d4ed8' }
                }
              >
                {selectedJob.status.replace(/_/g, ' ')}
              </span>
            </div>
            <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 4 }}>
              Ship / Planned: <strong>{formatQty(selectedJob.plannedQty)} {selectedJob.unit}</strong> • Allowance: <strong>{selectedJob.allowancePercent}%</strong>
              {selectedJob.batchOrBlendNo && ` • Batch/Blend: ${selectedJob.batchOrBlendNo}${selectedJob.batchOrBlendName ? ` (${selectedJob.batchOrBlendName})` : ''}`}
              {selectedJob.productionAreaName && ` • Unit: ${selectedJob.productionAreaName}`}
              {selectedJob.startDate && ` • Start: ${selectedJob.startDate}`}
            </div>
          </div>
          <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
            <button
              type="button"
              className="btn btn-primary btn-sm"
              style={{ background: '#059669', borderColor: '#059669' }}
              onClick={() => {
                downloadEnterpriseXlsx(`BILLQIVA_Order_${selectedJob.jobNumber}_${todayIsoDate()}.xlsx`, [
                  {
                    name: 'Job Summary',
                    headers: ['Field', 'Value'],
                    rows: [
                      ['Company', shop.name],
                      ['Job No', selectedJob.jobNumber],
                      ['Order Type', selectedJob.orderType],
                      ['Status', selectedJob.status.replace(/_/g, ' ')],
                      ['Start Date', selectedJob.startDate || ''],
                      ['Planned Qty', `${formatQty(overallSummary.baseQty)} ${selectedJob.unit}`],
                      ['Allowance %', `${overallSummary.allowancePercent}%`],
                      ['Issued', `${formatQty(overallSummary.issuedQty + overallSummary.extraRequestedQty)} ${selectedJob.unit}`],
                      ['Returned', `${formatQty(overallSummary.returnedToWarehouseQty)} ${selectedJob.unit}`],
                      ['Loss & Samples', `${formatQty(overallSummary.totalWastageAndSamplesQty)} ${selectedJob.unit}`],
                      ['Net Consumed', `${formatQty(overallSummary.netConsumedQty)} ${selectedJob.unit}`],
                      ['Variance', `${overallSummary.statusColor} (${overallSummary.extraUsedPercent}%)`],
                      [`Total Cost (${cur})`, formatPlain(overallSummary.totalCostCents)],
                    ],
                  },
                  {
                    name: 'Dated Movements',
                    headers: ['Date', 'Step', 'Item', 'Qty', 'Return', 'Floor Loss', 'Process Loss', 'Samples', 'Damaged', 'Unit', 'Warehouse', 'Notes'],
                    rows: selectedJobLines.map((l) => [
                      l.eventDate, l.stage.replace(/_/g, ' '), l.itemName, l.qty, l.returnQty,
                      l.sweepingLossQty, l.processLossQty, l.sampleQty, l.damagedQty, l.unit, l.warehouseName, l.remarks,
                    ]),
                    numericColumns: [3, 4, 5, 6, 7, 8],
                  },
                ]);
                onNotify(`Downloaded Excel sheet for Job #${selectedJob.jobNumber}`);
              }}
            >
              <Download size={14} /> Excel Sheet
            </button>
            <button
              type="button"
              className="btn btn-outline btn-sm"
              onClick={() => {
                setEditRevenue(selectedJob.orderRevenueCents ? formatPlain(selectedJob.orderRevenueCents) : '');
                setEditLabour(selectedJob.labourCostCents ? formatPlain(selectedJob.labourCostCents) : '');
                setEditPackaging(selectedJob.packagingCostCents ? formatPlain(selectedJob.packagingCostCents) : '');
                setEditMachine(selectedJob.machineCostCents ? formatPlain(selectedJob.machineCostCents) : '');
                setEditElec(selectedJob.electricityCostCents ? formatPlain(selectedJob.electricityCostCents) : '');
                setEditOtherCost(selectedJob.otherCostCents ? formatPlain(selectedJob.otherCostCents) : '');
                setShowCostForm((v) => !v);
              }}
            >
              <Calculator size={14} /> Cost &amp; P&amp;L
            </button>
            {!isClosed && (
              <>
                <button
                  type="button"
                  className="btn btn-outline btn-sm"
                  onClick={() => handleSetJobStatus(selectedJob, 'COMPLETED')}
                >
                  <CheckCircle2 size={14} /> Mark Completed
                </button>
                <select
                  className="input"
                  style={{ width: 'auto', height: 34, fontSize: 12.5, padding: '0 8px' }}
                  value={selectedJob.status}
                  onChange={(e) => handleSetJobStatus(selectedJob, e.target.value as ErpJobStatus)}
                  title="Update Order Status"
                >
                  {ERP_ORDER_STATUS_LIST.filter((s) => s.key !== 'CLOSED').map((s) => (
                    <option key={s.key} value={s.key}>{s.label}</option>
                  ))}
                </select>
                <button
                  type="button"
                  className="btn btn-primary btn-sm"
                  style={{ background: '#0f172a', borderColor: '#0f172a' }}
                  onClick={() => setShowCloseChecklist(true)}
                >
                  <Lock size={14} /> Close Order
                </button>
              </>
            )}
          </div>
        </div>

        {/* Order-Wise GREEN / RED Variance & Wastage Summary */}
        <div className="card col" style={{ gap: 12, ...badgeStyle }}>
          <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
            <div className="row" style={{ gap: 8 }}>
              {overallSummary.statusColor === 'RED' ? (
                <AlertTriangle size={20} color="#dc2626" />
              ) : (
                <CheckCircle2 size={20} color={overallSummary.statusColor === 'GREEN' ? '#047857' : '#64748b'} />
              )}
              <div>
                <div style={{ fontWeight: 900, fontSize: 15 }}>
                  Order-Wise Summary:{' '}
                  {overallSummary.statusColor === 'RED'
                    ? `EXCESS USAGE (${overallSummary.extraUsedPercent > 0 ? `+${overallSummary.extraUsedPercent}%` : 'Above Tolerance'}) — RED`
                    : overallSummary.statusColor === 'GREEN'
                      ? `${overallSummary.indicatorLabel === 'SAVINGS' ? 'MATERIAL SAVINGS' : `WITHIN ${overallSummary.allowancePercent}% ALLOWANCE`} (${overallSummary.extraUsedPercent >= 0 ? `+${overallSummary.extraUsedPercent}%` : `${overallSummary.extraUsedPercent}%`}) — GREEN`
                      : 'Awaiting Material / Batch Issue Entries'}
                </div>
                <div style={{ fontSize: 12, opacity: 0.9 }}>
                  Allowed Max: {formatQty(overallSummary.allowedMaxQty)} {selectedJob.unit} ({formatQty(overallSummary.baseQty)} + {overallSummary.allowancePercent}%) • Net Consumed: {formatQty(overallSummary.netConsumedQty)} {selectedJob.unit} • Returned to Warehouse: {formatQty(overallSummary.returnedToWarehouseQty)} {selectedJob.unit}
                </div>
              </div>
            </div>
            {overallSummary.profitOrLossCents !== null && (
              <div style={{ textAlign: 'right' }}>
                <div style={{ fontSize: 11, fontWeight: 800 }}>FINANCIAL PROFIT / LOSS</div>
                <div
                  className="tnum"
                  style={{
                    fontSize: 18,
                    fontWeight: 900,
                    color: overallSummary.profitOrLossCents >= 0 ? '#047857' : '#dc2626',
                  }}
                >
                  {overallSummary.profitOrLossCents >= 0 ? '+' : '-'}
                  {formatMoney(Math.abs(overallSummary.profitOrLossCents), cur)}
                </div>
              </div>
            )}
          </div>

          <div
            style={{
              display: 'grid',
              gridTemplateColumns: 'repeat(auto-fit, minmax(135px, 1fr))',
              gap: 8,
            }}
          >
            {[
              { label: 'Requested', val: formatQty(overallSummary.requestedQty) },
              { label: 'Received', val: formatQty(overallSummary.receivedQty) },
              { label: 'Issued to Prod', val: formatQty(overallSummary.issuedQty) },
              { label: 'Extra Requested', val: formatQty(overallSummary.extraRequestedQty), warn: overallSummary.extraRequestedQty > 0 },
              { label: 'Floor / Sweeping', val: formatQty(overallSummary.sweepingLossQty) },
              { label: 'Process / Fluff', val: formatQty(overallSummary.processLossQty) },
              { label: 'Sample Qty', val: formatQty(overallSummary.sampleQty) },
              { label: 'Balance Returned', val: formatQty(overallSummary.returnedToWarehouseQty) },
              { label: 'Produced Output', val: `${formatQty(overallSummary.producedQty)} (${overallSummary.efficiencyPercent}%)` },
              { label: 'Total Cost', val: formatMoney(overallSummary.totalCostCents, cur) },
            ].map((k) => (
              <div
                key={k.label}
                style={{
                  background: 'var(--surface, #fff)',
                  color: 'var(--text, #0f172a)',
                  borderRadius: 9,
                  padding: '8px 10px',
                  border: k.warn ? '1px solid #fca5a5' : '1px solid rgba(15,23,42,0.08)',
                }}
              >
                <div style={{ fontSize: 10.5, fontWeight: 700, color: 'var(--text-subtle)' }}>{k.label}</div>
                <div className="tnum" style={{ fontSize: 14.5, fontWeight: 900, color: k.warn ? '#dc2626' : undefined }}>
                  {k.val}
                </div>
              </div>
            ))}
          </div>

          {/* Separate Material vs Batch/Blend Variance Pills */}
          <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
            {materialSummary && (
              <span
                className="badge"
                style={{
                  background: materialSummary.statusColor === 'RED' ? '#dc2626' : materialSummary.statusColor === 'GREEN' ? '#059669' : '#64748b',
                  color: '#fff',
                  fontWeight: 800,
                }}
              >
                Materials: Net {formatQty(materialSummary.netConsumedQty)} • Extra {materialSummary.extraUsedPercent}% ({materialSummary.statusColor})
              </span>
            )}
            {batchSummary && (batchSummary.issuedQty > 0 || batchSummary.requestedQty > 0 || batchSummary.totalWastageAndSamplesQty > 0) && (
              <span
                className="badge"
                style={{
                  background: batchSummary.statusColor === 'RED' ? '#dc2626' : batchSummary.statusColor === 'GREEN' ? '#059669' : '#64748b',
                  color: '#fff',
                  fontWeight: 800,
                }}
              >
                Batch / Blend Input: Net {formatQty(batchSummary.netConsumedQty)} • Loss/Samples {formatQty(batchSummary.totalWastageAndSamplesQty)} • Return {formatQty(batchSummary.returnedToWarehouseQty)} ({batchSummary.statusColor})
              </span>
            )}
          </div>
        </div>

        {/* Optional Costing & Revenue Editor */}
        {showCostForm && (
          <form className="card col" style={{ gap: 10 }} onSubmit={handleSaveJobCosts}>
            <div style={{ fontWeight: 800, fontSize: 14.5 }}>
              Order Costing &amp; Financial Profit/Loss ({cur}) — Material Cost Auto-Calculated: {formatMoney(overallSummary.materialCostCents, cur)}
            </div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))', gap: 8 }}>
              <div>
                <label className="label">Order Revenue ({cur})</label>
                <input className="input tnum" type="number" step="0.01" value={editRevenue} onChange={(e) => setEditRevenue(e.target.value)} placeholder="Optional" />
              </div>
              <div>
                <label className="label">Labour Cost</label>
                <input className="input tnum" type="number" step="0.01" value={editLabour} onChange={(e) => setEditLabour(e.target.value)} />
              </div>
              <div>
                <label className="label">Packaging Cost</label>
                <input className="input tnum" type="number" step="0.01" value={editPackaging} onChange={(e) => setEditPackaging(e.target.value)} />
              </div>
              <div>
                <label className="label">Machine Cost</label>
                <input className="input tnum" type="number" step="0.01" value={editMachine} onChange={(e) => setEditMachine(e.target.value)} />
              </div>
              <div>
                <label className="label">Electricity Cost</label>
                <input className="input tnum" type="number" step="0.01" value={editElec} onChange={(e) => setEditElec(e.target.value)} />
              </div>
              <div>
                <label className="label">Other Expenses</label>
                <input className="input tnum" type="number" step="0.01" value={editOtherCost} onChange={(e) => setEditOtherCost(e.target.value)} />
              </div>
            </div>
            <div className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>
              <button type="button" className="btn btn-outline btn-sm" onClick={() => setShowCostForm(false)}>Cancel</button>
              <button type="submit" className="btn btn-primary btn-sm">Save Costing</button>
            </div>
          </form>
        )}

        {/* Simplified Quick Entry Form */}
        {!isClosed && (
          <form className="card col" style={{ gap: 10 }} onSubmit={handleAddJobLine}>
            <div className="row-between" style={{ flexWrap: 'wrap', gap: 6 }}>
              <div style={{ fontWeight: 800, fontSize: 14.5 }}>Follow Steps in Order (1 → 5)</div>
              <span style={{ fontSize: 12, color: '#2563eb', fontWeight: 700 }}>
                {lineStage === 'REQUESTED' ? 'Step 1: Request materials from store (optional)'
                  : lineStage === 'RECEIVED' ? 'Step 1b: Confirm materials received & checked OK'
                  : lineStage === 'ISSUED' ? 'Step 2: Give raw materials / packaging to this job'
                  : lineStage === 'EXTRA_REQUEST' ? 'Step 3a: Request extra material beyond plan'
                  : lineStage === 'WASTAGE_LOG' ? 'Step 3b: Record floor loss, process loss, samples or damage'
                  : lineStage === 'RETURN_TO_WAREHOUSE' ? 'Step 4: Return leftover materials back to warehouse'
                  : 'Step 5: Record finished good & rejected output'}
              </span>
            </div>
            <div className="chip-bar">
              {(
                [
                  ['REQUESTED', '1. Request'],
                  ['RECEIVED', '1b. Receive OK'],
                  ['ISSUED', '2. Issue Material'],
                  ['EXTRA_REQUEST', '3a. Extra Need'],
                  ['WASTAGE_LOG', '3b. Log Loss'],
                  ['RETURN_TO_WAREHOUSE', '4. Return Stock'],
                  ['PRODUCTION_RUN', '5. Output'],
                ] as [ErpJobLineStage, string][]
              ).map(([st, lbl]) => (
                <button
                  key={st}
                  type="button"
                  className={`chip ${lineStage === st ? 'active' : ''}`}
                  onClick={() => {
                    setLineStage(st);
                    if (st === 'PRODUCTION_RUN') setLineCat('PRODUCTION_OUTPUT');
                    else if (lineCat === 'PRODUCTION_OUTPUT') setLineCat('MATERIAL');
                  }}
                >
                  {lbl}
                </button>
              ))}
            </div>

            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 10 }}>
              {lineStage !== 'PRODUCTION_RUN' && items.filter((i) => !i.isArchived).length > 0 && (
                <div>
                  <label className="label">Pick from Stock</label>
                  <select
                    className="input"
                    value={lineItemId}
                    onChange={(e) => {
                      const id = e.target.value;
                      setLineItemId(id);
                      const found = items.find((i) => i.id === id);
                      if (found) {
                        setLineItemName(found.name);
                        setLineUnit(found.unit);
                        setLineWarehouseId(found.warehouseId);
                        setLineWarehouseName(found.warehouseName);
                        setLineBatchRef(found.batchNumber);
                        setLineUnitCost(found.unitCostCents ? formatPlain(found.unitCostCents) : '');
                      }
                    }}
                  >
                    <option value="">-- Type name manually --</option>
                    {items.filter((i) => !i.isArchived).map((i) => (
                      <option key={i.id} value={i.id}>
                        {i.name} ({formatQty(i.currentStock)} {i.unit})
                      </option>
                    ))}
                  </select>
                </div>
              )}
              <div>
                <label className="label">{lineStage === 'PRODUCTION_RUN' ? 'Product Name *' : 'Material Name *'}</label>
                <input
                  className="input"
                  required
                  placeholder={lineStage === 'PRODUCTION_RUN' ? 'Finished product...' : 'Material name...'}
                  value={lineItemName}
                  onChange={(e) => setLineItemName(e.target.value)}
                />
              </div>

              {lineStage !== 'WASTAGE_LOG' && lineStage !== 'RETURN_TO_WAREHOUSE' && (
                <div>
                  <label className="label">{lineStage === 'PRODUCTION_RUN' ? `Good Qty (${lineUnit}) *` : `Quantity (${lineUnit}) *`}</label>
                  <input className="input tnum" type="number" step="0.001" required placeholder="0" value={lineQty} onChange={(e) => setLineQty(e.target.value)} />
                </div>
              )}

              {lineStage === 'RETURN_TO_WAREHOUSE' && (
                <div>
                  <label className="label">Return Qty ({lineUnit}) *</label>
                  <input className="input tnum" type="number" step="0.001" required placeholder="0" value={lineReturn} onChange={(e) => setLineReturn(e.target.value)} />
                </div>
              )}

              {lineStage === 'WASTAGE_LOG' && (
                <>
                  <div>
                    <label className="label">Floor Loss ({lineUnit})</label>
                    <input className="input tnum" type="number" step="0.001" value={lineSweeping} onChange={(e) => setLineSweeping(e.target.value)} />
                  </div>
                  <div>
                    <label className="label">Process Loss ({lineUnit})</label>
                    <input className="input tnum" type="number" step="0.001" value={lineProcessLoss} onChange={(e) => setLineProcessLoss(e.target.value)} />
                  </div>
                  <div>
                    <label className="label">Samples ({lineUnit})</label>
                    <input className="input tnum" type="number" step="0.001" value={lineSample} onChange={(e) => setLineSample(e.target.value)} />
                  </div>
                  <div>
                    <label className="label">Damaged ({lineUnit})</label>
                    <input className="input tnum" type="number" step="0.001" value={lineDamaged} onChange={(e) => setLineDamaged(e.target.value)} />
                  </div>
                </>
              )}

              {lineStage === 'PRODUCTION_RUN' && (
                <div>
                  <label className="label">Rejected Qty</label>
                  <input className="input tnum" type="number" step="0.001" value={lineRejected} onChange={(e) => setLineRejected(e.target.value)} />
                </div>
              )}

              <div>
                <label className="label">Unit</label>
                <UnitSelect value={lineUnit} onChange={setLineUnit} companyUnits={settings?.measurementUnits} />
              </div>
              <div>
                <label className="label">Date *</label>
                <input className="input" type="date" required value={lineDate} onChange={(e) => setLineDate(e.target.value)} />
              </div>
            </div>

            <div>
              <button
                type="button"
                className="btn btn-outline btn-sm"
                style={{ fontSize: 12 }}
                onClick={() => setShowLineMore((v) => !v)}
              >
                {showLineMore ? '− Hide extra details' : '+ Warehouse, Cost, Batch & Note'}
              </button>
            </div>

            {showLineMore && (
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 10 }}>
                <div>
                  <label className="label">Warehouse / Store</label>
                  {warehouses.length > 0 ? (
                    <select
                      className="input"
                      value={lineWarehouseId}
                      onChange={(e) => {
                        const wid = e.target.value;
                        setLineWarehouseId(wid);
                        setLineWarehouseName(warehouses.find((w) => w.id === wid)?.name || '');
                      }}
                    >
                      <option value="">-- Select Store --</option>
                      {warehouses.map((w) => (
                        <option key={w.id} value={w.id}>
                          {w.code ? `${w.code} - ${w.name}` : w.name}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <input className="input" placeholder="Warehouse name" value={lineWarehouseName} onChange={(e) => setLineWarehouseName(e.target.value)} />
                  )}
                </div>
                <div>
                  <label className="label">Unit Cost ({cur})</label>
                  <input className="input tnum" type="number" step="0.01" value={lineUnitCost} onChange={(e) => setLineUnitCost(e.target.value)} placeholder="Optional" />
                </div>
                <div>
                  <label className="label">Batch / Ref</label>
                  <input className="input" placeholder="Optional" value={lineBatchRef} onChange={(e) => setLineBatchRef(e.target.value)} />
                </div>
                <div>
                  <label className="label">Note / Reason</label>
                  <input className="input" placeholder="Optional" value={lineRemarks} onChange={(e) => setLineRemarks(e.target.value)} />
                </div>
              </div>
            )}

            <div className="row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
              <div className="row" style={{ gap: 14, flexWrap: 'wrap' }}>
                {lineStage === 'RECEIVED' && (
                  <label className="row" style={{ gap: 6, fontSize: 13, fontWeight: 700, cursor: 'pointer' }}>
                    <input type="checkbox" checked={lineCheckedOk} onChange={(e) => setLineCheckedOk(e.target.checked)} />
                    Checked OK ✓
                  </label>
                )}
                {lineItemId && (
                  <label className="row" style={{ gap: 6, fontSize: 13, fontWeight: 700, cursor: 'pointer' }}>
                    <input type="checkbox" checked={lineSyncStock} onChange={(e) => setLineSyncStock(e.target.checked)} />
                    Auto-update stock
                  </label>
                )}
              </div>
              <button type="submit" className="btn btn-primary" disabled={savingLine}>
                <Plus size={15} /> {savingLine ? 'Saving...' : 'Save Entry'}
              </button>
            </div>
          </form>
        )}

        {showCloseChecklist && (
          <OrderClosingChecklistModal
            orderNo={selectedJob.jobNumber}
            checks={computeOrderCloseChecklist(selectedJob, selectedJobLines, overallSummary)}
            onCancel={() => setShowCloseChecklist(false)}
            onConfirmClose={async () => {
              await handleSetJobStatus(selectedJob, 'CLOSED');
              setShowCloseChecklist(false);
            }}
          />
        )}

        {/* Chronological Job Movements Table */}
        <div className="card col" style={{ gap: 10 }}>
          <div className="row-between">
            <div style={{ fontWeight: 800, fontSize: 14.5 }}>Job Timeline &amp; Movements ({selectedJobLines.length})</div>
          </div>
          {selectedJobLines.length === 0 ? (
            <div style={{ padding: 20, textAlign: 'center', color: 'var(--text-subtle)', fontSize: 13 }}>
              No movements recorded yet. Use the step tabs above to log 01/ Request → 02/ Receive → 03/ Issue → 04/ Extra → 05/ Loss &amp; Samples → 06/ Return.
            </div>
          ) : (
            <div className="col" style={{ gap: 8 }}>
              {selectedJobLines.map((l) => (
                <div
                  key={l.id}
                  style={{
                    display: 'flex',
                    justifyContent: 'space-between',
                    alignItems: 'center',
                    gap: 10,
                    flexWrap: 'wrap',
                    padding: '10px 12px',
                    borderRadius: 10,
                    border: l.stage === 'EXTRA_REQUEST' ? '1px solid #fca5a5' : '1px solid var(--border)',
                    background: l.stage === 'EXTRA_REQUEST' ? '#fef2f2' : 'var(--bg-soft, #f8fafc)',
                  }}
                >
                  <div style={{ minWidth: 0, flex: '1 1 260px' }}>
                    <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                      <span className="badge badge-blue" style={{ fontSize: 10.5 }}>{l.stage.replace(/_/g, ' ')}</span>
                      <span className="badge" style={{ fontSize: 10.5 }}>{l.eventDate}</span>
                      <span style={{ fontWeight: 800, fontSize: 13.5 }}>{l.itemName}</span>
                      {l.checkedOk && l.stage === 'RECEIVED' && (
                        <span className="badge" style={{ background: '#ecfdf5', color: '#047857', fontSize: 10.5 }}>Checked ✓</span>
                      )}
                      <span
                        className="badge"
                        style={{
                          fontSize: 10.5,
                          background: l.approvalStatus === 'APPROVED' ? '#ecfdf5' : l.approvalStatus === 'REJECTED' ? '#fef2f2' : '#fef3c7',
                          color: l.approvalStatus === 'APPROVED' ? '#047857' : l.approvalStatus === 'REJECTED' ? '#dc2626' : '#b45309',
                        }}
                      >
                        {l.approvalStatus}
                      </span>
                    </div>
                    <div style={{ fontSize: 12, color: 'var(--text-muted)', marginTop: 3 }}>
                      {l.qty > 0 && `Qty: ${formatQty(l.qty)} ${l.unit} `}
                      {l.returnQty > 0 && `Return: ${formatQty(l.returnQty)} ${l.unit} `}
                      {l.sweepingLossQty > 0 && `• Floor/Sweeping: ${formatQty(l.sweepingLossQty)} `}
                      {l.processLossQty > 0 && `• Process/Fluff: ${formatQty(l.processLossQty)} `}
                      {l.sampleQty > 0 && `• Sample: ${formatQty(l.sampleQty)} `}
                      {l.damagedQty > 0 && `• Damaged: ${formatQty(l.damagedQty)} `}
                      {l.warehouseName && `• WH: ${l.warehouseName} `}
                      {l.batchRef && `• Batch: ${l.batchRef} `}
                      {l.remarks && `• ${l.remarks}`}
                    </div>
                  </div>
                  <div className="row" style={{ gap: 6 }}>
                    {l.approvalStatus === 'PENDING' && (
                      <>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          style={{ color: '#059669' }}
                          onClick={() => updateErpJobLineApproval(uid, shop.id, l, 'APPROVED', true, actor).then(() => onNotify('Approved ✓'))}
                        >
                          <Check size={13} /> Approve
                        </button>
                        <button
                          type="button"
                          className="btn btn-outline btn-sm"
                          style={{ color: '#dc2626' }}
                          onClick={() => updateErpJobLineApproval(uid, shop.id, l, 'REJECTED', false, actor).then(() => onNotify('Rejected'))}
                        >
                          <X size={13} /> Reject
                        </button>
                      </>
                    )}
                    {!isClosed && (
                      <button
                        type="button"
                        className="btn btn-outline btn-sm"
                        style={{ color: 'var(--rose)' }}
                        onClick={() => deleteErpJobLine(uid, shop.id, l, actor).then(() => onNotify('Removed entry'))}
                      >
                        <Trash2 size={13} />
                      </button>
                    )}
                  </div>
                </div>
              ))}
            </div>
          )}
        </div>
      </div>
    );
  }

  // ==================== JOB ORDERS LIST VIEW ====================
  return (
    <div className="col" style={{ gap: 14 }}>
      <div className="card row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
        <div>
          <h3 style={{ margin: 0, fontSize: 17, fontWeight: 900 }}>
            <ClipboardList size={18} style={{ verticalAlign: -3, marginRight: 6 }} />
            Job Orders, Material &amp; Batch Tracking ({jobOrders.length})
          </h3>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 2 }}>
            Full workflow: Job No → 01/ Request → 02/ Receive &amp; Check → 03/ Issue → 04/ Extra → 05/ Loss &amp; Samples → 06/ Return → Green/Red Variance → PCN Closed.
          </div>
        </div>
        <button type="button" className="btn btn-primary" onClick={() => setShowCreateJob((v) => !v)}>
          <Plus size={16} /> New Job Order
        </button>
      </div>

      {showCreateJob && (
        <form className="card col" style={{ gap: 10 }} onSubmit={handleCreateJob}>
          <div style={{ fontWeight: 800, fontSize: 15 }}>Create New Job Order</div>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(175px, 1fr))', gap: 10 }}>
            <div>
              <label className="label">Job Number (Auto if blank)</label>
              <input className="input" placeholder="e.g. HPJO 390" value={jobNumber} onChange={(e) => setJobNumber(e.target.value)} />
            </div>
            <div>
              <label className="label">Order Type *</label>
              <select className="input" value={orderType} onChange={(e) => setOrderType(e.target.value)}>
                {orderTypes.map((ot) => (
                  <option key={ot} value={ot}>{ot}</option>
                ))}
              </select>
            </div>
            <div>
              <label className="label">Ship / Planned Qty *</label>
              <input className="input tnum" type="number" step="0.01" required placeholder="e.g. 1000" value={plannedQty} onChange={(e) => setPlannedQty(e.target.value)} />
            </div>
            <div>
              <label className="label">Unit</label>
              <UnitSelect value={unit} onChange={setUnit} companyUnits={settings?.measurementUnits} />
            </div>
            <div>
              <label className="label">Allowed Extra % (0% / 2%)</label>
              <input className="input tnum" type="number" step="0.1" value={allowancePercent} onChange={(e) => setAllowancePercent(e.target.value)} />
            </div>
            <div>
              <label className="label">Start Date *</label>
              <input className="input" type="date" required value={startDate} onChange={(e) => setStartDate(e.target.value)} />
            </div>
            <div>
              <label className="label">Expected Completion Date</label>
              <input className="input" type="date" value={expectedDate} onChange={(e) => setExpectedDate(e.target.value)} />
            </div>
            <div>
              <label className="label">Batch / Blend No (Optional)</label>
              <input className="input" placeholder="e.g. 5354/2026" value={batchOrBlendNo} onChange={(e) => setBatchOrBlendNo(e.target.value)} />
            </div>
            <div>
              <label className="label">Batch / Blend Name (Optional)</label>
              <input className="input" placeholder="Reference name..." value={batchOrBlendName} onChange={(e) => setBatchOrBlendName(e.target.value)} />
            </div>
            <div>
              <label className="label">Department</label>
              {departments.length > 0 ? (
                <select className="input" value={departmentName} onChange={(e) => setDepartmentName(e.target.value)}>
                  <option value="">-- Select --</option>
                  {departments.map((d) => <option key={d.id} value={d.name}>{d.name}</option>)}
                </select>
              ) : (
                <input className="input" placeholder="Department..." value={departmentName} onChange={(e) => setDepartmentName(e.target.value)} />
              )}
            </div>
            <div>
              <label className="label">Production Area / Unit</label>
              {prodAreas.length > 0 ? (
                <select className="input" value={productionAreaName} onChange={(e) => setProductionAreaName(e.target.value)}>
                  <option value="">-- Select --</option>
                  {prodAreas.map((p) => <option key={p.id} value={p.name}>{p.name}</option>)}
                </select>
              ) : (
                <input className="input" placeholder="e.g. Packing Unit 01" value={productionAreaName} onChange={(e) => setProductionAreaName(e.target.value)} />
              )}
            </div>
            <div>
              <label className="label">Customer / Reference</label>
              <input className="input" placeholder="Optional" value={customerOrRef} onChange={(e) => setCustomerOrRef(e.target.value)} />
            </div>
            <div>
              <label className="label">Supervisor</label>
              <input className="input" placeholder="Optional" value={supervisorName} onChange={(e) => setSupervisorName(e.target.value)} />
            </div>
            <div>
              <label className="label">Priority</label>
              <select className="input" value={priority} onChange={(e) => setPriority(e.target.value as ErpJobPriority)}>
                <option value="LOW">Low</option>
                <option value="NORMAL">Normal</option>
                <option value="HIGH">High</option>
                <option value="URGENT">Urgent</option>
              </select>
            </div>
          </div>
          <div>
            <label className="label">Job Description / Notes</label>
            <input className="input" value={description} onChange={(e) => setDescription(e.target.value)} placeholder="Specs, packaging notes..." />
          </div>
          <div className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>
            <button type="button" className="btn btn-outline" onClick={() => setShowCreateJob(false)}>Cancel</button>
            <button type="submit" className="btn btn-primary" disabled={savingJob}>{savingJob ? 'Creating...' : 'Create Job Order'}</button>
          </div>
        </form>
      )}

      <div className="chip-bar">
        {['ALL', 'OPEN', 'REQUESTED', 'RECEIVED', 'IN_PRODUCTION', 'COMPLETED', 'PCN_CLOSED'].map((st) => (
          <button key={st} type="button" className={`chip ${statusFilter === st ? 'active' : ''}`} onClick={() => setStatusFilter(st)}>
            {st.replace(/_/g, ' ')}
          </button>
        ))}
      </div>

      {filteredJobs.length === 0 ? (
        <div className="card" style={{ padding: 30, textAlign: 'center', color: 'var(--text-subtle)' }}>
          No job orders yet. Click <strong>New Job Order</strong> above to start tracking real material requests, receives, production issues, wastage, and variance.
        </div>
      ) : (
        <div className="col" style={{ gap: 10 }}>
          {filteredJobs.map((j) => {
            const jLines = jobLines.filter((l) => l.jobOrderId === j.id);
            const v = computeJobVarianceSummary(j, jLines);
            return (
              <div
                key={j.id}
                className="card row-between"
                style={{ cursor: 'pointer', flexWrap: 'wrap', gap: 10 }}
                onClick={() => setSelectedJobId(j.id)}
              >
                <div style={{ minWidth: 0, flex: '1 1 280px' }}>
                  <div className="row" style={{ gap: 7, flexWrap: 'wrap' }}>
                    <span style={{ fontWeight: 900, fontSize: 15 }}>#{j.jobNumber}</span>
                    <span className="badge badge-blue">{j.orderType}</span>
                    <span className="badge">{j.status.replace(/_/g, ' ')}</span>
                    {v.statusColor !== 'NEUTRAL' && (
                      <span
                        className="badge"
                        style={{
                          background: v.statusColor === 'RED' ? '#dc2626' : '#059669',
                          color: '#fff',
                          fontWeight: 800,
                        }}
                      >
                        {v.statusColor === 'RED' ? `RED • +${v.extraUsedPercent}% Excess` : `GREEN • ${v.extraUsedPercent}% (${j.allowancePercent}% max)`}
                      </span>
                    )}
                  </div>
                  <div style={{ fontSize: 12.5, color: 'var(--text-muted)', marginTop: 4 }}>
                    Ship/Planned: <strong>{formatQty(j.plannedQty)} {j.unit}</strong> • Issued: {formatQty(v.issuedQty + v.extraRequestedQty)} • Loss/Samples: {formatQty(v.totalWastageAndSamplesQty)} • Return: {formatQty(v.returnedToWarehouseQty)}
                    {j.batchOrBlendNo && ` • Batch: ${j.batchOrBlendNo}`}
                  </div>
                </div>
                <button type="button" className="btn btn-primary btn-sm">
                  Open Workflow →
                </button>
              </div>
            );
          })}
        </div>
      )}
    </div>
  );
};

// ============================================================================
// 2. UNIVERSAL INVENTORY, MULTI-WAREHOUSE & ATOMIC STOCK LEDGER
// ============================================================================

const InventoryAndWarehouseModule: React.FC<ErpModuleViewProps> = ({
  uid,
  shop,
  moduleKey,
  settings,
  setupRecords,
  items,
  stockTxns,
  actor,
  onNotify,
}) => {
  const cur = settings?.currency || shop.currency || 'LKR';
  const warehouses = useMemo(() => setupRecords.filter((r) => r.kind === 'WAREHOUSE'), [setupRecords]);
  const customCategories = useMemo(
    () => setupRecords.filter((r) => r.kind === 'ITEM_CATEGORY' && r.isActive).map((r) => r.name.trim()).filter(Boolean),
    [setupRecords]
  );
  const categories = useMemo(() => {
    const set = new Set<string>(['Raw Material', 'Packaging Material', 'Finished Product']);
    customCategories.forEach((c) => set.add(c));
    items.filter((i) => !i.isArchived && i.itemType).forEach((i) => set.add(i.itemType.trim()));
    return Array.from(set);
  }, [customCategories, items]);
  const [showAddCat, setShowAddCat] = useState(false);
  const [newCatName, setNewCatName] = useState('');
  const [search, setSearch] = useState('');
  const [typeFilter, setTypeFilter] = useState(
    moduleKey === 'materials' ? 'Raw Material' : moduleKey === 'products' ? 'Finished Product' : 'ALL'
  );
  const [showAddItem, setShowAddItem] = useState(false);
  const [showAddWh, setShowAddWh] = useState(moduleKey === 'warehouses');
  const [txnModalItem, setTxnModalItem] = useState<ErpInventoryItemDoc | null>(null);

  // Add Item Form
  const [name, setName] = useState('');
  const [code, setCode] = useState('');
  const [itemType, setItemType] = useState<string>(
    moduleKey === 'products' ? 'Finished Product' : 'Raw Material'
  );
  const [unit, setUnit] = useState(settings?.measurementUnits?.[0] || 'kg');
  const [warehouseId, setWarehouseId] = useState('');
  const [locationName, setLocationName] = useState('');
  const [batchNumber, setBatchNumber] = useState('');
  const [expiryDate, setExpiryDate] = useState('');
  const [currentStock, setCurrentStock] = useState('');
  const [minStock, setMinStock] = useState('');
  const [unitCost, setUnitCost] = useState('');

  // Warehouse quick form
  const [whCode, setWhCode] = useState('');
  const [whName, setWhName] = useState('');
  const [whLocation, setWhLocation] = useState('');

  // Atomic Stock Txn Form
  const [txnType, setTxnType] = useState<ErpStockTxnType>('RECEIVE');
  const [txnQty, setTxnQty] = useState('');
  const [txnDate, setTxnDate] = useState(todayIsoDate());
  const [txnJobNo, setTxnJobNo] = useState('');
  const [txnNotes, setTxnNotes] = useState('');

  const visibleItems = useMemo(() => {
    const q = search.trim().toLowerCase();
    return items.filter((i) => {
      if (i.isArchived) return false;
      if (typeFilter !== 'ALL' && i.itemType !== typeFilter) return false;
      return !q || i.name.toLowerCase().includes(q) || i.code.toLowerCase().includes(q) || i.barcode.toLowerCase().includes(q);
    });
  }, [items, search, typeFilter]);

  const handleSaveItem = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      const wh = warehouses.find((w) => w.id === warehouseId);
      await saveErpInventoryItem(
        uid,
        shop.id,
        null,
        {
          name,
          code: code || undefined,
          itemType,
          unit,
          warehouseId: wh?.id || '',
          warehouseName: wh?.name || '',
          locationName,
          batchNumber,
          expiryDate,
          currentStock: parseFloat(currentStock) || 0,
          minStock: parseFloat(minStock) || 0,
          unitCostCents: toCents(unitCost),
        },
        actor
      );
      setShowAddItem(false);
      setName('');
      setCode('');
      setCurrentStock('');
      setMinStock('');
      setUnitCost('');
      onNotify('Inventory item saved ✓');
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to save item');
    }
  };

  const handleAddWarehouse = async (e: React.FormEvent) => {
    e.preventDefault();
    try {
      await saveErpSetupRecord(
        uid,
        shop.id,
        null,
        { kind: 'WAREHOUSE', code: whCode, name: whName, detailsJson: JSON.stringify({ location: whLocation }) },
        actor
      );
      setWhCode('');
      setWhName('');
      setWhLocation('');
      onNotify('Warehouse added ✓');
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to add warehouse');
    }
  };

  const handleCommitStockTxn = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!txnModalItem) return;
    const rawQty = parseFloat(txnQty) || 0;
    if (rawQty <= 0 && txnType !== 'ADJUSTMENT') {
      onNotify('Enter a valid quantity');
      return;
    }
    const delta = txnType === 'ISSUE' ? -Math.abs(rawQty) : txnType === 'ADJUSTMENT' ? rawQty : Math.abs(rawQty);
    try {
      await recordAtomicStockTxn(
        uid,
        shop.id,
        {
          itemId: txnModalItem.id,
          txnType,
          qtyDelta: delta,
          jobNumber: txnJobNo,
          txnDate,
          notes: txnNotes,
          allowNegativeStock: Boolean(settings?.allowNegativeStock),
        },
        actor
      );
      setTxnModalItem(null);
      setTxnQty('');
      setTxnJobNo('');
      setTxnNotes('');
      onNotify(`Atomic ${txnType} recorded ✓`);
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Stock transaction rejected');
    }
  };

  return (
    <div className="col" style={{ gap: 14 }}>
      <div className="card row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
        <div>
          <h3 style={{ margin: 0, fontSize: 17, fontWeight: 900 }}>
            <Boxes size={18} style={{ verticalAlign: -3, marginRight: 6 }} />
            Universal Inventory &amp; Warehouses ({items.filter((i) => !i.isArchived).length} items • {warehouses.length} warehouses)
          </h3>
          <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
            Atomic Receive / Issue / Return / Adjustment ledger with negative-stock protection ({settings?.allowNegativeStock ? 'Negative allowed' : 'Negative blocked'}).
          </div>
        </div>
        <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
          <button type="button" className="btn btn-outline btn-sm" onClick={() => setShowAddCat((v) => !v)}>
            + Category
          </button>
          <button type="button" className="btn btn-outline btn-sm" onClick={() => setShowAddWh((v) => !v)}>
            + Warehouse
          </button>
          <button type="button" className="btn btn-primary btn-sm" onClick={() => setShowAddItem((v) => !v)}>
            <Plus size={14} /> Add Item
          </button>
        </div>
      </div>

      {showAddCat && (
        <form
          className="card row"
          style={{ gap: 8, flexWrap: 'wrap', alignItems: 'center' }}
          onSubmit={async (e) => {
            e.preventDefault();
            const clean = newCatName.trim();
            if (!clean) return;
            await saveErpSetupRecord(uid, shop.id, null, { kind: 'ITEM_CATEGORY', code: clean.slice(0, 10).toUpperCase(), name: clean, detailsJson: '{}' }, actor);
            setTypeFilter(clean);
            setItemType(clean);
            setNewCatName('');
            setShowAddCat(false);
            onNotify(`Added stock category "${clean}"`);
          }}
        >
          <input className="input" style={{ flex: '1 1 220px' }} required placeholder="New category name (e.g. Spare Parts, Labels, Chemicals, Fabrics)..." value={newCatName} onChange={(e) => setNewCatName(e.target.value)} />
          <button type="submit" className="btn btn-primary btn-sm">Add Category</button>
          <button type="button" className="btn btn-outline btn-sm" onClick={() => setShowAddCat(false)}>Cancel</button>
        </form>
      )}

      {/* Clean Customizable Category Tabs */}
      <div className="chip-bar">
        <button type="button" className={typeFilter === 'ALL' ? 'btn btn-primary btn-sm' : 'btn btn-outline btn-sm'} onClick={() => setTypeFilter('ALL')}>
          All ({items.filter((i) => !i.isArchived).length})
        </button>
        {categories.map((c) => {
          const cnt = items.filter((i) => !i.isArchived && i.itemType === c).length;
          const lbl = c === 'Raw Material' ? 'Raw Materials' : c === 'Packaging Material' ? 'Packaging' : c === 'Finished Product' ? 'Finished Goods' : c;
          return (
            <button key={c} type="button" className={typeFilter === c ? 'btn btn-primary btn-sm' : 'btn btn-outline btn-sm'} onClick={() => { setTypeFilter(c); setItemType(c); }}>
              {lbl} ({cnt})
            </button>
          );
        })}
      </div>

      {showAddWh && (
        <form className="card col" style={{ gap: 10 }} onSubmit={handleAddWarehouse}>
          <div style={{ fontWeight: 800, fontSize: 14 }}>Register Warehouse ({warehouses.length})</div>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 8 }}>
            <input className="input" placeholder="Code (e.g. P-03)" value={whCode} onChange={(e) => setWhCode(e.target.value)} />
            <input className="input" required placeholder="Warehouse Name (e.g. P-03 Warehouse) *" value={whName} onChange={(e) => setWhName(e.target.value)} />
            <input className="input" placeholder="Location / Supervisor" value={whLocation} onChange={(e) => setWhLocation(e.target.value)} />
            <button type="submit" className="btn btn-primary">Save Warehouse</button>
          </div>
          {warehouses.length > 0 && (
            <div className="chip-bar">
              {warehouses.map((w) => (
                <span key={w.id} className="badge badge-blue">
                  {w.code ? `${w.code} — ` : ''}{w.name}
                </span>
              ))}
            </div>
          )}
        </form>
      )}

      {showAddItem && (
        <form className="card col" style={{ gap: 10 }} onSubmit={handleSaveItem}>
          <div style={{ fontWeight: 800, fontSize: 14.5 }}>Add Inventory Item (Material / Product / Packaging)</div>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 8 }}>
            <input className="input" required placeholder="Item Name *" value={name} onChange={(e) => setName(e.target.value)} />
            <input className="input" placeholder="Item Code / Barcode (Auto)" value={code} onChange={(e) => setCode(e.target.value)} />
            <select className="input" value={itemType} onChange={(e) => setItemType(e.target.value)}>
              {Array.from(new Set([...categories, ...ERP_INVENTORY_TYPES])).map((t) => <option key={t} value={t}>{t}</option>)}
            </select>
            <UnitSelect value={unit} onChange={setUnit} companyUnits={settings?.measurementUnits} />
            <select className="input" value={warehouseId} onChange={(e) => setWarehouseId(e.target.value)}>
              <option value="">-- Warehouse --</option>
              {warehouses.map((w) => <option key={w.id} value={w.id}>{w.name}</option>)}
            </select>
            <input className="input" placeholder="Storage Location / Rack" value={locationName} onChange={(e) => setLocationName(e.target.value)} />
            <input className="input" placeholder="Batch / Lot No" value={batchNumber} onChange={(e) => setBatchNumber(e.target.value)} />
            <input className="input" type="date" placeholder="Expiry Date" value={expiryDate} onChange={(e) => setExpiryDate(e.target.value)} />
            <input className="input tnum" type="number" step="0.01" placeholder="Opening Stock" value={currentStock} onChange={(e) => setCurrentStock(e.target.value)} />
            <input className="input tnum" type="number" step="0.01" placeholder="Min Reorder Level" value={minStock} onChange={(e) => setMinStock(e.target.value)} />
            <input className="input tnum" type="number" step="0.01" placeholder={`Unit Cost (${cur})`} value={unitCost} onChange={(e) => setUnitCost(e.target.value)} />
          </div>
          <div className="row" style={{ gap: 8, justifyContent: 'flex-end' }}>
            <button type="button" className="btn btn-outline btn-sm" onClick={() => setShowAddItem(false)}>Cancel</button>
            <button type="submit" className="btn btn-primary btn-sm">Save Item</button>
          </div>
        </form>
      )}

      <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
        <input className="input" style={{ flex: '1 1 220px' }} placeholder="Search by name, code, barcode..." value={search} onChange={(e) => setSearch(e.target.value)} />
        <div className="chip-bar">
          {['ALL', ...ERP_INVENTORY_TYPES].map((t) => (
            <button key={t} type="button" className={`chip ${typeFilter === t ? 'active' : ''}`} onClick={() => setTypeFilter(t)}>
              {t}
            </button>
          ))}
        </div>
      </div>

      {visibleItems.length === 0 ? (
        <div className="card" style={{ padding: 26, textAlign: 'center', color: 'var(--text-subtle)' }}>
          No inventory items found. Click <strong>Add Inventory Item</strong> to add raw materials, packaging, or finished products.
        </div>
      ) : (
        <div className="col" style={{ gap: 8 }}>
          {visibleItems.map((it) => {
            const isLow = it.minStock > 0 && it.currentStock <= it.minStock;
            return (
              <div
                key={it.id}
                className="card row-between"
                style={{ flexWrap: 'wrap', gap: 10, borderColor: isLow ? '#fca5a5' : undefined }}
              >
                <div style={{ minWidth: 0, flex: '1 1 260px' }}>
                  <div className="row" style={{ gap: 6, flexWrap: 'wrap' }}>
                    <span style={{ fontWeight: 800, fontSize: 14.5 }}>{it.name}</span>
                    <span className="badge badge-blue" style={{ fontSize: 10.5 }}>{it.itemType}</span>
                    <span className="badge" style={{ fontSize: 10.5 }}>{it.code}</span>
                    {isLow && <span className="badge" style={{ background: '#fef2f2', color: '#dc2626', fontSize: 10.5 }}>Low Stock</span>}
                  </div>
                  <div style={{ fontSize: 12, color: 'var(--text-muted)', marginTop: 3 }}>
                    Stock: <strong>{formatQty(it.currentStock)} {it.unit}</strong> • Min: {formatQty(it.minStock)} • Cost: {formatMoney(it.unitCostCents, cur)}
                    {it.warehouseName && ` • WH: ${it.warehouseName}`}
                    {it.batchNumber && ` • Batch: ${it.batchNumber}`}
                    {it.barcode && ` • Barcode: ${it.barcode}`}
                  </div>
                </div>
                <button type="button" className="btn btn-primary btn-sm" onClick={() => setTxnModalItem(it)}>
                  <ArrowRightLeft size={14} /> Receive / Issue / Return
                </button>
              </div>
            );
          })}
        </div>
      )}

      {/* Recent Stock Ledger */}
      {stockTxns.length > 0 && (
        <div className="card col" style={{ gap: 8 }}>
          <div style={{ fontWeight: 800, fontSize: 14 }}>Recent Atomic Stock Ledger ({stockTxns.length})</div>
          {stockTxns.slice(0, 10).map((t) => (
            <div key={t.id} className="row-between" style={{ padding: '7px 10px', borderRadius: 8, background: 'var(--bg-soft)', gap: 8, flexWrap: 'wrap', fontSize: 12.5 }}>
              <div>
                <strong>{t.txnType}</strong> • {t.itemName} ({t.qtyDelta >= 0 ? `+${formatQty(t.qtyDelta)}` : formatQty(t.qtyDelta)} {t.unit} → Bal: <strong>{formatQty(t.balanceAfter)}</strong>)
                {t.jobNumber && ` • Job #${t.jobNumber}`}
              </div>
              <span style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{t.txnDate}</span>
            </div>
          ))}
        </div>
      )}

      {/* Atomic Stock Transaction Modal */}
      {txnModalItem && (
        <div className="modal-backdrop" onClick={() => setTxnModalItem(null)}>
          <form className="modal-sheet col" style={{ maxWidth: 460, gap: 10 }} onClick={(e) => e.stopPropagation()} onSubmit={handleCommitStockTxn}>
            <div className="row-between">
              <div style={{ fontWeight: 900, fontSize: 16 }}>{txnModalItem.name} ({formatQty(txnModalItem.currentStock)} {txnModalItem.unit})</div>
              <button type="button" className="btn btn-outline btn-sm" onClick={() => setTxnModalItem(null)}><X size={15} /></button>
            </div>
            <div className="chip-bar">
              {(['RECEIVE', 'ISSUE', 'RETURN', 'ADJUSTMENT'] as ErpStockTxnType[]).map((t) => (
                <button key={t} type="button" className={`chip ${txnType === t ? 'active' : ''}`} onClick={() => setTxnType(t)}>{t}</button>
              ))}
            </div>
            <div className="grid-2" style={{ gap: 8 }}>
              <div>
                <label className="label">Quantity ({txnModalItem.unit}) *</label>
                <input className="input tnum" type="number" step="0.001" required value={txnQty} onChange={(e) => setTxnQty(e.target.value)} />
              </div>
              <div>
                <label className="label">Date *</label>
                <input className="input" type="date" required value={txnDate} onChange={(e) => setTxnDate(e.target.value)} />
              </div>
            </div>
            <input className="input" placeholder="Job Number (Optional)" value={txnJobNo} onChange={(e) => setTxnJobNo(e.target.value)} />
            <input className="input" placeholder="Notes / Remarks" value={txnNotes} onChange={(e) => setTxnNotes(e.target.value)} />
            <button type="submit" className="btn btn-primary">Commit Atomic {txnType}</button>
          </form>
        </div>
      )}
    </div>
  );
};

// ============================================================================
// 3. QUALITY CONTROL MODULE
// ============================================================================

const QualityControlModule: React.FC<ErpModuleViewProps> = ({ uid, shop, jobOrders, jobLines, actor, onNotify }) => {
  const qcLogs = useMemo(() => jobLines.filter((l) => l.lineCategory === 'QUALITY_CHECK'), [jobLines]);
  const [jobId, setJobId] = useState('');
  const [itemName, setItemName] = useState('');
  const [qcStage, setQcStage] = useState('Incoming Material');
  const [date, setDate] = useState(todayIsoDate());
  const [approvedQty, setApprovedQty] = useState('');
  const [rejectedQty, setRejectedQty] = useState('');
  const [notes, setNotes] = useState('');

  const handleRecordQc = async (e: React.FormEvent) => {
    e.preventDefault();
    const job = jobOrders.find((j) => j.id === jobId);
    const rej = parseFloat(rejectedQty) || 0;
    const app = parseFloat(approvedQty) || 0;
    try {
      await recordErpJobLine(
        uid,
        shop.id,
        {
          jobOrderId: job?.id || '',
          jobNumber: job?.jobNumber || '',
          lineCategory: 'QUALITY_CHECK',
          stage: 'QC_INSPECTION',
          itemName: `${qcStage}: ${itemName}`,
          eventDate: date,
          qty: app + rej,
          approvedQty: app,
          rejectedQty: rej,
          checkedOk: rej === 0,
          approvalStatus: rej === 0 ? 'APPROVED' : 'PENDING',
          remarks: notes,
        },
        actor
      );
      setItemName('');
      setApprovedQty('');
      setRejectedQty('');
      setNotes('');
      onNotify('Quality inspection logged ✓');
    } catch (err) {
      onNotify(err instanceof Error ? err.message : 'Failed to log QC');
    }
  };

  return (
    <div className="col" style={{ gap: 14 }}>
      <form className="card col" style={{ gap: 10 }} onSubmit={handleRecordQc}>
        <div style={{ fontWeight: 900, fontSize: 16 }}>
          <ShieldCheck size={18} style={{ verticalAlign: -3, marginRight: 6 }} />
          Quality Control Inspection ({qcLogs.length})
        </div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 8 }}>
          <select className="input" value={qcStage} onChange={(e) => setQcStage(e.target.value)}>
            <option value="Incoming Material">Incoming Material Inspection</option>
            <option value="In-Process Production">In-Process Production Inspection</option>
            <option value="Finished Product">Finished Product Inspection</option>
          </select>
          <select className="input" value={jobId} onChange={(e) => setJobId(e.target.value)}>
            <option value="">-- Link Job Order (Optional) --</option>
            {jobOrders.map((j) => <option key={j.id} value={j.id}>#{j.jobNumber}</option>)}
          </select>
          <input className="input" required placeholder="Material / Product Name *" value={itemName} onChange={(e) => setItemName(e.target.value)} />
          <input className="input" type="date" required value={date} onChange={(e) => setDate(e.target.value)} />
          <input className="input tnum" type="number" step="0.01" placeholder="Approved Qty" value={approvedQty} onChange={(e) => setApprovedQty(e.target.value)} />
          <input className="input tnum" type="number" step="0.01" placeholder="Rejected Qty" value={rejectedQty} onChange={(e) => setRejectedQty(e.target.value)} />
        </div>
        <input className="input" placeholder="Quality standard & inspection notes..." value={notes} onChange={(e) => setNotes(e.target.value)} />
        <button type="submit" className="btn btn-primary" style={{ alignSelf: 'flex-end' }}>Log Inspection</button>
      </form>

      <div className="col" style={{ gap: 8 }}>
        {qcLogs.map((l) => (
          <div key={l.id} className="card row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
            <div>
              <div style={{ fontWeight: 800, fontSize: 14 }}>{l.itemName} {l.jobNumber && `• Job #${l.jobNumber}`}</div>
              <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>
                Date: {l.eventDate} • Approved: {formatQty(l.approvedQty)} • Rejected: {formatQty(l.rejectedQty)} {l.remarks && `• ${l.remarks}`}
              </div>
            </div>
            <span className="badge" style={{ background: l.rejectedQty > 0 ? '#fef2f2' : '#ecfdf5', color: l.rejectedQty > 0 ? '#dc2626' : '#047857', fontWeight: 800 }}>
              {l.rejectedQty > 0 ? 'REJECTED / REVIEW' : 'PASS ✓'}
            </span>
          </div>
        ))}
      </div>
    </div>
  );
};

// ============================================================================
// 4. SUPPLIERS & PURCHASE ORDERS
// ============================================================================

const SuppliersAndPurchasingModule: React.FC<ErpModuleViewProps> = ({
  uid,
  shop,
  settings,
  setupRecords,
  items,
  jobLines,
  actor,
  onNotify,
}) => {
  const cur = settings?.currency || shop.currency || 'LKR';
  const suppliers = useMemo(() => setupRecords.filter((r) => r.kind === 'SUPPLIER'), [setupRecords]);
  const pos = useMemo(() => jobLines.filter((l) => l.lineCategory === 'PURCHASE_ORDER'), [jobLines]);

  const [supName, setSupName] = useState('');
  const [supPhone, setSupPhone] = useState('');
  const [poSupplier, setPoSupplier] = useState('');
  const [poItemId, setPoItemId] = useState('');
  const [poItemName, setPoItemName] = useState('');
  const [poUnit, setPoUnit] = useState(settings?.measurementUnits?.[0] || 'pcs');
  const [poQty, setPoQty] = useState('');
  const [poCost, setPoCost] = useState('');
  const [poDate, setPoDate] = useState(todayIsoDate());
  const [poReceiveNow, setPoReceiveNow] = useState(true);

  return (
    <div className="col" style={{ gap: 14 }}>
      <form
        className="card col"
        style={{ gap: 8 }}
        onSubmit={async (e) => {
          e.preventDefault();
          await saveErpSetupRecord(uid, shop.id, null, { kind: 'SUPPLIER', name: supName, detailsJson: JSON.stringify({ phone: supPhone }) }, actor);
          setSupName('');
          setSupPhone('');
          onNotify('Supplier registered ✓');
        }}
      >
        <div style={{ fontWeight: 900, fontSize: 15 }}>
          <Truck size={17} style={{ verticalAlign: -3, marginRight: 6 }} />
          Suppliers ({suppliers.length})
        </div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 8 }}>
          <input className="input" required placeholder="Supplier Name *" value={supName} onChange={(e) => setSupName(e.target.value)} />
          <input className="input" placeholder="Phone / Email" value={supPhone} onChange={(e) => setSupPhone(e.target.value)} />
          <button type="submit" className="btn btn-primary">Add Supplier</button>
        </div>
      </form>

      <form
        className="card col"
        style={{ gap: 8 }}
        onSubmit={async (e) => {
          e.preventDefault();
          const it = items.find((x) => x.id === poItemId);
          await recordErpJobLine(
            uid,
            shop.id,
            {
              lineCategory: 'PURCHASE_ORDER',
              stage: 'PO_ORDER',
              itemId: it?.id || '',
              itemName: poItemName || it?.name || '',
              eventDate: poDate,
              qty: parseFloat(poQty) || 0,
              unit: poUnit || it?.unit || 'pcs',
              unitCostCents: toCents(poCost),
              remarks: `Supplier: ${poSupplier || 'Direct'}`,
              syncWarehouseStock: Boolean(poReceiveNow && it),
            },
            actor
          );
          setPoQty('');
          setPoCost('');
          onNotify('Purchase Order recorded ✓');
        }}
      >
        <div style={{ fontWeight: 900, fontSize: 15 }}>
          <PackageCheck size={17} style={{ verticalAlign: -3, marginRight: 6 }} />
          Purchase Orders &amp; Goods Receiving ({pos.length})
        </div>
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 8 }}>
          <select className="input" value={poSupplier} onChange={(e) => setPoSupplier(e.target.value)}>
            <option value="">-- Supplier --</option>
            {suppliers.map((s) => <option key={s.id} value={s.name}>{s.name}</option>)}
          </select>
          <select
            className="input"
            value={poItemId}
            onChange={(e) => {
              setPoItemId(e.target.value);
              const f = items.find((x) => x.id === e.target.value);
              if (f) {
                setPoItemName(f.name);
                if (f.unit) setPoUnit(f.unit);
              }
            }}
          >
            <option value="">-- Inventory Item --</option>
            {items.map((i) => <option key={i.id} value={i.id}>{i.name} ({i.unit})</option>)}
          </select>
          <input className="input" required placeholder="Item Name *" value={poItemName} onChange={(e) => setPoItemName(e.target.value)} />
          <input className="input tnum" type="number" step="0.01" required placeholder="Qty *" value={poQty} onChange={(e) => setPoQty(e.target.value)} />
          <UnitSelect value={poUnit} onChange={setPoUnit} companyUnits={settings?.measurementUnits} />
          <input className="input tnum" type="number" step="0.01" placeholder={`Unit Cost (${cur})`} value={poCost} onChange={(e) => setPoCost(e.target.value)} />
          <input className="input" type="date" required value={poDate} onChange={(e) => setPoDate(e.target.value)} />
        </div>
        <div className="row-between">
          <label className="row" style={{ gap: 6, fontSize: 13, fontWeight: 700 }}>
            <input type="checkbox" checked={poReceiveNow} onChange={(e) => setPoReceiveNow(e.target.checked)} />
            Receive immediately into Warehouse Stock
          </label>
          <button type="submit" className="btn btn-primary btn-sm">Save Purchase Order</button>
        </div>
      </form>

      {pos.map((p) => (
        <div key={p.id} className="card row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
          <div>
            <div style={{ fontWeight: 800 }}>{p.itemName} — {formatQty(p.qty)} {p.unit}</div>
            <div style={{ fontSize: 12, color: 'var(--text-muted)' }}>{p.eventDate} • {p.remarks}</div>
          </div>
          <span className="tnum" style={{ fontWeight: 900, color: '#2563eb' }}>{formatMoney(Math.round(p.qty * p.unitCostCents), cur)}</span>
        </div>
      ))}
    </div>
  );
};

// ============================================================================
// 5. MANUFACTURING COSTING & VARIANCE OVERVIEW
// ============================================================================

const CostingModule: React.FC<ErpModuleViewProps> = ({ shop, settings, jobOrders, jobLines }) => {
  const cur = settings?.currency || shop.currency || 'LKR';
  return (
    <div className="col" style={{ gap: 12 }}>
      <div className="card">
        <h3 style={{ margin: 0, fontSize: 17, fontWeight: 900 }}>
          <Calculator size={18} style={{ verticalAlign: -3, marginRight: 6 }} />
          Job-Wise Manufacturing Cost Management
        </h3>
        <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 2 }}>
          Raw Material + Labour + Packaging + Machine + Electricity + Other Expenses. Financial Profit/Loss is calculated ONLY when revenue is recorded (never conflated with material usage variance).
        </div>
      </div>
      {jobOrders.length === 0 ? (
        <div className="card" style={{ padding: 26, textAlign: 'center', color: 'var(--text-subtle)' }}>No job orders recorded yet.</div>
      ) : (
        jobOrders.map((j) => {
          const s = computeJobVarianceSummary(j, jobLines.filter((l) => l.jobOrderId === j.id));
          return (
            <div key={j.id} className="card col" style={{ gap: 6 }}>
              <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                <div style={{ fontWeight: 900, fontSize: 15 }}>Job #{j.jobNumber} • {j.orderType}</div>
                <span className="tnum" style={{ fontWeight: 900, fontSize: 16, color: '#2563eb' }}>
                  Total Cost: {formatMoney(s.totalCostCents, cur)} {s.costPerUnitCents > 0 && `(${formatMoney(s.costPerUnitCents, cur)} / ${j.unit})`}
                </span>
              </div>
              <div style={{ fontSize: 12.5, color: 'var(--text-muted)' }}>
                Materials: {formatMoney(s.materialCostCents, cur)} • Labour: {formatMoney(j.labourCostCents, cur)} • Packaging: {formatMoney(j.packagingCostCents, cur)} • Machine: {formatMoney(j.machineCostCents, cur)} • Electricity: {formatMoney(j.electricityCostCents, cur)} • Other: {formatMoney(j.otherCostCents, cur)}
              </div>
              {s.profitOrLossCents !== null && (
                <div style={{ fontSize: 13, fontWeight: 800, color: s.profitOrLossCents >= 0 ? '#047857' : '#dc2626' }}>
                  Revenue: {formatMoney(j.orderRevenueCents, cur)} → Net {s.profitOrLossCents >= 0 ? 'Profit' : 'Loss'}: {formatMoney(Math.abs(s.profitOrLossCents), cur)}
                </div>
              )}
            </div>
          );
        })
      )}
    </div>
  );
};

// ============================================================================
// 6. COMPANY SETUP, ROLES & EMPLOYEES, AND 12-TYPE CUSTOM FIELD BUILDER
// ============================================================================

const CompanySetupAndCustomFieldsModule: React.FC<ErpModuleViewProps> = ({
  uid,
  shop,
  moduleKey,
  settings,
  setupRecords,
  actor,
  onNotify,
}) => {
  const [subTab, setSubTab] = useState<'master' | 'roles' | 'custom_fields' | 'workflow'>(
    moduleKey === 'employees' ? 'roles' : 'master'
  );
  const [masterKind, setMasterKind] = useState<ErpSetupKind>('DEPARTMENT');
  const [masterCode, setMasterCode] = useState('');
  const [masterName, setMasterName] = useState('');

  // Custom Role / Employee
  const [roleName, setRoleName] = useState('');
  const [rolePerms, setRolePerms] = useState<string[]>(['view', 'create', 'edit']);
  const [empName, setEmpName] = useState('');
  const [empRole, setEmpRole] = useState('Production Manager');

  // Custom Field Builder (12 types)
  const [cfLabel, setCfLabel] = useState('');
  const [cfType, setCfType] = useState<string>('TEXT');
  const [cfTarget, setCfTarget] = useState<string>('JOB_ORDER');
  const [cfOptions, setCfOptions] = useState('');
  const [cfRequired, setCfRequired] = useState(false);

  // Workflow settings
  const [orderTypesTxt, setOrderTypesTxt] = useState((settings?.orderTypes || ['Company Order', 'Contract Packing']).join(', '));
  const [stagesTxt, setStagesTxt] = useState((settings?.productionStages || []).join(', '));
  const [unitsTxt, setUnitsTxt] = useState((settings?.measurementUnits || ['pcs', 'kg', 'g', 'box']).join(', '));
  const [allowNeg, setAllowNeg] = useState(Boolean(settings?.allowNegativeStock));

  const customFields = setupRecords.filter((r) => r.kind === 'CUSTOM_FIELD');
  const roles = setupRecords.filter((r) => r.kind === 'ROLE');
  const employees = setupRecords.filter((r) => r.kind === 'EMPLOYEE');

  return (
    <div className="col" style={{ gap: 14 }}>
      <div className="card col" style={{ gap: 10 }}>
        <div style={{ fontWeight: 900, fontSize: 17 }}>
          <Settings size={18} style={{ verticalAlign: -3, marginRight: 6 }} />
          Company Setup, Role Permissions &amp; Custom Field Builder
        </div>
        <div className="chip-bar">
          <button type="button" className={`chip ${subTab === 'master' ? 'active' : ''}`} onClick={() => setSubTab('master')}>Departments / Warehouses / Areas</button>
          <button type="button" className={`chip ${subTab === 'roles' ? 'active' : ''}`} onClick={() => setSubTab('roles')}><Users size={13} /> Roles &amp; Employees</button>
          <button type="button" className={`chip ${subTab === 'custom_fields' ? 'active' : ''}`} onClick={() => setSubTab('custom_fields')}>Custom Field Builder ({customFields.length})</button>
          <button type="button" className={`chip ${subTab === 'workflow' ? 'active' : ''}`} onClick={() => setSubTab('workflow')}>Order Types &amp; Policies</button>
        </div>
      </div>

      {subTab === 'master' && (
        <div className="card col" style={{ gap: 10 }}>
          <div className="chip-bar">
            {(['DEPARTMENT', 'WAREHOUSE', 'PRODUCTION_AREA', 'STORAGE_LOCATION'] as ErpSetupKind[]).map((k) => (
              <button key={k} type="button" className={`chip ${masterKind === k ? 'active' : ''}`} onClick={() => setMasterKind(k)}>
                {k.replace(/_/g, ' ')} ({setupRecords.filter((r) => r.kind === k).length})
              </button>
            ))}
          </div>
          <form
            className="row"
            style={{ gap: 8, flexWrap: 'wrap' }}
            onSubmit={async (e) => {
              e.preventDefault();
              await saveErpSetupRecord(uid, shop.id, null, { kind: masterKind, code: masterCode, name: masterName }, actor);
              setMasterCode('');
              setMasterName('');
              onNotify(`Added ${masterKind.replace(/_/g, ' ')} ✓`);
            }}
          >
            <input className="input" style={{ maxWidth: 130 }} placeholder="Code (e.g. P-03)" value={masterCode} onChange={(e) => setMasterCode(e.target.value)} />
            <input className="input" style={{ flex: 1 }} required placeholder={`Enter ${masterKind.replace(/_/g, ' ')} Name *`} value={masterName} onChange={(e) => setMasterName(e.target.value)} />
            <button type="submit" className="btn btn-primary">Add</button>
          </form>
          {setupRecords.filter((r) => r.kind === masterKind).map((r) => (
            <div key={r.id} className="row-between" style={{ padding: '8px 10px', borderRadius: 8, background: 'var(--bg-soft)' }}>
              <span style={{ fontWeight: 700 }}>{r.code ? `[${r.code}] ` : ''}{r.name}</span>
              <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => deleteErpSetupRecord(uid, shop.id, r, actor)}>
                <Trash2 size={13} />
              </button>
            </div>
          ))}
        </div>
      )}

      {subTab === 'roles' && (
        <div className="col" style={{ gap: 12 }}>
          <form
            className="card col"
            style={{ gap: 8 }}
            onSubmit={async (e) => {
              e.preventDefault();
              await saveErpSetupRecord(uid, shop.id, null, { kind: 'ROLE', name: roleName, detailsJson: JSON.stringify({ permissions: rolePerms }) }, actor);
              setRoleName('');
              onNotify('Custom role saved ✓');
            }}
          >
            <div style={{ fontWeight: 800 }}>Create Custom Role &amp; Permission Matrix ({roles.length})</div>
            <input className="input" required placeholder="Role Name (e.g. Material Supervisor, Storekeeper) *" value={roleName} onChange={(e) => setRoleName(e.target.value)} />
            <div className="chip-bar">
              {ROLE_PERMISSIONS.map((p) => (
                <button
                  key={p}
                  type="button"
                  className={`chip ${rolePerms.includes(p) ? 'active' : ''}`}
                  onClick={() => setRolePerms((prev) => (prev.includes(p) ? prev.filter((x) => x !== p) : [...prev, p]))}
                >
                  {p}
                </button>
              ))}
            </div>
            <button type="submit" className="btn btn-primary btn-sm" style={{ alignSelf: 'flex-end' }}>Save Role</button>
          </form>

          <form
            className="card col"
            style={{ gap: 8 }}
            onSubmit={async (e) => {
              e.preventDefault();
              await saveErpSetupRecord(uid, shop.id, null, { kind: 'EMPLOYEE', name: empName, detailsJson: JSON.stringify({ role: empRole }) }, actor);
              setEmpName('');
              onNotify('Employee added ✓');
            }}
          >
            <div style={{ fontWeight: 800 }}>Company Employees ({employees.length})</div>
            <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
              <input className="input" style={{ flex: 1 }} required placeholder="Employee Full Name *" value={empName} onChange={(e) => setEmpName(e.target.value)} />
              <input className="input" style={{ flex: 1 }} placeholder="Assigned Role" value={empRole} onChange={(e) => setEmpRole(e.target.value)} />
              <button type="submit" className="btn btn-primary">Add Employee</button>
            </div>
            {employees.map((em) => (
              <div key={em.id} className="row-between" style={{ padding: '7px 10px', borderRadius: 8, background: 'var(--bg-soft)' }}>
                <span style={{ fontWeight: 700 }}>{em.name}</span>
                <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => deleteErpSetupRecord(uid, shop.id, em, actor)}><Trash2 size={13} /></button>
              </div>
            ))}
          </form>
        </div>
      )}

      {subTab === 'custom_fields' && (
        <div className="card col" style={{ gap: 10 }}>
          <form
            className="col"
            style={{ gap: 8 }}
            onSubmit={async (e) => {
              e.preventDefault();
              await saveErpSetupRecord(
                uid,
                shop.id,
                null,
                {
                  kind: 'CUSTOM_FIELD',
                  code: cfTarget,
                  name: cfLabel,
                  detailsJson: JSON.stringify({
                    fieldType: cfType,
                    targetEntity: cfTarget,
                    required: cfRequired,
                    options: cfOptions.split(',').map((s) => s.trim()).filter(Boolean),
                  }),
                },
                actor
              );
              setCfLabel('');
              setCfOptions('');
              onNotify('Custom field saved to database ✓');
            }}
          >
            <div style={{ fontWeight: 800 }}>12-Type Custom Field Builder</div>
            <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 8 }}>
              <input className="input" required placeholder="Field Label *" value={cfLabel} onChange={(e) => setCfLabel(e.target.value)} />
              <select className="input" value={cfType} onChange={(e) => setCfType(e.target.value)}>
                {ERP_CUSTOM_FIELD_TYPES.map((t) => <option key={t} value={t}>{t}</option>)}
              </select>
              <select className="input" value={cfTarget} onChange={(e) => setCfTarget(e.target.value)}>
                {ERP_CUSTOM_FIELD_TARGETS.map((t) => <option key={t} value={t}>Form: {t}</option>)}
              </select>
              <input className="input" placeholder="Dropdown Options (comma separated)" value={cfOptions} onChange={(e) => setCfOptions(e.target.value)} />
            </div>
            <div className="row-between">
              <label className="row" style={{ gap: 6, fontSize: 13, fontWeight: 700 }}>
                <input type="checkbox" checked={cfRequired} onChange={(e) => setCfRequired(e.target.checked)} />
                Mandatory Field
              </label>
              <button type="submit" className="btn btn-primary btn-sm">Create Custom Field</button>
            </div>
          </form>

          {customFields.map((cf) => (
            <div key={cf.id} className="row-between" style={{ padding: '8px 10px', borderRadius: 8, background: 'var(--bg-soft)' }}>
              <div>
                <strong>{cf.name}</strong> <span className="badge badge-blue">{cf.code}</span>
                <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{cf.detailsJson}</div>
              </div>
              <button className="btn btn-outline btn-sm" style={{ color: 'var(--rose)' }} onClick={() => deleteErpSetupRecord(uid, shop.id, cf, actor)}><Trash2 size={13} /></button>
            </div>
          ))}
        </div>
      )}

      {subTab === 'workflow' && settings && (
        <form
          className="card col"
          style={{ gap: 10 }}
          onSubmit={async (e) => {
            e.preventDefault();
            await saveErpSettings(
              uid,
              shop.id,
              settings,
              {
                orderTypes: orderTypesTxt.split(',').map((s) => s.trim()).filter(Boolean),
                productionStages: stagesTxt.split(',').map((s) => s.trim()).filter(Boolean),
                measurementUnits: unitsTxt.split(',').map((s) => s.trim()).filter(Boolean),
                allowNegativeStock: allowNeg,
              },
              actor
            );
            onNotify('Company workflow settings saved ✓');
          }}
        >
          <div style={{ fontWeight: 800 }}>Configurable Order Types, Production Stages &amp; Stock Policy</div>
          <div>
            <label className="label">Order Types (comma separated)</label>
            <input className="input" value={orderTypesTxt} onChange={(e) => setOrderTypesTxt(e.target.value)} />
          </div>
          <div>
            <label className="label">Production Stages (comma separated)</label>
            <input className="input" placeholder="e.g. Blending, Bagging, Packing, QC, Dispatch" value={stagesTxt} onChange={(e) => setStagesTxt(e.target.value)} />
          </div>
          <div>
            <label className="label">Measurement Units (comma separated)</label>
            <input className="input" value={unitsTxt} onChange={(e) => setUnitsTxt(e.target.value)} />
          </div>
          <label className="row" style={{ gap: 8, fontSize: 13.5, fontWeight: 700 }}>
            <input type="checkbox" checked={allowNeg} onChange={(e) => setAllowNeg(e.target.checked)} />
            Authorize Negative Stock (when unchecked, issuing more than available balance is blocked)
          </label>
          <button type="submit" className="btn btn-primary" style={{ alignSelf: 'flex-end' }}>Save Workflow Configuration</button>
        </form>
      )}
    </div>
  );
};

// ============================================================================
// 7. REPORTS, ANALYTICS & CSV/EXCEL/PDF EXPORT
// ============================================================================

const ReportsAndExportModule: React.FC<ErpModuleViewProps> = ({ shop, settings, jobOrders, jobLines, items }) => {
  const cur = settings?.currency || shop.currency || 'LKR';
  const [reportTab, setReportTab] = useState<'JOBS' | 'STOCK' | 'LOSS' | 'COST'>('JOBS');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [jobFilter, setJobFilter] = useState<'ALL' | 'RED' | 'GREEN' | 'CLOSED'>('ALL');
  const [lowStockOnly, setLowStockOnly] = useState(false);

  const filteredJobs = useMemo(
    () =>
      jobOrders.filter((j) => {
        if (fromDate && j.startDate && j.startDate < fromDate) return false;
        if (toDate && j.startDate && j.startDate > toDate) return false;
        return true;
      }),
    [jobOrders, fromDate, toDate]
  );

  const jobRows = useMemo(
    () =>
      filteredJobs.map((j) => {
        const lines = jobLines.filter((l) => l.jobOrderId === j.id);
        return { job: j, lines, summary: computeJobVarianceSummary(j, lines) };
      }),
    [filteredJobs, jobLines]
  );

  const activeItems = useMemo(() => items.filter((i) => !i.isArchived), [items]);

  const exportJobsCsv = () => {
    const headers = ['Job No', 'Order Type', 'Status', 'Start Date', 'Planned Qty', 'Unit', 'Allowance %', 'Issued', 'Extra', 'Returned', 'Net Used', 'Variance %', 'Status Color'];
    const rows = jobRows.map(({ job: j, summary: v }) => [
      j.jobNumber, j.orderType, j.status, j.startDate, v.baseQty, j.unit, v.allowancePercent,
      v.issuedQty, v.extraRequestedQty, v.returnedToWarehouseQty, v.netConsumedQty, `${v.extraUsedPercent}%`, v.statusColor,
    ]);
    downloadCsvFile(`BILLQIVA_Job_Report_${todayIsoDate()}.csv`, headers, rows);
  };

  const exportStockCsv = () => {
    const headers = ['Code', 'Name', 'Category', 'Store/Warehouse', 'Current Stock', 'Unit', 'Min Reorder', `Unit Cost (${cur})`, `Stock Value (${cur})`];
    const rows = activeItems.map((i) => [
      i.code, i.name, i.itemType, i.warehouseName || 'General Store', i.currentStock, i.unit, i.minStock,
      formatPlain(i.unitCostCents), formatPlain(Math.max(0, Math.round(i.currentStock * i.unitCostCents))),
    ]);
    downloadCsvFile(`BILLQIVA_Stock_Report_${todayIsoDate()}.csv`, headers, rows);
  };

  const exportLossCsv = () => {
    const headers = ['Job No', 'Start Date', 'Planned Qty', 'Unit', 'Floor Loss', 'Process Loss', 'Samples', 'Damaged', 'Total Loss'];
    const rows = jobRows.map(({ job: j, lines }) => {
      const fl = lines.reduce((a, l) => a + (l.sweepingLossQty || 0), 0);
      const pr = lines.reduce((a, l) => a + (l.processLossQty || 0), 0);
      const sm = lines.reduce((a, l) => a + (l.sampleQty || 0), 0);
      const dm = lines.reduce((a, l) => a + (l.damagedQty || 0), 0);
      return [j.jobNumber, j.startDate, j.plannedQty, j.unit, fl, pr, sm, dm, fl + pr + sm + dm];
    });
    downloadCsvFile(`BILLQIVA_Loss_Wastage_Report_${todayIsoDate()}.csv`, headers, rows);
  };

  const exportCostCsv = () => {
    const headers = ['Job No', 'Start Date', `Material Cost (${cur})`, `Labour (${cur})`, `Packaging (${cur})`, `Machine (${cur})`, `Electricity (${cur})`, `Other (${cur})`, `Total Cost (${cur})`, `Revenue (${cur})`, `Net Profit/Loss (${cur})`];
    const rows = jobRows.map(({ job: j, summary: s }) => [
      j.jobNumber, j.startDate, formatPlain(s.materialCostCents), formatPlain(j.labourCostCents || 0),
      formatPlain(j.packagingCostCents || 0), formatPlain(j.machineCostCents || 0), formatPlain(j.electricityCostCents || 0),
      formatPlain(j.otherCostCents || 0), formatPlain(s.totalCostCents),
      j.orderRevenueCents ? formatPlain(j.orderRevenueCents) : '',
      s.profitOrLossCents !== null ? formatPlain(s.profitOrLossCents) : '',
    ]);
    downloadCsvFile(`BILLQIVA_Cost_Profit_Report_${todayIsoDate()}.csv`, headers, rows);
  };

  const handleExportCurrent = () => {
    if (reportTab === 'JOBS') exportJobsCsv();
    else if (reportTab === 'STOCK') exportStockCsv();
    else if (reportTab === 'LOSS') exportLossCsv();
    else exportCostCsv();
  };

  const redCount = jobRows.filter((r) => r.summary.statusColor === 'RED').length;
  const greenCount = jobRows.filter((r) => r.summary.statusColor === 'GREEN').length;
  const closedCount = filteredJobs.filter((j) => j.status === 'PCN_CLOSED').length;

  const lowItems = activeItems.filter((i) => i.minStock > 0 && i.currentStock <= i.minStock);
  const totalStockValueCents = activeItems.reduce((a, i) => a + Math.max(0, Math.round(i.currentStock * i.unitCostCents)), 0);
  const byWarehouse = useMemo(() => {
    const map = new Map<string, { count: number; valueCents: number }>();
    activeItems.forEach((i) => {
      const k = i.warehouseName || 'General Store';
      const curWh = map.get(k) || { count: 0, valueCents: 0 };
      curWh.count += 1;
      curWh.valueCents += Math.max(0, Math.round(i.currentStock * i.unitCostCents));
      map.set(k, curWh);
    });
    return Array.from(map.entries());
  }, [activeItems]);

  const floorTotal = jobRows.reduce((a, r) => a + r.lines.reduce((x, l) => x + (l.sweepingLossQty || 0), 0), 0);
  const processTotal = jobRows.reduce((a, r) => a + r.lines.reduce((x, l) => x + (l.processLossQty || 0), 0), 0);
  const sampleTotal = jobRows.reduce((a, r) => a + r.lines.reduce((x, l) => x + (l.sampleQty || 0), 0), 0);
  const damagedTotal = jobRows.reduce((a, r) => a + r.lines.reduce((x, l) => x + (l.damagedQty || 0), 0), 0);
  const grandLoss = floorTotal + processTotal + sampleTotal + damagedTotal;

  const totalCostCents = jobRows.reduce((a, r) => a + r.summary.totalCostCents, 0);
  const totalRevenueCents = filteredJobs.reduce((a, j) => a + (j.orderRevenueCents || 0), 0);
  const pricedRows = jobRows.filter((r) => (r.job.orderRevenueCents || 0) > 0);
  const netPnlCents = pricedRows.reduce((a, r) => a + ((r.job.orderRevenueCents || 0) - r.summary.totalCostCents), 0);

  const tabBtn = (id: 'JOBS' | 'STOCK' | 'LOSS' | 'COST', label: string) => (
    <button
      key={id}
      type="button"
      onClick={() => setReportTab(id)}
      className={reportTab === id ? 'btn btn-primary btn-sm' : 'btn btn-outline btn-sm'}
      style={{ fontWeight: 800 }}
    >
      {label}
    </button>
  );

  return (
    <div className="col" style={{ gap: 14 }}>
      {/* Header + 4 Separate Report Tabs */}
      <div className="card col" style={{ gap: 12 }}>
        <div className="row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
          <div>
            <h3 style={{ margin: 0, fontSize: 18, fontWeight: 900 }}>
              <BarChart3 size={18} style={{ verticalAlign: -3, marginRight: 6 }} />
              {reportTab === 'JOBS' ? 'Job Orders & Variance Report' : reportTab === 'STOCK' ? 'Stock & Warehouse Report' : reportTab === 'LOSS' ? 'Loss & Wastage Report' : 'Cost & Profit Report'}
            </h3>
            <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
              {shop.name} • Switch tabs below to view each report separately
            </div>
          </div>
          <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
            <button
              type="button"
              className="btn btn-primary btn-sm"
              style={{ background: '#059669', borderColor: '#059669' }}
              onClick={handleExportCurrent}
            >
              <Download size={14} /> Export This Report (Excel/CSV)
            </button>
            <button
              type="button"
              className="btn btn-primary btn-sm"
              onClick={() => {
                downloadMultiSheetExcelFile(`BILLQIVA_${shop.name.replace(/[^A-Za-z0-9]+/g, '_')}_All_4_Reports_${todayIsoDate()}.xls`, [
                  {
                    name: '1. Job Report',
                    headers: ['Job No', 'Order Type', 'Status', 'Start Date', 'Planned Qty', 'Unit', 'Allowance %', 'Issued', 'Extra', 'Returned', 'Net Used', 'Variance %', 'Result'],
                    rows: jobRows.map(({ job: j, summary: v }) => [
                      j.jobNumber, j.orderType, j.status.replace(/_/g, ' '), j.startDate, v.baseQty, j.unit, v.allowancePercent,
                      v.issuedQty, v.extraRequestedQty, v.returnedToWarehouseQty, v.netConsumedQty, v.extraUsedPercent, v.statusColor,
                    ]),
                    numericCols: [4, 6, 7, 8, 9, 10, 11],
                  },
                  {
                    name: '2. Stock Report',
                    headers: ['Item Name', 'Code', 'Category', 'Store', 'Stock', 'Unit', 'Min Level', `Unit Cost (${cur})`, `Value (${cur})`],
                    rows: activeItems.map((i) => [
                      i.name, i.code, i.itemType, i.warehouseName || 'General Store', i.currentStock, i.unit, i.minStock,
                      formatPlain(i.unitCostCents), formatPlain(Math.max(0, Math.round(i.currentStock * i.unitCostCents))),
                    ]),
                    numericCols: [4, 6, 7, 8],
                  },
                  {
                    name: '3. Loss & Wastage',
                    headers: ['Job No', 'Start Date', 'Planned Qty', 'Unit', 'Floor Loss', 'Process Loss', 'Samples', 'Damaged', 'Total Loss'],
                    rows: jobRows.map(({ job: j, lines }) => {
                      const fl = lines.reduce((a, l) => a + (l.sweepingLossQty || 0), 0);
                      const pr = lines.reduce((a, l) => a + (l.processLossQty || 0), 0);
                      const sm = lines.reduce((a, l) => a + (l.sampleQty || 0), 0);
                      const dm = lines.reduce((a, l) => a + (l.damagedQty || 0), 0);
                      return [j.jobNumber, j.startDate, j.plannedQty, j.unit, fl, pr, sm, dm, fl + pr + sm + dm];
                    }),
                    numericCols: [2, 4, 5, 6, 7, 8],
                  },
                  {
                    name: '4. Cost & Profit',
                    headers: ['Job No', 'Start Date', `Material (${cur})`, `Labour (${cur})`, `Packaging (${cur})`, `Machine (${cur})`, `Electricity (${cur})`, `Other (${cur})`, `Total Cost (${cur})`, `Revenue (${cur})`, `Profit/Loss (${cur})`],
                    rows: jobRows.map(({ job: j, summary: s }) => [
                      j.jobNumber, j.startDate, formatPlain(s.materialCostCents), formatPlain(j.labourCostCents || 0),
                      formatPlain(j.packagingCostCents || 0), formatPlain(j.machineCostCents || 0), formatPlain(j.electricityCostCents || 0),
                      formatPlain(j.otherCostCents || 0), formatPlain(s.totalCostCents),
                      j.orderRevenueCents ? formatPlain(j.orderRevenueCents) : '',
                      s.profitOrLossCents !== null ? formatPlain(s.profitOrLossCents) : '',
                    ]),
                    numericCols: [2, 3, 4, 5, 6, 7, 8, 9, 10],
                  },
                ]);
              }}
            >
              <Download size={14} /> All 4 Sheets Excel
            </button>
            <button type="button" className="btn btn-outline btn-sm" onClick={() => window.print()}>
              <Printer size={14} /> Print / PDF
            </button>
          </div>
        </div>

        <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
          {tabBtn('JOBS', '1. Job Report')}
          {tabBtn('STOCK', '2. Stock Report')}
          {tabBtn('LOSS', '3. Loss & Wastage')}
          {tabBtn('COST', '4. Cost & Profit')}
        </div>

        {reportTab !== 'STOCK' && (
          <div className="row" style={{ gap: 10, flexWrap: 'wrap', paddingTop: 4, borderTop: '1px solid var(--border)' }}>
            <div>
              <label className="label">From Date</label>
              <input className="input" type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
            </div>
            <div>
              <label className="label">To Date</label>
              <input className="input" type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} />
            </div>
            {(fromDate || toDate) && (
              <button type="button" className="btn btn-outline btn-sm" style={{ alignSelf: 'flex-end' }} onClick={() => { setFromDate(''); setToDate(''); }}>
                Clear Dates
              </button>
            )}
          </div>
        )}
      </div>

      {/* ===== TAB 1: JOB REPORT ===== */}
      {reportTab === 'JOBS' && (
        <>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: 10 }}>
            <div className="card">
              <div style={{ fontSize: 11, fontWeight: 800, color: 'var(--text-subtle)' }}>TOTAL JOBS</div>
              <div className="tnum" style={{ fontSize: 26, fontWeight: 900, color: '#2563eb' }}>{filteredJobs.length}</div>
              <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{closedCount} closed</div>
            </div>
            <div className="card" style={{ background: '#ecfdf5', borderColor: '#a7f3d0' }}>
              <div style={{ fontSize: 11, fontWeight: 800, color: '#047857' }}>ON TARGET (GREEN)</div>
              <div className="tnum" style={{ fontSize: 26, fontWeight: 900, color: '#059669' }}>{greenCount}</div>
              <div style={{ fontSize: 11.5, color: '#047857' }}>Within allowance</div>
            </div>
            <div className="card" style={redCount > 0 ? { background: '#fef2f2', borderColor: '#fecaca' } : undefined}>
              <div style={{ fontSize: 11, fontWeight: 800, color: redCount > 0 ? '#dc2626' : 'var(--text-subtle)' }}>OVER LIMIT (RED)</div>
              <div className="tnum" style={{ fontSize: 26, fontWeight: 900, color: redCount > 0 ? '#dc2626' : '#059669' }}>{redCount}</div>
              <div style={{ fontSize: 11.5, color: redCount > 0 ? '#b91c1c' : 'var(--text-subtle)' }}>Needs attention</div>
            </div>
          </div>

          <div className="card col" style={{ gap: 10 }}>
            <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
              <div style={{ fontWeight: 800, fontSize: 14.5 }}>Job-by-Job Material Usage</div>
              <div className="chip-bar">
                {(['ALL', 'RED', 'GREEN', 'CLOSED'] as const).map((f) => (
                  <button key={f} type="button" className={`chip ${jobFilter === f ? 'active' : ''}`} onClick={() => setJobFilter(f)}>
                    {f === 'ALL' ? 'All' : f === 'RED' ? 'Over Limit' : f === 'GREEN' ? 'On Target' : 'Closed'}
                  </button>
                ))}
              </div>
            </div>
            {jobRows.filter((r) => jobFilter === 'ALL' || (jobFilter === 'CLOSED' ? r.job.status === 'PCN_CLOSED' : r.summary.statusColor === jobFilter)).length === 0 ? (
              <div style={{ padding: 24, textAlign: 'center', color: 'var(--text-subtle)' }}>No jobs match this filter.</div>
            ) : (
              jobRows
                .filter((r) => jobFilter === 'ALL' || (jobFilter === 'CLOSED' ? r.job.status === 'PCN_CLOSED' : r.summary.statusColor === jobFilter))
                .map(({ job: j, summary: v }) => {
                  const limit = v.baseQty * (1 + v.allowancePercent / 100);
                  const pct = limit > 0 ? Math.min(100, Math.round((v.netConsumedQty / limit) * 100)) : 0;
                  const ink = v.statusColor === 'RED' ? '#dc2626' : v.statusColor === 'GREEN' ? '#059669' : '#2563eb';
                  return (
                    <div key={j.id} style={{ padding: 12, borderRadius: 12, border: `1px solid ${v.statusColor === 'RED' ? '#fca5a5' : 'var(--border)'}`, background: 'var(--bg-soft)', display: 'flex', flexDirection: 'column', gap: 8 }}>
                      <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                        <div>
                          <strong style={{ fontSize: 15 }}>Job #{j.jobNumber}</strong>
                          <span style={{ fontSize: 12, color: 'var(--text-subtle)', marginLeft: 8 }}>{j.orderType} • {j.status.replace(/_/g, ' ')} • {j.startDate}</span>
                        </div>
                        <span className="badge" style={{ background: ink, color: '#fff', fontWeight: 800 }}>
                          {v.statusColor === 'RED' ? `OVER +${v.extraUsedPercent}%` : v.statusColor === 'GREEN' ? `OK ${v.extraUsedPercent}%` : 'OPEN'}
                        </span>
                      </div>
                      {v.baseQty > 0 && (
                        <div style={{ height: 8, borderRadius: 99, background: 'rgba(15,23,42,0.08)', overflow: 'hidden' }}>
                          <div style={{ height: '100%', width: `${pct}%`, background: ink, borderRadius: 99 }} />
                        </div>
                      )}
                      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(110px, 1fr))', gap: 8, fontSize: 12.5 }}>
                        <div><span style={{ color: 'var(--text-subtle)' }}>Planned:</span> <strong>{formatQty(v.baseQty)} {j.unit}</strong></div>
                        <div><span style={{ color: 'var(--text-subtle)' }}>Issued:</span> <strong>{formatQty(v.issuedQty + v.extraRequestedQty)} {j.unit}</strong></div>
                        <div><span style={{ color: 'var(--text-subtle)' }}>Returned:</span> <strong>{formatQty(v.returnedToWarehouseQty)} {j.unit}</strong></div>
                        <div><span style={{ color: 'var(--text-subtle)' }}>Net Used:</span> <strong style={{ color: ink }}>{formatQty(v.netConsumedQty)} {j.unit}</strong></div>
                      </div>
                    </div>
                  );
                })
            )}
          </div>
        </>
      )}

      {/* ===== TAB 2: STOCK REPORT ===== */}
      {reportTab === 'STOCK' && (
        <>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: 10 }}>
            <div className="card">
              <div style={{ fontSize: 11, fontWeight: 800, color: 'var(--text-subtle)' }}>STOCK ITEMS</div>
              <div className="tnum" style={{ fontSize: 26, fontWeight: 900, color: '#2563eb' }}>{activeItems.length}</div>
              <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{byWarehouse.length} store(s)</div>
            </div>
            <div className="card" style={lowItems.length > 0 ? { background: '#fef2f2', borderColor: '#fecaca' } : { background: '#ecfdf5', borderColor: '#a7f3d0' }}>
              <div style={{ fontSize: 11, fontWeight: 800, color: lowItems.length > 0 ? '#dc2626' : '#047857' }}>LOW STOCK ALERTS</div>
              <div className="tnum" style={{ fontSize: 26, fontWeight: 900, color: lowItems.length > 0 ? '#dc2626' : '#059669' }}>{lowItems.length}</div>
              <div style={{ fontSize: 11.5, color: lowItems.length > 0 ? '#b91c1c' : '#047857' }}>{lowItems.length > 0 ? 'Reorder needed' : 'All healthy'}</div>
            </div>
            <div className="card">
              <div style={{ fontSize: 11, fontWeight: 800, color: 'var(--text-subtle)' }}>TOTAL STOCK VALUE</div>
              <div className="tnum" style={{ fontSize: 22, fontWeight: 900, color: '#0f766e', marginTop: 4 }}>{formatMoney(totalStockValueCents, cur)}</div>
              <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>Across all stores</div>
            </div>
          </div>

          {byWarehouse.length > 1 && (
            <div className="card col" style={{ gap: 8 }}>
              <div style={{ fontWeight: 800, fontSize: 14 }}>Warehouse / Store Totals</div>
              <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(180px, 1fr))', gap: 8 }}>
                {byWarehouse.map(([wh, info]) => (
                  <div key={wh} style={{ padding: '10px 12px', borderRadius: 10, background: 'var(--bg-soft)', border: '1px solid var(--border)' }}>
                    <div style={{ fontWeight: 800, fontSize: 13.5 }}>{wh}</div>
                    <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>{info.count} items • <strong style={{ color: '#2563eb' }}>{formatMoney(info.valueCents, cur)}</strong></div>
                  </div>
                ))}
              </div>
            </div>
          )}

          <div className="card col" style={{ gap: 10 }}>
            <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
              <div style={{ fontWeight: 800, fontSize: 14.5 }}>Stock Balances</div>
              <div className="chip-bar">
                <button type="button" className={`chip ${!lowStockOnly ? 'active' : ''}`} onClick={() => setLowStockOnly(false)}>All Items ({activeItems.length})</button>
                <button type="button" className={`chip ${lowStockOnly ? 'active' : ''}`} onClick={() => setLowStockOnly(true)}>Low Stock ({lowItems.length})</button>
              </div>
            </div>
            {(lowStockOnly ? lowItems : activeItems).length === 0 ? (
              <div style={{ padding: 24, textAlign: 'center', color: 'var(--text-subtle)' }}>
                {lowStockOnly ? 'No low-stock items right now.' : 'No stock items added yet.'}
              </div>
            ) : (
              (lowStockOnly ? lowItems : activeItems).map((i) => {
                const low = i.minStock > 0 && i.currentStock <= i.minStock;
                const ink = low ? '#dc2626' : '#059669';
                const valCents = Math.max(0, Math.round(i.currentStock * i.unitCostCents));
                const pct = i.minStock > 0 ? Math.min(100, Math.round((i.currentStock / (i.minStock * 2)) * 100)) : 100;
                return (
                  <div key={i.id} style={{ padding: 12, borderRadius: 12, border: `1px solid ${low ? '#fca5a5' : 'var(--border)'}`, background: 'var(--bg-soft)', display: 'flex', flexDirection: 'column', gap: 6 }}>
                    <div className="row-between" style={{ gap: 8, flexWrap: 'wrap' }}>
                      <div>
                        <strong style={{ fontSize: 14.5 }}>{i.name}</strong>
                        <span style={{ fontSize: 12, color: 'var(--text-subtle)', marginLeft: 8 }}>{i.itemType} • {i.warehouseName || 'General Store'}</span>
                      </div>
                      <div style={{ textAlign: 'right' }}>
                        <strong style={{ fontSize: 15, color: ink }}>{formatQty(i.currentStock)} {i.unit}</strong>
                        {valCents > 0 && <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{formatMoney(valCents, cur)}</div>}
                      </div>
                    </div>
                    {i.minStock > 0 && (
                      <>
                        <div style={{ height: 6, borderRadius: 99, background: 'rgba(15,23,42,0.08)', overflow: 'hidden' }}>
                          <div style={{ height: '100%', width: `${pct}%`, background: ink, borderRadius: 99 }} />
                        </div>
                        <div style={{ fontSize: 11.5, color: low ? '#dc2626' : 'var(--text-subtle)', fontWeight: low ? 700 : 400 }}>
                          Min reorder level: {formatQty(i.minStock)} {i.unit}{low ? ' • LOW STOCK ALERT' : ''}
                        </div>
                      </>
                    )}
                  </div>
                );
              })
            )}
          </div>
        </>
      )}

      {/* ===== TAB 3: LOSS & WASTAGE REPORT ===== */}
      {reportTab === 'LOSS' && (
        <>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(150px, 1fr))', gap: 10 }}>
            <div className="card" style={{ background: '#fffbeb', borderColor: '#fde68a' }}>
              <div style={{ fontSize: 11, fontWeight: 800, color: '#b45309' }}>TOTAL LOSS</div>
              <div className="tnum" style={{ fontSize: 26, fontWeight: 900, color: '#d97706' }}>{formatQty(grandLoss)}</div>
            </div>
            <div className="card">
              <div style={{ fontSize: 11, fontWeight: 800, color: 'var(--text-subtle)' }}>FLOOR LOSS</div>
              <div className="tnum" style={{ fontSize: 24, fontWeight: 900 }}>{formatQty(floorTotal)}</div>
            </div>
            <div className="card">
              <div style={{ fontSize: 11, fontWeight: 800, color: 'var(--text-subtle)' }}>PROCESS LOSS</div>
              <div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#dc2626' }}>{formatQty(processTotal)}</div>
            </div>
            <div className="card">
              <div style={{ fontSize: 11, fontWeight: 800, color: 'var(--text-subtle)' }}>SAMPLES &amp; DAMAGED</div>
              <div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#7c3aed' }}>{formatQty(sampleTotal + damagedTotal)}</div>
              <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>Sample {formatQty(sampleTotal)} • Dmg {formatQty(damagedTotal)}</div>
            </div>
          </div>

          <div className="card col" style={{ gap: 10 }}>
            <div style={{ fontWeight: 800, fontSize: 14.5 }}>Job-Wise Loss &amp; Sample Breakdown</div>
            {jobRows.filter((r) => r.lines.some((l) => (l.sweepingLossQty || 0) + (l.processLossQty || 0) + (l.sampleQty || 0) + (l.damagedQty || 0) > 0)).length === 0 ? (
              <div style={{ padding: 24, textAlign: 'center', color: 'var(--text-subtle)' }}>No loss, samples, or damage recorded in this range.</div>
            ) : (
              jobRows
                .filter((r) => r.lines.some((l) => (l.sweepingLossQty || 0) + (l.processLossQty || 0) + (l.sampleQty || 0) + (l.damagedQty || 0) > 0))
                .map(({ job: j, lines }) => {
                  const fl = lines.reduce((a, l) => a + (l.sweepingLossQty || 0), 0);
                  const pr = lines.reduce((a, l) => a + (l.processLossQty || 0), 0);
                  const sm = lines.reduce((a, l) => a + (l.sampleQty || 0), 0);
                  const dm = lines.reduce((a, l) => a + (l.damagedQty || 0), 0);
                  const tot = fl + pr + sm + dm;
                  const pct = j.plannedQty > 0 ? ((tot / j.plannedQty) * 100).toFixed(1) : '0.0';
                  return (
                    <div key={j.id} style={{ padding: 12, borderRadius: 12, border: '1px solid var(--border)', background: 'var(--bg-soft)', display: 'flex', flexDirection: 'column', gap: 8 }}>
                      <div className="row-between">
                        <strong style={{ fontSize: 14.5 }}>Job #{j.jobNumber}</strong>
                        <span className="badge" style={{ background: '#fef3c7', color: '#b45309', fontWeight: 800 }}>{formatQty(tot)} {j.unit} ({pct}%)</span>
                      </div>
                      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(4, minmax(0, 1fr))', gap: 8, fontSize: 12.5 }}>
                        <div><span style={{ color: 'var(--text-subtle)' }}>Floor:</span> <strong>{formatQty(fl)}</strong></div>
                        <div><span style={{ color: 'var(--text-subtle)' }}>Process:</span> <strong>{formatQty(pr)}</strong></div>
                        <div><span style={{ color: 'var(--text-subtle)' }}>Samples:</span> <strong>{formatQty(sm)}</strong></div>
                        <div><span style={{ color: 'var(--text-subtle)' }}>Damaged:</span> <strong>{formatQty(dm)}</strong></div>
                      </div>
                    </div>
                  );
                })
            )}
          </div>
        </>
      )}

      {/* ===== TAB 4: COST & PROFIT REPORT ===== */}
      {reportTab === 'COST' && (
        <>
          <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(165px, 1fr))', gap: 10 }}>
            <div className="card">
              <div style={{ fontSize: 11, fontWeight: 800, color: 'var(--text-subtle)' }}>TOTAL PRODUCTION COST</div>
              <div className="tnum" style={{ fontSize: 22, fontWeight: 900, color: '#2563eb', marginTop: 4 }}>{formatMoney(totalCostCents, cur)}</div>
              <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{filteredJobs.length} job(s)</div>
            </div>
            <div className="card">
              <div style={{ fontSize: 11, fontWeight: 800, color: 'var(--text-subtle)' }}>TOTAL REVENUE</div>
              <div className="tnum" style={{ fontSize: 22, fontWeight: 900, color: '#0f766e', marginTop: 4 }}>{formatMoney(totalRevenueCents, cur)}</div>
              <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>{pricedRows.length} job(s) priced</div>
            </div>
            {pricedRows.length > 0 && (
              <div className="card" style={{ background: netPnlCents >= 0 ? '#ecfdf5' : '#fef2f2', borderColor: netPnlCents >= 0 ? '#a7f3d0' : '#fecaca' }}>
                <div style={{ fontSize: 11, fontWeight: 800, color: netPnlCents >= 0 ? '#047857' : '#dc2626' }}>
                  {netPnlCents >= 0 ? 'NET PROFIT' : 'NET LOSS'}
                </div>
                <div className="tnum" style={{ fontSize: 22, fontWeight: 900, color: netPnlCents >= 0 ? '#059669' : '#dc2626', marginTop: 4 }}>
                  {formatMoney(Math.abs(netPnlCents), cur)}
                </div>
                <div style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>On priced jobs only</div>
              </div>
            )}
          </div>

          <div className="card col" style={{ gap: 10 }}>
            <div style={{ fontWeight: 800, fontSize: 14.5 }}>Job-Wise Cost &amp; Profit Breakdown</div>
            {jobRows.length === 0 ? (
              <div style={{ padding: 24, textAlign: 'center', color: 'var(--text-subtle)' }}>No job cost records in this date range.</div>
            ) : (
              jobRows.map(({ job: j, summary: s }) => {
                const overheads = (j.labourCostCents || 0) + (j.packagingCostCents || 0) + (j.machineCostCents || 0) + (j.electricityCostCents || 0) + (j.otherCostCents || 0);
                return (
                  <div key={j.id} style={{ padding: 12, borderRadius: 12, border: '1px solid var(--border)', background: 'var(--bg-soft)', display: 'flex', flexDirection: 'column', gap: 8 }}>
                    <div className="row-between" style={{ flexWrap: 'wrap', gap: 8 }}>
                      <div>
                        <strong style={{ fontSize: 15 }}>Job #{j.jobNumber}</strong>
                        <span style={{ fontSize: 12, color: 'var(--text-subtle)', marginLeft: 8 }}>{j.orderType} • {j.startDate}</span>
                      </div>
                      <strong style={{ fontSize: 15, color: '#2563eb' }}>{formatMoney(s.totalCostCents, cur)}</strong>
                    </div>
                    <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(120px, 1fr))', gap: 8, fontSize: 12.5 }}>
                      <div><span style={{ color: 'var(--text-subtle)' }}>Material:</span> <strong>{formatMoney(s.materialCostCents, cur)}</strong></div>
                      <div><span style={{ color: 'var(--text-subtle)' }}>Overheads:</span> <strong>{formatMoney(overheads, cur)}</strong></div>
                      <div><span style={{ color: 'var(--text-subtle)' }}>Cost / {j.unit}:</span> <strong>{formatMoney(s.costPerUnitCents, cur)}</strong></div>
                    </div>
                    {s.profitOrLossCents !== null && (
                      <div
                        className="row-between"
                        style={{
                          padding: '7px 10px',
                          borderRadius: 8,
                          background: s.profitOrLossCents >= 0 ? '#ecfdf5' : '#fef2f2',
                          color: s.profitOrLossCents >= 0 ? '#047857' : '#dc2626',
                          fontSize: 12.5,
                          fontWeight: 800,
                        }}
                      >
                        <span>Revenue: {formatMoney(j.orderRevenueCents || 0, cur)}</span>
                        <span>{s.profitOrLossCents >= 0 ? 'Profit' : 'Loss'}: {formatMoney(Math.abs(s.profitOrLossCents), cur)}</span>
                      </div>
                    )}
                  </div>
                );
              })
            )}
          </div>
        </>
      )}
    </div>
  );
};
