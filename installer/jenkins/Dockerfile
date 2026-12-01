# shepherd-jenkins: Jenkins as Shepherd runs it, built on the box by `install` and rebuilt by
# `docker compose build --pull jenkins`. Upstream's LTS on JDK 21, the plugins plugins.txt names at
# their newest, and casc.yaml applied at every start, so there is no setup wizard and nothing to
# click (D_docker_traefik, R_jenkins_image).
#
# casc.yaml stays outside /usr/share/jenkins/ref: the image copies ref/ into JENKINS_HOME only where
# a file is missing there, and this one must win at every start.
#
# The admin's password is not in the image: casc.yaml reads it from /run/secrets/admin-password,
# which docker-compose.yaml mounts from /etc/shepherd/jenkins.
FROM jenkins/jenkins:lts-jdk21
COPY plugins.txt /usr/share/jenkins/ref/plugins.txt
RUN jenkins-plugin-cli -f /usr/share/jenkins/ref/plugins.txt
COPY casc.yaml /usr/share/jenkins/casc.yaml
ENV CASC_JENKINS_CONFIG=/usr/share/jenkins/casc.yaml \
    JAVA_OPTS="-Djenkins.install.runSetupWizard=false -Djava.awt.headless=true -Xmx256m"
