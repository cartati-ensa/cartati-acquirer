# cartati-acquirer

**Équipe A (Commerçant)** — Bahae, Tifawt
Projet SOA CARTATI · Jira : clé **CFL** · board « CFL – Équipe A (Commerçant) »

## Modules
| Dossier | Port | Rôle |
|---------|------|------|
| `socle/` | 8761 / 8080 / 8081 | Socle du prof : discovery, gateway, user-service (ne pas restructurer) |
| `merchant-service/` | 8082 | Transactions commerçant, appel au switch |
| `merchant-front/` | 4200 | Angular : boutique démo, terminal QR, back-office |
| `deploy/` | — | Déploiement Azure cartati-int (CFL-29) |

Le socle garde son propre `pom.xml` : `cd socle && mvn clean install`.

## Lancer en local
```bash
cp .env.example .env          # puis remplir les mots de passe
docker compose up -d          # Postgres
mvn clean install
mvn -pl <module> spring-boot:run
```
Eureka (dépôt `cartati-acquirer/socle`) doit tourner sur 8761.

## Règles de travail
- Branche : `feature/CFL-xx-description` · commit : `CFL-xx message` · PR : `CFL-xx titre`
- Pas de push sur `main` : PR + 1 approbation d'un autre membre
- Aucun secret dans Git (`.env` est ignoré)
