import { DatePipe } from '@angular/common';
import {
  Component, DestroyRef, ElementRef, HostListener, afterNextRender, computed, effect, inject, input, output, signal, viewChild,
} from '@angular/core';
import { Subscription, switchMap, takeWhile, timer } from 'rxjs';
import { environment } from '../../../environments/environment';
import { digitsOnly, formatCardNumber, formatExpiry, isLuhnValid } from '../../core/card';
import { declineMessage } from '../../core/decline-messages';
import { MerchantApi } from '../../core/merchant-api';
import { MerchantApiError, PhonePayment, TerminalPayment } from '../../core/merchant-space.models';
import { formatMad } from '../../core/money';
import { PaymentApi } from '../../core/payment-api';
import { PaymentResult } from '../../core/payment.models';
import { WalletCode } from '../../core/wallet-qr';
import { Icon } from '../../shared/icon';
import { PhoneReader } from './phone-reader';

type Step = 'amount' | 'card' | 'busy' | 'done' | 'unknown';

interface Ticket extends PaymentResult {
  reference: string;
  at: Date;
  phone: boolean;
}

const MAX_DIGITS = 8; // 999 999,99 MAD

/**
 * CFL-37 : terminal de paiement simulé. Le commerçant tape le montant, le client insère sa carte
 * ou montre le QR code de son téléphone, le ticket sort.
 * Le numéro de carte reste dans cet écran le temps du paiement, puis il est effacé.
 */
@Component({
  selector: 'app-terminal',
  imports: [DatePipe, Icon, PhoneReader],
  templateUrl: './terminal.html',
  styleUrl: './terminal.scss',
})
export class Terminal {
  private readonly merchant = inject(MerchantApi);
  private readonly payments = inject(PaymentApi);
  private readonly cardInput = viewChild<ElementRef<HTMLInputElement>>('number');
  private readonly paper = viewChild<ElementRef<HTMLElement>>('paper');
  private readonly device = viewChild.required<ElementRef<HTMLElement>>('device');
  readonly token = input.required<string>();
  readonly expired = output<void>();

  protected readonly keys = ['1', '2', '3', '4', '5', '6', '7', '8', '9', '00', '0'];
  protected readonly merchantName = environment.merchantName;
  protected readonly formatMad = formatMad;

  readonly step = signal<Step>('amount');
  readonly cents = signal(0);
  /** Le client paie avec son téléphone au lieu de sa carte. */
  readonly phone = signal(false);
  protected readonly cardNumber = signal('');
  protected readonly expiry = signal('');
  protected readonly cardError = signal('');
  protected readonly message = signal('');
  readonly ticket = signal<Ticket | null>(null);
  protected readonly tickets = signal<Ticket[]>([]);
  protected readonly capturing = signal(false);
  protected readonly captureError = signal('');

  /** Encaissé au terminal depuis l'ouverture de cet écran. */
  protected readonly total = computed(() =>
    this.tickets().filter((t) => isAccepted(t)).reduce((sum, t) => sum + t.amountCents, 0)
  );
  protected readonly accepted = computed(() => !!this.ticket() && isAccepted(this.ticket()!));

  /** Gardé tant que l'issue est inconnue : réessayer relit le même paiement, il n'en crée pas un deuxième. */
  private payment: TerminalPayment | PhonePayment | null = null;
  private polling?: Subscription;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.polling?.unsubscribe());
    // Sur un téléphone, la carte puis le ticket apparaissent hors de l'écran : on y amène le commerçant
    effect(() => this.cardInput()?.nativeElement.focus());
    effect(() => this.paper()?.nativeElement.scrollIntoView({ block: 'nearest' }));
    // Le clavier de l'ordinateur pilote le terminal dès l'ouverture, sans d'abord cliquer dessus
    afterNextRender(() => this.device().nativeElement.focus({ preventScroll: true }));
  }

  /** Le clavier de l'ordinateur marche aussi, sauf pendant la saisie de la carte. */
  @HostListener('document:keydown', ['$event'])
  protected onKey(event: KeyboardEvent): void {
    const target = event.target as HTMLElement | null;
    if (event.ctrlKey || event.metaKey || event.altKey || target?.closest?.('input, select, textarea')) {
      return;
    }
    if (event.key === 'Enter' && target?.closest?.('button, a')) {
      return; // la touche Entrée appuie déjà sur le bouton choisi au clavier
    }
    if (/^\d$/.test(event.key)) {
      this.press(event.key);
    } else if (event.key === 'Backspace') {
      this.correct();
    } else if (event.key === 'Enter') {
      this.validate();
    } else if (event.key === 'Escape') {
      this.cancel();
    } else {
      return;
    }
    event.preventDefault();
  }

  press(key: string): void {
    if (this.step() === 'done') {
      this.reset();
    }
    if (this.step() !== 'amount') {
      return;
    }
    const digits = `${this.cents() || ''}${key}`;
    if (digits.length <= MAX_DIGITS) {
      this.cents.set(Number(digits));
    }
  }

  correct(): void {
    if (this.step() === 'amount') {
      this.cents.update((cents) => Math.floor(cents / 10));
    }
  }

  cancel(): void {
    // Demande partie ou issue inconnue : effacer l'écran ferait oublier un paiement peut-être accepté
    if (this.step() !== 'busy' && this.step() !== 'unknown') {
      this.reset();
    }
  }

  validate(): void {
    if (this.step() === 'amount' && this.cents() > 0) {
      this.step.set('card');
    } else if (this.step() === 'done') {
      this.reset();
    } else if (this.step() === 'unknown') {
      this.send();
    }
  }

  protected typeNumber(input: HTMLInputElement): void {
    input.value = formatCardNumber(digitsOnly(input.value).slice(0, 16));
    this.cardNumber.set(input.value);
    this.cardError.set('');
  }

  protected typeExpiry(input: HTMLInputElement, event: Event): void {
    const deleting = (event as InputEvent).inputType?.startsWith('delete') ?? false;
    input.value = formatExpiry(input.value, deleting);
    this.expiry.set(input.value);
    this.cardError.set('');
  }

  usePhone(phone: boolean): void {
    this.cardError.set('');
    this.phone.set(phone);
  }

  showCode({ token, cryptogram }: WalletCode): void {
    if (this.step() !== 'card') {
      return;
    }
    this.payment = { orderReference: newReference(), amountCents: this.cents(), token, cryptogram };
    this.send();
  }

  insertCard(event: Event): void {
    event.preventDefault();
    if (this.step() !== 'card') {
      return;
    }
    const cardNumber = digitsOnly(this.cardNumber());
    const [month, year] = this.expiry().split('/').map(Number);
    if (cardNumber.length !== 16 || !isLuhnValid(cardNumber)) {
      this.cardError.set('Ce numéro de carte n’est pas valide.');
      return;
    }
    // Une carte expirée passe : c'est à la banque de la refuser, comme sur un vrai terminal
    if (!month || month > 12 || !year || year < 26) {
      this.cardError.set('La date doit être au format MM/AA.');
      return;
    }
    this.payment = {
      orderReference: newReference(),
      amountCents: this.cents(), cardNumber, expiryMonth: month, expiryYear: 2000 + year,
    };
    this.send();
  }

  private send(): void {
    if (!this.payment) {
      return;
    }
    this.step.set('busy');
    this.message.set('');
    const request = 'token' in this.payment
      ? this.merchant.payByPhone(this.token(), this.payment) : this.merchant.payAtTerminal(this.token(), this.payment);
    request.subscribe({
      next: (result) => this.receive(result),
      error: (error: MerchantApiError) => {
        if (error === 'UNAUTHORIZED') {
          this.expired.emit();
        } else if (error === 'FORBIDDEN' || error === 'REJECTED') {
          this.payment = null;
          this.step.set('card');
          this.cardError.set(error === 'FORBIDDEN' ? 'Aucun commerce n’est rattaché à ce compte.'
            : this.phone() ? 'Ce QR code a été refusé. Demandez au client d’en afficher un nouveau.'
            : 'Le terminal a refusé ces informations. Vérifiez la carte.');
        } else {
          this.lost();
        }
      },
    });
  }

  private receive(result: PaymentResult): void {
    if (result.status !== 'EN_ATTENTE') {
      this.print(result);
      return;
    }
    this.polling?.unsubscribe();
    let attempts = 0;
    this.polling = timer(environment.pendingPollIntervalMs, environment.pendingPollIntervalMs).pipe(
      switchMap(() => this.payments.status(result.transactionId)),
      takeWhile((state) => state.status === 'EN_ATTENTE' && ++attempts < environment.pendingPollMaxAttempts, true),
    ).subscribe({
      next: (state) => {
        if (state.status !== 'EN_ATTENTE') {
          this.print(state);
        } else if (attempts >= environment.pendingPollMaxAttempts) {
          this.lost();
        }
      },
      error: () => this.lost(),
    });
  }

  private lost(): void {
    this.message.set('La banque n’a pas répondu. Ne refaites pas payer le client : vérifiez d’abord ce paiement. Il est aussi dans vos transactions.');
    this.step.set('unknown');
  }

  private print(result: PaymentResult): void {
    const ticket: Ticket = { ...result, reference: this.payment?.orderReference ?? '', at: new Date(), phone: this.phone() };
    this.ticket.set(ticket);
    this.tickets.update((list) => [ticket, ...list]);
    this.forgetCard();
    this.step.set('done');
  }

  capture(): void {
    const ticket = this.ticket();
    if (!ticket || this.capturing()) {
      return;
    }
    this.capturing.set(true);
    this.captureError.set('');
    this.merchant.capture(this.token(), ticket.transactionId).subscribe({
      next: (updated) => {
        this.capturing.set(false);
        if (updated.status !== 'CAPTUREE') {
          this.captureError.set('La banque n’a pas confirmé. Réessayez : le client ne sera pas débité deux fois.');
          return;
        }
        const captured: Ticket = { ...ticket, status: 'CAPTUREE' };
        this.ticket.set(captured);
        this.tickets.update((list) => list.map((t) => (t === ticket ? captured : t)));
      },
      error: (error: MerchantApiError) => {
        this.capturing.set(false);
        if (error === 'UNAUTHORIZED') {
          this.expired.emit();
        } else {
          this.captureError.set('L’encaissement n’a pas abouti. Réessayez : le client ne sera pas débité deux fois.');
        }
      },
    });
  }

  private reset(): void {
    this.forgetCard();
    this.cents.set(0);
    this.phone.set(false);
    this.ticket.set(null);
    this.captureError.set('');
    this.step.set('amount');
  }

  private forgetCard(): void {
    this.payment = null;
    this.cardNumber.set('');
    this.expiry.set('');
    this.cardError.set('');
  }

  protected last4(ticket: Ticket): string {
    return /\d{4}$/.test(ticket.maskedPan ?? '') ? `•••• ${ticket.maskedPan.slice(-4)}` : 'Téléphone';
  }

  protected why(ticket: Ticket): string {
    return ticket.phone && ticket.declineCode === 'SUSPICION_FRAUDE'
      ? 'Refusé par sécurité. Un QR code sert une seule fois, pendant 2 minutes : demandez-en un nouveau.'
      : declineMessage(ticket.declineCode);
  }

  protected isAccepted = isAccepted;
}

function newReference(): string {
  return `TPE-${crypto.randomUUID().slice(0, 13).toUpperCase()}`;
}

function isAccepted(result: PaymentResult): boolean {
  return result.status === 'AUTORISEE' || result.status === 'CAPTUREE';
}
