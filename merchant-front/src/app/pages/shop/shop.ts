import { Component, computed, inject, signal } from '@angular/core';
import { CartService } from '../../core/cart.service';
import { CATEGORIES, Category, searchProducts } from '../../core/catalog';
import { formatMad } from '../../core/money';
import { Icon } from '../../shared/icon';
import { ProductArt } from '../../shared/product-art';
import { Quantity } from '../../shared/quantity';

@Component({
  selector: 'app-shop',
  imports: [Icon, ProductArt, Quantity],
  templateUrl: './shop.html',
  styleUrl: './shop.scss',
})
export class Shop {
  protected readonly cart = inject(CartService);
  protected readonly categories = CATEGORIES;
  protected readonly formatMad = formatMad;
  protected readonly query = signal('');
  protected readonly category = signal<Category | null>(null);
  protected readonly products = computed(() => searchProducts(this.query(), this.category()));

  protected onSearch(event: Event): void {
    this.query.set((event.target as HTMLInputElement).value);
  }

  protected reset(): void {
    this.query.set('');
    this.category.set(null);
  }
}
