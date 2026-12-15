// Pipeline cartati-acquirer — CFL-27 (Jenkins) / CFL-28 (images) / CFL-29 (déploiement)
//
// Images construites :
//   - merchant-service  : contexte = racine du dépôt
//   - discovery-service, gateway-service, user-service : contexte = socle/ (projet Maven séparé)
// Tag = <numéro de build>-<SHA court du commit> (+ latest), ex. 42-a1b2c3d
pipeline {
    agent any
    options {
        disableConcurrentBuilds()   // VM avec peu de cœurs : un build à la fois
        timestamps()
    }
    environment {
        REGISTRY = credentials('registry-url')        // ex. cartatiacr.azurecr.io ou <region>.ocir.io/<namespace>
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
        stage('Tests de contrat') {
            // CFL-25 : à brancher quand les tests de contrat existent ; un échec doit bloquer le pipeline
            steps { echo 'TODO CFL-25 : tests de contrat' }
        }
        stage('Images Docker versionnées') {
            when { branch 'main' }
            steps {
                script { env.TAG = "${env.BUILD_NUMBER}-" + sh(script: 'git rev-parse --short HEAD', returnStdout: true).trim() }
                withCredentials([usernamePassword(credentialsId: 'registry-credentials', usernameVariable: 'U', passwordVariable: 'P')]) {
                    sh '''
                      set -e
                      echo "$P" | docker login "$REGISTRY" -u "$U" --password-stdin
                      for m in $APP_MODULES; do
                        docker build -f $m/Dockerfile -t $REGISTRY/$m:$TAG -t $REGISTRY/$m:latest .
                        docker push $REGISTRY/$m:$TAG && docker push $REGISTRY/$m:latest
                      done
                      for m in $SOCLE_MODULES; do
                        docker build -f socle/$m/Dockerfile -t $REGISTRY/$m:$TAG -t $REGISTRY/$m:latest socle
                        docker push $REGISTRY/$m:$TAG && docker push $REGISTRY/$m:latest
                      done
                      docker logout "$REGISTRY"
                    '''
                }
            }
        }
        stage('Déploiement') {
            when { branch 'main' }
            // CFL-29 : déploiement sur l'environnement commun avec le TAG ci-dessus
            steps { echo "TODO CFL-29 : déployer le tag ${env.TAG}" }
        }
    }
    post { always { sh 'docker image prune -f || true' } }
}
