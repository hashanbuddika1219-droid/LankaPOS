import React, { useEffect, useState } from 'react';
import {
  Bluetooth,
  Usb,
  Wifi,
  Printer,
  ArrowLeftRight,
  StopCircle,
  Ruler,
  Palette,
  QrCode,
  CheckCircle2,
  AlertCircle,
  Search,
  Copy,
  HelpCircle,
  ChevronDown,
  ChevronUp,
  Power,
  DollarSign,
} from 'lucide-react';
import type { ShopDoc } from '../types';
import type { PrinterWorkMode } from '../printEngine';
import {
  detectWebPrinterSpec,
  disconnectHardwarePrinter,
  isIosDevice,
  isWebBluetoothSupported,
  isWebUsbSupported,
  loadSavedPrinterConfig,
  printTestBarcodeSmart,
  printTestBillSmart,
  savePrinterConfig,
  searchAndConnectBluetoothPrinter,
  searchAndConnectUsbPrinter,
  sendCalibrateGapDirect,
  sendKickCashDrawerDirect,
  sendStopEndlessFeedDirect,
  subscribeLivePrinter,
  type LivePrinterState,
  type SavedWebPrinterConfig,
  type WebPrinterConnType,
} from '../webThermalPrinter';

interface Props {
  shop: ShopDoc;
  printerWorkMode: PrinterWorkMode;
  onTogglePrinterMode: () => void;
  onSetPrinterMode: (mode: PrinterWorkMode) => void;
  onSavePaperWidth: (mm: 58 | 80) => Promise<void>;
  onOpenReceiptDesigner: () => void;
  onOpenBarcodeStudio: () => void;
  onNotify: (msg: string) => void;
}

export const PrinterSetupView: React.FC<Props> = ({
  shop,
  printerWorkMode,
  onTogglePrinterMode,
  onSetPrinterMode,
  onSavePaperWidth,
  onOpenReceiptDesigner,
  onOpenBarcodeStudio,
  onNotify,
}) => {
  const [cfg, setCfg] = useState<SavedWebPrinterConfig>(() => loadSavedPrinterConfig());
  const [live, setLive] = useState<LivePrinterState>({ status: 'disconnected', label: '', transport: null });
  const [searching, setSearching] = useState(false);
  const [showXp365Guide, setShowXp365Guide] = useState(false);

  const bleSupported = isWebBluetoothSupported();
  const usbSupported = isWebUsbSupported();
  const ios = isIosDevice();

  useEffect(() => subscribeLivePrinter(setLive), []);

  const spec = detectWebPrinterSpec(cfg.name, cfg.type);
  const isLabel = printerWorkMode === 'LABEL';

  const updateCfg = (patch: Partial<SavedWebPrinterConfig>) => {
    setCfg((prev) => {
      const next = { ...prev, ...patch };
      savePrinterConfig(next);
      return next;
    });
  };

  const handleSearchBluetooth = async () => {
    setSearching(true);
    try {
      const res = await searchAndConnectBluetoothPrinter();
      updateCfg({ type: 'BLUETOOTH', name: res.name, address: res.id, paperWidthMm: 0 });
      if (res.spec.isLabelPrinter) {
        onSetPrinterMode('LABEL');
      }
      onNotify(`Connected to ${res.name}! (${res.spec.summary})`);
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'Bluetooth search failed';
      if (!/cancel/i.test(msg)) onNotify(msg);
    } finally {
      setSearching(false);
    }
  };

  const handleSearchUsb = async () => {
    setSearching(true);
    try {
      const res = await searchAndConnectUsbPrinter();
      updateCfg({ type: 'USB', name: res.name, address: res.id, paperWidthMm: 0 });
      if (res.spec.isLabelPrinter) {
        onSetPrinterMode('LABEL');
      }
      onNotify(`Connected USB Printer: ${res.name}!`);
    } catch (err) {
      const msg = err instanceof Error ? err.message : 'USB search failed';
      if (!/cancel/i.test(msg)) onNotify(msg);
    } finally {
      setSearching(false);
    }
  };

  const copyAppLink = async () => {
    try {
      await navigator.clipboard.writeText(window.location.href);
      onNotify('ZELVO Link copied! Paste it in Bluefy browser on iPhone/iPad ✓');
    } catch {
      onNotify(window.location.href);
    }
  };

  return (
    <div className="col" style={{ gap: 12 }}>
      <div>
        <h2 style={{ margin: 0, fontSize: 21, fontWeight: 800 }}>Thermal Printer Setup &amp; Search</h2>
        <div style={{ fontSize: 12.5, color: 'var(--text-subtle)' }}>
          Bluetooth BLE • USB • iOS AirPrint • Xprinter XP-365B Dual-Mode Support
        </div>
      </div>

      {/* Live Connection Status Card */}
      <div className="card col" style={{ gap: 8 }}>
        <div className="row-between" style={{ flexWrap: 'wrap' }}>
          {live.status === 'connected' ? (
            <span className="badge badge-emerald" style={{ fontSize: 12.5, padding: '5px 10px' }}>
              <CheckCircle2 size={14} style={{ verticalAlign: 'middle', marginRight: 4 }} />
              Connected: {live.label} ({live.transport})
            </span>
          ) : live.status === 'connecting' ? (
            <span className="badge badge-amber" style={{ fontSize: 12.5, padding: '5px 10px' }}>
              {live.label || 'Searching / Connecting...'}
            </span>
          ) : cfg.type === 'AIRPRINT' ? (
            <span className="badge badge-blue" style={{ fontSize: 12.5, padding: '5px 10px' }}>
              <Printer size={14} style={{ verticalAlign: 'middle', marginRight: 4 }} />
              iOS AirPrint / System Print Ready
            </span>
          ) : live.status === 'error' ? (
            <span className="badge badge-rose" style={{ fontSize: 12, padding: '5px 10px' }}>
              <AlertCircle size={14} style={{ verticalAlign: 'middle', marginRight: 4 }} />
              {live.errorMessage || 'Not connected'}
            </span>
          ) : (
            <span className="badge" style={{ background: 'var(--surface-alt)', color: 'var(--text-muted)', padding: '5px 10px' }}>
              {cfg.name ? `Saved: ${cfg.name} — Tap Search to Connect` : 'No Bluetooth/USB printer connected — AirPrint fallback active'}
            </span>
          )}
          {live.status === 'connected' && (
            <button
              className="btn btn-outline btn-sm"
              style={{ color: 'var(--rose)' }}
              onClick={() => {
                disconnectHardwarePrinter();
                onNotify('Printer disconnected');
              }}
            >
              <Power size={13} /> Disconnect
            </button>
          )}
        </div>
        <div>
          <span className="badge badge-blue">{spec.summary}</span>
        </div>
      </div>

      {/* 1-BUTTON RECEIPT <-> LABEL MODE SWITCH CARD */}
      <div className="card col" style={{ gap: 10 }}>
        <div className="row-between">
          <div>
            <div style={{ fontWeight: 800, fontSize: 15 }}>1-Tap Printer Mode (බිල් ↔ ස්ටිකර්)</div>
            <div style={{ fontSize: 12, fontWeight: 700, color: isLabel ? 'var(--amber)' : 'var(--emerald)' }}>
              {isLabel ? 'Active: Label Mode (TSPL • XP-365B)' : 'Active: Receipt Mode (ESC/POS)'}
            </div>
          </div>
          <span className={`badge ${isLabel ? 'badge-amber' : 'badge-emerald'}`}>
            {isLabel ? 'TSPL' : 'ESC/POS'}
          </span>
        </div>

        <button
          type="button"
          className="btn btn-primary"
          style={{
            width: '100%',
            height: 50,
            borderRadius: 14,
            fontSize: 14,
            background: isLabel ? 'var(--blue)' : '#d97706',
          }}
          onClick={onTogglePrinterMode}
        >
          <ArrowLeftRight size={19} />
          {isLabel ? 'Switch to Receipt Mode (ESC/POS බිල්)' : 'Switch to Label Mode (TSPL ස්ටිකර්)'}
        </button>

        <div
          style={{
            background: isLabel ? 'var(--amber-bg)' : 'var(--emerald-bg)',
            borderRadius: 10,
            padding: '9px 11px',
            fontSize: 12,
            color: 'var(--text)',
            lineHeight: 1.45,
          }}
        >
          {isLabel
            ? '✓ XP-365B Label Mode එකේදීම බිල් පේපර් (GAP 0 — එක දිගට යන්නේ නැත) සහ ස්ටිකර් (GAP 2mm) දෙකම හරියටම Print වේ!'
            : '✓ Standard POS Receipt Printer හෝ Receipt Mode දාපු XP-365B සඳහා වේගවත් ESC/POS බිල් සහ 2-Up බාර්කෝඩ් Print වේ!'}
        </div>

        {/* 1-Tap Paper Sensor Repair Buttons */}
        <div className="grid-2">
          <button
            className="btn btn-outline btn-sm"
            style={{ height: 40 }}
            onClick={async () => {
              try {
                await sendStopEndlessFeedDirect();
                onNotify('GAP 0 Continuous Bill Mode යැව්වා — බිල් එක දිගට යන්නේ නැත ✓');
              } catch {
                onNotify('Connect a Bluetooth/USB printer first (or use PAUSE+FEED guide below)');
              }
            }}
          >
            <StopCircle size={15} color="var(--rose)" /> Stop Endless Feed
          </button>
          <button
            className="btn btn-outline btn-sm"
            style={{ height: 40 }}
            onClick={async () => {
              try {
                await sendCalibrateGapDirect();
                onNotify('Sticker Gap Calibration (GAPDETECT) යැව්වා ✓');
              } catch {
                onNotify('Connect a Bluetooth/USB printer first to send GAPDETECT');
              }
            }}
          >
            <Ruler size={15} color="var(--blue)" /> Calibrate Gap
          </button>
        </div>

        {/* XP-365B Physical Switch Guide */}
        <button
          type="button"
          className="btn btn-outline btn-sm"
          style={{ justifyContent: 'space-between', width: '100%' }}
          onClick={() => setShowXp365Guide((v) => !v)}
        >
          <span className="row" style={{ gap: 6 }}>
            <HelpCircle size={15} color="var(--blue)" />
            XP-365B Printer එකේම Mode මාරු කරන විදිහ (PAUSE + FEED)
          </span>
          {showXp365Guide ? <ChevronUp size={15} /> : <ChevronDown size={15} />}
        </button>
        {showXp365Guide && (
          <div style={{ background: 'var(--surface-alt)', borderRadius: 10, padding: 11, fontSize: 12.5, lineHeight: 1.55 }}>
            <div><strong>XP-365B Hardware Mode Switch:</strong></div>
            <div>1. Printer එක <strong>OFF</strong> කරන්න.</div>
            <div>2. <strong>PAUSE</strong> බටන් එක ඔබාගෙනම <strong>Power ON</strong> කරන්න.</div>
            <div>3. <strong>Beep 2ක්</strong> ඇහුනම PAUSE අතහරින්න (දැන් Mode එක print වේ).</div>
            <div>4. <strong>FEED</strong> බටන් එක ඔබලා Receipt ↔ Label මාරු කරලා Printer එක Restart කරන්න.</div>
            <div style={{ color: 'var(--blue)', fontWeight: 700 }}>5. ඉන්පසු ඉහත 1-Tap Switch එකෙන් ඒ Mode එකම තෝරන්න.</div>
          </div>
        )}
      </div>

      {/* CONNECTION TYPE & LIVE PRINTER SEARCH */}
      <div className="card col" style={{ gap: 11 }}>
        <div style={{ fontWeight: 800, fontSize: 15 }}>Search &amp; Connect Printer</div>
        <div className="chip-bar">
          {(
            [
              ['BLUETOOTH', 'Bluetooth (BLE)', Bluetooth],
              ['AIRPRINT', 'iOS AirPrint / System', Printer],
              ['USB', 'USB Cable', Usb],
              ['WIFI', 'Wi-Fi / LAN', Wifi],
            ] as [WebPrinterConnType, string, React.ElementType][]
          ).map(([id, label, Icon]) => (
            <button
              key={id}
              className={`chip ${cfg.type === id ? 'active' : ''}`}
              onClick={() => updateCfg({ type: id })}
            >
              <Icon size={13} style={{ verticalAlign: 'middle', marginRight: 5 }} />
              {label}
            </button>
          ))}
        </div>

        {/* BLUETOOTH SEARCH PANEL */}
        {cfg.type === 'BLUETOOTH' && (
          <div className="col" style={{ gap: 9 }}>
            <button
              className="btn btn-primary"
              disabled={searching}
              style={{ width: '100%', height: 48 }}
              onClick={handleSearchBluetooth}
            >
              <Search size={17} />
              {searching ? 'Searching Nearby Bluetooth Printers...' : 'Search Bluetooth Printers (Scan)'}
            </button>

            {!bleSupported && (
              <div
                style={{
                  background: 'var(--amber-bg)',
                  border: '1px solid #fcd34d',
                  borderRadius: 12,
                  padding: 12,
                  fontSize: 12.5,
                  lineHeight: 1.5,
                  color: 'var(--text)',
                }}
              >
                <div style={{ fontWeight: 800, marginBottom: 4 }}>
                  {ios ? '📱 iPhone / iPad Safari Bluetooth සටහන:' : 'Browser Bluetooth Notice:'}
                </div>
                {ios ? (
                  <>
                    <div>
                      Apple Safari වල Web Bluetooth සෘජුව අවහිර කරලා තියෙනවා. ඔයාට ක්‍රම 2කින් iPhone/iPad එකෙන් Print කරන්න පුළුවන්:
                    </div>
                    <div style={{ marginTop: 6 }}>
                      <strong>1. Direct Bluetooth Search (XP-365B / MTP-2):</strong> App Store එකෙන් නොමිලේ <strong>Bluefy (Web BLE Browser)</strong> install කරලා මේ ZELVO Link එක open කළාම <strong>Search Bluetooth Printers</strong> බටන් එක 100% වැඩ!
                    </div>
                    <div style={{ marginTop: 4 }}>
                      <strong>2. iOS AirPrint / System Print:</strong> Wi-Fi / AirPrint printer තියෙනවා නම් දැන්ම Safari එකෙන්ම <strong>iOS AirPrint</strong> තෝරලා Print කරන්න පුළුවන්!
                    </div>
                    <div className="row" style={{ marginTop: 10, flexWrap: 'wrap' }}>
                      <button className="btn btn-primary btn-sm" onClick={copyAppLink}>
                        <Copy size={13} /> Copy Link for Bluefy
                      </button>
                      <button
                        className="btn btn-outline btn-sm"
                        onClick={() => {
                          updateCfg({ type: 'AIRPRINT' });
                          onNotify('Switched to iOS AirPrint / System Print ✓');
                        }}
                      >
                        <Printer size={13} /> Use iOS AirPrint Now
                      </button>
                    </div>
                  </>
                ) : (
                  <div>Open this ZELVO link in <strong>Google Chrome</strong> or <strong>Microsoft Edge</strong> to search &amp; connect Bluetooth printers directly.</div>
                )}
              </div>
            )}

            <div>
              <label className="label">Saved Printer Name (Auto-detects XP-365B / 80mm / 58mm)</label>
              <input
                className="input"
                placeholder="e.g. XP-365B, MTP-2, XP-80C..."
                value={cfg.name}
                onChange={(e) => updateCfg({ name: e.target.value })}
              />
            </div>
          </div>
        )}

        {/* USB SEARCH PANEL */}
        {cfg.type === 'USB' && (
          <div className="col" style={{ gap: 9 }}>
            <button
              className="btn btn-primary"
              disabled={searching}
              style={{ width: '100%', height: 48 }}
              onClick={handleSearchUsb}
            >
              <Usb size={17} />
              {searching ? 'Searching USB Printers...' : 'Search USB Thermal Printers'}
            </button>
            {!usbSupported && (
              <div style={{ fontSize: 12.5, color: 'var(--amber)', fontWeight: 600 }}>
                WebUSB works in Google Chrome / Edge on Windows, Mac &amp; Android USB-OTG. On iPhone/iPad Safari, use AirPrint or Bluefy BLE.
              </div>
            )}
          </div>
        )}

        {/* AIRPRINT / SYSTEM PRINT PANEL */}
        {cfg.type === 'AIRPRINT' && (
          <div style={{ background: 'var(--blue-soft)', borderRadius: 12, padding: 12, fontSize: 12.5, lineHeight: 1.5 }}>
            <strong>iOS AirPrint &amp; System Print Ready ✓</strong>
            <div>
              Works natively on every iPhone, iPad, Mac &amp; Windows PC. Automatically sizes receipts to <strong>{cfg.paperWidthMm || shop.paperWidthMm}mm</strong> (or 76mm in Label Mode) and barcodes to exact sticker or 2-up roll dimensions.
            </div>
          </div>
        )}

        {/* WIFI / LAN PANEL */}
        {cfg.type === 'WIFI' && (
          <div className="col" style={{ gap: 8 }}>
            <div>
              <label className="label">Printer Name</label>
              <input className="input" placeholder="e.g. XP-365B LAN / XP-80C" value={cfg.name} onChange={(e) => updateCfg({ name: e.target.value })} />
            </div>
            <div className="grid-2">
              <div>
                <label className="label">IP Address</label>
                <input className="input" placeholder="192.168.1.100" value={cfg.address} onChange={(e) => updateCfg({ address: e.target.value })} />
              </div>
              <div>
                <label className="label">Port</label>
                <input className="input tnum" type="number" value={cfg.port} onChange={(e) => updateCfg({ port: Number(e.target.value) || 9100 })} />
              </div>
            </div>
            <div style={{ fontSize: 12, color: 'var(--text-subtle)' }}>
              Browser security prevents direct raw TCP port 9100 from HTTPS pages; configure your Wi-Fi printer via iOS AirPrint or OS Printer Driver so ZELVO prints seamlessly.
            </div>
          </div>
        )}

        {/* Paper Size & Auto Print */}
        <div>
          <label className="label">Paper Size (Bills &amp; Barcodes)</label>
          <div className="chip-bar">
            <button
              className={`chip ${cfg.paperWidthMm === 0 ? 'active' : ''}`}
              onClick={() => updateCfg({ paperWidthMm: 0 })}
            >
              Auto ({spec.paperWidthMm}mm)
            </button>
            <button
              className={`chip ${cfg.paperWidthMm === 58 ? 'active' : ''}`}
              onClick={async () => {
                updateCfg({ paperWidthMm: 58 });
                await onSavePaperWidth(58);
              }}
            >
              58mm (Standard)
            </button>
            <button
              className={`chip ${cfg.paperWidthMm === 80 ? 'active' : ''}`}
              onClick={async () => {
                updateCfg({ paperWidthMm: 80 });
                await onSavePaperWidth(80);
              }}
            >
              80mm (Wide / XP-365B)
            </button>
          </div>
        </div>

        <label className="row-between" style={{ cursor: 'pointer', padding: '4px 0' }}>
          <span style={{ fontWeight: 600, fontSize: 13.5 }}>Auto-print receipt after checkout</span>
          <input
            type="checkbox"
            checked={cfg.autoPrint}
            onChange={(e) => updateCfg({ autoPrint: e.target.checked })}
            style={{ width: 20, height: 20, accentColor: 'var(--blue)' }}
          />
        </label>

        <div className="grid-2">
          <button className="btn btn-outline" onClick={onOpenReceiptDesigner}>
            <Palette size={15} /> Receipt Design
          </button>
          <button className="btn btn-outline" onClick={onOpenBarcodeStudio}>
            <QrCode size={15} /> Barcode Print
          </button>
        </div>
      </div>

      {/* TEST & ACTION BUTTONS */}
      <div className="card col" style={{ gap: 8 }}>
        <div className="grid-2">
          <button
            className="btn btn-primary"
            onClick={async () => {
              try {
                const mode = await printTestBillSmart(shop, printerWorkMode);
                onNotify(mode === 'direct' ? 'Test Bill sent directly to thermal printer ✓' : 'Test Bill opened in AirPrint / Print dialog ✓');
              } catch (err) {
                onNotify(err instanceof Error ? err.message : 'Test Bill failed');
              }
            }}
          >
            <Printer size={15} /> Test Bill
          </button>
          <button
            className="btn btn-outline"
            onClick={async () => {
              try {
                const mode = await printTestBarcodeSmart(shop, printerWorkMode);
                onNotify(mode === 'direct' ? 'Test Barcode sent directly to thermal printer ✓' : 'Test Barcode opened in Print dialog ✓');
              } catch (err) {
                onNotify(err instanceof Error ? err.message : 'Test Barcode failed');
              }
            }}
          >
            <QrCode size={15} /> Test Barcode
          </button>
        </div>
        <button
          className="btn btn-outline"
          style={{ width: '100%' }}
          onClick={async () => {
            try {
              await sendKickCashDrawerDirect(printerWorkMode);
              onNotify('Cash drawer kick signal sent ✓');
            } catch {
              onNotify('Connect a Bluetooth/USB thermal printer first to kick the cash drawer');
            }
          }}
        >
          <DollarSign size={15} /> Kick Cash Drawer
        </button>
      </div>
    </div>
  );
};
