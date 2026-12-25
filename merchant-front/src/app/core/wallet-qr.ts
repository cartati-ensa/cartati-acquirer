/** CFL-37 : contenu du QR code d'un portefeuille (docs/qr-portefeuille.md). Aucun numéro de carte. */
export interface WalletCode {
  token: string;
  cryptogram: string;
}

const FORMAT = /^CARTATI1:([A-Za-z0-9_-]{8,64}):([A-Za-z0-9_-]{8,64})$/;

/** null si ce QR code n'est pas un paiement (menu de restaurant, lien, autre version…). */
export function readWalletCode(text: string): WalletCode | null {
  const match = FORMAT.exec(text.trim());
  return match ? { token: match[1], cryptogram: match[2] } : null;
}
