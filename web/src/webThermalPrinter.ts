import JsBarcode from 'jsbarcode';
import type { BarcodeLabelPreset, CartItem, ProductDoc, SaleDoc, ShopDoc } from './types';
import { formatDateTime, formatMoney, formatPlain, formatQty } from './utils';
import { resolveReceiptItems } from './saleItemsCodec';
import {
  getStoredPrinterWorkMode,
  loadSavedBarcodePrintOptions,
  printBarcodeLabelsAutoSize,
  printReceiptAutoSize,
  resolveWebBarcodeDimensions,
  type BarcodePrintJob,
  type BarcodePrintOptions,
  type PrinterWorkMode,
} from './printEngine';

export type WebPrinterConnType = 'BLUETOOTH' | 'USB' | 'AIRPRINT' | 'WIFI';

export interface SavedWebPrinterConfig {
  type: WebPrinterConnType;
  name: string;
  address: string; // BLE device id, USB label, or Wi-Fi IP
  port: number;
  paperWidthMm: 0 | 58 | 80; // 0 = Auto
  autoPrint: boolean;
}

export interface WebPrinterAutoSpec {
  paperWidthMm: 58 | 80;
  dotWidthPx: 384 | 576;
  isLabelPrinter: boolean;
  isDualMode: boolean;
  suggestedLabelPreset: Exclude<BarcodeLabelPreset, 'AUTO'>;
  summary: string;
}

export interface LivePrinterState {
  status: 'disconnected' | 'connecting' | 'connected' | 'error';
  label: string;
  transport: WebPrinterConnType | null;
  errorMessage?: string;
}

const PRINTER_CFG_KEY = 'zelvo_web_printer_cfg_v1';
const CUSTOM_LOGO_KEY = 'zelvo_custom_shop_logo_dataurl';

const BLE_PRINTER_SERVICES: string[] = [
  '000018f0-0000-1000-8000-00805f9b34fb',
  '0000ffe0-0000-1000-8000-00805f9b34fb',
  '6e400001-b5a3-f393-e0a9-e50e24dcca9e',
  'e7810a71-73ae-499d-8c15-faa9aef0c3f2',
  '49535343-fe7d-4ae5-8fa9-9fafd205e455',
  '0000ff00-0000-1000-8000-00805f9b34fb',
  '0000ae30-0000-1000-8000-00805f9b34fb',
];

// 3200 dots (400mm / ~35 items) prints receipts in ONE unbroken TSPL frame without mid-text cuts!
const MAX_TSPL_CHUNK_DOTS = 3200;

export function getCustomLogoDataUrl(): string {
  try {
    return localStorage.getItem(CUSTOM_LOGO_KEY) || '';
  } catch {
    return '';
  }
}

export function setCustomLogoDataUrl(dataUrl: string) {
  try {
    if (!dataUrl) localStorage.removeItem(CUSTOM_LOGO_KEY);
    else localStorage.setItem(CUSTOM_LOGO_KEY, dataUrl);
  } catch {
    // ignore quota errors
  }
}

export function loadSavedPrinterConfig(): SavedWebPrinterConfig {
  try {
    const raw = localStorage.getItem(PRINTER_CFG_KEY);
    if (raw) {
      const parsed = JSON.parse(raw);
      return {
        type: ['BLUETOOTH', 'USB', 'AIRPRINT', 'WIFI'].includes(parsed.type) ? parsed.type : 'AIRPRINT',
        name: String(parsed.name || ''),
        address: String(parsed.address || ''),
        port: Number(parsed.port) || 9100,
        paperWidthMm: parsed.paperWidthMm === 80 ? 80 : parsed.paperWidthMm === 58 ? 58 : 0,
        autoPrint: Boolean(parsed.autoPrint),
      };
    }
  } catch {
    // fallback
  }
  const hasBle = typeof navigator !== 'undefined' && 'bluetooth' in navigator;
  return {
    type: hasBle ? 'BLUETOOTH' : 'AIRPRINT',
    name: '',
    address: '',
    port: 9100,
    paperWidthMm: 0,
    autoPrint: false,
  };
}

export function savePrinterConfig(cfg: SavedWebPrinterConfig) {
  try {
    localStorage.setItem(PRINTER_CFG_KEY, JSON.stringify(cfg));
  } catch {
    // ignore
  }
}

export function isWebBluetoothSupported(): boolean {
  return typeof navigator !== 'undefined' && Boolean((navigator as unknown as { bluetooth?: unknown }).bluetooth);
}

export function isWebUsbSupported(): boolean {
  return typeof navigator !== 'undefined' && Boolean((navigator as unknown as { usb?: unknown }).usb);
}

export function isIosDevice(): boolean {
  if (typeof navigator === 'undefined') return false;
  return /iPhone|iPad|iPod/i.test(navigator.userAgent || '');
}

export function detectWebPrinterSpec(printerName: string, type: WebPrinterConnType = 'BLUETOOTH'): WebPrinterAutoSpec {
  const up = (printerName || '').toUpperCase().trim();
  const dualMode80 = ['XP-365', 'XP365', 'XP-370', 'XP370', 'XP-350', 'XP350', 'XP-Q301', 'GP-3120', '365B', '370B', '350B'];
  if (dualMode80.some((t) => up.includes(t))) {
    return {
      paperWidthMm: 80,
      dotWidthPx: 576,
      isLabelPrinter: true,
      isDualMode: true,
      suggestedLabelPreset: '40x30',
      summary: 'Auto: Dual-Mode 80mm (Label TSPL + Bill)',
    };
  }
  const labelTokens = ['XP-236', 'XP-420', 'XP-470', '4BARCODE', 'TSC', 'TSPL', 'NIIMBOT', 'LABEL', 'BARCODE', 'ZEBRA', 'GODEX'];
  if (labelTokens.some((t) => up.includes(t))) {
    const wide = up.includes('50') || up.includes('420') || up.includes('470');
    return {
      paperWidthMm: wide ? 80 : 58,
      dotWidthPx: wide ? 576 : 384,
      isLabelPrinter: true,
      isDualMode: false,
      suggestedLabelPreset: wide ? '50x30' : '40x30',
      summary: `Auto: Label Printer (${wide ? '50×30mm' : '40×30mm'} TSPL)`,
    };
  }
  const wide80 = ['80MM', 'XP-80', 'XP80', 'POS-80', 'RP80', 'GP-80', 'TM-T82', 'TM-T88', 'EPSON', 'BIXOLON', 'MTP-3', 'STAR TSP'];
  if (wide80.some((t) => up.includes(t)) || (type === 'WIFI' && !up.includes('58'))) {
    return {
      paperWidthMm: 80,
      dotWidthPx: 576,
      isLabelPrinter: false,
      isDualMode: false,
      suggestedLabelPreset: '80MM_2UP',
      summary: 'Auto: 80mm Wide (576 dots • 2-Up Barcodes)',
    };
  }
  return {
    paperWidthMm: 58,
    dotWidthPx: 384,
    isLabelPrinter: false,
    isDualMode: false,
    suggestedLabelPreset: '58MM',
    summary: up ? `Auto: 58mm Standard (${printerName.slice(0, 18)})` : 'Auto: 58mm / AirPrint Ready',
  };
}

// Active live BLE & USB handles (module-scoped so they stay connected across tabs!)
// eslint-disable-next-line @typescript-eslint/no-explicit-any
let activeBleDevice: any = null;
// eslint-disable-next-line @typescript-eslint/no-explicit-any
let activeBleChar: any = null;
// eslint-disable-next-line @typescript-eslint/no-explicit-any
let activeUsbDevice: any = null;
let activeUsbEndpoint = 1;
let activeUsbInterface = 0;

let liveState: LivePrinterState = { status: 'disconnected', label: '', transport: null };
const listeners = new Set<(s: LivePrinterState) => void>();

function emitState(next: LivePrinterState) {
  liveState = next;
  listeners.forEach((fn) => fn(next));
}

export function getLivePrinterState(): LivePrinterState {
  return liveState;
}

export function subscribeLivePrinter(fn: (s: LivePrinterState) => void): () => void {
  listeners.add(fn);
  fn(liveState);
  return () => listeners.delete(fn);
}

export function disconnectHardwarePrinter() {
  try {
    if (activeBleDevice?.gatt?.connected) activeBleDevice.gatt.disconnect();
  } catch {
    // ignore
  }
  try {
    if (activeUsbDevice?.opened) activeUsbDevice.close();
  } catch {
    // ignore
  }
  activeBleDevice = null;
  activeBleChar = null;
  activeUsbDevice = null;
  emitState({ status: 'disconnected', label: '', transport: null });
}

export function hasActiveDirectHardware(): boolean {
  const bleOk = Boolean(activeBleDevice?.gatt?.connected && activeBleChar);
  const usbOk = Boolean(activeUsbDevice?.opened);
  return bleOk || usbOk;
}

/**
 * Opens the browser's live Bluetooth LE device scanner to search & connect thermal printers
 * (XP-365B BLE, MTP-2, RPP02, POS-58, POS-80, GOOJPRT, Niimbot, etc.).
 */
export async function searchAndConnectBluetoothPrinter(): Promise<{ name: string; id: string; spec: WebPrinterAutoSpec }> {
  if (!isWebBluetoothSupported()) {
    throw new Error(
      isIosDevice()
        ? 'Apple Safari blocks direct Web Bluetooth. Use AirPrint right now, OR open this ZELVO link in Bluefy (free iOS browser) to search Bluetooth printers directly!'
        : 'Web Bluetooth is not supported in this browser. Open ZELVO in Chrome or Edge to search Bluetooth printers.'
    );
  }
  emitState({ status: 'connecting', label: 'Searching Bluetooth printers...', transport: 'BLUETOOTH' });
  try {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const bt = (navigator as any).bluetooth;
    const device = await bt.requestDevice({
      acceptAllDevices: true,
      optionalServices: BLE_PRINTER_SERVICES,
    });
    const devName = device.name || 'Bluetooth Thermal Printer';
    emitState({ status: 'connecting', label: `Connecting to ${devName}...`, transport: 'BLUETOOTH' });

    const server = await device.gatt.connect();
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    let writableChar: any = null;

    // Try known thermal printer services first, then scan all primary services
    for (const uuid of BLE_PRINTER_SERVICES) {
      try {
        const svc = await server.getPrimaryService(uuid);
        const chars = await svc.getCharacteristics();
        // eslint-disable-next-line @typescript-eslint/no-explicit-any
        writableChar = chars.find((c: any) => c.properties.writeWithoutResponse || c.properties.write);
        if (writableChar) break;
      } catch {
        // service not present on this printer
      }
    }
    if (!writableChar) {
      try {
        const services = await server.getPrimaryServices();
        for (const svc of services) {
          const chars = await svc.getCharacteristics();
          // eslint-disable-next-line @typescript-eslint/no-explicit-any
          writableChar = chars.find((c: any) => c.properties.writeWithoutResponse || c.properties.write);
          if (writableChar) break;
        }
      } catch {
        // fallback failed
      }
    }

    if (!writableChar) {
      try {
        device.gatt.disconnect();
      } catch {
        // ignore
      }
      throw new Error(`Connected to "${devName}" but no writable BLE print characteristic was found. Make sure it is a BLE thermal printer (not Classic-only SPP).`);
    }

    activeBleDevice = device;
    activeBleChar = writableChar;
    device.addEventListener?.('gattserverdisconnected', () => {
      activeBleChar = null;
      emitState({ status: 'disconnected', label: devName, transport: null });
    });

    const spec = detectWebPrinterSpec(devName, 'BLUETOOTH');
    emitState({ status: 'connected', label: devName, transport: 'BLUETOOTH' });
    return { name: devName, id: device.id || devName, spec };
  } catch (err) {
    const msg = err instanceof Error ? err.message : 'Bluetooth search cancelled';
    emitState({ status: 'error', label: '', transport: null, errorMessage: msg });
    throw err;
  }
}

/**
 * Opens the browser's live USB device chooser to search & connect USB thermal printers (Chrome/Edge/Android OTG).
 */
export async function searchAndConnectUsbPrinter(): Promise<{ name: string; id: string; spec: WebPrinterAutoSpec }> {
  if (!isWebUsbSupported()) {
    throw new Error(
      isIosDevice()
        ? 'Apple iOS Safari does not expose WebUSB. Use AirPrint/System Print or connect via Bluefy BLE.'
        : 'WebUSB is not supported in this browser. Open ZELVO in Chrome or Edge.'
    );
  }
  emitState({ status: 'connecting', label: 'Searching USB printers...', transport: 'USB' });
  try {
    // eslint-disable-next-line @typescript-eslint/no-explicit-any
    const usb = (navigator as any).usb;
    const device = await usb.requestDevice({ filters: [] });
    const devName = device.productName || `USB Thermal Printer (${device.vendorId}:${device.productId})`;
    await device.open();
    if (device.configuration === null) await device.selectConfiguration(1);

    let foundIntf = -1;
    let foundEp = -1;
    for (const intf of device.configuration.interfaces) {
      const alt = intf.alternate;
      // eslint-disable-next-line @typescript-eslint/no-explicit-any
      const ep = alt.endpoints.find((e: any) => e.direction === 'out' && e.type === 'bulk');
      if (ep) {
        foundIntf = intf.interfaceNumber;
        foundEp = ep.endpointNumber;
        break;
      }
    }
    if (foundIntf < 0 || foundEp < 0) {
      await device.close();
      throw new Error(`"${devName}" has no writable USB bulk endpoint.`);
    }
    await device.claimInterface(foundIntf);
    activeUsbDevice = device;
    activeUsbInterface = foundIntf;
    activeUsbEndpoint = foundEp;

    const spec = detectWebPrinterSpec(devName, 'USB');
    emitState({ status: 'connected', label: devName, transport: 'USB' });
    return { name: devName, id: `usb:${device.vendorId}:${device.productId}`, spec };
  } catch (err) {
    const msg = err instanceof Error ? err.message : 'USB search cancelled';
    emitState({ status: 'error', label: '', transport: null, errorMessage: msg });
    throw err;
  }
}

async function sendRawBytesDirect(payload: Uint8Array): Promise<void> {
  if (activeBleDevice?.gatt?.connected && activeBleChar) {
    const chunkSize = 180;
    const useNoResp = Boolean(activeBleChar.properties?.writeWithoutResponse);
    for (let off = 0; off < payload.length; off += chunkSize) {
      const slice = payload.slice(off, Math.min(payload.length, off + chunkSize));
      if (useNoResp && activeBleChar.writeValueWithoutResponse) {
        await activeBleChar.writeValueWithoutResponse(slice);
      } else {
        await activeBleChar.writeValue(slice);
      }
      await new Promise((r) => setTimeout(r, 14));
    }
    return;
  }
  if (activeUsbDevice?.opened) {
    const chunkSize = 4096;
    for (let off = 0; off < payload.length; off += chunkSize) {
      const slice = payload.slice(off, Math.min(payload.length, off + chunkSize));
      await activeUsbDevice.transferOut(activeUsbEndpoint, slice);
    }
    void activeUsbInterface;
    return;
  }
  throw new Error('No direct Bluetooth or USB printer connected.');
}

function asciiBytes(str: string): Uint8Array {
  const out = new Uint8Array(str.length);
  for (let i = 0; i < str.length; i++) out[i] = str.charCodeAt(i) & 0x7f;
  return out;
}

function concatUint8(chunks: Uint8Array[]): Uint8Array {
  const total = chunks.reduce((s, c) => s + c.length, 0);
  const out = new Uint8Array(total);
  let pos = 0;
  for (const c of chunks) {
    out.set(c, pos);
    pos += c.length;
  }
  return out;
}

function canvasToEscPos(canvas: HTMLCanvasElement): Uint8Array {
  const ctx = canvas.getContext('2d');
  if (!ctx) return new Uint8Array([0x1b, 0x40]);
  const w = canvas.width;
  const h = canvas.height;
  const rowBytes = Math.ceil(w / 8);
  const imgData = ctx.getImageData(0, 0, w, h).data;
  const header = new Uint8Array([
    0x1b, 0x40,
    0x1d, 0x76, 0x30, 0x00,
    rowBytes & 0xff, (rowBytes >> 8) & 0xff,
    h & 0xff, (h >> 8) & 0xff,
  ]);
  const body = new Uint8Array(rowBytes * h);
  for (let y = 0; y < h; y++) {
    for (let bx = 0; bx < rowBytes; bx++) {
      let byteVal = 0;
      for (let bit = 0; bit < 8; bit++) {
        const x = bx * 8 + bit;
        if (x < w) {
          const idx = (y * w + x) * 4;
          const lum = (imgData[idx] * 299 + imgData[idx + 1] * 587 + imgData[idx + 2] * 114) / 1000;
          if (lum < 155) byteVal |= 1 << (7 - bit);
        }
      }
      body[y * rowBytes + bx] = byteVal;
    }
  }
  const footer = new Uint8Array([0x1b, 0x64, 0x05, 0x1d, 0x56, 0x42, 0x00]);
  return concatUint8([header, body, footer]);
}

function findSafeBlankSplitY(imgData: Uint8ClampedArray, w: number, totalH: number, startY: number, maxChunkH: number): number {
  const rawEnd = Math.min(startY + maxChunkH, totalH);
  if (rawEnd >= totalH) return rawEnd - startY;
  const searchFloor = Math.max(startY + Math.floor(maxChunkH / 2), rawEnd - 220);
  for (let py = rawEnd; py >= searchFloor; py--) {
    if (py >= totalH) continue;
    let isBlank = true;
    const rowOff = py * w * 4;
    for (let px = 0; px < w; px++) {
      const idx = rowOff + px * 4;
      const lum = (imgData[idx] * 299 + imgData[idx + 1] * 587 + imgData[idx + 2] * 114) / 1000;
      if (lum < 210) {
        isBlank = false;
        break;
      }
    }
    if (isBlank) return Math.max(1, py - startY);
  }
  return rawEnd - startY;
}

function canvasToTsplContinuous(canvas: HTMLCanvasElement, paperWidthMm: number, tailMarginMm = 18): Uint8Array {
  const ctx = canvas.getContext('2d');
  if (!ctx) return asciiBytes('CLS\r\n');
  const w = canvas.width;
  const totalH = canvas.height;
  const rowBytes = Math.ceil(w / 8);
  const widthMm = paperWidthMm >= 80 || w >= 576 ? 76 : 52;
  // Keep xOffset = 0 so 576-dot (72mm) fills the 76/80mm printhead symmetrically (equal left & right margins!)
  const xOffset = 0;
  const imgData = ctx.getImageData(0, 0, w, totalH).data;
  const parts: Uint8Array[] = [];

  for (let yStart = 0; yStart < totalH; ) {
    const chunkH = findSafeBlankSplitY(imgData, w, totalH, yStart, MAX_TSPL_CHUNK_DOTS);
    const isLast = yStart + chunkH >= totalH;
    const heightMm = Math.max(4, Math.ceil(chunkH / 8)) + (isLast ? tailMarginMm : 0);
    const hdr =
      `SIZE ${widthMm} mm, ${heightMm} mm\r\n` +
      `GAP 0 mm, 0 mm\r\n` +
      `OFFSET 0 mm\r\n` +
      `DIRECTION 1,0\r\n` +
      `REFERENCE 0,0\r\n` +
      `CLS\r\n` +
      `BITMAP ${xOffset},0,${rowBytes},${chunkH},0,`;
    parts.push(asciiBytes(hdr));

    const body = new Uint8Array(rowBytes * chunkH);
    for (let dy = 0; dy < chunkH; dy++) {
      const y = yStart + dy;
      for (let bx = 0; bx < rowBytes; bx++) {
        let byteVal = 0xff; // 1 = white in TSPL
        for (let bit = 0; bit < 8; bit++) {
          const x = bx * 8 + bit;
          if (x < w) {
            const idx = (y * w + x) * 4;
            const lum = (imgData[idx] * 299 + imgData[idx + 1] * 587 + imgData[idx + 2] * 114) / 1000;
            if (lum < 155) byteVal &= ~(1 << (7 - bit)); // 0 = black dot
          }
        }
        body[dy * rowBytes + bx] = byteVal;
      }
    }
    parts.push(body);
    parts.push(asciiBytes('\r\nPRINT 1,1\r\n'));
    yStart += chunkH;
  }
  return concatUint8(parts);
}

function canvasToTsplGapLabel(canvas: HTMLCanvasElement, widthMm: number, heightMm: number, copies: number): Uint8Array {
  const ctx = canvas.getContext('2d');
  if (!ctx) return asciiBytes('CLS\r\n');
  const w = canvas.width;
  const h = canvas.height;
  const rowBytes = Math.ceil(w / 8);
  const imgData = ctx.getImageData(0, 0, w, h).data;
  const hdr =
    `SIZE ${widthMm} mm, ${heightMm} mm\r\n` +
    `GAP 2 mm, 0 mm\r\n` +
    `OFFSET 0 mm\r\n` +
    `DIRECTION 1,0\r\n` +
    `REFERENCE 0,0\r\n` +
    `CLS\r\n` +
    `BITMAP 0,0,${rowBytes},${h},0,`;
  const body = new Uint8Array(rowBytes * h);
  for (let y = 0; y < h; y++) {
    for (let bx = 0; bx < rowBytes; bx++) {
      let byteVal = 0xff;
      for (let bit = 0; bit < 8; bit++) {
        const x = bx * 8 + bit;
        if (x < w) {
          const idx = (y * w + x) * 4;
          const lum = (imgData[idx] * 299 + imgData[idx + 1] * 587 + imgData[idx + 2] * 114) / 1000;
          if (lum < 155) byteVal &= ~(1 << (7 - bit));
        }
      }
      body[y * rowBytes + bx] = byteVal;
    }
  }
  const safeCopies = Math.min(500, Math.max(1, Math.round(copies)));
  return concatUint8([asciiBytes(hdr), body, asciiBytes(`\r\nPRINT ${safeCopies},1\r\n`)]);
}

function loadImageSafe(src: string): Promise<HTMLImageElement | null> {
  return new Promise((resolve) => {
    if (!src) {
      resolve(null);
      return;
    }
    const img = new Image();
    img.crossOrigin = 'anonymous';
    img.onload = () => resolve(img);
    img.onerror = () => resolve(null);
    img.src = src;
  });
}

function prepareBalancedLogoCanvas(img: HTMLImageElement, maxW: number, maxH: number): HTMLCanvasElement | null {
  const rw = img.naturalWidth || img.width;
  const rh = img.naturalHeight || img.height;
  if (rw <= 0 || rh <= 0) return null;
  const tmp = document.createElement('canvas');
  tmp.width = rw;
  tmp.height = rh;
  const tctx = tmp.getContext('2d');
  if (!tctx) return null;
  tctx.drawImage(img, 0, 0);
  const data = tctx.getImageData(0, 0, rw, rh).data;
  let minX = rw;
  let minY = rh;
  let maxX = -1;
  let maxY = -1;
  for (let py = 0; py < rh; py++) {
    for (let px = 0; px < rw; px++) {
      const i = (py * rw + px) * 4;
      if (data[i + 3] > 24) {
        const lum = (data[i] * 299 + data[i + 1] * 587 + data[i + 2] * 114) / 1000;
        if (lum < 245) {
          if (px < minX) minX = px;
          if (px > maxX) maxX = px;
          if (py < minY) minY = py;
          if (py > maxY) maxY = py;
        }
      }
    }
  }
  const sx = maxX > minX ? minX : 0;
  const sy = maxY > minY ? minY : 0;
  const sw = maxX > minX ? maxX - minX + 1 : rw;
  const sh = maxY > minY ? maxY - minY + 1 : rh;
  const scale = Math.min(maxW / sw, maxH / sh);
  const tw = Math.max(24, Math.min(maxW, Math.round(sw * scale)));
  const th = Math.max(24, Math.min(maxH, Math.round(sh * scale)));
  const out = document.createElement('canvas');
  out.width = tw;
  out.height = th;
  const octx = out.getContext('2d')!;
  octx.fillStyle = '#ffffff';
  octx.fillRect(0, 0, tw, th);
  octx.drawImage(tmp, sx, sy, sw, sh, 0, 0, tw, th);
  return out;
}

async function renderReceiptCanvas(shop: ShopDoc, sale: SaleDoc, items: CartItem[], paperMm: 58 | 80): Promise<HTMLCanvasElement> {
  const wide = paperMm === 80;
  const w = wide ? 576 : 384;
  const pad = wide ? 18 : 12;
  const innerW = w - pad * 2;
  const basePx = shop.receiptFontSize === 'COMPACT' ? (wide ? 19 : 16) : shop.receiptFontSize === 'LARGE' ? (wide ? 25 : 21) : wide ? 22 : 18.5;
  const cur = shop.currency || 'LKR';

  const shopTitle = shop.name || 'ZELVO';
  const titleBonus =
    wide && shopTitle.length > 28
      ? 3.5
      : wide && shopTitle.length > 20
      ? 5
      : !wide && shopTitle.length > 20
      ? 3
      : !wide && shopTitle.length > 15
      ? 4.5
      : 6.5;

  const reg = [shop.showBrn && shop.brn ? `BRN: ${shop.brn}` : '', shop.showTin && shop.tin ? `TIN: ${shop.tin}` : ''].filter(Boolean).join('  •  ');
  const headerDetailCount = [
    Boolean(shop.headerNote),
    Boolean(shop.showAddress && shop.address),
    Boolean(shop.showPhone && shop.phone),
    Boolean(reg),
  ].filter(Boolean).length;

  let logoCanvas: HTMLCanvasElement | null = null;
  if (shop.showLogo) {
    const customLogo = getCustomLogoDataUrl();
    if (customLogo) {
      const img = await loadImageSafe(customLogo);
      if (img) {
        const capW = Math.floor(innerW * 0.68);
        const rawW = shop.logoSize === 'SMALL' ? (wide ? 190 : 140) : shop.logoSize === 'LARGE' ? (wide ? 356 : 252) : wide ? 276 : 196;
        const rawH = shop.logoSize === 'SMALL' ? (wide ? 78 : 60) : shop.logoSize === 'LARGE' ? (wide ? 162 : 120) : wide ? 120 : 92;
        logoCanvas = prepareBalancedLogoCanvas(img, Math.min(rawW, capW), rawH);
      }
    }
  }

  // Compact top margin so logo sits neatly right near the top edge (not pushed way down)
  const topMarginPx = logoCanvas ? (wide ? 18 : 14) : wide ? 24 : 18;
  const bottomPadPx = wide ? 24 : 18;
  const itemGapPx = shop.receiptFontSize === 'COMPACT' ? 3 : shop.receiptFontSize === 'LARGE' ? 7 : 5;
  const ruleH = shop.receiptFontSize === 'COMPACT' ? 11 : shop.receiptFontSize === 'LARGE' ? 15 : 13;

  // Crisp column positions for LN | ITEM | QTY | PRICE | AMOUNT table
  const colLnX = pad;
  const colItemX = pad + Math.round(innerW * 0.095);
  const colQtyRightX = pad + Math.round(innerW * 0.55);
  const colPriceRightX = pad + Math.round(innerW * 0.77);
  const colAmountRightX = w - pad;

  type LineCmd =
    | { kind: 'text'; txt: string; size: number; bold?: boolean; align?: 'left' | 'center'; gap?: number }
    | { kind: 'row'; left: string; right: string; size: number; bold?: boolean; gap?: number }
    | { kind: 'meta'; left: string; right: string; size: number; boldRight?: boolean }
    | { kind: 'tableHeader'; size: number }
    | { kind: 'tableItem'; index: number; item: CartItem; isLast: boolean }
    | { kind: 'rule'; solid?: boolean };
  const cmds: LineCmd[] = [];

  const align: 'left' | 'center' = shop.headerAlign === 'LEFT' ? 'left' : 'center';
  cmds.push({ kind: 'text', txt: shopTitle, size: basePx + titleBonus, bold: true, align, gap: headerDetailCount === 0 ? 7 : 4 });
  if (shop.headerNote) cmds.push({ kind: 'text', txt: shop.headerNote, size: basePx - 2, align, gap: 3 });
  if (shop.showAddress && shop.address) cmds.push({ kind: 'text', txt: shop.address, size: basePx - 2, align, gap: 3 });
  if (shop.showPhone && shop.phone) cmds.push({ kind: 'text', txt: `Tel: ${shop.phone}`, size: basePx - 2, align, gap: 3 });
  if (reg) cmds.push({ kind: 'text', txt: reg, size: basePx - 3, align, gap: 3 });

  cmds.push({ kind: 'rule', solid: true });
  const metaSize = Math.max(13.5, basePx - (wide ? 2.5 : 3));
  const dtFormatted = formatDateTime(sale.createdAt);
  const dtParts = dtFormatted.split(',').map((s) => s.trim());
  const dateOnly = dtParts[0] || dtFormatted;
  const timeOnly = dtParts[1] || '';
  cmds.push({
    kind: 'meta',
    left: shop.showDateTime ? `DATE: ${dateOnly}` : '',
    right: `INV : ${sale.invoiceNumber}`,
    size: metaSize,
    boldRight: true,
  });
  cmds.push({
    kind: 'meta',
    left: shop.showDateTime && timeOnly ? `TIME: ${timeOnly}` : '',
    right: shop.showCashier && sale.cashierName ? `USER: ${sale.cashierName}` : '',
    size: metaSize,
  });
  cmds.push({
    kind: 'meta',
    left: shop.showCustomer && sale.customerName ? `CUS : ${sale.customerName}` : '',
    right: `PAY : ${sale.paymentMethod}`,
    size: metaSize,
  });

  cmds.push({ kind: 'rule', solid: true });
  cmds.push({ kind: 'tableHeader', size: Math.max(14, basePx - 2) });
  cmds.push({ kind: 'rule', solid: true });

  const effectiveItems = resolveReceiptItems(sale, items);
  if (effectiveItems.length > 0) {
    effectiveItems.forEach((it, idx) => {
      cmds.push({ kind: 'tableItem', index: idx + 1, item: it, isLast: idx === effectiveItems.length - 1 });
      if (shop.showDiscounts && it.discountCents > 0) {
        cmds.push({ kind: 'text', txt: `    Disc: -${formatPlain(it.discountCents)}`, size: Math.max(12.5, basePx - 3), align: 'left', gap: 2 });
      }
    });
  } else if (sale.notes) {
    cmds.push({ kind: 'text', txt: sale.notes, size: basePx - 1, align: 'left', gap: 4 });
  }

  cmds.push({ kind: 'rule', solid: true });
  cmds.push({ kind: 'row', left: 'Subtotal', right: formatMoney(sale.subtotalCents, cur), size: basePx, gap: 3 });
  const totDisc = sale.itemDiscountCents + sale.billDiscountCents;
  if (shop.showDiscounts && totDisc > 0) cmds.push({ kind: 'row', left: 'Discount', right: `-${formatMoney(totDisc, cur)}`, size: basePx, gap: 3 });
  if (sale.taxCents > 0) cmds.push({ kind: 'row', left: `Tax (${shop.taxRate}%)`, right: formatMoney(sale.taxCents, cur), size: basePx, gap: 3 });
  cmds.push({ kind: 'row', left: 'TOTAL', right: formatMoney(sale.grandTotalCents, cur), size: basePx + 3.5, bold: true, gap: 4 });

  if (shop.showPaymentBreakdown) {
    cmds.push({ kind: 'rule', solid: false });
    cmds.push({ kind: 'row', left: `Paid (${sale.paymentMethod})`, right: formatMoney(sale.paidAmountCents, cur), size: basePx - 1, gap: 3 });
    if (sale.changeAmountCents > 0) cmds.push({ kind: 'row', left: 'Change', right: formatMoney(sale.changeAmountCents, cur), size: basePx + 1, bold: true, gap: 3 });
    if (sale.creditAmountCents > 0) cmds.push({ kind: 'row', left: 'Balance Due', right: formatMoney(sale.creditAmountCents, cur), size: basePx + 1, bold: true, gap: 3 });
  }
  cmds.push({ kind: 'rule', solid: false });
  if (effectiveItems.length > 0) {
    const totalQty = effectiveItems.reduce((s, it) => s + it.qty, 0);
    cmds.push({ kind: 'text', txt: `Items: ${effectiveItems.length}  •  Qty: ${formatQty(totalQty)}`, size: basePx - 2, align: 'center', gap: 4 });
  }
  if (shop.showDiscounts && totDisc > 0) {
    cmds.push({ kind: 'text', txt: `*** You Saved ${formatMoney(totDisc, cur)} ***`, size: basePx - 1, bold: true, align: 'center', gap: 4 });
  }
  const footerText =
    !shop.receiptFooter || shop.receiptFooter.trim() === 'Thank you! Come again.'
      ? 'ස්තූතියි! නැවත එන්න. • Thank you! Come again.'
      : shop.receiptFooter;
  cmds.push({ kind: 'text', txt: footerText, size: basePx - 1, align: 'center', gap: 4 });
  if (shop.showAppBranding) cmds.push({ kind: 'text', txt: 'Powered by BILLQIVA', size: basePx - 4, align: 'center', gap: 2 });

  // Measure height with wrapping
  const temp = document.createElement('canvas');
  const mctx = temp.getContext('2d')!;
  const wrapText = (txt: string, maxW: number, font: string): string[] => {
    mctx.font = font;
    const words = txt.split(/\s+/);
    const out: string[] = [];
    let curLine = '';
    for (const word of words) {
      const test = curLine ? `${curLine} ${word}` : word;
      if (mctx.measureText(test).width <= maxW || !curLine) {
        curLine = test;
      } else {
        out.push(curLine);
        curLine = word;
      }
    }
    if (curLine) out.push(curLine);
    return out.length ? out : [''];
  };

  let contentH = logoCanvas ? logoCanvas.height + (wide ? 10 : 8) : 0;
  for (const c of cmds) {
    if (c.kind === 'rule') contentH += ruleH;
    else if (c.kind === 'meta') {
      if (!c.left && !c.right) continue;
      const colW = Math.max(80, innerW * 0.48);
      const fl = `500 ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const fr = `${c.boldRight ? '700' : '500'} ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const lLines = c.left ? wrapText(c.left, colW, fl) : [];
      const rLines = c.right ? wrapText(c.right, colW, fr) : [];
      contentH += Math.max(1, lLines.length, rLines.length) * (c.size * 1.3) + 3;
    } else if (c.kind === 'tableHeader') {
      contentH += c.size * 1.42;
    } else if (c.kind === 'tableItem') {
      const nameSize = Math.max(15, basePx - 0.5);
      const numSize = Math.max(14, basePx - 1.5);
      const fn = `700 ${nameSize}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const nameLines = wrapText(c.item.name || 'Item', Math.max(120, colAmountRightX - colItemX), fn);
      contentH += nameLines.length * (nameSize * 1.28) + numSize * 1.36 + (c.isLast ? 4 : itemGapPx);
    } else if (c.kind === 'row') {
      const f = `${c.bold ? '700' : '500'} ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      mctx.font = f;
      const rw = mctx.measureText(c.right).width + 12;
      const lines = wrapText(c.left, Math.max(innerW * 0.45, innerW - rw), f);
      contentH += lines.length * (c.size * 1.32) + (c.gap ?? 4);
    } else {
      const f = `${c.bold ? '700' : '500'} ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const lines = wrapText(c.txt, innerW, f);
      contentH += lines.length * (c.size * 1.32) + (c.gap ?? 4);
    }
  }

  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = Math.ceil(topMarginPx + contentH + bottomPadPx);
  const ctx = canvas.getContext('2d')!;
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, canvas.width, canvas.height);
  ctx.fillStyle = '#000000';
  ctx.textBaseline = 'top';

  let y = topMarginPx;
  if (logoCanvas) {
    const lx = align === 'left' ? pad : Math.floor((w - logoCanvas.width) / 2);
    ctx.drawImage(logoCanvas, lx, y);
    y += logoCanvas.height + (wide ? 10 : 8);
  }
  for (const c of cmds) {
    if (c.kind === 'rule') {
      ctx.save();
      if (!c.solid) ctx.setLineDash([6, 5]);
      ctx.lineWidth = c.solid ? 2.5 : 1.8;
      ctx.beginPath();
      ctx.moveTo(pad, y + ruleH / 2);
      ctx.lineTo(w - pad, y + ruleH / 2);
      ctx.stroke();
      ctx.restore();
      y += ruleH;
    } else if (c.kind === 'meta') {
      if (!c.left && !c.right) continue;
      const colW = Math.max(80, innerW * 0.48);
      const midX = pad + Math.round(innerW * 0.5) + 4;
      const fl = `500 ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const fr = `${c.boldRight ? '700' : '500'} ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const lLines = c.left ? wrapText(c.left, colW, fl) : [];
      const rLines = c.right ? wrapText(c.right, colW, fr) : [];
      ctx.textAlign = 'left';
      ctx.font = fl;
      lLines.forEach((ln, li) => ctx.fillText(ln, pad, y + li * (c.size * 1.3)));
      ctx.font = fr;
      rLines.forEach((ln, ri) => ctx.fillText(ln, midX, y + ri * (c.size * 1.3)));
      y += Math.max(1, lLines.length, rLines.length) * (c.size * 1.3) + 3;
    } else if (c.kind === 'tableHeader') {
      ctx.font = `700 ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      ctx.textAlign = 'left';
      ctx.fillText('LN', colLnX, y);
      ctx.fillText('ITEM', colItemX, y);
      ctx.textAlign = 'right';
      ctx.fillText('QTY', colQtyRightX, y);
      ctx.fillText('PRICE', colPriceRightX, y);
      ctx.fillText('AMOUNT', colAmountRightX, y);
      y += c.size * 1.42;
    } else if (c.kind === 'tableItem') {
      const nameSize = Math.max(15, basePx - 0.5);
      const numSize = Math.max(14, basePx - 1.5);
      const fn = `700 ${nameSize}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const fNum = `500 ${numSize}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const fAmt = `700 ${numSize}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      const nameLines = wrapText(c.item.name || 'Item', Math.max(120, colAmountRightX - colItemX), fn);
      ctx.font = fn;
      ctx.textAlign = 'left';
      ctx.fillText(`${c.index})`, colLnX, y);
      nameLines.forEach((ln, li) => ctx.fillText(ln, colItemX, y + li * (nameSize * 1.28)));
      const y2 = y + nameLines.length * (nameSize * 1.28) + 1;
      const subTag =
        c.item.barcode && c.item.barcode.length <= 14
          ? c.item.barcode
          : c.item.unit && c.item.unit.toLowerCase() !== 'pcs'
          ? c.item.unit
          : '';
      ctx.font = fNum;
      if (subTag) {
        ctx.textAlign = 'left';
        ctx.fillText(subTag, colItemX, y2);
      }
      ctx.textAlign = 'right';
      ctx.fillText(formatQty(c.item.qty), colQtyRightX, y2);
      const lineTotal = Math.round(c.item.qty * c.item.unitPriceCents - c.item.discountCents);
      const hasPrice = c.item.unitPriceCents > 0 || lineTotal > 0;
      if (hasPrice) {
        ctx.fillText(formatPlain(c.item.unitPriceCents), colPriceRightX, y2);
        ctx.font = fAmt;
        ctx.fillText(formatPlain(lineTotal), colAmountRightX, y2);
      } else {
        ctx.fillText(c.item.unit || 'pcs', colAmountRightX, y2);
      }
      y = y2 + numSize * 1.36 + (c.isLast ? 4 : itemGapPx);
    } else if (c.kind === 'row') {
      const f = `${c.bold ? '700' : '500'} ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      ctx.font = f;
      const rw = ctx.measureText(c.right).width + 12;
      const lines = wrapText(c.left, Math.max(innerW * 0.45, innerW - rw), f);
      ctx.textAlign = 'right';
      ctx.fillText(c.right, w - pad, y);
      ctx.textAlign = 'left';
      for (const ln of lines) {
        ctx.fillText(ln, pad, y);
        y += c.size * 1.32;
      }
      y += c.gap ?? 4;
    } else {
      const f = `${c.bold ? '700' : '500'} ${c.size}px 'Noto Sans Sinhala', 'Inter', sans-serif`;
      ctx.font = f;
      const lines = wrapText(c.txt, innerW, f);
      ctx.textAlign = c.align === 'center' ? 'center' : 'left';
      const x = c.align === 'center' ? w / 2 : pad;
      for (const ln of lines) {
        ctx.fillText(ln, x, y);
        y += c.size * 1.32;
      }
      y += c.gap ?? 4;
    }
  }
  return canvas;
}

function drawFittedLabelLine(
  ctx: CanvasRenderingContext2D,
  text: string,
  centerX: number,
  y: number,
  maxW: number,
  maxFontPx: number,
  minFontPx: number,
  weight: string,
  family: string
): number {
  let fs = maxFontPx;
  ctx.font = `${weight} ${fs}px ${family}`;
  while (fs > minFontPx && ctx.measureText(text).width > maxW) {
    fs = Math.max(minFontPx, fs - 0.8);
    ctx.font = `${weight} ${fs}px ${family}`;
  }
  let display = text;
  if (ctx.measureText(display).width > maxW) {
    while (display.length > 2 && ctx.measureText(`${display}…`).width > maxW) {
      display = display.slice(0, -1);
    }
    display = `${display}…`;
  }
  ctx.fillText(display, centerX, y);
  return fs * 1.15;
}

function renderBarcodeLabelCanvas(
  shop: ShopDoc,
  job: BarcodePrintJob,
  opts: BarcodePrintOptions,
  wPx: number,
  hPx: number
): HTMLCanvasElement {
  const w = Math.min(640, Math.max(160, Math.round(wPx)));
  const h = Math.min(480, Math.max(96, Math.round(hPx)));
  const ultraCompact = h <= 136; // 12–17mm stickers (25×15mm, 30×15mm)
  const compact = h > 136 && h <= 176; // 18–22mm stickers (30×20mm, 40×20mm)

  const padX = w <= 216 ? 6 : w <= 264 ? 8 : w <= 336 ? 10 : 14;
  const topPad = ultraCompact ? 3 : compact ? 5 : 7;
  const bottomPad = ultraCompact ? 4 : compact ? 6 : 8;
  const gap = ultraCompact ? 2 : compact ? 4 : 5;
  const quietMargin = w <= 264 ? 2 : 4;
  const innerW = w - padX * 2;

  const scaleW = w / 320;
  const scaleH = h / 224;
  const scale = Math.min(scaleW, scaleH);

  const hasShop = Boolean(opts.showShopName && shop.name);
  const hasCode = Boolean(opts.showCodeText);
  const priceStr = opts.showPrice
    ? `${formatMoney(job.product.sellingPriceCents, shop.currency || 'LKR')}${opts.showUnit && job.product.unit ? ` / ${job.product.unit}` : ''}`
    : '';
  const hasPrice = Boolean(priceStr);

  let shopFs = !hasShop ? 0 : ultraCompact ? Math.min(12, Math.max(9.5, 10.5 * Math.min(1.15, Math.max(0.88, w / 240)))) : compact ? 13 : Math.min(24, Math.max(13, 17 * scale));
  let nameFs = ultraCompact ? (hasShop ? 13 : 15) * Math.min(1.18, Math.max(0.88, w / 240)) : compact ? 16.5 : Math.min(28, Math.max(16, 21 * scale));
  let codeFs = !hasCode ? 0 : ultraCompact ? 10.5 : compact ? 12.5 : Math.min(20, Math.max(12, 15 * scale));
  let priceFs = !hasPrice ? 0 : ultraCompact ? (hasShop ? 14 : 16) * Math.min(1.18, Math.max(0.88, w / 240)) : compact ? 18 : Math.min(32, Math.max(17, 23 * scale));

  const minBarH = ultraCompact ? 40 : compact ? 52 : Math.round(h * 0.34);
  const lineH = (f: number) => (f > 0 ? f * 1.15 : 0);
  const rowsCount = (hasShop ? 1 : 0) + 1 + 1 + (hasCode ? 1 : 0) + (hasPrice ? 1 : 0);
  const totalGaps = Math.max(0, rowsCount - 1) * gap;
  const usableH = h - topPad - bottomPad - totalGaps;
  const estTextH = lineH(shopFs) + lineH(nameFs) + lineH(codeFs) + lineH(priceFs);
  if (estTextH > usableH - minBarH && estTextH > 0) {
    const shrink = Math.max(0.68, (usableH - minBarH) / estTextH);
    shopFs *= shrink;
    nameFs *= shrink;
    codeFs *= shrink;
    priceFs *= shrink;
  }
  const finalTextH = lineH(shopFs) + lineH(nameFs) + lineH(codeFs) + lineH(priceFs);
  const barH = Math.max(ultraCompact ? 38 : 48, Math.min(Math.round(h * 0.56), Math.floor(usableH - finalTextH)));
  const contentH = finalTextH + barH + totalGaps;
  const extraY = Math.max(0, h - topPad - bottomPad - contentH);

  const canvas = document.createElement('canvas');
  canvas.width = w;
  canvas.height = h;
  const ctx = canvas.getContext('2d')!;
  ctx.fillStyle = '#ffffff';
  ctx.fillRect(0, 0, w, h);
  ctx.fillStyle = '#000000';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'top';

  let y = topPad + Math.floor(extraY / 2);

  if (hasShop) {
    y += drawFittedLabelLine(ctx, shop.name, w / 2, y, innerW, shopFs, Math.max(8.5, shopFs * 0.78), '700', 'Inter, sans-serif') + gap;
  }
  y += drawFittedLabelLine(ctx, job.product.name, w / 2, y, innerW, nameFs, Math.max(10, nameFs * 0.72), '800', '"Noto Sans Sinhala", Inter, sans-serif') + gap;

  // Render crisp barcode onto a scratch canvas via JsBarcode
  const barCanvas = document.createElement('canvas');
  const clean = (job.barcodeValue || '').trim() || '2001234567893';
  const moduleW = w <= 264 ? 1.5 : w <= 340 ? 1.8 : 2;
  try {
    JsBarcode(barCanvas, clean, {
      format: /^\d{13}$/.test(clean) ? 'EAN13' : 'CODE128',
      width: moduleW,
      height: barH,
      displayValue: false,
      margin: quietMargin,
      background: '#ffffff',
      lineColor: '#000000',
    });
  } catch {
    JsBarcode(barCanvas, clean, {
      format: 'CODE128',
      width: moduleW,
      height: barH,
      displayValue: false,
      margin: quietMargin,
      background: '#ffffff',
      lineColor: '#000000',
    });
  }
  const drawW = Math.min(innerW, barCanvas.width);
  ctx.drawImage(barCanvas, (w - drawW) / 2, y, drawW, barH);
  y += barH + gap;

  if (hasCode) {
    y += drawFittedLabelLine(ctx, clean, w / 2, y, innerW, codeFs, Math.max(8.5, codeFs * 0.78), '600', 'monospace') + gap;
  }
  if (hasPrice) {
    drawFittedLabelLine(ctx, priceStr, w / 2, y, innerW, priceFs, Math.max(10.5, priceFs * 0.74), '800', 'Inter, sans-serif');
  }
  return canvas;
}

/**
 * Smart receipt print: sends raw TSPL (GAP 0 continuous) or ESC/POS directly over connected
 * Bluetooth BLE / USB thermal printer, OR seamlessly triggers AirPrint / System Print on iOS Safari!
 */
export async function smartPrintReceipt(
  shop: ShopDoc,
  sale: SaleDoc,
  items: CartItem[],
  workMode: PrinterWorkMode = getStoredPrinterWorkMode()
): Promise<'direct' | 'airprint'> {
  const cfg = loadSavedPrinterConfig();
  const spec = detectWebPrinterSpec(cfg.name, cfg.type);
  const effMm: 58 | 80 = cfg.paperWidthMm === 80 ? 80 : cfg.paperWidthMm === 58 ? 58 : spec.paperWidthMm;

  if (hasActiveDirectHardware()) {
    const canvas = await renderReceiptCanvas(shop, sale, items, effMm);
    const payload = workMode === 'LABEL' ? canvasToTsplContinuous(canvas, effMm, 10) : canvasToEscPos(canvas);
    await sendRawBytesDirect(payload);
    return 'direct';
  }
  printReceiptAutoSize(shop, sale, items, cfg.paperWidthMm === 80 ? '80MM' : cfg.paperWidthMm === 58 ? '58MM' : 'AUTO', workMode);
  return 'airprint';
}

export async function smartPrintBarcodeLabels(
  shop: ShopDoc,
  jobs: BarcodePrintJob[],
  opts: BarcodePrintOptions,
  workMode: PrinterWorkMode = getStoredPrinterWorkMode()
): Promise<'direct' | 'airprint'> {
  const dims = resolveWebBarcodeDimensions(shop, opts, workMode);
  if (hasActiveDirectHardware() && !dims.isA4) {
    const chunks: Uint8Array[] = [];
    const useTsplGap = dims.isGapLabel || (workMode === 'LABEL' && !dims.isTwoUp && dims.preset !== '58MM');
    if (useTsplGap) {
      for (const job of jobs) {
        if (job.copies <= 0) continue;
        const canvas = renderBarcodeLabelCanvas(shop, job, opts, dims.dotWidthPx, dims.dotHeightPx);
        chunks.push(canvasToTsplGapLabel(canvas, dims.widthMm, dims.heightMm, job.copies));
      }
    } else if (dims.isTwoUp) {
      // Flatten queue into 2-up side-by-side pairs on 80mm roll (576 dots)
      const flat: HTMLCanvasElement[] = [];
      for (const job of jobs) {
        if (job.copies <= 0) continue;
        const single = renderBarcodeLabelCanvas(shop, job, opts, 280, 216);
        const copies = Math.min(200, Math.max(1, job.copies));
        for (let i = 0; i < copies; i++) flat.push(single);
      }
      for (let i = 0; i < flat.length; i += 2) {
        const pair = document.createElement('canvas');
        pair.width = 576;
        pair.height = 224;
        const pctx = pair.getContext('2d')!;
        pctx.fillStyle = '#ffffff';
        pctx.fillRect(0, 0, pair.width, pair.height);
        pctx.drawImage(flat[i], 4, 4);
        if (i + 1 < flat.length) pctx.drawImage(flat[i + 1], 292, 4);
        chunks.push(canvasToEscPos(pair));
      }
    } else {
      for (const job of jobs) {
        if (job.copies <= 0) continue;
        const canvas = renderBarcodeLabelCanvas(shop, job, opts, dims.dotWidthPx, dims.dotHeightPx);
        const raw = canvasToEscPos(canvas);
        for (let i = 0; i < Math.min(200, job.copies); i++) chunks.push(raw);
      }
    }
    if (chunks.length > 0) await sendRawBytesDirect(concatUint8(chunks));
    return 'direct';
  }
  printBarcodeLabelsAutoSize(shop, jobs, opts, workMode);
  return 'airprint';
}

export async function sendStopEndlessFeedDirect(): Promise<void> {
  const cfg = loadSavedPrinterConfig();
  const spec = detectWebPrinterSpec(cfg.name, cfg.type);
  const wMm = cfg.paperWidthMm === 58 ? 52 : spec.paperWidthMm >= 80 ? 76 : 52;
  const cmd = `SIZE ${wMm} mm, 40 mm\r\nGAP 0 mm, 0 mm\r\nOFFSET 0 mm\r\nDIRECTION 1,0\r\nREFERENCE 0,0\r\nCLS\r\n`;
  await sendRawBytesDirect(asciiBytes(cmd));
}

export async function sendCalibrateGapDirect(): Promise<void> {
  await sendRawBytesDirect(asciiBytes('GAPDETECT\r\n'));
}

export async function sendKickCashDrawerDirect(workMode: PrinterWorkMode): Promise<void> {
  const bytes = workMode === 'LABEL' ? asciiBytes('CASHDRAWER 0,100,100\r\n') : new Uint8Array([0x1b, 0x70, 0x00, 0x19, 0xfa]);
  await sendRawBytesDirect(bytes);
}

export async function printTestBillSmart(shop: ShopDoc, workMode: PrinterWorkMode): Promise<'direct' | 'airprint'> {
  const sampleSale: SaleDoc = {
    id: 'test',
    shopId: shop.id,
    ownerUid: shop.ownerUid,
    invoiceNumber: `${shop.invoicePrefix || 'INV'}-TEST-001`,
    status: 'COMPLETED',
    customerId: '',
    customerName: workMode === 'LABEL' ? 'TSPL Label (GAP 0)' : 'ESC/POS Receipt',
    cashierName: 'Admin',
    branchName: 'Main',
    subtotalCents: 150000,
    itemDiscountCents: 0,
    billDiscountCents: 0,
    taxCents: 0,
    grandTotalCents: 150000,
    totalCostCents: 100000,
    profitCents: 50000,
    returnedTotalCents: 0,
    paymentMethod: 'CASH',
    cashPaidCents: 200000,
    cardPaidCents: 0,
    bankPaidCents: 0,
    paidAmountCents: 150000,
    creditAmountCents: 0,
    changeAmountCents: 50000,
    notes: 'සිංහල පරීක්ෂාව ✓, தமிழ் சோதனை ✓',
    createdAt: Date.now(),
    updatedAt: Date.now(),
  };
  const items: CartItem[] = [
    { productId: 't1', name: 'සිංහල පරීක්ෂාව ✓', barcode: '', unit: 'pcs', qty: 1, purchasePriceCents: 60000, unitPriceCents: 100000, discountCents: 0 },
    { productId: 't2', name: 'தமிழ் சோதனை ✓', barcode: '', unit: 'pcs', qty: 1, purchasePriceCents: 30000, unitPriceCents: 50000, discountCents: 0 },
  ];
  return smartPrintReceipt(shop, sampleSale, items, workMode);
}

export async function printTestBarcodeSmart(shop: ShopDoc, workMode: PrinterWorkMode): Promise<'direct' | 'airprint'> {
  const savedOpts = loadSavedBarcodePrintOptions();
  const sampleProd: ProductDoc = {
    id: 'test_bc',
    shopId: shop.id,
    ownerUid: shop.ownerUid,
    name: 'ZELVO Test Item (සාම්පල්)',
    barcode: '2001234567893',
    extraBarcodes: '',
    sku: '',
    category: 'General',
    brand: '',
    unit: 'pcs',
    purchasePriceCents: 30000,
    sellingPriceCents: 45000,
    wholesalePriceCents: 0,
    wholesaleMinQty: 0,
    stockQty: 10,
    minStock: 2,
    soldCount: 0,
    batchNumber: '',
    expiryDateMillis: null,
    isDeleted: false,
    updatedAt: Date.now(),
  };
  return smartPrintBarcodeLabels(
    shop,
    [{ product: sampleProd, barcodeValue: sampleProd.barcode, copies: 1 }],
    savedOpts,
    workMode
  );
}
