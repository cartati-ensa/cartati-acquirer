#!/usr/bin/env bash
# CFL-31 : crée secrets.env à partir des conteneurs Compose en marche, sans rien afficher.
#   sudo bash make-secrets.sh /root/secrets.env
# Mêmes clés que Compose : avec d'autres, les cartes, les téléphones et les connexions existants ne marchent plus.
set -euo pipefail
FICHIER="${1:?usage : make-secrets.sh /chemin/prive/secrets.env}"
[ -e "$FICHIER" ] && { echo "$FICHIER existe déjà : le supprimer d'abord." >&2; exit 1; }

lire() {   # $1 = conteneur, $2 = variable
  docker inspect "$1" --format '{{range .Config.Env}}{{println .}}{{end}}' | sed -n "s/^$2=//p" | head -1
}
lignes=""
prendre() {   # $1 = nom dans Kubernetes, $2 = conteneur, $3 = variable, $4 = facultatif
  local valeur; valeur="$(lire "$2" "$3")"
  if [ -z "$valeur" ] && [ -z "${4:-}" ]; then echo "Manquant : $3 dans $2" >&2; exit 1; fi
  lignes+="$1=$valeur"$'\n'
}
prendre POSTGRES_PASSWORD             cartati-postgres POSTGRES_PASSWORD
prendre USER_DB_PASSWORD              cartati-user     DB_PASSWORD
prendre MERCHANT_DB_PASSWORD          cartati-merchant DB_PASSWORD
prendre SWITCH_DB_PASSWORD            cartati-switch   DB_PASSWORD
prendre ISSUER_DB_PASSWORD            cartati-issuer   DB_PASSWORD
prendre TOKEN_DB_PASSWORD             cartati-token    DB_PASSWORD
prendre JWT_SECRET                    cartati-gateway  JWT_SECRET
prendre ADMIN_PHONE                   cartati-user     ADMIN_PHONE    facultatif
prendre ADMIN_PASSWORD                cartati-user     ADMIN_PASSWORD facultatif
prendre CARD_HMAC_KEY                 cartati-issuer   CARD_HMAC_KEY
prendre AUTHORIZATION_FINGERPRINT_KEY cartati-issuer   AUTHORIZATION_FINGERPRINT_KEY
prendre OTP_ENCRYPTION_KEY            cartati-issuer   OTP_ENCRYPTION_KEY
prendre TOKEN_ENCRYPTION_KEY          cartati-token    TOKEN_ENCRYPTION_KEY

( umask 077; printf '%s' "$lignes" > "$FICHIER" )
echo "$FICHIER créé : $(grep -c . "$FICHIER") secrets, lisible par root seulement."
