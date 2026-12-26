import { Observable, delay, of, throwError } from 'rxjs';
import { MerchantApi } from './merchant-api';
import { DailyStatement, LoginResult, MerchantTransaction, PhonePayment, TerminalPayment, TransactionFilters, TransactionPage } from './merchant-space.models';
import { environment } from '../../environments/environment';
import { sumCents } from './money';
import { DeclineCode, PaymentResult, TransactionStatus } from './payment.models';
import { STATUS_LABELS } from './status-labels';

/** Mode démo (ng serve) : commerçant fictif, transactions générées dans le navigateur. */
export class MockMerchantApi extends MerchantApi {
  private readonly data: MerchantTransaction[] = generate();

  login(phoneNumber: string, password: string): Observable<LoginResult> {
    if (!phoneNumber || !password) return throwError(() => 'INVALID_CREDENTIALS');
    return of({ token: 'demo', role: 'MERCHANT', passwordChangeRequired: false }).pipe(delay(150));
  }

  changePassword(): Observable<void> {
    return of(undefined).pipe(delay(150));
  }

  transactions(_token: string, f: TransactionFilters, page: number, size: number): Observable<TransactionPage> {
    const fromMs = f.from ? Date.parse(f.from + 'T00:00:00Z') : -Infinity;
    const toMs = f.to ? Date.parse(f.to + 'T00:00:00Z') + 86_400_000 : Infinity;
    const all = this.data.filter((t) => {
      const at = Date.parse(t.createdAt);
      return (!f.status || t.status === f.status) && at >= fromMs && at < toMs;
    });
    const content = all.slice(page * size, page * size + size);
    return of({ content, page, size, totalElements: all.length, totalPages: Math.ceil(all.length / size) }).pipe(delay(150));
  }

  capture(_token: string, transactionId: string): Observable<MerchantTransaction> {
    const t = this.data.find((x) => x.transactionId === transactionId);
    if (!t) return throwError(() => 'NOT_FOUND');
    if (t.status === 'CAPTUREE') return of({ ...t }).pipe(delay(150));
    if (t.status !== 'AUTORISEE') return throwError(() => 'CONFLICT');
    t.status = 'CAPTUREE';
    t.capturedAmountCents = t.amountCents;
    return of({ ...t }).pipe(delay(300));
  }

  cancel(_token: string, transactionId: string): Observable<MerchantTransaction> {
    const t = this.data.find((x) => x.transactionId === transactionId);
    if (!t) return throwError(() => 'NOT_FOUND');
    if (t.status !== 'AUTORISEE' && t.status !== 'EN_ATTENTE' && t.status !== 'ANNULEE') return throwError(() => 'CONFLICT');
    t.status = 'ANNULEE';
    return of({ ...t }).pipe(delay(300));
  }

  refund(_token: string, transactionId: string, _refundId: string, amountCents: number): Observable<MerchantTransaction> {
    const t = this.data.find((x) => x.transactionId === transactionId);
    if (!t) return throwError(() => 'NOT_FOUND');
    if (t.status !== 'CAPTUREE') return throwError(() => 'CONFLICT');
    const captured = t.capturedAmountCents ?? t.amountCents;
    const total = (t.refundedAmountCents ?? 0) + amountCents;
    if (total > captured) return throwError(() => 'REJECTED');
    t.refundedAmountCents = total;
    if (total === captured) t.status = 'REMBOURSEE';
    return of({ ...t }).pipe(delay(300));
  }

  dailyStatement(_token: string, date: string): Observable<DailyStatement> {
    return of(this.statement(date)).pipe(delay(150));
  }

  /** Version courte : le vrai fichier est produit par merchant-service. */
  dailyStatementCsv(_token: string, date: string): Observable<Blob> {
    const mad = (cents: number) => (cents / 100).toFixed(2).replace('.', ',');
    const lines = this.statement(date).totals.map((t) => [t.status, t.count, mad(t.amountCents), mad(t.refundedCents)].join(';'));
    return of(new Blob(['\uFEFF' + ['Statut;Nombre;Montant (MAD);Remboursé (MAD)', ...lines].join('\r\n')], { type: 'text/csv' }))
      .pipe(delay(150));
  }

  private statement(date: string): DailyStatement {
    const day = this.data.filter((t) => t.createdAt.startsWith(date));
    const totals = (Object.keys(STATUS_LABELS) as TransactionStatus[]).map((status) => {
      const found = day.filter((t) => t.status === status);
      return {
        status,
        count: found.length,
        amountCents: sumCents(found.map((t) => t.capturedAmountCents ?? t.amountCents)),
        refundedCents: sumCents(found.map((t) => t.refundedAmountCents ?? 0)),
      };
    });
    const capturedCents = sumCents(totals.filter((t) => t.status === 'CAPTUREE' || t.status === 'REMBOURSEE').map((t) => t.amountCents));
    const refundedCents = sumCents(totals.map((t) => t.refundedCents));
    return { merchantId: environment.merchantId, date, currency: 'MAD', totals, capturedCents, refundedCents, netCents: capturedCents - refundedCents };
  }

  private readonly usedCodes = new Set<string>();

  /** Démo : un QR code déjà présenté est refusé, comme par token-service. */
  payByPhone(token: string, payment: PhonePayment): Observable<PaymentResult> {
    const replayed = this.usedCodes.has(payment.cryptogram);
    this.usedCodes.add(payment.cryptogram);
    return this.payAtTerminal(token, {
      ...payment, cardNumber: replayed ? '4000000000000069' : '4000000000000010', expiryMonth: 9, expiryYear: 2030,
    });
  }

  /** Mêmes cartes de test que la boutique : 0036 solde insuffisant, 0044 bloquée, 0051 banque muette. */
  payAtTerminal(_token: string, payment: TerminalPayment): Observable<PaymentResult> {
    const pan = payment.cardNumber;
    const declineCode: DeclineCode | null = pan.endsWith('0036') ? 'SOLDE_INSUFFISANT'
      : pan.endsWith('0044') ? 'CARTE_BLOQUEE'
      : pan.endsWith('0069') ? 'SUSPICION_FRAUDE'
      : pan.endsWith('0051') ? 'BANQUE_INDISPONIBLE' : null;
    const status: TransactionStatus = !declineCode ? 'AUTORISEE' : pan.endsWith('0051') ? 'ANNULEE' : 'REFUSEE';
    const result: PaymentResult = {
      transactionId: crypto.randomUUID(), status, declineCode, otpRequired: false,
      authorizationCode: declineCode ? null : 'K7M2QX',
      maskedPan: `${pan.slice(0, 6)}******${pan.slice(-4)}`, amountCents: payment.amountCents,
    };
    this.data.unshift({
      transactionId: result.transactionId, orderReference: payment.orderReference, amountCents: payment.amountCents,
      currency: 'MAD', maskedPan: result.maskedPan, status, refusalCode: declineCode, createdAt: new Date().toISOString(),
    });
    return of(result).pipe(delay(1800));
  }
}

function generate(): MerchantTransaction[] {
  const statuses: TransactionStatus[] = ['AUTORISEE', 'AUTORISEE', 'REFUSEE', 'AUTORISEE', 'EN_ATTENTE', 'ANNULEE'];
  const now = Date.now();
  return Array.from({ length: 23 }, (_, i) => {
    const status = statuses[i % statuses.length];
    return {
      transactionId: `00000000-0000-4000-8000-${String(i).padStart(12, '0')}`,
      orderReference: `CMD-${String(1000 + i)}`,
      amountCents: 4500 + ((i * 3700) % 30000),
      currency: 'MAD',
      maskedPan: i % 3 === 0 ? '512345******0046' : '400000******0010',
      status,
      refusalCode: status === 'REFUSEE' ? 'SOLDE_INSUFFISANT' : null,
      createdAt: new Date(now - i * 7 * 3_600_000).toISOString(),
    };
  });
}
