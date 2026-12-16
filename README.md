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
Ces routes sont donc publiques sur la gateway ; merchant-service vérifie lui-même le jeton du client boutique.
Tout le reste exige le JWT de la banque.

| Méthode | Chemin | Rôle |
|---------|--------|------|
| POST | `/api/transactions` | Créer le paiement (envoyé au switch) |
| GET | `/api/transactions/{transactionId}` | Suivre un paiement en attente |
| POST | `/api/transactions/{transactionId}/otp` | Envoyer l'OTP |
| POST | `/api/shop/auth/register` | Créer un compte client boutique (nom, e-mail, mot de passe de 8 caractères min.) |
| POST | `/api/shop/auth/login` / `logout` | Connexion (jeton opaque, 7 jours) / déconnexion (révoque le jeton) |
| GET | `/api/shop/auth/me`, `/api/shop/orders` | Client connecté, ses paiements (`Authorization: Bearer <jeton>`) |

Mot de passe haché en BCrypt, seul le SHA-256 du jeton est stocké (table `customer_sessions`).
`POST /api/transactions` accepte un jeton client facultatif : le paiement est alors rattaché au compte (`customer_id`).

Sur la VM, le Nginx de l'hôte sert la boutique sur `/` et route `/api/` vers la gateway (CFL-29).

## Règles de travail
- Branche : `feature/CFL-xx-description` · commit : `CFL-xx message` · PR : `CFL-xx titre`
- Pas de push sur `main` : PR + 1 approbation d'un autre membre
- Aucun secret dans Git (`.env` est ignoré)
