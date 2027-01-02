import React, { useMemo, useState } from 'react';
import { BarChart3, Download, FileSpreadsheet, Printer } from 'lucide-react';
import type { ShopDoc } from '../types';
import type { ErpSettingsDoc } from '../erpTypes';
import {
  computeJobVarianceSummary,
  formatOrderStatusLabel,
  isOrderClosedStatus,
  todayIsoDate,
  type ErpInventoryItemDoc,
  type ErpJobLineDoc,
  type ErpJobOrderDoc,
  type ErpStockTxnDoc,
} from '../erpOpsTypes';
import { downloadEnterpriseXlsx, type XlsxSheetSpec } from '../erpExcelExport';
import { formatMoney, formatPlain, formatQty } from '../utils';

export type ReportCategoryKey = 'ORDERS' | 'INVENTORY' | 'MATERIALS' | 'PRODUCTION' | 'QUALITY' | 'WASTAGE' | 'FINANCE';

interface Props {
  shop: ShopDoc;
  settings: ErpSettingsDoc | null;
  jobOrders: ErpJobOrderDoc[];
  jobLines: ErpJobLineDoc[];
  items: ErpInventoryItemDoc[];
  stockTxns: ErpStockTxnDoc[];
  onNotify: (msg: string) => void;
}

const REPORT_CATEGORIES: { key: ReportCategoryKey; code: string; label: string; desc: string }[] = [
  { key: 'ORDERS', code: 'A', label: 'Order Reports', desc: 'Order summary, pending & completed status, progress and material variance.' },
  { key: 'INVENTORY', code: 'B', label: 'Inventory Reports', desc: 'Current stock balances, low-stock alerts, warehouse totals and stock valuation.' },
  { key: 'MATERIALS', code: 'C', label: 'Material Reports', desc: 'Material requests, receiving, issues, extra usage, damaged and warehouse returns.' },
  { key: 'PRODUCTION', code: 'D', label: 'Production Reports', desc: 'Daily & monthly output, planned vs actual progress, rejected units and efficiency.' },
  { key: 'QUALITY', code: 'E', label: 'Quality Reports', desc: 'Inspection results, approved vs rejected/rework quantities and quality issues.' },
  { key: 'WASTAGE', code: 'F', label: 'Wastage Reports', desc: 'Floor loss, process loss, samples, damaged items, extra usage % and returns.' },
  { key: 'FINANCE', code: 'G', label: 'Financial Reports', desc: 'Order-wise production cost, overheads, cost per unit and gross profit/loss analysis.' },
];

export const ErpReportsCenter: React.FC<Props> = ({
  shop,
  settings,
  jobOrders,
  jobLines,
  items,
  stockTxns,
  onNotify,
}) => {
  const cur = settings?.currency || shop.currency || 'LKR';
  const [cat, setCat] = useState<ReportCategoryKey>('ORDERS');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');
  const [orderFilter, setOrderFilter] = useState('');
  const [warehouseFilter, setWarehouseFilter] = useState('');
  const [subFilter, setSubFilter] = useState('ALL');

  const activeItems = useMemo(() => items.filter((i) => !i.isArchived), [items]);
  const warehouses = useMemo(
    () => Array.from(new Set(activeItems.map((i) => i.warehouseName || 'General Warehouse'))).sort(),
    [activeItems]
  );

  const filteredOrders = useMemo(
    () =>
      jobOrders.filter((j) => {
        if (fromDate && j.startDate && j.startDate < fromDate) return false;
        if (toDate && j.startDate && j.startDate > toDate) return false;
        if (orderFilter && j.id !== orderFilter) return false;
        return true;
      }),
    [jobOrders, fromDate, toDate, orderFilter]
  );

  const orderRows = useMemo(
    () =>
      filteredOrders.map((j) => {
        const lines = jobLines.filter((l) => l.jobOrderId === j.id);
        return { job: j, lines, summary: computeJobVarianceSummary(j, lines) };
      }),
    [filteredOrders, jobLines]
  );

  const filteredItems = useMemo(
    () =>
      activeItems.filter((i) => {
        if (warehouseFilter && (i.warehouseName || 'General Warehouse') !== warehouseFilter) return false;
        if (cat === 'INVENTORY' && subFilter === 'LOW') return i.minStock > 0 && i.currentStock <= i.minStock;
        return true;
      }),
    [activeItems, warehouseFilter, cat, subFilter]
  );

  const filteredMaterialLines = useMemo(
    () =>
      jobLines
        .filter((l) => l.lineCategory === 'MATERIAL' || l.lineCategory === 'BATCH_INPUT')
        .filter((l) => {
          if (fromDate && l.eventDate && l.eventDate < fromDate) return false;
          if (toDate && l.eventDate && l.eventDate > toDate) return false;
          if (orderFilter && l.jobOrderId !== orderFilter) return false;
          if (warehouseFilter && (l.warehouseName || 'General Warehouse') !== warehouseFilter) return false;
          if (cat === 'MATERIALS' && subFilter !== 'ALL' && l.stage !== subFilter) return false;
          return true;
        })
        .sort((a, b) => (b.eventDate || '').localeCompare(a.eventDate || '')),
    [jobLines, fromDate, toDate, orderFilter, warehouseFilter, cat, subFilter]
  );

  const filteredQcLines = useMemo(
    () =>
      jobLines
        .filter((l) => l.lineCategory === 'QUALITY_CHECK')
        .filter((l) => {
          if (fromDate && l.eventDate && l.eventDate < fromDate) return false;
          if (toDate && l.eventDate && l.eventDate > toDate) return false;
          if (orderFilter && l.jobOrderId !== orderFilter) return false;
          return true;
        })
        .sort((a, b) => (b.eventDate || '').localeCompare(a.eventDate || '')),
    [jobLines, fromDate, toDate, orderFilter]
  );

  // ===== BUILD ENTERPRISE XLSX SHEETS =====
  const buildSheet = (key: ReportCategoryKey): XlsxSheetSpec => {
    const today = todayIsoDate();
    if (key === 'ORDERS') {
      const sumPlanned = orderRows.reduce((a, r) => a + r.summary.baseQty, 0);
      const sumIssued = orderRows.reduce((a, r) => a + r.summary.issuedQty, 0);
      const sumExtra = orderRows.reduce((a, r) => a + r.summary.extraRequestedQty, 0);
      const sumRet = orderRows.reduce((a, r) => a + r.summary.returnedToWarehouseQty, 0);
      const sumNet = orderRows.reduce((a, r) => a + r.summary.netConsumedQty, 0);
      return {
        name: 'A. Order Reports',
        titleBanner: `${shop.name} — Order Summary & Variance Report`,
        subtitleBanner: `Generated: ${today}   |   Orders: ${orderRows.length}`,
        headers: ['Order No', 'Customer / Ref', 'Order Type', 'Status', 'Start Date', 'Planned Qty', 'Unit', 'Allow %', 'Issued', 'Extra', 'Returned', 'Net Used', 'Variance %', 'Result'],
        rows: orderRows.map(({ job: j, summary: v }) => [
          j.jobNumber, j.customerOrRef || '-', j.orderType, formatOrderStatusLabel(j.status), j.startDate,
          v.baseQty, j.unit, v.allowancePercent, v.issuedQty, v.extraRequestedQty,
          v.returnedToWarehouseQty, v.netConsumedQty, v.extraUsedPercent,
          v.statusColor === 'RED' ? 'OVER LIMIT' : v.statusColor === 'GREEN' ? 'ON TARGET' : 'PENDING',
        ]),
        numericColumns: [5, 7, 8, 9, 10, 11, 12],
        sumFormulaColumns: [5, 8, 9, 10, 11],
        footerRow: [`TOTAL (${orderRows.length})`, '', '', '', '', sumPlanned, '', '', sumIssued, sumExtra, sumRet, sumNet, '', ''],
      };
    }
    if (key === 'INVENTORY') {
      const sumQty = filteredItems.reduce((a, i) => a + i.currentStock, 0);
      const sumVal = filteredItems.reduce((a, i) => a + Math.max(0, Math.round(i.currentStock * i.unitCostCents)), 0);
      return {
        name: 'B. Inventory Reports',
        titleBanner: `${shop.name} — Inventory Balances & Stock Valuation`,
        subtitleBanner: `Generated: ${today}   |   Items: ${filteredItems.length}   |   Currency: ${cur}`,
        headers: ['Code', 'Item Name', 'Category', 'Warehouse', 'Current Stock', 'Unit', 'Min Level', 'Status', `Unit Cost (${cur})`, `Stock Value (${cur})`],
        rows: filteredItems.map((i) => {
          const low = i.minStock > 0 && i.currentStock <= i.minStock;
          const valC = Math.max(0, Math.round(i.currentStock * i.unitCostCents));
          return [i.code || '-', i.name, i.itemType, i.warehouseName || 'General Warehouse', i.currentStock, i.unit, i.minStock, low ? 'LOW STOCK' : 'OK', formatPlain(i.unitCostCents), formatPlain(valC)];
        }),
        numericColumns: [4, 6],
        currencyColumns: [8, 9],
        sumFormulaColumns: [4, 9],
        footerRow: [`TOTAL (${filteredItems.length})`, '', '', '', sumQty, '', '', '', '', formatPlain(sumVal)],
      };
    }
    if (key === 'MATERIALS') {
      const sumQty = filteredMaterialLines.reduce((a, l) => a + l.qty, 0);
      const sumRet = filteredMaterialLines.reduce((a, l) => a + l.returnQty, 0);
      const sumVal = filteredMaterialLines.reduce((a, l) => a + Math.max(0, Math.round(l.qty * l.unitCostCents)), 0);
      return {
        name: 'C. Material Reports',
        titleBanner: `${shop.name} — Material Transactions (Requests, Receiving, Issues & Returns)`,
        subtitleBanner: `Generated: ${today}   |   Transactions: ${filteredMaterialLines.length}`,
        headers: ['Date', 'Order No', 'Transaction', 'Material', 'Qty', 'Return Qty', 'Unit', 'Warehouse', 'Approval', `Value (${cur})`, 'Employee', 'Remarks'],
        rows: filteredMaterialLines.map((l) => [
          l.eventDate, l.jobNumber || '-', l.stage.replace(/_/g, ' '), l.itemName,
          l.qty, l.returnQty, l.unit, l.warehouseName || '-', l.approvalStatus,
          formatPlain(Math.max(0, Math.round(l.qty * l.unitCostCents))), l.performedBy || '-', l.remarks || '',
        ]),
        numericColumns: [4, 5],
        currencyColumns: [9],
        sumFormulaColumns: [4, 5, 9],
        footerRow: [`TOTAL (${filteredMaterialLines.length})`, '', '', '', sumQty, sumRet, '', '', '', formatPlain(sumVal), '', ''],
      };
    }
    if (key === 'PRODUCTION') {
      const sumPlan = orderRows.reduce((a, r) => a + r.job.plannedQty, 0);
      const sumGood = orderRows.reduce((a, r) => a + r.summary.producedQty, 0);
      const sumRej = orderRows.reduce((a, r) => a + r.summary.rejectedOutputQty, 0);
      const sumRem = orderRows.reduce((a, r) => a + Math.max(0, r.job.plannedQty - r.summary.producedQty), 0);
      return {
        name: 'D. Production Reports',
        titleBanner: `${shop.name} — Production Planned vs Actual & Efficiency Report`,
        subtitleBanner: `Generated: ${today}   |   Orders: ${orderRows.length}`,
        headers: ['Order No', 'Product / Batch', 'Line / Area', 'Start Date', 'Planned Qty', 'Actual Good', 'Rejected', 'Remaining', 'Unit', 'Efficiency %', 'Status'],
        rows: orderRows.map(({ job: j, summary: v }) => [
          j.jobNumber, j.batchOrBlendName || j.orderType, j.productionAreaName || '-', j.startDate,
          j.plannedQty, v.producedQty, v.rejectedOutputQty, Math.max(0, j.plannedQty - v.producedQty),
          j.unit, v.efficiencyPercent, formatOrderStatusLabel(j.status),
        ]),
        numericColumns: [4, 5, 6, 7, 9],
        sumFormulaColumns: [4, 5, 6, 7],
        footerRow: ['TOTAL', '', '', '', sumPlan, sumGood, sumRej, sumRem, '', '', ''],
      };
    }
    if (key === 'QUALITY') {
      const sumApp = filteredQcLines.reduce((a, l) => a + l.approvedQty, 0);
      const sumRej = filteredQcLines.reduce((a, l) => a + l.rejectedQty, 0);
      return {
        name: 'E. Quality Reports',
        titleBanner: `${shop.name} — Quality Control Inspections, Rejections & Rework`,
        subtitleBanner: `Generated: ${today}   |   Inspections: ${filteredQcLines.length}`,
        headers: ['Date', 'Order No', 'Stage', 'Item / Product', 'Approved Qty', 'Rejected / Rework', 'Unit', 'Result', 'Inspector', 'Notes'],
        rows: filteredQcLines.map((l) => {
          const result = l.approvalStatus === 'REJECTED' || l.rejectedQty > 0 ? 'FAILED' : l.approvalStatus === 'PENDING' ? 'PENDING' : 'PASSED';
          return [l.eventDate, l.jobNumber || '-', l.batchRef || 'Inspection', l.itemName, l.approvedQty, l.rejectedQty, l.unit, result, l.performedBy || '-', l.remarks || ''];
        }),
        numericColumns: [4, 5],
        sumFormulaColumns: [4, 5],
        footerRow: [`TOTAL (${filteredQcLines.length})`, '', '', '', sumApp, sumRej, '', '', '', ''],
      };
    }
    if (key === 'WASTAGE') {
      let sFl = 0; let sPr = 0; let sSm = 0; let sDm = 0; let sRet = 0;
      const rows = orderRows.map(({ job: j, lines }) => {
        const fl = lines.reduce((a, l) => a + (l.sweepingLossQty || 0), 0);
        const pr = lines.reduce((a, l) => a + (l.processLossQty || 0), 0);
        const sm = lines.reduce((a, l) => a + (l.sampleQty || 0), 0);
        const dm = lines.reduce((a, l) => a + (l.damagedQty || 0), 0);
        const ret = lines.reduce((a, l) => a + (l.stage === 'RETURN_TO_WAREHOUSE' ? (l.returnQty > 0 ? l.returnQty : l.qty) : (l.returnQty || 0)), 0);
        const tot = fl + pr + sm + dm;
        sFl += fl; sPr += pr; sSm += sm; sDm += dm; sRet += ret;
        const pct = j.plannedQty > 0 ? Math.round((tot / j.plannedQty) * 1000) / 10 : 0;
        const flag = pct > j.allowancePercent + 0.01 ? 'OVER LIMIT' : tot > 0 ? 'ATTENTION' : 'OK';
        return [j.jobNumber, j.startDate, j.plannedQty, j.unit, fl, pr, sm, dm, tot, ret, pct, flag];
      });
      return {
        name: 'F. Wastage Reports',
        titleBanner: `${shop.name} — Material Wastage, Production Loss & Returns`,
        subtitleBanner: `Generated: ${today}   |   Orders: ${orderRows.length}`,
        headers: ['Order No', 'Start Date', 'Planned Qty', 'Unit', 'Floor Loss', 'Process Loss', 'Samples', 'Damaged', 'Total Loss', 'Returned', 'Loss %', 'Status'],
        rows,
        numericColumns: [2, 4, 5, 6, 7, 8, 9, 10],
        sumFormulaColumns: [4, 5, 6, 7, 8, 9],
        footerRow: ['TOTAL', '', '', '', sFl, sPr, sSm, sDm, sFl + sPr + sSm + sDm, sRet, '', ''],
      };
    }
    // FINANCE
    let sMat = 0; let sLab = 0; let sPkg = 0; let sMac = 0; let sElec = 0; let sOth = 0; let sTot = 0; let sRev = 0; let sPnl = 0;
    const rows = orderRows.map(({ job: j, summary: s }) => {
      sMat += s.materialCostCents; sLab += j.labourCostCents || 0; sPkg += j.packagingCostCents || 0;
      sMac += j.machineCostCents || 0; sElec += j.electricityCostCents || 0; sOth += j.otherCostCents || 0;
      sTot += s.totalCostCents; sRev += j.orderRevenueCents || 0;
      if (s.profitOrLossCents !== null) sPnl += s.profitOrLossCents;
      return [
        j.jobNumber, j.customerOrRef || j.orderType, j.startDate,
        formatPlain(s.materialCostCents), formatPlain(j.labourCostCents || 0), formatPlain(j.packagingCostCents || 0),
        formatPlain(j.machineCostCents || 0), formatPlain(j.electricityCostCents || 0), formatPlain(j.otherCostCents || 0),
        formatPlain(s.totalCostCents), formatPlain(s.costPerUnitCents),
        j.orderRevenueCents ? formatPlain(j.orderRevenueCents) : '',
        s.profitOrLossCents !== null ? formatPlain(s.profitOrLossCents) : '',
        s.profitOrLossCents === null ? 'PENDING' : s.profitOrLossCents >= 0 ? 'OK' : 'LOSS',
      ];
    });
    return {
      name: 'G. Financial Reports',
      titleBanner: `${shop.name} — Production Costing, Cost/Unit & Gross Profit/Loss`,
      subtitleBanner: `Generated: ${today}   |   Currency: ${cur}   |   P&L calculated only on orders with Sales Value entered`,
      headers: ['Order No', 'Customer / Type', 'Date', 'Material', 'Labour', 'Packaging', 'Machine', 'Electricity', 'Other', 'Total Cost', 'Cost / Unit', 'Sales Value', 'Gross Profit/Loss', 'Basis'],
      rows,
      currencyColumns: [3, 4, 5, 6, 7, 8, 9, 10, 11, 12],
      sumFormulaColumns: [3, 4, 5, 6, 7, 8, 9, 11, 12],
      footerRow: ['TOTAL', '', '', formatPlain(sMat), formatPlain(sLab), formatPlain(sPkg), formatPlain(sMac), formatPlain(sElec), formatPlain(sOth), formatPlain(sTot), '', formatPlain(sRev), formatPlain(sPnl), ''],
    };
  };

  const buildExecutiveSummarySheet = (): XlsxSheetSpec => {
    const lowStock = activeItems.filter((i) => i.minStock > 0 && i.currentStock <= i.minStock).length;
    const stockVal = activeItems.reduce((a, i) => a + Math.max(0, Math.round(i.currentStock * i.unitCostCents)), 0);
    const overLimit = orderRows.filter((r) => r.summary.statusColor === 'RED').length;
    const totalProduced = orderRows.reduce((a, r) => a + r.summary.producedQty, 0);
    const totalLoss = jobLines.reduce((a, l) => a + (l.sweepingLossQty || 0) + (l.processLossQty || 0) + (l.sampleQty || 0) + (l.damagedQty || 0), 0);
    const totalCost = orderRows.reduce((a, r) => a + r.summary.totalCostCents, 0);
    const totalRev = filteredOrders.reduce((a, j) => a + (j.orderRevenueCents || 0), 0);
    const priced = orderRows.filter((r) => (r.job.orderRevenueCents || 0) > 0);
    const grossPnl = priced.reduce((a, r) => a + ((r.job.orderRevenueCents || 0) - r.summary.totalCostCents), 0);
    return {
      name: '0. Executive Summary',
      titleBanner: `${shop.name} — Manufacturing ERP Executive Workbook`,
      subtitleBanner: `Generated: ${todayIsoDate()}   |   Currency: ${cur}   |   7 Detailed Category Sheets Included`,
      headers: ['Report Category', 'Key Metric', 'Value', 'Status / Notes'],
      rows: [
        ['A. Orders', 'Total Orders', orderRows.length, `${orderRows.filter((r) => !isOrderClosedStatus(r.job.status)).length} active`],
        ['A. Orders', 'Variance Alerts', overLimit, overLimit > 0 ? 'OVER LIMIT' : 'ON TARGET'],
        ['B. Inventory', 'Active Stock Items', activeItems.length, lowStock > 0 ? 'LOW STOCK' : 'OK'],
        ['B. Inventory', `Total Stock Valuation (${cur})`, formatPlain(stockVal), `${warehouses.length} warehouse(s)`],
        ['C. Materials', 'Material Transactions', filteredMaterialLines.length, 'Requests, receiving, issues & returns'],
        ['D. Production', 'Total Good Output', formatQty(totalProduced), `${orderRows.length} production order(s)`],
        ['E. Quality Control', 'Inspections Logged', filteredQcLines.length, filteredQcLines.some((l) => l.rejectedQty > 0) ? 'FAILED' : 'PASSED'],
        ['F. Wastage & Loss', 'Total Wastage & Samples', formatQty(totalLoss), 'Floor + process + samples + damaged'],
        ['G. Finance', `Total Production Cost (${cur})`, formatPlain(totalCost), 'Materials + overheads'],
        ['G. Finance', `Gross Profit / Loss (${cur})`, priced.length > 0 ? formatPlain(grossPnl) : 'Not calculated', priced.length === 0 ? 'Enter sales value to calculate' : grossPnl >= 0 ? 'OK' : 'LOSS'],
      ],
      autoFilter: false,
    };
  };

  const handleDownloadThisExcel = () => {
    const sheet = buildSheet(cat);
    const safeShop = shop.name.replace(/[^A-Za-z0-9]+/g, '_') || 'Company';
    downloadEnterpriseXlsx(`BILLQIVA_${safeShop}_${cat}_Report_${todayIsoDate()}.xlsx`, [sheet]);
    onNotify(`Downloaded ${sheet.name} (.xlsx) with formulas & filters`);
  };

  const handleDownloadAllExcel = () => {
    const safeShop = shop.name.replace(/[^A-Za-z0-9]+/g, '_') || 'Company';
    downloadEnterpriseXlsx(`BILLQIVA_${safeShop}_Executive_All_7_Reports_${todayIsoDate()}.xlsx`, [
      buildExecutiveSummarySheet(),
      buildSheet('ORDERS'),
      buildSheet('INVENTORY'),
      buildSheet('MATERIALS'),
      buildSheet('PRODUCTION'),
      buildSheet('QUALITY'),
      buildSheet('WASTAGE'),
      buildSheet('FINANCE'),
    ]);
    onNotify('Downloaded Executive 8-Sheet Excel Workbook (.xlsx)');
  };

  const activeMeta = REPORT_CATEGORIES.find((c) => c.key === cat)!;
  const activeSheet = useMemo(() => buildSheet(cat), [cat, orderRows, filteredItems, filteredMaterialLines, filteredQcLines, cur]);

  return (
    <div className="col" style={{ gap: 14 }}>
      {/* Category Selector (A..G) + Enterprise Export Actions */}
      <div className="card col" style={{ gap: 12 }}>
        <div className="row-between" style={{ flexWrap: 'wrap', gap: 10 }}>
          <div>
            <h2 style={{ margin: 0, fontSize: 18, fontWeight: 900 }}>
              <BarChart3 size={18} style={{ verticalAlign: -3, marginRight: 6, color: '#2563eb' }} />
              {activeMeta.code}. {activeMeta.label}
            </h2>
            <div style={{ fontSize: 12.5, color: 'var(--text-subtle)', marginTop: 2 }}>{activeMeta.desc}</div>
          </div>
          <div className="row" style={{ gap: 8, flexWrap: 'wrap' }}>
            <button
              type="button"
              className="btn btn-primary btn-sm"
              style={{ background: '#059669', borderColor: '#059669' }}
              onClick={handleDownloadThisExcel}
            >
              <FileSpreadsheet size={14} /> Export Excel (.xlsx)
            </button>
            <button type="button" className="btn btn-primary btn-sm" onClick={handleDownloadAllExcel}>
              <Download size={14} /> All 7 Reports Excel (8 Sheets)
            </button>
            <button type="button" className="btn btn-outline btn-sm" onClick={() => window.print()}>
              <Printer size={14} /> Print / PDF
            </button>
          </div>
        </div>

        {/* 7 Separate Category Buttons */}
        <div className="chip-bar">
          {REPORT_CATEGORIES.map((c) => (
            <button
              key={c.key}
              type="button"
              className={cat === c.key ? 'btn btn-primary btn-sm' : 'btn btn-outline btn-sm'}
              onClick={() => { setCat(c.key); setSubFilter('ALL'); }}
            >
              {c.code}. {c.label.replace(' Reports', '')}
            </button>
          ))}
        </div>

        {/* Standard Filters: Date, Order, Warehouse */}
        <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(160px, 1fr))', gap: 10, paddingTop: 6, borderTop: '1px solid var(--border)' }}>
          {cat !== 'INVENTORY' && (
            <>
              <div>
                <label className="label">From Date</label>
                <input className="input" type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
              </div>
              <div>
                <label className="label">To Date</label>
                <input className="input" type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} />
              </div>
              <div>
                <label className="label">Order Filter</label>
                <select className="input" value={orderFilter} onChange={(e) => setOrderFilter(e.target.value)}>
                  <option value="">All Orders ({jobOrders.length})</option>
                  {jobOrders.map((j) => (
                    <option key={j.id} value={j.id}>#{j.jobNumber} — {j.orderType}</option>
                  ))}
                </select>
              </div>
            </>
          )}
          {(cat === 'INVENTORY' || cat === 'MATERIALS') && (
            <div>
              <label className="label">Warehouse Filter</label>
              <select className="input" value={warehouseFilter} onChange={(e) => setWarehouseFilter(e.target.value)}>
                <option value="">All Warehouses ({warehouses.length})</option>
                {warehouses.map((w) => <option key={w} value={w}>{w}</option>)}
              </select>
            </div>
          )}
          {cat === 'INVENTORY' && (
            <div>
              <label className="label">Stock View</label>
              <select className="input" value={subFilter} onChange={(e) => setSubFilter(e.target.value)}>
                <option value="ALL">All Items ({activeItems.length})</option>
                <option value="LOW">Low Stock Only</option>
              </select>
            </div>
          )}
          {cat === 'MATERIALS' && (
            <div>
              <label className="label">Transaction Type</label>
              <select className="input" value={subFilter} onChange={(e) => setSubFilter(e.target.value)}>
                <option value="ALL">All Material Transactions</option>
                <option value="REQUESTED">Material Requests</option>
                <option value="RECEIVED">Material Received</option>
                <option value="ISSUED">Material Issued</option>
                <option value="EXTRA_REQUEST">Extra Requests</option>
                <option value="WASTAGE_LOG">Damaged / Wastage</option>
                <option value="RETURN_TO_WAREHOUSE">Warehouse Returns</option>
              </select>
            </div>
          )}
        </div>
      </div>

      {/* Category-Specific KPI Summary Cards */}
      <div style={{ display: 'grid', gridTemplateColumns: 'repeat(auto-fit, minmax(170px, 1fr))', gap: 10 }}>
        {cat === 'ORDERS' && (
          <>
            <div className="card"><div className="label">Total Orders</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#2563eb' }}>{orderRows.length}</div></div>
            <div className="card" style={{ background: '#ecfdf5', borderColor: '#a7f3d0' }}><div className="label" style={{ color: '#047857' }}>On Target (Green)</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#059669' }}>{orderRows.filter((r) => r.summary.statusColor === 'GREEN').length}</div></div>
            <div className="card" style={{ background: '#fef2f2', borderColor: '#fecaca' }}><div className="label" style={{ color: '#dc2626' }}>Over Limit (Red)</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#dc2626' }}>{orderRows.filter((r) => r.summary.statusColor === 'RED').length}</div></div>
            <div className="card"><div className="label">Completed / Closed</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900 }}>{orderRows.filter((r) => r.job.status === 'COMPLETED' || isOrderClosedStatus(r.job.status)).length}</div></div>
          </>
        )}
        {cat === 'INVENTORY' && (
          <>
            <div className="card"><div className="label">Active Items</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#2563eb' }}>{filteredItems.length}</div></div>
            <div className="card" style={{ background: '#fef2f2', borderColor: '#fecaca' }}><div className="label" style={{ color: '#dc2626' }}>Low Stock Alerts</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#dc2626' }}>{filteredItems.filter((i) => i.minStock > 0 && i.currentStock <= i.minStock).length}</div></div>
            <div className="card"><div className="label">Total Stock Value</div><div className="tnum" style={{ fontSize: 20, fontWeight: 900, color: '#0f766e' }}>{formatMoney(filteredItems.reduce((a, i) => a + Math.max(0, Math.round(i.currentStock * i.unitCostCents)), 0), cur)}</div></div>
            <div className="card"><div className="label">Stock Movements</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900 }}>{stockTxns.length}</div></div>
          </>
        )}
        {cat === 'MATERIALS' && (
          <>
            <div className="card"><div className="label">Transactions</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#2563eb' }}>{filteredMaterialLines.length}</div></div>
            <div className="card"><div className="label">Issued Qty</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900 }}>{formatQty(filteredMaterialLines.filter((l) => l.stage === 'ISSUED').reduce((a, l) => a + l.qty, 0))}</div></div>
            <div className="card" style={{ background: '#fef2f2', borderColor: '#fecaca' }}><div className="label" style={{ color: '#dc2626' }}>Extra Requested</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#dc2626' }}>{formatQty(filteredMaterialLines.filter((l) => l.stage === 'EXTRA_REQUEST').reduce((a, l) => a + l.qty, 0))}</div></div>
            <div className="card" style={{ background: '#ecfdf5', borderColor: '#a7f3d0' }}><div className="label" style={{ color: '#047857' }}>Returned Qty</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#059669' }}>{formatQty(filteredMaterialLines.reduce((a, l) => a + (l.stage === 'RETURN_TO_WAREHOUSE' ? (l.returnQty > 0 ? l.returnQty : l.qty) : 0), 0))}</div></div>
          </>
        )}
        {cat === 'PRODUCTION' && (
          <>
            <div className="card"><div className="label">Planned Output</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900 }}>{formatQty(orderRows.reduce((a, r) => a + r.job.plannedQty, 0))}</div></div>
            <div className="card" style={{ background: '#ecfdf5', borderColor: '#a7f3d0' }}><div className="label" style={{ color: '#047857' }}>Actual Good Output</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#059669' }}>{formatQty(orderRows.reduce((a, r) => a + r.summary.producedQty, 0))}</div></div>
            <div className="card" style={{ background: '#fef2f2', borderColor: '#fecaca' }}><div className="label" style={{ color: '#dc2626' }}>Rejected Output</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#dc2626' }}>{formatQty(orderRows.reduce((a, r) => a + r.summary.rejectedOutputQty, 0))}</div></div>
          </>
        )}
        {cat === 'QUALITY' && (
          <>
            <div className="card"><div className="label">Total Inspections</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#2563eb' }}>{filteredQcLines.length}</div></div>
            <div className="card" style={{ background: '#ecfdf5', borderColor: '#a7f3d0' }}><div className="label" style={{ color: '#047857' }}>Approved Qty</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#059669' }}>{formatQty(filteredQcLines.reduce((a, l) => a + l.approvedQty, 0))}</div></div>
            <div className="card" style={{ background: '#fef2f2', borderColor: '#fecaca' }}><div className="label" style={{ color: '#dc2626' }}>Rejected / Rework</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#dc2626' }}>{formatQty(filteredQcLines.reduce((a, l) => a + l.rejectedQty, 0))}</div></div>
          </>
        )}
        {cat === 'WASTAGE' && (
          <>
            <div className="card" style={{ background: '#fffbeb', borderColor: '#fde68a' }}><div className="label" style={{ color: '#b45309' }}>Total Loss &amp; Samples</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#d97706' }}>{formatQty(orderRows.reduce((a, r) => a + r.summary.totalWastageAndSamplesQty, 0))}</div></div>
            <div className="card"><div className="label">Floor Loss</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900 }}>{formatQty(orderRows.reduce((a, r) => a + r.summary.sweepingLossQty, 0))}</div></div>
            <div className="card"><div className="label">Process Loss</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#dc2626' }}>{formatQty(orderRows.reduce((a, r) => a + r.summary.processLossQty, 0))}</div></div>
            <div className="card"><div className="label">Returned Recovery</div><div className="tnum" style={{ fontSize: 24, fontWeight: 900, color: '#059669' }}>{formatQty(orderRows.reduce((a, r) => a + r.summary.returnedToWarehouseQty, 0))}</div></div>
          </>
        )}
        {cat === 'FINANCE' && (
          <>
            <div className="card"><div className="label">Total Production Cost</div><div className="tnum" style={{ fontSize: 20, fontWeight: 900, color: '#2563eb' }}>{formatMoney(orderRows.reduce((a, r) => a + r.summary.totalCostCents, 0), cur)}</div></div>
            <div className="card"><div className="label">Total Sales Value</div><div className="tnum" style={{ fontSize: 20, fontWeight: 900, color: '#0f766e' }}>{formatMoney(filteredOrders.reduce((a, j) => a + (j.orderRevenueCents || 0), 0), cur)}</div></div>
            <div className="card" style={{ background: '#ecfdf5', borderColor: '#a7f3d0' }}>
              <div className="label" style={{ color: '#047857' }}>Gross Profit / Loss (Priced Orders)</div>
              <div className="tnum" style={{ fontSize: 20, fontWeight: 900, color: '#059669' }}>
                {orderRows.some((r) => (r.job.orderRevenueCents || 0) > 0)
                  ? formatMoney(orderRows.filter((r) => (r.job.orderRevenueCents || 0) > 0).reduce((a, r) => a + ((r.job.orderRevenueCents || 0) - r.summary.totalCostCents), 0), cur)
                  : 'Enter sales value'}
              </div>
            </div>
          </>
        )}
      </div>

      {/* Detailed Enterprise Report Table (matches Excel 1:1 with Total row) */}
      <div className="card col" style={{ gap: 10 }}>
        <div className="row-between">
          <div style={{ fontWeight: 800, fontSize: 14.5 }}>{activeSheet.name} — Detailed Table ({activeSheet.rows.length} rows)</div>
          <span style={{ fontSize: 11.5, color: 'var(--text-subtle)' }}>Excel export includes frozen headers, auto-filters &amp; =SUM() formulas</span>
        </div>
        {activeSheet.rows.length === 0 ? (
          <div style={{ padding: 28, textAlign: 'center', color: 'var(--text-subtle)' }}>No records match your current filter.</div>
        ) : (
          <div style={{ overflowX: 'auto' }}>
            <table style={{ width: '100%', borderCollapse: 'collapse', fontSize: 12.5 }}>
              <thead>
                <tr style={{ background: '#0f172a', color: '#fff' }}>
                  {activeSheet.headers.map((h) => (
                    <th key={h} style={{ textAlign: 'left', padding: '9px 10px', whiteSpace: 'nowrap', fontWeight: 800 }}>{h}</th>
                  ))}
                </tr>
              </thead>
              <tbody>
                {activeSheet.rows.map((row, rIdx) => (
                  <tr key={rIdx} style={{ background: rIdx % 2 === 1 ? 'var(--bg-soft, #f8fafc)' : 'transparent', borderBottom: '1px solid var(--border)' }}>
                    {row.map((cell, cIdx) => {
                      const str = String(cell ?? '');
                      const up = str.toUpperCase();
                      const isGreen = ['ON TARGET', 'OK', 'PASSED', 'APPROVED', 'COMPLETED'].includes(up);
                      const isRed = up.startsWith('OVER') || ['LOW STOCK', 'FAILED', 'REJECTED', 'LOSS'].includes(up);
                      const isYellow = ['PENDING', 'ATTENTION', 'REWORK'].includes(up);
                      return (
                        <td key={cIdx} style={{ padding: '8px 10px', whiteSpace: 'nowrap' }}>
                          {isGreen || isRed || isYellow ? (
                            <span
                              className="badge"
                              style={{
                                background: isGreen ? '#ecfdf5' : isRed ? '#fef2f2' : '#fffbeb',
                                color: isGreen ? '#047857' : isRed ? '#dc2626' : '#b45309',
                                fontWeight: 800,
                                fontSize: 11,
                              }}
                            >
                              {str}
                            </span>
                          ) : (
                            str
                          )}
                        </td>
                      );
                    })}
                  </tr>
                ))}
                {activeSheet.footerRow && (
                  <tr style={{ background: '#eff6ff', fontWeight: 900, borderTop: '2px solid #2563eb' }}>
                    {activeSheet.footerRow.map((fCell, idx) => (
                      <td key={idx} style={{ padding: '9px 10px', whiteSpace: 'nowrap' }}>{String(fCell ?? '')}</td>
                    ))}
                  </tr>
                )}
              </tbody>
            </table>
          </div>
        )}
      </div>
    </div>
  );
};
