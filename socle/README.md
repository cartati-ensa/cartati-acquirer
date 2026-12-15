# Socle Bankati — lancement en local

Socle fourni par le prof : **discovery-service** (serveur Eureka), **user-service** (gestion des
utilisateurs) et **gateway-service** (passerelle). En local, PostgreSQL tourne via Docker Compose
et les trois services via Maven.

> Toutes les commandes de ce guide se lancent depuis le répertoire `socle/`.

## Prérequis
- Java 21
- Maven (3.9+ recommandé)
- Docker + Docker Compose
- Ports libres : `5432` (PostgreSQL), `8761` (Eureka), `8081` (user-service), `8080` (gateway)

Vérifier que Maven utilise bien Java 21 (et non une autre version installée par défaut) :
```bash
mvn -version
```
La ligne `Java version:` doit indiquer une version 21. Sinon, positionner `JAVA_HOME` sur un JDK 21
avant de construire.

## 1. Configuration `.env`
L'option `-n` ci-dessous évite d'écraser un `.env` déjà présent :
```bash
cp -n .env.example .env
```
Remplir ensuite dans `.env` :
- `DB_PASSWORD` — mot de passe PostgreSQL
- `ADMIN_PASSWORD` — mot de passe du premier administrateur
- `JWT_SECRET` — clé HMAC-SHA256 en Base64, **au moins 32 caractères**

Pour générer une valeur de `JWT_SECRET` :
```bash
openssl rand -base64 32
```

`DB_USERNAME` vaut `cardflow` par défaut. Le fichier `.env` est ignoré par Git : ne jamais le commiter.

## 2. Démarrer PostgreSQL
Docker Compose lit `.env` automatiquement :
```bash
docker compose up -d
```

## 3. Exporter les variables pour Maven
Contrairement à Docker Compose, `mvn` ne lit pas `.env`. Dans **chaque** terminal qui lancera un
service, charger d'abord les variables. `source .env` suppose un fichier local, de confiance et
compatible bash/zsh :
```bash
set -a; source .env; set +a
```

## 4. Construire
```bash
mvn clean install
```
Les tests ne dépendent pas de PostgreSQL : les tests unitaires s'appuient sur **Mockito**, et les
tests d'intégration sur une base **H2** en mémoire.

## 5. Vérifier que PostgreSQL est prêt
```bash
docker compose exec -T postgres sh -c 'pg_isready -U "$POSTGRES_USER" -d "$POSTGRES_DB"'
```
Attendu : `accepting connections`.

## 6. Lancer les services (dans cet ordre)
Utiliser un terminal distinct par service, avec les variables
exportées (étape 3) dans chacun.

1. Démarrer discovery-service et attendre que le dashboard Eureka soit accessible.
2. Démarrer user-service et attendre son enregistrement dans Eureka.
3. Démarrer gateway-service et vérifier que les deux services apparaissent avec le statut UP.

Le discovery-service héberge Eureka et ne s'y enregistre pas lui-même.

**Terminal 1 — discovery-service (serveur Eureka, port 8761)**
```bash
mvn -pl discovery-service spring-boot:run
```

**Terminal 2 — user-service (port 8081)**
```bash
mvn -pl user-service spring-boot:run
```

**Terminal 3 — gateway-service (port 8080)**
```bash
mvn -pl gateway-service spring-boot:run
```

## 7. Vérifications
- Dashboard Eureka : http://localhost:8761 — `USER-SERVICE` et `GATEWAY-SERVICE` apparaissent
  dans la liste des instances (le discovery n'y figure pas comme instance).
- Santé : http://localhost:8081/actuator/health et http://localhost:8080/actuator/health

## URLs
| Service | URL |
|---|---|
| Eureka | http://localhost:8761 |
| Swagger UI (user-service) | http://localhost:8081/swagger-ui.html (redirige vers `/swagger-ui/index.html`) |
| OpenAPI JSON (user-service) | http://localhost:8081/v3/api-docs |
| Gateway | http://localhost:8080 (routes `/api/auth/**`, `/api/users/**`) |

Swagger n'est **pas** exposé via la gateway : l'utiliser directement sur le port `8081`.

## Premier administrateur
Au premier démarrage, user-service crée un administrateur **uniquement si aucun n'existe déjà en
base**, à partir de `ADMIN_PHONE` et `ADMIN_PASSWORD`. S'ils sont absents, un avertissement est
journalisé et personne ne pourra se connecter.

## Arrêt propre
- `Ctrl+C` dans chaque terminal de service.
- PostgreSQL : `docker compose stop` (ou `docker compose down`).

Le volume `postgres-data` est conservé dans les deux cas. Ne pas utiliser `docker compose down -v` :
cela supprimerait les données.

## Dépannage
- **Port `5432` occupé** : le `docker-compose.yml` racine utilise aussi PostgreSQL sur `5432`.
  L'arrêter, ou définir `DB_PORT` **et** `DB_URL` (le défaut `DB_URL` pointe sur `5432`).
- **`JWT_SECRET` trop court** : erreur au démarrage ; il faut ≥ 32 caractères.
- **401 systématique** : `JWT_SECRET` doit être **identique** pour user-service et gateway.
- **`password authentication failed`** : vérifier `DB_USERNAME` et
  `DB_PASSWORD`. Si un volume PostgreSQL existe déjà, les identifiants
  définis lors de son initialisation restent applicables. Modifier le
  fichier `.env` seul ne met pas à jour les identifiants en base.
  Utiliser les identifiants existants ou les mettre à jour dans PostgreSQL.
  Ne pas supprimer le volume afin de préserver les données.
  ```bash
  docker compose exec postgres psql -U "$DB_USERNAME" -d bankati_users -c '\du'
  ```
  puis aligner `DB_USERNAME`/`DB_PASSWORD` sur les identifiants réels du volume, ou créer le rôle
  manquant. Ne pas supprimer le volume.
- **Impossible de se connecter** : `ADMIN_PHONE`/`ADMIN_PASSWORD` non définis au premier démarrage.
- **Swagger introuvable sur `:8080`** : utiliser `:8081`.
