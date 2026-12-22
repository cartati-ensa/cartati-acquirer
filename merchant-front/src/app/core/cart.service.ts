import { Injectable, computed, signal } from '@angular/core';
import { Product, productById } from './catalog';
import { sumCents } from './money';
import { local, readJson, writeJson } from './storage';

export { CATALOG, type Product } from './catalog';

export interface CartLine {
  product: Product;
  quantity: number;
}

export const CART_KEY = 'souk.panier.v1';
export const MAX_QUANTITY = 10;

/**
 * Panier conservé dans le navigateur. Seuls l'identifiant et la quantité sont enregistrés : nom et prix
 * sont toujours relus dans le catalogue, un prix modifié à la main dans le stockage n'a donc aucun effet.
 */
@Injectable({ providedIn: 'root' })
export class CartService {
  private readonly lines = signal<CartLine[]>(restore());

  readonly items = this.lines.asReadonly();
  readonly count = computed(() => this.lines().reduce((n, l) => n + l.quantity, 0));
  readonly totalCents = computed(() =>
    sumCents(this.lines().map((l) => l.product.priceCents * l.quantity)),
  );
  /** Panneau latéral du panier. */
  readonly open = signal(false);

  constructor() {
    // Boutique ouverte dans deux onglets : le panier reste le même dans les deux
    window.addEventListener('storage', (event) => {
      if (event.key === CART_KEY || event.key === null) {
        this.lines.set(restore());
      }
    });
  }

  quantityOf(productId: string): number {
    return this.lines().find((l) => l.product.id === productId)?.quantity ?? 0;
  }

  add(product: Product): void {
    this.setQuantity(product, this.quantityOf(product.id) + 1);
  }

  /** Retire un exemplaire. */
  remove(productId: string): void {
    this.subtract(productId, 1);
  }

  setQuantity(product: Product, quantity: number): void {
    const wanted = Math.min(MAX_QUANTITY, Math.max(0, Math.trunc(quantity)));
    const known = this.quantityOf(product.id) > 0;
    this.save(
      known
        ? this.lines()
            .map((l) => (l.product.id === product.id ? { ...l, quantity: wanted } : l))
            .filter((l) => l.quantity > 0)
        : wanted > 0
          ? [...this.lines(), { product, quantity: wanted }]
          : this.lines(),
    );
  }

  /** Après un paiement accepté : retire ce qui vient d'être payé, garde ce qui a été ajouté depuis. */
  removePurchased(purchased: ReadonlyArray<CartLine>): void {
    purchased.forEach((l) => this.subtract(l.product.id, l.quantity));
  }

  clear(): void {
    this.save([]);
  }

  private subtract(productId: string, quantity: number): void {
    const line = this.lines().find((l) => l.product.id === productId);
    if (line) {
      this.setQuantity(line.product, line.quantity - quantity);
    }
  }

  private save(lines: CartLine[]): void {
    this.lines.set(lines);
    writeJson(local, CART_KEY, lines.length ? toStored(lines) : null);
  }
}

export interface StoredLine {
  id: string;
  quantity: number;
}

export function toStored(lines: ReadonlyArray<CartLine>): StoredLine[] {
  return lines.map((l) => ({ id: l.product.id, quantity: l.quantity }));
}

/** Relit des lignes enregistrées en ignorant tout ce qui n'est pas valide. */
export function fromStored(value: unknown): CartLine[] {
  if (!Array.isArray(value)) {
    return [];
  }
  const seen = new Set<string>();
  return value.flatMap((raw: Partial<StoredLine> | null) => {
    const product = typeof raw?.id === 'string' ? productById(raw.id) : undefined;
    const quantity = raw?.quantity;
    if (!product || seen.has(product.id) || !Number.isInteger(quantity) || quantity! < 1) {
      return [];
    }
    seen.add(product.id);
    return [{ product, quantity: Math.min(MAX_QUANTITY, quantity!) }];
  });
}

function restore(): CartLine[] {
  return fromStored(readJson(local, CART_KEY));
}
