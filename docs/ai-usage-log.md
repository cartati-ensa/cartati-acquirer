# Journal d'usage de l'IA — Projet CARTATI

Projet SOA CARTATI · Équipes : **Acquirer** (CFL), **Switch**, **Issuer**

---

## Consignes

- Ajouter une entrée pour chaque utilisation **significative** : génération de code, conception d'architecture, rédaction de documentation, débogage assisté. Les reformulations rapides ou les recherches ponctuelles n'ont pas à être consignées.
- Une entrée = une utilisation distincte. Ne pas regrouper plusieurs demandes sans lien.
- Les champs **Éléments corrigés** et **Pourquoi ?** sont obligatoires dès qu'une correction a été apportée.
- Ne jamais coller de mots de passe, tokens, clés API ou données personnelles dans ce fichier.
- Ajouter chaque nouvelle entrée en bas de la section de son équipe, dans l'ordre chronologique.
- Committer ce fichier sur la même branche que le code concerné, avec le message `CFL-xx doc: journal IA`.

---

## Modèle d'entrée

```markdown
---

### Entrée N — <Titre court>

| Auteur | Date | Ticket | Outil IA |
|--------|------|--------|----------|
| Prénom Nom | AAAA-MM-JJ | CFL-xx | Amazon Q / Copilot / ChatGPT / autre |

**Demande adressée à l'IA**
> Ce qui a été demandé (prompt exact ou résumé fidèle).

**Proposition de l'IA**
> Ce que l'IA a produit (résumé ; pas besoin de tout coller).

**Éléments conservés**
> Ce qui a été utilisé tel quel ou avec des ajustements mineurs.

**Éléments corrigés ou rejetés**
> Ce qui a été modifié, supprimé ou ignoré. Mettre « Aucun » si tout a été conservé.

**Pourquoi ?**
> Raison des corrections (erreur technique, non-conformité aux conventions, sécurité, etc.). Mettre « N/A » si aucune correction.

**Résultat final**
> Ce qui a été intégré au projet et comment.
```

---

## Équipe Acquirer (CFL)

### Entrée 1 — Jenkinsfile : push retry et label OCI sur les images Docker

| Auteur | Date | Ticket | Outil IA |
|--------|------|--------|----------|
| Bahae Mekrane | 2026-12-16 | CFL-28 | Claude (Anthropic) |

**Demande adressée à l'IA**
> Améliorer le stage « Images Docker » du Jenkinsfile : ajouter une logique de réessai en cas de timeout du registre GHCR, garantir le `docker logout` même en cas d'échec, et relier les images au dépôt GitHub via un label OCI pour que les droits soient hérités automatiquement.

**Proposition de l'IA**
> L'IA a produit une fonction shell `push_retry()` avec trois tentatives espacées de 15 secondes, un `trap` pour le logout, et l'ajout du label `org.opencontainers.image.source` dans chaque `docker build`. Les deux modifications ont été commitées séparément (`857d1ec` et `5bbc2a1`), avec `noreply@anthropic.com` comme auteur Git — ce qui confirme que le code a été généré et appliqué directement par l'IA.

**Éléments conservés**
> La fonction `push_retry()` avec trois essais et le délai de 15 s, le `trap 'docker logout ...' EXIT`, le label `org.opencontainers.image.source` dans chaque `docker build`.

**Éléments corrigés ou rejetés**
> Aucun : code relu, puis accepté tel quel.

**Pourquoi ?**
> N/A

**Résultat final**
> Code intégré dans `Jenkinsfile` (commits `857d1ec` et `5bbc2a1`), mergé dans `main` via PR #21.

---

### Entrée 2 — Masquage du PAN, CVV et OTP dans les logs (CFL-60)

| Auteur | Date | Ticket | Outil IA |
|--------|------|--------|----------|
| Bahae Mekrane | 2026-12-13 | CFL-60 | Claude (Anthropic) |

**Demande adressée à l'IA**
> Réaliser le ticket CFL-60 : aucun numéro complet, CVV ou OTP dans les logs, avec un test qui le vérifie.

**Proposition de l'IA**
> Masquer au moment d'écrire le log, dans la configuration de Logback, pour les messages et pour les erreurs. Les développeurs n'ont donc rien à appeler eux-mêmes.

**Éléments conservés**
> `PanMasker`, les deux convertisseurs Logback, l'identifiant de transaction dans chaque ligne de log, et leurs tests.

**Éléments corrigés ou rejetés**
> `converterClass` remplacé par `class` dans `logback-spring.xml` (commit `7b20d53`).

**Pourquoi ?**
> La première version utilisait un attribut déprécié de Logback, signalé par un avertissement.

**Résultat final**
> `PanMasker`, `MaskingMessageConverter`, `MaskingThrowableConverter` et `logback-spring.xml` intégrés dans `merchant-service` (commit `fc49051`), mergé via PR #3.

---

### Entrée 3 — Boutique Angular et page de paiement (CFL-36)

| Auteur | Date | Ticket | Outil IA |
|--------|------|--------|----------|
| Bahae Mekrane | 2026-12-15 | CFL-36 | Claude (Anthropic) |

**Demande adressée à l'IA**
> Réaliser le ticket CFL-36 : catalogue, panier et page de paiement (carte, expiration, CVV, puis OTP), avec le résultat accepté, refusé ou en attente.

**Proposition de l'IA**
> Une boutique Angular, « Souk du Mellah », avec une API de paiement simulée en attendant l'appel au switch (CFL-35).

**Éléments conservés**
> Le parcours complet, le numéro de carte jamais affiché en entier, et le formulaire vidé à l'envoi.

**Éléments corrigés ou rejetés**
> Les comptes clients de la boutique (inscription, connexion) ont été retirés avant la fusion (commit `399453e`).

**Pourquoi ?**
> Le cahier des charges demande une boutique de démonstration et une page de paiement, pas de comptes clients : le paiement se fait sans compte.

**Résultat final**
> Boutique Angular intégrée dans `merchant-front/` (commits `4afadfa` à `399453e`), mergée via PR #13 et PR #20.

---

### Entrée 4 — Implémentation de l'appel au Switch (CFL-5/CFL-35)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Tifawt Ziam | 2026-12-16 | CFL-35 | Amazon Q |

**Demande adressée à l'IA**

> Implémenter la communication entre le service Acquirer et le Switch conformément au contrat d'intégration A→B (CFL-21). L'objectif était de créer un client HTTP permettant d'envoyer une demande d'autorisation, de soumettre un OTP et de gérer les erreurs de communication, notamment les timeouts et les indisponibilités du Switch.

**Proposition de l'IA**

> Amazon Q a proposé une implémentation basée sur `RestClient` de Spring, avec un timeout configurable, les méthodes d'autorisation et de soumission de l'OTP, ainsi que leur intégration dans `TransactionService`. La proposition incluait également la gestion des exceptions réseau, la vérification de cohérence des réponses et la conservation du statut `EN_ATTENTE` en cas d'absence de réponse du Switch.

**Éléments conservés**

> L'utilisation de `RestClient` pour les appels HTTP, la séparation de la communication avec le Switch dans `SwitchClient`, la configuration du timeout, les méthodes d'autorisation et de soumission de l'OTP, ainsi que le principe de validation des réponses avant leur application à la transaction.

**Éléments corrigés ou rejetés**

> L'en-tête `X-Transaction-Id`, obligatoire selon le contrat A→B, était absent de la première proposition pour l'appel de soumission de l'OTP. Il a été ajouté.
>
> La comparaison des montants avec `BigDecimal.equals()` a également été corrigée en utilisant `Money.same()` afin de comparer les valeurs monétaires indépendamment de leur échelle décimale.

**Pourquoi ?**

> Le contrat A→B impose la transmission de l'identifiant de transaction dans les appels concernés. Son absence pouvait entraîner un non-respect du contrat d'intégration.
>
> Par ailleurs, `BigDecimal.equals()` tient compte de l'échelle décimale : `15.0` et `15.00` ne sont donc pas considérés comme égaux. Une comparaison adaptée aux valeurs monétaires était nécessaire pour éviter le rejet injustifié de réponses valides.

**Résultat final**

> Le client `SwitchClient` et son intégration dans `TransactionService` ont été réalisés dans le service `merchant-service`. Les modifications sont associées au commit `1aee8c2` et à la PR #16.

---
### Entrée 5 — Transmission de la demande d'autorisation au Switch (CFL-5 / CFL-35)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Tifawt Ziam | 2026-12-16 | CFL-5 / CFL-35 | Amazon Q |

**Demande adressée à l'IA**

> Implémenter la transmission d'une demande d'autorisation depuis le service Acquirer vers le Switch, conformément au contrat d'intégration A→B.
>
> L'objectif était de mettre en place les appels HTTP nécessaires, de gérer les délais d'attente et les erreurs de communication, puis d'enregistrer la réponse du Switch en mettant à jour le statut de la transaction.
>
> Une attention particulière devait être portée au comportement en cas d'absence de réponse : une transaction ne doit jamais être considérée comme autorisée par défaut.

**Proposition de l'IA**

> Amazon Q a proposé un client HTTP `SwitchClient` basé sur `RestClient` de Spring pour communiquer avec le Switch. La solution comprenait l'envoi de la demande d'autorisation, la soumission de l'OTP, la configuration d'un timeout et la gestion des exceptions réseau.
>
> L'IA a également proposé l'intégration de cette communication dans `TransactionService`, avec vérification de la cohérence de la réponse avant la mise à jour de la transaction.

**Éléments conservés**

> La séparation de la communication HTTP dans `SwitchClient`, l'utilisation de `RestClient`, la configuration du timeout, la transmission de l'identifiant de transaction dans l'en-tête `X-Transaction-Id` et le traitement de la réponse dans `TransactionService`.
>
> Le principe de conserver le statut `EN_ATTENTE` lorsqu'aucune réponse exploitable n'est reçue a également été retenu.

**Éléments corrigés ou rejetés**

> L'en-tête `X-Transaction-Id`, absent de la première proposition pour l'appel de soumission de l'OTP, a été ajouté afin de respecter le contrat A→B.
>
> La comparaison des montants basée sur `BigDecimal.equals()` a été remplacée par `Money.same()` pour éviter les différences liées à l'échelle décimale.
>
> Les réponses incohérentes ou non reconnues ne sont pas appliquées à la transaction.

**Pourquoi ?**

> Le respect du contrat A→B est indispensable pour assurer l'interopérabilité entre Acquirer et Switch.
>
> La gestion explicite des timeouts et des erreurs réseau permet d'éviter qu'une absence de réponse soit interprétée comme une autorisation. La transaction doit rester `EN_ATTENTE` tant qu'aucune réponse valide ne permet de déterminer son statut.
>
> L'utilisation de `Money.same()` garantit une comparaison adaptée aux montants monétaires.

**Résultat final**

> Le client `SwitchClient` et son intégration dans `TransactionService` ont été réalisés dans le service `merchant-service`.
>
> L'implémentation permet de transmettre les demandes d'autorisation au Switch, de traiter les réponses reçues et de conserver le statut `EN_ATTENTE` en cas d'absence de réponse.
>
> Les modifications sont associées au commit `1aee8c2` et à la PR #16.

---

### Entrée 6 — Script de déploiement et Docker Compose de production (CFL-16/CFL-29)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Tifawt Ziam | 2026-12-17 | CFL-29 | Amazon Q |

**Demande adressée à l'IA**

> Mettre en place et fiabiliser le déploiement des services Acquirer sur la VM Oracle Cloud Infrastructure (OCI). Le travail portait sur la centralisation de la configuration Docker Compose, la création d'un script `deploy.sh` exécuté par Jenkins avec les paramètres de l'équipe et du tag d'image, ainsi que la gestion du réseau Docker partagé `cartati-net` entre les trois équipes.
>
> Il fallait également prévoir une vérification de la présence du fichier `.env` sur la VM afin d'éviter de bloquer le pipeline lorsque l'environnement de déploiement n'était pas encore configuré.

**Proposition de l'IA**

> Amazon Q a proposé un script `deploy.sh` chargé de vérifier l'environnement, de s'authentifier auprès de GHCR, de préparer les fichiers de déploiement, de vérifier ou créer le réseau Docker partagé, puis de récupérer les images et de démarrer les services avec Docker Compose.

> La proposition comprenait également un fichier `docker-compose.yml` centralisant les services Acquirer, leurs variables d'environnement, leurs healthchecks et leurs dépendances.

**Éléments conservés**

> La séparation entre le script de déploiement et la configuration Docker Compose, la vérification préalable du fichier `.env`, la gestion de l'authentification GHCR avec nettoyage de session, la création conditionnelle du réseau `cartati-net`, ainsi que le mécanisme de récupération des images et de démarrage des conteneurs.

> Le principe des healthchecks et des dépendances `depends_on` avec `condition: service_healthy` a également été retenu pour améliorer la fiabilité du démarrage des services.

**Éléments corrigés ou rejetés**

> Plusieurs ajustements ont été apportés pendant la mise au point du déploiement :
>
> - Remplacement de certaines opérations de copie par `install -m 644` pour maîtriser les permissions des fichiers déployés.
> - Restriction de l'exposition des ports afin de limiter l'accès direct aux services depuis l'extérieur de la VM.
> - Ajout de vérifications préalables de l'environnement Docker Compose pour détecter les problèmes de configuration plus tôt.
> - Adaptation de la fonction d'attente des services afin de tenir compte de leur état de santé avant de considérer le démarrage comme terminé.

**Pourquoi ?**

> Ces ajustements visaient à améliorer la sécurité et la fiabilité du déploiement.
>
> La maîtrise des permissions évite des problèmes d'accès aux fichiers. La limitation des ports exposés réduit la surface d'exposition des services. Les vérifications préalables et les healthchecks permettent de détecter les problèmes d'environnement et de disponibilité avant de poursuivre le déploiement.

**Résultat final**

> Le script `deploy/deploy.sh` et la configuration `deploy/docker-compose.yml` ont été intégrés au dépôt. Les modifications sont associées notamment aux commits `4cc5c2b` et `b7d5646`, ainsi qu'aux PR #22 et #24.
>
> La documentation de l'infrastructure est disponible dans `deploy/README.md` (commit `00957b2`). Le déploiement a été réalisé sur la VM OCI.

---

### Entrée 7 — Annulation et remboursement par le commerçant (CFL-58)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Tifawt Ziam | 2026-12-25 | CFL-58 | Claude Code (Anthropic) |

**Demande adressée à l'IA**

> Donner le code à intégrer pour annuler ou rembourser un paiement depuis l'espace commerçant, en précisant où l'ajouter et pourquoi : annulation avant capture, remboursement après, cumul inférieur ou égal au montant capturé, relecture de l'état sur un 409, motifs `MERCHANT_CANCEL` et `ACQUIRER_TIMEOUT`. Ensuite, vérifier que ce code respecte le cahier des charges et ajouter ce qui manquait.

**Proposition de l'IA**

> - Backend : routes `/cancel` et `/refunds`, méthodes `cancel` et `refund` de `SwitchClient`, enregistrement du remboursement avant l'appel au switch, tâche de fond `UnansweredPaymentJob` pour les paiements sans réponse.
> - Front : boutons « Annuler » et « Rembourser » dans l'espace commerçant.
> - Tests : unitaires, d'intégration (switch simulé) et de contrat A → B.

**Éléments conservés**

> La structure proposée, appliquée au projet sous forme de patch, puis les corrections ci-dessous.
>
> le code a été comparé aux critères du ticket (annulation avant capture, remboursement après, cumul inférieur ou égal au montant capturé, passage par B jusqu'à C) et aux règles communes du cahier des charges (idempotence, `transactionId` dans les logs, montants en `BigDecimal`, jamais de second débit après un timeout). Sur un 409, l'état de la transaction est relu avant d'afficher une erreur, comme demandé dans le ticket.
>
> Le build Jenkins de la branche CFL-58 a réussi les tests du `merchant-service` (127), du socle (26) et du front (70). Il n'a échoué qu'à l'étape « Contrats C->B->A », dans `issuer-service`, sur la référence d'émetteur épinglée (`7b1911b`) : l'erreur ne vient pas du code de ce ticket, et elle a été signalée à l'équipe Issuer.

**Éléments corrigés ou rejetés**

> - **Risque de double remboursement partiel** dans la première version de l'écran : après une réponse perdue, rouvrir le formulaire créait un nouveau `refundId`. L'écran reprend maintenant le même remboursement, et un test couvre ce cas.
> - `transactionId` absent d'un message de log (conflit optimiste) : ajouté.
> - Tests de contrat manquants pour l'annulation et le remboursement : ajoutés. La référence du switch dans le `Jenkinsfile` passe à `5aa6512`, car l'ancienne ne contenait pas ces contrats.
> - Identifiant `analytics` ajouté par Angular CLI dans `angular.json` : à ne pas committer.

**Pourquoi ?**

> Le double remboursement est une erreur métier que les premiers tests ne détectaient pas : elle a été trouvée en comparant le code au cahier des charges (règle 3, idempotence). Le log corrigé répond à la règle 2 (identifiant présent dans tous les logs). Les tests de contrat évitent de casser l'intégration avec le switch.

**Résultat final**

> Tests réussis en local : 127 backend, 70 front et 6 de contrat A → B. Le parcours réel A → B → C sur la VM reste à vérifier après le déploiement.
>
> Limite connue : dans les chemins capture, remboursement et annulation après timeout, certaines lignes de log ont encore un `transactionId` vide dans le contexte de log (MDC). À corriger avant la soutenance.
>


---

### Entrée 8 — Relevé journalier du commerçant (CFL-59)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Tifawt Ziam | 2026-12-26 | CFL-59 | Claude Code (Anthropic) |

**Demande adressée à l'IA**

> Donner le code d'un relevé des encaissements du jour pour le commerçant : totaux par statut en `BigDecimal` et export simple. Ensuite, ajouter un bouton de téléchargement en PDF, avec une mise en page cohérente avec le thème du projet, et documenter cette partie.

**Proposition de l'IA**

> - Backend : routes `daily-statement` et `daily-statement.csv`, totaux calculés par une seule requête groupée par statut.
> - Front : onglet « Relevé » avec le choix du jour, les totaux et l'export CSV.
> - Dans un second temps : export PDF mis en page dans le navigateur avec jsPDF.
> - Tests : totaux, bornes du jour en UTC, contenu du CSV, droits d'accès, génération et téléchargement du PDF.

**Éléments conservés**

> La structure proposée et les deux formats d'export, CSV et PDF.
>
> le critère du ticket est « CSV ou PDF ». Les deux formats ont été gardés pour couvrir les deux lectures du critère. Les totaux par statut sont calculés côté serveur en `BigDecimal`, et le jour est borné en UTC (règle des dates ISO 8601 UTC du cahier des charges). Le CSV et le PDF affichent les mêmes montants que l'écran, puisqu'ils viennent de la même réponse du serveur.

**Éléments corrigés ou rejetés**

> - Export CSV seul, proposé au départ : jugé insuffisant, le PDF a été demandé en plus.
> - `merchantId` absent de la réponse du relevé : ajouté, pour que le PDF affiche le commerçant connecté et non une valeur fixe.
> - Modules de jsPDF inutiles au relevé (`canvg`, `dompurify`, `html2canvas`) : exclus du build.

**Pourquoi ?**

> Le CSV sert à reprendre les chiffres dans un tableur, le PDF à les lire, les imprimer ou les transmettre. Les totaux viennent toujours du serveur : l'écran, le CSV et le PDF affichent donc les mêmes montants.
>
> Le relevé suit la date de création du paiement, comme les filtres de la liste. Suivre la date de capture demanderait une nouvelle colonne en base : ce choix reste à confirmer avec l'équipe.

**Résultat final**

> Tests réussis en local : 132 backend et 79 front. Les téléchargements PDF et CSV ont été essayés dans Chrome en mode démo. L'essai avec le vrai backend sur la VM reste à faire après le déploiement.
>


---

### Entrée 9 — Paiement par QR code au terminal et relecture des montants (CFL-37)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-25 | CFL-37 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Développer la lecture du QR code du portefeuille au terminal, et ajouter une confirmation avant les actions sensibles : on peut taper 160 au lieu de 150 sans dépasser le maximum autorisé.

**Proposition de l'IA**

> - Lecture par la caméra dans le navigateur, format `CARTATI1:<token>:<cryptogram>`, route `POST /api/transactions/terminal/qr`.
> - Remboursement et annulation relus dans une fenêtre qui écrit le montant en chiffres et en lettres.

**Éléments conservés**

> Le format du QR (ni numéro de carte ni montant) et la fenêtre de relecture.

**Éléments corrigés ou rejetés**

> La confirmation du montant ne figurait pas dans le ticket : elle a été demandée après avoir utilisé l'écran.

**Pourquoi ?**

> Aucune règle du serveur ne peut détecter un montant faux mais possible : seule la personne le peut, si on le lui montre.

**Résultat final**

> Trois essais réels sur la VM : paiement accepté, même QR refusé la deuxième fois, nouveau QR accepté.

---

### Entrée 10 — Spring Security à la Gateway (CFL-76)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-28 | CFL-76 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Remplacer le filtre JWT écrit à la main par Spring Security, demandé par le cahier des charges (§6), sans changer les jetons ni les applications.

**Proposition de l'IA**

> `SecurityConfig` vérifie le jeton (serveur de ressources OAuth2) ; `IdentityFilter` transmet `X-User-Id` et `X-User-Role` et refuse un compte bloqué.

**Éléments conservés**

> Les routes publiques et les réponses 401 et 403 d'avant.

**Éléments corrigés ou rejetés**

> - N'accepter que HS256 : rejeté. L'algorithme dépend de la longueur du secret, tous les jetons auraient pu être refusés.
> - Le pare-feu par défaut rend les en-têtes non modifiables avec notre version de Spring : ses contrôles d'adresse sont gardés, mais la requête d'origine est transmise.

**Pourquoi ?**

> Une erreur à la Gateway bloque toutes les connexions. Un test démarre donc la vraie Gateway devant un faux service.

**Résultat final**

> Jenkins réussi, déployé le 28/12. Essais sur la VM réussis : connexion d'un client, de l'agence et du commerçant, paiement en boutique sans compte, mot de passe provisoire à changer, client bloqué renvoyé à la connexion.

---

### Entrée 11 — Métriques Prometheus du Merchant Service (CFL-64)

| Auteur | Date | Ticket | Outil IA |
|--------|------|--------|----------|
| Zakaria Tabati | 2026-12-26 | CFL-64 | GitHub Copilot et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Instrumenter le Merchant Service sans changer le comportement des paiements : exposer les métriques Prometheus, compter les paiements par statut et les créations, mesurer les appels au Switch et compter uniquement les timeouts réels. ChatGPT a servi à examiner les frontières transactionnelles, l'idempotence, les reprises et la classification des exceptions ; GitHub Copilot a aidé à implémenter les changements et les tests.

**Proposition de l'IA**

> Ajouter le registre Prometheus, un gauge des statuts alimenté par une lecture groupée périodique de la base, des compteurs de création et de transitions après commit, et des histogrammes et compteurs de timeout pour les opérations sortantes vers le Switch.

**Éléments conservés**

> Les métriques à labels bornés, l'absence d'identifiants de paiement ou de commerçant dans les labels, le rafraîchissement du gauge sans requête à chaque scrape, et la distinction entre un timeout reconnu et une erreur réseau générique.

**Éléments corrigés ou rejetés**

> L'endpoint `/actuator/prometheus` restait indisponible malgré son exposition déjà configurée. Après constat du 404, l'activation du registre Prometheus dans `application.yml` a été proposée puis approuvée séparément. Les replays idempotents, écritures échouées et statuts inchangés ne sont pas comptés comme de nouvelles créations ou transitions.

**Pourquoi ?**

> L'exposition Actuator ne suffisait pas sans exporter Prometheus activé. Les compteurs devaient aussi refléter les opérations persistées, sans classer une connexion refusée ou toute erreur HTTP comme un timeout.

**Résultat final**

> Métriques de paiement, transitions, durées et timeouts ajoutées au Merchant Service. Les 61 tests ciblés et les 140 tests de la suite Merchant ont réussi ; l'endpoint Prometheus a été vérifié avec un test H2.

---

### Entrée 12 — Déploiement centralisé Prometheus et Grafana (CFL-64)

| Auteur | Date | Ticket | Outil IA |
|--------|------|--------|----------|
| Zakaria Tabati | 2026-12-28 | CFL-64 | GitHub Copilot et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Concevoir et mettre en service un suivi centralisé des trois services, sans exposer Prometheus ou Grafana sur Internet. ChatGPT a aidé à analyser l'architecture et les contraintes de sécurité ; GitHub Copilot a servi d'assistant pour les éléments de configuration et leur validation.

**Proposition de l'IA**

> Ajouter Prometheus et Grafana au déploiement Compose, scruter les trois endpoints `/actuator/prometheus` toutes les 15 secondes, provisionner automatiquement la source Prometheus et le tableau de bord, et conserver les données dans des volumes persistants.

**Éléments conservés**

> Les ports Prometheus et Grafana liés à `127.0.0.1`, les volumes persistants, et le tableau `CARTATI - Payment Monitoring` avec quatre panneaux : paiements courants par statut, latence moyenne sur cinq minutes, taux de timeouts et état du circuit breaker de l'Issuer.

**Éléments corrigés ou rejetés**

> La première requête de latence pouvait afficher `NaN` en l'absence d'observations récentes ; elle a été ajustée pour éviter cet affichage.

**Pourquoi ?**

> Les métriques et l'interface d'administration ne doivent pas être accessibles publiquement. Une période sans appels ne doit pas être présentée comme une mesure de latence inexploitable.

**Résultat final**

> Prometheus et Grafana ont été déployés avec Compose. La source et le tableau de bord sont provisionnés, les données sont persistées et les trois cibles Merchant, Switch et Issuer ont été observées `UP`. Les ports restent limités à localhost.

---

## Équipe Switch

### Entrée 1 — Annulations relancées, délais et montants décimaux (CFL-74)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-27 | CFL-74 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Relire le cahier des charges, le comparer au code des trois dépôts et corriger ce qui manque.

**Proposition de l'IA**

> - Trois essais rapprochés de l'annulation (Resilience4j Retry), puis une tâche chaque minute (`PendingReversalJob`).
> - Délai de 6 s sur les appels à la banque, montants décimaux refusés avec une erreur 400.

**Éléments conservés**

> L'ensemble, à relire par l'équipe Switch.

**Éléments corrigés ou rejetés**

> - Défaut trouvé dans le code existant : si l'annulation échouait, le journal indiquait `ANNULEE` et plus personne ne la renvoyait. L'argent du client restait réservé.
> - Un délai de 5 s partout, d'abord envisagé, a été rejeté : il aurait pu couper une autorisation avant le TimeLimiter, donc sans envoyer d'annulation.

**Pourquoi ?**

> Règle 6 du cahier (un timeout déclenche une annulation) et piège « montant décimal » de la soutenance.

**Résultat final**

> Tests ajoutés pour chaque cas. Jenkins réussi, déployé le 28/12. La relance d'une annulation perdue n'a pas été essayée sur la VM.

---

### Entrée 2 — Anti-fraude avancé : score de risque (CFL-75)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-27 | CFL-75 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Ajouter l'anti-fraude avancé, fortement recommandé par le cahier des charges.

**Proposition de l'IA**

> Un score qui additionne six indices tirés du journal du switch (refus répétés, montant inhabituel, petit paiement puis gros montant, commerçants multiples, cartes en série, nuit). Refus à partir de 100 points.

**Éléments conservés**

> Le score, en plus des trois règles simples de CFL-44, avec des seuils modifiables dans `application.yml`.

**Éléments corrigés ou rejetés**

> - Compter tous les refus : rejeté. Les pannes simulées auraient accusé le client, et nos propres refus auraient bloqué la carte sans fin.

**Pourquoi ?**

> Chaque refus doit pouvoir s'expliquer : le score et ses indices sont gardés dans le journal, et ne sont pas envoyés au commerçant.

**Résultat final**

> 10 tests du calcul réussis. Au premier passage, 6 tests du circuit breaker échouaient dans Jenkins : ils utilisent toujours la même carte, que le nouveau score finissait par refuser. Seuil relevé dans ce test seulement, puis Jenkins réussi. Essais sur la VM réussis.

---

### Entrée 3 — Format du fichier de compensation (CFL-24)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Salma Bellaouhammou | 2026-12-15 | CFL-24 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Définir avec la banque le format du fichier qui liste les captures et remboursements de la journée, et expliquer les choix.

**Proposition de l'IA**

> - Un fichier CSV par banque et par jour, avec trois types de lignes : en-tête, mouvements, totaux de contrôle.
> - Montants en centimes, dates en UTC, numéro de carte masqué, et un exemple complet.

**Éléments conservés**

> Le format CSV, envoyé par Kafka. J'ai discuté de ce format avec toute l'équipe avant de le retenir. Génération à 00:05 UTC pour la veille : à 23:00, la dernière heure serait perdue.

**Éléments corrigés ou rejetés**

> Deux champs précisés plus tard, pendant CFL-61 : le code d'autorisation peut être vide, et la date d'autorisation absente est remplacée par la date de réception.

**Pourquoi ?**

> Le switch peut ne jamais recevoir la réponse de la banque. Le mouvement doit quand même figurer dans le fichier.

**Résultat final**

> PR #5 du switch mergée : `contracts/settlement-file-format.md` et un fichier d'exemple. Format utilisé par CFL-61.

---

### Entrée 4 — Journal des transactions (CFL-39)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Salma Bellaouhammou | 2026-12-16 | CFL-39 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Enregistrer chaque paiement qui passe par le switch, avec le `transactionId` partagé : la demande reçue, la banque choisie et sa réponse.

**Proposition de l'IA**

> - Une table `transaction_journal` avec un `transactionId` unique : la demande est enregistrée avant l'appel à la banque, puis la réponse.
> - Une classe `PanMasker` qui ne garde que les 6 premiers et les 4 derniers chiffres de la carte.

**Éléments conservés**

> L'ensemble. Le CVV et l'OTP ne sont jamais enregistrés. Un statut inconnu devient `EN_ATTENTE`, jamais `AUTORISEE`.

**Éléments corrigés ou rejetés**

> `toUpperCase()` remplacé par `toUpperCase(Locale.ROOT)` pour lire le statut de la banque, après une alerte de sécurité.

**Pourquoi ?**

> Sans `Locale.ROOT`, le résultat dépend de la langue de la machine : en turc, `i` devient `İ` et le statut n'est plus reconnu.

**Résultat final**

> Code et tests intégrés au switch, correctif mergé (PR #19). Le journal sert ensuite à l'idempotence, à la compensation et à l'anti-fraude.

---

### Entrée 5 — Kafka sur l'environnement commun (CFL-30)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Salma Bellaouhammou | 2026-12-22 | CFL-30 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Mettre en place Kafka sur la VM commune, pour échanger des messages entre le switch et la banque, et expliquer les choix.

**Proposition de l'IA**

> - Kafka 3.9.1 en mode KRaft, sans Zookeeper, avec un fichier Compose pour le PC et un autre pour la VM.
> - Deux topics créés par un script : `cartati.settlement` (30 jours) et `cartati.notifications` (7 jours), documentés dans `contracts/kafka-topics.md`.

**Éléments conservés**

> L'ensemble. Kafka n'a aucun port public sur la VM : les services l'atteignent par le réseau Docker.

**Éléments corrigés ou rejetés**

> Aucun.

**Pourquoi ?**

> N/A

**Résultat final**

> PR #26 du switch mergée. Kafka installé sur la VM avec l'aide de Claude Code. J'ai lancé les essais moi-même, puis comparé les résultats avec l'objectif du ticket, avec l'aide de Claude Code.

---

### Entrée 6 — Fichier de compensation du soir (CFL-61)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Salma Bellaouhammou | 2026-12-22 | CFL-61 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Générer chaque soir le fichier des captures et remboursements, au format défini dans CFL-24, et l'envoyer à la banque par Kafka.

**Proposition de l'IA**

> - Une table `settlement_movement` : une ligne par capture ou remboursement accepté, une seule fois même si la demande est renvoyée.
> - Une tâche à 00:05 UTC qui écrit le fichier de la veille et l'envoie, avec un lancement manuel pour la démonstration.

**Éléments conservés**

> Le découpage en deux PR (enregistrer les mouvements, puis créer le fichier) et l'enregistrement du statut et du mouvement dans la même transaction.

**Éléments corrigés ou rejetés**

> - Après la relecture de Bahae : les 6 journées précédentes sont revérifiées chaque nuit, et un mouvement tardif donne un nouveau fichier complet (`_002`).
> - Champs vides précisés : date absente remplacée par la date de réception, code d'autorisation absent signalé dans les logs.

**Pourquoi ?**

> Une capture relancée après minuit n'aurait jamais été envoyée à la banque.

**Résultat final**

> PR #27 et #28 du switch mergées. Sur la VM, le 23/12 : envoi automatique à 00:05 UTC, puis envoi manuel d'un fichier avec une capture de 700 MAD. Le fichier `_002` est vérifié par les tests et en local, pas sur la VM. J'ai lancé les essais moi-même, puis comparé les résultats avec l'objectif du ticket, avec l'aide de Claude Code.

---

### Entrée 7 — Circuit breaker vers la banque (CFL-42)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Salma Bellaouhammou | 2026-12-23 | CFL-42 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Refuser immédiatement les paiements quand la banque est en panne, avec Resilience4j, et expliquer le fonctionnement.

**Proposition de l'IA**

> - Un disjoncteur par banque : 3 pannes sur 5 appels l'ouvrent, un paiement d'essai part après 15 s.
> - Circuit ouvert : `REFUSEE` / `BANQUE_INDISPONIBLE`, sans annulation, car rien n'est parti vers la banque.

**Éléments conservés**

> Seule l'autorisation passe par le disjoncteur. Une annulation doit toujours partir, sinon l'argent du client resterait réservé.

**Éléments corrigés ou rejetés**

> - Défaut trouvé pendant l'essai dans le code existant : banque absente d'Eureka, le switch répondait 400. Il répond maintenant 503, et cela compte comme une panne.
> - Un test du timeout (CFL-41) a échoué une fois dans Jenkins : son délai est passé de 1 ms à 100 ms.

**Pourquoi ?**

> Une banque absente est une panne, pas une demande invalide. Pour le test, le délai était sans doute trop court pour une VM occupée (cause probable, non reproduite).

**Résultat final**

> PR #32 du switch mergée. 121 tests et 16 tests de contrat réussis. Essai sur la VM le 23/12 avec le mode panne : ouverture du circuit, refus immédiat, puis retour à la normale. J'ai lancé les essais moi-même, puis comparé les résultats avec l'objectif du ticket, avec l'aide de Claude Code.

---

### Entrée 8 — Traçage distribué avec Zipkin (CFL-63)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Salma Bellaouhammou | 2026-12-24 | CFL-63 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Suivre un paiement de bout en bout, de la Gateway à la banque, avec la durée de chaque étape.

**Proposition de l'IA**

> - Zipkin et Micrometer dans les services des trois équipes, avec le `transactionId` comme critère de recherche.
> - 100 % des requêtes tracées, sauf les sondes de santé et les appels à Eureka.

**Éléments conservés**

> Zipkin, déjà prévu sur l'environnement commun, accessible seulement depuis la VM. Aucun numéro de carte, CVV ou OTP dans les traces.

**Éléments corrigés ou rejetés**

> La trace s'arrêtait au switch : l'appel à la banque part sur un autre thread. Le contexte y est maintenant recopié.

**Pourquoi ?**

> Sans cette correction, l'appel à la banque ouvrait une nouvelle trace, séparée du paiement.

**Résultat final**

> Switch PR #33, acquirer PR #49 et issuer PR #32 mergées. Sur la VM, le 25/12 : une trace de 4 services en 73,8 ms. Le paiement était refusé (carte de test inconnue), mais le parcours est complet. J'ai lancé les essais moi-même, puis comparé les résultats avec l'objectif du ticket, avec l'aide de Claude Code.

---

### Entrée 9 — Règles anti-fraude simples (CFL-44)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Salma Bellaouhammou | 2026-12-25 | CFL-44 | Claude (Anthropic) |

**Demande adressée à l'IA**

> - Explique moi : où placer le contrôle, quelles règles, quels seuils.
> - Aide moi à coder les trois règles (fréquence, montant, pays) et leurs tests.

**Proposition de l'IA**

> - Refus au-delà de 10 paiements en 60 s par carte, de 20 000 MAD, ou pour un pays autre que `MA`.
> - Contrôle après le journal et avant la banque : un doublon garde sa réponse et ne compte pas deux fois.

**Éléments conservés**

> Les trois règles et les seuils proposés, que j'ai validés avant le code. Les logs indiquent la règle déclenchée, car la banque utilise le même code pour un CVV faux.

**Éléments corrigés ou rejetés**

> Au premier passage, les tests du circuit breaker échouaient : ils font plus de 10 paiements par minute avec la même carte. Seuil relevé dans ce test seulement.

**Pourquoi ?**

> La règle fonctionnait comme prévu, c'est le test qui ne représentait pas un client normal.

**Résultat final**

> PR #34 du switch mergée, commit et push faits par moi. 134 tests et 16 tests de contrat réussis, essai en local avec PostgreSQL et une fausse banque. Limite connue : deux cartes avec le même numéro masqué sont comptées ensemble.

---

### Entrée 10 — Tokenisation et cryptogramme à usage unique (CFL-45)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Salma Bellaouhammou | 2026-12-25 | CFL-45 | Claude (Anthropic) |

**Demande adressée à l'IA**

> - comment se fait l'échange du token contre le vrai numéro de carte, et le refus d'un paiement mobile rejoué.

**Proposition de l'IA**

> - `token-service` : token aléatoire, numéro de carte chiffré en base (AES-256-GCM), cryptogramme valable une fois pendant 2 minutes.
> - Le switch échange le QR contre la carte, puis le paiement suit le chemin normal. Un rejeu s'explique : par qui et quand.

**Éléments conservés**

> Le contrôle et l'utilisation du cryptogramme en une seule requête SQL : deux paiements simultanés ne peuvent pas passer tous les deux.

**Éléments corrigés ou rejetés**

> L'IA proposait de demander le token à l'émission de la carte. L'équipe l'a changé dans CFL-55 : il est demandé quand le client recopie sa carte dans l'application.

**Pourquoi ?**

> La banque ne garde pas le numéro complet : les cartes déjà émises n'auraient pas pu être ajoutées au téléphone.

**Résultat final**

> PR #35 du switch mergée, commit et push faits par moi. 145 tests et 16 tests de contrat réussis. En local, 5 paiements simultanés avec le même QR : un seul accepté. Utilisé ensuite par le terminal (CFL-37) et l'application porteur (CFL-55).

---

### Entrée 11 — Notifications du porteur par Kafka et pipeline plus court (CFL-30)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-30 | CFL-30 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Comparer une dernière fois le projet au cahier des charges et corriger ce qui manque : Kafka ne servait qu'à la compensation, et une modification en direct prenait trop de temps à être déployée.

**Proposition de l'IA**

> - Le switch envoie chaque décision et chaque remboursement dans `cartati.notifications` ; la banque les affiche dans l'application du porteur.
> - Sur `main`, ne pas refaire les tests de contrat quand le commit est la fusion d'une Pull Request déjà vérifiée.

**Éléments conservés**

> L'envoi après l'enregistrement du paiement et sur un autre thread : Kafka arrêté, les paiements continuent.

**Éléments corrigés ou rejetés**

> - Supprimer l'étape des contrats sur `main` dans tous les cas : rejeté. Un commit poussé sans Pull Request n'a pas été vérifié, l'étape reste donc obligatoire pour lui.
> - Les nouvelles lues étaient d'abord repérées par leur date : deux clients sur le même navigateur se seraient caché leurs nouvelles. Elles le sont maintenant par leur identifiant.

**Pourquoi ?**

> Le cahier des charges (§6) demande Kafka pour les notifications et la compensation, et la soutenance comprend une modification déployée par le pipeline.

**Résultat final**

> PR #65 de l'acquéreur, #39 du switch et #44 de l'émetteur mergées, pipelines verts. Sur la VM, le 30/12 : les nouvelles d'un paiement et d'un remboursement sont arrivées dans l'application, et les 13 scénarios réussissent toujours. Le pipeline de `main` de l'acquéreur est passé d'environ 15 à 7 minutes.

---

### Entrée 12 — Métriques Prometheus du Switch (CFL-64)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Zakaria Tabati | 2026-12-26 | CFL-64 | GitHub Copilot et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Mesurer les appels d'autorisation du Switch vers l'Issuer, les timeouts et l'état du circuit breaker, en s'appuyant sur les protections déjà présentes. ChatGPT a aidé à analyser les métriques et le comportement Resilience4j ; GitHub Copilot a servi d'assistant à l'instrumentation et aux tests.

**Proposition de l'IA**

> Utiliser `PaymentMetrics` pour enregistrer la durée et les timeouts des appels vers l'Issuer, et exposer les métriques existantes de Resilience4j pour le circuit breaker et le TimeLimiter.

**Éléments conservés**

> La mesure des appels d'autorisation vers l'Issuer et la réutilisation des métriques du circuit breaker et du TimeLimiter déjà configurés, sans créer un nouveau disjoncteur.

**Éléments corrigés ou rejetés**

> Le test de configuration ne fournissait pas le bean `PaymentMetrics` requis par le client instrumenté ; sa configuration a été corrigée pour enregistrer ce bean.

**Pourquoi ?**

> Sans le bean, le contexte du test ne pouvait pas construire le client Switch. Réutiliser Resilience4j permet de refléter l'état opérationnel existant plutôt que de mesurer un circuit fictif.

**Résultat final**

> Instrumentation métrique intégrée au Switch. La suite complète a réussi : 145 tests.

---

### Entrée 13 — Contrat B→C Switch vers Émetteur (CFL-22)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-13 | CFL-22 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**
> Rédiger le contrat d'API B→C entre le switch et l'émetteur en respectant le cahier des charges : montants en centimes, `transactionId` UUID transmis de bout en bout, PAN jamais journalisé, refus métier = HTTP 200, idempotence sur `transactionId` et `operationId`, et en s'alignant sur ce qui a été convenu avec l'équipe.

**Proposition de l'IA**
> Une spécification OpenAPI 3.0 avec les 6 routes (autorisation, soumission OTP, lecture d'état, reversal, capture, remboursement), les schémas de requête et de réponse, les règles partagées avec le contrat A→B et les exemples.

**Éléments conservés**
> L'ensemble de la structure OpenAPI, les règles communes alignées avec A→B (montants en centimes, dates UTC, données sensibles jamais journalisées), les codes de refus communs (CFL-23), le comportement reversal sur `transactionId` inconnu (200 `NOTHING_TO_REVERSE`).

**Éléments corrigés ou rejetés**
> Ajustements discutés avec l'équipe Switch avant validation : règles OTP (CFL-48) officialisées en version 1.1.0, délai reversal précisé à 6 s (vs 5 s pour l'autorisation).

**Pourquoi ?**
> Le contrat doit être cohérent avec ce que le switch implémente réellement et avec les règles communes définies dans CFL-23. Les ajustements ont été validés par les deux équipes avant intégration.

**Résultat final**
> `contracts/switch-to-issuer.yaml` version 1.0.0 intégré dans `cartati-issuer`, utilisé comme référence par le switch et l'émetteur pour tous les appels B→C.

---

### Entrée 14 — Routage BIN vers l'émetteur (CFL-38)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-15 | CFL-38 | Amazon Q |

**Demande adressée à l'IA**
> Implémenter le routage de chaque demande vers la bonne banque émettrice selon les 6 premiers chiffres de la carte (BIN), avec une table configurable et un refus explicite pour les BIN inconnus.

**Proposition de l'IA**
> `BinRoutingService` : extraction des 6 premiers chiffres du PAN, résolution du service émetteur depuis `BinRoutingProperties`, `UnknownBinException` si le BIN est absent de la table. `BinRoutingProperties` : `@ConfigurationProperties(prefix = "cartati.switch.routing")` avec une `Map<String, String>` configurable dans `application.yml`.

**Éléments conservés**
> L'ensemble : la séparation entre l'extraction du BIN et la résolution de l'émetteur, le `@ConfigurationProperties` pour rendre la table modifiable sans recompilation, le lancement de `UnknownBinException` qui remonte en `BANQUE_INDISPONIBLE` dans `AuthorizationRoutingService`.

**Éléments corrigés ou rejetés**
> Aucun.

**Pourquoi ?**
> N/A

**Résultat final**
> `BinRoutingService` et `BinRoutingProperties` intégrés dans `cartati-switch/switch-service`, utilisés par `AuthorizationRoutingService` pour router chaque demande vers l'émetteur correspondant.

---

### Entrée 15 — Configuration du pipeline Jenkins (CFL-27)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-16 | CFL-27 | Claude (Anthropic) |

**Demande adressée à l'IA**
> Configurer le pipeline Jenkins pour le projet : stages de build, tests, chaîne de contrats, images Docker et déploiement.

**Proposition de l'IA**
> Un `Jenkinsfile` avec les stages parallèles build/tests, le stage front Angular via Docker, la chaîne de contrats C→B→A, la publication des images sur GHCR et le déploiement sur la VM.

**Éléments conservés**
> La structure des stages et leur enchaînement, suivis des instructions de l'IA tout en vérifiant la conformité avec la configuration Jenkins existante du projet.

**Éléments corrigés ou rejetés**
> Aucun ajustement majeur : chaque étape a été vérifiée par rapport à la configuration Jenkins du projet avant d'être appliquée.

**Pourquoi ?**
> N/A

**Résultat final**
> `Jenkinsfile` intégré dans `cartati-acquirer`, pipeline opérationnel sur le serveur Jenkins du projet.

---

### Entrée 16 — Idempotence sur l'autorisation (CFL-40)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-21 | CFL-40 | Amazon Q |

**Demande adressée à l'IA**
> Garantir qu'une demande d'autorisation reçue deux fois ne part qu'une seule fois vers l'émetteur, avec contrainte d'unicité sur `transactionId` et détection de contenu différent.

**Proposition de l'IA**
> `findOrRecordRequest()` dans `TransactionJournalService` : si le `transactionId` est déjà en base, renvoyer l'entrée existante sans nouvel appel à C ; même clé avec contenu différent → `IdempotencyConflictException` (409) ; deux demandes simultanées : la contrainte d'unicité en base rejette la seconde, l'appelant rappelle alors `findOrRecordRequest()`. `IdempotentJournalResult` : record portant l'entrée et un flag `alreadyExists`.

**Éléments conservés**
> La gestion des trois cas (doublon identique, conflit de contenu, insération concurrente), le flag `alreadyExists` pour court-circuiter l'appel à C dans `AuthorizationRoutingService`, la conservation de `otpExpiresAt` pour que le doublon reçoive la même réponse OTP.

**Éléments corrigés ou rejetés**
> Supervisé le cas de deux demandes simultanées pour vérifier qu'un seul appel part vers C et qu'un seul débit est effectué.

**Pourquoi ?**
> Sans idempotence, un doublon réseau aurait pu déclencher deux réservations chez l'émetteur pour le même paiement.

**Résultat final**
> `findOrRecordRequest()` et `IdempotentJournalResult` intégrés dans `TransactionJournalService`, utilisés par `AuthorizationRoutingService` sur chaque demande d'autorisation.

---

### Entrée 17 — Relais annulation, capture et remboursement A→B→C (CFL-69)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-20 | CFL-69 | Amazon Q |

**Demande adressée à l'IA**
> Implémenter les endpoints d'annulation, capture et remboursement dans le switch, conformes aux contrats A→B et B→C, avec `transactionId` journalisé à chaque étape et transitions de statut conformes à CFL-23.

**Proposition de l'IA**
> Trois endpoints dans `AuthorizationController` (`/cancel`, `/capture`, `/refunds`), trois méthodes dans `AuthorizationRoutingService` (`cancel()`, `capture()`, `refund()`), chacune lisant l'entrée de journal, appelant l'émetteur via `IssuerClient` et enregistrant la réponse. Vérification de `X-Transaction-Id` sur chaque appel.

**Éléments conservés**
> La structure complète, la vérification de cohérence entre l'en-tête `X-Transaction-Id` et le chemin, la délégation à `recordCapture()` et `recordRefund()` pour enregistrer les mouvements de compensation (CFL-61), le court-circuit si la transaction est déjà `ANNULEE` (double annulation évitée).

**Éléments corrigés ou rejetés**
> Supervisé la traduction du motif A→B vers B→C (`ACQUIRER_TIMEOUT` → `TIMEOUT`, `MERCHANT_CANCEL` → `CANCELLATION`) et le comportement en cas de double annulation (timeout puis annulation de A).

**Pourquoi ?**
> Les contrats A→B et B→C utilisent des motifs différents ; une mauvaise traduction aurait provoqué un 409 chez l'émetteur. La double annulation devait renvoyer la réponse conservée sans rappeler C.

**Résultat final**
> Endpoints `/cancel`, `/capture`, `/refunds` intégrés dans `AuthorizationController` et `AuthorizationRoutingService` dans `cartati-switch/switch-service`.

---

### Entrée 18 — Timeout vers l'émetteur et reversal automatique (CFL-41)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-22 | CFL-41 | Amazon Q |

**Demande adressée à l'IA**
> Envelopper l'appel à l'émetteur dans un TimeLimiter Resilience4j et envoyer un reversal automatique en cas de timeout, sans jamais réessayer l'autorisation.

**Proposition de l'IA**
> `TimeLimiter` Resilience4j (instance `issuer-authorize`, 5 s) autour de l'appel soumis à un `ExecutorService` à threads virtuels. En cas de `TimeoutException`, appel de `cancelAfterTimeout()` qui envoie un reversal à C (motif `TIMEOUT`) et journalise `ANNULEE`. `IssuerCircuitBreaker` entoure le `TimeLimiter` : un timeout compte comme une panne pour le circuit breaker.

**Éléments conservés**
> L'ensemble : le `TimeLimiter` configurable dans `application.yml`, la propagation du contexte MDC et de la trace Micrometer sur le thread secondaire (`withCallerContext()`), le traitement de `TimeoutException` enveloppée dans `ExecutionException`.

**Éléments corrigés ou rejetés**
> Supervisé le cas de double annulation (timeout automatique puis annulation de A) : si la transaction est déjà `ANNULEE` dans le journal, `cancel()` renvoie la réponse conservée sans rappeler l'émetteur.

**Pourquoi ?**
> L'émetteur aurait répondu 409 à une deuxième annulation avec un motif différent ; le court-circuit évite cette erreur et garantit la cohérence du journal.

**Résultat final**
> `TimeLimiter`, `IssuerCircuitBreaker` et `cancelAfterTimeout()` intégrés dans `AuthorizationRoutingService` dans `cartati-switch/switch-service`.

---

### Entrée 19 — Enum des modes de panne et composant de stockage (CFL-32)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-15 | CFL-32 | Amazon Q |

**Demande adressée à l'IA**
> Créer l'enum des 4 modes de panne injectables par l'encadrant et le composant Spring qui le stocke de façon thread-safe.

**Proposition de l'IA**
> `FaultMode` : enum avec `BANQUE_LENTE`, `BANQUE_INDISPONIBLE`, `REPONSE_PERDUE`, `MESSAGE_DUPLIQUE` et leurs commentaires explicatifs. `FaultModeHolder` : `@Component` avec `AtomicReference<FaultMode>` et les méthodes `get()`, `set()`, `clear()`.

**Éléments conservés**
> L'ensemble : les 4 valeurs de l'enum, le choix d'`AtomicReference` pour la lecture sans verrou dans le chemin critique d'autorisation, les 3 méthodes.

**Éléments corrigés ou rejetés**
> Aucun.

**Pourquoi ?**
> N/A

**Résultat final**
> `FaultMode.java` et `FaultModeHolder.java` intégrés dans `cartati-switch/switch-service`, utilisés par `FaultAdminController` et `AuthorizationRoutingService`.

---

### Entrée 20 — Intégration des modes de panne dans le chemin d'autorisation (CFL-33)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-15 | CFL-33 | Amazon Q |

**Demande adressée à l'IA**
> Injecter `FaultModeHolder` dans `AuthorizationRoutingService` et simuler chaque mode de panne dans le chemin d'autorisation, en s'assurant que chaque panne passe par le TimeLimiter comme une vraie.

**Proposition de l'IA**
> Injection de `FaultModeHolder` en 5e paramètre du constructeur, méthode `buildIssuerCall()` qui lit le mode actif et applique la panne : délai de 8 s pour `BANQUE_LENTE`, `ResourceAccessException` pour `BANQUE_INDISPONIBLE`, `TimeoutException` pour `REPONSE_PERDUE`, double appel `issuerClient.authorize()` pour `MESSAGE_DUPLIQUE`.

**Éléments conservés**
> La logique complète de `buildIssuerCall()`, le délai de 8 s supérieur au TimeLimiter (5 s) pour que `BANQUE_LENTE` déclenche bien un timeout réel.

**Éléments corrigés ou rejetés**
> Supervisé le comportement de chaque mode pour vérifier qu'il passe bien à l'intérieur de l'appel surveillé par le TimeLimiter, afin que la panne suive exactement le même chemin qu'une vraie défaillance.

**Pourquoi ?**
> Une panne simulée hors du TimeLimiter n'aurait pas déclenché le reversal automatique ni compté comme une panne pour le circuit breaker.

**Résultat final**
> `AuthorizationRoutingService` mis à jour dans `cartati-switch/switch-service`. BUILD SUCCESS : 107 tests unitaires + 10 tests fournisseurs + 6 tests consommateurs.

---

### Entrée 21 — Endpoint admin « mode panne » pour l'encadrant (CFL-43)

| Auteur         | Date | Ticket | Outil IA |
|----------------|---|---|---|
| Malika Izelgue | 2026-12-22 | CFL-43 | Amazon Q |

**Demande adressée à l'IA**
> Créer l'endpoint admin qui permet à l'encadrant d'activer et désactiver un mode de panne en direct pendant la soutenance, protégé par le rôle ADMIN via l'en-tête `X-User-Role` injecté par la Gateway.

**Proposition de l'IA**
> `FaultAdminController` sur `/api/v1/admin/failure-mode` : `GET` pour lire le mode actif, `PUT ?mode=BANQUE_LENTE` pour activer un mode, `DELETE` pour désactiver. Protection par `requireAdmin()` : absence de l'en-tête → 401 (`MissingIdentityException`), rôle différent de `ADMIN` → 403 (`AdminAccessDeniedException`). Délégation à `FaultModeHolder.set()` / `clear()`.

**Éléments conservés**
> Les trois verbes HTTP (`GET`, `PUT`, `DELETE`), la protection par `X-User-Role` cohérente avec la Gateway, la délégation à `FaultModeHolder` déjà thread-safe (`AtomicReference`), et la désactivation en un seul appel `DELETE`.

**Éléments corrigés ou rejetés**
> Aucun.

**Pourquoi ?**
> N/A

**Résultat final**
> `FaultAdminController` intégré dans `cartati-switch/switch-service`, utilisé pendant la soutenance pour activer et désactiver les 4 modes de panne en direct.

---

## Équipe Issuer

### Entrée 1 — Espace Agence de la banque (CFL-72)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-22 | CFL-72 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Créer les écrans des agents et de l'administrateur, au même niveau de design que la boutique et l'application du porteur.

**Proposition de l'IA**

> Recherche d'un client, ouverture de compte, émission de carte, blocage, accès, mode panne.

**Éléments conservés**

> L'organisation par onglets et le numéro de carte affiché une seule fois.

**Éléments corrigés ou rejetés**

> - Un premier design jugé trop simple a été refait dans l'esprit de l'application (paysages, zellige).
> - La session se perdait au rechargement de la page : corrigé après l'avoir constaté en ligne.

**Pourquoi ?**

> Les tests automatiques ne disent rien du design, et le défaut de session ne se voyait qu'en utilisant l'application.

**Résultat final**

> En service sur la VM.

---

### Entrée 2 — Écrans de la carte prépayée et règles de remboursement (CFL-73, CFL-74)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-27 | CFL-73, CFL-74 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Relire CFL-52, construire les écrans manquants, puis chercher dans le cahier des charges où va un remboursement reçu après la clôture.

**Proposition de l'IA**

> - Solde dessiné comme un lac, recharge relue avant l'envoi, clôture, vérification d'identité à l'agence.
> - Remboursement accepté au-delà du plafond, et versé sur le compte lié si la carte est clôturée.

**Éléments conservés**

> Les écrans et les deux règles.

**Éléments corrigés ou rejetés**

> - La première version refusait un remboursement après la clôture et l'annonçait au client : remplacée par un versement sur le compte.
> - Le test qui attendait un refus au-delà du plafond a été modifié : à confirmer par Aya.

**Pourquoi ?**

> Un commerçant doit toujours pouvoir rembourser, et l'argent ne doit pas se perdre. C'est la règle déjà choisie pour une carte virtuelle expirée (CFL-53).

**Résultat final**

> 53 tests front réussis. Jenkins réussi, déployé le 28/12. Essais de la carte prépayée réussis sur la VM.

---

### Entrée 3 — Remboursements, réconciliation et banque indisponible (CFL-71)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Safia Derraoui | 2026-12-28 | CFL-71 | Claude Code et Claude (Anthropic) |

**Demande adressée à l'IA**

> Rendre exécutables les quatre derniers scénarios d'intégration du cahier des charges (§5), avec un plan relu avant de coder.

**Proposition de l'IA**

> Remboursement total et partiel rejoués avec le même refundId, fichier de réconciliation contenant une transaction inconnue de la banque, panne « banque indisponible » jusqu'au refus.

**Éléments conservés**

> Les quatre parcours, avec contrôle du solde et de la réservation après chaque opération.

**Éléments corrigés ou rejetés**

> - Le premier plan bloquait toujours la réconciliation et réutilisait le numéro de fichier 001, refusé à la deuxième exécution.
> - Le test du double remboursement comparait seulement les réponses : il vérifie maintenant le solde.
> - L'IA avait d'abord conclu que « banque indisponible » ne respectait pas le cahier : le refus arrive en fait à l'ouverture du circuit breaker.
> - Le code avait été commencé sur une ancienne branche, et une explication inventée sur les horaires de nuit a été retirée de la documentation.
> - Le scénario de carte expirée était impossible à préparer : il utilise maintenant une carte virtuelle expirée (CFL-53).
> - Sur la VM, la réconciliation échouait avec une erreur 500. L'IA a d'abord donné une mauvaise cause : les logs ont montré la vraie, le filtre de date côté émetteur.

**Pourquoi ?**

> Une réponse correcte ne prouve pas que l'argent est juste, et le comportement réel se vérifie dans le code et les tests des autres équipes.

**Résultat final**

> 13 scénarios réussis sur 13 sur la VM le 30/12, 50 tests hors ligne réussis.

---

### Entrée 4 — Spring Security dans l’émetteur (CFL-76)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-28 | CFL-76 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Continuer CFL-76 dans l'émetteur, une fois la Gateway validée sur la VM.

**Proposition de l'IA**

> Spring Security vérifie le jeton et le rôle avant les contrôleurs ; la classe écrite à la main (JwtValidator) disparaît.

**Éléments conservés**

> Mêmes jetons, mêmes réponses 401, 403 et 503. Les routes appelées par le switch restent sans jeton, donc rien ne change pour les paiements.

**Éléments corrigés ou rejetés**

> Une route oubliée dans la configuration est refusée au lieu d'être ouverte. Les tests de contrat du switch chargent la vraie configuration, sinon Spring Security leur demanderait un mot de passe.

**Pourquoi ?**

> Le cahier des charges (§6) demande Spring Security (JWT), et un contrôle écrit une fois ne peut pas être oublié dans un contrôleur.

**Résultat final**

> Jenkins réussi, déployé le 28/12. Essais sur la VM réussis : connexion d'un client et de l'agence, paiement avec OTP, blocage d'une carte.


---

### Entrée 5 — Préparation des scénarios sur la VM (CFL-71)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane | 2026-12-28 | CFL-71 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Corriger l'oubli dans l'exemple de configuration et montrer comment lancer les scénarios sur la VM.

**Proposition de l'IA**

> Un script crée les comptes et les cartes de test par les API, puis écrit la configuration privée.

**Éléments conservés**

> Une carte par scénario, pour que l'anti-fraude ne confonde pas les refus.

**Éléments corrigés ou rejetés**

> Un test compare l'exemple à la liste des treize scénarios : le même oubli serait maintenant détecté.

**Pourquoi ?**

> Recopier douze cartes à la main prend du temps et provoque des erreurs.

**Résultat final**

> 55 tests hors ligne réussis. Script pas encore utilisé sur la VM : Safia avait déjà préparé ses propres cartes, avec 10 scénarios réussis sur 13 le 28/12. Exécution complète prévue avant la soutenance.

---

### Entrée 6 — Cartes virtuelles et paiement par QR code dans l'application (CFL-55)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Bahae Eddine Mekrane, avec Aya Darhmaoui | 2026-12-29 | CFL-55 | Claude (Anthropic) |

**Demande adressée à l'IA**

> Réaliser le ticket CFL-55 : créer une carte virtuelle depuis l'application, et ajouter sa carte au téléphone pour payer par QR code.

**Proposition de l'IA**

> Un écran de création qui montre le numéro et le CVV une seule fois, puis un écran de paiement qui demande un nouveau code à chaque affichage et montre le temps restant.

**Éléments conservés**

> Le QR contient seulement un token et un code à usage unique, jamais le numéro de carte. Si le service de tokenisation est arrêté, les autres paiements continuent.

**Éléments corrigés ou rejetés**

> Le ticket prévoyait de demander le token à l'émission de la carte. À la place, le client recopie les 6 chiffres cachés et le CVV. Corrigé aussi : un test de l'espace Agence qui échouait au hasard.

**Pourquoi ?**

> La banque ne garde pas le numéro complet : avec la première idée, les cartes déjà émises n'auraient jamais pu être ajoutées au téléphone.

**Résultat final**

> 66 tests de l'application réussis, Jenkins réussi, déployé le 29/12. Essayé sur un téléphone Android avec l'application mobile (CFL-56) : QR lu par le terminal, paiement de 20 MAD accepté.

---

### Entrée 7 — Statuts, transitions et codes de refus communs (CFL-23)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Safia Derraoui | 2026-12-14 | CFL-23 | Claude Code (Anthropic) et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Comparer le cahier des charges et les deux contrats (A→B et B→C), puis préparer le fichier commun des statuts et des codes de refus. ChatGPT a servi à vérifier les critères du ticket et à relire les propositions de Claude Code.

**Proposition de l'IA**

> Des tableaux pour les six statuts, les transitions et les sept codes de refus, avec une note sur les états terminaux.

**Éléments conservés**

> Les trois tableaux, la transition manquante depuis EN_ATTENTE, et la différence entre un refus métier et une erreur technique.

**Éléments corrigés ou rejetés**

> - La première proposition détaillait aussi l'OTP et les délais : retiré, car c'est déjà dans les contrats.
> - La transition CAPTUREE → CAPTUREE a été retirée : un remboursement partiel ne change pas le statut.
> - EN_ATTENTE couvre maintenant aussi le cas où aucune réponse ne revient.
> - Pour ANNULEE, seule une réservation qui existe vraiment est libérée.

**Pourquoi ?**

> Les trois équipes utilisent ce fichier : il doit dire la même chose que les contrats, sans les recopier.

**Résultat final**

> Six statuts, six transitions et sept codes documentés dans `contracts/statuses-and-codes.md`. PR n° 5 du dépôt issuer fusionnée le 14/12. Le motif de refus en cas d'annulation volontaire y est noté « à confirmer » par les équipes.

---

### Entrée 8 — Lancement du socle en local (CFL-20)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Safia Derraoui | 2026-12-15 | CFL-20 | Claude Code (Anthropic) et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Permettre à un développeur de lancer le socle en suivant seulement le README. ChatGPT a servi à comparer le ticket, le code et les résultats obtenus ; Claude Code a proposé un plan, puis fait la correction après accord.

**Proposition de l'IA**

> Utiliser le même nom d'utilisateur PostgreSQL par défaut dans Docker Compose et dans l'application, et écrire un guide de lancement.

**Éléments conservés**

> La correction d'une ligne (`cardflow` au lieu de `bankati`) et le guide : prérequis, variables, ordre de lancement, vérifications et dépannage.

**Éléments corrigés ou rejetés**

> - Le guide précise que les tests utilisent H2, et non PostgreSQL : des tests verts ne prouvent pas que la connexion à PostgreSQL marche.
> - Ajout d'une vérification de la version de Java réellement utilisée par Maven.
> - Un terminal séparé par service, et des commandes sans commentaire, car ils gênaient le copier-coller sur Mac.
> - Une commande de dépannage a été retirée : elle supposait que l'utilisateur PostgreSQL en cause existait déjà.

**Pourquoi ?**

> Avec deux noms différents par défaut, la connexion pouvait échouer sur une base neuve. Le fichier d'exemple cachait le problème, car il donnait déjà le bon nom.

**Résultat final**

> Procédure essayée sur mon Mac : connexion à PostgreSQL 16, services visibles dans Eureka et contrôles de santé UP. PR n° 14 du dépôt acquirer fusionnée le 16/12.

---

### Entrée 9 — Validation OTP des paiements en ligne (CFL-48)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Safia Derraoui | 2026-12-18 | CFL-48 | Claude Code (Anthropic) et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Corriger les défauts trouvés en relisant le parcours OTP dans les trois services, puis relancer les tests. Les propositions de Claude Code ont été vérifiées avec ChatGPT.

**Proposition de l'IA**

> Protection des décisions finales contre les réponses tardives, erreurs HTTP claires et messages d'erreur sans donnée sensible.

**Éléments conservés**

> Une réponse « en attente » arrivée en retard ne remplace plus une décision finale, et un conflit ne renvoie pas l'OTP une deuxième fois.

**Éléments corrigés ou rejetés**

> - Une valeur mal saisie pouvait être recopiée dans les logs : seuls les noms des champs sont maintenant enregistrés.
> - Le premier test de confidentialité utilisait un niveau de log différent de la production : ramené au niveau réel.
> - Trois tests de contrat du switch échouaient, car leur base n'avait pas suivi le nouveau code : elle a été complétée sans affaiblir les contrôles.

**Pourquoi ?**

> Un OTP, un CVV ou un numéro de carte ne doit jamais apparaître dans un log, même quand la saisie est fausse.

**Résultat final**

> 103 tests et 10 contrats réussis côté émetteur, 77 tests côté commerçant. PR fusionnées dans les trois dépôts.

---

### Entrée 10 — Tests de contrat entre les trois services (CFL-25)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Safia Derraoui | 2026-12-19 | CFL-25 | Claude Code (Anthropic) et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Vérifier que les messages échangés entre A, B et C respectent le contrat commun, puis lancer cette vérification dans Jenkins. Les propositions de Claude Code ont été vérifiées avec ChatGPT.

**Proposition de l'IA**

> Tests qui utilisent les vrais clients HTTP du projet face à des réponses générées par le service d'en face, puis une étape Jenkins C → B → A identique dans les trois dépôts.

**Éléments conservés**

> Les tests, le script commun aux trois dépôts et le blocage avant la création des images en cas d'erreur.

**Éléments corrigés ou rejetés**

> - Les réponses simulées dépendaient de l'ordre des tests à cause des préfixes 01, 02, 03 : les fichiers ont été renommés.
> - La première version du script s'arrêtait sur Mac tout en affichant un succès : corrigée puis relancée.
> - Le script acceptait des chemins contenant « .. » : ils sont maintenant refusés avant toute modification.

**Pourquoi ?**

> Un test vert ne sert à rien s'il ne peut pas échouer. Des erreurs ont été introduites exprès pour vérifier que les tests deviennent bien rouges.

**Résultat final**

> Vérification C → B → A intégrée aux trois dépôts.

---

### Entrée 11 — Capture et remboursement côté émetteur (CFL-50)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Safia Derraoui | 2026-12-20 | CFL-50 | Claude Code (Anthropic) et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Implémenter la capture et le remboursement côté banque selon le contrat B → C, après un plan relu. Les propositions de Claude Code ont été vérifiées avec ChatGPT.

**Proposition de l'IA**

> Garder la décision d'autorisation d'origine et calculer l'état actuel (capturée, remboursée) à partir des montants.

**Éléments conservés**

> Cette séparation, la réponse d'origine renvoyée quand une demande est répétée, et la nouvelle table des opérations.

**Éléments corrigés ou rejetés**

> - Le total remboursé était contrôlé avant le verrou du compte : il est maintenant relu après le verrou.
> - Deux tests contenaient des erreurs (opération oubliée dans un comptage, date recalculée à chaque répétition) : corrigés.
> - Les traces ajoutées pour le diagnostic ont été retirées.

**Pourquoi ?**

> Deux remboursements envoyés en même temps auraient pu dépasser le montant capturé.

**Résultat final**

> 151 tests et 17 contrats réussis, dont des tests de concurrence sur PostgreSQL. Remboursement total et partiel réussis sur la VM (CFL-71).

---

### Entrée 12 — Carte virtuelle temporaire (CFL-53)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Safia Derraoui | 2026-12-21 | CFL-53 | Claude Code (Anthropic) et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Ajouter une carte virtuelle temporaire pour le porteur, puis relire le code pour chercher les défauts. Les propositions de Claude Code ont été vérifiées avec ChatGPT.

**Proposition de l'IA**

> Carte valable 2 heures, avec un montant maximum et un commerçant facultatif, débitée sur le compte du porteur.

**Éléments conservés**

> La durée de 2 heures, le montant maximum sur toute la vie de la carte et le remboursement possible après expiration.

**Éléments corrigés ou rejetés**

> - Quand la carte et l'OTP expiraient presque en même temps, le mauvais code de refus pouvait être renvoyé : corrigé, avec un test qui échouait avant.
> - L'usage unique n'a pas été retenu : le ticket demandait un usage unique ou une durée de quelques heures.

**Pourquoi ?**

> Le client doit recevoir la vraie raison du refus : la première échéance dépassée.

**Résultat final**

> 35 tests ciblés réussis sur la version finale. Sur la VM, une carte réellement expirée est bien refusée avec CARTE_EXPIREE (CFL-71).

---

### Entrée 13 — Version mobile Ionic et Capacitor (CFL-56)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Safia Derraoui | 2026-12-29 | CFL-56 | Claude Code, Claude (Anthropic) et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Transformer l'application porteur Angular en application Android, sans dupliquer les écrans, puis la compiler et l'essayer sur un téléphone.

**Proposition de l'IA**

> Un build mobile séparé du build web, un projet Android avec Capacitor et un composant pour afficher le QR.

**Éléments conservés**

> Le build mobile, l'adresse de la Gateway propre au mobile et le jeton envoyé seulement à notre Gateway.

**Éléments corrigés ou rejetés**

> - Le premier QR contenait du JSON, que le terminal du commerçant ne sait pas lire. La correction préparée avec l'IA n'a pas été gardée : CFL-55 l'avait déjà faite et branchée.
> - L'APK ne se compile pas avec Java 21, utilisé par le reste du projet : Java 17 est nécessaire, et le README l'explique.

**Pourquoi ?**

> Le format du QR doit être le même des deux côtés, et une application mobile n'est validée qu'après un essai sur un vrai téléphone.

**Résultat final**

> APK compilé et installé sur un téléphone Android le 29/12 : QR lu par le terminal, paiement de 20 MAD accepté.

---

### Entrée 14 — Décision et réservation d'autorisation de paiement (CFL-47)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Zakaria Tabati | 2026-12-14 | CFL-47 | GitHub Copilot et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Comprendre et mettre en œuvre la décision d'autorisation côté Issuer : vérifier la carte, le compte, les limites et le solde disponible, réserver les fonds de façon concurrente, rendre les demandes idempotentes par `transactionId`, appliquer les codes de refus communs et tester les retraits simultanés. ChatGPT a aidé à analyser le flux et les règles de sûreté ; GitHub Copilot a aidé à produire et ajuster le code et les tests.

**Proposition de l'IA**

> Calculer les fonds disponibles en tenant compte des réservations, protéger le compte par verrou pessimiste, enregistrer l'autorisation sous une contrainte unique et rejouer la réponse déjà persistée pour une demande identique.

**Éléments conservés**

> La réservation sans débit immédiat, le verrouillage du compte, l'idempotence en base et les refus explicites pour les cas couverts par les codes communs. Les tests PostgreSQL vérifient que des autorisations concurrentes ne rendent pas le solde négatif.

**Éléments corrigés ou rejetés**

> La persistance des données CVV ou de données dérivées du CVV a été retirée. Les cas sans règle de refus approuvée restent en échec fermé plutôt que de recevoir un code métier inventé.

**Pourquoi ?**

> Les données de sécurité de carte ne doivent pas être conservées pour assurer l'idempotence, et un résultat non défini par le contrat ne doit pas être présenté comme un refus métier valide.

**Résultat final**

> Le flux d'autorisation et ses protections ont été intégrés. La validation finale a réussi avec 55 tests, dont trois tests de concurrence PostgreSQL et un test de migration. La vérification CVV demeure soumise aux décisions de sécurité et de contrat documentées.

---

### Entrée 15 — Traitement idempotent des reversals reçus du Switch (CFL-49)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Zakaria Tabati | 2026-12-21 | CFL-49 | GitHub Copilot et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Libérer une réservation à la réception d'un reversal, passer l'opération à `ANNULEE`, traiter sans erreur un reversal inconnu et rendre les répétitions inoffensives. ChatGPT a aidé à raisonner sur le cycle de vie, les écritures concurrentes et l'idempotence ; GitHub Copilot a servi d'assistant à l'implémentation et aux tests.

**Proposition de l'IA**

> Enregistrer l'opération de reversal, verrouiller l'identifiant de transaction, libérer une réservation au plus une fois et garder une marque persistée même pour un identifiant inconnu afin qu'une autorisation tardive ne réserve pas les fonds après le reversal.

**Éléments conservés**

> La libération idempotente, le statut courant `ANNULEE`, la réponse acceptée pour une transaction inconnue et la protection contre une autorisation tardive. Les tests PostgreSQL couvrent les reversals concurrents et les migrations.

**Éléments corrigés ou rejetés**

> Une incohérence CVV relevée dans l'autorisation existante a été documentée comme suivi distinct ; le comportement CFL-47 n'a pas été modifié dans le périmètre du reversal.

**Pourquoi ?**

> Le ticket CFL-49 devait rester limité au cycle de reversal et ne pas modifier silencieusement le contrat ou les règles d'autorisation.

**Résultat final**

> L'endpoint de reversal, la migration et les tests ont été ajoutés. La suite Issuer a réussi avec 162 tests, dont les tests PostgreSQL de concurrence pour les reversals.

---

### Entrée 16 — Application porteur : données personnelles et opérations (CFL-54)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Zakaria Tabati | 2026-12-22 | CFL-54 | GitHub Copilot et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Réaliser l'application Angular du porteur et les API nécessaires pour consulter le solde, les cartes, les limites et l'historique, et bloquer une carte. ChatGPT a aidé à inventorier les API, expliquer l'authentification JWT et relire les risques de sécurité ; GitHub Copilot a aidé à implémenter le front-end, les API et les tests.

**Proposition de l'IA**

> Utiliser un JWT de rôle `CLIENT`, tirer l'identité du sujet JWT, filtrer les requêtes par propriétaire, ne renvoyer que le PAN masqué et construire une interface Angular avec connexion, routes protégées, solde, cartes, limites, opérations et blocage.

**Éléments conservés**

> Les vérifications d'accès `CLIENT`, les requêtes limitées aux données du propriétaire déterminé par le JWT, le stockage du jeton en mémoire et l'exclusion du PAN complet et du CVV des réponses. Le blocage réutilise l'API existante.

**Éléments corrigés ou rejetés**

> Le premier bilan distinguait les requêtes limitées par propriétaire d'un test réel entre deux titulaires, qui n'était pas encore vérifié. Des tests d'intégration PostgreSQL avec deux identités `CLIENT` ont ensuite été ajoutés et exécutés ; ils vérifient la séparation des comptes, cartes et opérations ainsi que le refus du blocage de la carte d'un autre titulaire. Le cas d'un compte manquant a aussi été fixé en `404` et les paramètres de pagination normalisés.

**Pourquoi ?**

> Une requête filtrée par propriétaire dans le code ne suffit pas à démontrer l'isolation effective entre deux identités. Le test d'intégration et le traitement des données absentes permettent de valider ces cas distincts sans révéler les données d'un autre porteur.

**Résultat final**

> Le front Angular 18 et les API du porteur ont été intégrés. La suite Issuer a réussi avec 207 tests, dont les tests PostgreSQL d'isolation et de pagination. Le build Angular a réussi ; le test navigateur/Karma et le parcours de bout en bout via la Gateway n'ont pas été confirmés.

---

### Entrée 17 — Réconciliation des fichiers de règlement (CFL-62)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Zakaria Tabati | 2026-12-24 | CFL-62 | GitHub Copilot et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Concevoir puis implémenter la comparaison du fichier de règlement CFL-24 avec les opérations Issuer, détecter les transactions absentes et les écarts de montant, et permettre la consultation du rapport. ChatGPT a aidé à analyser le format, les correspondances et les limites des données disponibles ; GitHub Copilot a aidé à implémenter les composants et les tests.

**Proposition de l'IA**

> Construire un traitement séparant la validation CSV, l'accès aux mouvements persistés, la comparaison et la présentation des écarts, avec une ingestion Kafka optionnelle et une API de consultation.

**Éléments conservés**

> `SettlementCsvParser` valide et convertit les lignes du fichier ; les repositories stockent les fichiers et les écarts ; `SettlementReconciliationService` compare les mouvements et produit les différences ; `SettlementReconciliationController` expose les demandes et rapports ; `SettlementKafkaListener` déclenche le traitement à la réception d'un règlement.

**Éléments corrigés ou rejetés**

> Les champs du producteur absents de la persistance Issuer, notamment `merchantId` et `terminalId`, ne sont pas traités comme des informations disponibles côté Issuer. L'appariement repose sur les identifiants et mouvements réellement conservés.

**Pourquoi ?**

> Présenter comme comparables des métadonnées non persistées aurait produit une assurance trompeuse. Les contrôles portent sur les données présentes et permettent d'identifier une opération absente ou un montant différent.

**Résultat final**

> La migration `V9__settlement_reconciliation.sql`, les entités, repositories, parser, service, contrôleur, listener Kafka et DTO de rapport ont été intégrés. Des tests du parser et des tests d'intégration PostgreSQL couvrent notamment une transaction manquante.

---

### Entrée 18 — Métriques Prometheus de l'Issuer (CFL-64)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Zakaria Tabati | 2026-12-27 | CFL-64 | GitHub Copilot et ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Instrumenter les opérations de paiement côté Issuer et exposer les métriques nécessaires au tableau central : durée des opérations et résultats d'autorisation, capture et remboursement. ChatGPT a aidé à examiner la sémantique métier, les transactions et l'idempotence ; GitHub Copilot a aidé à l'implémentation et à la validation.

**Proposition de l'IA**

> Enregistrer la durée des opérations `authorize`, `capture` et `refund`, ainsi que des compteurs de résultat bornés : `approved`, `pending_otp`, `refused`, `conflict`, `invalid_state` et `error`.

**Éléments conservés**

> L'enregistrement des résultats après la transaction métier réussie, les durées des trois opérations, et l'absence de nouvel outcome métier pour un replay idempotent.

**Éléments corrigés ou rejetés**

> Un replay idempotent augmentait initialement un compteur de résultat ; la correction conserve la mesure de durée sans le compter comme une nouvelle issue métier. La configuration de test Prometheus a aussi été ajustée pour activer le contexte d'observabilité requis.

**Pourquoi ?**

> Une demande rejouée retourne un résultat existant, elle ne constitue pas un nouvel événement métier. L'enregistrement au bon moment évite de compter les transactions annulées et l'activation du contexte permet au test de vérifier le véritable endpoint Prometheus.

**Résultat final**

> Les métriques d'autorisation, de capture et de remboursement ont été intégrées et les replays idempotents sont exclus des compteurs d'issue. La suite complète Issuer a réussi avec 262 tests.
---

### Entrée 19 — Émission de cartes bancaires et protection des données sensibles (CFL-46)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-14 | CFL-46 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> M'aider à concevoir et à vérifier le parcours d'émission d'une carte bancaire pour un compte existant, avec un numéro respectant l'algorithme de Luhn, un BIN configurable, un CVV, une date d'expiration et des plafonds journalier et mensuel.

**Proposition de l'IA**

> Générer un PAN de 16 chiffres à partir du BIN bancaire, de chiffres aléatoires et d'une clé de contrôle Luhn. Utiliser `SecureRandom` pour la génération des données sensibles, des empreintes HMAC-SHA256 pour leur protection et `BigDecimal` pour les montants. Prévoir des tests unitaires et d'intégration couvrant les différents cas métier.

**Éléments conservés**

> La génération et la validation du PAN, le masquage du numéro de carte, l'empreinte HMAC du PAN, la conversion des centimes en `BigDecimal`, la vérification de l'état du compte et le contrôle de cohérence des plafonds. La réponse d'émission utilise également l'en-tête HTTP `Cache-Control: no-store`.

**Éléments corrigés ou rejetés**

> La première implémentation conservait une empreinte HMAC du CVV. Cette approche a ensuite été remplacée par l'équipe lors de l'intégration de CFL-47, avec un mécanisme de recalcul du CVV à partir du PAN et de la date d'expiration.

**Pourquoi ?**

> Le recalcul permet de vérifier le CVV lors d'une autorisation de paiement sans conserver son empreinte en base de données. Cette évolution réduit les données sensibles persistées et assure la cohérence entre l'émission et l'autorisation.

**Résultat final**

> L'endpoint `POST /api/issuer/cards` a été intégré dans `issuer-service`. Les tests couvrent notamment la génération de 1 000 numéros conformes à Luhn, la protection des données persistées, les comptes inconnus ou bloqués et les plafonds incohérents. Travail intégré via la PR #4 du dépôt cartati-issuer, puis complété par la PR #7 pour la gestion du CVV.
---

### Entrée 20 — Blocage automatique après cinq échecs de connexion (CFL-19)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-14 | CFL-19 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> M'aider à implémenter un mécanisme de protection contre les attaques par force brute dans le service d'authentification existant. Le compte doit être bloqué après cinq tentatives consécutives échouées et le compteur doit être réinitialisé après une connexion réussie.

**Proposition de l'IA**

> Ajouter un compteur persistant `failedLoginAttempts` dans l'entité `User`, ainsi que les méthodes `registerFailedLogin()` et `resetFailedLogins()`. Adapter la méthode `login()` du service `AuthService` avec l'annotation `@Transactional(noRollbackFor = InvalidCredentialsException.class)` pour conserver les modifications du compteur malgré l'exception d'authentification.

**Éléments conservés**

> La gestion du compteur dans l'entité `User`, le seuil de cinq échecs consécutifs, la réinitialisation après une authentification réussie et la configuration transactionnelle proposée. Des tests d'intégration avec MockMvc ont également été ajoutés.

**Éléments corrigés ou rejetés**

> Une première compilation a échoué en raison de l'absence de déclaration du champ `failedLoginAttempts` dans l'entité. Le champ a été ajouté avec une valeur initiale à zéro et une valeur par défaut en base de données.

**Pourquoi ?**

> Le compteur doit être correctement persisté entre les tentatives de connexion. Une transaction annulée lors de chaque exception empêcherait le déclenchement du blocage automatique.

**Résultat final**

> Le compte est automatiquement bloqué après cinq mots de passe incorrects consécutifs. Une tentative ultérieure avec le bon mot de passe retourne HTTP 403 avec le code `ACCOUNT_BLOCKED`. Les 11 tests du service ont réussi. Fonctionnalité intégrée dans le socle commun via la PR #4 du dépôt cartati-acquirer.

---

### Entrée 21 — Correction des permissions de création des utilisateurs (CFL-18)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-14 | CFL-18 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Analyser la logique de création des utilisateurs dans le socle fourni et corriger le problème permettant à un agent de créer un autre agent. Vérifier également qu'un client ne puisse créer aucun utilisateur.

**Proposition de l'IA**

> Modifier la méthode `checkCreationAllowed()` dans `UserService` pour limiter les agents à la création de clients, interdire toute création à un client et conserver les permissions existantes de l'administrateur. Ajouter des tests unitaires avec JUnit et Mockito.

**Éléments conservés**

> Le contrôle des rôles directement dans la couche service, l'utilisation de `ForbiddenOperationException` et les tests vérifiant qu'aucune sauvegarde en base de données n'est effectuée lorsqu'une opération est interdite.

**Éléments corrigés ou rejetés**

> La condition initiale du socle interdisait uniquement à un agent de créer un administrateur. Elle a été remplacée par une condition autorisant exclusivement la création d'un client. Le contrôle du rôle CLIENT, déjà présent dans le contrôleur, a également été ajouté dans le service.

**Pourquoi ?**

> La condition initiale laissait passer certaines opérations non autorisées. Le contrôle dans la couche service permet de faire respecter la règle métier même lorsque le service est appelé depuis un autre composant.

**Résultat final**

> Quatre tests unitaires supplémentaires ont été ajoutés, dont `agent_cannot_create_an_agent`. Les restrictions de création ont été validées et les permissions de l'administrateur ont été préservées. Correction intégrée via la PR #5 du dépôt cartati-acquirer.

---

### Entrée 22 — Opposition bancaire et traçabilité du blocage (CFL-51)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-15 | CFL-51 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> M'aider à concevoir une fonctionnalité permettant au porteur de bloquer sa carte bancaire en cas de perte, en tenant compte du modèle existant, du service d'autorisation développé par mon coéquipier et des exigences de traçabilité.

**Proposition de l'IA**

> Ajouter une méthode métier `blockForLoss()` dans l'entité `Card`, un service transactionnel `CardBlockingService` et une entité `CardBlockingEvent` pour enregistrer les événements de blocage. Utiliser un verrouillage pessimiste lors de la récupération de la carte afin de gérer les opérations concurrentes.

**Éléments conservés**

> La transition du statut `ACTIVE` vers `BLOCKED`, la centralisation de la règle métier dans l'entité, l'enregistrement des événements d'audit et le verrouillage de la carte lors du traitement.

**Éléments corrigés ou rejetés**

> Le traitement a été adapté pour rendre les demandes répétées de blocage idempotentes. Une carte déjà bloquée conserve son statut sans générer un nouvel événement de blocage. Les statuts incompatibles sont également contrôlés.

**Pourquoi ?**

> Un client peut envoyer plusieurs fois une demande d'opposition, notamment en cas de problème réseau. Il fallait éviter les événements d'audit dupliqués et garantir la cohérence de l'état de la carte pendant une autorisation de paiement concurrente.

**Résultat final**

> Le blocage est enregistré en base de données avec l'identité de l'acteur, le motif, les statuts et la date de l'opération. Les nouvelles demandes de paiement utilisant une carte bloquée sont refusées avec le code `CARTE_BLOQUEE`. Fonctionnalité intégrée via la PR #8 du dépôt cartati-issuer.

---

### Entrée 23 — Sécurisation de l'opposition par JWT et vérification du propriétaire (CFL-51)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-15 | CFL-51 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Déterminer comment identifier de manière sécurisée le client qui demande le blocage d'une carte et vérifier qu'il en est réellement le propriétaire, en réutilisant le mécanisme JWT développé dans le dépôt cartati-acquirer.

**Proposition de l'IA**

> Exploiter le claim `sub` du JWT pour récupérer l'identifiant de l'utilisateur authentifié, ajouter le champ `ownerUserId` dans l'entité `Account` et vérifier la correspondance entre cet identifiant et celui du propriétaire du compte associé à la carte. Ajouter un composant `JwtValidator` dans le service émetteur.

**Éléments conservés**

> La validation de la signature et de l'expiration du JWT, la vérification du rôle CLIENT, le contrôle du changement obligatoire du mot de passe et la comparaison entre l'identifiant authentifié et le propriétaire du compte.

**Éléments corrigés ou rejetés**

> La transmission d'un simple identifiant utilisateur fourni par le client a été écartée au profit de l'identité extraite du JWT signé. La gestion des erreurs a également été adaptée pour retourner HTTP 404 lorsqu'une carte appartient à un autre utilisateur.

**Pourquoi ?**

> Un identifiant fourni directement dans une requête peut être modifié. La validation du JWT permet de vérifier l'identité de l'appelant, tandis que le contrôle de propriété empêche un client d'agir sur la carte d'un autre porteur. Le retour HTTP 404 limite également la divulgation d'informations sur les cartes existantes.

**Résultat final**

> L'endpoint de blocage a été sécurisé avec le mécanisme JWT commun au projet. Les migrations Flyway V2 et V3 ont intégré la table d'audit et l'association entre le compte bancaire et son propriétaire. Des tests couvrent les jetons absents ou invalides, les rôles non autorisés et les demandes concernant la carte d'un autre utilisateur.

---

### Entrée 24 — Intégration de l'opposition à la Gateway et validation locale (CFL-51)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-16 | CFL-51 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> M'accompagner dans l'intégration de l'endpoint de blocage à la Gateway existante et dans la validation du parcours complet entre User Service, Eureka, Gateway et Issuer Service. Résoudre les problèmes de configuration rencontrés lors du lancement local.

**Proposition de l'IA**

> Ajouter une route Spring Cloud Gateway pour `POST /api/issuer/cards/{cardToken}/block` vers `lb://issuer-service`, réutiliser la configuration JWT existante et effectuer un test d'intégration avec un client fictif authentifié et une carte émise.

**Éléments conservés**

> Le routage dynamique via Eureka, la restriction de la route à la méthode POST, la réutilisation du mécanisme d'authentification existant et les tests HTTP effectués avec PowerShell.

**Éléments corrigés ou rejetés**

> Les configurations locales ont été adaptées à plusieurs conflits de ports. PostgreSQL utilisait déjà le port 5432 et Jenkins occupait le port 8080. Les instances PostgreSQL de test ont été configurées sur les ports 5433 et 5434. La configuration locale de la Gateway a également été adaptée.

**Pourquoi ?**

> Les conflits empêchaient le démarrage simultané des différents composants. Il fallait disposer d'un environnement fonctionnel pour vérifier les échanges entre les services sans perturber les autres applications installées sur la machine.

**Résultat final**

> Le parcours complet a été testé localement avec authentification, émission de carte, opposition via la Gateway et tentative de paiement après blocage. Le paiement a été refusé sans réservation de fonds. Les 79 tests de l'Issuer ont réussi. Modifications intégrées via les PR #15 de cartati-acquirer et #8 de cartati-issuer.

---

### Entrée 25 — Modélisation des cartes prépayées, recharge et gestion des plafonds (CFL-52)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-27 | CFL-52 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> M'aider à intégrer une carte prépayée disposant de son propre solde rechargeable dans le modèle existant, tout en conservant le fonctionnement des cartes classiques et virtuelles. Prévoir des plafonds différents selon le niveau d'identification du client.

**Proposition de l'IA**

> Étendre l'entité `Card` avec un solde prépayé, un solde réservé et un niveau `ANONYMOUS` ou `VERIFIED`. Ajouter un service de recharge transactionnel, un historique des recharges et une configuration externalisée des plafonds. Utiliser un identifiant de transaction unique pour éviter les doubles recharges.

**Éléments conservés**

> Les montants en `BigDecimal`, les échanges en centimes, les niveaux d'identification, les plafonds configurables, les contrôles de propriété, le débit du compte bancaire associé et l'historique des recharges. Les plafonds proposés par défaut sont de 2 000 MAD pour le niveau anonyme et de 20 000 MAD pour le niveau vérifié.

**Éléments corrigés ou rejetés**

> Les nouveaux champs ont été rendus spécifiques aux cartes prépayées afin de préserver les cartes existantes. Les montants des plafonds ont été externalisés dans la configuration de l'application. Une configuration Kotlin ajoutée accidentellement par IntelliJ pendant le développement a également été retirée du fichier `pom.xml`.

**Pourquoi ?**

> Les cartes classiques et virtuelles doivent conserver leur fonctionnement initial. Le cahier des charges ne précisait pas les valeurs exactes des plafonds, ce qui justifiait de les rendre configurables. Le projet étant développé en Java, les dépendances Kotlin ajoutées étaient inutiles.

**Résultat final**

> L'émission, la recharge et la vérification du niveau des cartes prépayées ont été intégrées dans `issuer-service`. Les migrations Flyway V10 et V11 assurent l'évolution du schéma et la création de l'historique des recharges. Les tests ont confirmé la gestion des plafonds et l'absence de double recharge lors du rejeu d'une transaction identique.

---

### Entrée 26 — Intégration des cartes prépayées au cycle de paiement (CFL-52)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-27 | CFL-52 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Analyser les services d'autorisation, de confirmation OTP, d'annulation, de capture et de remboursement déjà développés par l'équipe afin d'y intégrer les cartes prépayées sans provoquer de double débit ni de découvert.

**Proposition de l'IA**

> Adapter les traitements financiers selon le type de carte. Pour une carte prépayée, réserver les fonds sur son propre solde lors de l'autorisation, libérer la réservation en cas d'annulation et débiter le montant effectivement capturé lors de la capture. Prévoir également le remboursement sur la carte.

**Éléments conservés**

> Le calcul du solde disponible par soustraction du montant réservé, le refus en cas de solde insuffisant, la libération des réservations, la gestion des captures partielles et l'idempotence des opérations. Les traitements existants des autres cartes ont été conservés.

**Éléments corrigés ou rejetés**

> La première version refusait un remboursement lorsque celui-ci entraînait un dépassement du plafond ou concernait une carte clôturée. Ces règles ont ensuite été revues par l'équipe dans les tickets CFL-73 et CFL-74. Les tests correspondants ont été adaptés.

**Pourquoi ?**

> Le plafond doit limiter les recharges volontaires. Un remboursement marchand doit pouvoir restituer au client une somme déjà dépensée, même lorsque le plafond est atteint. Si la carte est clôturée, le remboursement doit être versé sur le compte bancaire associé.

**Résultat final**

> Les cartes prépayées ont été intégrées au cycle complet de paiement. Les tests couvrent les autorisations, les réservations, les annulations, les captures partielles ou intégrales et les remboursements. Implémentation initiale intégrée via la PR #38 de cartati-issuer, puis complétée par la PR #39.

---

### Entrée 27 — Clôture sécurisée et restitution du solde d'une carte prépayée (CFL-52)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-27 | CFL-52 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> Concevoir un mécanisme permettant au propriétaire d'une carte prépayée de la clôturer et de récupérer son solde restant sur son compte bancaire, tout en évitant les doubles remboursements et les opérations non autorisées.

**Proposition de l'IA**

> Ajouter une méthode `closePrepaid()` dans l'entité `Card`, un service transactionnel `PrepaidClosureService` et un contrôleur REST sécurisé par JWT. Verrouiller la carte puis le compte bancaire, vérifier les réservations en cours et restituer le solde avant de finaliser la clôture.

**Éléments conservés**

> La restitution intégrale du solde restant, le passage au statut `CANCELLED`, la vérification du propriétaire, le contrôle de l'état du compte bancaire et l'idempotence des demandes de clôture. Les cartes bloquées ou expirées peuvent également être clôturées sous réserve des contrôles métier.

**Éléments corrigés ou rejetés**

> Des contrôles supplémentaires ont été ajoutés après analyse des cas limites. La clôture est refusée lorsqu'un paiement possède encore une réservation. Le changement de propriétaire d'un compte déjà associé à une carte prépayée non clôturée a également été restreint dans `AccountService`.

**Pourquoi ?**

> Une clôture pendant un paiement en attente pourrait provoquer une incohérence lors de la capture. Le changement de propriétaire risquait également de donner à un autre utilisateur l'accès au solde prépayé. Ces situations nécessitaient des contrôles complémentaires dans la couche métier.

**Résultat final**

> L'endpoint `POST /api/v1/cardholder/cards/{cardToken}/close` a été intégré. Les tests vérifient la restitution du solde, les demandes répétées, les cartes bloquées ou expirées, les paiements en attente, les permissions JWT et les restrictions de changement de propriétaire.

---

### Entrée 28 — Tests de concurrence et validation de l'intégrité des soldes (CFL-52)

| Auteur | Date | Ticket | Outil IA |
|---|---|---|---|
| Aya Darhmaoui | 2026-12-27 | CFL-52 | ChatGPT (OpenAI) |

**Demande adressée à l'IA**

> M'aider à construire des tests de concurrence permettant de vérifier qu'une recharge et un paiement simultanés produisent un solde correct, conformément aux critères d'acceptation du ticket CFL-52. Vérifier également les risques de découvert et de double remboursement.

**Proposition de l'IA**

> Utiliser Testcontainers avec PostgreSQL 16, un `ExecutorService` composé de deux threads et une `CyclicBarrier` pour synchroniser le démarrage des opérations. Relire les soldes en base après chaque scénario et vérifier les résultats attendus.

**Éléments conservés**

> L'utilisation de PostgreSQL dans un conteneur temporaire, l'exécution des opérations dans des transactions indépendantes, les délais maximums d'attente et les assertions sur le solde disponible, le solde réservé et le solde du compte bancaire.

**Éléments corrigés ou rejetés**

> L'utilisation exclusive de la base H2 a été écartée pour les tests de concurrence. Les tests ont été adaptés à la configuration Testcontainers déjà utilisée dans le projet. L'annotation `@Transactional` au niveau de la classe de test a été évitée afin que les deux threads puissent accéder aux données enregistrées.

**Pourquoi ?**

> Le comportement des verrous peut différer entre H2 et PostgreSQL. Il était nécessaire de vérifier les opérations concurrentes avec le même moteur de base de données que celui utilisé par l'application et de s'assurer que les tests étaient réellement exécutés.

**Résultat final**

> Quatre scénarios de concurrence ont été validés avec PostgreSQL : recharge et paiement simultanés, recharge et capture simultanées, deux paiements dépassant ensemble le solde disponible et deux demandes de clôture simultanées. Pour une carte contenant 300 MAD, une recharge de 100 MAD et un paiement de 70 MAD ont produit un solde final de 330 MAD. La validation globale avec `mvn clean verify` a donné 323 tests réussis, sans échec, erreur de test ni test ignoré. Travail intégré via la PR #38 du dépôt cartati-issuer.