import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from './auth.service';

/**
 * Ajoute le JWT du client aux appels de la boutique (paiement et compte), jamais ailleurs.
 * Un 401 sur ces routes efface la session locale.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const token = auth.token();
  const base = environment.apiBaseUrl;
  // Pas de jeton pour s'inscrire ou se connecter, ni vers un autre service
  const authEntry = req.url === `${base}/shop/auth/login` || req.url === `${base}/shop/auth/register`;
  const shopCall = !authEntry && (req.url.startsWith(`${base}/shop/`) || req.url.startsWith(`${base}/transactions`));
  if (!token || !shopCall) {
    return next(req);
  }
  return next(req.clone({ setHeaders: { Authorization: `Bearer ${token}` } })).pipe(
    catchError((err) => {
      if (err instanceof HttpErrorResponse && err.status === 401) {
        auth.forget();
      }
      return throwError(() => err);
    }),
  );
};
