# merchant-front — Boutique démo et page de paiement (CFL-36)

Angular 20 (standalone, signals). Équipe A.

## Lancer
```bash
npm install
npm start            # http://localhost:4200 (proxy /api → Gateway http://localhost:8080)
npm run test:ci      # tests unitaires, Chrome sans interface (Jenkins)
npm run build        # dist/merchant-front/browser
```
Node 20.19+ ou 22.12+ requis.

## Mode démo (`npm start`) et mode réel (`npm run build`)
`npm start` utilise `environment.ts` → `useMock: true` : l'API de paiement est simulée dans le navigateur
avec les mêmes statuts et codes de refus que les contrats (CFL-23). Cartes de test (expiration 12/30, CVV 123) :

| Carte | Scénario |
|-------|----------|
| 4000 0000 0000 0010 | Accepté |
| 4000 0000 0000 0028 | OTP demandé — code `123456` (3 essais) |
| 4000 0000 0000 0036 | Refusé `SOLDE_INSUFFISANT` |
| 4000 0000 0000 0044 | Refusé `CARTE_BLOQUEE` |
| 4000 0000 0000 0051 | Banque lente : en attente, puis `ANNULEE` + `BANQUE_INDISPONIBLE` |
| CVV `000` | Refusé `SUSPICION_FRAUDE` |

`npm run build` (déploiement) utilise `environment.prod.ts` → `useMock: false` : appels réels à merchant-service via la Gateway (`/api`). Pour tester l'API réelle en local, passer `useMock` à `false` dans `environment.ts` (proxy `/api` → `http://localhost:8080`).

## API de merchant-service
| Appel | Rôle |
|-------|------|
| `POST /api/transactions` | crée la transaction et l'envoie au switch (corps : `merchantId`, `orderReference`, `amountCents`, `currency`, `cardNumber`, `expiryMonth`, `expiryYear` sur 4 chiffres, `cvv`) ; 503 `SWITCH_UNAVAILABLE` si le switch ne répond pas |
| `POST /api/transactions/{id}/otp` | `{ "otp": "123456" }` |
| `GET /api/transactions/{id}` | état courant (après un timeout) |

Réponse : `transactionId`, `status`, `refusalCode`, `otpRequired`, `authorizationCode`, `maskedPan`, `amountCents`. 404 `TRANSACTION_NOT_FOUND`, 409 `INVALID_STATE` (OTP non attendu).

## Comptes clients
Le paiement exige un compte boutique (`/connexion`, `/inscription`) ; la page « Mes commandes » liste les paiements du client.
En mode démo, les comptes restent en mémoire ; compte prêt : `demo@cartati.ma` / `demo1234`.
Le JWT (1 h) est ajouté par `authInterceptor` aux seuls appels `/api/shop/*` et `/api/transactions*`,
jamais à la connexion ni à l'inscription ; une session expirée ou refusée (401) est oubliée.
L'image Nginx envoie une CSP stricte et les en-têtes de sécurité (`security-headers.conf`) ; le CSS critique
n'est pas mis en ligne au build, car il ajouterait un `onload` interdit par la CSP.

## Règles respectées
- Montants en **centimes** partout ; la conversion en dirhams ne sert qu'à l'affichage.
- PAN validé par **Luhn**, jamais stocké ni journalisé ; le formulaire est vidé dès l'envoi ; à l'écran : `**** **** **** 1234`.
- **Jamais « accepté » par défaut** : sans réponse, le paiement reste « en attente » puis l'état est interrogé
  (toutes les 2 s, 5 fois), comme le prévoit le contrat A → B.
- **Idempotence** : un nouvel essai de la même commande réutilise le même `orderReference` → pas de double débit.
