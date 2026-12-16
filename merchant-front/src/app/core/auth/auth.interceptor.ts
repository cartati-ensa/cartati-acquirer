import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { environment } from '../../../environments/environment';
import { AuthService } from './auth.service';

/**
 * Ajoute le jeton du client aux appels de la boutique (paiement et compte), jamais ailleurs.
 * Un 401 sur ces routes efface la session locale.
 */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  const auth = inject(AuthService);
  const token = auth.token();
  const shopCall =
    req.url.startsWith(`${environment.apiBaseUrl}/shop/`) || req.url.startsWith(`${environment.apiBaseUrl}/transactions`);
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
