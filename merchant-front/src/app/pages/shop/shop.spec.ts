import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { CartService } from '../../core/cart.service';
import { Shop } from './shop';

describe('Shop', () => {
  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({ imports: [Shop], providers: [provideRouter([])] });
  });

  function create() {
    const fixture = TestBed.createComponent(Shop);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const click = (id: string) => {
      el.querySelector<HTMLButtonElement>(`[data-testid="${id}"]`)!.click();
      fixture.detectChanges();
    };
    return { fixture, el, click };
  }

  it('ajoute au panier, ajuste la quantité et calcule le total en centimes', () => {
    const { el, click } = create();
    const cart = TestBed.inject(CartService);
    click('add-P1');
    click('add-P1');
    click('add-P2');
    expect(cart.totalCents()).toBe(2 * 4_550 + 12_000);
    click('less-P2');
    expect(cart.quantityOf('P2')).toBe(0);
    expect(el.querySelector('[data-testid="less-P2"]')).toBeNull();
  });

  it('recherche sans accents, combinée à la catégorie', () => {
    const { fixture, el, click } = create();
    const input = el.querySelector<HTMLInputElement>('[data-testid="search"]')!;
    input.value = 'THEIERE';
    input.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    expect([...el.querySelectorAll('article h2')].map((h) => h.textContent)).toEqual(['Théière en métal argenté']);
    click('cat-epicerie');
    expect(el.querySelector('[data-testid="no-result"]')).not.toBeNull();
  });
});
