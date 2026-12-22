import { Injectable, signal } from '@angular/core';
import { CartLine } from './cart.service';
import { PaymentResult, TransactionStatus } from './payment.models';
import { local, readJson, writeJson } from './storage';

export const ORDERS_KEY = 'souk.commandes.v1';
const MAX_ORDERS = 20;
const STATUSES: TransactionStatus[] = ['EN_ATTENTE', 'AUTORISEE', 'REFUSEE', 'ANNULEE', 'CAPTUREE', 'REMBOURSEE'];

export interface Order {
  transactionId: string;
  date: string; // ISO 8601 UTC
  amountCents: number;
  card: string; // 4 derniers chiffres
  status: TransactionStatus;
  lines: { id: string; name: string; quantity: number }[];
}

/** Commandes passées depuis ce navigateur (la boutique n'a pas de compte client). */
@Injectable({ providedIn: 'root' })
export class OrderHistory {
  private readonly list = signal<Order[]>(restore());
  readonly orders = this.list.asReadonly();

  /** Enregistre un paiement accepté ou en attente ; un paiement refusé ou jamais abouti n'est pas une commande. */
  record(result: PaymentResult, lines: ReadonlyArray<CartLine>, card: string): void {
    const known = this.list().find((o) => o.transactionId === result.transactionId);
    if (known) {
      this.updateStatus(result.transactionId, result.status);
      return;
    }
    if (result.status === 'REFUSEE' || result.status === 'ANNULEE') {
      return;
    }
    this.save([
      {
        transactionId: result.transactionId,
        date: new Date().toISOString(),
        amountCents: result.amountCents,
        card,
        status: result.status,
        lines: lines.map((l) => ({ id: l.product.id, name: l.product.name, quantity: l.quantity })),
      },
      ...this.list(),
    ]);
  }

  /** Un paiement qui passe de « en attente » à refusé ou annulé n'a jamais été une commande : retiré. */
  updateStatus(transactionId: string, status: TransactionStatus): void {
    this.save(
      this.list()
        .filter((o) => !(o.transactionId === transactionId && o.status === 'EN_ATTENTE' && (status === 'REFUSEE' || status === 'ANNULEE')))
        .map((o) => (o.transactionId === transactionId ? { ...o, status } : o)),
    );
  }

  clear(): void {
    this.save([]);
  }

  private save(orders: Order[]): void {
    const kept = orders.slice(0, MAX_ORDERS);
    this.list.set(kept);
    writeJson(local, ORDERS_KEY, kept.length ? kept : null);
  }
}

function restore(): Order[] {
  const raw = readJson(local, ORDERS_KEY);
  return Array.isArray(raw) ? raw.filter(isOrder).slice(0, MAX_ORDERS) : [];
}

function isOrder(value: unknown): value is Order {
  const o = value as Order | null;
  return (
    !!o &&
    typeof o.transactionId === 'string' &&
    typeof o.card === 'string' &&
    !Number.isNaN(Date.parse(o.date)) &&
    Number.isInteger(o.amountCents) &&
    STATUSES.includes(o.status) &&
    Array.isArray(o.lines) &&
    o.lines.every((l) => typeof l?.name === 'string' && Number.isInteger(l.quantity))
  );
}
