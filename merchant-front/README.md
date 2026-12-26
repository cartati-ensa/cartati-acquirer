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

## Relevé journalier en PDF (CFL-59)
Espace commerçant, onglet « Relevé » : « Télécharger en PDF » crée une page A4 aux couleurs de la boutique
(`src/app/core/statement-pdf.ts`). Les montants sont ceux envoyés par le serveur, rien n'est recalculé. En mode
démo, le PDF porte la mention « Mode démo ».

- **jsPDF** (licence MIT) n'est chargé qu'au clic. Ses modules HTML/SVG, inutilisés, sont exclus du build par
  `externalDependencies` dans `angular.json` : ne pas retirer cette ligne.
- **Polices** : `public/fonts/` contient celles du site en TTF, car jsPDF ne lit pas le WOFF2 (licence OFL, fournie
  dans le même dossier).
- **Couleurs** : recopiées de `src/styles.scss` ; si le thème change, mettre aussi à jour `statement-pdf.ts`.

## Sécurité
L'image Nginx envoie une CSP stricte et les en-têtes de sécurité (`security-headers.conf`) ; le CSS critique
n'est pas mis en ligne au build, car il ajouterait un `onload` interdit par la CSP.

## Ce que le navigateur retient
| Clé | Où | Contenu |
|-----|----|---------|
| `souk.panier.v1` | localStorage | identifiants et quantités ; les prix sont toujours relus dans le catalogue |
| `souk.paiement.v1` | sessionStorage | paiement pas encore décidé : référence, transaction, 4 derniers chiffres |
| `souk.commandes.v1` | localStorage | 20 dernières commandes acceptées ou en attente, page « Commandes » |

Jamais de numéro de carte complet, de date d'expiration, de CVV, d'OTP ni de JWT.

**Actualiser la page pendant un paiement** : la boutique redemande l'état de la transaction, elle ne la
relance pas. Si le serveur n'avait pas encore répondu, le nouvel essai garde le même `orderReference` et le
même montant : pas de double débit. Une autre carte sur cette commande est refusée (409) ; le client peut
alors ouvrir une nouvelle commande.

## Règles respectées
- Montants en **centimes** partout ; la conversion en dirhams ne sert qu'à l'affichage.
- PAN validé par **Luhn**, jamais stocké ni journalisé ; le formulaire est vidé dès l'envoi ; à l'écran : `**** **** **** 1234`.
- **Jamais « accepté » par défaut** : sans réponse, le paiement reste « en attente » puis l'état est interrogé
  (toutes les 2 s, 5 fois), comme le prévoit le contrat A → B.
- **Idempotence** : un nouvel essai de la même commande réutilise le même `orderReference` → pas de double débit.
