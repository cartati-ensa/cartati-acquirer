import { TestBed } from '@angular/core/testing';
import { Router, UrlTree, provideRouter } from '@angular/router';
import { AuthApi } from './auth-api';
import { authGuard } from './auth.guard';
import { MockAuthApi } from './mock-auth-api';

describe('authGuard', () => {
  beforeEach(() => {
    localStorage.removeItem('cartati.shop.session');
    TestBed.configureTestingModule({
      providers: [provideRouter([]), { provide: AuthApi, useValue: new MockAuthApi(0) }],
    });
  });

  it('client non connecté : renvoie vers la connexion avec la page de retour', () => {
    const result = TestBed.runInInjectionContext(() => authGuard({} as never, { url: '/paiement' } as never));
    expect(result instanceof UrlTree).toBeTrue();
    expect(TestBed.inject(Router).serializeUrl(result as UrlTree)).toBe('/connexion?retour=%2Fpaiement');
  });
});
