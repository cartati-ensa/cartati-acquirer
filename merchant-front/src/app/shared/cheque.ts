import { Component, DestroyRef, ElementRef, afterNextRender, computed, inject, input, output, viewChild } from '@angular/core';
import { formatMad } from '../core/money';
import { inWords } from '../core/words';

/** Fenêtre de vérification : bloque la page, se ferme avec Échap, jamais en cliquant à côté par accident. */
@Component({
  selector: 'app-check-dialog',
  template: `
    <dialog #dialog [attr.aria-label]="label()" (cancel)="escape($event)">
      <div class="band" aria-hidden="true"></div>
      <div class="body"><ng-content /></div>
    </dialog>
  `,
  styles: `
    dialog {
      width: min(600px, calc(100vw - 24px)); max-height: calc(100dvh - 24px); padding: 0; border: 0; border-radius: 6px;
      background: var(--surface); color: var(--ink); overflow: auto; box-shadow: 0 40px 80px -20px rgba(25, 27, 46, 0.6);
      animation: slide 0.32s cubic-bezier(0.2, 0.8, 0.2, 1);
    }
    dialog::backdrop { background: rgba(25, 27, 46, 0.72); }
    .band {
      height: 28px;
      background: var(--ink) url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='28' height='28' viewBox='0 0 28 28'%3E%3Cg fill='%233a3fd0'%3E%3Crect x='6' y='6' width='16' height='16'/%3E%3Crect x='6' y='6' width='16' height='16' transform='rotate(45 14 14)'/%3E%3C/g%3E%3Ccircle cx='14' cy='14' r='3.4' fill='%23f2b233'/%3E%3C/svg%3E") center / 28px 28px;
    }
    .body { padding: 26px 30px 28px; }
    @keyframes slide { from { transform: translateY(36px); opacity: 0; } }
    @media (max-width: 480px) { .body { padding: 20px 18px; } }
  `,
})
export class CheckDialog {
  private readonly dialog = viewChild.required<ElementRef<HTMLDialogElement>>('dialog');
  readonly label = input.required<string>();
  /** Demande partie : fermer ferait croire qu'elle est annulée. */
  readonly locked = input(false);
  readonly closed = output<void>();

  constructor() {
    afterNextRender(() => this.dialog().nativeElement.showModal());
    // close() rend le focus au bouton qui a ouvert la fenêtre
    inject(DestroyRef).onDestroy(() => this.dialog().nativeElement.close());
  }

  protected escape(event: Event): void {
    event.preventDefault();
    if (!this.locked()) {
      this.closed.emit();
    }
  }
}

/** La somme en chiffres et en lettres, comme sur un chèque : c'est en lisant les lettres qu'on voit l'erreur. */
@Component({
  selector: 'app-cheque',
  template: `
    <div class="cheque" [class.barred]="barred()">
      <strong class="figures" data-testid="cheque-sum">{{ figures() }}</strong>
      <p class="words"><span>{{ intro() }}</span> <b data-testid="cheque-words">{{ words() }}</b></p>
      <div class="lines"><ng-content /></div>
    </div>
  `,
  styles: `
    .cheque {
      position: relative; display: grid; gap: 16px; margin-top: 18px; padding: 20px 22px; border-radius: 4px; overflow: hidden;
      background-color: var(--majorelle-tint);
      background-image: repeating-radial-gradient(ellipse at 110% 120%, transparent 0 9px, rgba(58, 63, 208, 0.09) 9px 10px),
        repeating-radial-gradient(ellipse at -10% -20%, transparent 0 9px, rgba(58, 63, 208, 0.07) 9px 10px);
    }
    .figures {
      justify-self: end; padding: 6px 14px; border: 2px solid var(--majorelle); background: var(--surface);
      font: 650 clamp(1.7rem, 7vw, 2.3rem)/1.15 var(--font-display); font-variant-numeric: tabular-nums; white-space: nowrap;
    }
    .words { line-height: 1.9; color: var(--ink-soft); }
    .words b { margin-left: 5px; }
    .words b {
      font: 650 1.3rem/1.9 var(--font-display); color: var(--ink);
      text-decoration: underline 1.5px dotted var(--majorelle); text-underline-offset: 7px;
    }
    .lines { display: grid; gap: 2px; font-size: 0.95rem; }
    /* Chèque barré : deux traits en travers du coin */
    .barred::before {
      content: ''; position: absolute; left: -30px; top: 34px; width: 170px; height: 12px; transform: rotate(-38deg);
      border: solid var(--danger); border-width: 2.5px 0;
    }
    @media (max-width: 480px) { .cheque { padding: 16px; } }
  `,
})
export class Cheque {
  readonly cents = input.required<number>();
  readonly intro = input('La somme de');
  readonly barred = input(false);
  protected readonly figures = computed(() => formatMad(this.cents()));
  protected readonly words = computed(() => inWords(this.cents()));
}
