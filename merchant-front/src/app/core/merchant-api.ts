import { Observable } from 'rxjs';
import { LoginResult, TransactionFilters, TransactionPage } from './merchant-space.models';

/**
 * CFL-57 : espace commerçant.
 *   POST /api/auth/login                          → JWT (socle)
 *   GET  /api/transactions?status&from&to&page&size → transactions du commerçant (JWT MERCHANT)
 * Les erreurs sont converties en MerchantApiError.
 */
export abstract class MerchantApi {
  abstract login(phoneNumber: string, password: string): Observable<LoginResult>;
  abstract transactions(token: string, filters: TransactionFilters, page: number, size: number): Observable<TransactionPage>;
}
