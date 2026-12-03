# The admin's image, shepherd-admin: the web admin, serving on 8080, and its CLI at
# /opt/shepherd-cli/bin/shepherd-cli, which the box's installer/shepherd-cli runs with `docker exec`.
#
# Built on the box and published nowhere (D_java_admin in design/decisions.md). `./install-box`
# builds shepherd-web and shepherd-cli in production mode on the dev box and ships them with this file
# into /var/opt/shepherd/admin-image, the build context docker-compose.yaml names:
#
#   admin-image/Dockerfile
#   admin-image/shepherd-web/{bin,lib}    shepherd-web/build/install/shepherd-web
#   admin-image/shepherd-cli/{bin,lib}    shepherd-cli/build/install/shepherd-cli
#
# The same build on the newest JRE, as root on the box, which is how the admin's JRE gets patched:
#   cd /opt/shepherd-traefik/installer && docker compose build --pull shepherd && docker compose up -d shepherd
FROM eclipse-temurin:21-jre
# ssh-keygen makes a private project's deploy key, and gives its public half back (DeployKey).
RUN apt-get update \
 && apt-get install -y --no-install-recommends openssh-client \
 && rm -rf /var/lib/apt/lists/*
COPY shepherd-web /opt/shepherd-web/
COPY shepherd-cli /opt/shepherd-cli/
WORKDIR /opt/shepherd-web/bin
EXPOSE 8080
CMD ["./shepherd-web"]
