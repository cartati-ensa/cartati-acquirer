#!/usr/bin/env bash
set -Eeuo pipefail

TEAM="${1:?Usage: deploy.sh <acquirer|switch|issuer> <tag>}"
TAG="${2:?Tag manquant}"

BASE="/opt/cartati"
ENV_FILE="$BASE/.env"
COMPOSE_FILE="$BASE/docker-compose.yml"
LOCK_FILE="$BASE/.deploy.lock"

case "$TEAM" in
  acquirer)
    TAG_KEY="ACQUIRER_TAG"
    SERVICES=(discovery-service gateway-service user-service merchant-service merchant-front)
    ;;
  switch)
    TAG_KEY="SWITCH_TAG"
    SERVICES=(switch-service token-service)
    ;;
  issuer)
    TAG_KEY="ISSUER_TAG"
    SERVICES=(issuer-service)
    ;;
  *)
    echo "ERREUR : équipe inconnue : $TEAM" >&2
    exit 1
    ;;
esac

if [[ ! "$TAG" =~ ^[A-Za-z0-9][A-Za-z0-9._-]{0,127}$ ]]; then
  echo "ERREUR : format de tag invalide." >&2
  exit 1
fi

[[ -f "$ENV_FILE" && -f "$COMPOSE_FILE" ]] || {
  echo "ERREUR : configuration centrale absente." >&2
  exit 1
}

# Un seul déploiement à la fois.
exec 9>"$LOCK_FILE"
flock 9

# Vérifier la présence unique du tag dans .env.
COUNT=$(grep -c "^${TAG_KEY}=" "$ENV_FILE" || true)
if [[ "$COUNT" != "1" ]]; then
  echo "ERREUR : $TAG_KEY doit apparaître exactement une fois dans .env." >&2
  exit 1
fi

OLD_TAG=$(sed -n "s/^${TAG_KEY}=//p" "$ENV_FILE")
[[ -n "$OLD_TAG" ]] || {
  echo "ERREUR : ancien tag vide." >&2
  exit 1
}

docker compose version >/dev/null

# Les images du Compose central sont hébergées sur GHCR.
REGISTRY_HOST="${REGISTRY:-ghcr.io}"
if [[ "$REGISTRY_HOST" != "ghcr.io" ]]; then
  echo "ERREUR : le registre Jenkins ne correspond pas à GHCR." >&2
  exit 1
fi

if [[ -z "${U:-}" || -z "${P:-}" ]]; then
  echo "ERREUR : identifiants du registre absents." >&2
  exit 1
fi

TMP_FILE=""
LOGGED_IN=false

cleanup() {
  if [[ -n "$TMP_FILE" && -f "$TMP_FILE" ]]; then
    rm -f "$TMP_FILE"
  fi
  if [[ "$LOGGED_IN" == true ]]; then
    docker logout "$REGISTRY_HOST" >/dev/null 2>&1 || true
  fi
}
trap cleanup EXIT

printf '%s' "$P" | docker login "$REGISTRY_HOST" -u "$U" --password-stdin
LOGGED_IN=true

COMPOSE=(docker compose -f "$COMPOSE_FILE" --env-file "$ENV_FILE")

# Modifier uniquement la variable de tag demandée.
update_tag() {
  local value="$1"

  TMP_FILE=$(mktemp "$BASE/.env.tmp.XXXXXX")

  if ! awk -v key="$TAG_KEY" -v value="$value" '
    $0 ~ ("^" key "=") {
      sub(/=.*/, "=" value)
      count++
    }
    { print }
    END { if (count != 1) exit 42 }
  ' "$ENV_FILE" > "$TMP_FILE"; then
    echo "ERREUR : impossible de préparer la modification de .env." >&2
    return 1
  fi

  # Écrire dans le fichier existant pour conserver propriétaire et permissions.
  cat "$TMP_FILE" > "$ENV_FILE"
  rm -f "$TMP_FILE"
  TMP_FILE=""
}

# Vérifier que chaque conteneur ciblé atteint l'état healthy.
wait_services() {
  local service cid status health attempt

  for service in "${SERVICES[@]}"; do
    cid="$("${COMPOSE[@]}" ps -q "$service")"

    if [[ -z "$cid" ]]; then
      echo "ERREUR : conteneur absent pour $service." >&2
      return 1
    fi

    health="none"
    status=""

    for attempt in $(seq 1 90); do
      status=$(docker inspect -f '{{.State.Status}}' "$cid" 2>/dev/null || true)

      if [[ "$status" != "running" ]]; then
        sleep 2
        continue
      fi

      health=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' "$cid" 2>/dev/null || true)

      if [[ "$health" == "healthy" ]]; then
        break
      fi

      if [[ "$health" == "none" ]]; then
        echo "ERREUR : aucun healthcheck configuré pour $service." >&2
        return 1
      fi

      sleep 2
    done

    if [[ "$status" != "running" ]]; then
      echo "ERREUR : $service n'est pas démarré (état : $status)." >&2
      return 1
    fi

    if [[ "$health" != "healthy" ]]; then
      echo "ERREUR : $service n'est pas healthy (état : $health)." >&2
      return 1
    fi

    echo "$service : healthy"
  done
}

echo "Déploiement $TEAM avec le tag $TAG"

# Surcharger temporairement le tag sans modifier .env.
export "${TAG_KEY}=${TAG}"

"${COMPOSE[@]}" config --quiet

# Télécharger uniquement les images de cette équipe.
"${COMPOSE[@]}" pull "${SERVICES[@]}"

# Le fichier .env n'est modifié qu'après un pull réussi.
update_tag "$TAG"

# Ne pas démarrer les dépendances ni supprimer les autres conteneurs.
if ! "${COMPOSE[@]}" up -d --no-deps "${SERVICES[@]}"; then
  echo "ERREUR : démarrage échoué. Retour au tag précédent : $OLD_TAG" >&2
  export "${TAG_KEY}=${OLD_TAG}"
  update_tag "$OLD_TAG"
  "${COMPOSE[@]}" up -d --no-deps "${SERVICES[@]}" || {
    echo "ERREUR CRITIQUE : restauration automatique échouée." >&2
    exit 1
  }
  exit 1
fi

if ! wait_services; then
  echo "ERREUR : vérification échouée. Retour au tag précédent : $OLD_TAG" >&2
  export "${TAG_KEY}=${OLD_TAG}"
  update_tag "$OLD_TAG"
  "${COMPOSE[@]}" up -d --no-deps "${SERVICES[@]}" || {
    echo "ERREUR CRITIQUE : restauration automatique échouée." >&2
    exit 1
  }
  exit 1
fi

echo "Déploiement terminé : $TEAM / $TAG"
