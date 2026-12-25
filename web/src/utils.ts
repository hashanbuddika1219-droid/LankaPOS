export const DEFAULT_CATEGORIES = [
  'General',
  'Grocery',
  'Beverages',
  'Dairy',
  'Snacks',
  'Rice & Grains',
  'Spices',
  'Household',
  'Personal Care',
  'Hardware',
  'Pharmacy',
  'Stationery',
  'Electronics',
  'Bakery',
  'Clothing',
];

export const DEFAULT_UNITS = ['pcs', 'kg', 'g', 'L', 'ml', 'm', 'cm', 'ft', 'pkt', 'box', 'bottle', 'doz', 'bag', 'roll'];

export function toCents(val: string | number): number {
  const n = typeof val === 'number' ? val : parseFloat(String(val).replace(/,/g, '').trim());
  if (!Number.isFinite(n) || n < 0) return 0;
  return Math.min(Math.round(n * 100), 9_999_999_999_999);
}

export function formatMoney(cents: number, currency = 'LKR'): string {
  const neg = cents < 0;
  const abs = Math.abs(cents) / 100;
  const num = abs.toLocaleString('en-LK', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
  return `${neg ? '-' : ''}${currency} ${num}`;
}

export function formatPlain(cents: number): string {
  return (cents / 100).toLocaleString('en-LK', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
}

export function formatQty(qty: number): string {
  if (!Number.isFinite(qty)) return '0';
  const r = Math.round(qty * 1000) / 1000;
  return Number.isInteger(r) ? String(r) : r.toFixed(3).replace(/0+$/, '').replace(/\.$/, '');
}

export function formatDateTime(ms: number): string {
  try {
    return new Date(ms).toLocaleString('en-GB', {
      day: '2-digit',
      month: 'short',
      year: 'numeric',
      hour: '2-digit',
      minute: '2-digit',
    });
  } catch {
    return '';
  }
}

export function calculateEan13CheckDigit(first12: string): number {
  const clean = first12.replace(/\D/g, '').padEnd(12, '0').slice(0, 12);
  let sum = 0;
  for (let i = 0; i < 12; i++) {
    const d = clean.charCodeAt(i) - 48;
    sum += i % 2 === 0 ? d : d * 3;
  }
  return (10 - (sum % 10)) % 10;
}

export function generateEan13(seed = Date.now()): string {
  const rand = Math.floor(100 + Math.random() * 900);
  const first12 = `200${String(seed % 1_000_000).padStart(6, '0')}${rand}`.slice(0, 12);
  return `${first12}${calculateEan13CheckDigit(first12)}`;
}

export interface UnitQuickPreset {
  label: string;
  baseQty: number;
}

export function isFractionalUnit(unit: string): boolean {
  const u = unit.trim().toLowerCase();
  return ['kg', 'l', 'litre', 'liter', 'm', 'meter', 'metre', 'doz', 'dozen'].includes(u);
}

export function getUnitQuickPresets(unit: string): UnitQuickPreset[] {
  const u = unit.trim().toLowerCase();
  if (u === 'kg') {
    return [
      { label: '50 g', baseQty: 0.05 },
      { label: '100 g', baseQty: 0.1 },
      { label: '250 g', baseQty: 0.25 },
      { label: '500 g', baseQty: 0.5 },
      { label: '750 g', baseQty: 0.75 },
      { label: '1 kg', baseQty: 1 },
      { label: '2 kg', baseQty: 2 },
    ];
  }
  if (u === 'l' || u === 'litre' || u === 'liter') {
    return [
      { label: '100 ml', baseQty: 0.1 },
      { label: '250 ml', baseQty: 0.25 },
      { label: '500 ml', baseQty: 0.5 },
      { label: '750 ml', baseQty: 0.75 },
      { label: '1 L', baseQty: 1 },
      { label: '2 L', baseQty: 2 },
    ];
  }
  if (u === 'm' || u === 'meter' || u === 'metre') {
    return [
      { label: '25 cm', baseQty: 0.25 },
      { label: '50 cm', baseQty: 0.5 },
      { label: '1 ft', baseQty: 0.3048 },
      { label: '1 m', baseQty: 1 },
      { label: '2 m', baseQty: 2 },
      { label: '5 m', baseQty: 5 },
    ];
  }
  if (u === 'doz' || u === 'dozen') {
    return [
      { label: '1 pcs', baseQty: 1 / 12 },
      { label: '3 pcs', baseQty: 0.25 },
      { label: '6 pcs', baseQty: 0.5 },
      { label: '1 doz', baseQty: 1 },
    ];
  }
  return [
    { label: '1', baseQty: 1 },
    { label: '2', baseQty: 2 },
    { label: '5', baseQty: 5 },
    { label: '10', baseQty: 10 },
  ];
}

export function unitBreakdownSummary(unit: string, sellingPriceCents: number, currency = 'LKR'): string {
  if (sellingPriceCents <= 0) return '';
  const u = unit.trim().toLowerCase();
  if (u === 'kg') {
    return `100g: ${formatPlain(Math.round(sellingPriceCents * 0.1))} • 250g: ${formatPlain(Math.round(sellingPriceCents * 0.25))} • 500g: ${formatPlain(Math.round(sellingPriceCents * 0.5))}`;
  }
  if (u === 'l' || u === 'litre' || u === 'liter') {
    return `250ml: ${formatPlain(Math.round(sellingPriceCents * 0.25))} • 500ml: ${formatPlain(Math.round(sellingPriceCents * 0.5))}`;
  }
  if (u === 'm' || u === 'meter' || u === 'metre') {
    return `50cm: ${formatPlain(Math.round(sellingPriceCents * 0.5))} • 1ft: ${formatPlain(Math.round(sellingPriceCents * 0.3048))}`;
  }
  if (u === 'doz' || u === 'dozen') {
    return `1 pcs: ${currency} ${formatPlain(Math.round(sellingPriceCents / 12))}`;
  }
  return '';
}

export function makeId(prefix: string): string {
  const rand = Math.random().toString(36).slice(2, 10);
  return `${prefix}_${Date.now().toString(36)}_${rand}`;
}

export function isTodayMs(ms: number): boolean {
  const d = new Date(ms);
  const n = new Date();
  return d.getFullYear() === n.getFullYear() && d.getMonth() === n.getMonth() && d.getDate() === n.getDate();
}

export function detectDeviceLabel(): string {
  const ua = navigator.userAgent || '';
  if (/iPhone/i.test(ua)) return 'iPhone (ZELVO Web PWA)';
  if (/iPad/i.test(ua)) return 'iPad (ZELVO Web PWA)';
  if (/Android/i.test(ua)) return 'Android Browser (ZELVO Web)';
  if (/Macintosh/i.test(ua)) return 'Mac Desktop (ZELVO Web)';
  if (/Windows/i.test(ua)) return 'Windows PC (ZELVO Web)';
  return 'Web POS';
}
