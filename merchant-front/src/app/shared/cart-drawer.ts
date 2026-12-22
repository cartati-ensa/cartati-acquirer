import { Component, ElementRef, effect, inject, viewChild } from '@angular/core';
import { Router } from '@angular/router';
import { CartService } from '../core/cart.service';
import { formatMad } from '../core/money';
import { Icon } from './icon';
import { ProductArt } from './product-art';
import { Quantity } from './quantity';

/** Panneau du panier. <dialog> natif : focus gardé à l'intérieur, touche Échap, lecteurs d'écran. */
@Component({
  selector: 'app-cart-drawer',
  imports: [Icon, ProductArt, Quantity],
  template: `
    <dialog #panel aria-labelledby="cart-title" (close)="cart.open.set(false)" (click)="onBackdrop($event)">
      <div class="inner">
        <header>
          <h2 id="cart-title">Votre panier</h2>
          <button type="button" class="close" (click)="cart.open.set(false)" aria-label="Fermer le panier">
            <app-icon name="close" />
          </button>
        </header>
        @if (cart.items().length === 0) {
          <div class="empty">
            <app-icon name="bag" />
            <p>Votre panier est vide.</p>
            <button type="button" class="btn btn-secondary" (click)="go('/')">Voir les produits</button>
          </div>
        } @else {
          <ul>
            @for (line of cart.items(); track line.product.id) {
              <li>
                <app-product-art [productId]="line.product.id" />
                <div class="what">
                  <strong>{{ line.product.name }}</strong>
                  <span class="muted">{{ formatMad(line.product.priceCents) }} l’unité</span>
                  <app-quantity [productId]="line.product.id" [name]="line.product.name" [value]="line.quantity"
                                (change)="cart.setQuantity(line.product, $event)" />
                </div>
                <span class="amount">{{ formatMad(line.product.priceCents * line.quantity) }}</span>
              </li>
            }
          </ul>
          <footer>
            <div class="total">
              <span>Total</span>
              <strong class="amount" data-testid="cart-total">{{ formatMad(cart.totalCents()) }}</strong>
            </div>
            <button type="button" class="btn btn-block" (click)="go('/paiement')" data-testid="checkout">
              <app-icon name="lock" /> Passer au paiement
            </button>
            <button type="button" class="link-button" (click)="cart.clear()">Vider le panier</button>
          </footer>
        }
      </div>
    </dialog>
  `,
  styles: `
    dialog {
      width: min(440px, 100vw); max-width: none; height: 100dvh; max-height: none; margin: 0 0 0 auto; padding: 0; border: 0;
      background: var(--surface); color: var(--ink); transition: translate 220ms ease-out;
    }
    dialog::backdrop { background: rgba(25, 27, 46, 0.55); }
    @starting-style { dialog[open] { translate: 100% 0; } }
    .inner { display: flex; flex-direction: column; height: 100%; }
    header { display: flex; align-items: center; justify-content: space-between; padding: 18px 14px 14px 24px; border-bottom: 1px solid var(--line); }
    .close { display: grid; place-items: center; width: 44px; height: 44px; border: 0; border-radius: 999px; background: none; color: var(--ink); cursor: pointer; }
    .close:hover { background: var(--paper); }
    ul { flex: 1; overflow-y: auto; list-style: none; margin: 0; padding: 0 24px; }
    li { display: grid; grid-template-columns: 76px 1fr auto; gap: 14px; padding: 18px 0; border-bottom: 1px solid var(--line); }
    li:last-child { border-bottom: 0; }
    app-product-art { border-radius: var(--radius-sm); overflow: hidden; align-self: start; }
    .what { display: grid; gap: 2px; justify-items: start; }
    .what .muted { font-size: 0.88rem; }
    app-quantity { margin-top: 8px; }
    footer { display: grid; gap: 14px; justify-items: center; padding: 18px 24px calc(20px + env(safe-area-inset-bottom)); border-top: 1px solid var(--line); }
    .total { display: flex; justify-content: space-between; align-items: baseline; width: 100%; }
    .total strong { font-size: 1.6rem; }
    .empty { flex: 1; display: grid; place-content: center; justify-items: center; gap: 14px; color: var(--ink-soft); }
    .empty app-icon { font-size: 2.6rem; color: var(--majorelle); }
  `,
})
export class CartDrawer {
  protected readonly cart = inject(CartService);
  protected readonly formatMad = formatMad;
  private readonly router = inject(Router);
  private readonly panel = viewChild.required<ElementRef<HTMLDialogElement>>('panel');

  constructor() {
    effect(() => {
      const dialog = this.panel().nativeElement;
      if (this.cart.open() && !dialog.open) {
        dialog.showModal();
      } else if (!this.cart.open() && dialog.open) {
        dialog.close();
      }
    });
  }

  protected onBackdrop(event: MouseEvent): void {
    // Le contenu couvre toute la boîte : un clic reçu par <dialog> lui-même vient du fond grisé
    if (event.target === this.panel().nativeElement) {
      this.cart.open.set(false);
    }
  }

  protected go(url: string): void {
    this.cart.open.set(false);
    this.router.navigateByUrl(url);
  }
}
