import { Component, computed, inject } from '@angular/core';
import { RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { environment } from '../environments/environment';
import { CartService } from './core/cart.service';
import { CartDrawer } from './shared/cart-drawer';
import { Icon } from './shared/icon';

@Component({
  selector: 'app-root',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, CartDrawer, Icon],
  templateUrl: './app.html',
  styleUrl: './app.scss',
})
export class App {
  protected readonly cart = inject(CartService);
  protected readonly merchantName = environment.merchantName;
  protected readonly useMock = environment.useMock;
  protected readonly bankUrl = environment.bankUrl;
  protected readonly cartLabel = computed(() => {
    const n = this.cart.count();
    return n === 0 ? 'Panier vide' : `Panier, ${n} article${n > 1 ? 's' : ''}`;
  });
}
