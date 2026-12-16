import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthApi } from '../../core/auth/auth-api';
import { MockAuthApi } from '../../core/auth/mock-auth-api';
import { Login, safeReturnUrl } from './login';

describe('Login', () => {
  beforeEach(() => localStorage.removeItem('cartati.shop.session'));
  afterEach(() => localStorage.removeItem('cartati.shop.session'));

  it('affiche l’erreur quand le mot de passe est faux', fakeAsync(() => {
    TestBed.configureTestingModule({
      imports: [Login],
      providers: [provideRouter([]), { provide: AuthApi, useValue: new MockAuthApi(0) }],
    });
    const fixture = TestBed.createComponent(Login);
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    const set = (id: string, v: string) => {
      const input = el.querySelector<HTMLInputElement>(`[data-testid="${id}"]`)!;
      input.value = v;
      input.dispatchEvent(new Event('input'));
    };
    set('login-email', 'demo@cartati.ma');
    set('login-password', 'faux');
    el.querySelector<HTMLButtonElement>('[data-testid="login-submit"]')!.click();
    tick();
    fixture.detectChanges();
    expect(el.querySelector('[data-testid="login-error"]')?.textContent).toContain('incorrect');
  }));

  it('n’accepte que des chemins internes comme page de retour', () => {
    expect(safeReturnUrl('/paiement')).toBe('/paiement');
    expect(safeReturnUrl('https://evil.example')).toBe('/');
    expect(safeReturnUrl('//evil.example')).toBe('/');
    expect(safeReturnUrl(null)).toBe('/');
  });
});
