// Jenkins job "bookyourslot-environment": creates (up) or removes (down) the local environment the app pipeline
// deploys into: kind cluster, local registry, namespace and Secret. Started manually.
pipeline {
    agent any

    options {
        disableConcurrentBuilds()
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '10'))
        timeout(time: 15, unit: 'MINUTES')
    }

    parameters {
        choice(name: 'ACTION', choices: ['up', 'down'], description: 'up: create what is missing; down: remove the cluster and the registry')
    }

    stages {
        stage('Check tools') {
            steps {
                sh '''
                    for tool in docker kind kubectl; do
                      command -v "$tool" >/dev/null || { echo "Jenkins cannot find $tool: add /opt/homebrew/bin and /usr/local/bin to its PATH."; exit 1; }
                    done
                '''
            }
        }

        stage('Environment up') {
            when { expression { params.ACTION == 'up' } }
            steps {
                withCredentials([
                    string(credentialsId: 'bookyourslot-db-password', variable: 'DB_PASSWORD'),
                    string(credentialsId: 'bookyourslot-jwt-secret', variable: 'JWT_SECRET'),
                    string(credentialsId: 'bookyourslot-mail-username', variable: 'MAIL_USERNAME'),
                    string(credentialsId: 'bookyourslot-mail-password', variable: 'MAIL_PASSWORD'),
                    string(credentialsId: 'bookyourslot-mail-from', variable: 'MAIL_FROM'),
                    string(credentialsId: 'bookyourslot-admin-password', variable: 'ADMIN_PASSWORD'),
                ]) {
                    sh './deploy/scripts/local-env-up.sh'
                }
            }
        }

        stage('Environment down') {
            when { expression { params.ACTION == 'down' } }
            steps {
                sh './deploy/scripts/local-env-down.sh'
            }
        }
    }
}
