import type { ProductDoc, ShopDoc } from './types';
import type { CategoryReportSummary } from './reportAnalytics';
import { DEFAULT_CATEGORIES, formatDateTime, formatPlain, formatQty, toCents } from './utils';

export interface XlsxSheetSpec {
  name: string;
  headers: string[];
  rows: string[][];
  numericCols?: number[];
  footerRow?: string[];
}

export interface ImportedProductDraft {
  name: string;
  barcode: string;
  sku: string;
  category: string;
  brand: string;
  unit: string;
  purchasePriceCents: number;
  sellingPriceCents: number;
  wholesalePriceCents: number;
  stockQty: number;
  minStock: number;
  supplierName: string;
}

export interface SpreadsheetParseOutput {
  items: ImportedProductDraft[];
  skipped: number;
  errors: string[];
}

const enc = new TextEncoder();
const dec = new TextDecoder('utf-8');

// Standard CRC-32 lookup table for ZIP archive entries
const CRC_TABLE = (() => {
  const tbl = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let k = 0; k < 8; k++) c = (c & 1) !== 0 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
    tbl[i] = c >>> 0;
  }
  return tbl;
})();

function crc32(data: Uint8Array): number {
  let c = 0xffffffff;
  for (let i = 0; i < data.length; i++) {
    c = CRC_TABLE[(c ^ data[i]) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
}

function buildStoreZip(entries: Array<{ name: string; bytes: Uint8Array }>): Uint8Array {
  const localChunks: Uint8Array[] = [];
  const centralChunks: Uint8Array[] = [];
  let offset = 0;

  for (const entry of entries) {
    const nameBytes = enc.encode(entry.name);
    const data = entry.bytes;
    const crc = crc32(data);

    const lh = new Uint8Array(30 + nameBytes.length);
    const ldv = new DataView(lh.buffer);
    ldv.setUint32(0, 0x04034b50, true);
    ldv.setUint16(4, 20, true);
    ldv.setUint16(6, 0x0800, true); // UTF-8 filename flag
    ldv.setUint16(8, 0, true); // STORE method
    ldv.setUint32(14, crc, true);
    ldv.setUint32(18, data.length, true);
    ldv.setUint32(22, data.length, true);
    ldv.setUint16(26, nameBytes.length, true);
    lh.set(nameBytes, 30);

    localChunks.push(lh, data);

    const ch = new Uint8Array(46 + nameBytes.length);
    const cdv = new DataView(ch.buffer);
    cdv.setUint32(0, 0x02014b50, true);
    cdv.setUint16(4, 20, true);
    cdv.setUint16(6, 20, true);
    cdv.setUint16(8, 0x0800, true);
    cdv.setUint16(10, 0, true);
    cdv.setUint32(16, crc, true);
    cdv.setUint32(20, data.length, true);
    cdv.setUint32(24, data.length, true);
    cdv.setUint16(28, nameBytes.length, true);
    cdv.setUint32(42, offset, true);
    ch.set(nameBytes, 46);
    centralChunks.push(ch);

    offset += lh.length + data.length;
  }

  const centralSize = centralChunks.reduce((s, a) => s + a.length, 0);
  const eocd = new Uint8Array(22);
  const edv = new DataView(eocd.buffer);
  edv.setUint32(0, 0x06054b50, true);
  edv.setUint16(8, entries.length, true);
  edv.setUint16(10, entries.length, true);
  edv.setUint32(12, centralSize, true);
  edv.setUint32(16, offset, true);

  const totalLen = offset + centralSize + eocd.length;
  const out = new Uint8Array(totalLen);
  let pos = 0;
  for (const c of localChunks) {
    out.set(c, pos);
    pos += c.length;
  }
  for (const c of centralChunks) {
    out.set(c, pos);
    pos += c.length;
  }
  out.set(eocd, pos);
  return out;
}

function escXml(v: string): string {
  return String(v ?? '')
    .replace(/[\x00-\x08\x0B\x0C\x0E-\x1F]/g, '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;')
    .replace(/'/g, '&apos;');
}

function colRef(idx: number): string {
  let n = idx + 1;
  let out = '';
  while (n > 0) {
    const r = (n - 1) % 26;
    out = String.fromCharCode(65 + r) + out;
    n = Math.floor((n - 1) / 26);
  }
  return out;
}

function parseColRef(ref: string): number {
  let col = 0;
  for (let i = 0; i < ref.length; i++) {
    const code = ref.charCodeAt(i);
    if (code >= 65 && code <= 90) col = col * 26 + (code - 64);
    else if (code >= 97 && code <= 122) col = col * 26 + (code - 96);
    else break;
  }
  return Math.max(0, col - 1);
}

function cleanSheetName(name: string, idx: number): string {
  const s = name.replace(/[\\/?*[\]:]/g, ' ').trim().slice(0, 31);
  return s || `Sheet${idx}`;
}

export function buildXlsxBytes(sheets: XlsxSheetSpec[]): Uint8Array {
  const nsMain = 'http://schemas.openxmlformats.org/spreadsheetml/2006/main';
  const nsRel = 'http://schemas.openxmlformats.org/officeDocument/2006/relationships';
  const nsPkgRel = 'http://schemas.openxmlformats.org/package/2006/relationships';
  const nsTypes = 'http://schemas.openxmlformats.org/package/2006/content-types';

  const entries: Array<{ name: string; bytes: Uint8Array }> = [];
  const addXml = (name: string, body: string) =>
    entries.push({ name, bytes: enc.encode(`<?xml version="1.0" encoding="UTF-8" standalone="yes"?>${body}`) });

  const sheetOverrides = sheets
    .map(
      (_, i) =>
        `<Override PartName="/xl/worksheets/sheet${i + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>`
    )
    .join('');

  addXml(
    '[Content_Types].xml',
    `<Types xmlns="${nsTypes}"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>${sheetOverrides}</Types>`
  );

  addXml(
    '_rels/.rels',
    `<Relationships xmlns="${nsPkgRel}"><Relationship Id="rId1" Type="${nsRel}/officeDocument" Target="xl/workbook.xml"/></Relationships>`
  );

  const wbSheets = sheets
    .map((s, i) => `<sheet name="${escXml(cleanSheetName(s.name, i + 1))}" sheetId="${i + 1}" r:id="rId${i + 1}"/>`)
    .join('');
  addXml('xl/workbook.xml', `<workbook xmlns="${nsMain}" xmlns:r="${nsRel}"><sheets>${wbSheets}</sheets></workbook>`);

  const wbRels =
    sheets
      .map((_, i) => `<Relationship Id="rId${i + 1}" Type="${nsRel}/worksheet" Target="worksheets/sheet${i + 1}.xml"/>`)
      .join('') +
    `<Relationship Id="rId${sheets.length + 1}" Type="${nsRel}/styles" Target="styles.xml"/>`;
  addXml('xl/_rels/workbook.xml.rels', `<Relationships xmlns="${nsPkgRel}">${wbRels}</Relationships>`);

  addXml(
    'xl/styles.xml',
    `<styleSheet xmlns="${nsMain}"><fonts count="3"><font><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font></fonts><fills count="4"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF1D4ED8"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFEFF6FF"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style="thin"><color rgb="FFCBD5E1"/></left><right style="thin"><color rgb="FFCBD5E1"/></right><top style="thin"><color rgb="FFCBD5E1"/></top><bottom style="thin"><color rgb="FFCBD5E1"/></bottom><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="3"><xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="2" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/></cellXfs></styleSheet>`
  );

  sheets.forEach((sheet, idx) => {
    const numSet = new Set(sheet.numericCols || []);
    const colCount = Math.max(
      1,
      sheet.headers.length,
      ...sheet.rows.map((r) => r.length),
      sheet.footerRow?.length || 0
    );
    const colsXml = Array.from({ length: colCount }, (_, c) => {
      let maxL = (sheet.headers[c] || '').length;
      sheet.rows.forEach((r) => {
        const l = (r[c] || '').length;
        if (l > maxL) maxL = l;
      });
      if (sheet.footerRow?.[c]) maxL = Math.max(maxL, sheet.footerRow[c].length);
      const w = Math.min(44, Math.max(11, maxL + 5));
      return `<col min="${c + 1}" max="${c + 1}" width="${w}" customWidth="1"/>`;
    }).join('');

    let rowNum = 1;
    const renderRow = (vals: string[], style: number, allowNum: boolean) => {
      const cells = vals
        .map((v, c) => {
          const ref = `${colRef(c)}${rowNum}`;
          const cleaned = String(v ?? '').replace(/,/g, '').trim();
          if (allowNum && numSet.has(c) && cleaned !== '' && Number.isFinite(Number(cleaned))) {
            return `<c r="${ref}" s="${style}"><v>${cleaned}</v></c>`;
          }
          return `<c r="${ref}" t="inlineStr" s="${style}"><is><t xml:space="preserve">${escXml(String(v ?? ''))}</t></is></c>`;
        })
        .join('');
      const xml = `<row r="${rowNum}">${cells}</row>`;
      rowNum++;
      return xml;
    };

    const rowsXml: string[] = [];
    if (sheet.headers.length > 0) rowsXml.push(renderRow(sheet.headers, 1, false));
    sheet.rows.forEach((r) => rowsXml.push(renderRow(r, 0, true)));
    if (sheet.footerRow) rowsXml.push(renderRow(sheet.footerRow, 2, true));

    addXml(
      `xl/worksheets/sheet${idx + 1}.xml`,
      `<worksheet xmlns="${nsMain}"><cols>${colsXml}</cols><sheetData>${rowsXml.join('')}</sheetData></worksheet>`
    );
  });

  return buildStoreZip(entries);
}

export function triggerBlobDownload(bytes: Uint8Array | string, fileName: string, mime: string) {
  const blobPart: BlobPart = typeof bytes === 'string' ? bytes : new Uint8Array(bytes);
  const blob = new Blob([blobPart], { type: mime });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = fileName;
  document.body.appendChild(a);
  a.click();
  setTimeout(() => {
    URL.revokeObjectURL(url);
    a.remove();
  }, 1500);
}

// =========================================================================
// NATIVE .XLSX + .CSV/.TSV READER
// =========================================================================
async function inflateRawBytes(compressed: Uint8Array): Promise<Uint8Array> {
  if (typeof DecompressionStream === 'undefined') {
    throw new Error('Browser cannot decompress compressed .xlsx. Save as CSV or use modern Chrome/Safari.');
  }
  const ds = new DecompressionStream('deflate-raw');
  const writer = ds.writable.getWriter();
  const payload = new Uint8Array(compressed);
  void writer.write(payload).then(() => writer.close());
  const chunks: Uint8Array[] = [];
  const reader = ds.readable.getReader();
  while (true) {
    const { done, value } = await reader.read();
    if (done) break;
    if (value) chunks.push(value);
  }
  const total = chunks.reduce((s, c) => s + c.length, 0);
  const out = new Uint8Array(total);
  let pos = 0;
  for (const ch of chunks) {
    out.set(ch, pos);
    pos += ch.length;
  }
  return out;
}

async function unzipXlsxEntries(buf: Uint8Array): Promise<Map<string, Uint8Array>> {
  const map = new Map<string, Uint8Array>();
  const dv = new DataView(buf.buffer, buf.byteOffset, buf.byteLength);

  // Locate End of Central Directory (EOCD) signature 0x06054b50 from the tail
  let eocdOffset = -1;
  for (let i = buf.length - 22; i >= Math.max(0, buf.length - 65558); i--) {
    if (dv.getUint32(i, true) === 0x06054b50) {
      eocdOffset = i;
      break;
    }
  }
  if (eocdOffset < 0) throw new Error('Invalid .xlsx ZIP archive');

  const entryCount = dv.getUint16(eocdOffset + 10, true);
  let cdPtr = dv.getUint32(eocdOffset + 16, true);

  for (let i = 0; i < entryCount && cdPtr + 46 <= buf.length; i++) {
    if (dv.getUint32(cdPtr, true) !== 0x02014b50) break;
    const method = dv.getUint16(cdPtr + 10, true);
    const compSize = dv.getUint32(cdPtr + 20, true);
    const nameLen = dv.getUint16(cdPtr + 28, true);
    const extraLen = dv.getUint16(cdPtr + 30, true);
    const commentLen = dv.getUint16(cdPtr + 32, true);
    const localOff = dv.getUint32(cdPtr + 42, true);
    const entryName = dec.decode(buf.subarray(cdPtr + 46, cdPtr + 46 + nameLen)).toLowerCase();
    cdPtr += 46 + nameLen + extraLen + commentLen;

    const needed =
      entryName === 'xl/sharedstrings.xml' ||
      (entryName.startsWith('xl/worksheets/sheet') && entryName.endsWith('.xml'));
    if (!needed) continue;

    if (localOff + 30 > buf.length || dv.getUint32(localOff, true) !== 0x04034b50) continue;
    const lNameLen = dv.getUint16(localOff + 26, true);
    const lExtraLen = dv.getUint16(localOff + 28, true);
    const dataStart = localOff + 30 + lNameLen + lExtraLen;
    const rawSlice = buf.subarray(dataStart, dataStart + compSize);

    if (method === 0) {
      map.set(entryName, rawSlice);
    } else if (method === 8) {
      map.set(entryName, await inflateRawBytes(rawSlice));
    }
  }
  return map;
}

async function parseXlsxToMatrix(bytes: Uint8Array): Promise<string[][]> {
  const entries = await unzipXlsxEntries(bytes);
  const sheetBytes =
    entries.get('xl/worksheets/sheet1.xml') ||
    Array.from(entries.entries()).find(([k]) => k.startsWith('xl/worksheets/sheet'))?.[1];
  if (!sheetBytes) return [];

  const parser = new DOMParser();
  const sharedStrings: string[] = [];
  const ssBytes = entries.get('xl/sharedstrings.xml');
  if (ssBytes) {
    const ssDoc = parser.parseFromString(dec.decode(ssBytes), 'application/xml');
    const siList = ssDoc.getElementsByTagName('si');
    for (let i = 0; i < siList.length; i++) {
      const tNodes = siList[i].getElementsByTagName('t');
      let s = '';
      for (let j = 0; j < tNodes.length; j++) s += tNodes[j].textContent || '';
      sharedStrings.push(s);
    }
  }

  const sheetDoc = parser.parseFromString(dec.decode(sheetBytes), 'application/xml');
  const rowNodes = sheetDoc.getElementsByTagName('row');
  const out: string[][] = [];

  for (let r = 0; r < rowNodes.length; r++) {
    const cNodes = rowNodes[r].getElementsByTagName('c');
    if (cNodes.length === 0) continue;
    const map = new Map<number, string>();
    let maxCol = -1;
    let fallback = 0;
    for (let ci = 0; ci < cNodes.length; ci++) {
      const cel = cNodes[ci];
      const ref = cel.getAttribute('r') || '';
      const colIdx = ref ? parseColRef(ref) : fallback;
      fallback = colIdx + 1;
      if (colIdx > maxCol) maxCol = colIdx;

      const t = cel.getAttribute('t') || '';
      let val = '';
      if (t === 's') {
        const idx = parseInt(cel.getElementsByTagName('v')[0]?.textContent?.trim() || '', 10);
        val = Number.isFinite(idx) && idx >= 0 && idx < sharedStrings.length ? sharedStrings[idx] : '';
      } else if (t === 'inlineStr') {
        const tNodes = cel.getElementsByTagName('t');
        for (let k = 0; k < tNodes.length; k++) val += tNodes[k].textContent || '';
      } else if (t === 'b') {
        val = cel.getElementsByTagName('v')[0]?.textContent?.trim() === '1' ? 'TRUE' : 'FALSE';
      } else {
        val = cel.getElementsByTagName('v')[0]?.textContent || '';
      }
      map.set(colIdx, val);
    }
    if (maxCol >= 0) {
      out.push(Array.from({ length: maxCol + 1 }, (_, i) => map.get(i) || ''));
    }
  }
  return out;
}

function parseDelimitedText(raw: string): string[][] {
  const text = raw.replace(/^\uFEFF/, '');
  const firstLine = text.split(/\r?\n/).find((l) => l.trim().length > 0) || '';
  const tabCount = (firstLine.match(/\t/g) || []).length;
  const commaCount = (firstLine.match(/,/g) || []).length;
  const semiCount = (firstLine.match(/;/g) || []).length;
  const delim = tabCount > commaCount ? '\t' : semiCount > commaCount ? ';' : ',';

  const rows: string[][] = [];
  let row: string[] = [];
  let field = '';
  let inQuotes = false;

  for (let i = 0; i < text.length; i++) {
    const ch = text[i];
    if (inQuotes) {
      if (ch === '"') {
        if (text[i + 1] === '"') {
          field += '"';
          i++;
        } else inQuotes = false;
      } else field += ch;
    } else if (ch === '"') {
      inQuotes = true;
    } else if (ch === delim) {
      row.push(field);
      field = '';
    } else if (ch === '\r') {
      row.push(field);
      field = '';
      rows.push(row);
      row = [];
      if (text[i + 1] === '\n') i++;
    } else if (ch === '\n') {
      row.push(field);
      field = '';
      rows.push(row);
      row = [];
    } else {
      field += ch;
    }
  }
  if (field.length > 0 || row.length > 0) {
    row.push(field);
    rows.push(row);
  }
  return rows;
}

function cleanBarcodeValue(raw: string): string {
  const t = (raw || '').trim();
  if (!t) return '';
  if (/^\d+\.0+$/.test(t)) return t.split('.')[0];
  if (/^\d+(\.\d+)?[eE][+-]?\d+$/.test(t)) {
    const n = Number(t);
    if (Number.isFinite(n)) return Math.round(n).toString();
  }
  return t;
}

function matrixToProducts(rawMatrix: string[][]): SpreadsheetParseOutput {
  const rows = rawMatrix.filter((r) => r.some((c) => c.trim().length > 0));
  if (rows.length === 0) return { items: [], skipped: 0, errors: ['File is empty.'] };

  let headerIdx = rows.findIndex((r) =>
    r.some((cell) => {
      const l = cell.trim().toLowerCase();
      return l === 'product name' || l === 'name' || l === 'item name' || l.includes('product name') || l.includes('භාණ්ඩය');
    })
  );
  if (headerIdx < 0) headerIdx = 0;
  const header = rows[headerIdx].map((h) => h.trim().toLowerCase());

  const col = (...aliases: string[]): number => {
    for (const a of aliases) {
      const exact = header.findIndex((h) => h === a);
      if (exact >= 0) return exact;
    }
    for (const a of aliases) {
      const partial = header.findIndex((h) => h.includes(a));
      if (partial >= 0) return partial;
    }
    return -1;
  };

  const iName = col('product name', 'item name', 'name', 'item', 'භාණ්ඩයේ නම', 'භාණ්ඩය');
  if (iName < 0) {
    return {
      items: [],
      skipped: Math.max(0, rows.length - 1),
      errors: ["Missing 'Product Name' column. Please download and fill the ZELVO sample template."],
    };
  }
  const iBarcode = col('barcode', 'ean', 'upc', 'බාර්කෝඩ්');
  const iSku = col('sku', 'item code', 'code');
  const iCat = col('category', 'cat', 'වර්ගය');
  const iBrand = col('brand', 'සන්නාමය');
  const iCost = col('purchase cost', 'purchase price', 'cost price', 'cost', 'purchase', 'buy', 'ගත් මිල');
  const iSell = col('selling price', 'retail price', 'selling', 'retail', 'price', 'විකුණුම් මිල', 'මිල');
  const iWholesale = col('wholesale price', 'wholesale', 'තොග මිල');
  const iStock = col('stock qty', 'stock', 'qty', 'quantity', 'තොගය');
  const iMin = col('min stock', 'min', 'අවම තොගය');
  const iUnit = col('unit', 'ඒකකය');
  const iSup = col('supplier', 'සැපයුම්කරු');

  const items: ImportedProductDraft[] = [];
  const errors: string[] = [];
  let skipped = 0;

  for (let r = headerIdx + 1; r < rows.length; r++) {
    const row = rows[r];
    if (row.every((c) => !c.trim())) continue;
    const name = (row[iName] || '').trim();
    if (!name) {
      skipped++;
      errors.push(`Row ${r + 1}: missing product name`);
      continue;
    }
    const str = (idx: number, def = '') => (idx >= 0 ? (row[idx] || '').trim() || def : def);
    const num = (idx: number, def = 0) => {
      if (idx < 0) return def;
      const v = parseFloat((row[idx] || '').replace(/,/g, '').trim());
      return Number.isFinite(v) ? v : def;
    };

    items.push({
      name: name.slice(0, 160),
      barcode: cleanBarcodeValue(str(iBarcode)).slice(0, 80),
      sku: cleanBarcodeValue(str(iSku)).slice(0, 80),
      category: str(iCat, 'General').slice(0, 80),
      brand: str(iBrand).slice(0, 80),
      unit: str(iUnit, 'pcs').toLowerCase().slice(0, 24),
      purchasePriceCents: toCents(str(iCost, '0')),
      sellingPriceCents: toCents(str(iSell, '0')),
      wholesalePriceCents: toCents(str(iWholesale, '0')),
      stockQty: num(iStock, 0),
      minStock: Math.max(0, num(iMin, 5)),
      supplierName: str(iSup).slice(0, 120),
    });
  }

  return { items, skipped, errors };
}

export async function parseProductImportFile(file: File): Promise<SpreadsheetParseOutput> {
  const buf = new Uint8Array(await file.arrayBuffer());
  if (buf.length === 0) return { items: [], skipped: 0, errors: ['Selected file is empty.'] };
  const isZip = buf.length >= 4 && buf[0] === 0x50 && buf[1] === 0x4b && buf[2] === 0x03 && buf[3] === 0x04;
  if (isZip || file.name.toLowerCase().endsWith('.xlsx')) {
    try {
      const matrix = await parseXlsxToMatrix(buf);
      return matrixToProducts(matrix);
    } catch (err) {
      return {
        items: [],
        skipped: 0,
        errors: [`Could not read Excel (.xlsx): ${err instanceof Error ? err.message : 'Invalid file'}`],
      };
    }
  }
  const text = dec.decode(buf);
  return matrixToProducts(parseDelimitedText(text));
}

// =========================================================================
// DOWNLOADABLE TEMPLATES & EXPORTS
// =========================================================================
export function downloadExcelFullSampleTemplate() {
  const bytes = buildXlsxBytes([
    {
      name: 'Products',
      headers: [
        'Product Name',
        'Barcode',
        'Category',
        'Unit',
        'Selling Price',
        'Purchase Cost',
        'Wholesale Price',
        'Stock Qty',
        'Min Stock',
        'Brand',
        'SKU',
        'Supplier',
      ],
      rows: [
        ['Keeri Samba Rice (කීරි සම්බා 1kg)', '4791000000019', 'Groceries', 'kg', '260.00', '230.00', '245.00', '50', '10', 'Araliya', 'RICE-01', 'Lanka Mills'],
        ['Anchor Full Cream Milk 400g', '4791000000026', 'Dairy', 'pkt', '1050.00', '960.00', '1010.00', '24', '5', 'Anchor', 'MLK-400', 'Fonterra'],
        ['Coconut Oil (පොල් තෙල් 1L)', '4791000000033', 'Groceries', 'l', '780.00', '690.00', '740.00', '20', '5', 'Marina', 'OIL-1L', 'Marina Foods'],
        ['Sunlight Soap 115g', '4791000000040', 'Personal Care', 'pcs', '155.00', '135.00', '145.00', '60', '12', 'Unilever', 'SOP-01', 'Unilever SL'],
        ['Red Dhal (පරිප්පු 1kg)', '4791000000057', 'Groceries', 'kg', '320.00', '280.00', '300.00', '35', '8', 'Local', 'DHL-01', 'Pettah Wholesale'],
      ],
      numericCols: [4, 5, 6, 7, 8],
    },
    {
      name: 'Guide',
      headers: ['Column', 'Required?', 'Example', 'සිංහල උපදෙස්'],
      rows: [
        ['Product Name', 'YES', 'Keeri Samba Rice 1kg', 'භාණ්ඩයේ නම (අනිවාර්යයි)'],
        ['Barcode', 'Optional', '4791000000019', 'බාර්කෝඩ් අංකය (හිස්ව තැබිය හැක)'],
        ['Category', 'Optional', 'Groceries, Dairy, Pharmacy', 'භාණ්ඩ වර්ගය'],
        ['Unit', 'Optional', 'pcs, kg, g, l, ml, m, pkt, box', 'මිනුම් ඒකකය'],
        ['Selling Price', 'Recommended', '260.00', 'විකුණුම් මිල'],
        ['Purchase Cost', 'Optional', '230.00', 'ගත් මිල (ලාභය ගණනයට)'],
        ['Stock Qty', 'Optional', '50', 'තොග ප්‍රමාණය'],
      ],
    },
  ]);
  triggerBlobDownload(
    bytes,
    'ZELVO-Excel-Product-Template.xlsx',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
  );
}

export function downloadPhoneCompactExcelTemplate() {
  const bytes = buildXlsxBytes([
    {
      name: 'PhoneProducts',
      headers: ['Product Name', 'Selling Price', 'Purchase Cost', 'Unit', 'Stock Qty', 'Category', 'Barcode'],
      rows: [
        ['Keeri Samba Rice 1kg', '260', '230', 'kg', '50', 'Groceries', '4791000000019'],
        ['Anchor Milk 400g', '1050', '960', 'pkt', '24', 'Dairy', '4791000000026'],
        ['Sunlight Soap 115g', '155', '135', 'pcs', '60', 'Personal Care', '4791000000040'],
      ],
      numericCols: [1, 2, 4],
    },
  ]);
  triggerBlobDownload(
    bytes,
    'ZELVO-Phone-Sheet-Template.xlsx',
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
  );
}

export function downloadPhoneEasyFillHtmlForm(shop: ShopDoc, categories: string[]) {
  const catList = Array.from(new Set([...categories.filter((c) => c !== 'All' && c.trim()), ...DEFAULT_CATEGORIES]));
  const esc = (s: string) => s.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');
  const html = `<!DOCTYPE html>
<html lang="si"><head><meta charset="UTF-8"/><meta name="viewport" content="width=device-width,initial-scale=1,maximum-scale=1"/>
<title>ZELVO Phone Product Fill — ${esc(shop.name)}</title>
<style>
*{box-sizing:border-box;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,'Noto Sans Sinhala',sans-serif}
body{margin:0;background:#f1f5f9;color:#0f172a;padding:12px 12px 108px}
.hero{background:linear-gradient(135deg,#1d4ed8,#1e3a8a);color:#fff;border-radius:18px;padding:16px;margin-bottom:12px}
.hero h1{margin:0 0 4px;font-size:19px}.hero p{margin:0;font-size:12.5px;opacity:.92}
.steps{background:#eff6ff;border:1px solid #bfdbfe;border-radius:14px;padding:12px;margin-bottom:12px;font-size:12.5px;color:#1e3a8a;line-height:1.5}
.card{background:#fff;border:1.5px solid #e2e8f0;border-radius:16px;padding:14px;margin-bottom:12px}
.grid2{display:grid;grid-template-columns:1fr 1fr;gap:8px}.field{margin-bottom:8px}
label{display:block;font-size:11.5px;font-weight:700;color:#64748b;margin-bottom:3px}
input,select{width:100%;padding:10px;border:1.5px solid #cbd5e1;border-radius:11px;font-size:15px;background:#fff}
.bar{position:fixed;left:0;right:0;bottom:0;background:#fff;border-top:1.5px solid #e2e8f0;padding:10px 12px;display:flex;gap:8px}
.btn{border:none;border-radius:12px;padding:12px;font-weight:800;font-size:14px;cursor:pointer;flex:1}
.b-blue{background:#1d4ed8;color:#fff}.b-green{background:#059669;color:#fff}.b-red{background:#fef2f2;color:#dc2626;border:1px solid #fecaca;padding:6px 10px;flex:0}
.badge{background:#dbeafe;color:#1e40af;padding:3px 10px;border-radius:999px;font-size:12px;font-weight:800}
</style></head><body>
<div class="hero"><h1>ZELVO Phone Product Fill (${esc(shop.name)})</h1><p>Excel නැතුව Phone එකෙන්ම බඩු Type කරලා එක පාර ZELVO App එකට Import කරන්න!</p></div>
<div class="steps">1️⃣ බඩු වල නම, මිල, ඒකකය, තොගය Type කරන්න.<br/>2️⃣ <b>+ Next Item</b> ඔබලා ඕන තරම් බඩු ඇඩ් කරන්න.<br/>3️⃣ කොළ පාට <b>Save for ZELVO</b> ඔබලා Download වෙන file එක ZELVO → Inventory → Import තැනින් තෝරන්න!</div>
<div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:10px"><span class="badge" id="cnt">0 Items</span><button class="btn b-red" onclick="clearAll()">Clear All</button></div>
<div id="list"></div>
<div class="bar"><button class="btn b-blue" onclick="addRow()">+ Next Item</button><button class="btn b-green" onclick="saveCsv()">✓ Save for ZELVO</button></div>
<script>
const CATS=${JSON.stringify(catList)};
const UNITS=['pcs','kg','g','l','ml','m','cm','pkt','box','btl','tin','doz'];
const KEY='zelvo_web_phone_fill_v1';
const DEF=[{name:'Keeri Samba Rice (කීරි සම්බා 1kg)',sell:'260',cost:'230',ws:'245',unit:'kg',stock:'50',cat:'Groceries',bc:'4791000000019'},{name:'Sunlight Soap 115g',sell:'155',cost:'135',ws:'145',unit:'pcs',stock:'60',cat:'Personal Care',bc:'4791000000040'}];
let items=[];try{items=JSON.parse(localStorage.getItem(KEY)||'null')||JSON.parse(JSON.stringify(DEF))}catch{items=JSON.parse(JSON.stringify(DEF))}
const ea=v=>String(v||'').replace(/&/g,'&amp;').replace(/"/g,'&quot;').replace(/</g,'&lt;');
function persist(){try{localStorage.setItem(KEY,JSON.stringify(items))}catch{}document.getElementById('cnt').textContent=items.filter(x=>(x.name||'').trim()).length+' Items Ready'}
function upd(i,k,v){items[i][k]=v;persist()}
function del(i){items.splice(i,1);if(!items.length)items.push({name:'',sell:'',cost:'',ws:'',unit:'pcs',stock:'',cat:CATS[0]||'General',bc:''});render()}
function clearAll(){if(!confirm('Clear all rows?'))return;items=[{name:'',sell:'',cost:'',ws:'',unit:'pcs',stock:'',cat:CATS[0]||'General',bc:''}];render()}
function addRow(){const lc=items.length?items[items.length-1].cat:CATS[0]||'General';items.push({name:'',sell:'',cost:'',ws:'',unit:'pcs',stock:'',cat:lc,bc:''});render();setTimeout(()=>window.scrollTo(0,document.body.scrollHeight),50)}
function render(){
  document.getElementById('list').innerHTML=items.map((it,i)=>{
    const co=Array.from(new Set([it.cat||'General',...CATS])).map(c=>'<option value="'+ea(c)+'"'+(c===it.cat?' selected':'')+'>'+ea(c)+'</option>').join('');
    const uo=UNITS.map(u=>'<option value="'+u+'"'+(u===(it.unit||'pcs')?' selected':'')+'>'+u+'</option>').join('');
    return '<div class="card"><div style="display:flex;justify-content:space-between;align-items:center;margin-bottom:8px"><span class="badge">Item #'+(i+1)+'</span><button class="btn b-red" onclick="del('+i+')">Remove</button></div>'+
      '<div class="field"><label>Product Name / භාණ්ඩයේ නම *</label><input value="'+ea(it.name)+'" oninput="upd('+i+',\'name\',this.value)" placeholder="e.g. Keeri Samba 1kg"/></div>'+
      '<div class="grid2"><div class="field"><label>Selling Price (${esc(shop.currency || 'LKR')})</label><input type="number" step="0.01" value="'+ea(it.sell)+'" oninput="upd('+i+',\'sell\',this.value)"/></div>'+
      '<div class="field"><label>Purchase Cost</label><input type="number" step="0.01" value="'+ea(it.cost)+'" oninput="upd('+i+',\'cost\',this.value)"/></div></div>'+
      '<div class="grid2"><div class="field"><label>Unit</label><select onchange="upd('+i+',\'unit\',this.value)">'+uo+'</select></div>'+
      '<div class="field"><label>Stock Qty</label><input type="number" step="0.01" value="'+ea(it.stock)+'" oninput="upd('+i+',\'stock\',this.value)"/></div></div>'+
      '<div class="grid2"><div class="field"><label>Category</label><select onchange="upd('+i+',\'cat\',this.value)">'+co+'</select></div>'+
      '<div class="field"><label>Barcode</label><input value="'+ea(it.bc)+'" oninput="upd('+i+',\'bc\',this.value)" placeholder="Optional"/></div></div></div>';
  }).join('');
  persist();
}
function ce(v){return '"'+String(v||'').replace(/"/g,'""')+'"'}
function saveCsv(){
  const ok=items.filter(x=>(x.name||'').trim());if(!ok.length){alert('Add at least 1 product name!');return}
  const h=['Product Name','Barcode','Category','Unit','Selling Price','Purchase Cost','Wholesale Price','Stock Qty','Min Stock'];
  const lines=[h.map(ce).join(',')];
  ok.forEach(x=>lines.push([x.name.trim(),x.bc||'',x.cat||'General',x.unit||'pcs',x.sell||'0',x.cost||'0',x.ws||'0',x.stock||'0','5'].map(ce).join(',')));
  const blob=new Blob(['\\uFEFF'+lines.join('\\r\\n')],{type:'text/csv;charset=utf-8'});
  const a=document.createElement('a');a.href=URL.createObjectURL(blob);a.download='ZELVO-Phone-Products-'+ok.length+'.csv';document.body.appendChild(a);a.click();setTimeout(()=>{URL.revokeObjectURL(a.href);a.remove()},1200);
}
render();
</script></body></html>`;
  triggerBlobDownload(html, 'ZELVO-Phone-Product-Fill.html', 'text/html;charset=utf-8');
}

export function downloadInventoryExcel(products: ProductDoc[]) {
  const active = products.filter((p) => !p.isDeleted);
  const bytes = buildXlsxBytes([
    {
      name: 'Inventory',
      headers: [
        'Product Name',
        'Barcode',
        'Category',
        'Unit',
        'Selling Price',
        'Purchase Cost',
        'Wholesale Price',
        'Stock Qty',
        'Min Stock',
        'Brand',
        'SKU',
      ],
      rows: active.map((p) => [
        p.name,
        p.barcode,
        p.category || 'General',
        p.unit || 'pcs',
        formatPlain(p.sellingPriceCents),
        formatPlain(p.purchasePriceCents),
        formatPlain(p.wholesalePriceCents),
        formatQty(p.stockQty),
        formatQty(p.minStock),
        p.brand || '',
        p.sku || '',
      ]),
      numericCols: [4, 5, 6, 7, 8],
    },
  ]);
  triggerBlobDownload(
    bytes,
    `ZELVO-Inventory-${active.length}.xlsx`,
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
  );
}

export function downloadCategoryReportExcel(shop: ShopDoc, report: CategoryReportSummary) {
  const cur = shop.currency || 'LKR';
  const bytes = buildXlsxBytes([
    {
      name: 'Category Report',
      headers: [
        'Category',
        'Distinct Items',
        'Qty Sold',
        `Sales (${cur})`,
        `Cost (${cur})`,
        `Profit (${cur})`,
        'Margin %',
        'Sales Share %',
      ],
      rows: report.categories.map((c) => [
        c.category,
        String(c.itemCount),
        formatQty(c.qtySold),
        formatPlain(c.revenueCents),
        formatPlain(c.costCents),
        formatPlain(c.profitCents),
        c.marginPercent.toFixed(1),
        c.sharePercent.toFixed(1),
      ]),
      numericCols: [1, 2, 3, 4, 5, 6, 7],
      footerRow: [
        `TOTAL (${report.categories.length} Categories)`,
        '',
        formatQty(report.totalQtySold),
        formatPlain(report.netRevenueCents),
        formatPlain(report.totalCostCents),
        formatPlain(report.grossProfitCents),
        report.marginPercent.toFixed(1),
        '100.0',
      ],
    },
    {
      name: 'Summary',
      headers: ['Metric', 'Value'],
      rows: [
        ['Shop Name', shop.name],
        ['Report Period', report.periodLabel],
        ['Bills Count', String(report.billsCount)],
        [`Net Revenue (${cur})`, formatPlain(report.netRevenueCents)],
        [`Cost of Goods Sold (${cur})`, formatPlain(report.totalCostCents)],
        [`Gross Profit (${cur})`, formatPlain(report.grossProfitCents)],
        [`Operating Expenses (${cur})`, formatPlain(report.expensesCents)],
        [`Net Profit (${cur})`, formatPlain(report.netProfitCents)],
        ['Gross Margin %', `${report.marginPercent.toFixed(1)}%`],
        [`Cash Collected (${cur})`, formatPlain(report.cashCents)],
        [`LankaQR / Bank (${cur})`, formatPlain(report.bankCents)],
        [`Card (${cur})`, formatPlain(report.cardCents)],
        [`Credit Issued (${cur})`, formatPlain(report.creditCents)],
      ],
    },
    {
      name: 'Invoices',
      headers: ['Invoice', 'Date', 'Customer', 'Status', 'Payment', `Total (${cur})`, `Profit (${cur})`, 'Items'],
      rows: report.filteredSales.map((s) => [
        s.invoiceNumber,
        formatDateTime(s.createdAt),
        s.customerName || 'Walk-in',
        s.status,
        s.paymentMethod,
        formatPlain(s.grandTotalCents - s.returnedTotalCents),
        formatPlain(s.profitCents),
        s.notes || '',
      ]),
      numericCols: [5, 6],
    },
  ]);

  const safePeriod = report.periodLabel.replace(/[^a-zA-Z0-9_-]+/g, '_').slice(0, 36);
  triggerBlobDownload(
    bytes,
    `ZELVO-Category-Report-${safePeriod}.xlsx`,
    'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'
  );
}
