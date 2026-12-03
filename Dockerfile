# The admin's image, shepherd-admin: the web admin, serving its pages and, under /api/, the control API
# the box's /opt/shepherd/shepherd-cli calls, on 8080.
#
# Built on the box and published nowhere (D_java_admin in design/decisions.md). `./install-box`
# builds shepherd-web in production mode on the dev box and ships it with this file into
# /var/opt/shepherd/admin-image, the build context docker-compose.yaml names:
#
#   admin-image/Dockerfile
#   admin-image/shepherd-web/{bin,lib}    shepherd-web/build/install/shepherd-web
#
# The same build on the newest JRE, as root on the box, which is how the admin's JRE gets patched:
#   cd /opt/shepherd && docker compose build --pull shepherd && docker compose up -d shepherd
FROM eclipse-temurin:21-jre
# ssh-keygen makes a private project's deploy key, and gives its public half back (DeployKey); git and
# tar are the builds' (BuildWorker).
RUN apt-get update \
 && apt-get install -y --no-install-recommends openssh-client git tar \
 && rm -rf /var/lib/apt/lists/*
COPY shepherd-web /opt/shepherd-web/
WORKDIR /opt/shepherd-web/bin
EXPOSE 8080
CMD ["./shepherd-web"]
