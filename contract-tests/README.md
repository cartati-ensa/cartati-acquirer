# Tests de contrat — acquirer A (CFL-25, lot 4B)

Interface couverte : **A -> B**, `POST /api/v1/authorizations`, d'après le contrat A -> B (CFL-21).
On vérifie que le **vrai** `SwitchClient` de production du `merchant-service` sait émettre une requête
reconnue par les stubs **réellement générés par le switch B** et interpréter fidèlement leurs réponses.

Ces tests sont isolés sous le profil Maven `contract-tests` du module `merchant-service` (hors profil :
aucune dépendance SCC ajoutée, build et packaging inchangés).

## Principe

- On exerce le **vrai** `SwitchClient` (`com.cartati.merchant.client.SwitchClient`), construit via son
  **constructeur public de production** `(RestClient.Builder, switchUrl, timeoutMs)` avec le
  `RestClient.Builder` **auto-configuré par Spring Boot** (convertisseurs HTTP et `ObjectMapper` de
  Boot : sérialisation **ISO-8601 UTC** des `Instant`). Aucun mock de `SwitchClient` ni de
  `RestClient`, aucun mapping WireMock écrit à la main, aucun constructeur réservé aux tests.
- Les stubs WireMock **réellement générés par le switch B** sont rejoués par **Spring Cloud Contract
  Stub Runner** en mode **LOCAL**, sur **port dynamique**. L'URL du serveur WireMock est obtenue via
  `stubFinder.findStubUrl("com.cartati", "switch-service")` puis passée comme `switchUrl` au client.
- **Contexte minimal et isolé** : `java/com/cartati/consumer/SwitchClientConsumerContractTest.java`.
  La config (`ConsumerContractTestConfig`) est une `@Configuration` *primaire* fournie via `classes`
  (empêche le chargement de `MerchantServiceApplication`, des contrôleurs, des services métier, de JPA
  et de PostgreSQL) ; DataSource/JPA sont exclues par `@EnableAutoConfiguration(exclude = …)` et Eureka
  est désactivé par propriété. Le test vit dans `com.cartati.consumer`, hors du package de balayage de
  l'application (`com.cartati.merchant`), donc non détectable par les autres tests. Données
  exclusivement fictives.

## Prérequis : stubs de B dans le dépôt Maven local

Le JAR de stubs du switch doit être présent dans `~/.m2` avec sa **version explicite**
`0.1.0-SNAPSHOT` et le classifier `stubs` :

```
com.cartati:switch-service:0.1.0-SNAPSHOT:stubs
```

Ce JAR provient du **lot 4A** du switch B (trois stubs **indépendants**, sans clé de scénario
WireMock), commit `fc99b82ac27ef54d4a52d1a01d43a67aa0631194` de la branche
`feature/CFL-25-stubs-switch-independants`. Depuis le dépôt **`cartati-switch`** (au niveau de ce
commit), il s'installe par :

```bash
mvn -B -Pcontract-tests clean install
# -> installe com.cartati:switch-service:0.1.0-SNAPSHOT:stubs dans ~/.m2
```

Le profil de B exécute aussi les tests consommateurs B→C : les stubs actuels de C doivent donc
être installés au préalable. Voir le README de tests de contrat du dépôt `cartati-switch` pour ce
prérequis. La chaîne complète d'installation locale suit l'ordre C, puis B, avant les tests de A.

> **Attention — version mutable.** `0.1.0-SNAPSHOT` est mutable. Le JAR utilisé pour ce lot a
> l'empreinte SHA-256 `cce6d2e90fffa01514cbf4b696b7ed3c2381e0e5a0118789db6b35c1441a6d49` et contient
> exactement trois mappings **sans** `scenarioName` / `requiredScenarioState` / `newScenarioState`
> (stubs indépendants, appelables dans n'importe quel ordre). Tant que la PR 4A du switch n'est pas
> fusionnée, régénérer depuis l'ancien `main` de B réintroduirait des préfixes numériques et donc un
> **séquencement** WireMock : utiliser le JAR 4A dont la provenance est établie, ne pas reconstruire B
> par routine.

## Lancer les tests (depuis la racine de `cartati-acquirer`)

```bash
# tests ordinaires + tests de contrat consommateur A -> B
mvn -B -Pcontract-tests clean verify

# build ordinaire (hors profil) : les tests consommateurs ne s'exécutent pas
mvn -B verify
```

L'exécution Surefire dédiée `consumer-contract-tests` (`**/*ConsumerContractTest.java`,
`failIfNoTests=true`) fait échouer le build si aucun test consommateur n'est découvert. L'absence du
JAR de stubs fait échouer le contexte Spring (aucun skip ni fallback) : un contrat non vérifiable ne
« passe » jamais silencieusement.

## Scénarios (build vert)

Les trois scénarios correspondent aux trois stubs existants de `POST /api/v1/authorizations` chez B.
Valeurs exactes des fixtures (centimes, `MAD`, `ECOMMERCE`, `card`/`merchant` complets,
`requestedAt=2026-12-14T10:15:30Z`) ; vérifications communes à chaque réponse : `transactionId` exact,
`amount`/`currency` conservés, `maskedPan=400000******7899`, `respondedAt` désérialisé en `Instant`
égal à `2026-12-14T10:15:31Z`, `message` nul (absent des stubs).

1. **Autorisation acceptée** — 200 `AUTORISEE`, `authorizationCode=A1B2C3`, `declineCode` nul,
   `otpRequired=false`, `otpExpiresAt` nul.
2. **Refus métier** — 200 `REFUSEE` / `SOLDE_INSUFFISANT` (**pas** une exception HTTP),
   `authorizationCode` nul, `otpRequired=false`, `otpExpiresAt` nul.
3. **OTP requis** — 200 `EN_ATTENTE`, `otpRequired=true`, `otpExpiresAt=2026-12-14T10:20:31Z`,
   `authorizationCode`/`declineCode` nuls.

## Garde-fous

- **Le vrai client, pas un mock.** On utilise le constructeur public de production et le
  `RestClient.Builder` de Boot : une requête mal sérialisée (p. ex. `Instant` en timestamp epoch au
  lieu d'ISO-8601) ou un en-tête incorrect ne serait appariée par aucun stub et ferait **échouer** le
  test, jamais « réussir » sur un 404.
- **Sérialisation ISO préservée.** Le builder est cloné avant d'être passé au client (qui le mute :
  `requestFactory` + `baseUrl`), ce qui préserve les convertisseurs/`ObjectMapper` de Boot sans
  polluer le bean partagé.
- **Pas de faux scénarios.** Aucun scénario `400`, `submitOtp` ou `getState` n'est ajouté : aucun stub
  fournisseur correspondant n'est inclus dans le JAR 4A. Leur éventuelle extension fera l'objet d'un
  lot annoncé séparément.
- **Exclusion ciblée.** L'exclusion `**/*ConsumerContractTest.java` est portée par la seule exécution
  Surefire `default-test` (build de base), de sorte que le build sans profil ne les exécute pas — y
  compris après un build avec profil sans `clean`. L'exécution dédiée `consumer-contract-tests` du
  profil n'hérite pas de cette exclusion.

## Portée et limites

- Ces tests prouvent le **contrat HTTP** A -> B (forme de la requête émise et interprétation de la
  réponse) contre les stubs de B. Ils **ne valident pas** : le parcours métier complet de A, un switch
  B ou un émetteur C réels, la persistance, l'idempotence sur `transactionId`, ni la découverte Eureka
  de production. Le test transmet directement au client l'URL du stub obtenue par `StubFinder` ;
  aucune résolution de nom de service par Eureka ou LoadBalancer n'est exercée.
- **Coordonnées LOCAL explicites.** Les coordonnées
  `com.cartati:switch-service:0.1.0-SNAPSHOT:stubs` sont écrites dans l'annotation
  `@AutoConfigureStubRunner`. Ce n'est **pas** équivalent à un simple `-Dstubrunner.ids` passé en
  ligne de commande ; l'articulation précise (coordonnées, mode, dépôt) devra être traitée avec la
  stratégie CI convenue.
- **Distribution des stubs et intégration CI à finaliser avec Malika.** Pour l'instant les stubs de B
  sont partagés **uniquement par installation locale** dans `~/.m2`. Un dépôt Maven distant n'est pas
  une obligation : une piste est une **chaîne séquentielle dans le même job Jenkins**, avec un dépôt
  Maven dédié à l'exécution (B génère/installe ses stubs, puis A exécute ses tests consommateurs).
  Il reste à démontrer qu'une rupture de contrat bloque le check requis de la PR source. L'intégration
  CI n'est donc **pas terminée** et CFL-25 ne peut être déclaré terminé après les seuls tests locaux
  (à coordonner, cf. CFL-27).
