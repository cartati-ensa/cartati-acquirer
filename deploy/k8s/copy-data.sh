#!/usr/bin/env bash
# CFL-31 : copie les données de Compose vers k3s (comptes, cartes, paiements). Compose est lu, jamais modifié.
#   sudo bash copy-data.sh
set -euo pipefail
K="${K:-k3s kubectl -n cartati}"
SERVICES="user-service merchant-service switch-service issuer-service token-service"

lire() { docker inspect "$1" --format '{{range .Config.Env}}{{println .}}{{end}}' | sed -n "s/^$2=//p" | head -1; }

$K scale deployment $SERVICES --replicas=0
for s in $SERVICES; do $K wait --for=delete pod -l "app=$s" --timeout=120s || true; done
# Même en cas d'erreur, les services redémarrent
trap '$K scale deployment $SERVICES --replicas=1' EXIT

copier() {   # $1 = conteneur Compose, $2 = base k3s, $3 = utilisateur k3s
  local url utilisateur base
  url="$(lire "$1" DB_URL)"; utilisateur="$(lire "$1" DB_USERNAME)"
  base="${url##*/}"; base="${base%%\?*}"
  [ -n "$base" ] && [ -n "$utilisateur" ] || { echo "DB_URL ou DB_USERNAME absent dans $1" >&2; exit 1; }
  echo "== $base -> $2"
  # Une seule transaction : une base est copiée en entier, ou pas du tout
  docker exec cartati-postgres pg_dump -U "$utilisateur" --clean --if-exists --no-owner --no-privileges "$base" \
    | $K exec -i postgres-0 -- psql -q -v ON_ERROR_STOP=1 -1 -U postgres -d "$2" -c "SET ROLE $3" -f - >/dev/null
}
copier cartati-user     bankati_users    cardflow
copier cartati-merchant cartati_merchant cartati_merchant
copier cartati-switch   cartati_switch   cartati_switch
copier cartati-issuer   cartati_issuer   cartati_issuer
copier cartati-token    cartati_token    cartati_token
echo "Copie terminée."
