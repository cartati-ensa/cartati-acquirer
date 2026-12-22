import { HttpErrorResponse } from '@angular/common/http';
import { Component, DestroyRef, computed, effect, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable, Subscription, takeWhile, timer, switchMap, last, catchError, of } from 'rxjs';
import { environment } from '../../../environments/environment';
import { detectNetwork, formatCardNumber, formatExpiry, isLuhnValid, maskForDisplay, parseExpiry, digitsOnly } from '../../core/card';
import { CartLine, CartService } from '../../core/cart.service';
import { declineMessage } from '../../core/decline-messages';
import { TEST_CARDS } from '../../core/mock-payment-api';
import { formatMad, sumCents } from '../../core/money';
import { OrderHistory } from '../../core/order-history';
import { PaymentAttempt, loadAttempt, saveAttempt } from '../../core/payment-attempt';
import { PaymentApi } from '../../core/payment-api';
import { PaymentRequest, PaymentResult } from '../../core/payment.models';
import { Icon } from '../../shared/icon';
import { ProductArt } from '../../shared/product-art';

type Step = 'form' | 'processing' | 'otp' | 'result';

function luhnValidator(control: AbstractControl): ValidationErrors | null {
  return control.value && !isLuhnValid(control.value) ? { luhn: true } : null;
}

function expiryValidator(control: AbstractControl): ValidationErrors | null {
  return control.value && !parseExpiry(control.value) ? { expiry: true } : null;
}

@Component({
  selector: 'app-checkout',
  imports: [ReactiveFormsModule, RouterLink, Icon, ProductArt],
  templateUrl: './checkout.html',
  styleUrl: './checkout.scss',
})
export class Checkout {
  private readonly api = inject(PaymentApi);
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  private readonly history = inject(OrderHistory);
  protected readonly cart = inject(CartService);

  protected readonly formatMad = formatMad;
  protected readonly declineMessage = declineMessage;
  protected readonly useMock = environment.useMock;
  protected readonly testCards = TEST_CARDS;
  protected readonly bankUrl = environment.bankUrl;

  protected readonly step = signal<Step>('form');
  protected readonly result = signal<PaymentResult | null>(null);
  protected readonly otpError = signal<string | null>(null);
  protected readonly technicalError = signal<string | null>(null);
  protected readonly displayCard = signal<string>('');
  /** 409 : la commande en cours a déjà un paiement avec une autre carte. */
  protected readonly conflict = signal(false);
  protected readonly copied = signal(false);

  /** Paiement parti vers la banque et pas encore décidé ; survit à une actualisation de la page. */
  protected readonly attempt = signal<PaymentAttempt | null>(loadAttempt());
  /** Articles du dernier paiement accepté, pour le reçu (ils ne sont plus dans le panier). */
  protected readonly paidLines = signal<CartLine[]>([]);
  /** Une commande partie vers la banque ne change plus, même si le panier est modifié entre-temps. */
  protected readonly lines = computed(() => this.attempt()?.lines ?? this.cart.items());
  protected readonly amountCents = computed(() =>
    sumCents(this.lines().map((l) => l.product.priceCents * l.quantity)),
  );
  protected readonly paid = computed(() => isPaid(this.result()));
  protected readonly stage = computed(() => (this.step() === 'result' ? (this.paid() ? 3 : 2) : 1));

  /** Compte à rebours de l'OTP ; indicatif, seule la banque décide de l'expiration. */
  private readonly now = signal(Date.now());
  protected readonly otpRemaining = computed(() => {
    const expiry = Date.parse(this.result()?.otpExpiresAt ?? '');
    return Number.isNaN(expiry) ? null : Math.max(0, Math.ceil((expiry - this.now()) / 1000));
  });

  /** Une commande = une référence, conservée pour un nouvel essai (idempotence côté merchant-service). */
  private orderReference = this.attempt()?.orderReference ?? newOrderReference();
  private polling?: Subscription;

  protected readonly form = this.fb.nonNullable.group({
    cardNumber: ['', [Validators.required, luhnValidator]],
    expiry: ['', [Validators.required, expiryValidator]],
    cvv: ['', [Validators.required, Validators.pattern(/^\d{3}$/)]],
  });

  protected readonly otpForm = this.fb.nonNullable.group({
    otp: ['', [Validators.required, Validators.pattern(/^\d{6}$/)]],
  });

  /** Aperçu de la carte pendant la saisie (le CVV n'y figure jamais). */
  private readonly cardValue = toSignal(this.form.controls.cardNumber.valueChanges, { initialValue: '' });
  private readonly expiryValue = toSignal(this.form.controls.expiry.valueChanges, { initialValue: '' });
  protected readonly previewNumber = computed(() => {
    const digits = digitsOnly(this.cardValue() ?? '').padEnd(16, '•');
    return digits.replace(/(.{4})/g, '$1 ').trim();
  });
  protected readonly previewExpiry = computed(() => this.expiryValue() || 'MM/AA');
  protected readonly previewNetwork = computed(() => detectNetwork(this.cardValue() ?? ''));

  constructor() {
    this.destroyRef.onDestroy(() => this.polling?.unsubscribe());
    effect((onCleanup) => {
      if (this.step() !== 'otp' || !this.result()?.otpExpiresAt) {
        return;
      }
      this.now.set(Date.now());
      const id = setInterval(() => this.now.set(Date.now()), 1_000);
      onCleanup(() => clearInterval(id));
    });
    this.resume();
  }

  /** Page actualisée ou rouverte pendant un paiement : on demande son état, on ne le relance jamais. */
  private resume(): void {
    const attempt = this.attempt();
    if (!attempt) {
      return;
    }
    this.displayCard.set(attempt.card);
    if (!attempt.transactionId) {
      this.technicalError.set(
        'Un paiement était en cours. Saisissez la même carte pour connaître son résultat : vous ne serez pas débité deux fois.',
      );
      return;
    }
    this.step.set('processing');
    this.api.status(attempt.transactionId).subscribe({
      next: (res) => this.onResult(res),
      error: (error: unknown) => {
        if (error instanceof HttpErrorResponse && error.status === 404) {
          this.forgetAttempt();
        } else {
          this.technicalError.set(
            'L’état de votre paiement est inaccessible pour le moment. Actualisez la page, ou saisissez la même carte : vous ne serez pas débité deux fois.',
          );
        }
        this.step.set('form');
      },
    });
  }

  protected onCardInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    const formatted = formatCardNumber(input.value);
    input.value = formatted;
    this.form.controls.cardNumber.setValue(formatted, { emitEvent: false });
    // Numéro complet et valide : passer directement à la date d'expiration
    if (digitsOnly(formatted).length === 16 && isLuhnValid(formatted)) {
      input.closest('form')?.querySelector<HTMLInputElement>('[data-testid="expiry"]')?.focus();
    }
  }

  protected onExpiryInput(event: Event): void {
    const input = event.target as HTMLInputElement;
    const deleting = ((event as InputEvent).inputType ?? '').startsWith('delete');
    const formatted = formatExpiry(input.value, deleting);
    input.value = formatted;
    this.form.controls.expiry.setValue(formatted);
  }

  protected useTestCard(pan: string): void {
    this.form.patchValue({ cardNumber: formatCardNumber(pan), expiry: '12/30', cvv: '123' });
  }

  protected pay(): void {
    if (this.form.invalid || this.amountCents() <= 0) {
      this.form.markAllAsTouched();
      return;
    }
    const { cardNumber, expiry, cvv } = this.form.getRawValue();
    const parsed = parseExpiry(expiry)!;
    const request: PaymentRequest = {
      merchantId: environment.merchantId,
      orderReference: this.orderReference,
      amountCents: this.amountCents(),
      currency: 'MAD',
      cardNumber: digitsOnly(cardNumber),
      expiryMonth: parsed.month,
      expiryYear: parsed.year,
      cvv,
    };
    this.displayCard.set(maskForDisplay(cardNumber));
    // Enregistré AVANT l'appel : une actualisation pendant la réponse retrouve la même commande
    this.setAttempt({
      orderReference: this.orderReference,
      transactionId: this.attempt()?.transactionId ?? null,
      card: this.displayCard(),
      lines: [...this.lines()],
    });
    this.conflict.set(false);
    // Les données sensibles quittent le formulaire dès l'envoi
    this.form.reset();
    this.technicalError.set(null);
    this.step.set('processing');
    this.handle(this.api.pay(request));
  }

  protected sendOtp(): void {
    const current = this.result();
    if (!current || this.otpForm.invalid) {
      this.otpForm.markAllAsTouched();
      return;
    }
    const otp = this.otpForm.controls.otp.value;
    this.otpForm.reset();
    this.otpError.set(null);
    this.polling?.unsubscribe(); // arrête la surveillance d'expiration pendant la soumission
    this.step.set('processing');
    this.handle(this.api.submitOtp(current.transactionId, otp));
  }

  /** Après un refus ou une annulation DÉFINITIFS (voir settle : la référence est déjà renouvelée). */
  protected retry(): void {
    this.result.set(null);
    this.step.set('form');
  }

  /** Paiement toujours en attente après les 5 interrogations : le client peut en redemander l'état. */
  protected checkAgain(): void {
    const current = this.result();
    if (current) {
      this.pollUntilFinal(current.transactionId);
    }
  }

  /** Choix explicite du client : abandonner la commande au résultat inconnu et en ouvrir une autre. */
  protected startOver(): void {
    this.forgetAttempt();
    this.technicalError.set(null);
    this.conflict.set(false);
  }

  protected newOrder(): void {
    this.router.navigateByUrl('/');
  }

  protected print(): void {
    window.print();
  }

  protected async copyReference(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.result()?.transactionId ?? '');
      this.copied.set(true);
    } catch {
      // presse-papiers refusé : la référence reste sélectionnable à la main
    }
  }

  protected countdown(seconds: number): string {
    return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, '0')}`;
  }

  private setAttempt(attempt: PaymentAttempt | null): void {
    this.attempt.set(attempt);
    saveAttempt(attempt);
  }

  private forgetAttempt(): void {
    this.setAttempt(null);
    this.orderReference = newOrderReference();
  }

  /**
   * Chaque réponse passe ici. Tant que la décision est inconnue (EN_ATTENTE), la commande garde sa référence :
   * un nouvel essai ne peut pas provoquer de double débit. Une fois la décision DÉFINITIVE, la tentative est
   * close et la suivante aura une nouvelle clé d'idempotence (sinon le serveur rejette une autre carte
   * pour la même commande).
   */
  private settle(res: PaymentResult): void {
    this.result.set(res);
    const attempt = this.attempt();
    if (!attempt) {
      return;
    }
    this.history.record(res, attempt.lines, attempt.card);
    if (res.status === 'EN_ATTENTE') {
      if (attempt.transactionId !== res.transactionId) {
        this.setAttempt({ ...attempt, transactionId: res.transactionId });
      }
      return;
    }
    if (isPaid(res)) {
      this.paidLines.set(attempt.lines);
      this.cart.removePurchased(attempt.lines);
    }
    this.forgetAttempt();
  }

  private handle(call: Observable<PaymentResult>): void {
    call.subscribe({
      next: (res) => this.onResult(res),
      error: (error: unknown) => {
        // Pas de réponse (timeout, réseau) : la transaction n'est JAMAIS considérée acceptée.
        const known = this.result();
        if (known) {
          this.pollUntilFinal(known.transactionId);
        } else if (error instanceof HttpErrorResponse && error.status === 409) {
          this.conflict.set(true);
          this.technicalError.set(
            'Cette commande a déjà un paiement avec une autre carte. Saisissez la première carte pour connaître son résultat.',
          );
          this.step.set('form');
        } else {
          this.technicalError.set(
            'Aucune réponse du serveur. Votre paiement n’est pas confirmé : réessayez, la commande ne sera pas débitée deux fois.',
          );
          this.step.set('form');
        }
      },
    });
  }

  private onResult(res: PaymentResult): void {
    this.settle(res);
    this.copied.set(false);
    if (res.status === 'EN_ATTENTE' && res.otpRequired) {
      // CFL-48 : essai incorrect (1er/2e) -> EN_ATTENTE, declineCode=null, message « essais restants ».
      // On affiche le message reçu de l'émetteur et on laisse ressaisir le code.
      this.otpError.set(res.message ?? (res.declineCode === 'OTP_INVALIDE' ? declineMessage('OTP_INVALIDE') : null));
      this.step.set('otp');
      this.watchForExpiry(res.transactionId);
      return;
    }
    if (res.status === 'EN_ATTENTE') {
      this.step.set('result');
      this.pollUntilFinal(res.transactionId);
      return;
    }
    this.step.set('result');
  }

  /**
   * CFL-48 : pendant l'attente OTP, surveille l'état A→B→C. Reste à l'étape « otp » tant que la
   * transaction est EN_ATTENTE (le porteur peut ressaisir) et ne bascule vers le résultat que sur une
   * décision finale prise côté émetteur sans soumission — notamment l'expiration de l'OTP (REFUSEE).
   */
  private watchForExpiry(transactionId: string): void {
    this.polling?.unsubscribe();
    this.polling = timer(environment.pendingPollIntervalMs, environment.pendingPollIntervalMs)
      .pipe(
        // Une erreur ponctuelle de consultation (réseau) ne doit pas arrêter la surveillance :
        // on émet null et on continue de surveiller aux tics suivants.
        switchMap(() => this.api.status(transactionId).pipe(catchError(() => of(null)))),
      )
      .subscribe((res) => {
        if (!res) {
          return; // erreur ponctuelle : surveillance conservée, aucune décision inventée
        }
        if (res.status === 'EN_ATTENTE') {
          this.result.set(res);
          // état réel encore en attente avec OTP requis : garder la saisie disponible
          if (res.otpRequired && this.step() !== 'otp') {
            this.step.set('otp');
          }
          return; // on continue de surveiller
        }
        // décision finale (ex. expiration -> REFUSEE) : on bascule et on arrête la surveillance
        this.settle(res);
        this.step.set('result');
        this.polling?.unsubscribe();
      });
  }

  /** Contrat A → B : après un timeout, interroger l'état toutes les 2 s, 5 fois maximum. */
  private pollUntilFinal(transactionId: string): void {
    this.polling?.unsubscribe();
    this.polling = timer(environment.pendingPollIntervalMs, environment.pendingPollIntervalMs)
      .pipe(
        switchMap(() => this.api.status(transactionId)),
        takeWhile((res, index) => res.status === 'EN_ATTENTE' && index < environment.pendingPollMaxAttempts - 1, true),
        last(),
      )
      .subscribe({
        next: (res) => {
          this.settle(res);
          if (res.status === 'EN_ATTENTE' && res.otpRequired) {
            // état réel encore en attente d'OTP (ex. échec technique de soumission) :
            // on rend la saisie disponible ET on reprend la surveillance d'état, afin qu'une
            // expiration (sans nouvelle soumission) reste visible.
            this.step.set('otp');
            this.watchForExpiry(res.transactionId);
          } else {
            this.step.set('result');
          }
        },
        error: () => this.step.set('result'),
      });
  }
}

/** CAPTUREE : le commerçant a déjà encaissé, le paiement est bien accepté. */
function isPaid(res: PaymentResult | null): boolean {
  return res?.status === 'AUTORISEE' || res?.status === 'CAPTUREE';
}

function newOrderReference(): string {
  return `CMD-${crypto.randomUUID()}`;
}
