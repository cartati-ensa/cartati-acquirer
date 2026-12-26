import { HttpClient, HttpErrorResponse, HttpHeaders, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, catchError, map, throwError, timeout } from 'rxjs';
import { environment } from '../../environments/environment';
import { TransactionResponseDto, toResult } from './http-payment-api';
import { MerchantApi } from './merchant-api';
import {
  DailyStatement, LoginResult, MerchantApiError, MerchantTransaction, PhonePayment, TerminalPayment, TransactionFilters, TransactionPage,
} from './merchant-space.models';
import { PaymentResult } from './payment.models';

@Injectable()
export class HttpMerchantApi extends MerchantApi {
  private readonly http = inject(HttpClient);

  login(phoneNumber: string, password: string): Observable<LoginResult> {
    return this.http
      .post<LoginResult>(`${environment.apiBaseUrl}/auth/login`, { phoneNumber, password })
      .pipe(timeout(environment.httpTimeoutMs), catchError((e) => throwError(() => toError(e, true))));
  }

  changePassword(token: string, currentPassword: string, newPassword: string): Observable<void> {
    return this.http
      .post<void>(
        `${environment.apiBaseUrl}/auth/change-password`,
        { currentPassword, newPassword },
        { headers: new HttpHeaders({ Authorization: `Bearer ${token}` }) },
      )
      .pipe(timeout(environment.httpTimeoutMs), catchError((e) => throwError(() => toError(e, false))));
  }

  transactions(token: string, filters: TransactionFilters, page: number, size: number): Observable<TransactionPage> {
    let params = new HttpParams().set('page', page).set('size', size);
    if (filters.status) params = params.set('status', filters.status);
    if (filters.from) params = params.set('from', filters.from);
    if (filters.to) params = params.set('to', filters.to);
    return this.http
      .get<TransactionPage>(`${environment.apiBaseUrl}/transactions`, {
        params,
        headers: new HttpHeaders({ Authorization: `Bearer ${token}` }),
      })
      .pipe(timeout(environment.httpTimeoutMs), catchError((e) => throwError(() => toError(e, false))));
  }

  capture(token: string, transactionId: string): Observable<MerchantTransaction> {
    return this.http
      .post<MerchantTransaction>(
        `${environment.apiBaseUrl}/transactions/${encodeURIComponent(transactionId)}/capture`,
        null,
        { headers: new HttpHeaders({ Authorization: `Bearer ${token}` }) },
      )
      .pipe(timeout(environment.httpTimeoutMs), catchError((e) => throwError(() => toError(e, false))));
  }

  cancel(token: string, transactionId: string): Observable<MerchantTransaction> {
    return this.http
      .post<MerchantTransaction>(
        `${environment.apiBaseUrl}/transactions/${encodeURIComponent(transactionId)}/cancel`,
        null,
        { headers: new HttpHeaders({ Authorization: `Bearer ${token}` }) },
      )
      .pipe(timeout(environment.httpTimeoutMs), catchError((e) => throwError(() => toError(e, false))));
  }

  refund(token: string, transactionId: string, refundId: string, amountCents: number): Observable<MerchantTransaction> {
    return this.http
      .post<MerchantTransaction>(
        `${environment.apiBaseUrl}/transactions/${encodeURIComponent(transactionId)}/refunds`,
        { refundId, amountCents },
        { headers: new HttpHeaders({ Authorization: `Bearer ${token}` }) },
      )
      .pipe(timeout(environment.httpTimeoutMs), catchError((e) => throwError(() => toError(e, false))));
  }

  dailyStatement(token: string, date: string): Observable<DailyStatement> {
    return this.http
      .get<DailyStatement>(`${environment.apiBaseUrl}/transactions/daily-statement`, {
        params: { date },
        headers: new HttpHeaders({ Authorization: `Bearer ${token}` }),
      })
      .pipe(timeout(environment.httpTimeoutMs), catchError((e) => throwError(() => toError(e, false))));
  }

  dailyStatementCsv(token: string, date: string): Observable<Blob> {
    return this.http
      .get(`${environment.apiBaseUrl}/transactions/daily-statement.csv`, {
        params: { date },
        headers: new HttpHeaders({ Authorization: `Bearer ${token}` }),
        responseType: 'blob',
      })
      .pipe(timeout(environment.httpTimeoutMs), catchError((e) => throwError(() => toError(e, false))));
  }

  payAtTerminal(token: string, payment: TerminalPayment): Observable<PaymentResult> {
    return this.pay(token, 'terminal', payment);
  }

  payByPhone(token: string, payment: PhonePayment): Observable<PaymentResult> {
    return this.pay(token, 'terminal/qr', payment);
  }

  private pay(token: string, path: string, payment: TerminalPayment | PhonePayment): Observable<PaymentResult> {
    return this.http
      .post<TransactionResponseDto>(`${environment.apiBaseUrl}/transactions/${path}`, payment, {
        headers: new HttpHeaders({ Authorization: `Bearer ${token}` }),
      })
      .pipe(timeout(environment.httpTimeoutMs), map(toResult), catchError((e) => throwError(() => toError(e, false))));
  }
}

function toError(e: unknown, login: boolean): MerchantApiError {
  if (e instanceof HttpErrorResponse) {
    if (login && e.status === 403 && e.error?.code === 'ACCOUNT_BLOCKED') return 'BLOCKED';
    if (login && (e.status === 400 || e.status === 401 || e.status === 403 || e.status === 423)) return 'INVALID_CREDENTIALS';
    if (e.status === 400) return 'REJECTED';
    if (e.status === 401) return 'UNAUTHORIZED';
    if (e.status === 403) return 'FORBIDDEN';
    if (e.status === 404) return 'NOT_FOUND';
    if (e.status === 409) return 'CONFLICT';
    if (e.status === 503 || e.status === 504) return 'UNAVAILABLE';
  }
  return 'NETWORK';
}
