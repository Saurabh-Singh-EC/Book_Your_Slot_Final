// Jenkins job "bookyourslot": builds, tests, packages and deploys the app to the local kind cluster, then runs the
// end-to-end tests against it. Started manually. Expects the environment from the "bookyourslot-environment" job.
pipeline {
    agent any

    options {
        disableConcurrentBuilds()
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        timeout(time: 45, unit: 'MINUTES')
    }

    parameters {
        booleanParam(name: 'RUN_E2E', defaultValue: true, description: 'Run the end-to-end tests against the deployed app')
    }

    environment {
        CONTEXT = 'kind-bookyourslot'
        NAMESPACE = 'bookyourslot-local'
        CHART = 'deploy/helm/bookyourslot'
        REGISTRY = 'localhost:5001'
        TRIVY_IMAGE = 'aquasec/trivy:0.77.0'
        KUBECONFORM_IMAGE = 'ghcr.io/yannh/kubeconform:v0.8.0'
    }

    stages {
        stage('Check tools and environment') {
            steps {
                sh '''
                    for tool in docker kind helm kubectl; do
                      command -v "$tool" >/dev/null || { echo "Jenkins cannot find $tool: add /opt/homebrew/bin and /usr/local/bin to its PATH."; exit 1; }
                    done
                    missing="Run the bookyourslot-environment job (ACTION=up) first."
                    kind get clusters | grep -qx bookyourslot || { echo "No kind cluster. $missing"; exit 1; }
                    kubectl --context "$CONTEXT" get --raw /readyz >/dev/null 2>&1 || { echo "The kind cluster is not running. $missing"; exit 1; }
                    curl -sf -o /dev/null "http://$REGISTRY/v2/" || { echo "No registry on $REGISTRY. $missing"; exit 1; }
                    kubectl --context "$CONTEXT" -n "$NAMESPACE" get secret bookyourslot >/dev/null || { echo "No Secret. $missing"; exit 1; }
                    nc -z localhost 3306 || { echo "MySQL is not reachable on localhost:3306: run 'docker compose up -d mysql'."; exit 1; }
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
                    for env in local uat prod; do
                      helm lint "$CHART" -f "$CHART/values-$env.yaml" --set image.tag="$TAG"
                      helm template bookyourslot "$CHART" -f "$CHART/values-$env.yaml" --set image.tag="$TAG" > "rendered/$env.yaml"
                    done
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

        stage('Deploy') {
            steps {
                sh '''
                    helm upgrade --install bookyourslot "$CHART" --kube-context "$CONTEXT" -n "$NAMESPACE" \
                      -f "$CHART/values-local.yaml" --set image.tag="$TAG" --wait --timeout 3m
                '''
            }
        }

        stage('Smoke test') {
            when { expression { params.RUN_E2E } }
            steps {
                // One step: Jenkins stops background processes (the port-forward) when a step ends.
                sh '''
                    k() { kubectl --context "$CONTEXT" -n "$NAMESPACE" "$@"; }
                    url=http://localhost:9081
                    start_port_forward() {
                      # Only once a single pod is left, so the tunnel does not attach to one being replaced.
                      until [ "$(k get pods -l app.kubernetes.io/name=bookyourslot -o name | wc -l | tr -d ' ')" = 1 ]; do sleep 2; done
                      kubectl --context "$CONTEXT" -n "$NAMESPACE" port-forward svc/bookyourslot 9081:80 > port-forward.log 2>&1 &
                      echo $! > port-forward.pid
                      i=0
                      until curl -sf -o /dev/null "$url/actuator/health/readiness"; do
                        i=$((i + 1)); [ "$i" -lt 60 ] || { cat port-forward.log; exit 1; }; sleep 1
                      done
                    }
                    admin='{"email":"e2e-admin@bookyourslot.local","password":"E2e-admin-password1"}'

                    start_port_forward
                    # The end-to-end tests need their admin (ADMIN_EMAIL in values-local.yaml). On a new database it is
                    # registered here, and a restart promotes it.
                    curl -s -o /dev/null -X POST "$url/api/v1/booking/register" -H 'Content-Type: application/json' \
                      -d '{"firstName":"E2E","lastName":"Admin","email":"e2e-admin@bookyourslot.local","password":"E2e-admin-password1","address":"1 Test Street"}'
                    if ! curl -s -X POST "$url/api/v1/booking/login" -H 'Content-Type: application/json' -d "$admin" | grep -q '"roleName":"ADMIN"'; then
                      kill "$(cat port-forward.pid)"
                      k rollout restart deployment/bookyourslot
                      k rollout status deployment/bookyourslot --timeout=180s
                      start_port_forward
                    fi

                    ./deploy/jenkins/maven-in-container.sh verify -Pe2e -De2e.baseUrl=http://host.docker.internal:9081
                '''
            }
            post {
                always {
                    sh 'if [ -f port-forward.pid ]; then kill "$(cat port-forward.pid)" 2>/dev/null || true; rm -f port-forward.pid; fi'
                    junit allowEmptyResults: true, testResults: 'target/failsafe-reports/*.xml'
                }
            }
        }
    }
}
