#!/usr/bin/env bash
# CFL-31 : déploie sur k3s les images d'une équipe. Appelé par Jenkins (étape « Déploiement k3s »).
#   deploy-k8s.sh <acquirer|switch|issuer> <tag>
# KUBECONFIG doit pointer vers le compte jenkins-deployer. En cas d'échec, les images précédentes reviennent.
set -euo pipefail

EQUIPE="${1:?usage : deploy-k8s.sh <acquirer|switch|issuer> <tag>}"
TAG="${2:?tag manquant}"
KUBECTL="${KUBECTL:-/opt/cartati/deploy/kubectl}"
REGISTRE="${REGISTRE:-ghcr.io/cartati-ensa}"
ATTENTE="${ATTENTE:-360s}"

case "$EQUIPE" in
  acquirer) SERVICES="discovery-service gateway-service user-service merchant-service merchant-front" ;;
  switch)   SERVICES="switch-service token-service" ;;
  issuer)   SERVICES="issuer-service cardholder-front" ;;
  *) echo "Équipe inconnue : $EQUIPE" >&2; exit 2 ;;
esac
[[ "$TAG" =~ ^[A-Za-z0-9_][A-Za-z0-9._-]{0,127}$ ]] || { echo "Tag invalide : $TAG" >&2; exit 2; }

k() { "$KUBECTL" -n cartati "$@"; }

# Toutes les images actuelles sont lues AVANT le premier changement, pour pouvoir y revenir.
declare -A AVANT
for s in $SERVICES; do
  AVANT[$s]="$(k get deployment "$s" -o jsonpath='{.spec.template.spec.containers[0].image}')"
done

MODIFIES=""
retour() {
  echo "Échec : retour aux images précédentes" >&2
  for s in $MODIFIES; do k set image "deployment/$s" "$s=${AVANT[$s]}" || true; done
  for s in $MODIFIES; do k rollout status "deployment/$s" --timeout="$ATTENTE" || true; done
  exit 1
}

# Un service à la fois : deux JVM qui démarrent ensemble suffisent à ralentir la VM.
for s in $SERVICES; do
  echo "== $s : ${AVANT[$s]} -> $REGISTRE/$s:$TAG"
  MODIFIES="$MODIFIES $s"
  k set image "deployment/$s" "$s=$REGISTRE/$s:$TAG" || retour
  k rollout status "deployment/$s" --timeout="$ATTENTE" || retour
done
echo "Déploiement k3s de $EQUIPE ($TAG) terminé."
