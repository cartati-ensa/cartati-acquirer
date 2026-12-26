import { ComponentFixture, TestBed, fakeAsync, tick } from '@angular/core/testing';
import { Observable, of, throwError } from 'rxjs';
import { MerchantApi } from '../../core/merchant-api';
import { PaymentApi } from '../../core/payment-api';
import { DailyStatement, LoginResult, MerchantApiError, MerchantTransaction, TransactionFilters, TransactionPage } from '../../core/merchant-space.models';
import { MerchantSpace } from './merchant';

class FakeMerchantApi extends MerchantApi {
  loginResult: LoginResult = { token: 'jwt', role: 'MERCHANT', passwordChangeRequired: false };
  loginError: MerchantApiError | null = null;
  listError: MerchantApiError | null = null;
  calls: { token: string; filters: TransactionFilters; page: number; size: number }[] = [];
  pageResult: TransactionPage = {
    content: [
      {
        transactionId: 't1', orderReference: 'CMD-3', amountCents: 12000, currency: 'MAD',
        maskedPan: '400000******1396', status: 'AUTORISEE', refusalCode: null, createdAt: '2026-12-20T08:00:00Z',
      },
      {
        transactionId: 't2', orderReference: 'CMD-2', amountCents: 2000, currency: 'MAD',
        maskedPan: '400000******6998', status: 'REFUSEE', refusalCode: 'SOLDE_INSUFFISANT', createdAt: '2026-12-19T09:00:00Z',
      },
    ],
    page: 0, size: 10, totalElements: 12, totalPages: 2,
  };

  captureError: MerchantApiError | null = null;
  captured: string[] = [];

  capture(_token: string, transactionId: string): Observable<MerchantTransaction> {
    this.captured.push(transactionId);
    if (this.captureError) return throwError(() => this.captureError);
    const t = this.pageResult.content.find((x) => x.transactionId === transactionId)!;
    return of({ ...t, status: 'CAPTUREE' });
  }

  cancelled: string[] = [];
  cancel(_token: string, transactionId: string): Observable<MerchantTransaction> {
    this.cancelled.push(transactionId);
    const t = this.pageResult.content.find((x) => x.transactionId === transactionId)!;
    return of({ ...t, status: 'ANNULEE' });
  }

  refundError: MerchantApiError | null = null;
  refunds: { refundId: string; amountCents: number }[] = [];
  refund(_token: string, transactionId: string, refundId: string, amountCents: number): Observable<MerchantTransaction> {
    this.refunds.push({ refundId, amountCents });
    if (this.refundError) return throwError(() => this.refundError);
    const t = this.pageResult.content.find((x) => x.transactionId === transactionId)!;
    return of({ ...t, refundedAmountCents: amountCents });
  }

  dailyStatement(_token: string, date: string): Observable<DailyStatement> {
    return of({ merchantId: 'M-0001', date, currency: 'MAD', totals: [], capturedCents: 0, refundedCents: 0, netCents: 0 });
  }
  dailyStatementCsv(): Observable<never> {
    throw new Error('non utilisé ici');
  }

  payByPhone(): Observable<never> {
    throw new Error('non utilisé ici');
  }

  payAtTerminal(): Observable<never> {
    throw new Error('non utilisé ici');
  }

  changed: string[][] = [];
  changePassword(token: string, currentPassword: string, newPassword: string): Observable<void> {
    this.changed.push([token, currentPassword, newPassword]);
    this.loginResult = { ...this.loginResult, passwordChangeRequired: false };
    return of(undefined);
  }

  login(): Observable<LoginResult> {
    return this.loginError ? throwError(() => this.loginError) : of(this.loginResult);
  }
  transactions(token: string, filters: TransactionFilters, page: number, size: number): Observable<TransactionPage> {
    this.calls.push({ token, filters, page, size });
    return this.listError ? throwError(() => this.listError) : of({ ...this.pageResult, page });
  }
}

describe('Espace commerçant (CFL-57)', () => {
  let fixture: ComponentFixture<MerchantSpace>;
  let el: HTMLElement;
  let api: FakeMerchantApi;

  afterEach(() => sessionStorage.clear());

  beforeEach(() => {
    sessionStorage.clear();
    api = new FakeMerchantApi();
    TestBed.configureTestingModule({ imports: [MerchantSpace], providers: [{ provide: MerchantApi, useValue: api }, { provide: PaymentApi, useValue: {} }] });
    fixture = TestBed.createComponent(MerchantSpace);
    el = fixture.nativeElement;
    fixture.detectChanges();
  });

  function type(id: string, value: string) {
    const input = el.querySelector<HTMLInputElement | HTMLSelectElement>(`[data-testid="${id}"]`)!;
    input.value = value;
    input.dispatchEvent(new Event(input.tagName === 'SELECT' ? 'change' : 'input'));
  }

  function login() {
    type('m-phone', '0622334455');
    type('m-password', 'Secret1234');
    el.querySelector<HTMLButtonElement>('[data-testid="m-login"]')!.click();
    tick();
    fixture.detectChanges();
  }

  it('connexion commerçant : liste avec montants, cartes masquées et statuts', fakeAsync(() => {
    login();
    expect(api.calls[0].token).toBe('jwt');
    const rows = el.querySelectorAll('[data-testid="m-row"]');
    expect(rows.length).toBe(2);
    expect(rows[0].textContent).toContain('CMD-3');
    expect(rows[0].textContent).toContain('400000******1396');
    expect(rows[0].textContent).toContain('Acceptée');
    expect(rows[1].textContent).toContain('Solde insuffisant');
    expect(el.querySelector('[data-testid="m-count"]')!.textContent).toContain('12 transactions');
  }));

  const reload = () => {
    fixture.destroy();
    fixture = TestBed.createComponent(MerchantSpace);
    el = fixture.nativeElement;
    fixture.detectChanges();
  };

  it('l’onglet Relevé s’ouvre et reste ouvert au rechargement (CFL-59)', fakeAsync(() => {
    login();
    el.querySelector<HTMLButtonElement>('[data-testid="m-statement"]')!.click();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="s-net"]')).not.toBeNull();
    reload();
    expect(el.querySelector('[data-testid="s-net"]')).not.toBeNull();
  }));

  it('recharger la page garde la session et l’onglet ouvert ; se déconnecter l’efface', fakeAsync(() => {
    login();
    reload();
    expect(el.querySelectorAll('[data-testid="m-row"]').length).toBe(2);
    expect(api.calls[api.calls.length - 1].token).toBe('jwt');

    el.querySelector<HTMLButtonElement>('[data-testid="m-terminal"]')!.click();
    fixture.detectChanges();
    reload();
    expect(el.querySelector('app-terminal')).not.toBeNull();

    el.querySelector<HTMLButtonElement>('[data-testid="m-logout"]')!.click();
    reload();
    expect(el.querySelector('[data-testid="m-login"]')).not.toBeNull();
  }));

  it('une session expirée n’est pas reprise', fakeAsync(() => {
    api.loginResult = { ...api.loginResult, token: `h.${btoa(JSON.stringify({ exp: Date.now() / 1000 - 5 }))}.s` };
    login();
    reload();
    expect(el.querySelector('[data-testid="m-login"]')).not.toBeNull();
  }));

  it('filtres statut et dates transmis à l’API, retour en première page', fakeAsync(() => {
    login();
    el.querySelector<HTMLButtonElement>('[data-testid="m-next"]')!.click();
    tick();
    type('m-status', 'REFUSEE');
    type('m-from', '2026-12-19');
    type('m-to', '2026-12-20');
    el.querySelector<HTMLButtonElement>('[data-testid="m-apply"]')!.click();
    tick();
    const last = api.calls[api.calls.length - 1];
    expect(last.filters).toEqual({ status: 'REFUSEE', from: '2026-12-19', to: '2026-12-20' });
    expect(last.page).toBe(0);
  }));

  it('pagination : page suivante', fakeAsync(() => {
    login();
    el.querySelector<HTMLButtonElement>('[data-testid="m-next"]')!.click();
    tick();
    expect(api.calls[api.calls.length - 1].page).toBe(1);
  }));

  it('compte non commerçant : refusé sans appeler la liste', fakeAsync(() => {
    api.loginResult = { token: 'jwt', role: 'CLIENT', passwordChangeRequired: false };
    login();
    expect(api.calls.length).toBe(0);
    expect(el.querySelector('[data-testid="m-login-error"]')!.textContent).toContain('pas un compte commerçant');
  }));

  it('mot de passe provisoire : le commerçant en choisit un autre et entre directement', fakeAsync(() => {
    api.loginResult = { token: 'temp', role: 'MERCHANT', passwordChangeRequired: true };
    login();
    expect(api.calls.length).toBe(0);
    const choose = () => {
      el.querySelector<HTMLButtonElement>('[data-testid="m-choose"]')!.click();
      tick();
      fixture.detectChanges();
    };
    type('m-new-password', 'tropcourt');
    choose();
    expect(api.changed.length).toBe(0);
    type('m-new-password', 'Nouveau-Secret-2026');
    choose();
    expect(api.changed).toEqual([['temp', 'Secret1234', 'Nouveau-Secret-2026']]);
    expect(el.querySelectorAll('[data-testid="m-row"]').length).toBe(2);
  }));

  it('compte bloqué : la vraie raison, pas « mot de passe incorrect »', fakeAsync(() => {
    api.loginError = 'BLOCKED';
    login();
    expect(el.querySelector('[data-testid="m-login-error"]')!.textContent).toContain('bloqué. Contactez');
  }));

  it('identifiants faux : message clair', fakeAsync(() => {
    api.loginError = 'INVALID_CREDENTIALS';
    login();
    expect(el.querySelector('[data-testid="m-login-error"]')!.textContent).toContain('incorrect');
  }));

  it('session expirée (401) : retour à la connexion', fakeAsync(() => {
    api.listError = 'UNAUTHORIZED';
    login();
    expect(el.querySelector('[data-testid="m-login"]')).not.toBeNull();
    expect(el.querySelector('[data-testid="m-login-error"]')!.textContent).toContain('Session expirée');
  }));

  it('CFL-70 : bouton Capturer seulement sur les transactions acceptées, la ligne passe à Capturée', fakeAsync(() => {
    login();
    const buttons = el.querySelectorAll<HTMLButtonElement>('[data-testid="m-capture"]');
    expect(buttons.length).toBe(1); // t1 AUTORISEE ; t2 REFUSEE n'a pas de bouton
    buttons[0].click();
    tick();
    fixture.detectChanges();
    expect(api.captured).toEqual(['t1']);
    const rows = el.querySelectorAll('[data-testid="m-row"]');
    expect(rows[0].textContent).toContain('Capturée');
    expect(el.querySelectorAll('[data-testid="m-capture"]').length).toBe(0);
    expect(el.querySelector('[data-testid="m-capture-ok"]')!.textContent).toContain('CMD-3');
  }));

  it('CFL-70 : banque sans réponse → message, la ligne reste Acceptée', fakeAsync(() => {
    api.captureError = 'UNAVAILABLE';
    login();
    el.querySelector<HTMLButtonElement>('[data-testid="m-capture"]')!.click();
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="m-list-error"]')!.textContent).toContain('n’a pas répondu');
    expect(el.querySelectorAll('[data-testid="m-row"]')[0].textContent).toContain('Acceptée');
  }));

  it('CFL-70 : capture non confirmée par la banque → pas de faux message de succès', fakeAsync(() => {
    spyOn(api, 'capture').and.returnValue(of(api.pageResult.content[0])); // reste AUTORISEE
    login();
    el.querySelector<HTMLButtonElement>('[data-testid="m-capture"]')!.click();
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="m-capture-ok"]')).toBeNull();
    expect(el.querySelector('[data-testid="m-list-error"]')!.textContent).toContain('pas confirmé');
  }));

  it('numéro de téléphone saisi avec des espaces : accepté', fakeAsync(() => {
    type('m-phone', '06 22 33 44 55');
    type('m-password', 'Secret1234');
    el.querySelector<HTMLButtonElement>('[data-testid="m-login"]')!.click();
    tick();
    expect(api.calls.length).toBe(1);
  }));

  it('CFL-70 : transaction plus capturable (409) → message clair', fakeAsync(() => {
    api.captureError = 'CONFLICT';
    login();
    el.querySelector<HTMLButtonElement>('[data-testid="m-capture"]')!.click();
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="m-list-error"]')!.textContent).toContain('ne peut plus être capturée');
  }));

  // --- CFL-58 : annulation et remboursement ---

  function button(id: string): HTMLButtonElement {
    return el.querySelector<HTMLButtonElement>(`[data-testid="${id}"]`)!;
  }

  function press(id: string): void {
    button(id).click();
    fixture.detectChanges();
  }

  /** Tape le montant et le valide : on arrive au chèque à relire. */
  function writeRefund(amount: string): void {
    press('m-refund');
    type('m-refund-amount', amount);
    fixture.detectChanges();
    press('m-refund-next');
  }

  it('annule seulement après confirmation', fakeAsync(() => {
    login();
    press('m-cancel');
    expect(api.cancelled).toEqual([]);
    expect(button('cheque-words').textContent).toContain('cent vingt dirhams');
    press('m-cancel-keep');
    expect(api.cancelled).toEqual([]);
    expect(button('m-cancel-yes')).toBeNull();

    press('m-cancel');
    press('m-cancel-yes');
    expect(api.cancelled).toEqual(['t1']);
    expect(el.textContent).toContain('Transaction CMD-3 annulée.');
    expect(button('m-cancel')).toBeNull();
  }));

  it('160 tapé au lieu de 150 : le montant se relit en lettres et se corrige avant de partir', fakeAsync(() => {
    Object.assign(api.pageResult.content[0], { status: 'CAPTUREE', amountCents: 20000, capturedAmountCents: 20000 });
    login();
    writeRefund('160');
    expect(api.refunds).toEqual([]);
    expect(button('cheque-words').textContent).toContain('cent soixante dirhams');
    expect(button('m-refund-kept').textContent).toContain('40,00');
    expect(document.activeElement).toBe(button('m-refund-edit')); // Entrée tapée deux fois n'envoie rien

    press('m-refund-edit');
    expect((button('m-refund-amount') as unknown as HTMLInputElement).value).toBe('160');
    type('m-refund-amount', '150');
    fixture.detectChanges();
    press('m-refund-next');
    expect(button('cheque-words').textContent).toContain('cent cinquante dirhams');
    press('m-refund-send');
    expect(api.refunds.map((r) => r.amountCents)).toEqual([15000]);
    expect(button('m-refund-send')).toBeNull();
  }));

  it('sans réponse, renvoie le même remboursement (même identifiant, même montant)', fakeAsync(() => {
    Object.assign(api.pageResult.content[0], { status: 'CAPTUREE', capturedAmountCents: 12000 });
    login();
    writeRefund('50,5');
    api.refundError = 'UNAVAILABLE';
    press('m-refund-send');
    expect(button('m-refund-error').textContent).toContain('pas de réponse');
    expect(button('m-refund-edit')).toBeNull(); // déjà parti : le montant ne change plus
    api.refundError = null;
    press('m-refund-send');

    expect(api.refunds.length).toBe(2);
    expect(api.refunds[0].amountCents).toBe(5050);
    expect(api.refunds[1]).toEqual(api.refunds[0]);
    expect(button('m-refunded').textContent).toContain('50,50');
  }));

  it('refuse un montant supérieur au reste remboursable', fakeAsync(() => {
    Object.assign(api.pageResult.content[0], { status: 'CAPTUREE', capturedAmountCents: 12000, refundedAmountCents: 5000 });
    login();
    writeRefund('70,01');
    expect(button('m-refund-invalid').textContent).toContain('Montant invalide');
    expect(button('m-refund-send')).toBeNull();
    press('m-refund-all');
    press('m-refund-next');
    press('m-refund-send');
    expect(api.refunds.map((r) => r.amountCents)).toEqual([7000]);
  }));

  it('reprend un remboursement resté sans réponse après rechargement', fakeAsync(() => {
    Object.assign(api.pageResult.content[0], {
      status: 'CAPTUREE', capturedAmountCents: 12000, pendingRefundId: 'r-1', pendingRefundAmountCents: 3000,
    });
    login();
    press('m-refund');
    press('m-refund-send');
    expect(api.refunds).toEqual([{ refundId: 'r-1', amountCents: 3000 }]);
  }));

  it('rouvrir la fenêtre après une réponse perdue reprend le même remboursement', fakeAsync(() => {
    Object.assign(api.pageResult.content[0], { status: 'CAPTUREE', capturedAmountCents: 12000 });
    login();
    writeRefund('50,00');
    api.refundError = 'NETWORK';
    press('m-refund-send');
    api.refundError = null;
    el.querySelector('dialog')!.dispatchEvent(new Event('cancel', { cancelable: true })); // touche Échap
    fixture.detectChanges();
    expect(button('m-refund-send')).toBeNull();
    press('m-refund');
    press('m-refund-send');
    expect(api.refunds.length).toBe(2);
    expect(api.refunds[1]).toEqual(api.refunds[0]);
  }));
});
