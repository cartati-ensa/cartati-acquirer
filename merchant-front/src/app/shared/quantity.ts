import { Component, input, output } from '@angular/core';
import { MAX_QUANTITY } from '../core/cart.service';
import { Icon } from './icon';

/** Sélecteur « − 2 + ». À 1, le bouton de gauche retire l'article. */
@Component({
  selector: 'app-quantity',
  imports: [Icon],
  host: { role: 'group', '[attr.aria-label]': "'Quantité de ' + name()" },
  template: `
    <button type="button" (click)="change.emit(value() - 1)" [attr.data-testid]="'less-' + productId()"
            [attr.aria-label]="value() === 1 ? 'Retirer ' + name() + ' du panier' : 'Un de moins'">
      <app-icon [name]="value() === 1 ? 'trash' : 'minus'" />
    </button>
    <output aria-live="polite">{{ value() }}</output>
    <button type="button" (click)="change.emit(value() + 1)" [disabled]="value() >= max" aria-label="Un de plus"
            [attr.data-testid]="'add-' + productId()">
      <app-icon name="plus" />
    </button>
  `,
  styles: `
    :host { display: inline-flex; align-items: center; border-radius: 999px; background: var(--majorelle-tint); color: var(--majorelle-dark); }
    button { display: grid; place-items: center; width: 40px; height: 44px; border: 0; border-radius: 999px; background: none; color: inherit; font-size: 0.95rem; cursor: pointer; }
    button:hover:not(:disabled) { background: var(--majorelle); color: #fff; }
    button:disabled { opacity: 0.35; cursor: not-allowed; }
    output { min-width: 1.6em; text-align: center; font: 650 1.05rem var(--font-display); font-variant-numeric: tabular-nums; color: var(--ink); }
  `,
})
export class Quantity {
  readonly productId = input.required<string>();
  readonly name = input.required<string>();
  readonly value = input.required<number>();
  readonly change = output<number>();
  protected readonly max = MAX_QUANTITY;
}
