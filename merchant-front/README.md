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

## Mode démo (par défaut)
`src/environments/environment.ts` → `useMock: true` : l'API de paiement est simulée dans le navigateur
avec les mêmes statuts et codes de refus que les contrats (CFL-23). Cartes de test (expiration 12/30, CVV 123) :

| Carte | Scénario |
|-------|----------|
| 4000 0000 0000 0010 | Accepté |
| 4000 0000 0000 0028 | OTP demandé — code `123456` (3 essais) |
| 4000 0000 0000 0036 | Refusé `SOLDE_INSUFFISANT` |
| 4000 0000 0000 0044 | Refusé `CARTE_BLOQUEE` |
| 4000 0000 0000 0051 | Banque lente : en attente, puis `ANNULEE` + `BANQUE_INDISPONIBLE` |
| CVV `000` | Refusé `SUSPICION_FRAUDE` |

Quand CFL-35 est mergé : `useMock: false` → appels réels via la Gateway.

## API attendue de merchant-service (à confirmer dans CFL-35)
| Appel | Rôle |
|-------|------|
| `POST /api/transactions` | crée la transaction et l'envoie au switch (corps : `merchantId`, `orderReference`, `amountCents`, `currency`, `cardNumber`, `expiryMonth`, `expiryYear`, `cvv`) |
| `POST /api/transactions/{id}/otp` | `{ "otp": "123456" }` |
| `GET /api/transactions/{id}` | état courant (après un timeout) |

Réponse : `transactionId`, `status`, `declineCode` (ou `refusalCode`), `otpRequired`, `authorizationCode`, `maskedPan`, `amountCents`.

## Règles respectées
- Montants en **centimes** partout ; la conversion en dirhams ne sert qu'à l'affichage.
- PAN validé par **Luhn**, jamais stocké ni journalisé ; le formulaire est vidé dès l'envoi ; à l'écran : `**** **** **** 1234`.
- **Jamais « accepté » par défaut** : sans réponse, le paiement reste « en attente » puis l'état est interrogé
  (toutes les 2 s, 5 fois), comme le prévoit le contrat A → B.
- **Idempotence** : un nouvel essai de la même commande réutilise le même `orderReference` → pas de double débit.
