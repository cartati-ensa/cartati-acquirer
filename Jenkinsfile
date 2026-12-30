// Pipeline cartati-acquirer — CFL-27 (Jenkins) / CFL-28 (images) / CFL-29 (déploiement)
// Jenkins : https://cartati-ensa.duckdns.org/jenkins/
//
// Sur chaque branche et PR : build + tests de merchant-service, du socle et de merchant-front.
// Sur main uniquement : 5 images publiées sur ghcr.io/cartati-ensa (tag b<build>-<sha court> + latest).
//   - merchant-service                                  contexte = racine du dépôt
//   - discovery-service, gateway-service, user-service  contexte = socle/ (projet Maven séparé)
//   - merchant-front                                    contexte = merchant-front/
/** Vrai si le commit construit est la fusion d'une Pull Request ; au moindre doute, faux : les contrats sont vérifiés. */
boolean fusionDePr() {
    return sh(returnStatus: true, label: 'Fusion d\'une PR ?', script: '''
        git rev-parse -q --verify HEAD^2 >/dev/null &&
        git log -1 --format=%s | grep -Eq '^Merge pull request #[0-9]+ from '
    ''') == 0
}

pipeline {
    agent any
    options {
        disableConcurrentBuilds()   // VM partagée : un build à la fois par branche
        buildDiscarder(logRotator(numToKeepStr: '10', artifactNumToKeepStr: '5'))   // limite l'historique sur le disque de la VM
        timestamps()
    }
    environment {
        REGISTRY      = credentials('registry-url')   // ghcr.io
        ORG           = 'cartati-ensa'
        APP_MODULES   = 'merchant-service'
        SOCLE_MODULES = 'discovery-service gateway-service user-service'
        // CFL-25 — references d'amorçage des compagnons (SHA complets, passees explicitement au
        // runner). Le depot courant (A) n'est PAS fige sur A_REF : il suit le checkout SCM teste.
        CFL25_C_REF   = '7b1911b3829657e166ec56a2f6f8435693f50ecc'  // cartati-issuer
        CFL25_B_REF   = '5aa65125915d2540d6ffb0a28e5e39828543c81f'  // cartati-switch (CFL-69 : contrats annulation et remboursement)
        CFL25_A_REF   = 'a14d66036a8eb68367d4005c1e67c9da4b9c58dd'  // cartati-acquirer (lot 4B)
        CFL25_C_URL   = 'https://github.com/cartati-ensa/cartati-issuer.git'
        CFL25_B_URL   = 'https://github.com/cartati-ensa/cartati-switch.git'
        CFL25_A_URL   = 'https://github.com/cartati-ensa/cartati-acquirer.git'
        // Chemin EXACT de l'execution courante (pas de glob run-*), partage entre le runner,
        // archiveArtifacts et junit.
        CFL25_RUN_REL = "cfl25-ci-evidence/run-${BUILD_NUMBER}"
        // Identifiant NEUF de l'execution : le runner le depose dans <evidence>/.run-owner ; le post
        // ne publie que si CE build possede le dossier (jamais le contenu d'un ancien run).
        CFL25_RUN_ID  = "${BUILD_TAG}"
    }
    stages {
        stage('Build + tests') {
            parallel {
                stage('merchant-service') {
                    steps { sh 'mvn -B clean verify' }
                }
                stage('socle') {
                    steps { sh 'mvn -B -f socle/pom.xml clean verify' }
                }
            }
            // Portee EXPLICITE aux modules reels : ne ramasse PAS les checkouts de contrat
            // (cfl25-ci-work/…/src-*/*/target) que le glob **/target/... capturerait au build suivant.
            post { always { junit allowEmptyResults: true, testResults: 'merchant-service/target/surefire-reports/TEST-*.xml, socle/discovery-service/target/surefire-reports/TEST-*.xml, socle/gateway-service/target/surefire-reports/TEST-*.xml, socle/user-service/target/surefire-reports/TEST-*.xml' } }
        }
        stage('merchant-front') {
            // npm ci + tests Karma (Chromium) dans un conteneur : rien à installer dans Jenkins
            steps { sh 'docker build --target test merchant-front' }
        }
        // CFL-25 — Chaine de contrat C -> B -> A, APRES les tests ordinaires et HORS du bloc
        // parallel (un seul executeur, pas de second processus Maven concurrent), AVANT les images.
        // Tout tourne dans ce job via le runner ci/cfl25-contracts.sh : aucun build job: en attente,
        // aucun Maven en arriere-plan, aucun -T. Le depot courant suit le checkout SCM ; les
        // compagnons sont epingles sur CFL25_*_REF. Depot Maven vide propre au run.
        // CFL-25 : une PR ne peut être fusionnée que si cette étape est verte (check obligatoire, branche à jour).
        // Sur main, la refaire pour la fusion de cette PR ajoute 5 à 8 minutes sans rien vérifier de plus.
        // Un commit poussé sur main sans PR n'a pas été vérifié : l'étape s'exécute.
        stage('Contrats C->B->A') {
            when { not { allOf { branch 'main'; expression { fusionDePr() } } } }
            steps {
                sh '''
                  set -e
                  export CFL25_ROLE=A
                  export CFL25_CURRENT_SRC="$WORKSPACE"
                  export CFL25_EVIDENCE_DIR="$WORKSPACE/${CFL25_RUN_REL}"
                  export CFL25_WORK="$WORKSPACE/cfl25-ci-work/run-${BUILD_NUMBER}"
                  export CFL25_RUN_ID="${CFL25_RUN_ID}"
                  echo "HEAD teste = $(git rev-parse HEAD) ; CHANGE_ID=${CHANGE_ID:-} CHANGE_TARGET=${CHANGE_TARGET:-}"
                  chmod +x ci/cfl25-contracts.sh
                  ci/cfl25-contracts.sh
                '''
            }
            post {
                always {
                    // try/finally : une erreur d'archivage n'empeche pas de tenter junit, et inversement ;
                    // l'echec initial (runner) ou de collecte garde le build en FAILURE.
                    // Chemin EXACT de CE run (CFL25_RUN_REL), jamais de fallback run-* sur d'anciens runs.
                    script {
                        def pErr = null
                        // PROPRIETE de l'execution : ne publier QUE si <evidence>/.run-owner == ce build.
                        // En cas de collision/ancien contenu, on ne republie rien comme preuve de ce run.
                        def owner = "${CFL25_RUN_REL}/.run-owner"
                        if (!fileExists(owner) || readFile(owner).trim() != env.BUILD_TAG) {
                            pErr = new Exception("Dossier de preuve non possede par ce build (collision/ancien contenu) : ${CFL25_RUN_REL}")
                        } else {
                            try {
                                archiveArtifacts artifacts: "${CFL25_RUN_REL}/**", allowEmptyArchive: false
                            } catch (e) { pErr = e }
                            try {
                                // Uniquement les XML de CONTRAT de ce run (pas de doublon des tests ordinaires).
                                junit allowEmptyResults: false,
                                      testResults: "${CFL25_RUN_REL}/*/surefire/TEST-*ContractVerifierTest.xml, ${CFL25_RUN_REL}/*/surefire/TEST-*ConsumerContractTest.xml"
                            } catch (e) { if (pErr == null) pErr = e }
                        }
                        if (pErr != null) { throw pErr }
                    }
                }
            }
        }
        stage('Images Docker') {
            when { branch 'main' }
            steps {
                script { env.TAG = "b${env.BUILD_NUMBER}-${env.GIT_COMMIT.take(7)}" }
                withCredentials([usernamePassword(credentialsId: 'registry-credentials', usernameVariable: 'U', passwordVariable: 'P')]) {
                    sh '''
                      set -e
                      echo "$P" | docker login "$REGISTRY" -u "$U" --password-stdin
                      trap 'docker logout "$REGISTRY" >/dev/null 2>&1 || true' EXIT
                      # Le registre coupe parfois une requête (timeout réseau) : jusqu'à 3 essais par image.
                      # Sans risque : un push déjà fait n'envoie rien de plus (« Layer already exists »).
                      push_retry() {
                        for i in 1 2 3; do
                          docker push "$1" && return 0
                          echo "Push de $1 échoué (essai $i/3), nouvel essai dans 15 s"
                          sleep 15
                        done
                        return 1
                      }
                      push() {   # $1 = nom de l'image, $2 = Dockerfile, $3 = contexte
                        # Le label relie le paquet ghcr.io au dépôt : il hérite des droits du dépôt (sinon « denied »
                        # quand un nouveau paquet est créé sans accès pour le compte qui pousse)
                        docker build -f "$2" \\
                          --label "org.opencontainers.image.source=https://github.com/cartati-ensa/cartati-acquirer" \\
                          -t "$REGISTRY/$ORG/$1:$TAG" -t "$REGISTRY/$ORG/$1:latest" "$3"
                        push_retry "$REGISTRY/$ORG/$1:$TAG"
                        push_retry "$REGISTRY/$ORG/$1:latest"
                      }
                      for m in $APP_MODULES; do push "$m" "$m/Dockerfile" . ; done
                      for m in $SOCLE_MODULES; do push "$m" "socle/$m/Dockerfile" socle ; done
                      push merchant-front merchant-front/Dockerfile merchant-front
                    '''
                }
            }
        }
        stage('Déploiement') {
            when { branch 'main' }
            steps {
                // CFL-29 : met à jour les conteneurs de la VM avec les images de ce build (voir deploy/README.md).
                // Sans /opt/cartati/acquirer/.env sur la VM, le script ne déploie rien et le build reste vert.
                withCredentials([usernamePassword(credentialsId: 'registry-credentials', usernameVariable: 'U', passwordVariable: 'P')]) {
                    sh 'bash /opt/cartati/deploy/deploy.sh acquirer "$TAG"'
                }
            }
        }
        // CFL-31 : même version sur k3s. Désactivé tant que la variable globale Jenkins CARTATI_K3S ne vaut
        // pas « true » (mise en service : cartati-acquirer/deploy/k8s/README.md).
        stage('Déploiement k3s') {
            when { allOf { branch 'main'; environment name: 'CARTATI_K3S', value: 'true' } }
            steps {
                withCredentials([file(credentialsId: 'k3s-kubeconfig', variable: 'KUBECONFIG')]) {
                    sh 'bash /opt/cartati/deploy/deploy-k8s.sh acquirer "$TAG"'
                }
            }
        }
    }
    // Disque de la VM : les runs de la chaîne de contrats gardent ~2 Go chacun (dépôt Maven propre au
    // run + clones). La preuve est déjà archivée par Jenkins : on vide l'espace de travail du run,
    // puis les images sans étiquette et le cache de build de plus de 48 h.
    post {
        always {
            sh '''
              rm -rf "$WORKSPACE/cfl25-ci-work" "$WORKSPACE/cfl25-ci-evidence"
              docker image prune -f || true
              docker builder prune -f --filter until=48h || true
            '''
        }
    }
}
