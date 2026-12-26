# cartati-acquirer

**Équipe A (Commerçant)** — Bahae, Tifawt
Projet SOA CARTATI · Jira : clé **CFL** · board « CFL – Équipe A (Commerçant) »

## Modules
| Dossier | Port | Rôle |
|---------|------|------|
| `socle/` | 8761 / 8080 / 8081 | Socle du prof : discovery, gateway, user-service (ne pas restructurer) |
| `merchant-service/` | 8082 | Transactions commerçant, appel au switch |
| `merchant-front/` | 4200 (dev) / 8080 (image) | Angular : boutique démo, terminal QR, back-office |
| `deploy/` | — | Déploiement sur la VM OCI `cartati-vm` (CFL-29) |

Le socle garde son propre `pom.xml` : `cd socle && mvn clean install`.

## Lancer en local
```bash
cp .env.example .env          # puis remplir les mots de passe
docker compose up -d          # Postgres
mvn clean install
mvn -pl <module> spring-boot:run
```
Eureka (dépôt `cartati-acquirer/socle`) doit tourner sur 8761.

## Intégration continue (CFL-27)
- **Jenkins : https://cartati-ensa.duckdns.org/jenkins/** (un compte par membre, demander à Malika)
- Chaque push et chaque PR lance : build + tests de `merchant-service`, du `socle` et de `merchant-front`.
- Le check GitHub **`continuous-integration/jenkins/pr-head`** est obligatoire : une PR rouge ne peut pas être mergée.
- Sur `main` : les 5 images ci-dessous sont publiées sur `ghcr.io/cartati-ensa/<image>` avec le tag `b<build>-<sha court>` et `latest`
  (credentials Jenkins : `registry-url`, `registry-credentials`).

## Images Docker (CFL-28)
Une image par service, multi-stage, utilisateur non root, `.dockerignore` qui exclut `.env`, `target/` et `node_modules/`.

```bash
# merchant-service : contexte = racine du dépôt
docker build -f merchant-service/Dockerfile -t merchant-service:local .
# socle : contexte = socle/
docker build -f socle/discovery-service/Dockerfile -t discovery-service:local socle
docker build -f socle/gateway-service/Dockerfile   -t gateway-service:local   socle
docker build -f socle/user-service/Dockerfile      -t user-service:local      socle
# boutique Angular (Nginx, port 8080) : contexte = merchant-front/
docker build -t merchant-front:local merchant-front
```

## Déploiement (CFL-29)
Déploiement **centralisé** sur la VM : un seul Docker Compose (`/opt/cartati/docker-compose.yml`) pour les
trois équipes. À chaque build de `main`, Jenkins pousse les images sur GHCR puis lance
`/opt/cartati/deploy/deploy.sh acquirer <tag>`. Boutique et API : https://cartati-ensa.duckdns.org/ et `/api/`.
Détails, vérification et retour arrière : [deploy/README.md](deploy/README.md).

## Espace commerçant (CFL-57)
`https://cartati-ensa.duckdns.org/commercant` : un utilisateur du socle au rôle **MERCHANT** (créé par un
ADMIN) voit les transactions de **son** commerçant, paginées, filtrables par statut et par dates (UTC),
cartes masquées.

| Méthode | Chemin | Accès |
|---|---|---|
| `GET` | `/api/transactions?status=&from=AAAA-MM-JJ&to=AAAA-MM-JJ&page=0&size=20` | JWT MERCHANT (taille max 100) |
| `POST` | `/api/transactions/{id}/capture` (corps facultatif `{"amountCents": …}`) | JWT MERCHANT : capture d'une transaction de **son** commerçant (CFL-70) |
| `POST` | `/api/transactions/{id}/cancel` (sans corps) | JWT MERCHANT : annulation d'une transaction de **son** commerçant, avant capture (CFL-58) |
| `POST` | `/api/transactions/{id}/refunds` (corps `{"refundId": "<uuid>", "amountCents": …}`) | JWT MERCHANT : remboursement total ou partiel, après capture (CFL-58) |
| `GET` | `/api/transactions/daily-statement?date=AAAA-MM-JJ` | JWT MERCHANT : relevé journalier, totaux par statut en centimes (CFL-59) |
| `GET` | `/api/transactions/daily-statement.csv?date=AAAA-MM-JJ` | JWT MERCHANT : le même relevé en CSV (CFL-59) |
| `POST` | `/api/transactions/terminal` | JWT MERCHANT : paiement au terminal, canal `POS`, sans CVV ni code (CFL-37) |
| `POST` | `/api/transactions/terminal/qr` (corps `{orderReference, amountCents, token, cryptogram}`) | JWT MERCHANT : paiement par le QR code du téléphone, canal `MOBILE_WALLET` (CFL-37, format : [docs/qr-portefeuille.md](docs/qr-portefeuille.md)) |
| `PUT` | `/api/merchants/{merchantId}/users/{userId}` | JWT ADMIN : rattache un utilisateur MERCHANT à un commerçant |

**Espace Agence (CFL-72)**, écran `/banque/agence` d'Atlas Banque :

| Méthode | Chemin | Accès |
|---|---|---|
| `GET` | `/api/users/clients?q=` | JWT ADMIN ou AGENT : clients par nom ou téléphone (3 caractères minimum, 20 résultats) |
| `GET` | `/api/users?q=&role=&status=` | JWT ADMIN : liste paginée et filtrée |
| `PATCH` | `/api/users/{id}/block`, `/api/users/{id}/unblock` | JWT ADMIN ; un compte bloqué perd l'accès en 10 s environ |
| `POST` | `/api/users/{id}/reset-password` | JWT ADMIN : mot de passe provisoire, renvoyé une seule fois |

**Règle de capture (CFL-70)** : manuelle, par le commerçant, depuis l'espace commerçant (bouton « Capturer »
sur une transaction acceptée). Sans montant, tout le montant autorisé est capturé ; sinon entre 1 centime et
le montant autorisé (une seule capture, contrat A → B). Une transaction déjà capturée n'est jamais renvoyée au
switch (pas de double débit) ; si la banque ne répond pas, elle reste AUTORISEE et peut être recapturée.
Seules les transactions CAPTUREE partent dans la compensation du soir (CFL-61). La capture laisse le temps
d'annuler avant capture (CFL-58).

**Annulation et remboursement (CFL-58)** : annulation avant capture (EN_ATTENTE ou AUTORISEE → ANNULEE),
remboursement après. Les deux passent par le switch (A → B → C).
- **Annulation** : si la banque répond 409, l'état est relu avant d'afficher une erreur ; un paiement déjà annulé
  ou refusé est renvoyé tel quel.
- **Remboursement** : le cumul ne dépasse jamais le montant capturé (sinon 400 `INVALID_REFUND_AMOUNT`). La
  transaction reste CAPTUREE tant que tout n'est pas remboursé, puis passe à REMBOURSEE.
- **Pas de double remboursement** : `refundId` est généré par l'écran. Sans réponse de la banque, le
  remboursement reste « en cours » et doit être renvoyé avec le même `refundId` et le même montant ; tout autre
  remboursement reçoit un 409 en attendant.
- **Switch sans réponse au paiement** : une tâche de fond relit l'état à partir de 8 s, puis demande l'annulation
  (`ACQUIRER_TIMEOUT`) à partir de 18 s si l'état est toujours inconnu. Un paiement qui attend l'OTP n'est pas
  concerné. Réglages : `unanswered-payments.enabled` et `unanswered-payments.interval-ms` (2000 par défaut).

**Relevé journalier (CFL-59)** : onglet « Relevé » de l'espace commerçant, téléchargeable en PDF ou en CSV.
- **Totaux** : nombre, montant et remboursé pour chacun des 6 statuts (à zéro si aucun paiement). Le montant est
  celui capturé s'il existe, sinon celui demandé. Sommes faites par la base, puis calculs en `BigDecimal`.
- **Encaissé** = CAPTUREE + REMBOURSEE ; **net** = encaissé − remboursé. Un paiement seulement autorisé n'est pas
  encaissé.
- **Jour** : date de **création** du paiement, en UTC, comme les filtres de la liste ; sans `date`, le jour
  courant. Un paiement créé lundi et capturé mardi est donc sur le relevé de lundi, et un relevé passé peut
  changer après une capture ou un remboursement tardif.
- **CSV** : produit par merchant-service, au format attendu par Excel en français (`;`, virgule décimale).
- **PDF** : mis en page dans le navigateur à partir des totaux du serveur
  ([merchant-front/README.md](merchant-front/README.md)). Les deux exports contiennent les totaux, pas la liste
  des paiements.

L'identité vient des en-têtes `X-User-Id` / `X-User-Role` injectés par la Gateway à partir du JWT vérifié
(jamais du client). Au démarrage, user-service aligne la contrainte `users_role_check` de PostgreSQL sur
l'enum `Role` (sinon une base créée avant MERCHANT refuserait les commerçants). Commerçant de démo :
`bash deploy/seed-merchant.sh` sur la VM.

## Démonstration (Sprint 1)
Architecture A → B → C et parcours complet (paiement, OTP, refus), avec les tickets couverts :
[docs/demo.md](docs/demo.md).

## Paiement en ligne via la gateway (CFL-36)
L'acheteur paie sans compte, comme dans une vraie boutique : il est authentifié par sa banque (CVV, OTP).
Ces routes sont donc publiques sur la gateway ; tout le reste exige un JWT.

| Méthode | Chemin | Rôle |
|---------|--------|------|
| POST | `/api/transactions` | Créer le paiement (envoyé au switch) |
| GET | `/api/transactions/{transactionId}` | Suivre un paiement en attente |
| POST | `/api/transactions/{transactionId}/otp` | Envoyer l'OTP |

La boutique (`merchant-front`) est servie avec une CSP stricte et des en-têtes de sécurité
(`merchant-front/security-headers.conf`). **À faire dans le Nginx de la VM (CFL-29)** : HTTPS forcé (HSTS).
```nginx
add_header Strict-Transport-Security "max-age=31536000" always;
```

### Montants
Règle commune n° 1 : **centimes (entier) dans les messages, `BigDecimal` dans le code**. `Transaction.amount`
est un `BigDecimal` à 2 décimales (colonne `numeric(19,2)`), converti uniquement par `Money` (jamais d'arrondi
silencieux). Un montant décimal dans `amountCents` (ex. `1500.5`) est refusé en 400 au lieu d'être tronqué.
Une réponse du switch dont le montant diffère de la transaction est ignorée.
⚠️ La colonne `amount_cents` est remplacée par `amount` : sur une base locale existante, repartir d'une base
vide (`docker compose down -v`).

Sur la VM, le Nginx de l'hôte sert la boutique sur `/` et route `/api/` vers la gateway (CFL-29).

## Règles de travail
- Branche : `feature/CFL-xx-description` · commit : `CFL-xx message` · PR : `CFL-xx titre`
- Pas de push sur `main` : PR + 1 approbation d'un autre membre
- Aucun secret dans Git (`.env` est ignoré)
