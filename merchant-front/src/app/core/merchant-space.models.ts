import { DeclineCode, TransactionStatus } from './payment.models';

/** CFL-57 : transaction telle que l'espace commerçant l'affiche (montant en centimes, carte masquée). */
export interface MerchantTransaction {
  transactionId: string;
  orderReference: string;
  amountCents: number;
  currency: string;
  maskedPan: string;
  status: TransactionStatus;
  refusalCode: DeclineCode | null;
  createdAt: string; // ISO 8601 UTC
  /** CFL-58 : remboursements (centimes). pendingRefund* : envoyé, réponse de la banque inconnue. */
  capturedAmountCents?: number | null;
  refundedAmountCents?: number;
  pendingRefundId?: string | null;
  pendingRefundAmountCents?: number | null;
}

/** CFL-37 : paiement au terminal. Carte présente : ni CVV ni code. */
export interface TerminalPayment {
  orderReference: string; // clé d'idempotence : la même tant que l'issue est inconnue
  amountCents: number;
  cardNumber: string;
  expiryMonth: number;
  expiryYear: number;
}

/** CFL-37 : paiement par le QR code du téléphone. Aucune carte ne passe par la boutique. */
export interface PhonePayment {
  orderReference: string;
  amountCents: number;
  token: string;
  cryptogram: string;
}

export interface TransactionPage {
  content: MerchantTransaction[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

/** CFL-59 : relevé d'un jour (UTC), montants en centimes. Encaissé = capturé ; net = encaissé - remboursé. */
export interface DailyStatement {
  merchantId: string;
  date: string; // AAAA-MM-JJ
  currency: string;
  totals: { status: TransactionStatus; count: number; amountCents: number; refundedCents: number }[];
  capturedCents: number;
  refundedCents: number;
  netCents: number;
}

export interface TransactionFilters {
  status: TransactionStatus | null;
  from: string | null; // AAAA-MM-JJ (UTC, inclus)
  to: string | null;
}

export interface LoginResult {
  token: string;
  role: string;
  passwordChangeRequired: boolean;
}

/** Erreurs distinguées par l'écran : session expirée, accès refusé, identifiants faux, réseau. */
export type MerchantApiError =
  | 'UNAUTHORIZED'
  | 'FORBIDDEN'
  | 'INVALID_CREDENTIALS'
  | 'BLOCKED' // compte bloqué par la banque ou après 5 erreurs
  | 'REJECTED' // la banque refuse la valeur envoyée
  | 'NOT_FOUND'
  | 'CONFLICT' // CFL-70 : la transaction ne peut plus être capturée
  | 'UNAVAILABLE' // banque ou switch sans réponse : rien n'a changé, on peut réessayer
  | 'NETWORK';
