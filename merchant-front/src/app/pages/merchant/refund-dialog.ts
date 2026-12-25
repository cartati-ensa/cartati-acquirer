import { Component, ElementRef, computed, effect, input, linkedSignal, output, signal, viewChild } from '@angular/core';
import { MerchantTransaction } from '../../core/merchant-space.models';
import { formatMad, parseMad } from '../../core/money';
import { CheckDialog, Cheque } from '../../shared/cheque';

/**
 * CFL-58 : rembourser en deux temps. On tape le montant, puis on le relit en lettres avant qu'il parte : un montant
 * faux mais possible (160 au lieu de 150) n'est refusé par personne d'autre.
 */
@Component({
  selector: 'app-refund-dialog',
  imports: [CheckDialog, Cheque],
  templateUrl: './refund-dialog.html',
  styleUrl: './refund-dialog.scss',
})
export class RefundDialog {
  readonly transaction = input.required<MerchantTransaction>();
  /** Déjà envoyé, réponse perdue : le montant ne peut plus changer, on renvoie exactement le même. */
  readonly sentCents = input<number | null>(null);
  readonly busy = input(false);
  readonly error = input('');
  readonly send = output<number>();
  readonly closed = output<void>();

  private readonly field = viewChild<ElementRef<HTMLInputElement>>('amount');
  private readonly keep = viewChild<ElementRef<HTMLButtonElement>>('keep');
  protected readonly formatMad = formatMad;

  protected readonly captured = computed(() => this.transaction().capturedAmountCents ?? 0);
  protected readonly before = computed(() => this.transaction().refundedAmountCents ?? 0);
  protected readonly left = computed(() => this.captured() - this.before());
  protected readonly typed = signal('');
  protected readonly invalid = signal('');
  /** Montant à relire ; null pendant la saisie. */
  protected readonly checking = linkedSignal<number | null>(() => this.sentCents());
  /** Pour la barre : elle suit la frappe. */
  protected readonly cents = computed(() => this.checking() ?? Math.min(parseMad(this.typed()) ?? 0, this.left()));

  constructor() {
    effect(() => this.field()?.nativeElement.focus());
    // Le focus va sur « Corriger » : appuyer deux fois sur Entrée n'envoie jamais l'argent
    effect(() => this.keep()?.nativeElement.focus());
  }

  protected type(value: string): void {
    this.typed.set(value);
    this.invalid.set('');
  }

  protected all(): void {
    this.type((this.left() / 100).toFixed(2).replace('.', ','));
  }

  protected check(event: Event): void {
    event.preventDefault();
    const cents = parseMad(this.typed());
    if (!cents || cents > this.left()) {
      this.invalid.set(`Montant invalide : entre 0,01 et ${formatMad(this.left())}.`);
      return;
    }
    this.checking.set(cents);
  }

  protected percent(cents: number): number {
    return this.captured() ? (100 * cents) / this.captured() : 0;
  }

  protected card(): string {
    const pan = this.transaction().maskedPan;
    return /\d{4}$/.test(pan) ? `la carte •••• ${pan.slice(-4)}` : 'la carte du client';
  }
}
