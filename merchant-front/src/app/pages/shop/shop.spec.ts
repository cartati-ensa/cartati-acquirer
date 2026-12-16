import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CartService } from '../../core/cart.service';
import { Shop } from './shop';

describe('Shop', () => {
  it('ajoute au panier et calcule le total en centimes', () => {
    TestBed.configureTestingModule({ imports: [Shop], providers: [provideRouter([])] });
    const fixture = TestBed.createComponent(Shop);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    el.querySelector<HTMLButtonElement>('[data-testid="add-P1"]')!.click();
    el.querySelector<HTMLButtonElement>('[data-testid="add-P1"]')!.click();
    el.querySelector<HTMLButtonElement>('[data-testid="add-P2"]')!.click();
    fixture.detectChanges();
    expect(TestBed.inject(CartService).totalCents()).toBe(2 * 4_550 + 12_000);
    expect(el.querySelector('[data-testid="cart-total"]')?.textContent).toContain('211,00');
  });
});
