/** Statuts et codes de refus communs (CFL-23), identiques aux contrats A → B et B → C. */
export type TransactionStatus =
  | 'EN_ATTENTE'
  | 'AUTORISEE'
  | 'REFUSEE'
  | 'ANNULEE'
  | 'CAPTUREE'
  | 'REMBOURSEE';

export type DeclineCode =
  | 'SOLDE_INSUFFISANT'
  | 'CARTE_BLOQUEE'
  | 'CARTE_EXPIREE'
  | 'PLAFOND_DEPASSE'
  | 'OTP_INVALIDE'
  | 'SUSPICION_FRAUDE'
  | 'BANQUE_INDISPONIBLE';

/** Demande envoyée à merchant-service (via la Gateway). Le PAN ne quitte jamais ce payload. */
export interface PaymentRequest {
  merchantId: string;
  orderReference: string; // clé d'idempotence : identique lors d'un nouvel essai de la même commande
  amountCents: number;
  currency: 'MAD';
  cardNumber: string;
  expiryMonth: number;
  expiryYear: number;
  cvv: string;
}

/** Réponse normalisée pour l'écran, quelle que soit la source (mock ou API réelle). */
export interface PaymentResult {
  transactionId: string;
  status: TransactionStatus;
  declineCode: DeclineCode | null;
  otpRequired: boolean;
  authorizationCode: string | null;
  maskedPan: string;
  amountCents: number;
  /** CFL-48 : échéance de l'OTP (EN_ATTENTE) pour le compte à rebours ; absente hors attente. */
  otpExpiresAt?: string | null;
  /** CFL-48 : message lisible renvoyé par l'émetteur (ex. essais restants). Jamais l'OTP. */
  message?: string | null;
}
