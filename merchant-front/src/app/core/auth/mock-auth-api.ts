import { Observable, delay, of, throwError } from 'rxjs';
import { MOCK_LEDGER } from '../mock-payment-api';
import { AuthApi } from './auth-api';
import { AuthError, Customer, LoginRequest, Order, RegisterRequest, Session } from './auth.models';

/** Mode démo : comptes gardés en mémoire (perdus au rechargement). Compte prêt : demo@cartati.ma / demo1234. */
export class MockAuthApi extends AuthApi {
  private readonly accounts = new Map<string, { customer: Customer; password: string }>([
    ['demo@cartati.ma', { customer: { id: 'demo', fullName: 'Client Démo', email: 'demo@cartati.ma' }, password: 'demo1234' }],
  ]);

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
    return this.reply({ token: `mock-${customer.id}`, customer });
  }

  login(req: LoginRequest): Observable<Session> {
    const account = this.accounts.get(req.email.trim().toLowerCase());
    if (!account || account.password !== req.password) {
      return this.fail(new AuthError('INVALID_CREDENTIALS', 'E-mail ou mot de passe incorrect.'));
    }
    return this.reply({ token: `mock-${account.customer.id}`, customer: account.customer });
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
