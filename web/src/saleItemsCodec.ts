import type { CartItem, ProductDoc, SaleDoc } from './types';
import { formatQty } from './utils';

const MAX_NOTE_LEN = 980;

function cleanName(raw: string): string {
  return (raw || '')
    .replace(/[(),]/g, ' ')
    .replace(/\s+/g, ' ')
    .trim();
}

function cleanUnit(raw: string): string {
  return (raw || '').replace(/[(),@]/g, '').trim() || 'pcs';
}

function fmtCents(cents: number, compact: boolean): string {
  const safe = Math.max(0, Math.round(cents || 0));
  if (compact && safe % 100 === 0) return String(safe / 100);
  return (safe / 100).toFixed(2);
}

function formatEntry(it: CartItem, compact: boolean): string {
  const n = cleanName(it.name) || 'Item';
  const u = cleanUnit(it.unit);
  const q = formatQty(it.qty);
  const unitPrice = Math.max(0, Math.round(it.unitPriceCents || 0));
  const disc = Math.max(0, Math.round(it.discountCents || 0));
  const total = Math.max(0, Math.round(it.qty * unitPrice - disc));
  if (disc > 0) {
    return `${n} (${q} ${u} @ ${fmtCents(unitPrice, compact)} - ${fmtCents(disc, compact)} = ${fmtCents(total, compact)})`;
  }
  return `${n} (${q} ${u} @ ${fmtCents(unitPrice, compact)} = ${fmtCents(total, compact)})`;
}

/**
 * Encodes cart items into human-readable & machine-parseable `sale.notes` matching Android
 * `SaleItemsCodec.encodeItemsToNote` (fits cleanly within Firestore's 1000-char notes limit).
 */
export function encodeSaleItemsNote(cart: CartItem[]): string {
  if (!cart || cart.length === 0) return '';
  const full = cart.map((l) => formatEntry(l, false)).join(', ');
  if (full.length <= MAX_NOTE_LEN) return full;
  const compact = cart.map((l) => formatEntry(l, true)).join(', ');
  if (compact.length <= MAX_NOTE_LEN) return compact;
  let out = '';
  for (const l of cart) {
    const part = formatEntry({ ...l, name: cleanName(l.name).slice(0, 28) }, true);
    const sep = out ? ', ' : '';
    if (out.length + sep.length + part.length > MAX_NOTE_LEN) break;
    out += sep + part;
  }
  return out;
}

function parseRupeesToCents(raw: string | undefined): number {
  if (!raw) return 0;
  const num = parseFloat(raw.replace(/,/g, '').trim());
  return Number.isFinite(num) && num >= 0 ? Math.round(num * 100) : 0;
}

const ENTRY_RE = /([^,()]+?)\s*\(([^()]+)\)/g;
const STRUCTURED_BODY_RE =
  /^\s*([\d.]+)\s+([^\s@=]+(?:\s+[^\s@=]+)?)\s*@\s*([\d,.]+)(?:\s*-\s*([\d,.]+))?\s*=\s*([\d,.]+)\s*$/;
const LEGACY_BODY_RE = /^\s*([\d.]+)\s*(.*?)\s*$/;

/** Matches a sale line item back to an active catalog ProductDoc by productId, barcode/SKU, or normalized name. */
export function findMatchingProductDoc(
  item: { productId?: string; name?: string; barcode?: string },
  products: ProductDoc[]
): ProductDoc | undefined {
  const active = products.filter((p) => !p.isDeleted);
  const pid = (item.productId || '').trim();
  if (pid && !pid.startsWith('note_')) {
    const byId = active.find((p) => p.id === pid);
    if (byId) return byId;
  }
  const code = (item.barcode || '').trim().toLowerCase();
  if (code) {
    const byCode = active.find(
      (p) => (p.barcode || '').trim().toLowerCase() === code || (p.sku || '').trim().toLowerCase() === code
    );
    if (byCode) return byCode;
  }
  const rawLower = (item.name || '').trim().toLowerCase();
  if (!rawLower) return undefined;
  const exact = active.find((p) => (p.name || '').trim().toLowerCase() === rawLower);
  if (exact) return exact;
  const normalized = cleanName(item.name || '').toLowerCase();
  if (!normalized) return undefined;
  const byClean = active.find((p) => cleanName(p.name || '').toLowerCase() === normalized);
  if (byClean) return byClean;
  if (normalized.length >= 6) {
    const byPrefix = active.find((p) => {
      const cand = cleanName(p.name || '').toLowerCase();
      return cand.startsWith(normalized) || normalized.startsWith(cand);
    });
    if (byPrefix) return byPrefix;
  }
  return undefined;
}

/**
 * Resolves itemized receipt rows for ANY sale — returns explicit cart items when present,
 * otherwise parses `sale.notes` (both new structured `@ price = total` notes and legacy
 * `Name (qty unit)` notes enriched with live catalog prices when available).
 */
export function resolveReceiptItems(
  sale: SaleDoc,
  explicitItems: CartItem[] = [],
  products: ProductDoc[] = []
): CartItem[] {
  if (explicitItems && explicitItems.length > 0) return explicitItems;
  const clean = (sale.notes || '').trim();
  if (!clean) return [];

  interface RawParsed {
    name: string;
    qty: number;
    unit: string;
    unitPriceCents: number;
    discountCents: number;
    totalCents: number;
    hasExactPrice: boolean;
  }

  const rawList: RawParsed[] = [];
  ENTRY_RE.lastIndex = 0;
  let m: RegExpExecArray | null;
  while ((m = ENTRY_RE.exec(clean)) !== null) {
    const name = m[1].replace(/^,\s*/, '').trim();
    const body = m[2].trim();
    if (!name || !body) continue;

    const sm = STRUCTURED_BODY_RE.exec(body);
    if (sm) {
      const qty = parseFloat(sm[1]);
      if (!Number.isFinite(qty) || qty <= 0) continue;
      const unit = sm[2].trim() || 'pcs';
      const unitPriceCents = parseRupeesToCents(sm[3]);
      const discountCents = parseRupeesToCents(sm[4]);
      const totalCents = parseRupeesToCents(sm[5]);
      rawList.push({
        name,
        qty,
        unit,
        unitPriceCents,
        discountCents,
        totalCents: totalCents > 0 ? totalCents : Math.max(0, Math.round(qty * unitPriceCents - discountCents)),
        hasExactPrice: true,
      });
    } else {
      const lm = LEGACY_BODY_RE.exec(body);
      if (!lm) continue;
      const qty = parseFloat(lm[1]);
      if (!Number.isFinite(qty) || qty <= 0) continue;
      const unit = lm[2].trim() || 'pcs';
      rawList.push({
        name,
        qty,
        unit,
        unitPriceCents: 0,
        discountCents: 0,
        totalCents: 0,
        hasExactPrice: false,
      });
    }
  }

  if (rawList.length === 0) return [];

  const matched = rawList.map((r) => findMatchingProductDoc({ name: r.name }, products));
  const needsPrice = rawList.some((r) => !r.hasExactPrice);
  const expectedSub = Math.max(0, Math.round(sale.subtotalCents || 0));

  let finalList = rawList;
  if (needsPrice && products.length > 0) {
    const allFound = matched.every(Boolean);
    const retailSum = rawList.reduce((acc, r, idx) => {
      const p = matched[idx];
      return acc + (r.hasExactPrice ? r.totalCents : p ? Math.round(r.qty * p.sellingPriceCents) : 0);
    }, 0);
    const wholesaleSum = rawList.reduce((acc, r, idx) => {
      const p = matched[idx];
      const wp = p && p.wholesalePriceCents > 0 ? p.wholesalePriceCents : p?.sellingPriceCents || 0;
      return acc + (r.hasExactPrice ? r.totalCents : Math.round(r.qty * wp));
    }, 0);

    const useWholesale =
      allFound &&
      expectedSub > 0 &&
      Math.abs(wholesaleSum - expectedSub) <= 100 &&
      Math.abs(retailSum - expectedSub) > 100;

    finalList = rawList.map((r, idx) => {
      if (r.hasExactPrice) return r;
      const p = matched[idx];
      if (!p) return r;
      const price = useWholesale
        ? p.wholesalePriceCents > 0
          ? p.wholesalePriceCents
          : p.sellingPriceCents
        : p.sellingPriceCents;
      return {
        ...r,
        unitPriceCents: price,
        totalCents: price > 0 ? Math.round(r.qty * price) : 0,
      };
    });
  } else if (needsPrice && rawList.length === 1 && expectedSub > 0) {
    const only = rawList[0];
    const unitPriceCents = only.qty > 0 ? Math.round(expectedSub / only.qty) : expectedSub;
    finalList = [{ ...only, unitPriceCents, totalCents: expectedSub }];
  }

  return finalList.map((r, idx) => {
    const p = matched[idx];
    return {
      productId: p?.id || `note_${sale.id}_${idx}`,
      name: r.name,
      barcode: p?.barcode || '',
      unit: r.unit,
      qty: r.qty,
      purchasePriceCents: p?.purchasePriceCents || 0,
      unitPriceCents: r.unitPriceCents,
      discountCents: r.discountCents,
    };
  });
}
