pipeline {
    agent any
    options { timeout(time: 35, unit: 'MINUTES'); disableConcurrentBuilds() }
    stages {
        stage('Java services') {
            steps { sh 'mvn -B -ntp -f backend/pom.xml verify' }
            post { always { junit allowEmptyResults: true, testResults: '**/target/surefire-reports/TEST-*.xml' } }
        }
        stage('React') {
            steps { sh 'npm --prefix frontend ci && npm --prefix frontend test && npm --prefix frontend run build' }
        }
        stage('Inference') {
            steps {
                sh """python3 -m venv .ci-venv
                    .ci-venv/bin/pip install -r ai-inference/requirements.txt
                    .ci-venv/bin/python -m pytest ai-inference/tests"""
            }
        }
        stage('Images') {
            steps { sh 'python3 scripts/configure.py && docker compose config -q && docker compose build' }
        }
    }
}
