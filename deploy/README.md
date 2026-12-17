# Déploiement sur la VM (CFL-29)

Une seule VM OCI (`cartati-vm`), Docker Compose, un projet par équipe, reliés par le réseau Docker `cartati-net` :

| Projet (`docker compose -p`) | Dépôt | Conteneurs | Ports publiés (127.0.0.1 seulement) |
|---|---|---|---|
| `cartati-acquirer` | cartati-acquirer | acquirer-db, discovery-service, gateway-service, user-service, merchant-service, merchant-front | 8080 gateway, 8081 boutique |
| `cartati-switch` | cartati-switch | switch-db, switch-service, token-service | aucun |
| `cartati-issuer` | cartati-issuer | issuer-db, issuer-service | aucun |

Jenkins garde 8090. Seul le Nginx de la VM écoute sur Internet (80/443) : `/` → 8081, `/api/` → 8080, `/jenkins/` → 8090.
Les bases ne sont sur aucun réseau partagé et n'ont aucun port publié.

Chaque build de `main` (Jenkins) pousse les images puis appelle `bash deploy/deploy.sh <equipe> <tag>`.
Tant que `/opt/cartati/<equipe>/.env` n'existe pas sur la VM, le script ne déploie rien et le build reste vert.

## Préparer la VM (une fois, en SSH)

1. **Docker Compose dans le conteneur Jenkins** (le script l'utilise) :
   ```bash
   docker exec -u root jenkins bash -c 'apt-get update && apt-get install -y docker-compose-plugin'
   docker exec jenkins docker compose version
   ```
   (À ajouter aussi au Dockerfile de l'image Jenkins, sinon c'est perdu quand le conteneur est recréé.)
2. **Vérifier que `/opt/cartati` a le même chemin sur l'hôte et dans Jenkins** (les fichiers montés, comme `init-db`, sont lus par le Docker de l'hôte) :
   ```bash
   docker inspect jenkins --format '{{range .Mounts}}{{.Source}} -> {{.Destination}}{{"\n"}}{{end}}' | grep cartati
   # attendu : /opt/cartati -> /opt/cartati
   ```
3. **Dossiers et secrets** (un `.env` par équipe, lisible seulement par Jenkins, uid 1000) :
   ```bash
   sudo mkdir -p /opt/cartati/{acquirer,switch,issuer}
   # copier le contenu de deploy/.env.example de chaque dépôt dans /opt/cartati/<equipe>/.env et le remplir :
   sudo nano /opt/cartati/acquirer/.env     # secrets : openssl rand -base64 48
   sudo chown -R 1000:1000 /opt/cartati && sudo chmod 600 /opt/cartati/*/.env
   ```
   `JWT_SECRET` doit être **identique** dans acquirer et issuer (même JWT de la banque).
4. **Nginx de la VM** : remplacer le site actuel par `deploy/nginx/cartati.conf`, puis
   ```bash
   sudo nginx -t && sudo systemctl reload nginx
   ```
5. **Premier déploiement** : relancer le dernier build de `main` dans Jenkins (Build Now) pour chaque dépôt,
   ou à la main depuis un clone sur la VM :
   ```bash
   U=<compte> P=<token read:packages> bash deploy/deploy.sh acquirer b8-3dc3800
   ```
   Ordre conseillé la première fois : acquirer (Eureka), puis switch, puis issuer.

## Vérifier

```bash
docker ps --format 'table {{.Names}}\t{{.Status}}'
cat /opt/cartati/acquirer/DEPLOYED_TAG
curl -s https://cartati-ensa.duckdns.org/api/transactions/00000000-0000-0000-0000-000000000000   # 404 TRANSACTION_NOT_FOUND = chaîne OK
docker logs cartati-merchant --tail 50
```

## Revenir à une version précédente

```bash
bash deploy/deploy.sh acquirer <ancien tag>     # les tags sont dans GHCR et dans l'historique Jenkins
```

## Remettre la base à zéro (perd toutes les données)

```bash
cd /opt/cartati/acquirer && docker compose --env-file .env down -v
```
