/**
 * Développement (ng serve) : useMock = true, l'API de paiement est simulée dans le navigateur (cartes de test).
 * Le build de production (npm run build) utilise environment.prod.ts : appels réels (useMock = false).
 * Pour tester l'API réelle en local : useMock = false, appels via la Gateway (/api → http://localhost:8080 en dev, voir proxy.conf.json).
 */
export const environment = {
  useMock: true,
  apiBaseUrl: '/api',
  merchantId: 'M-0001',
  merchantName: 'Souk du Mellah',
  bankUrl: null as string | null, // pas d'application bancaire en mode démo
  httpTimeoutMs: 10_000, // contrat A → B : 8 s côté merchant-service, marge pour le front
  pendingPollIntervalMs: 2_000,
  pendingPollMaxAttempts: 5,
};
