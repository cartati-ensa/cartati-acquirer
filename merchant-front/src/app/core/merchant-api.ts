import { Observable } from 'rxjs';
import { LoginResult, MerchantTransaction, TransactionFilters, TransactionPage } from './merchant-space.models';

/**
 * CFL-57 : espace commerçant.
 *   POST /api/auth/login                          → JWT (socle)
 *   POST /api/auth/change-password                → remplace le mot de passe provisoire (204)
 *   GET  /api/transactions?status&from&to&page&size → transactions du commerçant (JWT MERCHANT)
 *   POST /api/transactions/{id}/capture           → capture d'une transaction autorisée (CFL-70)
 * Les erreurs sont converties en MerchantApiError.
 */
export abstract class MerchantApi {
  abstract login(phoneNumber: string, password: string): Observable<LoginResult>;
  abstract changePassword(token: string, currentPassword: string, newPassword: string): Observable<void>;
  abstract transactions(token: string, filters: TransactionFilters, page: number, size: number): Observable<TransactionPage>;
  abstract capture(token: string, transactionId: string): Observable<MerchantTransaction>;
}
