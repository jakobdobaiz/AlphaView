import type { AlphaViewSettings, CameraTelemetry, DiagnosticLogEntry } from './types';

export interface DiagnosticPdfInput {
  appLabel: string;
  generatedAt: Date;
  settings: AlphaViewSettings;
  telemetry: CameraTelemetry;
  logs: readonly DiagnosticLogEntry[];
  environment: {
    protocol: string;
    userAgent: string;
    viewport: string;
    standalonePwa: boolean;
  };
}

/** Encodes Unicode German text into WinAnsi (CP1252) PDF literal string bytes. */
function encodePdfWinAnsi(text: string): string {
  let out = '';
  for (let i = 0; i < text.length; i++) {
    const code = text.charCodeAt(i);
    if (code === 0x28 || code === 0x29 || code === 0x5c) {
      out += '\\' + text[i];
    } else if (code >= 0x20 && code <= 0x7e) {
      out += text[i];
    } else if (code >= 0xa0 && code <= 0xff) {
      out += '\\' + code.toString(8).padStart(3, '0');
    } else if (code === 0x2013 || code === 0x2014) {
      out += '-';
    } else if (code === 0x201e || code === 0x201c || code === 0x201d) {
      out += '"';
    } else if (code === 0x2026) {
      out += '...';
    } else if (code === 0x00d7) {
      out += 'x';
    } else {
      out += ' ';
    }
  }
  return out;
}

function wrapLine(text: string, maxChars: number): string[] {
  const clean = text.replace(/\r?\n/g, ' ').trim();
  if (clean.length <= maxChars) return [clean];
  const words = clean.split(/\s+/);
  const lines: string[] = [];
  let current = '';
  for (const word of words) {
    if (!current) {
      if (word.length <= maxChars) {
        current = word;
      } else {
        for (let i = 0; i < word.length; i += maxChars) {
          lines.push(word.slice(i, i + maxChars));
        }
      }
    } else if (current.length + 1 + word.length <= maxChars) {
      current += ' ' + word;
    } else {
      lines.push(current);
      current = word;
    }
  }
  if (current) lines.push(current);
  return lines;
}

interface PdfTextLine {
  text: string;
  bold?: boolean;
  size?: number;
  colorRgb?: [number, number, number];
  spaceBefore?: number;
}

/**
 * Pure TypeScript PDF-1.4 diagnostic report generator (A4, multi-page, zero dependencies).
 * Produces a standards-compliant binary PDF with WinAnsi German encoding and accurate xref table.
 */
export function buildDiagnosticPdfBytes(input: DiagnosticPdfInput): Uint8Array<ArrayBuffer> {
  const stamp = input.generatedAt.toLocaleString('de-DE');
  const lines: PdfTextLine[] = [
    { text: `${input.appLabel} - Diagnose-Protokoll`, bold: true, size: 16, colorRgb: [0.24, 0.35, 0.29] },
    { text: `Erstellt am: ${stamp}`, size: 9, colorRgb: [0.35, 0.39, 0.36] },
    { text: '1. System- & Verbindungsstatus', bold: true, size: 12, spaceBefore: 10 },
    { text: `Ausfuehrungsart: ${input.environment.standalonePwa ? 'Installierte Web-PWA (Browser-Engine)' : 'Browser-Webansicht'} | Protokoll: ${input.environment.protocol}` },
    { text: `Ansicht: ${input.environment.viewport} | Geraet: ${input.environment.userAgent.slice(0, 86)}` },
    { text: `Aktiver Transport: ${input.telemetry.transportKind.toUpperCase()} | Verbunden: ${input.telemetry.connected ? 'JA' : 'NEIN'} | Status: ${input.telemetry.statusMessage}` },
    { text: `Modus-Einstellung: ${input.settings.transportMode.toUpperCase()} | Kamera: ${input.settings.cameraDeviceName}` },
    { text: `Gespeichertes Kamera-WLAN: ${input.settings.wifiSsid} | IP: ${input.settings.cameraIp}` },
    {
      text: `Belichtung & Fokus: Modus ${input.telemetry.exposureMode} | ${input.telemetry.shutterSpeed} | F${input.telemetry.fNumber} | ISO ${input.telemetry.iso} | EV ${input.telemetry.ev} | ${input.telemetry.focusMode} (${Math.round(input.telemetry.focusPlane * 100)}%)`,
    },
    {
      text: `Monitor-Helfer: Peaking=${input.settings.peakingEnabled ? `AN (${input.settings.peakingColor}/${input.settings.peakingSensitivity})` : 'AUS'} | Zebra=${input.settings.zebraEnabled ? `${input.settings.zebraLevel}%` : 'AUS'} | Spiegel=${input.settings.mirrorEnabled ? 'AN' : 'AUS'}`,
    },
    { text: `2. Verbindungsprotokoll (${input.logs.length} Eintraege)`, bold: true, size: 12, spaceBefore: 10 },
  ];

  if (input.logs.length === 0) {
    lines.push({ text: 'Keine Protokolleintraege vorhanden.', colorRgb: [0.4, 0.4, 0.4] });
  } else {
    for (const entry of input.logs) {
      const prefix = `${entry.time} [${entry.category}/${entry.level.toUpperCase()}] `;
      const wrapped = wrapLine(prefix + entry.message, 88);
      const rgb: [number, number, number] =
        entry.level === 'error'
          ? [0.78, 0.14, 0.14]
          : entry.level === 'warn'
            ? [0.64, 0.36, 0.05]
            : [0.1, 0.12, 0.11];
      wrapped.forEach((segment, idx) => {
        lines.push({
          text: idx === 0 ? segment : `    ${segment}`,
          size: 9,
          colorRgb: rgb,
        });
      });
    }
  }

  // Paginate lines onto A4 pages (595 x 842 pt)
  const pageWidth = 595;
  const pageHeight = 842;
  const marginX = 42;
  const startY = pageHeight - 48;
  const minY = 48;

  const pageStreams: string[] = [];
  let currentCommands: string[] = [];
  let y = startY;

  const flushPage = () => {
    if (currentCommands.length > 0) {
      pageStreams.push(currentCommands.join('\n'));
      currentCommands = [];
      y = startY;
    }
  };

  for (const item of lines) {
    const fontSize = item.size ?? 10;
    const lineHeight = fontSize + 5;
    const extraGap = item.spaceBefore ?? 0;
    if (y - extraGap - lineHeight < minY) {
      flushPage();
    }
    y -= extraGap;
    const [r, g, b] = item.colorRgb ?? [0.08, 0.1, 0.09];
    const fontRef = item.bold ? '/F2' : '/F1';
    const encoded = encodePdfWinAnsi(item.text);
    currentCommands.push(
      `BT ${fontRef} ${fontSize} Tf ${r.toFixed(2)} ${g.toFixed(2)} ${b.toFixed(2)} rg 1 0 0 1 ${marginX} ${y} Tm (${encoded}) Tj ET`,
    );
    y -= lineHeight;
  }
  flushPage();

  if (pageStreams.length === 0) {
    pageStreams.push('BT /F1 10 Tf 1 0 0 1 42 790 Tm (AlphaView Protokoll) Tj ET');
  }

  // Assemble PDF objects:
  // 1: Catalog, 2: Pages, 3: Helvetica Regular, 4: Helvetica Bold, then pairs of (Page, Content)
  const objects: string[] = [];
  const pageObjIds: number[] = [];
  const firstPageObjId = 5;

  for (let i = 0; i < pageStreams.length; i++) {
    pageObjIds.push(firstPageObjId + i * 2);
  }

  objects.push('1 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n');
  objects.push(
    `2 0 obj\n<< /Type /Pages /Kids [${pageObjIds.map((id) => `${id} 0 R`).join(' ')}] /Count ${pageObjIds.length} >>\nendobj\n`,
  );
  objects.push(
    '3 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica /Encoding /WinAnsiEncoding >>\nendobj\n',
  );
  objects.push(
    '4 0 obj\n<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold /Encoding /WinAnsiEncoding >>\nendobj\n',
  );

  for (let i = 0; i < pageStreams.length; i++) {
    const pageId = firstPageObjId + i * 2;
    const contentId = pageId + 1;
    const stream = pageStreams[i];
    objects.push(
      `${pageId} 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${pageWidth} ${pageHeight}] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents ${contentId} 0 R >>\nendobj\n`,
    );
    objects.push(
      `${contentId} 0 obj\n<< /Length ${stream.length} >>\nstream\n${stream}\nendstream\nendobj\n`,
    );
  }

  const chunks: string[] = ['%PDF-1.4\n'];
  const offsets: number[] = [0];
  let bytePos = chunks[0].length;

  for (const obj of objects) {
    offsets.push(bytePos);
    chunks.push(obj);
    bytePos += obj.length;
  }

  const xrefPos = bytePos;
  let xref = `xref\n0 ${objects.length + 1}\n0000000000 65535 f \n`;
  for (let i = 1; i <= objects.length; i++) {
    xref += `${String(offsets[i]).padStart(10, '0')} 00000 n \n`;
  }
  const trailer = `trailer\n<< /Size ${objects.length + 1} /Root 1 0 R >>\nstartxref\n${xrefPos}\n%%EOF\n`;
  chunks.push(xref, trailer);

  const asciiPdf = chunks.join('');
  const bytes = new Uint8Array(asciiPdf.length);
  for (let i = 0; i < asciiPdf.length; i++) {
    bytes[i] = asciiPdf.charCodeAt(i) & 0xff;
  }
  return bytes;
}

export async function exportDiagnosticPdf(
  settings: AlphaViewSettings,
  telemetry: CameraTelemetry,
  logs: readonly DiagnosticLogEntry[],
): Promise<string> {
  const now = new Date();
  const stamp = [
    now.getFullYear(),
    String(now.getMonth() + 1).padStart(2, '0'),
    String(now.getDate()).padStart(2, '0'),
    '_',
    String(now.getHours()).padStart(2, '0'),
    String(now.getMinutes()).padStart(2, '0'),
    String(now.getSeconds()).padStart(2, '0'),
  ].join('');
  const filename = `AlphaView_Protokoll_${stamp}.pdf`;

  const standalonePwa =
    typeof window !== 'undefined' &&
    window.matchMedia?.('(display-mode: standalone)').matches === true;

  const pdfBytes = buildDiagnosticPdfBytes({
    appLabel: 'AlphaView (Web-PWA)',
    generatedAt: now,
    settings,
    telemetry,
    logs,
    environment: {
      protocol: typeof window !== 'undefined' ? window.location.protocol : 'unknown',
      userAgent: typeof navigator !== 'undefined' ? navigator.userAgent : 'unknown',
      viewport: typeof window !== 'undefined' ? `${window.innerWidth}x${window.innerHeight}` : '0x0',
      standalonePwa,
    },
  });

  const blob = new Blob([pdfBytes], { type: 'application/pdf' });

  // Always trigger direct download so the user immediately has the PDF in Downloads
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  document.body.appendChild(a);
  a.click();
  a.remove();
  window.setTimeout(() => URL.revokeObjectURL(url), 4000);

  return filename;
}
