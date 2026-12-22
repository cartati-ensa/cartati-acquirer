import { DatePipe } from '@angular/common';
import { Component, DestroyRef, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { RouterLink } from '@angular/router';
import { CartService } from '../../core/cart.service';
import { productById } from '../../core/catalog';
import { formatMad } from '../../core/money';
import { Order, OrderHistory } from '../../core/order-history';
import { PaymentApi } from '../../core/payment-api';
import { loadAttempt } from '../../core/payment-attempt';
import { TransactionStatus } from '../../core/payment.models';
import { Icon } from '../../shared/icon';
import { ProductArt } from '../../shared/product-art';

const LABELS: Record<TransactionStatus, string> = {
  EN_ATTENTE: 'En attente',
  AUTORISEE: 'Paiement accepté',
  CAPTUREE: 'Débitée',
  REMBOURSEE: 'Remboursée',
  ANNULEE: 'Annulée',
  REFUSEE: 'Refusée',
};
const FINAL: TransactionStatus[] = ['REMBOURSEE', 'ANNULEE'];

/** Commandes de ce navigateur ; leur état réel est relu à chaque ouverture (capture, remboursement…). */
@Component({
  selector: 'app-orders',
  imports: [DatePipe, RouterLink, Icon, ProductArt],
  templateUrl: './orders.html',
  styleUrl: './orders.scss',
})
export class Orders {
  protected readonly history = inject(OrderHistory);
  private readonly cart = inject(CartService);
  protected readonly formatMad = formatMad;
  protected readonly labels = LABELS;
  protected readonly resumable = loadAttempt()?.transactionId ?? null;

  constructor() {
    const api = inject(PaymentApi);
    const destroyRef = inject(DestroyRef);
    const open = this.history.orders().filter((o) => !FINAL.includes(o.status));
    for (const order of open.slice(0, 10)) {
      api
        .status(order.transactionId)
        .pipe(takeUntilDestroyed(destroyRef))
        .subscribe({
          next: (res) => {
            if (res.status !== order.status) {
              this.history.updateStatus(order.transactionId, res.status);
            }
          },
          error: () => undefined, // état injoignable : on garde le dernier connu
        });
    }
  }

  protected orderAgain(order: Order): void {
    for (const line of order.lines) {
      const product = productById(line.id);
      if (product) {
        this.cart.setQuantity(product, this.cart.quantityOf(product.id) + line.quantity);
      }
    }
    this.cart.open.set(true);
  }
}
