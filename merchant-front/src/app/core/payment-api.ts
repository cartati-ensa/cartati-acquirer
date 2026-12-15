import { Observable } from 'rxjs';
import { PaymentRequest, PaymentResult } from './payment.models';

/**
 * Contrat front ↔ merchant-service (à confirmer avec CFL-35) :
 *   POST /api/transactions              → crée la transaction et l'envoie au switch
 *   POST /api/transactions/{id}/otp     → envoie l'OTP saisi par le client
 *   GET  /api/transactions/{id}         → état courant (après un timeout)
 */
export abstract class PaymentApi {
  abstract pay(request: PaymentRequest): Observable<PaymentResult>;
  abstract submitOtp(transactionId: string, otp: string): Observable<PaymentResult>;
  abstract status(transactionId: string): Observable<PaymentResult>;
}
