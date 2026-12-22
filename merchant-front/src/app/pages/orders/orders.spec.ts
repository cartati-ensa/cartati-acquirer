import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { of, throwError } from 'rxjs';
import { CartService } from '../../core/cart.service';
import { ORDERS_KEY } from '../../core/order-history';
import { PaymentApi } from '../../core/payment-api';
import { Orders } from './orders';

const order = (id: string) => ({
  transactionId: id,
  date: '2026-12-22T09:00:00Z',
  amountCents: 9_100,
  card: '**** **** **** 0010',
  status: 'AUTORISEE',
  lines: [{ id: 'P1', name: 'Café moulu 250 g', quantity: 2 }],
});

describe('Orders', () => {
  function create(stored: unknown): HTMLElement {
    localStorage.clear();
    localStorage.setItem(ORDERS_KEY, JSON.stringify(stored));
    const status = (id: string) =>
      id === 'tx-1' ? of({ transactionId: id, status: 'REMBOURSEE' }) : throwError(() => new Error('réseau'));
    TestBed.configureTestingModule({
      imports: [Orders],
      providers: [provideRouter([]), { provide: PaymentApi, useValue: { status } }],
    });
    const fixture = TestBed.createComponent(Orders);
    fixture.detectChanges();
    return fixture.nativeElement;
  }

  it('relit l’état réel et garde le dernier connu si le serveur ne répond pas', () => {
    const el = create([order('tx-1'), order('tx-2')]);
    expect([...el.querySelectorAll('.badge')].map((b) => b.textContent)).toEqual(['Remboursée', 'Paiement accepté']);
  });

  it('commander à nouveau remplit le panier', () => {
    create([order('tx-2')]).querySelector<HTMLButtonElement>('[data-testid="order-again"]')!.click();
    const cart = TestBed.inject(CartService);
    expect(cart.quantityOf('P1')).toBe(2);
    expect(cart.open()).toBeTrue();
  });

  it('ignore des commandes illisibles dans le stockage', () => {
    expect(create([{ transactionId: 'x' }, null, 3]).querySelector('[data-testid="no-orders"]')).not.toBeNull();
  });
});
