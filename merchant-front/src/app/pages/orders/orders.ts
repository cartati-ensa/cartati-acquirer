import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { AuthApi } from '../../core/auth/auth-api';
import { AuthError, Order } from '../../core/auth/auth.models';
import { declineMessage } from '../../core/decline-messages';
import { formatMad } from '../../core/money';
import { TransactionStatus } from '../../core/payment.models';

const STATUS_LABELS: Record<TransactionStatus, string> = {
  EN_ATTENTE: 'En attente',
  AUTORISEE: 'Payée',
  REFUSEE: 'Refusée',
  ANNULEE: 'Annulée',
  CAPTUREE: 'Payée',
  REMBOURSEE: 'Remboursée',
};

@Component({
  selector: 'app-orders',
  imports: [DatePipe, RouterLink],
  templateUrl: './orders.html',
  styleUrl: './orders.scss',
})
export class Orders {
  private readonly api = inject(AuthApi);
  protected readonly formatMad = formatMad;
  protected readonly declineMessage = declineMessage;
  protected readonly statusLabel = (s: TransactionStatus) => STATUS_LABELS[s];

  protected readonly orders = signal<Order[] | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.api.orders().subscribe({
      next: (list) => this.orders.set(list),
      error: (err: unknown) =>
        this.error.set(err instanceof AuthError ? err.message : 'Impossible de charger vos commandes. Réessayez.'),
    });
  }

  protected shortRef(ref: string): string {
    return ref.replace(/^CMD-/, '').slice(0, 8).toUpperCase();
  }
}
