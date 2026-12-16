import { Observable, delay, of, throwError } from 'rxjs';
import { MOCK_LEDGER } from '../mock-payment-api';
import { AuthApi } from './auth-api';
import { AuthError, Customer, LoginRequest, Order, RegisterRequest, Session } from './auth.models';

/** Mode démo : comptes gardés en mémoire (perdus au rechargement). Compte prêt : demo@cartati.ma / demo1234. */
export class MockAuthApi extends AuthApi {
  private readonly accounts = new Map<string, { customer: Customer; password: string }>([
    ['demo@cartati.ma', { customer: { id: 'demo', fullName: 'Client Démo', email: 'demo@cartati.ma' }, password: 'demo1234' }],
  ]);

  private readonly failures = new Map<string, number>();

  constructor(private readonly latencyMs = 400) {
    super();
  }

  register(req: RegisterRequest): Observable<Session> {
    const email = req.email.trim().toLowerCase();
    if (this.accounts.has(email)) {
      return this.fail(new AuthError('EMAIL_ALREADY_USED', 'Un compte existe déjà avec cette adresse e-mail. Connectez-vous.'));
    }
    const customer: Customer = { id: crypto.randomUUID(), fullName: req.fullName.trim(), email };
    this.accounts.set(email, { customer, password: req.password });
    return this.reply(session(customer));
  }

  login(req: LoginRequest): Observable<Session> {
    const email = req.email.trim().toLowerCase();
    const account = this.accounts.get(email);
    // Même règle que merchant-service : 5 échecs bloquent le compte
    if ((this.failures.get(email) ?? 0) >= 5) {
      return this.fail(new AuthError('ACCOUNT_LOCKED', 'Trop de tentatives : votre compte est bloqué 15 minutes. Réessayez plus tard.'));
    }
    if (!account || account.password !== req.password) {
      this.failures.set(email, (this.failures.get(email) ?? 0) + 1);
      return this.fail(new AuthError('INVALID_CREDENTIALS', 'E-mail ou mot de passe incorrect.'));
    }
    this.failures.delete(email);
    return this.reply(session(account.customer));
  }

  logout(): Observable<void> {
    return this.reply(undefined);
  }

  me(): Observable<Customer> {
    return this.fail(new AuthError('UNAUTHENTICATED', 'Votre session a expiré. Connectez-vous à nouveau.'));
  }

  orders(): Observable<Order[]> {
    return this.reply([...MOCK_LEDGER].reverse());
  }

  private reply<T>(value: T): Observable<T> {
    return of(value).pipe(delay(this.latencyMs));
  }

  private fail(error: AuthError): Observable<never> {
    return throwError(() => error).pipe(delay(this.latencyMs));
  }
}

function session(customer: Customer): Session {
  return { token: `mock-${customer.id}`, expiresAt: new Date(Date.now() + 3_600_000).toISOString(), customer };
}
