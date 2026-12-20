import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { Observable, Subscription, takeWhile, timer, switchMap, last, catchError, of } from 'rxjs';
import { environment } from '../../../environments/environment';
import { detectNetwork, formatCardNumber, formatExpiry, isLuhnValid, maskForDisplay, parseExpiry, digitsOnly } from '../../core/card';
import { CartService } from '../../core/cart.service';
import { declineMessage } from '../../core/decline-messages';
import { TEST_CARDS } from '../../core/mock-payment-api';
import { formatMad } from '../../core/money';
import { PaymentApi } from '../../core/payment-api';
import { PaymentRequest, PaymentResult } from '../../core/payment.models';

type Step = 'form' | 'processing' | 'otp' | 'result';

function luhnValidator(control: AbstractControl): ValidationErrors | null {
  return control.value && !isLuhnValid(control.value) ? { luhn: true } : null;
}

function expiryValidator(control: AbstractControl): ValidationErrors | null {
  return control.value && !parseExpiry(control.value) ? { expiry: true } : null;
}

@Component({
  selector: 'app-checkout',
  imports: [ReactiveFormsModule, RouterLink],
  templateUrl: './checkout.html',
  styleUrl: './checkout.scss',
})
export class Checkout {
  private readonly api = inject(PaymentApi);
  private readonly fb = inject(FormBuilder);
  private readonly router = inject(Router);
  private readonly destroyRef = inject(DestroyRef);
  protected readonly cart = inject(CartService);

  protected readonly formatMad = formatMad;
  protected readonly declineMessage = declineMessage;
  protected readonly useMock = environment.useMock;
  protected readonly testCards = TEST_CARDS;

  protected readonly step = signal<Step>('form');
  protected readonly result = signal<PaymentResult | null>(null);
  protected readonly otpError = signal<string | null>(null);
  protected readonly technicalError = signal<string | null>(null);
  protected readonly displayCard = signal<string>('');

  /** Une commande = une référence, conservée pour un nouvel essai (idempotence côté merchant-service). */
  private orderReference = newOrderReference();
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
    if (this.form.invalid || this.cart.totalCents() <= 0) {
      this.form.markAllAsTouched();
      return;
    }
    const { cardNumber, expiry, cvv } = this.form.getRawValue();
    const parsed = parseExpiry(expiry)!;
    const request: PaymentRequest = {
      merchantId: environment.merchantId,
      orderReference: this.orderReference,
      amountCents: this.cart.totalCents(),
      currency: 'MAD',
      cardNumber: digitsOnly(cardNumber),
      expiryMonth: parsed.month,
      expiryYear: parsed.year,
      cvv,
    };
    this.displayCard.set(maskForDisplay(cardNumber));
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

  /**
   * Nouvel essai après un refus ou une annulation DÉFINITIFS : rien n'a été débité, c'est une nouvelle
   * tentative de paiement, donc une nouvelle clé d'idempotence (sinon le serveur rejette une autre carte
   * pour la même commande). Si la décision n'est pas connue (pas de réponse, attente), on garde la même
   * orderReference : un nouvel essai ne peut jamais provoquer un double débit.
   */
  protected retry(): void {
    const last = this.result();
    if (last && (last.status === 'REFUSEE' || last.status === 'ANNULEE')) {
      this.orderReference = newOrderReference();
    }
    this.result.set(null);
    this.step.set('form');
  }

  protected newOrder(): void {
    this.cart.clear();
    this.router.navigateByUrl('/');
  }

  private handle(call: Observable<PaymentResult>): void {
    call.subscribe({
      next: (res) => this.onResult(res),
      error: () => {
        // Pas de réponse (timeout, réseau) : la transaction n'est JAMAIS considérée acceptée.
        const known = this.result();
        if (known) {
          this.pollUntilFinal(known.transactionId);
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
    this.result.set(res);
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
    if (res.status === 'AUTORISEE') {
      this.cart.clear();
      this.orderReference = newOrderReference();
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
        this.result.set(res);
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
          this.result.set(res);
          if (res.status === 'AUTORISEE') {
            this.cart.clear();
            this.orderReference = newOrderReference();
            this.step.set('result');
          } else if (res.status === 'EN_ATTENTE' && res.otpRequired) {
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

function newOrderReference(): string {
  return `CMD-${crypto.randomUUID()}`;
}
