/**
 * Build de production (déploiement sur l'environnement commun) : appels réels
 * à merchant-service via la Gateway, derrière Nginx (/api → gateway).
 */
export const environment = {
  useMock: false,
  apiBaseUrl: '/api',
  merchantId: 'M-0001',
  merchantName: 'Souk du Mellah',
  bankUrl: '/banque/' as string | null, // Atlas Banque (cartati-issuer/cardholder-front), publiée par le Nginx de la VM
  httpTimeoutMs: 10_000, // contrat A → B : 8 s côté merchant-service, marge pour le front
  pendingPollIntervalMs: 2_000,
  pendingPollMaxAttempts: 5,
};
