# shepherd-jenkins: Jenkins as Shepherd runs it, built on the box by `install` and rebuilt by
# `docker compose build --pull jenkins`. Upstream's LTS on JDK 21, the plugins plugins.txt names at
# their newest, and casc.yaml applied at every start, so there is no setup wizard and nothing to
# click (D_docker_traefik, R_jenkins_image). Each build runs on rootless podman, as Jenkins' own
# user, inside this container: Jenkins holds no Docker socket (R_nested_podman).
#
# casc.yaml stays outside /usr/share/jenkins/ref: the image copies ref/ into JENKINS_HOME only where
# a file is missing there, and this one must win at every start.
#
# The admin's password is not in the image: casc.yaml reads it from /run/secrets/admin-password,
# which docker-compose.yaml mounts from /etc/shepherd/jenkins.
#
# shepherd-build, the step every job runs, is copied in last, so an edit to it rebuilds that one
# layer: `docker compose build jenkins` without --pull keeps the LTS and the plugins as they are.
#
# WHY PODMAN IS SET UP SO
#   - podman, its user-namespace helpers and pasta come from Debian's archive, so `build --pull`
#     upgrades them with the image. No fuse-overlayfs: native overlay works here, and without the
#     fallback a refused mount fails the build rather than flipping the store to FUSE for good.
#   - newuidmap and newgidmap carry file capabilities instead of setuid: in a container, the setuid
#     form cannot write a multi-range map.
#   - jenkins gets a subordinate uid and gid range, 100000 to 165535, for the build's users:
#     herokuishuser, 32767 in the build, is 132766 on the host.
#   - containers.conf and storage.conf: see each file.
# It runs only in a container started as docker-compose.yaml starts int_jenkins: seccomp and
# AppArmor relaxed, /proc unmasked, /dev/net/tun.
FROM jenkins/jenkins:lts-jdk21
USER root
RUN apt-get update \
 && apt-get install -y --no-install-recommends podman crun uidmap passt libcap2-bin \
 && rm -rf /var/lib/apt/lists/* \
 && chmod u-s /usr/bin/newuidmap /usr/bin/newgidmap \
 && setcap cap_setuid=ep /usr/bin/newuidmap \
 && setcap cap_setgid=ep /usr/bin/newgidmap \
 && usermod --add-subuids 100000-165535 --add-subgids 100000-165535 jenkins
COPY containers.conf storage.conf /etc/containers/
USER jenkins
COPY plugins.txt /usr/share/jenkins/ref/plugins.txt
RUN jenkins-plugin-cli -f /usr/share/jenkins/ref/plugins.txt
COPY casc.yaml /usr/share/jenkins/casc.yaml
ENV CASC_JENKINS_CONFIG=/usr/share/jenkins/casc.yaml \
    JAVA_OPTS="-Djenkins.install.runSetupWizard=false -Djava.awt.headless=true -Xmx256m"
COPY shepherd-build /usr/local/bin/shepherd-build
