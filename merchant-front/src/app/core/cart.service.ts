import { Injectable, computed, signal } from '@angular/core';
import { sumCents } from './money';

export interface Product {
  id: string;
  name: string;
  description: string;
  priceCents: number;
}

export interface CartLine {
  product: Product;
  quantity: number;
}

export const CATALOG: ReadonlyArray<Product> = [
  { id: 'P1', name: 'Café moulu 250 g', description: 'Arabica, torréfaction artisanale', priceCents: 4_550 },
  { id: 'P2', name: 'Huile d’argan 100 ml', description: 'Pressée à froid, Souss', priceCents: 12_000 },
  { id: 'P3', name: 'Tajine en terre cuite', description: 'Fait main, 28 cm', priceCents: 25_990 },
  { id: 'P4', name: 'Casque audio', description: 'Bluetooth, réduction de bruit', priceCents: 89_900 },
];

@Injectable({ providedIn: 'root' })
export class CartService {
  private readonly lines = signal<CartLine[]>([]);

  readonly items = this.lines.asReadonly();
  readonly count = computed(() => this.lines().reduce((n, l) => n + l.quantity, 0));
  readonly totalCents = computed(() =>
    sumCents(this.lines().map((l) => l.product.priceCents * l.quantity)),
  );

  add(product: Product): void {
    this.lines.update((lines) => {
      const existing = lines.find((l) => l.product.id === product.id);
      return existing
        ? lines.map((l) => (l === existing ? { ...l, quantity: l.quantity + 1 } : l))
        : [...lines, { product, quantity: 1 }];
    });
  }

  remove(productId: string): void {
    this.lines.update((lines) =>
      lines
        .map((l) => (l.product.id === productId ? { ...l, quantity: l.quantity - 1 } : l))
        .filter((l) => l.quantity > 0),
    );
  }

  clear(): void {
    this.lines.set([]);
  }
}
