import { firstValueFrom } from 'rxjs';
import { MOCK_OTP, MockPaymentApi } from './mock-payment-api';
import { PaymentRequest } from './payment.models';

function request(pan: string, orderReference: string = crypto.randomUUID(), cvv = '123'): PaymentRequest {
  return { merchantId: 'M-0001', orderReference, amountCents: 16_550, currency: 'MAD',
    cardNumber: pan, expiryMonth: 12, expiryYear: 2030, cvv };
}

describe('MockPaymentApi', () => {
  let api: MockPaymentApi;
  beforeEach(() => (api = new MockPaymentApi(0)));

  it('accepte une carte valide et masque le PAN au format 6+4', async () => {
    const res = await firstValueFrom(api.pay(request('4000000000000010')));
    expect(res.status).toBe('AUTORISEE');
    expect(res.authorizationCode).toMatch(/^[A-Z0-9]{6}$/);
    expect(res.maskedPan).toBe('400000******0010');
  });

  it('refuse avec le bon code', async () => {
    expect((await firstValueFrom(api.pay(request('4000000000000036')))).declineCode).toBe('SOLDE_INSUFFISANT');
    expect((await firstValueFrom(api.pay(request('4000000000000044')))).declineCode).toBe('CARTE_BLOQUEE');
    expect((await firstValueFrom(api.pay(request('4000000000000010', undefined, '000')))).declineCode)
      .toBe('SUSPICION_FRAUDE');
  });

  it('même orderReference = même transaction (idempotence)', async () => {
    const first = await firstValueFrom(api.pay(request('4000000000000010', 'CMD-1')));
    const again = await firstValueFrom(api.pay(request('4000000000000010', 'CMD-1')));
    expect(again.transactionId).toBe(first.transactionId);
  });

  it('OTP : bon code → accepté, 3 mauvais codes → refusé OTP_INVALIDE', async () => {
    const pending = await firstValueFrom(api.pay(request('4000000000000028')));
    expect(pending.status).toBe('EN_ATTENTE');
    expect(pending.otpRequired).toBeTrue();
    expect((await firstValueFrom(api.submitOtp(pending.transactionId, MOCK_OTP))).status).toBe('AUTORISEE');

    const other = await firstValueFrom(api.pay(request('4000000000000028')));
    await firstValueFrom(api.submitOtp(other.transactionId, '000000'));
    await firstValueFrom(api.submitOtp(other.transactionId, '000000'));
    const last = await firstValueFrom(api.submitOtp(other.transactionId, '000000'));
    expect(last.status).toBe('REFUSEE');
    expect(last.declineCode).toBe('OTP_INVALIDE');
  });

  it('banque lente : reste en attente puis annulée, jamais acceptée par défaut', async () => {
    const pending = await firstValueFrom(api.pay(request('4000000000000051')));
    expect(pending.status).toBe('EN_ATTENTE');
    let res = pending;
    for (let i = 0; i < 3; i++) {
      res = await firstValueFrom(api.status(pending.transactionId));
    }
    expect(res.status).toBe('ANNULEE');
    expect(res.declineCode).toBe('BANQUE_INDISPONIBLE');
  });
});
