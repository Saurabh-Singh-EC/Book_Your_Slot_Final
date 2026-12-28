// Jenkins job "bookyourslot": builds, tests and packages the app, runs the end-to-end tests in a throwaway kind
// cluster, and only when they pass deploys to the local kind cluster and smoke-tests it. Started manually. Expects
// the environment from the "bookyourslot-environment" job.
pipeline {
    agent any

    options {
        disableConcurrentBuilds()
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        timeout(time: 45, unit: 'MINUTES')
    }

    environment {
        CONTEXT = 'kind-bookyourslot'
        NAMESPACE = 'bookyourslot-local'
        CHART = 'deploy/helm/bookyourslot'
        REGISTRY = 'localhost:5001'
        TRIVY_IMAGE = 'aquasec/trivy:0.77.0'
        KUBECONFORM_IMAGE = 'ghcr.io/yannh/kubeconform:v0.8.0'
        E2E_CLUSTER = "bys-e2e-${env.BUILD_NUMBER}"
    }

    stages {
        stage('Check tools and environment') {
            steps {
                sh '''
                    for tool in docker kind helm kubectl openssl; do
                      command -v "$tool" >/dev/null || { echo "Jenkins cannot find $tool: add /opt/homebrew/bin and /usr/local/bin to its PATH."; exit 1; }
                    done
                    missing="Run the bookyourslot-environment job (ACTION=up) first."
                    kind get clusters | grep -qx bookyourslot || { echo "No kind cluster. $missing"; exit 1; }
                    kubectl --context "$CONTEXT" get --raw /readyz >/dev/null 2>&1 || { echo "The kind cluster is not running. $missing"; exit 1; }
                    curl -sf -o /dev/null "http://$REGISTRY/v2/" || { echo "No registry on $REGISTRY. $missing"; exit 1; }
                    kubectl --context "$CONTEXT" -n "$NAMESPACE" get secret bookyourslot >/dev/null || { echo "No Secret. $missing"; exit 1; }
                    nc -z localhost 3306 || { echo "MySQL is not reachable on localhost:3306: run 'docker compose up -d mysql'."; exit 1; }
                    # Throwaway e2e clusters left behind by a run that was killed before its clean-up.
                    for cluster in $(kind get clusters | grep '^bys-e2e-' || true); do
                      ./deploy/scripts/e2e-env.sh down "$cluster"
                    done
                '''
                script {
                    env.TAG = sh(script: 'git rev-parse --short=7 HEAD', returnStdout: true).trim()
                    env.IMAGE = "${env.REGISTRY}/bookyourslot:${env.TAG}"
                    currentBuild.description = env.TAG
                }
            }
        }

        stage('Build and test') {
            steps {
                // In a Linux container, like the servers the app runs on: a Linux-only bug was caught this way before.
                sh './deploy/jenkins/maven-in-container.sh clean verify'
            }
            post {
                always { junit allowEmptyResults: true, testResults: 'target/surefire-reports/*.xml' }
                success { archiveArtifacts artifacts: 'target/*.jar', fingerprint: true }
            }
        }

        stage('Check Helm chart') {
            steps {
                sh '''
                    rm -rf rendered && mkdir rendered
                    for env in local e2e uat prod; do
                      helm lint "$CHART" -f "$CHART/values-$env.yaml" --set image.tag="$TAG"
                      helm template bookyourslot "$CHART" -f "$CHART/values-$env.yaml" --set image.tag="$TAG" > "rendered/$env.yaml"
                    done
                    cp deploy/e2e/*.yaml rendered/
                    docker run --rm -v "$WORKSPACE/rendered:/rendered" "$KUBECONFORM_IMAGE" -strict -summary /rendered
                '''
            }
        }

        stage('Image') {
            steps {
                // The image packages the jar tested above. The scan stops on a critical vulnerability that has a fix.
                sh '''
                    docker build -t "$IMAGE" .
                    docker run --rm -v /var/run/docker.sock:/var/run/docker.sock -v bookyourslot-trivy-cache:/root/.cache \
                      "$TRIVY_IMAGE" image --quiet --severity CRITICAL --ignore-unfixed --exit-code 1 "$IMAGE"
                    docker push "$IMAGE"
                '''
            }
        }

        stage('End-to-end tests') {
            steps {
                // A throwaway cluster with its own database and mail server: dev's data is never touched.
                sh '''
                    ./deploy/scripts/e2e-env.sh up "$E2E_CLUSTER" "$IMAGE"
                    MAVEN_NETWORK=kind MAVEN_MEMORY=1g ./deploy/jenkins/maven-in-container.sh verify -Pe2e \
                      -De2e.baseUrl="http://$E2E_CLUSTER-control-plane:30081"
                '''
            }
            post {
                always {
                    junit allowEmptyResults: true, testResults: 'target/failsafe-reports/*.xml'
                    sh '''
                        ./deploy/scripts/e2e-env.sh logs "$E2E_CLUSTER" > e2e-logs.txt 2>&1 || true
                        ./deploy/scripts/e2e-env.sh down "$E2E_CLUSTER"
                    '''
                    archiveArtifacts artifacts: 'e2e-logs.txt', allowEmptyArchive: true
                }
            }
        }

        stage('Deploy') {
            steps {
                sh '''
                    helm upgrade --install bookyourslot "$CHART" --kube-context "$CONTEXT" -n "$NAMESPACE" \
                      -f "$CHART/values-local.yaml" --set image.tag="$TAG" --wait --timeout 3m
                '''
            }
        }

        stage('Smoke test') {
            steps {
                // The app stays reachable at http://localhost:9081 (a fixed NodePort mapped by kind), also after the run.
                sh '''
                    url=http://localhost:9081
                    wait_ready() {
                      i=0
                      until curl -sf -o /dev/null "$url/actuator/health/readiness"; do
                        i=$((i + 1)); [ "$i" -lt 60 ] || { echo "The app is not reachable at $url."; exit 1; }; sleep 2
                      done
                    }
                    admin='{"email":"e2e-admin@bookyourslot.local","password":"E2e-admin-password1"}'

                    wait_ready
                    # The smoke tests need the admin (ADMIN_EMAIL in values-local.yaml). On a new database it is
                    # registered here, and a restart promotes it.
                    curl -s -o /dev/null -X POST "$url/api/v1/auth/register" -H 'Content-Type: application/json' \
                      -d '{"firstName":"E2E","lastName":"Admin","email":"e2e-admin@bookyourslot.local","password":"E2e-admin-password1","address":"1 Test Street"}'
                    if ! curl -s -X POST "$url/api/v1/auth/login" -H 'Content-Type: application/json' -d "$admin" | grep -q '"roleName":"ADMIN"'; then
                      kubectl --context "$CONTEXT" -n "$NAMESPACE" rollout restart deployment/bookyourslot
                      kubectl --context "$CONTEXT" -n "$NAMESPACE" rollout status deployment/bookyourslot --timeout=180s
                      wait_ready
                    fi

                    # Read-only: creates no test data in dev.
                    rm -rf target/failsafe-reports
                    ./deploy/jenkins/maven-in-container.sh verify -Pe2e -Dgroups=smoke -De2e.baseUrl=http://host.docker.internal:9081
                '''
            }
            post {
                always { junit allowEmptyResults: true, testResults: 'target/failsafe-reports/*.xml' }
            }
        }
    }
}
