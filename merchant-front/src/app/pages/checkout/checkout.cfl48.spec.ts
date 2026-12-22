import { ComponentFixture, TestBed, fakeAsync, tick, discardPeriodicTasks } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Observable, of, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { CATALOG, CartService } from '../../core/cart.service';
import { PaymentApi } from '../../core/payment-api';
import { PaymentRequest, PaymentResult } from '../../core/payment.models';
import { Checkout } from './checkout';

/**
 * CFL-48 — robustesse du parcours OTP boutique (point 4) : essais 1-2 (EN_ATTENTE, declineCode=null,
 * message affiché), expiration sans soumission, reprise après une erreur ponctuelle de consultation,
 * et retour à la saisie si l'état réel est encore EN_ATTENTE avec OTP requis (puis expiration encore
 * visible sans nouvelle soumission). Jamais de re-soumission automatique ni de décision inventée.
 *
 * NB : exécuter via `npm ci && npm run test:ci` (node_modules retiré pour libérer le disque).
 */
const POLL = environment.pendingPollIntervalMs;
const MAX = environment.pendingPollMaxAttempts;

class ScriptablePaymentApi extends PaymentApi {
  payResult!: PaymentResult;
  submitQueue: PaymentResult[] = [];
  submitThrowsFirst = false;
  statusValue!: PaymentResult; // état courant renvoyé par status()
  statusErrorOnce = false;
  submitCalls = 0;
  payRequests: PaymentRequest[] = [];
  payError = false;

  pay(request: PaymentRequest): Observable<PaymentResult> {
    this.payRequests.push(request);
    if (this.payError) {
      this.payError = false;
      return throwError(() => new Error('réseau indisponible'));
    }
    return of(this.payResult);
  }
  submitOtp(_transactionId: string, _otp: string): Observable<PaymentResult> {
    this.submitCalls++;
    if (this.submitThrowsFirst) {
      this.submitThrowsFirst = false;
      return throwError(() => new Error('réseau indisponible'));
    }
    return of(this.submitQueue.shift()!);
  }
  status(_transactionId: string): Observable<PaymentResult> {
    if (this.statusErrorOnce) {
      this.statusErrorOnce = false;
      return throwError(() => new Error('réseau'));
    }
    return of(this.statusValue);
  }
}

function result(partial: Partial<PaymentResult>): PaymentResult {
  return {
    transactionId: 'tx-1',
    status: 'EN_ATTENTE',
    declineCode: null,
    otpRequired: false,
    authorizationCode: null,
    maskedPan: '400000******0010',
    amountCents: 1000,
    ...partial,
  };
}

const PENDING = () => result({ status: 'EN_ATTENTE', otpRequired: true });
const REFUSED = () => result({ status: 'REFUSEE', otpRequired: false, declineCode: 'OTP_INVALIDE' });

describe('Checkout — robustesse OTP (CFL-48)', () => {
  let fixture: ComponentFixture<Checkout>;
  let el: HTMLElement;
  let api: ScriptablePaymentApi;

  beforeEach(() => {
    localStorage.clear();
    sessionStorage.clear();
    api = new ScriptablePaymentApi();
    TestBed.configureTestingModule({
      imports: [Checkout],
      providers: [provideRouter([]), { provide: PaymentApi, useValue: api }],
    });
    TestBed.inject(CartService).add(CATALOG[0]);
    fixture = TestBed.createComponent(Checkout);
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  afterEach(() => fixture.destroy());

  function pay() {
    const set = (id: string, v: string) => {
      const input = el.querySelector<HTMLInputElement>(`[data-testid="${id}"]`)!;
      input.value = v;
      input.dispatchEvent(new Event('input'));
    };
    set('pan', '4000000000000010');
    set('expiry', '12/30');
    set('cvv', '123');
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-testid="pay"]')!.click();
  }

  function sendOtp(code: string) {
    const otp = el.querySelector<HTMLInputElement>('[data-testid="otp"]')!;
    otp.value = code;
    otp.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('[data-testid="send-otp"]')!.click();
  }

  it('étape OTP : affiche la référence du paiement pour l’application de la banque', fakeAsync(() => {
    api.payResult = PENDING();
    api.statusValue = PENDING();
    pay();
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="tx-ref"]')?.textContent?.trim()).toBe('tx-1');
    discardPeriodicTasks();
  }));

  it('autre carte après un refus définitif : nouvelle référence de commande, le paiement repart', fakeAsync(() => {
    api.payResult = result({ status: 'REFUSEE', declineCode: 'SOLDE_INSUFFISANT' });
    pay();
    tick();
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-testid="retry"]')!.click();
    fixture.detectChanges();

    api.payResult = result({ status: 'AUTORISEE', authorizationCode: 'A1' });
    pay();
    tick();
    fixture.detectChanges();

    expect(api.payRequests.length).toBe(2);
    expect(api.payRequests[1].orderReference).not.toBe(api.payRequests[0].orderReference);
    expect(el.querySelector('[data-testid="result-ok"]')).not.toBeNull();
    discardPeriodicTasks();
  }));

  it('nouvel essai sans réponse du serveur : même référence de commande (jamais de double débit)', fakeAsync(() => {
    api.payError = true;
    pay();
    tick();
    fixture.detectChanges();
    api.payResult = result({ status: 'AUTORISEE', authorizationCode: 'A1' });
    pay();
    tick();

    expect(api.payRequests.length).toBe(2);
    expect(api.payRequests[1].orderReference).toBe(api.payRequests[0].orderReference);
    discardPeriodicTasks();
  }));

  it('essai incorrect : reste à la saisie, declineCode nul, message affiché', fakeAsync(() => {
    api.payResult = PENDING();
    api.statusValue = PENDING();
    api.submitQueue = [result({ status: 'EN_ATTENTE', otpRequired: true, declineCode: null, message: 'OTP incorrect, 2 essai(s) restant(s)' })];
    pay();
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="otp"]')).not.toBeNull();

    sendOtp('000000');
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="otp"]')).not.toBeNull();
    expect(el.textContent).toContain('2 essai(s) restant(s)');
    discardPeriodicTasks();
  }));

  it('expiration sans soumission : bascule en refus via la surveillance d’état', fakeAsync(() => {
    api.payResult = PENDING();
    api.statusValue = PENDING();
    pay();
    tick();
    fixture.detectChanges();
    tick(POLL); // encore EN_ATTENTE
    api.statusValue = REFUSED(); // l'émetteur expire l'OTP (aucune soumission)
    tick(POLL);
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="result-ko"]')).not.toBeNull();
    discardPeriodicTasks();
  }));

  it('erreur ponctuelle de consultation : surveillance conservée puis décision finale', fakeAsync(() => {
    api.payResult = PENDING();
    api.statusValue = PENDING();
    api.statusErrorOnce = true; // 1er tic en erreur réseau
    pay();
    tick();
    fixture.detectChanges();
    tick(POLL); // erreur -> surveillance maintenue
    api.statusValue = REFUSED();
    tick(POLL); // rétablissement -> décision finale
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="result-ko"]')).not.toBeNull();
    discardPeriodicTasks();
  }));

  it('échec technique de soumission : retour à la saisie, puis expiration visible sans nouvelle soumission', fakeAsync(() => {
    api.payResult = PENDING();
    api.statusValue = PENDING();
    api.submitThrowsFirst = true; // la soumission échoue techniquement
    pay();
    tick();
    fixture.detectChanges();
    const callsBefore = api.submitCalls;

    sendOtp('123456');
    tick(POLL * MAX); // pollUntilFinal : état réel encore EN_ATTENTE + OTP requis
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="otp"]')).not.toBeNull(); // saisie redevenue disponible

    api.statusValue = REFUSED(); // expiration côté émetteur
    tick(POLL); // la surveillance reprise rend le refus visible
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="result-ko"]')).not.toBeNull();
    expect(api.submitCalls).toBe(callsBefore + 1); // une seule soumission : pas de re-soumission automatique
    discardPeriodicTasks();
  }));
});
