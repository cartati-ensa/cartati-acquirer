# CFL-31 : CARTATI sur k3s

Un Deployment et un Service par microservice, avec sondes de démarrage, de vie et de disponibilité, plus
PostgreSQL (StatefulSet). Jenkins peut y déployer chaque build de `main`.

> **État : préparé, pas encore mis en service.** Les manifests sont validés contre les schémas Kubernetes
> 1.31, mais aucun pod n'a encore tourné. Docker Compose reste l'environnement de référence.

| Fichier | Rôle |
|---|---|
| `kustomization.yaml` | liste des ressources, namespace `cartati` |
| `*-service.yaml`, `merchant-front.yaml` | Deployment + Service + sondes |
| `postgres.yaml` | base, volume, création des 4 bases et utilisateurs |
| `jenkins-rbac.yaml` | compte Jenkins limité au changement d'image |
| `deploy-k8s.sh` | déploiement par équipe, retour arrière si un pod n'est pas prêt |
| `k3s-config.yaml`, `k3s-firewall.conf` | réglages de k3s propres à notre VM |
| `secrets.env.example` | liste des secrets (le vrai fichier reste sur la VM) |

## Avant de commencer

- **Mémoire.** k3s et une deuxième copie des services demandent environ 4 Go en plus de Compose. Pendant
  l'essai : aucun build en cours, et 1 seul exécuteur Jenkins. Vérifier `free -h` (au moins 5 Go
  « available ») et ne pas garder les deux environnements allumés.
- **Quand.** Pas la veille de la soutenance. Prévenir l'équipe : la VM est partagée.
- Les ports 30080 et 30091 n'écoutent que sur `127.0.0.1`. Ne pas ouvrir 6443 dans les règles réseau d'OCI.

## 1. Installer k3s

Depuis ce dossier, sur la VM :

```bash
sudo mkdir -p /etc/rancher/k3s /etc/systemd/system/k3s.service.d
sudo cp k3s-config.yaml /etc/rancher/k3s/config.yaml
sudo cp k3s-firewall.conf /etc/systemd/system/k3s.service.d/firewall.conf
curl -sfL https://get.k3s.io -o /tmp/install-k3s.sh   # à lire avant de lancer
sudo sh /tmp/install-k3s.sh
sudo k3s kubectl get nodes                            # attendu : Ready
```

Tant que k3s tourne, ne pas lancer `netfilter-persistent save` : cela figerait ses règles temporaires.

## 2. Secrets et déploiement

```bash
cp secrets.env.example secrets.env && chmod 600 secrets.env   # remplir avec les valeurs de /opt/cartati/.env
sudo k3s kubectl create namespace cartati
sudo k3s kubectl -n cartati create secret generic cartati-secrets --from-env-file=secrets.env
read -rp 'Compte GitHub : ' GHU; read -rsp 'Token read:packages : ' GHT; echo
sudo k3s kubectl -n cartati create secret docker-registry ghcr \
  --docker-server=ghcr.io --docker-username="$GHU" --docker-password="$GHT"; unset GHT
sudo k3s kubectl apply -k .
sudo k3s kubectl -n cartati get pods -w               # attendu : 8 pods Running, READY 1/1
```

`kubectl apply -k .` remet les images sur `latest` : ensuite, laisser Jenkins changer les versions.

## 3. Copier les données de Compose (facultatif)

Les bases k3s sont vides au départ. Pour garder les cartes et comptes de démonstration :

```bash
K="sudo k3s kubectl -n cartati"
$K scale deploy user-service merchant-service switch-service issuer-service --replicas=0
for x in bankati_users:cardflow cartati_merchant:cartati_merchant cartati_switch:cartati_switch cartati_issuer:cartati_issuer; do
  db=${x%%:*}; u=${x##*:}
  docker exec cartati-postgres pg_dump -U "$u" --clean --if-exists --no-owner "$db" \
    | $K exec -i postgres-0 -- psql -q -v ON_ERROR_STOP=1 -U postgres -d "$db" -c "SET ROLE $u" -f -
done
$K scale deploy user-service merchant-service switch-service issuer-service --replicas=1
```

## 4. Vérifier, puis basculer Nginx

```bash
curl -s http://127.0.0.1:30080/actuator/health        # {"status":"UP"...}
curl -sI http://127.0.0.1:30091/ | head -1            # HTTP/1.1 200 OK
```

Dans la configuration Nginx de la VM (la sauvegarder d'abord), remplacer `127.0.0.1:8080` par
`127.0.0.1:30080` et `127.0.0.1:8091` par `127.0.0.1:30091`, puis `sudo nginx -t && sudo systemctl reload nginx`.
**Retour arrière :** remettre la sauvegarde et recharger Nginx. Compose n'a pas été modifié.

## 5. Déploiement par Jenkins

```bash
# kubectl officiel (amd64 ou arm64 selon la VM) et script, à côté de deploy.sh
V=$(curl -sL https://dl.k8s.io/release/stable-1.31.txt); A=$(dpkg --print-architecture)
curl -sLo /tmp/kubectl "https://dl.k8s.io/release/$V/bin/linux/$A/kubectl"
echo "$(curl -sL https://dl.k8s.io/release/$V/bin/linux/$A/kubectl.sha256)  /tmp/kubectl" | sha256sum -c
sudo install -m 755 /tmp/kubectl deploy-k8s.sh /opt/cartati/deploy/

# kubeconfig du compte limité jenkins-deployer
K="sudo k3s kubectl -n cartati"
( umask 077; cat > ~/k3s-jenkins.yaml <<EOF_KUBE
apiVersion: v1
kind: Config
clusters: [{name: k3s, cluster: {server: "https://172.17.0.1:6443", certificate-authority-data: $($K get secret jenkins-deployer-token -o jsonpath='{.data.ca\.crt}')}}]
users: [{name: jenkins, user: {token: $($K get secret jenkins-deployer-token -o jsonpath='{.data.token}' | base64 -d)}}]
contexts: [{name: k3s, context: {cluster: k3s, user: jenkins, namespace: cartati}}]
current-context: k3s
EOF_KUBE
)
```

Dans Jenkins : ajouter `~/k3s-jenkins.yaml` comme credential **Secret file** d'identifiant `k3s-kubeconfig`
(puis supprimer le fichier de la VM), et créer la variable globale `CARTATI_K3S=true`. L'étape
« Déploiement k3s » s'exécute alors après chaque build de `main`. Pour la couper : `CARTATI_K3S=false`.

## Désinstaller

```bash
/usr/local/bin/k3s-uninstall.sh   # supprime k3s et ses données ; Compose, Jenkins et Nginx ne sont pas touchés
```
