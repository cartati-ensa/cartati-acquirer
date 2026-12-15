import { ApplicationConfig, provideBrowserGlobalErrorListeners, provideZoneChangeDetection } from '@angular/core';
import { provideHttpClient } from '@angular/common/http';
import { provideRouter } from '@angular/router';
import { environment } from '../environments/environment';
import { HttpPaymentApi } from './core/http-payment-api';
import { MockPaymentApi } from './core/mock-payment-api';
import { PaymentApi } from './core/payment-api';
import { routes } from './app.routes';

export const appConfig: ApplicationConfig = {
  providers: [
    provideBrowserGlobalErrorListeners(),
    provideZoneChangeDetection({ eventCoalescing: true }),
    provideRouter(routes),
    provideHttpClient(),
    // Mock tant que CFL-35 n'est pas mergé ; passer useMock à false pour appeler la Gateway
    { provide: PaymentApi, useFactory: () => (environment.useMock ? new MockPaymentApi() : new HttpPaymentApi()) },
  ],
};
