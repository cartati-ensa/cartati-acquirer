import { Observable } from 'rxjs';
import { Customer, LoginRequest, Order, RegisterRequest, Session } from './auth.models';

/**
 * Contrat front ↔ merchant-service pour les comptes clients de la boutique :
 *   POST /api/shop/auth/register   POST /api/shop/auth/login   POST /api/shop/auth/logout
 *   GET  /api/shop/auth/me         GET  /api/shop/orders
 * Implémentations : HttpAuthApi (API réelle) et MockAuthApi (mode démo), choisies dans app.config.ts.
 */
export abstract class AuthApi {
  abstract register(request: RegisterRequest): Observable<Session>;
  abstract login(request: LoginRequest): Observable<Session>;
  abstract logout(): Observable<void>;
  abstract me(): Observable<Customer>;
  abstract orders(): Observable<Order[]>;
}
