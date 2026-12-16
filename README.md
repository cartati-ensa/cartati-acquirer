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

## Paiement en ligne via la gateway (CFL-36)
L'acheteur n'a pas de compte à la banque CARTATI : il est authentifié par sa banque au paiement (CVV, OTP).
Il a en revanche un **compte boutique** (comme sur Jumia) géré par merchant-service, indépendant de user-service.
Ces routes sont publiques sur la gateway ; merchant-service vérifie lui-même le JWT du client boutique
(Spring Security, resource server). Tout le reste exige le JWT de la banque.

| Méthode | Chemin | Rôle |
|---------|--------|------|
| POST | `/api/transactions` | Créer le paiement (envoyé au switch) ; JWT client facultatif : le paiement est rattaché au compte |
| GET | `/api/transactions/{transactionId}` | Suivre un paiement en attente |
| POST | `/api/transactions/{transactionId}/otp` | Envoyer l'OTP |
| POST | `/api/shop/auth/register` | Créer un compte client (nom, e-mail, mot de passe : 8 à 72 caractères, lettre + chiffre) |
| POST | `/api/shop/auth/login` | Connexion : JWT d'une heure + `expiresAt` |
| POST | `/api/shop/auth/logout` | Déconnexion : le jeton est révoqué jusqu'à son expiration |
| GET | `/api/shop/auth/me`, `/api/shop/orders` | Client connecté, ses paiements (`Authorization: Bearer <jwt>`) |

### Sécurité des comptes clients
- **JWT HS256** signé avec `SHOP_JWT_SECRET` (≥ 32 octets), **différent** du `JWT_SECRET` de la banque :
  un jeton boutique n'ouvre rien côté banque. Vérifiés : signature, algorithme, émetteur `cartati-shop`,
  audience, expiration (1 h), scope `customer`, liste de révocation (`revoked_tokens`, purgée chaque heure).
- Mots de passe hachés en **BCrypt (coût 12)** ; message identique pour e-mail inconnu et mot de passe faux,
  même temps de réponse (pas d'énumération des comptes par le temps).
- **5 mots de passe faux → compte bloqué 15 min** (423 `ACCOUNT_LOCKED`), comme la règle du socle.
- API sans état : pas de session ni de cookie, donc pas de CSRF ; tout chemin non listé est refusé ;
  401/403 au format RFC 7807 (`UNAUTHENTICATED`, `FORBIDDEN`).
- Jamais de mot de passe, de jeton, d'e-mail, de PAN ni de CVV dans les logs (`toString` masqués).
- `/api/shop/orders` ne renvoie que les paiements du client du jeton (identifiant tiré du jeton).
- Front : CSP stricte et en-têtes de sécurité dans `merchant-front/security-headers.conf` ; le jeton n'est
  envoyé qu'à `/api/shop/*` et `/api/transactions*`, jamais à la connexion ni aux autres services.

**À faire dans le Nginx de la VM (CFL-29)** : limiter le débit des connexions et forcer HTTPS.
```nginx
# dans http { }
limit_req_zone $binary_remote_addr zone=shop_auth:10m rate=5r/m;
# dans server { } (443)
add_header Strict-Transport-Security "max-age=31536000" always;
location ~ ^/api/shop/auth/(login|register)$ {
    limit_req zone=shop_auth burst=5 nodelay;
    limit_req_status 429;
    proxy_pass http://127.0.0.1:8080;
}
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
