#!/usr/bin/env bash
# CFL-57 : commerçant de démonstration sur l'environnement commun (VM).
#
# Crée, uniquement via les API :
#   - un utilisateur MERCHANT dans le socle (créé par l'administrateur), avec son mot de passe définitif ;
#   - son rattachement au commerçant de la boutique (M-0001 par défaut) dans merchant-service.
# Ensuite : https://cartati-ensa.duckdns.org/commercant (téléphone + mot de passe du commerçant).
#
# Idempotent : si le commerçant existe déjà, il est seulement (re)rattaché.
#
# Usage (sur la VM) :
#   bash seed-merchant.sh
# Variables facultatives (sinon le script les demande) :
#   ADMIN_PHONE, ADMIN_PASSWORD      administrateur du socle
#   DEMO_MERCHANT_PHONE              défaut 0622334455
#   DEMO_MERCHANT_PASSWORD           10+ caractères, majuscule, minuscule, chiffre
#   MERCHANT_ID                      défaut M-0001 (identifiant utilisé par la boutique)
#   GATEWAY_URL                      défaut http://127.0.0.1:8080
set -euo pipefail

GATEWAY_URL="${GATEWAY_URL:-http://127.0.0.1:8080}"
DEMO_MERCHANT_PHONE="${DEMO_MERCHANT_PHONE:-0622334455}"
MERCHANT_ID="${MERCHANT_ID:-M-0001}"

die() { echo "ERREUR : $*" >&2; exit 1; }
command -v python3 >/dev/null || die "python3 est requis"
command -v curl >/dev/null || die "curl est requis"

ask() { # ask VAR "question" [secret]
  local var="$1" prompt="$2" secret="${3:-}"
  if [ -z "${!var:-}" ]; then
    if [ -n "$secret" ]; then read -r -s -p "$prompt : " "$var"; echo; else read -r -p "$prompt : " "$var"; fi
  fi
  [ -n "${!var:-}" ] || die "$var est vide"
}

json() { python3 -c '
import json, sys
try:
    data = json.load(sys.stdin)
except Exception:
    sys.exit(0)
for key in sys.argv[1].split("."):
    data = data.get(key) if isinstance(data, dict) else None
print("" if data is None else data)' "$1"; }

gw() { # gw METHOD PATH TOKEN [BODY] → corps puis code HTTP sur la dernière ligne
  local args=(-s -X "$1" "$GATEWAY_URL$2" -H "Content-Type: application/json" -w $'\n%{http_code}')
  [ -n "$3" ] && args+=(-H "Authorization: Bearer $3")
  [ -n "${4:-}" ] && args+=(-d "$4")
  curl "${args[@]}"
}
body() { sed '$d' <<<"$1"; }
code() { tail -n1 <<<"$1"; }
login() { gw POST /api/auth/login "" "$(python3 -c 'import json,sys; print(json.dumps({"phoneNumber":sys.argv[1],"password":sys.argv[2]}))' "$1" "$2")"; }
change_password() { gw POST /api/auth/change-password "$1" "$(python3 -c 'import json,sys; print(json.dumps({"currentPassword":sys.argv[1],"newPassword":sys.argv[2]}))' "$2" "$3")"; }

echo "== 1/3 Connexion administrateur"
ask ADMIN_PHONE "Téléphone de l'administrateur (ADMIN_PHONE)"
ask ADMIN_PASSWORD "Mot de passe administrateur" secret
r=$(login "$ADMIN_PHONE" "$ADMIN_PASSWORD")
[ "$(code "$r")" = 200 ] || die "connexion administrateur refusée (HTTP $(code "$r")) : $(body "$r")"
[ "$(body "$r" | json passwordChangeRequired)" != "True" ] || die "l'administrateur a encore un mot de passe provisoire"
ADMIN_TOKEN=$(body "$r" | json token)

echo "== 2/3 Commerçant de démonstration ($DEMO_MERCHANT_PHONE)"
ask DEMO_MERCHANT_PASSWORD "Mot de passe définitif du commerçant (10+ car., majuscule, minuscule, chiffre)" secret
r=$(gw POST /api/users "$ADMIN_TOKEN" "$(python3 -c 'import json,sys; print(json.dumps({"phoneNumber":sys.argv[1],"firstName":"Souk","lastName":"du Mellah","nationalId":"DEMO-M-0001","role":"MERCHANT"}))' "$DEMO_MERCHANT_PHONE")")
if [ "$(code "$r")" = 201 ]; then
  TEMP_PASSWORD=$(body "$r" | json temporaryPassword)
  t=$(login "$DEMO_MERCHANT_PHONE" "$TEMP_PASSWORD")
  r2=$(change_password "$(body "$t" | json token)" "$TEMP_PASSWORD" "$DEMO_MERCHANT_PASSWORD")
  [[ "$(code "$r2")" =~ ^20 ]] || die "changement du mot de passe commerçant refusé : $(body "$r2")"
  echo "  commerçant créé"
else
  echo "  non créé (HTTP $(code "$r")) : on suppose qu'il existe déjà"
fi
r=$(login "$DEMO_MERCHANT_PHONE" "$DEMO_MERCHANT_PASSWORD")
[ "$(code "$r")" = 200 ] || die "connexion du commerçant refusée (HTTP $(code "$r")) : $(body "$r")"
[ "$(body "$r" | json role)" = "MERCHANT" ] || die "ce compte n'a pas le rôle MERCHANT"
MERCHANT_USER_ID=$(body "$r" | json userId)

echo "== 3/3 Rattachement au commerçant $MERCHANT_ID"
r=$(gw PUT "/api/merchants/$MERCHANT_ID/users/$MERCHANT_USER_ID" "$ADMIN_TOKEN")
[ "$(code "$r")" = 200 ] || die "rattachement refusé (HTTP $(code "$r")) : $(body "$r")"
echo "  rattaché"

cat <<EOF

Espace commerçant : https://cartati-ensa.duckdns.org/commercant
Téléphone $DEMO_MERCHANT_PHONE et le mot de passe choisi.
EOF
