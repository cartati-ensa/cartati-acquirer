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
    porteur([Porteur]) -->|/banque/, JWT CLIENT| gw
    gw -->|/api/v1/cardholder| issuer
```

Paiement en ligne : la boutique crée la transaction (A), le switch la route selon le BIN (B), l'émetteur
réserve les fonds et demande un OTP (C). Le porteur lit l'OTP dans l'application de sa banque (`/banque/`),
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
5. **Application porteur** (CFL-48) : ouvrir `https://cartati-ensa.duckdns.org/banque/` sur un téléphone
   et se connecter avec le porteur de démo. Ses paiements en attente et leurs codes s'y affichent seuls.
6. **Espace Agence** (CFL-72), facultatif : se connecter sur `/banque/` avec un administrateur ou un agent pour créer
   un client, ouvrir son compte et émettre sa carte à l'écran, à la place du script. Un compte bloqué après 5 erreurs
   se débloque dans l'onglet « Accès » (administrateur).
7. **Mode panne** (CFL-43) : onglet « Pannes » de l'espace Agence (administrateur). Une panne reste active jusqu'à
   ce qu'on l'arrête ou que le switch redémarre : vérifier qu'aucune n'est active avant de commencer.
   Après 3 échecs sur 5 paiements, le switch refuse sans appeler la banque : attendre 15 s après l'arrêt de la panne.
8. **Réconciliation** (CFL-62) : onglet « Écarts » de l'espace Agence (administrateur). Pour avoir la journée en
   cours sans attendre la nuit, sur la VM :
   `docker run --rm --network cartati_cartati-network curlimages/curl -s -X POST "http://switch-service:8083/api/v1/admin/settlements?date=AAAA-MM-JJ"`

## Parcours

| # | Action | Résultat attendu | Tickets |
|---|---|---|---|
| 1 | Ouvrir la boutique (PC et téléphone en données mobiles) | Catalogue, panier, page de paiement | CFL-36 |
| 2 | Payer avec la carte **Normal** | Étape « Confirmez le paiement » + référence du paiement | CFL-34, CFL-35, CFL-38, CFL-47, CFL-48 |
| 3 | Sur le téléphone (`/banque/`) | Le paiement apparaît avec son code et un compte à rebours (porteur propriétaire uniquement) | CFL-48, CFL-32 |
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
| 21 | Espace commerçant, onglet **Terminal** : taper un montant, insérer la carte Normal | Accepté tout de suite, sans CVV ni code ; ticket imprimé, puis « Encaisser » | CFL-37 |
| 22 | Même terminal, même carte avec une **date passée** (ex. 01/26) | Refusé par la banque, aucun montant débité | CFL-37, CFL-23 |

## Si quelque chose ne va pas

- **« Aucune réponse du serveur »** : regarder `docker logs --since 5m cartati-issuer` puis `cartati-switch`.
- **Paiement « en attente » qui ne bouge plus** : si l'émetteur ne connaît pas la transaction, elle passe
  en refus « banque indisponible » au bout de 60 s (aucun débit).
- **Aucun paiement dans `/banque/`** : le porteur doit être propriétaire du compte de la carte (cartes créées
  par le script) et son mot de passe provisoire doit avoir été changé (le script le fait).


## CFL-71 — scénarios d'intégration

**Les treize scénarios sont réussis sur la VM le 30 décembre 2026 : voir « Résultats ».** Le guide Sprint 1 ci-dessus est conservé. La [matrice des treize scénarios](cfl71-scenarios.md) précise les préconditions, HTTP/statuts/codes, preuves, dépendances et remise en état.

Re-vérification du **22 décembre 2026** (routes publiées sur `main`, pas les images déployées) : les endpoints des huit cas exécutables sont inchangés ; la chaîne aval des cas bloqués existe désormais (C reversal/refunds CFL-49/CFL-50, relais B cancel/refunds CFL-69), mais les maillons manquants restent chez leurs responsables (acquéreur A : CFL-58 ; switch B : CFL-41 ; B/C : CFL-61/CFL-62). Détail dans la [matrice](cfl71-scenarios.md#re-vérification-des-interfaces--22-décembre-2026).

Re-vérification du **23 décembre 2026** : le cas **timeout/annulation automatique (`timeout_reversal`) devient réalisable** grâce à CFL-41 (TimeLimiter + reversal automatique côté switch B) piloté depuis A par la route encadrant CFL-43 (`/api/v1/admin/failure-mode`, ADMIN). Restent bloqués : banque indisponible (CFL-41 livré mais `BANQUE_INDISPONIBLE` renvoie 503 sans reversal → attendu à arbitrer), remboursements (CFL-58, acquéreur A), réconciliation (CFL-61 côté B expose un déclencheur **interne** `POST /api/v1/admin/settlements` non exposé par la Gateway ; la réconciliation CFL-62 côté émetteur C reste à faire). **Aucune panne n'a été déclenchée dans cette préparation.** Détail dans la [matrice](cfl71-scenarios.md#re-vérification-des-interfaces--23-décembre-2026).

Mise à jour du **25 décembre 2026** : l'entrée commerçant des remboursements est écrite côté acquéreur A (CFL-58, `POST /api/transactions/{id}/refunds`), mais ni fusionnée ni déployée à cette date. Les cas `full_refund` et `partial_refund` restent à ajouter au runner. Détail dans la [matrice](cfl71-scenarios.md#mise-à-jour-cfl-58--25-décembre-2026).

Re-vérification du **28 décembre 2026** : CFL-58 (acquéreur A) et CFL-62 (émetteur C) fusionnés sur `main`. **`full_refund`, `partial_refund`, `missing_reconciliation` et `bank_unavailable` désormais exécutables.** Les treize cas sont préparés sous réserve des fixtures et des créneaux coordonnés. Voir [matrice](cfl71-scenarios.md#re-vérification--28-décembre-2026). **Treize scénarios réussis sur la VM le 30/12 : voir « Résultats ».** **Risque CFL-75 (anti-fraude)** : 20 points par refus récent par carte, refus automatique à 100 points — prévoir des cartes dédiées aux remboursements et espacer les relances.

Le runner `deploy/cfl71.py` utilise Python 3 standard et les outils curl/Docker déjà employés par les scripts de démonstration. Par défaut et en `--check-config`, il ne déclenche aucune panne, ne change aucune configuration et ne provisionne pas de données. Le mode explicite `--execute` crée/capture des paiements de test. **Deux cas activent une panne globale sur le switch** (`timeout_reversal` et `bank_unavailable`), uniquement si `faultModeSlotConfirmed: true` et une identité `staff` **ADMIN** sont fournies. `timeout_reversal` active `BANQUE_LENTE` le temps d'un seul paiement. `bank_unavailable` active `BANQUE_INDISPONIBLE` et enchaîne jusqu'à 6 paiements jusqu'au premier refus ; le circuit disjoncteur reste ouvert environ 15 s après la désactivation, ce cas est donc exécuté en dernier. Dans les deux cas, le runner désactive la panne **au mieux** et confirme le retour à `mode=null` (toute désactivation non confirmée est signalée, jamais présentée comme garantie). Leur exécution sur l'environnement commun exige un créneau coordonné et des fixtures réservées.

### Préparation hors ligne

Depuis la racine de ce dépôt, une commande produit la liste des treize cas et un dossier de résultats **sans aucun appel réseau** :

```bash
python3 deploy/cfl71.py
```

Le code de sortie est **2**, car aucun scénario réel n'est validé. Les fichiers `results.md` et `results.json` sont créés dans un nouveau dossier sous `~/cartati-cfl71-results/`. L'option `--output /chemin/nouveau-dossier` permet de choisir un dossier; un dossier existant n'est jamais écrasé.

Pour les tests du runner avec transport en mémoire (sans VM/API réelle) :

```bash
PYTHONDONTWRITEBYTECODE=1 python3 -m unittest discover -s deploy -p test_cfl71.py -v
```

**Anti-fraude CFL-75 — contraintes d'exécution.** CFL-75 cumule les refus récents **par carte et par commerçant** : chaque refus ajoute des points et le score peut dépasser le seuil assez vite pour que la réponse devienne `SUSPICION_FRAUDE` au lieu du résultat attendu. Deux règles à respecter avant tout lancement de `--execute` :
- **Attendre au moins 10 minutes entre deux exécutions complètes.** Seuls les refus des 10 dernières minutes comptent dans le score ; attendre dissipe le cumul.
- **Ne pas lancer entre 1 h et 5 h (heure du Maroc).** L'anti-fraude ajoute 20 points la nuit, ce qui rapproche du seuil de 100.

### Préparation automatique sur la VM

`deploy/cfl71_prepare.py` fait les étapes 2 à 4 ci-dessous : il crée deux comptes et une carte par scénario au nom du porteur de démonstration, puis écrit la configuration privée. Le porteur et le commerçant de démonstration doivent exister (`seed-test-cards.sh`, `seed-merchant.sh`).

```bash
sudo python3 cfl71_prepare.py /root/cfl71.json                      # téléphones et mots de passe demandés
sudo python3 cfl71.py --config /root/cfl71.json --check-config
```

La carte virtuelle du cas « carte expirée » expire **2 h** après la préparation : lancer `--execute` ensuite. Les deux cas de panne restent bloqués tant que `faultModeSlotConfirmed` vaut `false`. Le fichier contient des mots de passe et des numéros de cartes : le supprimer après la démonstration.

### Préparer le créneau de démonstration

1. Confirmer les versions réellement déployées de A, B et C, puis la santé des services, avec les responsables. Les SHA `preparedAgainst` et `reverifiedAgainst` du rapport décrivent le code lu pour préparer et re-vérifier le script; ils ne prouvent pas le déploiement.
2. Préparer une copie privée de `deploy/cfl71.example.json` hors du dépôt, par exemple `~/.config/cartati/cfl71.json`, protégée par `chmod 600`. Remplir les connexions existantes ADMIN/AGENT, CLIENT et MERCHANT, le vrai merchantId et les fixtures décrites dans la matrice. Ne pas recopier de données de cartes dans Git, Jira ou les résultats. Aucun accès au fichier privé des cartes n'est requis pendant la préparation du code. Laisser `faultModeSlotConfirmed: false` sauf pour un créneau dédié aux cas `timeout_reversal` et `bank_unavailable` (voir ci-dessous) ; ces deux cas exigent en plus une identité `staff` **ADMIN**.
3. Réserver l'usage des comptes/cartes pendant le passage et confirmer le rattachement MERCHANT. Vérifier fonds et plafonds. Les cas `accepted` et `duplicate` capturent chacun leur montant ; `partial_refund` laisse un débit net de `amountCents − refundAmountCents`. Ces débits et leurs effets sur les plafonds sont conservés.
4. Vérifier la configuration hors ligne :

```bash
python3 deploy/cfl71.py --config ~/.config/cartati/cfl71.json --check-config
```

Cette commande vérifie uniquement le fichier et les déclarations de fixtures. Son succès ne valide aucun scénario. Les fixtures manquantes restent signalées.

### Commande de démonstration — à lancer lors du créneau coordonné

```bash
python3 deploy/cfl71.py --config ~/.config/cartati/cfl71.json --execute
```

Chaque cas consigne attendu/obtenu, HTTP, transactionId lorsqu'il a été reçu, états A/C et variations du solde/de la réservation. Le script s'arrête au premier écart d'exécution et n'effectue aucun nouvel essai automatique d'un POST. Les étapes déjà reçues restent enregistrées; retrouver toute création incertaine à partir de son orderReference avant de reprendre.

Les cas `timeout_reversal` (cas 9) et `bank_unavailable` (cas 8) activent une **panne globale** sur le switch commun : ne les exécuter que dans un créneau isolé, avec `faultModeSlotConfirmed: true` et une identité ADMIN. Le runner refuse d'activer une panne si une autre est déjà active. `timeout_reversal` active `BANQUE_LENTE` le temps d'un seul paiement ; `bank_unavailable` active `BANQUE_INDISPONIBLE` et enchaîne jusqu'à 6 paiements jusqu'au premier refus (circuit ouvert ~15 s). Dans les deux cas, le runner désactive **au mieux** et confirme `mode=null` par un GET. La désactivation n'est **pas garantie** (réseau en échec, `mode` encore actif, arrêt brutal) : toute incertitude est consignée dans `results.md` (`faultModeCleanupConfirmed=false`) et sur `stderr`, le cas est alors marqué `ECHEC` et le code de sortie est **1** (jamais de succès affiché avec une panne non confirmée). Si la désactivation n'est pas confirmée : arrêter la panne manuellement (`DELETE /api/v1/admin/failure-mode`), vérifier `mode=null`, puis contrôler les réservations. Procédure complète : [matrice, cas 9](cfl71-scenarios.md#cas-9-timeout_reversal--procédure-des-essais-réels-et-prérequis-de-coordination).

| Code de sortie de la démonstration | Signification |
|---|---|
| 0 | Les treize scénarios obligatoires ont réellement réussi |
| 1 | Un écart, une interruption ou une erreur de préparation/transport empêche la validation |
| 2 | Aucun échec constaté, mais au moins un scénario bloqué ou non exécuté |

### Résultats

**Exécution du 30 décembre 2026 vers 11 h 45 UTC, sur la VM commune : 13 scénarios réussis sur 13** (exécution `a31b4fa2531e`, code de sortie 0).

| Scénario | Obtenu sur la VM |
|---|---|
| Paiement accepté | REUSSI |
| Solde insuffisant | REUSSI |
| Carte bloquée | REUSSI |
| Carte expirée | REUSSI |
| Plafond dépassé | REUSSI |
| OTP invalide | REUSSI |
| Suspicion de fraude | REUSSI |
| Banque indisponible | REUSSI |
| Timeout puis annulation automatique | REUSSI |
| Même demande envoyée deux fois | REUSSI |
| Remboursement total | REUSSI |
| Remboursement partiel | REUSSI |
| Transaction manquante en réconciliation | REUSSI |

- **Relance du 30 décembre vers 21 h 10 UTC, après l'ajout des notifications Kafka (CFL-30) : 13 sur 13** (exécution
  `740179a42548`, code de sortie 0). Versions déployées, lues sur la VM : acquéreur `69ba370`, switch `df724d8`,
  émetteur `241ef09`. Aucun changement dans les attendus.
- **Notifications (CFL-30), vérifiées à la main ensuite :** un paiement, puis un remboursement partiel ; les deux nouvelles
  sont arrivées dans Atlas Banque.
- **Versions de la première exécution :** `main` de l'acquéreur `ddf320c`, du switch `489846d` et de l'émetteur `d009400`.
- **Données :** comptes, cartes et commerçant réservés à CFL-71 ; aucune donnée de démonstration modifiée.
- **Carte expirée :** carte virtuelle CFL-53 réellement expirée, 2 heures après sa création.
- **Pannes :** les deux modes panne ont été désactivés et contrôlés par le runner à la fin de chaque scénario.
- **Anomalie trouvée le 28 décembre :** `GET /api/v1/reconciliation/files` répondait HTTP 500 quand `settlementDate` était fourni. Corrigé côté émetteur (CFL-62). Le runner filtre lui-même la date et n'en dépend plus.

Le runner ne simule pas de réussite et n'appelle pas directement B ou C pour masquer une route manquante.

Après chaque nouvelle exécution, mettre à jour ici: date UTC, versions/images déployées vérifiées, références des résultats relus, résultats des treize cas, anomalies et actions correctives, puis contrôle des soldes/réservations résiduels.
