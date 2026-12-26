import type { jsPDF } from 'jspdf';
import { environment } from '../../environments/environment';
import { DailyStatement } from './merchant-space.models';
import { formatMad } from './money';
import { TransactionStatus } from './payment.models';
import { STATUS_LABELS } from './status-labels';

/** Couleurs de styles.scss : le PDF reprend l'identité de la boutique. */
const INK = '#191b2e';
const INK_SOFT = '#4a4d63';
const MUTED = '#6e7187';
const PAPER = '#f3f4f8';
const LINE = '#dfe1ea';
const MAJORELLE = '#3a3fd0';
const SAFFRON = '#f2b233';

/** Pastilles de statut : mêmes fonds et textes que dans la liste des transactions. */
const BADGES: Record<TransactionStatus, [background: string, text: string]> = {
  EN_ATTENTE: ['#fff3d6', '#7a5200'],
  AUTORISEE: ['#e3f3ee', '#0a4f40'],
  REFUSEE: ['#fbeceb', '#b3261e'],
  ANNULEE: ['#ecedfc', '#2a2ea6'],
  CAPTUREE: ['#e3f3ee', '#0a4f40'],
  REMBOURSEE: ['#ecedfc', '#2a2ea6'],
};

/** Polices du site au format TTF (public/fonts) : jsPDF ne lit pas le WOFF2. */
const FONTS = [
  { file: 'bricolage-grotesque-650.ttf', name: 'Display', style: 'normal' },
  { file: 'instrument-sans-400.ttf', name: 'Body', style: 'normal' },
  { file: 'instrument-sans-600.ttf', name: 'Body', style: 'bold' },
];

const PAGE_WIDTH = 210;
const LEFT = 18;
const RIGHT = PAGE_WIDTH - LEFT;

/** CFL-59 : relevé journalier en PDF (une page A4). Aucun calcul ici : les totaux sont ceux du serveur. */
export async function statementPdf(s: DailyStatement, now = new Date()): Promise<Blob> {
  // Chargé seulement au clic : la boutique ne télécharge pas jsPDF.
  // Ses modules HTML/SVG, inutiles ici, sont exclus du build (externalDependencies dans angular.json).
  const { jsPDF } = await import('jspdf');
  const doc = new jsPDF({ unit: 'mm', format: 'a4', compress: true });
  await addFonts(doc);
  doc.setProperties({ title: `Relevé journalier du ${s.date}`, author: 'CARTATI', subject: `Commerçant ${s.merchantId}` });
  doc.setLanguage('fr');

  header(doc);
  title(doc, s);
  summary(doc, s);
  const bottom = table(doc, s, 128);
  text(doc, 'Paiements créés ce jour-là (heure UTC). Un paiement accepté compte comme encaissé après sa capture.',
    LEFT, bottom + 8, { size: 9, color: MUTED });
  footer(doc, now);
  return doc.output('blob');
}

async function addFonts(doc: jsPDF): Promise<void> {
  await Promise.all(FONTS.map(async ({ file, name, style }) => {
    const response = await fetch(`fonts/${file}`);
    if (!response.ok) throw new Error(`Police introuvable : ${file}`);
    const bytes = new Uint8Array(await response.arrayBuffer());
    let binary = '';
    for (const byte of bytes) binary += String.fromCharCode(byte);
    doc.addFileToVFS(file, btoa(binary));
    doc.addFont(file, name, style);
  }));
}

/** Bandeau encre, frise zellige et logo, comme l'en-tête du site. */
function header(doc: jsPDF): void {
  doc.setFillColor(INK).rect(0, 0, PAGE_WIDTH, 34, 'F');
  for (let x = 3.5; x < PAGE_WIDTH; x += 7) star(doc, x, 4, 1.25);
  star(doc, LEFT + 5, 21, 3.4);
  text(doc, environment.merchantName, LEFT + 14, 23, { font: 'Display', size: 17, color: '#ffffff' });
  text(doc, environment.useMock ? 'Mode démo' : 'CARTATI', RIGHT, 22.7,
    { size: 10, bold: true, color: environment.useMock ? SAFFRON : '#ffffff', align: 'right' });
}

function title(doc: jsPDF, s: DailyStatement): void {
  const day = new Intl.DateTimeFormat('fr-FR', { dateStyle: 'full', timeZone: 'UTC' }).format(new Date(`${s.date}T00:00:00Z`));
  text(doc, 'Relevé journalier', LEFT, 53, { font: 'Display', size: 26 });
  text(doc, day.charAt(0).toUpperCase() + day.slice(1), LEFT, 61, { size: 12, color: INK_SOFT });
  text(doc, 'Commerçant', RIGHT, 53, { size: 9, color: MUTED, align: 'right' });
  text(doc, s.merchantId, RIGHT, 61, { size: 12, bold: true, align: 'right' });
}

/** Encaissé et remboursé sur fond clair, net en bleu : c'est le chiffre à retenir. */
function summary(doc: jsPDF, s: DailyStatement): void {
  const gap = 5;
  const width = (RIGHT - LEFT - 2 * gap) / 3;
  const cards: [string, number][] = [['Encaissé', s.capturedCents], ['Remboursé', s.refundedCents], ['Net', s.netCents]];
  cards.forEach(([label, cents], i) => {
    const main = i === 2;
    const x = LEFT + i * (width + gap);
    doc.setFillColor(main ? MAJORELLE : PAPER).roundedRect(x, 73, width, 29, 3, 3, 'F');
    text(doc, label, x + 6, 83, { size: 10, color: main ? '#ffffff' : INK_SOFT });
    text(doc, formatMad(cents), x + 6, 94, { font: 'Display', size: 16, color: main ? '#ffffff' : INK, maxWidth: width - 12 });
  });
}

/** Renvoie la position du bas du tableau. */
function table(doc: jsPDF, s: DailyStatement, top: number): number {
  const count = 98;
  const amount = 145;
  const refunded = RIGHT - 4;
  const row = 11;
  text(doc, 'Totaux par statut', LEFT, top - 7, { font: 'Display', size: 14 });

  doc.setFillColor(PAPER).rect(LEFT, top, RIGHT - LEFT, 10, 'F');
  const head = { size: 9, bold: true, color: INK_SOFT };
  text(doc, 'Statut', LEFT + 4, top + 6.3, head);
  text(doc, 'Nombre', count, top + 6.3, { ...head, align: 'right' });
  text(doc, 'Montant', amount, top + 6.3, { ...head, align: 'right' });
  text(doc, 'Remboursé', refunded, top + 6.3, { ...head, align: 'right' });

  let y = top + 10;
  for (const t of s.totals) {
    const [background, color] = BADGES[t.status];
    const label = STATUS_LABELS[t.status];
    doc.setFont('Body', 'bold').setFontSize(9);
    doc.setFillColor(background).roundedRect(LEFT + 4, y + 2.5, doc.getTextWidth(label) + 7, 6, 3, 3, 'F');
    text(doc, label, LEFT + 7.5, y + 6.6, { size: 9, bold: true, color });
    // Un statut sans paiement reste affiché, en gris.
    const cell = { size: 10.5, color: t.count ? INK : MUTED, align: 'right' as const };
    text(doc, String(t.count), count, y + 6.8, cell);
    text(doc, formatMad(t.amountCents), amount, y + 6.8, cell);
    text(doc, formatMad(t.refundedCents), refunded, y + 6.8, cell);
    y += row;
    doc.setDrawColor(LINE).setLineWidth(0.25).line(LEFT, y, RIGHT, y);
  }
  return y;
}

function footer(doc: jsPDF, now: Date): void {
  const printed = new Intl.DateTimeFormat('fr-FR', { dateStyle: 'short', timeStyle: 'short', timeZone: 'UTC' }).format(now);
  doc.setDrawColor(LINE).setLineWidth(0.25).line(LEFT, 279, RIGHT, 279);
  text(doc, 'Projet CARTATI, ENSA Marrakech', LEFT, 285, { size: 8.5, color: MUTED });
  text(doc, `Édité le ${printed} UTC`, RIGHT, 285, { size: 8.5, color: MUTED, align: 'right' });
}

/** Étoile zellige à huit branches : deux carrés superposés et un point safran. */
function star(doc: jsPDF, x: number, y: number, half: number): void {
  const d = half * Math.SQRT2;
  doc.setFillColor(MAJORELLE).rect(x - half, y - half, 2 * half, 2 * half, 'F');
  doc.lines([[d, d], [-d, d], [-d, -d]], x, y - d, [1, 1], 'F', true);
  doc.setFillColor(SAFFRON).circle(x, y, half * 0.42, 'F');
}

interface TextStyle {
  size: number;
  font?: 'Display' | 'Body';
  bold?: boolean;
  color?: string;
  align?: 'left' | 'right';
  /** Largeur à ne pas dépasser : la taille est réduite si le texte est trop long. */
  maxWidth?: number;
}

function text(doc: jsPDF, value: string, x: number, y: number, style: TextStyle): void {
  doc.setFont(style.font ?? 'Body', style.bold ? 'bold' : 'normal').setFontSize(style.size).setTextColor(style.color ?? INK);
  const width = doc.getTextWidth(value);
  if (style.maxWidth && width > style.maxWidth) doc.setFontSize((style.size * style.maxWidth) / width);
  doc.text(value, x, y, { align: style.align ?? 'left' });
}
