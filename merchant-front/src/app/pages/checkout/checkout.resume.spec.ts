import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed, discardPeriodicTasks, fakeAsync, tick } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { NEVER, Observable, of, throwError } from 'rxjs';
import { CATALOG, CartService } from '../../core/cart.service';
import { ORDERS_KEY, OrderHistory } from '../../core/order-history';
import { PaymentApi } from '../../core/payment-api';
import { ATTEMPT_KEY } from '../../core/payment-attempt';
import { PaymentRequest, PaymentResult } from '../../core/payment.models';
import { Checkout } from './checkout';

class FakeApi extends PaymentApi {
  requests: PaymentRequest[] = [];
  payReply: Observable<PaymentResult> = NEVER;
  statusReply: Observable<PaymentResult> = NEVER;
  pay(request: PaymentRequest): Observable<PaymentResult> {
    this.requests.push(request);
    return this.payReply;
  }
  submitOtp(): Observable<PaymentResult> {
    return NEVER;
  }
  status(): Observable<PaymentResult> {
    return this.statusReply;
  }
}

const result = (partial: Partial<PaymentResult>): PaymentResult => ({
  transactionId: 'tx-1',
  status: 'EN_ATTENTE',
  declineCode: null,
  otpRequired: false,
  authorizationCode: null,
  maskedPan: '400000******0010',
  amountCents: 4_550,
  ...partial,
});

/** Actualiser la page pendant un paiement ne doit ni le perdre ni permettre un double débit. */
describe('Checkout — actualisation pendant un paiement', () => {
  let api: FakeApi;
  let fixture: ComponentFixture<Checkout>;
  let el: HTMLElement;
  const find = (id: string) => el.querySelector<HTMLElement>(`[data-testid="${id}"]`);

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    api = new FakeApi();
  });
  afterEach(() => sessionStorage.clear());

  /** Tout est recréé sauf le stockage du navigateur : c'est ce que fait une actualisation. */
  function openPage(): void {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({
      imports: [Checkout],
      providers: [provideRouter([]), { provide: PaymentApi, useValue: api }],
    });
    fixture = TestBed.createComponent(Checkout);
    el = fixture.nativeElement;
    fixture.detectChanges();
  }

  function openWithCart(): void {
    openPage();
    TestBed.inject(CartService).add(CATALOG[0]);
    fixture.detectChanges();
  }

  function pay(pan = '4000000000000010'): void {
    for (const [id, value] of [['pan', pan], ['expiry', '12/30'], ['cvv', '987']]) {
      const input = find(id) as HTMLInputElement;
      input.value = value;
      input.dispatchEvent(new Event('input'));
    }
    find('pay')!.click();
    tick();
    fixture.detectChanges();
  }

  it('sans réponse avant l’actualisation : même référence de commande, même montant', fakeAsync(() => {
    openWithCart();
    pay();
    openPage();
    TestBed.inject(CartService).add(CATALOG[3]); // panier modifié : la commande partie ne change pas
    fixture.detectChanges();
    expect(find('technical-error')?.textContent).toContain('pas débité deux fois');
    pay();
    expect(api.requests.length).toBe(2);
    expect(api.requests[1].orderReference).toBe(api.requests[0].orderReference);
    expect(api.requests[1].amountCents).toBe(4_550);
  }));

  it('pendant l’OTP : revient à la saisie du code avec le compte à rebours, sans nouveau paiement', fakeAsync(() => {
    api.payReply = api.statusReply = of(
      result({ otpRequired: true, otpExpiresAt: new Date(Date.now() + 90_000).toISOString() }),
    );
    openWithCart();
    pay();
    openPage();
    tick();
    fixture.detectChanges();
    expect(find('otp')).not.toBeNull();
    expect(find('otp-timer')?.textContent).toMatch(/1:(30|29)/);
    expect(api.requests.length).toBe(1);
    discardPeriodicTasks();
  }));

  it('décision prise pendant l’absence : reçu affiché, panier vidé, commande enregistrée', fakeAsync(() => {
    api.payReply = of(result({ otpRequired: true }));
    openWithCart();
    pay();
    api.statusReply = of(result({ status: 'CAPTUREE', authorizationCode: 'A1B2C3' }));
    openPage();
    tick();
    fixture.detectChanges();
    expect(find('result-ok')?.textContent).toContain('A1B2C3');
    expect(TestBed.inject(CartService).count()).toBe(0);
    expect(TestBed.inject(OrderHistory).orders()[0].status).toBe('CAPTUREE');
    expect(sessionStorage.getItem(ATTEMPT_KEY)).toBeNull();
    discardPeriodicTasks();
  }));

  it('n’enregistre jamais le numéro de carte complet, la date ni le CVV', fakeAsync(() => {
    api.payReply = of(result({ otpRequired: true }));
    openWithCart();
    pay();
    expect(sessionStorage.getItem(ATTEMPT_KEY)).toContain('**** **** **** 0010');
    expect(localStorage.getItem(ORDERS_KEY)).not.toBeNull();
    const attempt = JSON.parse(sessionStorage.getItem(ATTEMPT_KEY)!);
    attempt.orderReference = ''; // UUID aléatoire : pourrait contenir « 987 » par hasard
    const stored = JSON.stringify(attempt) + localStorage.getItem(ORDERS_KEY)!.replace(/"date":"[^"]*"/, '');
    for (const secret of ['4000000000000010', '4000 0000', '400000', '12/30', '987']) {
      expect(stored).not.toContain(secret);
    }
    discardPeriodicTasks();
  }));

  it('409 (autre carte sur la même commande) : explication, puis nouvelle commande au choix du client', fakeAsync(() => {
    openWithCart();
    pay();
    openPage();
    api.payReply = throwError(() => new HttpErrorResponse({ status: 409 }));
    pay('4000000000000028');
    expect(find('technical-error')?.textContent).toContain('autre carte');
    find('start-over')!.click();
    fixture.detectChanges();
    api.payReply = of(result({ status: 'AUTORISEE', authorizationCode: 'B2' }));
    pay('4000000000000028');
    expect(api.requests[2].orderReference).not.toBe(api.requests[1].orderReference);
    expect(find('result-ok')).not.toBeNull();
  }));

  it('un paiement refusé n’apparaît pas dans les commandes', fakeAsync(() => {
    api.payReply = of(result({ status: 'REFUSEE', declineCode: 'SOLDE_INSUFFISANT' }));
    openWithCart();
    pay();
    expect(find('result-ko')).not.toBeNull();
    expect(TestBed.inject(OrderHistory).orders()).toEqual([]);
    expect(TestBed.inject(CartService).count()).toBe(1);
  }));
});
