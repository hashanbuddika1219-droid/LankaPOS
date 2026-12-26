import JsBarcode from 'jsbarcode';
import type { BarcodeLabelPreset, CartItem, ProductDoc, SaleDoc, ShopDoc } from './types';
import { formatDateTime, formatMoney, formatPlain, formatQty } from './utils';

export function renderBarcodeSvgDataUrl(code: string, height = 46): string {
  const clean = (code || '').trim() || '2000000000002';
  const svg = document.createElementNS('http://www.w3.org/2000/svg', 'svg');
  const isEan13 = /^\d{13}$/.test(clean);
  try {
    JsBarcode(svg, clean, {
      format: isEan13 ? 'EAN13' : 'CODE128',
      lineColor: '#000000',
      background: '#ffffff',
      width: 1.7,
      height,
      displayValue: false,
      margin: 4,
    });
  } catch {
    JsBarcode(svg, clean, {
      format: 'CODE128',
      lineColor: '#000000',
      background: '#ffffff',
      width: 1.6,
      height,
      displayValue: false,
      margin: 4,
    });
  }
  const xml = new XMLSerializer().serializeToString(svg);
  return `data:image/svg+xml;charset=utf-8,${encodeURIComponent(xml)}`;
}

function injectPrintArea(html: string, pageCss: string) {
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
  styleEl.textContent = `@media print { ${pageCss} }`;
  root.innerHTML = html;
  setTimeout(() => {
    window.print();
  }, 120);
}

function escapeHtml(str: string): string {
  return String(str || '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

export type PrinterWorkMode = 'RECEIPT' | 'LABEL';

const PRINTER_MODE_KEY = 'zelvo_printer_work_mode';

export function getStoredPrinterWorkMode(): PrinterWorkMode {
  try {
    return localStorage.getItem(PRINTER_MODE_KEY) === 'LABEL' ? 'LABEL' : 'RECEIPT';
  } catch {
    return 'RECEIPT';
  }
}

export function setStoredPrinterWorkMode(mode: PrinterWorkMode) {
  try {
    localStorage.setItem(PRINTER_MODE_KEY, mode);
  } catch {
    // ignore storage errors in private mode
  }
}

export function printReceiptAutoSize(
  shop: ShopDoc,
  sale: SaleDoc,
  items: CartItem[],
  paperMode: 'AUTO' | '58MM' | '80MM' = 'AUTO',
  workMode: PrinterWorkMode = getStoredPrinterWorkMode()
) {
  const effectiveMm =
    workMode === 'LABEL'
      ? 76
      : paperMode === '80MM'
      ? 80
      : paperMode === '58MM'
      ? 58
      : shop.paperWidthMm === 80
      ? 80
      : 58;
  const cur = shop.currency || 'LKR';
  const align = shop.headerAlign === 'LEFT' ? 'left' : 'center';
  const fontSize =
    shop.receiptFontSize === 'COMPACT' ? '10px' : shop.receiptFontSize === 'LARGE' ? '13px' : '11.5px';
  const totalDisc = sale.itemDiscountCents + sale.billDiscountCents;
  const totalQty = items.reduce((s, it) => s + it.qty, 0);
  const footerText =
    !shop.receiptFooter || shop.receiptFooter.trim() === 'Thank you! Come again.'
      ? 'ස්තූතියි! නැවත එන්න.\nThank you! Come again.'
      : shop.receiptFooter;

  const rowsHtml =
    items.length > 0
      ? items
          .map(
            (it) => `
          <div style="margin-bottom:5px;">
            <div style="display:flex;justify-content:space-between;gap:6px;font-weight:700;">
              <span style="word-break:break-word;">${escapeHtml(it.name)}</span>
              <span style="white-space:nowrap;">${escapeHtml(formatPlain(Math.round(it.qty * it.unitPriceCents - it.discountCents)))}</span>
            </div>
            <div style="font-size:0.88em;color:#333;">
              ${escapeHtml(formatQty(it.qty))} ${escapeHtml(it.unit)} × ${escapeHtml(formatPlain(it.unitPriceCents))}${
                shop.showDiscounts && it.discountCents > 0 ? ` (-${escapeHtml(formatPlain(it.discountCents))})` : ''
              }
            </div>
          </div>`
          )
          .join('')
      : `<div style="margin:6px 0;font-size:0.95em;">${escapeHtml(sale.notes || 'Sale items')}</div>`;

  let customLogo = '/zelvo-logo.png';
  try {
    const storedLogo = localStorage.getItem('zelvo_custom_shop_logo_dataurl');
    if (storedLogo) customLogo = storedLogo;
  } catch {
    // ignore
  }

  const html = `
    <div style="width:${effectiveMm}mm;margin:0 auto;padding:${shop.showLogo ? '6mm' : '7.5mm'} 3.5mm 6mm 3.5mm;box-sizing:border-box;font-family:'Inter','Noto Sans Sinhala',sans-serif;font-size:${fontSize};line-height:1.36;color:#000;">
      <div style="text-align:${align};">
        ${shop.showLogo ? `<img src="${customLogo}" alt="Logo" style="max-height:${shop.logoSize === 'SMALL' ? 34 : shop.logoSize === 'LARGE' ? 62 : 46}px;max-width:68%;width:auto;height:auto;object-fit:contain;margin-bottom:6px;display:${align === 'left' ? 'inline-block' : 'block'};margin-left:${align === 'left' ? '0' : 'auto'};margin-right:${align === 'left' ? '0' : 'auto'};" />` : ''}
        <div style="font-size:${(shop.name || '').length > 24 ? '1.18em' : '1.28em'};font-weight:800;">${escapeHtml(shop.name || 'ZELVO')}</div>
        ${shop.headerNote ? `<div>${escapeHtml(shop.headerNote)}</div>` : ''}
        ${shop.showAddress && shop.address ? `<div>${escapeHtml(shop.address)}</div>` : ''}
        ${shop.showPhone && shop.phone ? `<div>Tel: ${escapeHtml(shop.phone)}</div>` : ''}
        ${(shop.showBrn && shop.brn) || (shop.showTin && shop.tin) ? `<div style="font-size:0.86em;">${[shop.showBrn && shop.brn ? `BRN: ${shop.brn}` : '', shop.showTin && shop.tin ? `TIN: ${shop.tin}` : ''].filter(Boolean).map(escapeHtml).join('  •  ')}</div>` : ''}
      </div>
      <div style="border-top:1px dashed #000;margin:7px 0;"></div>
      <div><strong>Invoice:</strong> ${escapeHtml(sale.invoiceNumber)}</div>
      ${shop.showDateTime ? `<div>Date: ${escapeHtml(formatDateTime(sale.createdAt))}</div>` : ''}
      ${shop.showCashier && sale.cashierName ? `<div>Cashier: ${escapeHtml(sale.cashierName)}</div>` : ''}
      ${shop.showCustomer && sale.customerName ? `<div>Customer: ${escapeHtml(sale.customerName)}</div>` : ''}
      <div style="border-top:1px dashed #000;margin:6px 0;"></div>
      ${rowsHtml}
      <div style="border-top:1px dashed #000;margin:6px 0;"></div>
      <div style="display:flex;justify-content:space-between;"><span>Subtotal</span><span>${escapeHtml(formatMoney(sale.subtotalCents, cur))}</span></div>
      ${shop.showDiscounts && totalDisc > 0 ? `<div style="display:flex;justify-content:space-between;"><span>Discount</span><span>-${escapeHtml(formatMoney(totalDisc, cur))}</span></div>` : ''}
      ${sale.taxCents > 0 ? `<div style="display:flex;justify-content:space-between;"><span>Tax (${shop.taxRate}%)</span><span>${escapeHtml(formatMoney(sale.taxCents, cur))}</span></div>` : ''}
      <div style="display:flex;justify-content:space-between;font-size:1.22em;font-weight:800;margin-top:4px;"><span>TOTAL</span><span>${escapeHtml(formatMoney(sale.grandTotalCents, cur))}</span></div>
      ${
        shop.showPaymentBreakdown
          ? `<div style="border-top:1px dashed #000;margin:6px 0;"></div>
             <div style="display:flex;justify-content:space-between;"><span>Paid (${escapeHtml(sale.paymentMethod)})</span><span>${escapeHtml(formatMoney(sale.paidAmountCents, cur))}</span></div>
             ${sale.changeAmountCents > 0 ? `<div style="display:flex;justify-content:space-between;font-weight:700;"><span>Change</span><span>${escapeHtml(formatMoney(sale.changeAmountCents, cur))}</span></div>` : ''}
             ${sale.creditAmountCents > 0 ? `<div style="display:flex;justify-content:space-between;font-weight:700;"><span>Balance Due</span><span>${escapeHtml(formatMoney(sale.creditAmountCents, cur))}</span></div>` : ''}`
          : ''
      }
      <div style="border-top:1px dashed #000;margin:6px 0;"></div>
      ${items.length > 0 ? `<div style="text-align:center;font-size:0.88em;">Items: ${items.length} • Qty: ${escapeHtml(formatQty(totalQty))}</div>` : ''}
      ${shop.showDiscounts && totalDisc > 0 ? `<div style="text-align:center;font-weight:800;margin-top:4px;">★ You Saved ${escapeHtml(formatMoney(totalDisc, cur))}! ★</div>` : ''}
      <div style="text-align:center;margin-top:5px;white-space:pre-line;">${escapeHtml(footerText)}</div>
      ${shop.showAppBranding ? `<div style="text-align:center;font-size:0.8em;color:#555;margin-top:4px;">Powered by ZELVO</div>` : ''}
    </div>
  `;

  injectPrintArea(html, `@page { size: ${effectiveMm}mm auto; margin: 0; }`);
}

export interface BarcodePrintJob {
  product: ProductDoc;
  barcodeValue: string;
  copies: number;
}

export interface BarcodePrintOptions {
  preset: BarcodeLabelPreset;
  showShopName: boolean;
  showPrice: boolean;
  showUnit: boolean;
  showCodeText: boolean;
}

export function printBarcodeLabelsAutoSize(
  shop: ShopDoc,
  jobs: BarcodePrintJob[],
  opts: BarcodePrintOptions,
  workMode: PrinterWorkMode = getStoredPrinterWorkMode()
) {
  const effective: Exclude<BarcodeLabelPreset, 'AUTO'> =
    opts.preset === 'AUTO'
      ? workMode === 'LABEL'
        ? '40x30'
        : shop.paperWidthMm === 80
        ? '80MM_2UP'
        : '58MM'
      : opts.preset;

  const cur = shop.currency || 'LKR';
  const expanded: string[] = [];

  for (const job of jobs) {
    if (job.copies <= 0) continue;
    const svgSrc = renderBarcodeSvgDataUrl(job.barcodeValue, effective === '40x30' ? 30 : 38);
    const priceStr = opts.showPrice
      ? `${formatMoney(job.product.sellingPriceCents, cur)}${opts.showUnit && job.product.unit ? ` / ${job.product.unit}` : ''}`
      : '';

    const cardHtml = `
      <div class="zelvo-lbl-card">
        ${opts.showShopName ? `<div class="zelvo-lbl-shop">${escapeHtml(shop.name)}</div>` : ''}
        <div class="zelvo-lbl-name">${escapeHtml(job.product.name)}</div>
        <img src="${svgSrc}" class="zelvo-lbl-bar" />
        ${opts.showCodeText ? `<div class="zelvo-lbl-code">${escapeHtml(job.barcodeValue)}</div>` : ''}
        ${priceStr ? `<div class="zelvo-lbl-price">${escapeHtml(priceStr)}</div>` : ''}
      </div>
    `;
    const count = Math.min(500, Math.max(1, job.copies));
    for (let i = 0; i < count; i++) expanded.push(cardHtml);
  }

  let pageCss = '';
  let containerStyle = '';
  let cardStyle = '';

  if (effective === 'A4_SHEET') {
    pageCss = `@page { size: A4 portrait; margin: 8mm; }`;
    containerStyle = `display:grid;grid-template-columns:repeat(3, 1fr);gap:4mm;width:194mm;margin:0 auto;`;
    cardStyle = `border:0.5pt dashed #94a3b8;padding:2.5mm;text-align:center;height:31mm;display:flex;flex-direction:column;justify-content:center;align-items:center;break-inside:avoid;`;
  } else if (effective === '80MM_2UP') {
    pageCss = `@page { size: 80mm auto; margin: 0; }`;
    containerStyle = `display:grid;grid-template-columns:repeat(2, 1fr);gap:1.5mm;width:78mm;margin:0 auto;padding:1mm;`;
    cardStyle = `border:0.5pt dashed #666;padding:1.5mm;text-align:center;break-inside:avoid;`;
  } else if (effective === '58MM') {
    pageCss = `@page { size: 58mm auto; margin: 0; }`;
    containerStyle = `display:flex;flex-direction:column;gap:2mm;width:56mm;margin:0 auto;padding:1mm;`;
    cardStyle = `border-bottom:0.8pt dashed #000;padding:2mm 1mm;text-align:center;break-inside:avoid;`;
  } else if (effective === '40x30') {
    pageCss = `@page { size: 40mm 30mm; margin: 0; }`;
    containerStyle = `width:40mm;`;
    cardStyle = `width:40mm;height:30mm;padding:1.5mm;text-align:center;display:flex;flex-direction:column;justify-content:center;align-items:center;page-break-after:always;`;
  } else {
    pageCss = `@page { size: 50mm 30mm; margin: 0; }`;
    containerStyle = `width:50mm;`;
    cardStyle = `width:50mm;height:30mm;padding:1.5mm;text-align:center;display:flex;flex-direction:column;justify-content:center;align-items:center;page-break-after:always;`;
  }

  const html = `
    <style>
      .zelvo-lbl-wrap { font-family:'Inter','Noto Sans Sinhala',sans-serif; color:#000; ${containerStyle} }
      .zelvo-lbl-card { ${cardStyle} box-sizing:border-box; }
      .zelvo-lbl-shop { font-size:8.5px; font-weight:700; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; max-width:100%; }
      .zelvo-lbl-name { font-size:10px; font-weight:800; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; max-width:100%; margin:1px 0 2px; }
      .zelvo-lbl-bar { max-width:94%; height:${effective === '40x30' ? 28 : 36}px; object-fit:contain; }
      .zelvo-lbl-code { font-size:8.5px; font-family:monospace; letter-spacing:0.04em; }
      .zelvo-lbl-price { font-size:11.5px; font-weight:800; margin-top:1px; }
    </style>
    <div class="zelvo-lbl-wrap">${expanded.join('')}</div>
  `;

  injectPrintArea(html, pageCss);
}
