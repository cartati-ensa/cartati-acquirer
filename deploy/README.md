# CFL-29 – Déploiement et CI/CD de CARTATI

## 1. Présentation

Cette documentation décrit l'infrastructure de déploiement et le processus CI/CD du projet CARTATI, composé de trois parties :

- **Acquirer** : services d'acquisition, gestion des utilisateurs, gestion des commerçants et interface frontend.
- **Switch** : service de routage et de traitement des transactions.
- **Issuer** : service d'émission et de validation des cartes.

L'objectif est d'automatiser la construction, la publication et le déploiement des microservices, tout en assurant leur disponibilité après chaque mise à jour.

## 2. Architecture de déploiement

L'infrastructure repose sur une machine virtuelle Oracle Cloud hébergeant les composants suivants :

- Docker et Docker Compose pour la conteneurisation.
- Jenkins pour l'orchestration des pipelines CI/CD.
- GitHub pour l'hébergement du code source et la gestion des versions.
- GitHub Container Registry (GHCR) pour le stockage des images Docker.
- PostgreSQL 16 pour la persistance des données.
- Nginx pour le reverse proxy et l'accès HTTPS.
- DuckDNS pour la résolution du nom de domaine.

### URL d'accès

- Application CARTATI : https://cartati-ensa.duckdns.org/
- Interface Jenkins : https://cartati-ensa.duckdns.org/jenkins/

### Organisation des conteneurs

| Composant | Port interne |
|---|---:|
| PostgreSQL | 5432 |
| Eureka Discovery | 8761 |
| API Gateway | 8080 |
| User Service | 8081 |
| Merchant Service | 8082 |
| Switch Service | 8083 |
| Issuer Service | 8085 |
| Frontend | 8080 |
| Jenkins | 8080 |

Les ports des services applicatifs ne sont pas tous exposés directement sur Internet. L'accès externe passe par le reverse proxy Nginx.

## 3. Organisation des dépôts

Le projet est réparti sur trois dépôts GitHub :

- `cartati-acquirer`
- `cartati-switch`
- `cartati-issuer`

Chaque dépôt possède son propre Jenkinsfile et son pipeline Multibranch Pipeline.

Les images Docker sont publiées dans GitHub Container Registry sous l'organisation `cartati-ensa`.

## 4. Processus CI/CD

### 4.1 Déclenchement automatique

Les dépôts GitHub sont connectés à Jenkins à l'aide de Webhooks.

Lorsqu'un événement Push est reçu, Jenkins déclenche automatiquement la construction de la branche concernée.

Les étapes de publication des images et de déploiement sont réservées à la branche `main`.

### 4.2 Étapes des pipelines

Chaque pipeline suit les étapes adaptées à son dépôt :

1. **Build** : compilation et vérification du code source.
2. **Tests** : exécution des tests automatisés.
3. **Docker Build** : construction des images Docker.
4. **Push GHCR** : publication des images dans GitHub Container Registry.
5. **Deploy** : déploiement des nouvelles versions sur la VM Oracle Cloud.

Les étapes de publication et de déploiement sont conditionnées par la branche `main`.

### 4.3 Versionnement des images

Les images sont identifiées par un tag de build comprenant le numéro du build Jenkins et une partie du commit Git :

`b<BUILD_NUMBER>-<COMMIT_SHA>`

Un tag `latest` est également publié.

Cette stratégie permet d'identifier précisément la version déployée et de revenir à une version précédente si nécessaire.

## 5. Déploiement centralisé

Le déploiement est géré par un script central :

`/opt/cartati/deploy/deploy.sh`

Copie dans ce dépôt : [`deploy.sh`](deploy.sh).

Il est appelé depuis les pipelines Jenkins avec les paramètres suivants :

```bash
bash /opt/cartati/deploy/deploy.sh acquirer "$TAG"
bash /opt/cartati/deploy/deploy.sh switch "$TAG"
bash /opt/cartati/deploy/deploy.sh issuer "$TAG"
```

Le script réalise les opérations suivantes :

1. Vérification des paramètres et des variables d'environnement.
2. Authentification auprès de GHCR.
3. Mise à jour du tag correspondant à l'équipe concernée dans le fichier `.env`.
4. Récupération des images Docker nécessaires.
5. Recréation uniquement des services concernés avec Docker Compose.
6. Vérification de l'état de santé des services.
7. Déconnexion du registre Docker.
8. Restauration de l'ancienne version en cas d'échec du déploiement.

Le déploiement est ciblé afin d'éviter de recréer inutilement les services des autres équipes.

## 6. Configuration Docker Compose

Le fichier central de configuration est :

`/opt/cartati/docker-compose.yml`

Copie dans ce dépôt : [`docker-compose.vm.yml`](docker-compose.vm.yml), relevée sur la VM le 30 décembre 2026. Aucune
valeur secrète : tout vient de `.env`, et Docker Compose refuse de démarrer s'il manque un secret.

Variables lues : `ACQUIRER_TAG`, `ADMIN_PASSWORD`, `ADMIN_PHONE`, `AUTHORIZATION_FINGERPRINT_KEY`, `CARD_HMAC_KEY`, `DB_PASSWORD_CARDFLOW`, `DB_PASSWORD_CARTATI`, `DB_PASSWORD_CARTATI_ISSUER`, `DB_PASSWORD_CARTATI_MERCHANT`, `DB_PASSWORD_CARTATI_SWITCH`, `DB_PASSWORD_CARTATI_TOKEN`, `GRAFANA_ADMIN_PASSWORD`, `ISSUER_TAG`, `JWT_EXPIRATION_SECONDS`, `JWT_PASSWORD_CHANGE_EXPIRATION_SECONDS`, `JWT_SECRET`, `OTP_ENCRYPTION_KEY`, `POSTGRES_ADMIN_PASSWORD`, `SWITCH_TAG`, `SWITCH_TIMEOUT_MS`, `SWITCH_URL`, `TOKEN_ENCRYPTION_KEY`.

Kafka et Zipkin ont leur propre fichier, dans le dépôt `cartati-switch` (`kafka/` et `zipkin/`). Jenkins ne copie pas ces
fichiers sur la VM : après une modification, reporter le changement des deux côtés.

Il définit les services applicatifs, les dépendances, les réseaux, les volumes et les contrôles de santé.

Les paramètres sensibles et les tags des images sont conservés dans :

`/opt/cartati/.env`

Les mots de passe et tokens ne doivent jamais être intégrés directement dans le dépôt Git.

### Bases de données

PostgreSQL 16 héberge des bases de données séparées pour les différents composants :

- `bankati_users`
- `cartati_merchant`
- `cartati_switch`
- `cartati_issuer`

Chaque base dispose de son rôle applicatif dédié.

## 7. Healthchecks et disponibilité

Des healthchecks Docker sont configurés pour les huit services principaux :

- PostgreSQL
- Discovery Service
- Gateway Service
- User Service
- Merchant Service
- Merchant Frontend
- Switch Service
- Issuer Service

Les contrôles vérifient notamment la disponibilité de PostgreSQL et les endpoints HTTP `/actuator/health` des microservices Spring Boot.

Le script central attend que chaque service ciblé atteigne l'état `healthy` avant de considérer le déploiement comme terminé.

Si le service ne devient pas sain dans le délai prévu, le déploiement est considéré comme échoué et le mécanisme de rollback est déclenché.

## 8. Sécurité et accès

Les mesures suivantes sont appliquées :

- Authentification GHCR à partir des credentials Jenkins.
- Utilisation de variables d'environnement pour les paramètres sensibles.
- Séparation des bases de données et des rôles applicatifs.
- Exposition limitée des ports des services.
- Accès externe via HTTPS.
- Protection de l'accès Jenkins.
- Conservation des données PostgreSQL dans des volumes Docker persistants.

### Points d'exploitation à conserver

- **Mémoire de Jenkins : 6 Go, pour 2 exécuteurs.** Deux builds peuvent tourner en même temps. Les builds lancent plusieurs JVM en parallèle (Maven + contextes Spring de
  test) ; avec 2 Go, le noyau tue les processus (`Memory cgroup out of memory` dans `dmesg`) et le build
  s'arrête en `exit code -1`. Si le conteneur `jenkins` est recréé, reprendre la limite dans sa définition
  (`--memory 6g --memory-swap 6g` ou `mem_limit: 6g`). Vérification :
  `docker inspect jenkins --format '{{.HostConfig.Memory}}'` doit afficher `6442450944`.
- **Disque : chaque build se nettoie** (`post { always }` des Jenkinsfile) et l'historique est limité à 10 builds.
  À surveiller avec `df -h /` : disque plein, Jenkins met son nœud hors ligne et plus aucun build ne part.
- **Pare-feu : `iptables -I INPUT 1 -i docker0 -j ACCEPT`** (sauvegardée avec `netfilter-persistent`).
  Nécessaire à Testcontainers dans Jenkins (tests PostgreSQL de l'émetteur, CFL-25). Elle n'autorise que
  le trafic des conteneurs du pont Docker par défaut vers l'hôte ; rien n'est exposé sur Internet.

### Supervision : Prometheus et Grafana (CFL-64)

Prometheus lit `/actuator/prometheus` de `merchant-service`, `switch-service` et `issuer-service` toutes les 15 s et
garde 15 jours de mesures. Le tableau de bord Grafana « CARTATI - Payment Monitoring » montre les paiements par
statut, la latence, les timeouts et l'état du circuit breaker.

Les fichiers de `deploy/monitoring/` sont ceux de `/opt/cartati/monitoring/` sur la VM. Rien ne les copie
automatiquement : une modification se fait ici d'abord, puis sur la VM. Un tableau de bord modifié dans Grafana doit
être exporté en JSON et ajouté ici.

- **Accès :** les ports ne sont pas ouverts sur Internet. Passer par un tunnel SSH, puis ouvrir http://localhost:3000 :
  `ssh -i <clé> -L 3000:127.0.0.1:3000 <utilisateur>@cartati-ensa.duckdns.org`
- **Mot de passe Grafana :** dans `/opt/cartati/.env`, jamais dans le dépôt.
- **Réinstallation :** copier `prometheus/` et `grafana/` dans `/opt/cartati/monitoring/`, reprendre
  `docker-compose.monitoring.yml` dans le `docker-compose.yml` commun, puis démarrer `prometheus` et `grafana`.

## 9. Vérification du déploiement

Après un déploiement, les commandes suivantes permettent de vérifier l'état de l'infrastructure.

### Vérifier les conteneurs

```bash
docker ps
```

### Vérifier les healthchecks

```bash
docker inspect --format='{{.Name}} : {{.State.Health.Status}}' \
  $(docker ps -q)
```

### Vérifier les services Docker Compose

```bash
docker compose \
  --env-file /opt/cartati/.env \
  -f /opt/cartati/docker-compose.yml ps
```

### Consulter les logs

```bash
docker logs cartati-gateway --tail 100
docker logs cartati-switch --tail 100
docker logs cartati-issuer --tail 100
```

### Vérifier l'application

Ouvrir :

https://cartati-ensa.duckdns.org/

Effectuer une opération de test afin de vérifier le bon fonctionnement du parcours transactionnel.

## 10. Résultats des tests

Les vérifications réalisées sur l'environnement de production ont permis de confirmer :

- La réussite des pipelines Jenkins Acquirer, Switch et Issuer.
- La construction et la publication des images Docker dans GHCR.
- Le déploiement des trois composants sur la VM Oracle Cloud.
- L'état `healthy` des huit services principaux.
- Le fonctionnement de l'application via HTTPS.
- Le bon fonctionnement du parcours transactionnel.
- La persistance des données PostgreSQL.
- Le fonctionnement du mécanisme de déploiement ciblé.

### Versions validées

Les tags validés lors des derniers déploiements :

| Composant | Tag |
|---|---|
| Acquirer | `b13-6d7e5d8` |
| Switch | `b8-fea7a5a` |
| Issuer | `b8-93a9152` |

## 11. Conclusion

La mise en place de cette infrastructure permet de disposer d'un environnement centralisé pour le déploiement des trois composants de CARTATI.

L'intégration de Jenkins, GitHub Webhooks, GHCR et Docker Compose automatise le cycle de livraison des nouvelles versions.

Les healthchecks et le mécanisme de rollback renforcent la fiabilité des déploiements, tandis que la séparation des bases de données et l'utilisation de volumes persistants contribuent à la sécurité et à la conservation des données.