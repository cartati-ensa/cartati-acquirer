import { TestBed, fakeAsync, tick } from '@angular/core/testing';
import { AuthApi } from './auth-api';
import { AuthError } from './auth.models';
import { AuthService } from './auth.service';
import { MockAuthApi } from './mock-auth-api';

describe('AuthService', () => {
  let auth: AuthService;

  beforeEach(() => {
    localStorage.removeItem('cartati.shop.session');
    TestBed.configureTestingModule({ providers: [{ provide: AuthApi, useValue: new MockAuthApi(0) }] });
    auth = TestBed.inject(AuthService);
  });

  afterEach(() => localStorage.removeItem('cartati.shop.session'));

  it('inscription : ouvre la session et la garde sans mot de passe', fakeAsync(() => {
    auth.register({ fullName: 'Sara Alami', email: 'Sara@Example.com', password: 'motdepasse1' }).subscribe();
    tick();
    expect(auth.isLoggedIn()).toBeTrue();
    expect(auth.firstName()).toBe('Sara');
    const stored = localStorage.getItem('cartati.shop.session')!;
    expect(stored).toContain('sara@example.com');
    expect(stored).not.toContain('motdepasse1');
  }));

  it('connexion refusée : message clair, pas de session', fakeAsync(() => {
    let error: unknown;
    auth.login({ email: 'demo@cartati.ma', password: 'faux' }).subscribe({ error: (e) => (error = e) });
    tick();
    expect(error instanceof AuthError && error.code).toBe('INVALID_CREDENTIALS');
    expect(auth.isLoggedIn()).toBeFalse();
  }));

  it('déconnexion : oublie la session', fakeAsync(() => {
    auth.login({ email: 'demo@cartati.ma', password: 'demo1234' }).subscribe();
    tick();
    auth.logout().subscribe();
    tick();
    expect(auth.isLoggedIn()).toBeFalse();
    expect(localStorage.getItem('cartati.shop.session')).toBeNull();
  }));
});
