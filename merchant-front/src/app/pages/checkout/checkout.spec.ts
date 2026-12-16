import { ComponentFixture, TestBed, fakeAsync, tick } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CATALOG, CartService } from '../../core/cart.service';
import { MockPaymentApi } from '../../core/mock-payment-api';
import { PaymentApi } from '../../core/payment-api';
import { Checkout } from './checkout';
import { AuthApi } from '../../core/auth/auth-api';
import { MockAuthApi } from '../../core/auth/mock-auth-api';

describe('Checkout', () => {
  let fixture: ComponentFixture<Checkout>;
  let el: HTMLElement;

  beforeEach(() => {
    TestBed.configureTestingModule({
      imports: [Checkout],
      providers: [provideRouter([]), { provide: AuthApi, useValue: new MockAuthApi(0) }, { provide: PaymentApi, useValue: new MockPaymentApi(0) }],
    });
    TestBed.inject(CartService).add(CATALOG[0]);
    fixture = TestBed.createComponent(Checkout);
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  function fill(pan: string, cvv = '123') {
    const set = (id: string, v: string) => {
      const input = el.querySelector<HTMLInputElement>(`[data-testid="${id}"]`)!;
      input.value = v;
      input.dispatchEvent(new Event('input'));
    };
    set('pan', pan);
    set('expiry', '12/30');
    set('cvv', cvv);
    fixture.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-testid="pay"]')!.click();
  }

  it('affiche « Paiement accepté » et vide le panier', fakeAsync(() => {
    fill('4000000000000010');
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="result-ok"]')).not.toBeNull();
    expect(TestBed.inject(CartService).totalCents()).toBe(0);
    expect(el.textContent).not.toContain('4000000000000010');
  }));

  it('affiche le motif de refus et permet de réessayer', fakeAsync(() => {
    fill('4000000000000036');
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="result-ko"]')?.textContent).toContain('Solde insuffisant');
    expect(TestBed.inject(CartService).totalCents()).toBeGreaterThan(0);
  }));

  it('demande l’OTP puis accepte avec le bon code', fakeAsync(() => {
    fill('4000000000000028');
    tick();
    fixture.detectChanges();
    const otp = el.querySelector<HTMLInputElement>('[data-testid="otp"]')!;
    otp.value = '123456';
    otp.dispatchEvent(new Event('input'));
    el.querySelector<HTMLButtonElement>('[data-testid="send-otp"]')!.click();
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="result-ok"]')).not.toBeNull();
  }));

  it('ne soumet pas une carte invalide (Luhn)', fakeAsync(() => {
    fill('4000000000000011');
    tick();
    fixture.detectChanges();
    expect(el.textContent).toContain('Numéro de carte invalide');
    expect(el.querySelector('[data-testid="processing"]')).toBeNull();
  }));

  it('banque lente : affiche « en attente » puis « annulé » sans jamais accepter', fakeAsync(() => {
    fill('4000000000000051');
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="result-pending"]')).not.toBeNull();
    tick(2_000 * 5);
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="result-ko"]')?.textContent).toContain('annulé');
  }));
});
