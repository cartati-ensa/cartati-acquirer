import { registerLocaleData } from '@angular/common';
import localeFr from '@angular/common/locales/fr';
import { ApplicationConfig, LOCALE_ID, provideBrowserGlobalErrorListeners, provideZoneChangeDetection } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { environment } from '../environments/environment';
import { HttpPaymentApi } from './core/http-payment-api';
import { MockPaymentApi } from './core/mock-payment-api';
import { PaymentApi } from './core/payment-api';
import { routes } from './app.routes';

registerLocaleData(localeFr);

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(routes),
    { provide: LOCALE_ID, useValue: 'fr' },
    provideHttpClient(),
    // useMock (environment.ts) : simulation dans le navigateur ; build de prod : appels réels via la Gateway
    { provide: PaymentApi, useFactory: () => (environment.useMock ? new MockPaymentApi() : new HttpPaymentApi()) },
  ],
};
