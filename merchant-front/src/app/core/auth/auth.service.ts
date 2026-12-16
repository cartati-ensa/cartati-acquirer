import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, finalize, tap } from 'rxjs';
import { AuthApi } from './auth-api';
import { Customer, LoginRequest, RegisterRequest, Session } from './auth.models';

const STORAGE_KEY = 'cartati.shop.session';

/**
 * Session du client de la boutique : JWT d'une heure, conservé dans le navigateur avec sa date d'expiration
 * (jamais la carte ni le mot de passe). La CSP de nginx limite le risque XSS sur ce stockage.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly api = inject(AuthApi);
  private readonly session = signal<Session | null>(readStoredSession());

  readonly customer = computed<Customer | null>(() => this.session()?.customer ?? null);
  readonly isLoggedIn = computed(() => this.session() !== null);
  readonly firstName = computed(() => this.customer()?.fullName.split(' ')[0] ?? '');

  /** Jeton encore valide, sinon null (la session expirée est oubliée). */
  token(): string | null {
    const session = this.session();
    if (session && isExpired(session)) {
      this.store(null);
      return null;
    }
    return session?.token ?? null;
  }

  register(request: RegisterRequest): Observable<Session> {
    return this.api.register(request).pipe(tap((s) => this.store(s)));
  }

  login(request: LoginRequest): Observable<Session> {
    return this.api.login(request).pipe(tap((s) => this.store(s)));
  }

  logout(): Observable<void> {
    return this.api.logout().pipe(finalize(() => this.store(null)));
  }

  /** Jeton refusé par le serveur (expiré, révoqué) : on oublie la session locale. */
  forget(): void {
    this.store(null);
  }

  private store(session: Session | null): void {
    this.session.set(session);
    try {
      if (session) {
        localStorage.setItem(STORAGE_KEY, JSON.stringify(session));
      } else {
        localStorage.removeItem(STORAGE_KEY);
      }
    } catch {
      // stockage indisponible (navigation privée) : la session reste en mémoire
    }
  }
}

function readStoredSession(): Session | null {
  try {
    const raw = localStorage.getItem(STORAGE_KEY);
    const parsed = raw ? (JSON.parse(raw) as Session) : null;
    if (!parsed?.token || !parsed.customer || isExpired(parsed)) {
      localStorage.removeItem(STORAGE_KEY);
      return null;
    }
    return parsed;
  } catch {
    return null;
  }
}

export function isExpired(session: Session, now = Date.now()): boolean {
  const expiresAt = Date.parse(session.expiresAt);
  return Number.isNaN(expiresAt) || expiresAt <= now;
}
