import type { ExpenseDoc, ProductDoc, SaleDoc, ShopDoc } from './types';
import { formatDateTime, formatMoney, formatPlain, formatQty } from './utils';

export interface CategorySalesMetric {
  category: string;
  itemCount: number;
  qtySold: number;
  revenueCents: number;
  costCents: number;
  profitCents: number;
  sharePercent: number;
  marginPercent: number;
}

export interface CategoryReportSummary {
  periodLabel: string;
  startMillis: number;
  endMillis: number;
  billsCount: number;
  totalQtySold: number;
  netRevenueCents: number;
  totalCostCents: number;
  grossProfitCents: number;
  expensesCents: number;
  netProfitCents: number;
  marginPercent: number;
  cashCents: number;
  cardCents: number;
  bankCents: number;
  creditCents: number;
  categories: CategorySalesMetric[];
  filteredSales: SaleDoc[];
}

export const CATEGORY_CHART_COLORS = [
  '#2563eb',
  '#059669',
  '#d97706',
  '#7c3aed',
  '#db2777',
  '#0891b2',
  '#ea580c',
  '#4f46e5',
  '#16a34a',
  '#dc2626',
];

interface ParsedNoteLine {
  name: string;
  qty: number;
}

/**
 * Parses ZELVO sale note format: "Item A (2 pcs), Item B (1.5 kg)"
 */
function parseSaleNoteItems(notes: string): ParsedNoteLine[] {
  const clean = (notes || '').trim();
  if (!clean) return [];
  const results: ParsedNoteLine[] = [];
  const regex = /([^,()]+?)\s*\(\s*([\d.]+)\s*[^)]*\)/g;
  let m: RegExpExecArray | null;
  while ((m = regex.exec(clean)) !== null) {
    const name = m[1].replace(/^,\s*/, '').trim();
    const qty = parseFloat(m[2]);
    if (name && Number.isFinite(qty) && qty > 0) {
      results.push({ name, qty });
    }
  }
  return results;
}

export function computeWebCategoryReport(
  periodLabel: string,
  startMillis: number,
  endMillis: number,
  sales: SaleDoc[],
  products: ProductDoc[],
  expenses: ExpenseDoc[]
): CategoryReportSummary {
  const validSales = sales.filter(
    (s) =>
      s.createdAt >= startMillis &&
      s.createdAt <= endMillis &&
      s.status !== 'CANCELLED' &&
      s.status !== 'RETURNED'
  );
  const periodExps = expenses.filter((e) => e.createdAt >= startMillis && e.createdAt <= endMillis);

  const prodByName = new Map<string, ProductDoc>();
  for (const p of products) {
    prodByName.set(p.name.trim().toLowerCase(), p);
  }

  interface Bucket {
    category: string;
    items: Set<string>;
    qty: number;
    rev: number;
    cost: number;
  }

  const buckets = new Map<string, Bucket>();
  const getBucket = (cat: string): Bucket => {
    const key = (cat || 'General').trim() || 'General';
    let b = buckets.get(key);
    if (!b) {
      b = { category: key, items: new Set<string>(), qty: 0, rev: 0, cost: 0 };
      buckets.set(key, b);
    }
    return b;
  };

  for (const sale of validSales) {
    const netRev = Math.max(0, sale.grandTotalCents - sale.returnedTotalCents - (sale.taxCents || 0));
    const parsed = parseSaleNoteItems(sale.notes);

    if (parsed.length > 0) {
      const weights = parsed.map((ln) => {
        const prod = prodByName.get(ln.name.toLowerCase());
        const estPrice = prod?.sellingPriceCents || 10000;
        const estCost = prod?.purchasePriceCents || 0;
        return {
          ln,
          cat: prod?.category || 'General',
          estRev: Math.max(1, Math.round(ln.qty * estPrice)),
          estCost: Math.round(ln.qty * estCost),
        };
      });
      const sumEstRev = weights.reduce((s, w) => s + w.estRev, 0) || 1;
      const sumEstCost = weights.reduce((s, w) => s + w.estCost, 0);

      for (const w of weights) {
        const revShare = Math.round(netRev * (w.estRev / sumEstRev));
        const costShare =
          sumEstCost > 0 && sale.totalCostCents > 0
            ? Math.round(sale.totalCostCents * (w.estCost / sumEstCost))
            : Math.round(sale.totalCostCents * (w.estRev / sumEstRev));
        const b = getBucket(w.cat);
        b.items.add(w.ln.name.toLowerCase());
        b.qty += w.ln.qty;
        b.rev += revShare;
        b.cost += costShare;
      }
    } else if (netRev > 0) {
      const b = getBucket('General');
      b.items.add(sale.id);
      b.qty += 1;
      b.rev += netRev;
      b.cost += sale.totalCostCents || 0;
    }
  }

  const netRevenueCents = validSales.reduce(
    (s, x) => s + Math.max(0, x.grandTotalCents - x.returnedTotalCents - (x.taxCents || 0)),
    0
  );
  const totalCostCents = validSales.reduce((s, x) => s + (x.totalCostCents || 0), 0);
  const grossProfitCents = netRevenueCents - totalCostCents;
  const expensesCents = periodExps.reduce((s, e) => s + e.amountCents, 0);
  const netProfitCents = grossProfitCents - expensesCents;

  const revDenom = Math.max(
    1,
    Array.from(buckets.values()).reduce((s, b) => s + b.rev, 0)
  );

  const categories: CategorySalesMetric[] = Array.from(buckets.values())
    .sort((a, b) => b.rev - a.rev)
    .map((b) => {
      const profit = b.rev - b.cost;
      return {
        category: b.category,
        itemCount: b.items.size,
        qtySold: b.qty,
        revenueCents: b.rev,
        costCents: b.cost,
        profitCents: profit,
        sharePercent: (b.rev * 100) / revDenom,
        marginPercent: b.rev > 0 ? (profit * 100) / b.rev : 0,
      };
    });

  return {
    periodLabel,
    startMillis,
    endMillis,
    billsCount: validSales.length,
    totalQtySold: categories.reduce((s, c) => s + c.qtySold, 0),
    netRevenueCents,
    totalCostCents,
    grossProfitCents,
    expensesCents,
    netProfitCents,
    marginPercent: netRevenueCents > 0 ? (grossProfitCents * 100) / netRevenueCents : 0,
    cashCents: validSales.reduce((s, x) => s + Math.max(0, x.cashPaidCents - x.changeAmountCents), 0),
    cardCents: validSales.reduce((s, x) => s + x.cardPaidCents, 0),
    bankCents: validSales.reduce((s, x) => s + x.bankPaidCents, 0),
    creditCents: validSales.reduce((s, x) => s + x.creditAmountCents, 0),
    categories,
    filteredSales: validSales,
  };
}

export function buildWhatsAppCategorySummary(shop: ShopDoc, report: CategoryReportSummary): string {
  const cur = shop.currency || 'LKR';
  const lines: string[] = [
    `*${shop.name} — Sales Report*`,
    `Period: ${report.periodLabel}`,
    `Bills: ${report.billsCount} | Qty: ${formatQty(report.totalQtySold)}`,
    '--------------------------------',
    `Net Sales: *${formatMoney(report.netRevenueCents, cur)}*`,
    `Gross Profit: ${formatMoney(report.grossProfitCents, cur)} (${report.marginPercent.toFixed(1)}%)`,
    `Expenses: ${formatMoney(report.expensesCents, cur)}`,
    `*Net Profit: ${formatMoney(report.netProfitCents, cur)}*`,
    '--------------------------------',
    '*Category Breakdown:*',
  ];

  if (report.categories.length === 0) {
    lines.push('No sales in selected period.');
  } else {
    report.categories.forEach((c, idx) => {
      lines.push(
        `${idx + 1}. *${c.category}* (${c.sharePercent.toFixed(1)}%) — ${formatMoney(c.revenueCents, cur)} | Qty ${formatQty(c.qtySold)} | Profit ${formatMoney(c.profitCents, cur)}`
      );
    });
  }

  lines.push('--------------------------------');
  lines.push(
    `Cash: ${formatPlain(report.cashCents)} | Bank: ${formatPlain(report.bankCents)} | Card: ${formatPlain(report.cardCents)} | Credit: ${formatPlain(report.creditCents)}`
  );
  lines.push(`Generated via ZELVO • ${formatDateTime(Date.now())}`);
  return lines.join('\n');
}

function escHtml(v: string): string {
  return String(v || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

export function printCategoryReportPdf(shop: ShopDoc, report: CategoryReportSummary) {
  const cur = shop.currency || 'LKR';
  const maxRev = Math.max(1, ...report.categories.map((c) => c.revenueCents));

  const chartBarsHtml =
    report.categories.length === 0
      ? '<div style="color:#64748b;font-size:13px;">No sales recorded in this date range.</div>'
      : report.categories
          .map((c, idx) => {
            const pct = Math.max(2, Math.round((c.revenueCents / maxRev) * 100));
            const color = CATEGORY_CHART_COLORS[idx % CATEGORY_CHART_COLORS.length];
            return `
            <div style="margin-bottom:9px;">
              <div style="display:flex;justify-content:space-between;font-size:12px;font-weight:700;margin-bottom:3px;">
                <span>${escHtml(c.category)} (${c.sharePercent.toFixed(1)}%)</span>
                <span>${escHtml(formatMoney(c.revenueCents, cur))}</span>
              </div>
              <div style="width:100%;height:13px;background:#e2e8f0;border-radius:999px;overflow:hidden;">
                <div style="width:${pct}%;height:100%;background:${color};border-radius:999px;"></div>
              </div>
            </div>`;
          })
          .join('');

  const tableRowsHtml = report.categories
    .map(
      (c, idx) => `
      <tr style="background:${idx % 2 === 0 ? '#ffffff' : '#f8fafc'};">
        <td style="padding:7px 8px;border-bottom:1px solid #e2e8f0;font-weight:700;">${escHtml(c.category)}</td>
        <td style="padding:7px 8px;border-bottom:1px solid #e2e8f0;text-align:right;">${escHtml(formatQty(c.qtySold))}</td>
        <td style="padding:7px 8px;border-bottom:1px solid #e2e8f0;text-align:right;font-weight:700;">${escHtml(formatPlain(c.revenueCents))}</td>
        <td style="padding:7px 8px;border-bottom:1px solid #e2e8f0;text-align:right;">${escHtml(formatPlain(c.costCents))}</td>
        <td style="padding:7px 8px;border-bottom:1px solid #e2e8f0;text-align:right;color:${c.profitCents >= 0 ? '#059669' : '#dc2626'};font-weight:700;">${escHtml(formatPlain(c.profitCents))}</td>
        <td style="padding:7px 8px;border-bottom:1px solid #e2e8f0;text-align:right;">${c.sharePercent.toFixed(1)}%</td>
      </tr>`
    )
    .join('');

  const html = `
    <div style="font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'Noto Sans Sinhala',sans-serif;color:#0f172a;padding:12px;">
      <div style="display:flex;justify-content:space-between;align-items:flex-end;border-bottom:2px solid #1d4ed8;padding-bottom:10px;margin-bottom:14px;">
        <div>
          <div style="font-size:20px;font-weight:900;color:#1d4ed8;">${escHtml(shop.name)}</div>
          <div style="font-size:13px;font-weight:700;color:#334155;">Category-Wise Sales &amp; Profit Report</div>
        </div>
        <div style="text-align:right;font-size:11.5px;color:#475569;">
          <div><strong>Period:</strong> ${escHtml(report.periodLabel)}</div>
          <div>Generated: ${escHtml(formatDateTime(Date.now()))}</div>
        </div>
      </div>

      <div style="display:grid;grid-template-columns:repeat(4,1fr);gap:8px;margin-bottom:16px;">
        <div style="border:1px solid #cbd5e1;border-radius:10px;padding:9px;background:#eff6ff;">
          <div style="font-size:10.5px;color:#475569;font-weight:700;">NET SALES (${report.billsCount} bills)</div>
          <div style="font-size:15px;font-weight:900;color:#1d4ed8;">${escHtml(formatMoney(report.netRevenueCents, cur))}</div>
        </div>
        <div style="border:1px solid #cbd5e1;border-radius:10px;padding:9px;background:#ecfdf5;">
          <div style="font-size:10.5px;color:#475569;font-weight:700;">NET PROFIT</div>
          <div style="font-size:15px;font-weight:900;color:${report.netProfitCents >= 0 ? '#059669' : '#dc2626'};">${escHtml(formatMoney(report.netProfitCents, cur))}</div>
        </div>
        <div style="border:1px solid #cbd5e1;border-radius:10px;padding:9px;background:#f8fafc;">
          <div style="font-size:10.5px;color:#475569;font-weight:700;">GROSS MARGIN</div>
          <div style="font-size:15px;font-weight:900;color:#0f172a;">${report.marginPercent.toFixed(1)}%</div>
        </div>
        <div style="border:1px solid #cbd5e1;border-radius:10px;padding:9px;background:#fef2f2;">
          <div style="font-size:10.5px;color:#475569;font-weight:700;">EXPENSES</div>
          <div style="font-size:15px;font-weight:900;color:#dc2626;">${escHtml(formatMoney(report.expensesCents, cur))}</div>
        </div>
      </div>

      <div style="border:1px solid #cbd5e1;border-radius:10px;padding:12px;margin-bottom:16px;">
        <div style="font-size:13.5px;font-weight:800;margin-bottom:10px;">Category Performance Chart</div>
        ${chartBarsHtml}
      </div>

      <table style="width:100%;border-collapse:collapse;font-size:12px;margin-bottom:14px;">
        <thead>
          <tr style="background:#1d4ed8;color:#ffffff;">
            <th style="padding:8px;text-align:left;">Category</th>
            <th style="padding:8px;text-align:right;">Qty</th>
            <th style="padding:8px;text-align:right;">Sales (${escHtml(cur)})</th>
            <th style="padding:8px;text-align:right;">Cost (${escHtml(cur)})</th>
            <th style="padding:8px;text-align:right;">Profit (${escHtml(cur)})</th>
            <th style="padding:8px;text-align:right;">Share</th>
          </tr>
        </thead>
        <tbody>
          ${tableRowsHtml}
        </tbody>
        <tfoot>
          <tr style="background:#eff6ff;font-weight:900;border-top:2px solid #1d4ed8;">
            <td style="padding:8px;">TOTAL (${report.categories.length} Categories)</td>
            <td style="padding:8px;text-align:right;">${escHtml(formatQty(report.totalQtySold))}</td>
            <td style="padding:8px;text-align:right;">${escHtml(formatPlain(report.netRevenueCents))}</td>
            <td style="padding:8px;text-align:right;">${escHtml(formatPlain(report.totalCostCents))}</td>
            <td style="padding:8px;text-align:right;color:${report.grossProfitCents >= 0 ? '#059669' : '#dc2626'};">${escHtml(formatPlain(report.grossProfitCents))}</td>
            <td style="padding:8px;text-align:right;">100%</td>
          </tr>
        </tfoot>
      </table>

      <div style="display:flex;justify-content:space-between;font-size:11.5px;color:#475569;border-top:1px solid #cbd5e1;padding-top:8px;">
        <span>Cash: ${escHtml(formatMoney(report.cashCents, cur))} • Bank: ${escHtml(formatMoney(report.bankCents, cur))} • Card: ${escHtml(formatMoney(report.cardCents, cur))} • Credit: ${escHtml(formatMoney(report.creditCents, cur))}</span>
        <span>Powered by ZELVO POS</span>
      </div>
    </div>
  `;

  let root = document.getElementById('print-root');
  if (!root) {
    root = document.createElement('div');
    root.id = 'print-root';
    document.body.appendChild(root);
  }
  let styleEl = document.getElementById('zelvo-dynamic-page-style') as HTMLStyleElement | null;
  if (!styleEl) {
    styleEl = document.createElement('style');
    styleEl.id = 'zelvo-dynamic-page-style';
    document.head.appendChild(styleEl);
  }
  styleEl.textContent = '@media print { @page { size: A4 portrait; margin: 10mm; } body { -webkit-print-color-adjust: exact; print-color-adjust: exact; } }';
  root.innerHTML = html;
  setTimeout(() => window.print(), 120);
}
