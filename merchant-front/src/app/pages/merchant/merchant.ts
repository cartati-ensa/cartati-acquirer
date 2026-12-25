import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { MerchantApi } from '../../core/merchant-api';
import { MerchantApiError, MerchantTransaction, TransactionFilters, TransactionPage } from '../../core/merchant-space.models';
import { MerchantView, loadSession, saveSession } from '../../core/merchant-session';
import { formatMad } from '../../core/money';
import { DeclineCode, TransactionStatus } from '../../core/payment.models';
import { CheckDialog, Cheque } from '../../shared/cheque';
import { Terminal } from '../terminal/terminal';
import { RefundDialog } from './refund-dialog';

const PAGE_SIZE = 10;

const STATUS_LABELS: Record<TransactionStatus, string> = {
  EN_ATTENTE: 'En attente',
  AUTORISEE: 'Acceptée',
  REFUSEE: 'Refusée',
  ANNULEE: 'Annulée',
  CAPTUREE: 'Capturée',
  REMBOURSEE: 'Remboursée',
};

const REFUSAL_LABELS: Record<DeclineCode, string> = {
  SOLDE_INSUFFISANT: 'Solde insuffisant',
  CARTE_BLOQUEE: 'Carte bloquée',
  CARTE_EXPIREE: 'Carte expirée',
  PLAFOND_DEPASSE: 'Plafond dépassé',
  OTP_INVALIDE: 'Code de vérification invalide',
  SUSPICION_FRAUDE: 'Suspicion de fraude',
  BANQUE_INDISPONIBLE: 'Banque indisponible',
};

/**
 * CFL-57 : espace commerçant. La session vit dans l'onglet : gardée au rechargement, perdue à la fermeture ;
 * l'API ne renvoie que les transactions du commerçant rattaché au compte, numéros de carte masqués.
 */
@Component({
  selector: 'app-merchant-space',
  imports: [ReactiveFormsModule, DatePipe, Terminal, CheckDialog, Cheque, RefundDialog],
  templateUrl: './merchant.html',
  styleUrl: './merchant.scss',
})
export class MerchantSpace {
  private readonly api = inject(MerchantApi);
  private readonly fb = inject(FormBuilder);

  protected readonly formatMad = formatMad;
  protected readonly statuses = Object.keys(STATUS_LABELS) as TransactionStatus[];

  protected readonly view = signal<MerchantView>('list');
  protected readonly token = signal<string | null>(null);
  protected readonly loginError = signal<string | null>(null);
  protected readonly loading = signal(false);
  protected readonly listError = signal<string | null>(null);
  protected readonly result = signal<TransactionPage | null>(null);
  /** CFL-70 : transaction en cours de capture (bouton désactivé) et message de la dernière capture. */
  protected readonly capturing = signal<string | null>(null);
  protected readonly captureMessage = signal<string | null>(null);

  /** CFL-58 : annulation à confirmer, opération en cours, remboursement ouvert (refundId gardé entre deux essais). */
  protected readonly confirmingCancel = signal<MerchantTransaction | null>(null);
  protected readonly busy = signal<string | null>(null);
  protected readonly refunding = signal<{ transaction: MerchantTransaction; refundId: string; sentCents: number | null } | null>(null);
  protected readonly refundError = signal('');

  protected readonly loginForm = this.fb.nonNullable.group({
    phoneNumber: ['', [Validators.required, Validators.pattern(/^\s*0\s*[5-7](\s*\d){8}\s*$/)]],
    password: ['', Validators.required],
  });

  /** Première connexion : le mot de passe provisoire donné par la banque ne sert qu'à en choisir un autre. */
  protected readonly temporary = signal<{ token: string; phoneNumber: string; password: string } | null>(null);
  protected readonly passwordForm = this.fb.nonNullable.group({
    newPassword: ['', [
      Validators.required, Validators.minLength(10), Validators.maxLength(64),
      Validators.pattern(/^(?=.*[a-z])(?=.*[A-Z])(?=.*\d).+$/),
    ]],
  });

  protected readonly filterForm = this.fb.nonNullable.group({
    status: [''],
    from: [''],
    to: [''],
  });

  private page = 0;

  constructor() {
    const saved = loadSession();
    if (saved) {
      this.token.set(saved.token);
      this.view.set(saved.view);
      if (saved.view === 'list') {
        this.load();
      }
    }
  }

  protected statusLabel(status: TransactionStatus): string {
    return STATUS_LABELS[status] ?? status;
  }

  protected cardLabel(maskedPan: string): string {
    return /\d{4}$/.test(maskedPan ?? '') ? maskedPan : 'Téléphone';
  }

  protected refusalLabel(code: DeclineCode | null): string {
    return code ? (REFUSAL_LABELS[code] ?? code) : '';
  }

  protected login(): void {
    if (this.loginForm.invalid) {
      this.loginForm.markAllAsTouched();
      return;
    }
    const { phoneNumber, password } = this.loginForm.getRawValue();
    this.signIn(phoneNumber.replace(/\s/g, ''), password);
  }

  private signIn(phoneNumber: string, password: string): void {
    this.loginError.set(null);
    this.loading.set(true);
    this.api.login(phoneNumber, password).subscribe({
      next: (res) => {
        this.loading.set(false);
        this.loginForm.controls.password.reset();
        if (res.role !== 'MERCHANT') {
          this.loginError.set('Ce compte n’est pas un compte commerçant.');
          return;
        }
        if (res.passwordChangeRequired) {
          this.passwordForm.reset();
          this.temporary.set({ token: res.token, phoneNumber, password });
          return;
        }
        this.token.set(res.token);
        saveSession({ token: res.token, view: 'list' });
        this.page = 0;
        this.load();
      },
      error: (e: MerchantApiError) => {
        this.loading.set(false);
        this.loginError.set(
          e === 'INVALID_CREDENTIALS' ? 'Téléphone ou mot de passe incorrect. Après 5 erreurs, le compte est bloqué.'
            : e === 'BLOCKED' ? 'Votre compte est bloqué. Contactez votre banque.'
            : 'Connexion impossible, réessayez.',
        );
      },
    });
  }

  /** Le nouveau mot de passe ouvre directement l'espace : pas de deuxième saisie. */
  protected choosePassword(): void {
    const temporary = this.temporary();
    if (!temporary || this.loading()) return;
    if (this.passwordForm.invalid) {
      this.passwordForm.markAllAsTouched();
      return;
    }
    const { newPassword } = this.passwordForm.getRawValue();
    this.loginError.set(null);
    this.loading.set(true);
    this.api.changePassword(temporary.token, temporary.password, newPassword).subscribe({
      next: () => {
        this.temporary.set(null);
        this.passwordForm.reset();
        this.signIn(temporary.phoneNumber, newPassword);
      },
      error: (e: MerchantApiError) => {
        this.loading.set(false);
        if (e === 'UNAUTHORIZED') {
          this.temporary.set(null);
          this.loginError.set('Session expirée, reconnectez-vous avec le mot de passe provisoire.');
        } else {
          this.loginError.set(
            e === 'REJECTED' ? 'Choisissez un mot de passe différent du provisoire.' : 'Mot de passe non enregistré, réessayez.',
          );
        }
      },
    });
  }

  /** La liste est relue à chaque retour : le terminal vient peut-être d'encaisser. */
  protected show(view: MerchantView): void {
    this.view.set(view);
    saveSession({ token: this.token()!, view });
    if (view === 'list') {
      this.load();
    }
  }

  protected applyFilters(): void {
    this.page = 0;
    this.load();
  }

  protected clearFilters(): void {
    this.filterForm.reset();
    this.applyFilters();
  }

  protected goTo(page: number): void {
    this.page = page;
    this.load();
  }

  /** CFL-70 : capture d'une transaction autorisée ; la ligne est mise à jour avec la réponse. */
  protected capture(transactionId: string): void {
    const token = this.token();
    if (!token || this.capturing()) return;
    this.capturing.set(transactionId);
    this.captureMessage.set(null);
    this.listError.set(null);
    this.api.capture(token, transactionId).subscribe({
      next: (updated) => {
        this.capturing.set(null);
        const page = this.result();
        if (page) {
          this.result.set({
            ...page,
            content: page.content.map((t) => (t.transactionId === transactionId ? { ...t, ...updated } : t)),
          });
        }
        // Le service renvoie l'état réel : si la banque n'a pas confirmé, la transaction n'est pas capturée
        if (updated.status === 'CAPTUREE') {
          this.captureMessage.set(`Transaction ${updated.orderReference} capturée.`);
        } else {
          this.listError.set('La banque n’a pas confirmé la capture : la transaction n’est pas capturée, réessayez.');
        }
      },
      error: (e: MerchantApiError) => {
        this.capturing.set(null);
        if (e === 'UNAUTHORIZED') {
          this.logout('Session expirée, reconnectez-vous.');
        } else if (e === 'CONFLICT') {
          this.listError.set('Cette transaction ne peut plus être capturée. Rechargez la liste.');
        } else if (e === 'UNAVAILABLE' || e === 'NETWORK') {
          this.listError.set('La banque n’a pas répondu. Réessayez : le client ne peut pas être débité deux fois.');
        } else {
          this.listError.set('Capture impossible pour cette transaction.');
        }
      },
    });
  }

  /** CFL-58 : ce qui reste remboursable, en centimes. */
  protected refundable(t: MerchantTransaction): number {
    return t.status === 'CAPTUREE' ? (t.capturedAmountCents ?? 0) - (t.refundedAmountCents ?? 0) : 0;
  }

  /** CFL-58 : ouvre la vérification ; rien ne part avant la confirmation. */
  protected askCancel(transaction: MerchantTransaction): void {
    this.captureMessage.set(null);
    this.listError.set(null);
    this.confirmingCancel.set(transaction);
  }

  protected cancel(transactionId: string): void {
    const token = this.token();
    if (!token || this.busy()) return;
    this.start(transactionId);
    this.api.cancel(token, transactionId).subscribe({
      next: (updated) => {
        this.confirmingCancel.set(null);
        this.finish(updated);
        if (updated.status === 'ANNULEE') {
          this.captureMessage.set(`Transaction ${updated.orderReference} annulée.`);
        } else {
          this.listError.set(`Transaction non annulée, son état est : ${this.statusLabel(updated.status)}.`);
        }
      },
      error: (e: MerchantApiError) => {
        this.confirmingCancel.set(null);
        this.fail(e,
          'La banque refuse l’annulation. Si le paiement a déjà été capturé, cliquez sur « Capturer » pour mettre la ligne à jour, puis remboursez.',
          'Annulation impossible pour cette transaction.');
      },
    });
  }

  /** CFL-58 : un remboursement resté sans réponse est repris à l'identique (même identifiant, même montant). */
  protected openRefund(t: MerchantTransaction): void {
    const pending = t.pendingRefundId && t.pendingRefundAmountCents ? t.pendingRefundAmountCents : null;
    this.refundError.set('');
    this.captureMessage.set(null);
    this.listError.set(null);
    this.refunding.set({ transaction: t, refundId: pending ? t.pendingRefundId! : crypto.randomUUID(), sentCents: pending });
  }

  protected closeRefund(): void {
    this.refunding.set(null);
  }

  /** Montant déjà relu et confirmé dans RefundDialog. */
  protected refund(amountCents: number): void {
    const token = this.token();
    const current = this.refunding();
    if (!token || !current || this.busy()) return;
    this.refundError.set('');
    this.start(current.transaction.transactionId);
    this.api.refund(token, current.transaction.transactionId, current.refundId, amountCents).subscribe({
      next: (updated) => {
        this.finish(updated);
        this.closeRefund();
        this.captureMessage.set(`${formatMad(amountCents)} remboursés sur la transaction ${updated.orderReference}.`);
      },
      error: (e: MerchantApiError) => {
        // Réponse perdue : la ligne garde ce remboursement, le rouvrir le reprend au lieu d'en créer un second
        const lost = e === 'UNAVAILABLE' || e === 'NETWORK';
        this.finish({
          ...current.transaction,
          pendingRefundId: lost ? current.refundId : null,
          pendingRefundAmountCents: lost ? amountCents : null,
        });
        if (lost) {
          this.refunding.set({ ...current, sentCents: amountCents });
          this.refundError.set('Toujours pas de réponse de la banque. Le remboursement reste noté sur cette ligne.');
          return;
        }
        this.closeRefund();
        this.fail(e,
          'Remboursement refusé. Rechargez la liste : un autre remboursement est peut-être en attente.',
          'Remboursement impossible pour cette transaction.');
      },
    });
  }

  private start(transactionId: string): void {
    this.busy.set(transactionId);
    this.captureMessage.set(null);
    this.listError.set(null);
  }

  private finish(updated: MerchantTransaction): void {
    this.busy.set(null);
    const page = this.result();
    if (page) {
      this.result.set({
        ...page,
        content: page.content.map((t) => (t.transactionId === updated.transactionId ? { ...t, ...updated } : t)),
      });
    }
  }

  private fail(e: MerchantApiError, conflict: string, other: string): void {
    this.busy.set(null);
    if (e === 'UNAUTHORIZED') {
      this.logout('Session expirée, reconnectez-vous.');
    } else if (e === 'UNAVAILABLE' || e === 'NETWORK') {
      this.listError.set('La banque n’a pas répondu. Réessayez : l’opération ne sera pas faite deux fois.');
    } else {
      this.listError.set(e === 'CONFLICT' ? conflict : other);
    }
  }

  protected logout(message: string | null = null): void {
    this.view.set('list');
    this.token.set(null);
    saveSession(null);
    this.result.set(null);
    this.captureMessage.set(null);
    this.confirmingCancel.set(null);
    this.closeRefund();
    this.listError.set(null);
    this.loginError.set(message);
  }

  private load(): void {
    const token = this.token();
    if (!token) return;
    const raw = this.filterForm.getRawValue();
    const filters: TransactionFilters = {
      status: (raw.status || null) as TransactionStatus | null,
      from: raw.from || null,
      to: raw.to || null,
    };
    if (filters.from && filters.to && filters.from > filters.to) {
      this.listError.set('La date de début doit précéder la date de fin.');
      return;
    }
    this.listError.set(null);
    this.confirmingCancel.set(null);
    this.closeRefund();
    this.loading.set(true);
    this.api.transactions(token, filters, this.page, PAGE_SIZE).subscribe({
      next: (page) => {
        this.loading.set(false);
        this.result.set(page);
      },
      error: (e: MerchantApiError) => {
        this.loading.set(false);
        if (e === 'UNAUTHORIZED') {
          this.logout('Session expirée, reconnectez-vous.');
        } else if (e === 'FORBIDDEN') {
          this.logout('Aucun commerçant n’est rattaché à ce compte.');
        } else {
          this.listError.set('Impossible de charger les transactions, réessayez.');
        }
      },
    });
  }
}
