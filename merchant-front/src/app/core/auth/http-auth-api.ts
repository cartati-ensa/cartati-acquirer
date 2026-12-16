import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { inject } from '@angular/core';
import { Observable, catchError, map, throwError, timeout } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthApi } from './auth-api';
import { AuthError, Customer, LoginRequest, Order, RegisterRequest, Session } from './auth.models';

/** Le jeton est ajouté par authInterceptor. */
export class HttpAuthApi extends AuthApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/shop`;

  register(request: RegisterRequest): Observable<Session> {
    return this.http.post<Session>(`${this.base}/auth/register`, request).pipe(timeout(environment.httpTimeoutMs), catchError(toAuthError));
  }

  login(request: LoginRequest): Observable<Session> {
    return this.http.post<Session>(`${this.base}/auth/login`, request).pipe(timeout(environment.httpTimeoutMs), catchError(toAuthError));
  }

  logout(): Observable<void> {
    return this.http.post<void>(`${this.base}/auth/logout`, {}).pipe(timeout(environment.httpTimeoutMs));
  }

  me(): Observable<Customer> {
    return this.http.get<Customer>(`${this.base}/auth/me`).pipe(timeout(environment.httpTimeoutMs), catchError(toAuthError));
  }

  orders(): Observable<Order[]> {
    return this.http.get<OrderDto[]>(`${this.base}/orders`).pipe(
      timeout(environment.httpTimeoutMs),
      map((list) => list.map(toOrder)),
      catchError(toAuthError),
    );
  }
}

interface OrderDto extends Omit<Order, 'declineCode'> {
  refusalCode?: Order['declineCode'];
}

function toOrder(dto: OrderDto): Order {
  return {
    transactionId: dto.transactionId,
    orderReference: dto.orderReference,
    amountCents: dto.amountCents,
    maskedPan: dto.maskedPan,
    status: dto.status,
    declineCode: dto.refusalCode ?? null,
    createdAt: dto.createdAt,
  };
}

function toAuthError(err: unknown): Observable<never> {
  const http = err instanceof HttpErrorResponse ? err : null;
  const code = (http?.error?.code as string | undefined) ?? (http?.status === 401 ? 'UNAUTHENTICATED' : undefined);
  switch (code) {
    case 'EMAIL_ALREADY_USED':
      return throwError(() => new AuthError(code, 'Un compte existe déjà avec cette adresse e-mail. Connectez-vous.'));
    case 'INVALID_CREDENTIALS':
      return throwError(() => new AuthError(code, 'E-mail ou mot de passe incorrect.'));
    case 'ACCOUNT_LOCKED':
      return throwError(() => new AuthError(code, 'Trop de tentatives : votre compte est bloqué 15 minutes. Réessayez plus tard.'));
    case 'UNAUTHENTICATED':
      return throwError(() => new AuthError(code, 'Votre session a expiré. Connectez-vous à nouveau.'));
    default:
      return throwError(() => new AuthError('UNAVAILABLE', 'Le service est indisponible pour le moment. Réessayez dans un instant.'));
  }
}
