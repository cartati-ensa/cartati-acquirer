// Pipeline cartati-acquirer — CFL-27 (Jenkins) / CFL-28 (images) / CFL-29 (déploiement)
// Jenkins : https://cartati-ensa.duckdns.org/jenkins/
//
// Sur chaque branche et PR : build + tests de merchant-service, du socle et de merchant-front.
// Sur main uniquement : 5 images publiées sur ghcr.io/cartati-ensa (tag b<build>-<sha court> + latest).
//   - merchant-service                                  contexte = racine du dépôt
//   - discovery-service, gateway-service, user-service  contexte = socle/ (projet Maven séparé)
//   - merchant-front                                    contexte = merchant-front/
pipeline {
    agent any
    options {
        disableConcurrentBuilds()   // VM partagée : un build à la fois par branche
        timestamps()
    }
    environment {
        REGISTRY      = credentials('registry-url')   // ghcr.io
        ORG           = 'cartati-ensa'
        APP_MODULES   = 'merchant-service'
        SOCLE_MODULES = 'discovery-service gateway-service user-service'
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
            post { always { junit allowEmptyResults: true, testResults: '**/target/surefire-reports/*.xml' } }
        }
        stage('merchant-front') {
            // npm ci + tests Karma (Chromium) dans un conteneur : rien à installer dans Jenkins
            steps { sh 'docker build --target test merchant-front' }
        }
        // CFL-25 : décommenter quand le profil contract-tests existe côté acquirer
        // stage('Tests de contrat') {
        //     steps { sh 'mvn -B -Pcontract-tests verify' }
        // }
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
    }
    post { always { sh 'docker image prune -f || true' } }
}
