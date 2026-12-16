import { DeclineCode, TransactionStatus } from '../payment.models';

/** Compte client de la boutique (merchant-service /api/shop). */
export interface Customer {
  id: string;
  fullName: string;
  email: string;
}

export interface Session {
  token: string;
  /** ISO 8601 : au-delà, le JWT est refusé par merchant-service et la session est oubliée. */
  expiresAt: string;
  customer: Customer;
}

export interface RegisterRequest {
  fullName: string;
  email: string;
  password: string;
}

export interface LoginRequest {
  email: string;
  password: string;
}

/** Une commande payée (ou tentée) par le client connecté. */
export interface Order {
  transactionId: string;
  orderReference: string;
  amountCents: number;
  maskedPan: string;
  status: TransactionStatus;
  declineCode: DeclineCode | null;
  createdAt: string;
}

/** Erreur métier renvoyée par l'API, déjà traduite pour l'écran. */
export class AuthError extends Error {
  constructor(readonly code: 'EMAIL_ALREADY_USED' | 'INVALID_CREDENTIALS' | 'ACCOUNT_LOCKED' | 'UNAUTHENTICATED' | 'UNAVAILABLE', message: string) {
    super(message);
  }
}
