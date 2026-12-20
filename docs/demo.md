# Démonstration Sprint 1 — parcours de bout en bout

Procédure pour montrer le Sprint 1 sur l'environnement commun (`https://cartati-ensa.duckdns.org`).
Chaque étape indique les tickets Jira qu'elle couvre.

## Architecture

```mermaid
flowchart LR
    client([Acheteur]) -->|HTTPS| nginx[Nginx VM]
    nginx --> front[merchant-front<br/>boutique]
    nginx -->|/api| gw[Gateway<br/>JWT, routes]
    gw --> user[user-service<br/>login, JWT]
    gw --> merchant[merchant-service<br/>équipe A]
    merchant -->|autorisation| switch[switch-service<br/>équipe B]
    switch --> token[token-service]
    switch -->|routage BIN| issuer[issuer-service<br/>équipe C]
    porteur([Porteur]) -->|otp-demo, JWT CLIENT| gw
    gw -->|/api/v1/cardholder| issuer
```

Paiement en ligne : la boutique crée la transaction (A), le switch la route selon le BIN (B), l'émetteur
réserve les fonds et demande un OTP (C). Le porteur lit l'OTP dans l'application de sa banque (`otp-demo`),
le saisit dans la boutique, et l'émetteur autorise ou refuse. Tout le parcours partage le même `transactionId`.

## Préparation (la veille)

1. **Images à jour** : le dernier build de `main` est vert sur les 3 dépôts, avec les stages
   Images Docker et Déploiement exécutés (CFL-27, CFL-28, CFL-29).
2. **Services en bonne santé** sur la VM :
   ```bash
   docker ps --format "table {{.Names}}\t{{.Status}}"
   ```
   Tous `Up … (healthy)`, aucun redémarrage en boucle.
3. **Données de démo** (CFL-46, CFL-51), avec la nouvelle image de l'émetteur :
   ```bash
   cd cartati-issuer && bash deploy/seed-test-cards.sh
   ```
   Noter les 3 cartes affichées (numéro, expiration, CVV) et le téléphone et mot de passe du porteur.
4. **Application porteur** sur le PC de démonstration (CFL-48) :
   ```bash
   cd cartati-issuer/otp-demo
   OTP_DEMO_GATEWAY=https://cartati-ensa.duckdns.org python3 serve.py 8091
   ```
   puis ouvrir `http://127.0.0.1:8091/` et se connecter avec le porteur de démo.

## Parcours

| # | Action | Résultat attendu | Tickets |
|---|---|---|---|
| 1 | Ouvrir la boutique (PC et téléphone en données mobiles) | Catalogue, panier, page de paiement | CFL-36 |
| 2 | Payer avec la carte **Normal** | Étape « Confirmez le paiement » + référence du paiement | CFL-34, CFL-35, CFL-38, CFL-47, CFL-48 |
| 3 | Dans otp-demo, saisir la référence | Le code à 6 chiffres s'affiche (porteur propriétaire uniquement) | CFL-48, CFL-32 |
| 4 | Saisir un **mauvais** code | Message d'erreur et essais restants | CFL-48 |
| 5 | Saisir le bon code | Paiement accepté, code d'autorisation | CFL-47, CFL-48 |
| 6 | Payer avec la carte **Solde faible** (panier > 20 MAD) | Refus : solde insuffisant | CFL-47, CFL-23 |
| 7 | Payer avec la carte **Opposition** | Refus : carte bloquée | CFL-51, CFL-23 |
| 8 | Payer avec la carte Normal et un **mauvais CVV** | Refus : suspicion de fraude | CFL-47 |
| 9 | Démarrer un paiement et ne pas saisir l'OTP pendant 5 min | Refus automatique (OTP expiré) | CFL-48 |
| 10 | `docker logs cartati-merchant` / `cartati-switch` / `cartati-issuer` | Même `transactionId` sur A, B et C ; PAN masqué, jamais de CVV ni d'OTP | CFL-39, CFL-60 |
| 11 | `curl -i https://cartati-ensa.duckdns.org/api/transactions/x` sans jeton | `401` : la Gateway exige un JWT | CFL-32, CFL-33 |
| 12 | 5 connexions échouées sur un compte de test | Compte bloqué | CFL-19 |
| 13 | Montrer une PR : check Jenkins obligatoire + 1 approbation | Fusion impossible sans les deux | CFL-26, CFL-27 |
| 14 | Montrer le build Jenkins : tests de contrat C→B→A | Étape contrats verte | CFL-25, CFL-21, CFL-22 |
| 15 | Montrer les paquets GHCR (`b<build>-<sha7>` + `latest`) | Une image versionnée par service | CFL-28 |

## Si quelque chose ne va pas

- **« Aucune réponse du serveur »** : regarder `docker logs --since 5m cartati-issuer` puis `cartati-switch`.
- **Paiement « en attente » qui ne bouge plus** : si l'émetteur ne connaît pas la transaction, elle passe
  en refus « banque indisponible » au bout de 60 s (aucun débit).
- **otp-demo répond 401/403** : le porteur doit être propriétaire du compte de la carte, et son mot de passe
  provisoire doit avoir été changé (le script de données de démo le fait).
