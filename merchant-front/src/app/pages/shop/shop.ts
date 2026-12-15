import { Component, inject } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CATALOG, CartService, Product } from '../../core/cart.service';
import { formatMad } from '../../core/money';

@Component({
  selector: 'app-shop',
  imports: [RouterLink],
  templateUrl: './shop.html',
  styleUrl: './shop.scss',
})
export class Shop {
  protected readonly cart = inject(CartService);
  protected readonly products = CATALOG;
  protected readonly formatMad = formatMad;

  protected add(product: Product): void {
    this.cart.add(product);
  }
}
