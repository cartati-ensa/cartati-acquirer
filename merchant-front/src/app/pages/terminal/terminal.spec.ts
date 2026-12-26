import { ComponentFixture, TestBed, fakeAsync, tick } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { of, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { MerchantApi } from '../../core/merchant-api';
import { MerchantTransaction } from '../../core/merchant-space.models';
import { PaymentApi } from '../../core/payment-api';
import { PaymentResult } from '../../core/payment.models';
import { PhoneReader } from './phone-reader';
import { Terminal } from './terminal';

const CARD = '4000000000000010';

const result = (values: Partial<PaymentResult> = {}): PaymentResult => ({
  transactionId: 't1', status: 'AUTORISEE', declineCode: null, otpRequired: false, authorizationCode: 'A1B2C3',
  maskedPan: '400000******0010', amountCents: 4550, ...values,
});

describe('Terminal de paiement (CFL-37)', () => {
  let fixture: ComponentFixture<Terminal>;
  let el: HTMLElement;
  let merchant: jasmine.SpyObj<MerchantApi>;
  let payments: jasmine.SpyObj<PaymentApi>;

  beforeEach(() => {
    merchant = jasmine.createSpyObj('MerchantApi', ['payAtTerminal', 'payByPhone', 'capture']);
    payments = jasmine.createSpyObj('PaymentApi', ['status']);
    TestBed.configureTestingModule({
      imports: [Terminal],
      providers: [{ provide: MerchantApi, useValue: merchant }, { provide: PaymentApi, useValue: payments }],
    });
    fixture = TestBed.createComponent(Terminal);
    fixture.componentRef.setInput('token', 'jwt');
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  const text = () => el.textContent!.replace(/\s+/g, ' ');
  const get = <T extends HTMLElement>(id: string) => el.querySelector<T>(`[data-testid="${id}"]`)!;
  const press = (...ids: string[]) => ids.forEach((id) => {
    get<HTMLButtonElement>(id).click();
    fixture.detectChanges();
  });
  const type = (id: string, value: string) => {
    const input = get<HTMLInputElement>(id);
    input.value = value;
    input.dispatchEvent(new Event('input'));
  };
  const pay = (card = CARD, expiry = '0930') => {
    press('t-4', 't-5', 't-5', 't-0', 't-ok');
    type('t-number', card);
    type('t-expiry', expiry);
    press('t-insert');
  };

  it('tape le montant, insère la carte, imprime le ticket sans le numéro complet', () => {
    merchant.payAtTerminal.and.returnValue(of(result()));
    pay();
    const [token, sent] = merchant.payAtTerminal.calls.mostRecent().args;
    expect(token).toBe('jwt');
    expect(sent).toEqual(jasmine.objectContaining({
      amountCents: 4550, cardNumber: CARD, expiryMonth: 9, expiryYear: 2030,
    }));
    expect(sent.orderReference).toMatch(/^TPE-/);
    expect(get('t-ticket').textContent).toContain('A1B2C3');
    expect(get('t-ticket').textContent).toContain('•••• 0010');
    expect(text()).not.toContain('4000 0000');
  });

  it('la touche verte reste inactive à zéro, la touche jaune corrige un chiffre', () => {
    expect(get<HTMLButtonElement>('t-ok').disabled).toBeTrue();
    press('t-1', 't-2', 't-00');
    expect(fixture.componentInstance.cents()).toBe(1200);
    el.querySelector<HTMLButtonElement>('.yellow')!.click();
    expect(fixture.componentInstance.cents()).toBe(120);
  });

  it('le clavier de l’ordinateur pilote le terminal', () => {
    const key = (name: string) => document.dispatchEvent(new KeyboardEvent('keydown', { key: name }));
    ['1', '5', '0', '7', 'Backspace', 'Enter'].forEach(key);
    expect(fixture.componentInstance.cents()).toBe(150);
    expect(fixture.componentInstance.step()).toBe('card');
    key('Escape');
    expect(fixture.componentInstance.step()).toBe('amount');
  });

  it('numéro faux : rien ne part ; carte expirée : c’est la banque qui refuse', () => {
    merchant.payAtTerminal.and.returnValue(of(result({
      status: 'REFUSEE', declineCode: 'CARTE_EXPIREE', authorizationCode: null,
    })));
    pay('4000000000000011');
    expect(merchant.payAtTerminal).not.toHaveBeenCalled();
    expect(get('t-error').textContent).toContain('pas valide');

    type('t-number', CARD);
    type('t-expiry', '0126');
    press('t-insert');
    expect(get('t-verdict').textContent).toContain('Paiement refusé');
    expect(get('t-ticket').textContent).toContain('La carte est expirée');
  });

  it('sans réponse, vérifier reprend la même référence : jamais un deuxième paiement', () => {
    merchant.payAtTerminal.and.returnValue(throwError(() => 'NETWORK'));
    pay();
    const first = merchant.payAtTerminal.calls.mostRecent().args[1];
    expect(text()).toContain('Réponse inconnue');
    expect(el.querySelector<HTMLButtonElement>('.red')!.disabled).toBeTrue();

    merchant.payAtTerminal.and.returnValue(of(result()));
    press('t-ok');
    expect(merchant.payAtTerminal.calls.mostRecent().args[1]).toEqual(first);
    expect(get('t-ticket').textContent).toContain('Accepté');
  });

  it('en attente : relit l’état jusqu’à la décision de la banque', fakeAsync(() => {
    merchant.payAtTerminal.and.returnValue(of(result({ status: 'EN_ATTENTE', authorizationCode: null })));
    payments.status.and.returnValue(of(result({
      status: 'ANNULEE', declineCode: 'BANQUE_INDISPONIBLE', authorizationCode: null,
    })));
    pay();
    expect(text()).toContain('Ne retirez pas la carte');
    tick(environment.pendingPollIntervalMs);
    fixture.detectChanges();
    expect(payments.status).toHaveBeenCalledOnceWith('t1');
    expect(get('t-verdict').textContent).toContain('Paiement annulé');
  }));

  it('encaisse depuis le ticket, puis repart à zéro', () => {
    merchant.payAtTerminal.and.returnValue(of(result()));
    merchant.capture.and.returnValue(of({ status: 'CAPTUREE' } as MerchantTransaction));
    pay();
    press('t-capture');
    expect(merchant.capture).toHaveBeenCalledOnceWith('jwt', 't1');
    expect(get('t-ticket').textContent).toContain('Encaissé');
    expect(get('t-capture')).toBeNull();
    press('t-ok');
    expect(get('t-ticket')).toBeNull();
    expect(get('t-amount').textContent).toContain('0,00');
  });

  it('session expirée : prévient l’espace commerçant', () => {
    let expired = false;
    fixture.componentInstance.expired.subscribe(() => (expired = true));
    merchant.payAtTerminal.and.returnValue(throwError(() => 'UNAUTHORIZED'));
    pay();
    expect(expired).toBeTrue();
  });

  // --- QR code du téléphone ---

  const CODE = { token: 'tok_0123456789abcdef', cryptogram: 'A1B2C3D4E5F6A7B8' };
  const reader = () => fixture.debugElement.query(By.directive(PhoneReader)).componentInstance as PhoneReader;
  const show = (text: string) => {
    reader().receive(text);
    fixture.detectChanges();
  };

  it('le QR code part tout de suite, sans aucune carte, et son ticket donne la carte masquée', () => {
    merchant.payByPhone.and.returnValue(of(result()));
    press('t-4', 't-5', 't-5', 't-0', 't-ok', 't-phone');
    show('https://exemple.ma/menu');
    expect(merchant.payByPhone).not.toHaveBeenCalled();
    expect(get('t-qr-tip').textContent).toContain('n’est pas un paiement');

    show(`CARTATI1:${CODE.token}:${CODE.cryptogram}`);
    expect(merchant.payByPhone.calls.mostRecent().args[1]).toEqual(jasmine.objectContaining({ amountCents: 4550, ...CODE }));
    expect(merchant.payAtTerminal).not.toHaveBeenCalled();
    expect(get('t-ticket').textContent).toContain('Téléphone•••• 0010');

    press('t-ok');
    expect(fixture.componentInstance.phone()).toBeFalse(); // le client suivant repart de la carte
  });

  it('QR déjà utilisé : explique qu’il en faut un nouveau, même sans carte connue', () => {
    merchant.payByPhone.and.returnValue(of(result({
      status: 'REFUSEE', declineCode: 'SUSPICION_FRAUDE', authorizationCode: null, maskedPan: 'TELEPHONE',
    })));
    press('t-1', 't-ok', 't-phone');
    show(`CARTATI1:${CODE.token}:${CODE.cryptogram}`);
    expect(get('t-ticket').textContent).toContain('demandez-en un nouveau');
  });

  it('QR sans réponse : vérifier reprend la même référence', () => {
    merchant.payByPhone.and.returnValue(throwError(() => 'NETWORK'));
    press('t-1', 't-ok', 't-phone');
    show(`CARTATI1:${CODE.token}:${CODE.cryptogram}`);
    const first = merchant.payByPhone.calls.mostRecent().args[1];
    merchant.payByPhone.and.returnValue(of(result()));
    press('t-ok');
    expect(merchant.payByPhone.calls.mostRecent().args[1]).toEqual(first);
  });
});
