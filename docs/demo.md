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
    porteur([Porteur]) -->|/porteur/, JWT CLIENT| gw
    gw -->|/api/v1/cardholder| issuer
```

Paiement en ligne : la boutique crée la transaction (A), le switch la route selon le BIN (B), l'émetteur
réserve les fonds et demande un OTP (C). Le porteur lit l'OTP dans l'application de sa banque (`/porteur/`),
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
   Les 3 cartes (numéro, expiration, CVV) sont affichées et gardées dans `~/cartati-demo-cards.txt`
   sur la VM (chmod 600). Garder aussi le téléphone et le mot de passe du porteur.
4. **Commerçant de démo** (CFL-57) : `bash deploy/seed-merchant.sh` sur la VM (utilisateur MERCHANT
   rattaché au commerçant M-0001 de la boutique).
5. **Application porteur** (CFL-48) : ouvrir `https://cartati-ensa.duckdns.org/porteur/` sur un téléphone
   et se connecter avec le porteur de démo. Ses paiements en attente et leurs codes s'y affichent seuls.

## Parcours

| # | Action | Résultat attendu | Tickets |
|---|---|---|---|
| 1 | Ouvrir la boutique (PC et téléphone en données mobiles) | Catalogue, panier, page de paiement | CFL-36 |
| 2 | Payer avec la carte **Normal** | Étape « Confirmez le paiement » + référence du paiement | CFL-34, CFL-35, CFL-38, CFL-47, CFL-48 |
| 3 | Sur le téléphone (`/porteur/`) | Le paiement apparaît avec son code et un compte à rebours (porteur propriétaire uniquement) | CFL-48, CFL-32 |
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
| 16 | Un agent essaie de créer un agent ou un commerçant | Refusé : seul l'administrateur crée agents et commerçants | CFL-18, CFL-57 |
| 17 | `/commercant` : se connecter avec le commerçant de démo | Ses transactions, les plus récentes d'abord, cartes masquées | CFL-57 |
| 18 | Filtrer par statut « Refusée », puis par dates ; changer de page | Seules les transactions correspondantes ; pagination | CFL-57 |
| 19 | `/commercant` avec le porteur de démo (rôle CLIENT) | « Ce compte n'est pas un compte commerçant » | CFL-57 |
| 20 | `/commercant` : « Capturer » sur une transaction acceptée | Passe à « Capturée » ; plus de bouton ; un 2e clic est impossible | CFL-70, CFL-69, CFL-50 |

## Si quelque chose ne va pas

- **« Aucune réponse du serveur »** : regarder `docker logs --since 5m cartati-issuer` puis `cartati-switch`.
- **Paiement « en attente » qui ne bouge plus** : si l'émetteur ne connaît pas la transaction, elle passe
  en refus « banque indisponible » au bout de 60 s (aucun débit).
- **Aucun paiement dans `/porteur/`** : le porteur doit être propriétaire du compte de la carte (cartes créées
  par le script) et son mot de passe provisoire doit avoir été changé (le script le fait).
