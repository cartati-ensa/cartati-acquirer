import { Observable } from 'rxjs';
import { PaymentResult } from './payment.models';
import { DailyStatement, LoginResult, MerchantTransaction, PhonePayment, TerminalPayment, TransactionFilters, TransactionPage } from './merchant-space.models';

/**
 * CFL-57 : espace commerçant.
 *   POST /api/auth/login                          → JWT (socle)
 *   POST /api/auth/change-password                → remplace le mot de passe provisoire (204)
 *   GET  /api/transactions?status&from&to&page&size → transactions du commerçant (JWT MERCHANT)
 *   POST /api/transactions/{id}/capture           → capture d'une transaction autorisée (CFL-70)
 *   POST /api/transactions/{id}/cancel            → annulation avant capture (CFL-58)
 *   POST /api/transactions/{id}/refunds           → remboursement total ou partiel (CFL-58)
 *   POST /api/transactions/terminal               → paiement au terminal (CFL-37)
 *   POST /api/transactions/terminal/qr            → paiement par le QR code du téléphone (CFL-37)
 *   GET  /api/transactions/daily-statement?date   → relevé journalier (CFL-59), aussi en .csv
 * Les erreurs sont converties en MerchantApiError.
 */
export abstract class MerchantApi {
  abstract login(phoneNumber: string, password: string): Observable<LoginResult>;
  abstract changePassword(token: string, currentPassword: string, newPassword: string): Observable<void>;
  abstract transactions(token: string, filters: TransactionFilters, page: number, size: number): Observable<TransactionPage>;
  abstract capture(token: string, transactionId: string): Observable<MerchantTransaction>;
  abstract cancel(token: string, transactionId: string): Observable<MerchantTransaction>;
  /** refundId : le même lors d'un nouvel essai, pour ne jamais rembourser deux fois. */
  abstract refund(token: string, transactionId: string, refundId: string, amountCents: number): Observable<MerchantTransaction>;
  abstract dailyStatement(token: string, date: string): Observable<DailyStatement>;
  abstract dailyStatementCsv(token: string, date: string): Observable<Blob>;
  abstract payAtTerminal(token: string, payment: TerminalPayment): Observable<PaymentResult>;
  abstract payByPhone(token: string, payment: PhonePayment): Observable<PaymentResult>;
}
