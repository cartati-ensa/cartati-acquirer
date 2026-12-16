import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthApi } from './auth-api';
import { authInterceptor } from './auth.interceptor';
import { MockAuthApi } from './mock-auth-api';

describe('authInterceptor', () => {
  let http: HttpClient;
  let backend: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem(
      'cartati.shop.session',
      JSON.stringify({ token: 'jwt-1', expiresAt: new Date(Date.now() + 60_000).toISOString(), customer: { id: '1', fullName: 'A B', email: 'a@b.c' } }),
    );
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([authInterceptor])),
        provideHttpClientTesting(),
        { provide: AuthApi, useValue: new MockAuthApi(0) },
      ],
    });
    http = TestBed.inject(HttpClient);
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => localStorage.removeItem('cartati.shop.session'));

  it('ajoute le JWT aux appels de la boutique', () => {
    http.get('/api/shop/orders').subscribe();
    http.post('/api/transactions', {}).subscribe();
    expect(backend.expectOne('/api/shop/orders').request.headers.get('Authorization')).toBe('Bearer jwt-1');
    expect(backend.expectOne('/api/transactions').request.headers.get('Authorization')).toBe('Bearer jwt-1');
  });

  it('ne l’envoie ni à la connexion, ni à l’inscription, ni aux autres services', () => {
    http.post('/api/shop/auth/login', {}).subscribe();
    http.post('/api/shop/auth/register', {}).subscribe();
    http.get('/api/users/me').subscribe();
    expect(backend.expectOne('/api/shop/auth/login').request.headers.has('Authorization')).toBeFalse();
    expect(backend.expectOne('/api/shop/auth/register').request.headers.has('Authorization')).toBeFalse();
    expect(backend.expectOne('/api/users/me').request.headers.has('Authorization')).toBeFalse();
  });
});
