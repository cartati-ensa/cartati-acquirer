import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';
import { MerchantApi } from '../../core/merchant-api';
import { DailyStatement } from '../../core/merchant-space.models';
import { Statement } from './statement';

const sample: DailyStatement = {
  merchantId: 'M-0001', date: '2026-12-20', currency: 'MAD',
  totals: [
    { status: 'AUTORISEE', count: 1, amountCents: 1010, refundedCents: 0 },
    { status: 'CAPTUREE', count: 2, amountCents: 5020, refundedCents: 1005 },
  ],
  capturedCents: 5020, refundedCents: 1005, netCents: 4015,
};

describe('Relevé journalier (CFL-59)', () => {
  let fixture: ComponentFixture<Statement>;
  let el: HTMLElement;
  let api: jasmine.SpyObj<MerchantApi>;

  beforeEach(() => {
    api = jasmine.createSpyObj('MerchantApi', ['dailyStatement', 'dailyStatementCsv']);
    api.dailyStatement.and.returnValue(of(sample));
    TestBed.configureTestingModule({ imports: [Statement], providers: [{ provide: MerchantApi, useValue: api }] });
    fixture = TestBed.createComponent(Statement);
    fixture.componentRef.setInput('token', 'jwt');
    el = fixture.nativeElement;
  });

  const get = <T extends HTMLElement>(id: string) => el.querySelector<T>(`[data-testid="${id}"]`)!;

  it('ouvre le relevé du jour (UTC) avec les totaux par statut', () => {
    fixture.detectChanges();
    expect(api.dailyStatement).toHaveBeenCalledOnceWith('jwt', new Date().toISOString().slice(0, 10));
    expect(get('s-net').textContent).toContain('40,15');
    expect(el.querySelectorAll('tbody tr').length).toBe(2);
    expect(get('s-table').textContent).toContain('Capturée');
  });

  it('change de jour', () => {
    fixture.detectChanges();
    const input = get<HTMLInputElement>('s-date');
    input.value = '2026-12-20';
    input.dispatchEvent(new Event('input'));
    get<HTMLButtonElement>('s-show').click();
    expect(api.dailyStatement.calls.mostRecent().args).toEqual(['jwt', '2026-12-20']);
  });

  it('télécharge le CSV du relevé affiché', () => {
    api.dailyStatementCsv.and.returnValue(of(new Blob(['x'])));
    let name = '';
    spyOn(HTMLAnchorElement.prototype, 'click').and.callFake(function (this: HTMLAnchorElement) { name = this.download; });
    fixture.detectChanges();
    get<HTMLButtonElement>('s-csv').click();
    expect(api.dailyStatementCsv).toHaveBeenCalledOnceWith('jwt', '2026-12-20');
    expect(name).toBe('releve-2026-12-20.csv');
  });

  it('télécharge le relevé affiché en PDF', async () => {
    const saved = new Promise<string>((resolve) => {
      spyOn(HTMLAnchorElement.prototype, 'click').and.callFake(function (this: HTMLAnchorElement) { resolve(this.download); });
    });
    fixture.detectChanges();
    get<HTMLButtonElement>('s-pdf').click();
    expect(await saved).toBe('releve-2026-12-20.pdf');
  });

  it('PDF impossible (police non chargée) : message, et les boutons restent utilisables', async () => {
    spyOn(window, 'fetch').and.resolveTo(new Response(null, { status: 404 }));
    fixture.detectChanges();
    get<HTMLButtonElement>('s-pdf').click();
    while (!get('s-error')) {
      await new Promise((resolve) => setTimeout(resolve, 20));
      fixture.detectChanges();
    }
    expect(get('s-error').textContent).toContain('Export impossible');
    expect(get<HTMLButtonElement>('s-pdf').disabled).toBeFalse();
  });

  it('session expirée : prévient l’espace commerçant ; autre erreur : message', () => {
    let expired = 0;
    fixture.componentInstance.expired.subscribe(() => expired++);
    api.dailyStatement.and.returnValue(throwError(() => 'UNAUTHORIZED'));
    fixture.detectChanges();
    expect(expired).toBe(1);

    api.dailyStatement.and.returnValue(throwError(() => 'NETWORK'));
    get<HTMLButtonElement>('s-show').click();
    fixture.detectChanges();
    expect(expired).toBe(1);
    expect(get('s-error').textContent).toContain('Impossible de charger le relevé');
  });
});
