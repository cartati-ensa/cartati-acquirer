import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map, timeout } from 'rxjs';
import { environment } from '../../environments/environment';
import { PaymentApi } from './payment-api';
import { DeclineCode, PaymentRequest, PaymentResult, TransactionStatus } from './payment.models';

/** Réponse de merchant-service (TransactionResponse de CFL-34, enrichie par CFL-35). */
export interface TransactionResponseDto {
  transactionId: string;
  status: TransactionStatus;
  refusalCode?: DeclineCode | null;
  declineCode?: DeclineCode | null;
  otpRequired?: boolean;
  authorizationCode?: string | null;
  maskedPan: string;
  amountCents: number;
  otpExpiresAt?: string | null;
  message?: string | null;
}

@Injectable()
export class HttpPaymentApi extends PaymentApi {
  private readonly http = inject(HttpClient);
  private readonly base = `${environment.apiBaseUrl}/transactions`;

  pay(request: PaymentRequest): Observable<PaymentResult> {
    return this.http
      .post<TransactionResponseDto>(this.base, request)
      .pipe(timeout(environment.httpTimeoutMs), map(toResult));
  }

  submitOtp(transactionId: string, otp: string): Observable<PaymentResult> {
    return this.http
      .post<TransactionResponseDto>(`${this.base}/${encodeURIComponent(transactionId)}/otp`, { otp })
      .pipe(timeout(environment.httpTimeoutMs), map(toResult));
  }

  status(transactionId: string): Observable<PaymentResult> {
    return this.http
      .get<TransactionResponseDto>(`${this.base}/${encodeURIComponent(transactionId)}`)
      .pipe(timeout(environment.httpTimeoutMs), map(toResult));
  }
}

export function toResult(dto: TransactionResponseDto): PaymentResult {
  return {
    transactionId: dto.transactionId,
    status: dto.status,
    declineCode: dto.declineCode ?? dto.refusalCode ?? null,
    otpRequired: dto.otpRequired ?? false,
    authorizationCode: dto.authorizationCode ?? null,
    maskedPan: dto.maskedPan,
    amountCents: dto.amountCents,
    otpExpiresAt: dto.otpExpiresAt ?? null,
    message: dto.message ?? null,
  };
}
