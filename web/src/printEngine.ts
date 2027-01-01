import JsBarcode from 'jsbarcode';
import type { BarcodeLabelPreset, CartItem, ProductDoc, SaleDoc, ShopDoc } from './types';
import { formatDateTime, formatMoney, formatPlain, formatQty } from './utils';
import { resolveReceiptItems } from './saleItemsCodec';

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
  const effectiveItems = resolveReceiptItems(sale, items);
  const totalDisc = sale.itemDiscountCents + sale.billDiscountCents;
  const totalQty = effectiveItems.reduce((s, it) => s + it.qty, 0);
  const footerText =
    !shop.receiptFooter || shop.receiptFooter.trim() === 'Thank you! Come again.'
      ? 'ස්තූතියි! නැවත එන්න.\nThank you! Come again.'
      : shop.receiptFooter;

  const rowsHtml =
    effectiveItems.length > 0
      ? effectiveItems
          .map((it, idx) => {
            const lineTotal = Math.round(it.qty * it.unitPriceCents - it.discountCents);
            const hasPrice = it.unitPriceCents > 0 || lineTotal > 0;
            const subTag =
              it.barcode && it.barcode.length <= 14
                ? it.barcode
                : it.unit && it.unit.toLowerCase() !== 'pcs'
                ? it.unit
                : '';
            return `
          <div style="margin-bottom:4px;break-inside:avoid;page-break-inside:avoid;">
            <div style="display:flex;gap:4px;font-weight:700;">
              <span style="min-width:22px;flex-shrink:0;">${idx + 1})</span>
              <span style="word-break:break-word;flex:1;">${escapeHtml(it.name)}</span>
            </div>
            <div style="display:grid;grid-template-columns:22px 1fr 44px 58px 66px;align-items:baseline;font-size:0.9em;font-variant-numeric:tabular-nums;">
              <span></span>
              <span style="color:#333;overflow:hidden;text-overflow:ellipsis;white-space:nowrap;">${escapeHtml(subTag)}</span>
              <span style="text-align:right;">${escapeHtml(formatQty(it.qty))}</span>
              <span style="text-align:right;">${hasPrice ? escapeHtml(formatPlain(it.unitPriceCents)) : ''}</span>
              <span style="text-align:right;font-weight:700;">${hasPrice ? escapeHtml(formatPlain(lineTotal)) : escapeHtml(it.unit || 'pcs')}</span>
            </div>
            ${
              shop.showDiscounts && it.discountCents > 0
                ? `<div style="padding-left:22px;font-size:0.82em;color:#333;">Disc: -${escapeHtml(formatPlain(it.discountCents))}</div>`
                : ''
            }
          </div>`;
          })
          .join('')
      : `<div style="margin:6px 0;font-size:0.95em;">${escapeHtml(sale.notes || 'Sale items')}</div>`;

  let customLogo = '/zelvo-logo.png';
  try {
    const storedLogo = localStorage.getItem('zelvo_custom_shop_logo_dataurl');
    if (storedLogo) customLogo = storedLogo;
  } catch {
    // ignore
  }

  const dtFormatted = formatDateTime(sale.createdAt);
  const dtParts = dtFormatted.split(',').map((s) => s.trim());
  const dateOnly = dtParts[0] || dtFormatted;
  const timeOnly = dtParts[1] || '';

  const html = `
    <div style="width:${effectiveMm}mm;margin:0 auto;padding:3mm 3mm 8mm 3mm;box-sizing:border-box;font-family:'Inter','Noto Sans Sinhala',sans-serif;font-size:${fontSize};line-height:1.34;color:#000;break-inside:avoid;page-break-inside:avoid;">
      <div style="text-align:${align};">
        ${shop.showLogo ? `<img src="${customLogo}" alt="Logo" style="max-height:${shop.logoSize === 'SMALL' ? 34 : shop.logoSize === 'LARGE' ? 62 : 46}px;max-width:68%;width:auto;height:auto;object-fit:contain;margin-bottom:5px;display:${align === 'left' ? 'inline-block' : 'block'};margin-left:${align === 'left' ? '0' : 'auto'};margin-right:${align === 'left' ? '0' : 'auto'};" />` : ''}
        <div style="font-size:${(shop.name || '').length > 24 ? '1.16em' : '1.26em'};font-weight:800;">${escapeHtml(shop.name || 'BILLQIVA')}</div>
        ${shop.headerNote ? `<div>${escapeHtml(shop.headerNote)}</div>` : ''}
        ${shop.showAddress && shop.address ? `<div>${escapeHtml(shop.address)}</div>` : ''}
        ${shop.showPhone && shop.phone ? `<div>Tel: ${escapeHtml(shop.phone)}</div>` : ''}
        ${(shop.showBrn && shop.brn) || (shop.showTin && shop.tin) ? `<div style="font-size:0.86em;">${[shop.showBrn && shop.brn ? `BRN: ${shop.brn}` : '', shop.showTin && shop.tin ? `TIN: ${shop.tin}` : ''].filter(Boolean).map(escapeHtml).join('  •  ')}</div>` : ''}
      </div>
      <div style="border-top:1.5px solid #000;margin:6px 0 4px 0;"></div>
      <div style="display:grid;grid-template-columns:1fr 1fr;gap:2px 6px;font-size:0.88em;">
        <div>${shop.showDateTime ? `DATE: ${escapeHtml(dateOnly)}` : ''}</div>
        <div style="font-weight:700;">INV : ${escapeHtml(sale.invoiceNumber)}</div>
        <div>${shop.showDateTime && timeOnly ? `TIME: ${escapeHtml(timeOnly)}` : ''}</div>
        <div>${shop.showCashier && sale.cashierName ? `USER: ${escapeHtml(sale.cashierName)}` : ''}</div>
        <div>${shop.showCustomer && sale.customerName ? `CUS : ${escapeHtml(sale.customerName)}` : ''}</div>
        <div>PAY : ${escapeHtml(sale.paymentMethod)}</div>
      </div>
      <div style="border-top:1.5px solid #000;margin:5px 0 3px 0;"></div>
      <div style="display:grid;grid-template-columns:22px 1fr 44px 58px 66px;font-size:0.84em;font-weight:800;padding:1px 0;">
        <span>LN</span>
        <span>ITEM</span>
        <span style="text-align:right;">QTY</span>
        <span style="text-align:right;">PRICE</span>
        <span style="text-align:right;">AMOUNT</span>
      </div>
      <div style="border-top:1.5px solid #000;margin:3px 0 5px 0;"></div>
      ${rowsHtml}
      <div style="border-top:1.5px solid #000;margin:5px 0;"></div>
      <div style="display:flex;justify-content:space-between;"><span>Subtotal</span><span>${escapeHtml(formatMoney(sale.subtotalCents, cur))}</span></div>
      ${shop.showDiscounts && totalDisc > 0 ? `<div style="display:flex;justify-content:space-between;"><span>Discount</span><span>-${escapeHtml(formatMoney(totalDisc, cur))}</span></div>` : ''}
      ${sale.taxCents > 0 ? `<div style="display:flex;justify-content:space-between;"><span>Tax (${shop.taxRate}%)</span><span>${escapeHtml(formatMoney(sale.taxCents, cur))}</span></div>` : ''}
      <div style="display:flex;justify-content:space-between;font-size:1.22em;font-weight:800;margin-top:4px;"><span>TOTAL</span><span>${escapeHtml(formatMoney(sale.grandTotalCents, cur))}</span></div>
      ${
        shop.showPaymentBreakdown
          ? `<div style="border-top:1px dashed #000;margin:5px 0;"></div>
             <div style="display:flex;justify-content:space-between;"><span>Paid (${escapeHtml(sale.paymentMethod)})</span><span>${escapeHtml(formatMoney(sale.paidAmountCents, cur))}</span></div>
             ${sale.changeAmountCents > 0 ? `<div style="display:flex;justify-content:space-between;font-weight:700;"><span>Change</span><span>${escapeHtml(formatMoney(sale.changeAmountCents, cur))}</span></div>` : ''}
             ${sale.creditAmountCents > 0 ? `<div style="display:flex;justify-content:space-between;font-weight:700;"><span>Balance Due</span><span>${escapeHtml(formatMoney(sale.creditAmountCents, cur))}</span></div>` : ''}`
          : ''
      }
      <div style="border-top:1px dashed #000;margin:5px 0;"></div>
      ${effectiveItems.length > 0 ? `<div style="text-align:center;font-size:0.88em;">Items: ${effectiveItems.length} • Qty: ${escapeHtml(formatQty(totalQty))}</div>` : ''}
      ${shop.showDiscounts && totalDisc > 0 ? `<div style="text-align:center;font-weight:800;margin-top:4px;">★ You Saved ${escapeHtml(formatMoney(totalDisc, cur))}! ★</div>` : ''}
      <div style="text-align:center;margin-top:5px;white-space:pre-line;">${escapeHtml(footerText)}</div>
      ${shop.showAppBranding ? `<div style="text-align:center;font-size:0.8em;color:#555;margin-top:4px;">Powered by BILLQIVA</div>` : ''}
    </div>
  `;

  injectPrintArea(
    html,
    `@page { size: ${effectiveMm}mm auto; margin: 0; } html, body { margin: 0 !important; padding: 0 !important; height: auto !important; overflow: visible !important; } #print-root { height: auto !important; }`
  );
}

export interface BarcodePrintJob {
  product: ProductDoc;
  barcodeValue: string;
  copies: number;
}

export interface BarcodePrintOptions {
  preset: BarcodeLabelPreset;
  customWidthMm?: number;
  customHeightMm?: number;
  showShopName: boolean;
  showPrice: boolean;
  showUnit: boolean;
  showCodeText: boolean;
}

export interface BarcodeSizeMeta {
  id: BarcodeLabelPreset;
  label: string;
  subtitle: string;
  widthMm: number;
  heightMm: number;
  isGapLabel: boolean;
  isTwoUp?: boolean;
  isA4?: boolean;
}

export const BARCODE_SIZE_OPTIONS: BarcodeSizeMeta[] = [
  { id: 'AUTO', label: 'Auto (Smart Printer)', subtitle: 'Auto-detect connected printer', widthMm: 0, heightMm: 0, isGapLabel: false },
  { id: '25x15', label: '25×15 mm', subtitle: 'Mini Jewelry / Small Packet', widthMm: 25, heightMm: 15, isGapLabel: true },
  { id: '30x15', label: '30×15 mm', subtitle: 'Compact Grocery / Pharmacy / Hardware', widthMm: 30, heightMm: 15, isGapLabel: true },
  { id: '30x20', label: '30×20 mm', subtitle: 'Small Price Sticker', widthMm: 30, heightMm: 20, isGapLabel: true },
  { id: '35x25', label: '35×25 mm', subtitle: 'Compact Retail Tag', widthMm: 35, heightMm: 25, isGapLabel: true },
  { id: '38x25', label: '38×25 mm', subtitle: 'Standard Retail Sticker', widthMm: 38, heightMm: 25, isGapLabel: true },
  { id: '40x20', label: '40×20 mm', subtitle: 'Wide Slim Sticker', widthMm: 40, heightMm: 20, isGapLabel: true },
  { id: '40x30', label: '40×30 mm', subtitle: 'Supermarket Standard (XP-365B)', widthMm: 40, heightMm: 30, isGapLabel: true },
  { id: '50x25', label: '50×25 mm', subtitle: 'Wide Compact Sticker', widthMm: 50, heightMm: 25, isGapLabel: true },
  { id: '50x30', label: '50×30 mm', subtitle: 'Wide Retail / Apparel Tag', widthMm: 50, heightMm: 30, isGapLabel: true },
  { id: '50x40', label: '50×40 mm', subtitle: 'Large Product Info Label', widthMm: 50, heightMm: 40, isGapLabel: true },
  { id: '60x40', label: '60×40 mm', subtitle: 'Box / Shipping Sticker', widthMm: 60, heightMm: 40, isGapLabel: true },
  { id: '70x40', label: '70×40 mm', subtitle: 'Wholesale / Carton Label', widthMm: 70, heightMm: 40, isGapLabel: true },
  { id: '58MM', label: '58mm Roll', subtitle: 'Continuous 58mm Receipt Roll', widthMm: 58, heightMm: 28, isGapLabel: false },
  { id: '80MM_2UP', label: '80mm (2-Up)', subtitle: 'Twin Side-by-Side 80mm Roll', widthMm: 80, heightMm: 28, isGapLabel: false, isTwoUp: true },
  { id: 'A4_SHEET', label: 'A4 Sticker Sheet (3×8)', subtitle: 'Standard A4 Laser / Inkjet Sheet', widthMm: 64, heightMm: 31, isGapLabel: false, isA4: true },
  { id: 'CUSTOM', label: 'Custom Size (mm)', subtitle: 'Enter any Width × Height mm', widthMm: 30, heightMm: 15, isGapLabel: true },
];

export const DEFAULT_BARCODE_PRINT_OPTIONS: BarcodePrintOptions = {
  preset: 'AUTO',
  customWidthMm: 30,
  customHeightMm: 15,
  showShopName: true,
  showPrice: true,
  showUnit: true,
  showCodeText: true,
};

const BARCODE_OPTS_STORAGE_KEY = 'zelvo_barcode_label_opts_v1';

export function clampCustomLabelMm(widthMm?: number, heightMm?: number): { widthMm: number; heightMm: number } {
  const w = Math.min(80, Math.max(20, Math.round(Number(widthMm) || 30)));
  const h = Math.min(60, Math.max(12, Math.round(Number(heightMm) || 15)));
  return { widthMm: w, heightMm: h };
}

export function loadSavedBarcodePrintOptions(): BarcodePrintOptions {
  try {
    const raw = localStorage.getItem(BARCODE_OPTS_STORAGE_KEY);
    if (!raw) return { ...DEFAULT_BARCODE_PRINT_OPTIONS };
    const parsed = JSON.parse(raw) as Partial<BarcodePrintOptions>;
    const validPreset = BARCODE_SIZE_OPTIONS.some((o) => o.id === parsed.preset)
      ? (parsed.preset as BarcodeLabelPreset)
      : 'AUTO';
    const custom = clampCustomLabelMm(parsed.customWidthMm, parsed.customHeightMm);
    return {
      preset: validPreset,
      customWidthMm: custom.widthMm,
      customHeightMm: custom.heightMm,
      showShopName: parsed.showShopName ?? true,
      showPrice: parsed.showPrice ?? true,
      showUnit: parsed.showUnit ?? true,
      showCodeText: parsed.showCodeText ?? true,
    };
  } catch {
    return { ...DEFAULT_BARCODE_PRINT_OPTIONS };
  }
}

export function saveBarcodePrintOptions(opts: BarcodePrintOptions): BarcodePrintOptions {
  const custom = clampCustomLabelMm(opts.customWidthMm, opts.customHeightMm);
  const normalized: BarcodePrintOptions = {
    preset: opts.preset,
    customWidthMm: custom.widthMm,
    customHeightMm: custom.heightMm,
    showShopName: Boolean(opts.showShopName),
    showPrice: Boolean(opts.showPrice),
    showUnit: Boolean(opts.showUnit),
    showCodeText: Boolean(opts.showCodeText),
  };
  try {
    localStorage.setItem(BARCODE_OPTS_STORAGE_KEY, JSON.stringify(normalized));
  } catch {
    // ignore private-mode storage restrictions
  }
  return normalized;
}

export interface ResolvedWebLabelDimensions {
  preset: Exclude<BarcodeLabelPreset, 'AUTO'>;
  widthMm: number;
  heightMm: number;
  dotWidthPx: number;
  dotHeightPx: number;
  isGapLabel: boolean;
  isTwoUp: boolean;
  isA4: boolean;
  displayLabel: string;
}

export function resolveWebBarcodeDimensions(
  shop: ShopDoc,
  opts: BarcodePrintOptions,
  workMode: PrinterWorkMode = getStoredPrinterWorkMode()
): ResolvedWebLabelDimensions {
  const effective: Exclude<BarcodeLabelPreset, 'AUTO'> =
    opts.preset === 'AUTO'
      ? workMode === 'LABEL'
        ? '40x30'
        : shop.paperWidthMm === 80
        ? '80MM_2UP'
        : '58MM'
      : opts.preset;

  if (effective === 'CUSTOM') {
    const { widthMm, heightMm } = clampCustomLabelMm(opts.customWidthMm, opts.customHeightMm);
    return {
      preset: 'CUSTOM',
      widthMm,
      heightMm,
      dotWidthPx: widthMm * 8,
      dotHeightPx: heightMm * 8,
      isGapLabel: true,
      isTwoUp: false,
      isA4: false,
      displayLabel: `${widthMm}×${heightMm} mm (Custom)`,
    };
  }

  const meta = BARCODE_SIZE_OPTIONS.find((s) => s.id === effective) || BARCODE_SIZE_OPTIONS[7];
  const dotWidthPx = effective === '58MM' ? 384 : effective === '80MM_2UP' ? 576 : meta.widthMm * 8;
  const dotHeightPx = effective === '58MM' || effective === '80MM_2UP' ? 224 : meta.heightMm * 8;
  return {
    preset: effective,
    widthMm: meta.widthMm,
    heightMm: meta.heightMm,
    dotWidthPx,
    dotHeightPx,
    isGapLabel: meta.isGapLabel,
    isTwoUp: Boolean(meta.isTwoUp),
    isA4: Boolean(meta.isA4),
    displayLabel: meta.label,
  };
}

export function printBarcodeLabelsAutoSize(
  shop: ShopDoc,
  jobs: BarcodePrintJob[],
  opts: BarcodePrintOptions,
  workMode: PrinterWorkMode = getStoredPrinterWorkMode()
) {
  const dims = resolveWebBarcodeDimensions(shop, opts, workMode);
  const effective = dims.preset;
  const ultraCompact = dims.isGapLabel && dims.heightMm <= 17;
  const compact = dims.isGapLabel && dims.heightMm > 17 && dims.heightMm <= 22;
  const large = dims.isGapLabel && dims.heightMm >= 38;

  const svgHeight = ultraCompact ? 20 : compact ? 26 : large ? 48 : effective === '40x30' || effective === '38x25' || effective === '35x25' ? 32 : 38;
  const cur = shop.currency || 'LKR';
  const expanded: string[] = [];

  for (const job of jobs) {
    if (job.copies <= 0) continue;
    const svgSrc = renderBarcodeSvgDataUrl(job.barcodeValue, svgHeight);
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

  // Auto-customized typographic & spacing scale for every sticker size (down to 25×15 / 30×15 mm)
  const shopFs = ultraCompact ? '5.6px' : compact ? '7px' : large ? '10.5px' : '8.5px';
  const nameFs = ultraCompact ? (opts.showShopName ? '6.6px' : '7.5px') : compact ? '8.5px' : large ? '12.5px' : '10px';
  const codeFs = ultraCompact ? '5.4px' : compact ? '7px' : large ? '10px' : '8.5px';
  const priceFs = ultraCompact ? (opts.showShopName ? '7.2px' : '8.2px') : compact ? '9.5px' : large ? '14px' : '11.5px';
  const barCssH = ultraCompact
    ? opts.showShopName && opts.showCodeText && opts.showPrice
      ? '4.6mm'
      : '5.8mm'
    : compact
    ? '6.8mm'
    : large
    ? '13mm'
    : dims.isGapLabel
    ? `${Math.max(6.5, Math.min(13, dims.heightMm * 0.34)).toFixed(1)}mm`
    : '34px';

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
  } else {
    const padMm = ultraCompact ? '0.6mm 0.9mm' : compact ? '1mm 1.2mm' : '1.4mm 1.5mm';
    pageCss = `@page { size: ${dims.widthMm}mm ${dims.heightMm}mm; margin: 0; }`;
    containerStyle = `width:${dims.widthMm}mm;`;
    cardStyle = `width:${dims.widthMm}mm;height:${dims.heightMm}mm;padding:${padMm};text-align:center;display:flex;flex-direction:column;justify-content:center;align-items:center;overflow:hidden;page-break-after:always;gap:${ultraCompact ? '0.25mm' : '0.45mm'};`;
  }

  const html = `
    <style>
      .zelvo-lbl-wrap { font-family:'Inter','Noto Sans Sinhala',sans-serif; color:#000; line-height:1.12; ${containerStyle} }
      .zelvo-lbl-card { ${cardStyle} box-sizing:border-box; }
      .zelvo-lbl-shop { font-size:${shopFs}; font-weight:700; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; max-width:100%; }
      .zelvo-lbl-name { font-size:${nameFs}; font-weight:800; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; max-width:100%; }
      .zelvo-lbl-bar { max-width:96%; height:${barCssH}; object-fit:contain; display:block; }
      .zelvo-lbl-code { font-size:${codeFs}; font-family:monospace; letter-spacing:0.03em; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; max-width:100%; }
      .zelvo-lbl-price { font-size:${priceFs}; font-weight:800; white-space:nowrap; overflow:hidden; text-overflow:ellipsis; max-width:100%; }
    </style>
    <div class="zelvo-lbl-wrap">${expanded.join('')}</div>
  `;

  injectPrintArea(html, pageCss);
}
