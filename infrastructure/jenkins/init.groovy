import jenkins.model.Jenkins
import hudson.security.HudsonPrivateSecurityRealm
import hudson.security.FullControlOnceLoggedInAuthorizationStrategy
import hudson.model.FreeStyleProject
import hudson.tasks.Shell

def j = Jenkins.get()
def realm = j.securityRealm instanceof HudsonPrivateSecurityRealm ? j.securityRealm : new HudsonPrivateSecurityRealm(false)
if (!realm.allUsers.any { it.id == "aqua" }) {
    realm.createAccount("aqua", System.getenv("JENKINS_LOCAL_PASSWORD"))
}
j.setSecurityRealm(realm)
def access = new FullControlOnceLoggedInAuthorizationStrategy()
access.setAllowAnonymousRead(false)
j.setAuthorizationStrategy(access)
j.save()
def name = "AquaSmart-Smoke"
if (!j.getItem(name)) {
    def job = j.createProject(FreeStyleProject, name)
    job.description = "Local integration checks for the running Compose project"
    job.buildersList.add(new Shell("""#!/bin/sh
set -eu
curl -fsS http://frontend/healthz
curl -fsS http://ai-inference:8000/health > /dev/null
for service in measurement:8081 forecast:8082 alert:8083 auth:8084 activity:8085
do
    curl -fsS "http://\${service%:*}-service:\${service#*:}/actuator/health" > /dev/null
    echo "checked \$service"
done
curl -fsS -H 'Accept: application/json' http://discovery-service:8761/eureka/apps > registry.json
for service in MEASUREMENT FORECAST ALERT ACTIVITY AUTH
do
    grep -q "\${service}-SERVICE" registry.json
done
echo "Five registered services"
"""))
    job.save()
}
j.getItem(name).scheduleBuild2(30)
