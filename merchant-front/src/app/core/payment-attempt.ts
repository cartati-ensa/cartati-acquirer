import { CartLine, StoredLine, fromStored, toStored } from './cart.service';
import { readJson, session, writeJson } from './storage';

export const ATTEMPT_KEY = 'souk.paiement.v1';

/**
 * Paiement dont la décision n'est pas encore connue, gardé pour l'onglet seulement. Sans lui, actualiser
 * la page pendant un paiement créerait une nouvelle commande, donc un possible DOUBLE DÉBIT.
 * On n'enregistre que la référence, l'identifiant de transaction et les 4 derniers chiffres de la carte.
 */
export interface PaymentAttempt {
  orderReference: string;
  /** null tant que le serveur n'a pas répondu à la première demande. */
  transactionId: string | null;
  card: string;
  lines: CartLine[];
}

export function saveAttempt(attempt: PaymentAttempt | null): void {
  writeJson(session, ATTEMPT_KEY, attempt && { ...attempt, lines: toStored(attempt.lines) });
}

export function loadAttempt(): PaymentAttempt | null {
  const raw = readJson(session, ATTEMPT_KEY) as
    | { orderReference?: unknown; transactionId?: unknown; card?: unknown; lines?: StoredLine[] }
    | null;
  if (typeof raw?.orderReference !== 'string') {
    return null;
  }
  return {
    orderReference: raw.orderReference,
    transactionId: typeof raw.transactionId === 'string' ? raw.transactionId : null,
    card: typeof raw.card === 'string' ? raw.card : '',
    lines: fromStored(raw.lines),
  };
}
