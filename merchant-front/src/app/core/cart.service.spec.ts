import { TestBed } from '@angular/core/testing';
import { CART_KEY, CATALOG, CartService, MAX_QUANTITY } from './cart.service';

describe('CartService', () => {
  beforeEach(() => localStorage.clear());

  /** Nouvelle instance, comme après une actualisation de la page. */
  function reload(): CartService {
    TestBed.resetTestingModule();
    return TestBed.inject(CartService);
  }

  it('garde le panier après une actualisation', () => {
    const cart = reload();
    cart.add(CATALOG[0]);
    cart.add(CATALOG[0]);
    cart.add(CATALOG[2]);
    const restored = reload();
    expect(restored.count()).toBe(3);
    expect(restored.totalCents()).toBe(cart.totalCents());
    restored.clear();
    expect(reload().count()).toBe(0);
  });

  it('relit toujours le prix dans le catalogue, jamais dans le stockage', () => {
    localStorage.setItem(CART_KEY, JSON.stringify([{ id: 'P1', quantity: 1, priceCents: 1 }]));
    expect(reload().totalCents()).toBe(CATALOG[0].priceCents);
  });

  it('ignore un contenu abîmé ou invalide', () => {
    const invalid = '[null,{"id":"X","quantity":1},{"id":"P1","quantity":-2},{"id":"P1","quantity":1.5},{"id":"P1","quantity":"3"}]';
    for (const value of ['{', 'null', '{"id":"P1"}', invalid]) {
      localStorage.setItem(CART_KEY, value);
      expect(reload().count()).withContext(value).toBe(0);
    }
    localStorage.setItem(CART_KEY, '[{"id":"P1","quantity":999},{"id":"P1","quantity":2}]');
    expect(reload().count()).toBe(MAX_QUANTITY);
  });

  it('suit le panier modifié dans un autre onglet', () => {
    const cart = reload();
    localStorage.setItem(CART_KEY, '[{"id":"P2","quantity":4}]');
    window.dispatchEvent(new StorageEvent('storage', { key: CART_KEY }));
    expect(cart.quantityOf('P2')).toBe(4);
  });

  it('après paiement, retire seulement ce qui a été payé', () => {
    const cart = reload();
    cart.add(CATALOG[0]);
    const purchased = cart.items();
    cart.add(CATALOG[0]);
    cart.add(CATALOG[1]);
    cart.removePurchased(purchased);
    expect(cart.quantityOf('P1')).toBe(1);
    expect(cart.quantityOf('P2')).toBe(1);
  });
});
