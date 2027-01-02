/**
 * Zero-dependency native Office Open XML (.xlsx) writer for Web/Desktop Manufacturing ERP.
 * Produces real .xlsx workbooks with:
 * - Executive Summary first sheet + separate worksheets per report category
 * - Title & subtitle banners, bold navy header rows, frozen top header rows
 * - Automatic Excel AutoFilters, smart column widths, zebra row shading
 * - Real Excel =SUM(...) formulas on Total rows, #,##0.00 currency formats
 * - Conditional Green / Yellow / Red status badge cell fills
 * - Print-ready Landscape Fit-to-1-Page-Wide page setup
 */

export interface XlsxSheetSpec {
  name: string;
  titleBanner?: string;
  subtitleBanner?: string;
  headers: string[];
  rows: (string | number)[][];
  numericColumns?: number[];
  currencyColumns?: number[];
  sumFormulaColumns?: number[];
  footerRow?: (string | number)[];
  freezeHeader?: boolean;
  autoFilter?: boolean;
}

function escXml(v: unknown): string {
  return String(v ?? '')
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}

function colLetter(idx: number): string {
  let n = idx + 1;
  let s = '';
  while (n > 0) {
    const r = (n - 1) % 26;
    s = String.fromCharCode(65 + r) + s;
    n = Math.floor((n - 1) / 26);
  }
  return s;
}

function sanitizeSheetName(name: string, idx: number): string {
  const clean = name.replace(/[\\/?*[\]:]/g, ' ').trim().slice(0, 31);
  return clean || `Sheet ${idx}`;
}

function statusStyle(raw: string): number | null {
  const up = raw.trim().toUpperCase();
  if (['ON TARGET', 'OK', 'PASSED', 'GREEN', 'APPROVED', 'COMPLETED', 'SAVINGS', 'DELIVERED'].includes(up)) return 7;
  if (up.startsWith('OVER') || ['LOW STOCK', 'FAILED', 'RED', 'REJECTED', 'EXCESS', 'LOSS', 'CANCELLED'].includes(up)) return 8;
  if (['PENDING', 'ATTENTION', 'YELLOW', 'REWORK', 'MATERIALS PENDING', 'PENDING APPROVAL', 'QUALITY CHECKING'].includes(up)) return 9;
  return null;
}

function buildWorksheetXml(sheet: XlsxSheetSpec, isFirst: boolean): string {
  const numCols = new Set(sheet.numericColumns || []);
  const curCols = new Set(sheet.currencyColumns || []);
  const sumCols = new Set(sheet.sumFormulaColumns || []);
  const colCount = Math.max(
    1,
    sheet.headers.length,
    ...sheet.rows.map((r) => r.length),
    sheet.footerRow?.length || 0
  );

  const widths: number[] = [];
  for (let c = 0; c < colCount; c++) {
    let maxLen = String(sheet.headers[c] ?? '').length;
    for (const r of sheet.rows) {
      const l = String(r[c] ?? '').length;
      if (l > maxLen) maxLen = l;
    }
    if (sheet.footerRow) {
      const fl = String(sheet.footerRow[c] ?? '').length;
      if (fl > maxLen) maxLen = fl;
    }
    widths.push(Math.min(42, Math.max(12, maxLen + 5)));
  }

  const bannerRows = (sheet.titleBanner ? 1 : 0) + (sheet.subtitleBanner ? 1 : 0);
  const headerRowNum = bannerRows + 1;
  const firstDataRowNum = headerRowNum + 1;
  const lastDataRowNum = firstDataRowNum + sheet.rows.length - 1;

  const out: string[] = [];
  out.push('<?xml version="1.0" encoding="UTF-8" standalone="yes"?>');
  out.push('<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">');
  out.push('<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>');
  if (sheet.freezeHeader !== false && sheet.headers.length > 0) {
    out.push(
      `<sheetViews><sheetView${isFirst ? ' tabSelected="1"' : ''} workbookViewId="0"><pane ySplit="${headerRowNum}" topLeftCell="A${headerRowNum + 1}" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>`
    );
  }
  out.push('<cols>');
  for (let c = 0; c < colCount; c++) {
    out.push(`<col min="${c + 1}" max="${c + 1}" width="${widths[c]}" customWidth="1"/>`);
  }
  out.push('</cols><sheetData>');

  let rowNum = 1;
  if (sheet.titleBanner) {
    out.push(`<row r="${rowNum}" ht="24" customHeight="1"><c r="A${rowNum}" t="inlineStr" s="3"><is><t xml:space="preserve">${escXml(sheet.titleBanner)}</t></is></c></row>`);
    rowNum++;
  }
  if (sheet.subtitleBanner) {
    out.push(`<row r="${rowNum}" ht="18" customHeight="1"><c r="A${rowNum}" t="inlineStr" s="4"><is><t xml:space="preserve">${escXml(sheet.subtitleBanner)}</t></is></c></row>`);
    rowNum++;
  }
  if (sheet.headers.length > 0) {
    out.push(`<row r="${rowNum}" ht="22" customHeight="1">`);
    sheet.headers.forEach((h, c) => {
      out.push(`<c r="${colLetter(c)}${rowNum}" t="inlineStr" s="1"><is><t xml:space="preserve">${escXml(h)}</t></is></c>`);
    });
    out.push('</row>');
    rowNum++;
  }

  sheet.rows.forEach((row, rIdx) => {
    const zebra = rIdx % 2 === 1;
    out.push(`<row r="${rowNum}">`);
    row.forEach((val, c) => {
      const ref = `${colLetter(c)}${rowNum}`;
      const isCur = curCols.has(c);
      const isNum = numCols.has(c) || isCur;
      const raw = String(val ?? '');
      const cleaned = raw.replace(/,/g, '').trim();
      const parsed = isNum && cleaned !== '' ? Number(cleaned) : Number.NaN;
      if (Number.isFinite(parsed)) {
        const st = isCur ? (zebra ? 11 : 5) : (zebra ? 10 : 0);
        out.push(`<c r="${ref}" s="${st}"><v>${parsed}</v></c>`);
      } else {
        const st = statusStyle(raw) ?? (zebra ? 10 : 0);
        out.push(`<c r="${ref}" t="inlineStr" s="${st}"><is><t xml:space="preserve">${escXml(raw)}</t></is></c>`);
      }
    });
    out.push('</row>');
    rowNum++;
  });

  if (sheet.footerRow) {
    out.push(`<row r="${rowNum}" ht="21" customHeight="1">`);
    sheet.footerRow.forEach((val, c) => {
      const colL = colLetter(c);
      const ref = `${colL}${rowNum}`;
      const isCur = curCols.has(c);
      const st = isCur ? 6 : 2;
      const raw = String(val ?? '');
      const cleaned = raw.replace(/,/g, '').trim();
      const parsed = cleaned !== '' ? Number(cleaned) : Number.NaN;
      if (sumCols.has(c) && sheet.rows.length > 0) {
        const vTag = Number.isFinite(parsed) ? `<v>${parsed}</v>` : '';
        out.push(`<c r="${ref}" s="${st}"><f>SUM(${colL}${firstDataRowNum}:${colL}${lastDataRowNum})</f>${vTag}</c>`);
      } else if ((numCols.has(c) || isCur) && Number.isFinite(parsed)) {
        out.push(`<c r="${ref}" s="${st}"><v>${parsed}</v></c>`);
      } else {
        out.push(`<c r="${ref}" t="inlineStr" s="${st}"><is><t xml:space="preserve">${escXml(raw)}</t></is></c>`);
      }
    });
    out.push('</row>');
  }

  out.push('</sheetData>');
  if (sheet.autoFilter !== false && sheet.headers.length > 0 && sheet.rows.length > 0) {
    out.push(`<autoFilter ref="A${headerRowNum}:${colLetter(colCount - 1)}${lastDataRowNum}"/>`);
  }
  out.push('<pageMargins left="0.4" right="0.4" top="0.5" bottom="0.5" header="0.2" footer="0.2"/>');
  out.push('<pageSetup orientation="landscape" fitToWidth="1" fitToHeight="0"/>');
  out.push('</worksheet>');
  return out.join('');
}

// Minimal CRC-32 + STORE ZIP writer for native browser .xlsx generation (zero npm deps)
const CRC_TABLE = (() => {
  const t = new Uint32Array(256);
  for (let i = 0; i < 256; i++) {
    let c = i;
    for (let k = 0; k < 8; k++) c = (c & 1) ? (0xedb88320 ^ (c >>> 1)) : (c >>> 1);
    t[i] = c >>> 0;
  }
  return t;
})();

function crc32(bytes: Uint8Array): number {
  let c = 0xffffffff;
  for (let i = 0; i < bytes.length; i++) c = CRC_TABLE[(c ^ bytes[i]) & 0xff] ^ (c >>> 8);
  return (c ^ 0xffffffff) >>> 0;
}

function buildZipBytes(entries: { name: string; data: Uint8Array }[]): Uint8Array {
  const enc = new TextEncoder();
  const localParts: Uint8Array[] = [];
  const centralParts: Uint8Array[] = [];
  let offset = 0;

  for (const entry of entries) {
    const nameBytes = enc.encode(entry.name);
    const data = entry.data;
    const crc = crc32(data);

    const lh = new Uint8Array(30 + nameBytes.length);
    const lv = new DataView(lh.buffer);
    lv.setUint32(0, 0x04034b50, true);
    lv.setUint16(4, 20, true);
    lv.setUint16(6, 0x0800, true); // UTF-8
    lv.setUint16(8, 0, true); // STORE
    lv.setUint32(14, crc, true);
    lv.setUint32(18, data.length, true);
    lv.setUint32(22, data.length, true);
    lv.setUint16(26, nameBytes.length, true);
    lh.set(nameBytes, 30);
    localParts.push(lh, data);

    const cd = new Uint8Array(46 + nameBytes.length);
    const cv = new DataView(cd.buffer);
    cv.setUint32(0, 0x02014b50, true);
    cv.setUint16(4, 20, true);
    cv.setUint16(6, 20, true);
    cv.setUint16(8, 0x0800, true);
    cv.setUint16(10, 0, true);
    cv.setUint32(16, crc, true);
    cv.setUint32(20, data.length, true);
    cv.setUint32(24, data.length, true);
    cv.setUint16(28, nameBytes.length, true);
    cv.setUint32(42, offset, true);
    cd.set(nameBytes, 46);
    centralParts.push(cd);

    offset += lh.length + data.length;
  }

  const centralSize = centralParts.reduce((s, p) => s + p.length, 0);
  const eocd = new Uint8Array(22);
  const ev = new DataView(eocd.buffer);
  ev.setUint32(0, 0x06054b50, true);
  ev.setUint16(8, entries.length, true);
  ev.setUint16(10, entries.length, true);
  ev.setUint32(12, centralSize, true);
  ev.setUint32(16, offset, true);

  const totalLen = offset + centralSize + eocd.length;
  const result = new Uint8Array(totalLen);
  let pos = 0;
  for (const p of localParts) { result.set(p, pos); pos += p.length; }
  for (const p of centralParts) { result.set(p, pos); pos += p.length; }
  result.set(eocd, pos);
  return result;
}

export function downloadEnterpriseXlsx(filename: string, sheets: XlsxSheetSpec[]): void {
  const enc = new TextEncoder();
  const entries: { name: string; data: Uint8Array }[] = [];
  const put = (name: string, text: string) => entries.push({ name, data: enc.encode(text) });

  const sheetOverrides = sheets
    .map((_, idx) => `<Override PartName="/xl/worksheets/sheet${idx + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>`)
    .join('');
  put(
    '[Content_Types].xml',
    `<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>${sheetOverrides}</Types>`
  );
  put(
    '_rels/.rels',
    `<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships"><Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/></Relationships>`
  );
  const sheetNodes = sheets
    .map((s, idx) => `<sheet name="${escXml(sanitizeSheetName(s.name, idx + 1))}" sheetId="${idx + 1}" r:id="rId${idx + 1}"/>`)
    .join('');
  put(
    'xl/workbook.xml',
    `<?xml version="1.0" encoding="UTF-8" standalone="yes"?><workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships"><sheets>${sheetNodes}</sheets></workbook>`
  );
  const relNodes =
    sheets.map((_, idx) => `<Relationship Id="rId${idx + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet${idx + 1}.xml"/>`).join('') +
    `<Relationship Id="rId${sheets.length + 1}" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>`;
  put(
    'xl/_rels/workbook.xml.rels',
    `<?xml version="1.0" encoding="UTF-8" standalone="yes"?><Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">${relNodes}</Relationships>`
  );
  put(
    'xl/styles.xml',
    `<?xml version="1.0" encoding="UTF-8" standalone="yes"?><styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main"><numFmts count="1"><numFmt numFmtId="164" formatCode="#,##0.00"/></numFmts><fonts count="8"><font><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FF0F172A"/><name val="Calibri"/></font><font><b/><sz val="14"/><color rgb="FF0F172A"/><name val="Calibri"/></font><font><i/><sz val="10"/><color rgb="FF475569"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FF047857"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFDC2626"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFB45309"/><name val="Calibri"/></font></fonts><fills count="8"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF0F172A"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFEFF6FF"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFECFDF5"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFFEF2F2"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFFFFBEB"/><bgColor indexed="64"/></patternFill></fill><fill><patternFill patternType="solid"><fgColor rgb="FFF8FAFC"/><bgColor indexed="64"/></patternFill></fill></fills><borders count="3"><border><left/><right/><top/><bottom/><diagonal/></border><border><left style="thin"><color rgb="FFE2E8F0"/></left><right style="thin"><color rgb="FFE2E8F0"/></right><top style="thin"><color rgb="FFE2E8F0"/></top><bottom style="thin"><color rgb="FFE2E8F0"/></bottom><diagonal/></border><border><left style="thin"><color rgb="FFCBD5E1"/></left><right style="thin"><color rgb="FFCBD5E1"/></right><top style="medium"><color rgb="FF1D4ED8"/></top><bottom style="double"><color rgb="FF0F172A"/></bottom><diagonal/></border></borders><cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs><cellXfs count="12"><xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0"/><xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="2" fillId="3" borderId="2" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="3" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="0" fontId="4" fillId="0" borderId="0" xfId="0" applyFont="1"/><xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1"/><xf numFmtId="164" fontId="2" fillId="3" borderId="2" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="5" fillId="4" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="6" fillId="5" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="7" fillId="6" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1"/><xf numFmtId="0" fontId="0" fillId="7" borderId="1" xfId="0" applyFill="1" applyBorder="1"/><xf numFmtId="164" fontId="0" fillId="7" borderId="1" xfId="0" applyNumberFormat="1" applyFill="1" applyBorder="1"/></cellXfs></styleSheet>`
  );
  sheets.forEach((s, idx) => {
    put(`xl/worksheets/sheet${idx + 1}.xml`, buildWorksheetXml(s, idx === 0));
  });

  const zipBytes = buildZipBytes(entries);
  const blob = new Blob([zipBytes.buffer as ArrayBuffer], {
    type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  });
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename.endsWith('.xlsx') ? filename : `${filename}.xlsx`;
  a.click();
  setTimeout(() => URL.revokeObjectURL(url), 1200);
}
