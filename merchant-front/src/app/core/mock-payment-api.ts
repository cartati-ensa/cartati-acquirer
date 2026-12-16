import { Observable, delay, of, throwError } from 'rxjs';
import { digitsOnly } from './card';
import { PaymentApi } from './payment-api';
import { Order } from './auth/auth.models';
import { DeclineCode, PaymentRequest, PaymentResult, TransactionStatus } from './payment.models';

/** Cartes de test (BIN 400000, Luhn valide) : affichées sur l'écran de paiement en mode mock. */
export const TEST_CARDS: ReadonlyArray<{ pan: string; scenario: string }> = [
  { pan: '4000000000000010', scenario: 'Paiement accepté' },
  { pan: '4000000000000028', scenario: 'OTP demandé (code : 123456)' },
  { pan: '4000000000000036', scenario: 'Refusé : solde insuffisant' },
  { pan: '4000000000000044', scenario: 'Refusé : carte bloquée' },
  { pan: '4000000000000051', scenario: 'Banque lente : en attente puis annulé' },
];

export const MOCK_OTP = '123456';

/** Paiements simulés de la session, lus par la page « Mes commandes » en mode démo. */
export const MOCK_LEDGER: Order[] = [];
const MOCK_CVV_REFUSED = '000';

interface MockTransaction {
  orderReference: string;
  createdAt: string;
  result: PaymentResult;
  pendingPolls: number;
  otpAttempts: number;
}

/**
 * Simule merchant-service → switch → émetteur dans le navigateur, avec les mêmes statuts,
 * codes et règles d'idempotence que les contrats. Sert tant que CFL-35 n'est pas disponible.
 * Instanciée par la fabrique de app.config.ts (pas d'injection : paramètre de latence pour les tests).
 */
export class MockPaymentApi extends PaymentApi {
  private readonly byId = new Map<string, MockTransaction>();
  private readonly byOrder = new Map<string, string>();

  constructor(private readonly latencyMs = 600) {
    super();
  }

  pay(request: PaymentRequest): Observable<PaymentResult> {
    const existingId = this.byOrder.get(request.orderReference);
    if (existingId) {
      // Idempotence : même commande → même transaction, aucun second débit
      return this.reply(this.byId.get(existingId)!.result);
    }
    const pan = digitsOnly(request.cardNumber);
    const transactionId = crypto.randomUUID();
    const base: PaymentResult = {
      transactionId,
      status: 'AUTORISEE',
      declineCode: null,
      otpRequired: false,
      authorizationCode: null,
      maskedPan: `${pan.slice(0, 6)}${'*'.repeat(pan.length - 10)}${pan.slice(-4)}`,
      amountCents: request.amountCents,
    };
    const tx: MockTransaction = {
      orderReference: request.orderReference,
      createdAt: new Date().toISOString(),
      result: base,
      pendingPolls: 0,
      otpAttempts: 0,
    };

    if (request.cvv === MOCK_CVV_REFUSED) {
      tx.result = refused(base, 'SUSPICION_FRAUDE');
    } else if (pan.endsWith('0028')) {
      tx.result = { ...base, status: 'EN_ATTENTE', otpRequired: true };
    } else if (pan.endsWith('0036')) {
      tx.result = refused(base, 'SOLDE_INSUFFISANT');
    } else if (pan.endsWith('0044')) {
      tx.result = refused(base, 'CARTE_BLOQUEE');
    } else if (pan.endsWith('0051')) {
      tx.result = { ...base, status: 'EN_ATTENTE' };
      tx.pendingPolls = 3;
    } else {
      tx.result = approved(base);
    }

    this.byId.set(transactionId, tx);
    this.byOrder.set(request.orderReference, transactionId);
    return this.reply(tx.result);
  }

  submitOtp(transactionId: string, otp: string): Observable<PaymentResult> {
    const tx = this.byId.get(transactionId);
    if (!tx || !tx.result.otpRequired || tx.result.status !== 'EN_ATTENTE') {
      return throwError(() => new Error('Transaction inconnue ou OTP non attendu'));
    }
    tx.otpAttempts++;
    if (otp === MOCK_OTP) {
      tx.result = approved({ ...tx.result, otpRequired: false });
    } else if (tx.otpAttempts >= 3) {
      tx.result = refused({ ...tx.result, otpRequired: false }, 'OTP_INVALIDE');
    } else {
      // Encore des essais : la transaction reste en attente d'OTP
      return this.reply({ ...tx.result, declineCode: 'OTP_INVALIDE' });
    }
    return this.reply(tx.result);
  }

  status(transactionId: string): Observable<PaymentResult> {
    const tx = this.byId.get(transactionId);
    if (!tx) {
      return throwError(() => new Error('Transaction inconnue'));
    }
    if (tx.result.status === 'EN_ATTENTE' && !tx.result.otpRequired) {
      tx.pendingPolls--;
      if (tx.pendingPolls <= 0) {
        // Le switch a annulé après le timeout émetteur (reversal) : jamais « accepté » par défaut
        tx.result = { ...tx.result, status: 'ANNULEE', declineCode: 'BANQUE_INDISPONIBLE' };
      }
    }
    return this.reply(tx.result);
  }

  private reply(result: PaymentResult): Observable<PaymentResult> {
    this.record(result);
    return of({ ...result }).pipe(delay(this.latencyMs));
  }

  private record(result: PaymentResult): void {
    const tx = this.byId.get(result.transactionId);
    if (!tx) {
      return;
    }
    const order: Order = {
      transactionId: result.transactionId,
      orderReference: tx.orderReference,
      amountCents: result.amountCents,
      maskedPan: result.maskedPan,
      status: result.status,
      declineCode: result.status === 'EN_ATTENTE' ? null : result.declineCode,
      createdAt: tx.createdAt,
    };
    const index = MOCK_LEDGER.findIndex((o) => o.transactionId === order.transactionId);
    if (index >= 0) {
      MOCK_LEDGER[index] = order;
    } else {
      MOCK_LEDGER.push(order);
    }
  }
}

function approved(base: PaymentResult): PaymentResult {
  const code = Math.random().toString(36).slice(2, 8).toUpperCase().padEnd(6, '0');
  return { ...base, status: 'AUTORISEE' as TransactionStatus, declineCode: null, authorizationCode: code };
}

function refused(base: PaymentResult, code: DeclineCode): PaymentResult {
  return { ...base, status: 'REFUSEE', declineCode: code, otpRequired: false };
}
