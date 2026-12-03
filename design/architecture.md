# Architecture

How the pieces compose — what no single symbol can say and what would be expensive to overturn:
the box's inventory, the wiring, the flows, where to start reading. **Normative: the code
conforms.** Change this file first, then the code. Not here: why (`decisions.md` — cite the `D_`),
what upstream does (`research.md` — cite the `R_`), one symbol's or one script's behaviour (its doc
comment or comment header), the module map (`AGENTS.md`). The installer's remaining manual steps
are not built yet; for those, this file is the target.

---

## The box

One Ubuntu 26.04 machine (`D_host_os`) running Docker, behind its hosting provider's firewall and
no other (`D_hosting_firewall`), with Shepherd's scripts in `/opt/shepherd`, its
settings in `/etc/shepherd/config.json` and its state under `/var/opt/shepherd`:

- **`int_traefik`**, from `prod-box/docker-compose.yaml`, on the host's network: the reverse proxy
  on :80 and :443, with no API or dashboard. It discovers containers through the Docker socket,
  routes `https://<id>.v-herd.app` by their labels to each container's IP, joining none of their
  networks (`D_network_per_project`), and holds the one wildcard certificate, set with its resolver
  on the `https` entrypoint, so no router under v-herd.app carries a TLS label (`D_wildcard_cert`).
  It orders it over Cloudflare DNS-01 with the token in `/etc/shepherd/traefik`, mounted at
  `/run/secrets`. On the testbed the entrypoint names no resolver, and its file provider serves the
  self-signed wildcard `install` made; the flags are the same, their values from `.env`.
  A project's custom domains get a certificate each from a second resolver, `custom_domains`, over
  HTTP-01, which their routers name (`D_custom_https`); `acme.json` holds both resolvers'.
  It gives a request ten minutes to arrive, upload body included (`D_upload_timeout`).
  The bare `v-herd.app`, over https and http, redirects to the guide at
  `mvysny.github.io/shepherd-traefik`, by two routers on `int_shepherd`'s labels, which no request
  passes; the admin refuses the bare domain as a project's custom domain.
- **`int_jenkins`**: one job per project, polling its repo (`D_poll_scm`), aborted after an hour
  as a backstop (`D_build_timeout`); one executor, so one build at a time on the box. Reachable only from the admin, at `http://jenkins:8080` on `admin.int`;
  no Traefik route, which takes `traefik.enable=false`, since Traefik routes an unlabelled container
  too (`R_traefik`). It runs `shepherd-jenkins`, built on the box from `prod-box/jenkins/`:
  upstream's `lts-jdk21`, the plugins `plugins.txt` names, and `casc.yaml`, applied at every start,
  so nothing set in its UI survives a restart; and the build step, `shepherd-build`, on its `PATH`,
  so Jenkins mounts nothing of the repo. `casc.yaml` pins github.com's and gitlab.vaadin.com's SSH
  host keys, so a private repo clones from those two alone (`D_private_repos`). Its one account's password is
  `/etc/shepherd/jenkins/admin-password`, mounted at `/run/secrets` (`D_single_operator`), beside
  `deploy-token`, which its build step shows the admin (`D_deploy_endpoint`). It holds no Docker
  socket: every build runs on rootless podman inside it, as Jenkins' uid 1000, its store mounted
  from `/var/opt/shepherd/podman`, under the four relaxations `docker-compose.yaml` gives the
  container and the AppArmor profile `shepherd-jenkins`, and with podman's run state on a tmpfs
  (`D_rootless_build`). The admin caps the container as a whole as each build starts (`D_quota`).
- **`int_shepherd`**: the admin, from `shepherd-admin`, an image the box builds itself from what
  `install-box` ships from the dev box into `/var/opt/shepherd/admin-image`, serving the web admin on 8080
  behind Traefik at `admin.v-herd.app`, with the CLI inside (`D_java_admin`). On the same port,
  `/jenkins/` answers Jenkins' build step on `admin.int`, token required, and Traefik's router
  leaves it out (`D_deploy_endpoint`). It holds the Docker socket.
- **`admin.int`**: the network of Jenkins and the admin; no app ever joins it
  (`D_network_per_project`).
- **`shepherd-runtime`**: the image every app runs on, built on the box from
  `prod-box/runtime/Dockerfile`: Heroku's run image `heroku/heroku:24` with herokuish's `/start`
  and daemontools' `setuidgid`, both copied from the pinned herokuish image, and `herokuishuser`,
  uid 32767; no build tools (`D_buildpack`). Its label `shepherd.herokuish` names that herokuish
  image, and the admin hands the build step the image the label names, so the pin lives in the
  `Dockerfile` alone and a new pin rebuilds it; an app moves onto a new one at its next build.
- Per project `<id>`: the descriptor `/var/opt/shepherd/admin/projects/<id>.json`, the source of
  truth; a private one's deploy key, its private half, in `/var/opt/shepherd/admin/deploy-keys/<id>`,
  and its copy in Jenkins, credential `deploy-<id>` (`D_private_repos`); the network `<id>.shepherd`, joined by the app alone; the cache volume `cache-<id>`, in
  Jenkins' podman store (`D_buildpack`); the image `shepherd/<id>`, on `shepherd-runtime`; the container `shepherd_<id>`, restarted by Docker's
  restart policy.
- **`/etc/shepherd/config.json`**: the box-wide settings, written once by the installer, root-only,
  then the operator's: the memory quota, the per-project runtime maxima and every build's cap
  (`D_quota`), Jenkins' address and
  user, `hostDNS`, the one admin's address, Google sign-in (`D_admin_login`). Unknown keys, and a
  missing domain or admin, fail the load.
  `int_shepherd` mounts `/etc/shepherd` read-only, and so reads Jenkins' password from
  `jenkins/admin-password` there, and the build step's token from `jenkins/deploy-token`. Beside
  them, `traefik/cloudflare-token`, the DNS token on v-herd.app, which `install-box` brings from the
  dev box (`D_wildcard_cert`), and `gmail-token.json`, v-herd.app's Gmail token for the `gmail.send`
  scope alone, which `gmail-consent` makes on the dev box and `install-box` brings the same way. Mail
  is on exactly when it is there; Jenkins mounts `jenkins/` alone, so never sees it.
- **`/var/opt/shepherd`**: Jenkins' home; `podman`, Jenkins' rootless store, the herokuish image and
  every `cache-<id>`, its files owned by Jenkins' subordinate uids; Traefik's certificates; and
  `admin`, the admin's state,
  root-only and mounted read-write into `int_shepherd` at the same path: the descriptors in
  `projects/`, the deploy keys in `deploy-keys/`, 0700 with each key 0600 (`D_private_repos`), the
  user registry `users.json`, the admin's random password `admin-password` (`D_admin_state`,
  `D_admin_login`). The admin writes each file
  atomically, and nothing else writes them: the operator changes a descriptor through
  `shepherd-cli update -f -`.
- **`/etc/apparmor.d/shepherd-jenkins`**, the profile `int_jenkins` runs under, which `install`
  copies from `prod-box/jenkins/` and loads (`D_rootless_build`).
- **`/etc/cron.weekly/shepherd-clearcache`**, a link to the installer's script: weekly, it prunes
  Docker's dangling images, and podman's store inside `int_jenkins`: the per-project caches and the
  herokuish image. Then it drops from `acme.json` the certificates of custom domains no project
  lists, with Traefik stopped around the edit, and only when there is one (`D_custom_https`).
- **`/usr/local/bin/shepherd-cli`**, a link to the installer's wrapper, which runs the admin's CLI
  inside `int_shepherd` with `docker exec`; a descriptor goes in on stdin, as `-f -`.
- **`/usr/local/bin/shepherd-doctor`**, a link to the box's health check: read-only, it checks the
  admin plane, the certificate Traefik serves and every built project's container and app through
  Traefik, and exits 1 naming what is wrong; `install-box` runs it last (`D_doctor`).

## Wiring

- The admin is one Gradle module, `shepherd-web`; its `backend` package references no Vaadin, and
  the UI and `ApiServlet` depend on it, never the other way round.
- A project is created, updated and deleted through `Projects`, the one class that keeps its
  descriptor, deploy key, containers and builds in step; a read of one part goes to that part
  (`ProjectFolder`, `BuildFolder`, `BuildWorker`). The one interface is the seam with Docker,
  `RuntimeContainerSystem`: `Services.newReal()` wires `TraefikDockerRuntimeContainerSystem`, and
  `Services.newFake()`, for dev mode and the tests, `InMemoryRuntimeContainerSystem` under the same
  `Projects`, its `BuildWorker` never started.
- `JenkinsBasedShepherdClient` composes `SimpleJenkinsClient` (Jenkins' REST API; a job's name is
  the project id, its build step calls `shepherd-build <id>`) with
  `TraefikDockerRuntimeContainerSystem` (the `docker` CLI: networks, `docker run` with Traefik
  labels, logs and stats, and `docker update` of `int_jenkins`).
- A private project's deploy key is made by `Projects.generateDeployKey()`, `ssh-keygen` in
  `int_shepherd`, and stored by `DeployKeyFolder`; `SimpleJenkinsClient` pushes it to Jenkins'
  credentials REST API as `deploy-<id>`, which the job's SCM names (`D_private_repos`).
- In `shepherd-web`, global services live in the `Services` singleton, set once at boot; dev mode
  and the tests set it with `Services.newFake()`.
- The build step is a script Jenkins runs, not admin code: it reaches the admin only over HTTP, at
  `http://int_shepherd:8080/jenkins/` with the token, which `shepherd-web`'s `JenkinsServlet`
  answers: `projects/<id>/build` as a build starts, which `ShepherdClient.startBuild()` answers with
  the caps it set, the deadline and the herokuish image, and the slug's upload at the end, which
  `ShepherdClient.deploy()` imports and restarts the project on (`D_deploy_endpoint`).

## Flows

**A commit lands** (every five minutes, per project):

1. Jenkins' git trigger sees the branch moved and runs the job, which exports the project's build
   env vars and calls `shepherd-build <id>` in the checkout. A private repo's poll and clone go over
   SSH with credential `deploy-<id>`, against the host keys `casc.yaml` pins.
2. `shepherd-build` calls the admin's `/jenkins/projects/<id>/build`, which caps `int_jenkins` at
   `buildResources` and answers it, with `buildTimeoutMinutes` and the herokuish image
   `shepherd-runtime` was built on (`D_quota`). Then it streams the checkout and the env vars into a
   rootless podman container from that image, run as `herokuishuser` at `oom_score_adj` 1000, with
   `cache-<id>` mounted, and `/build` cut after `buildTimeoutMinutes` (`D_rootless_build`,
   `D_build_timeout`); the buildpack the repo names, or else the one the build step picks for its
   `pom.xml` or `build.gradle`, compiles it; a repo with neither is refused (`D_buildpack`).
3. Once `/build` is done, the build container writes `/app` as a tar on its stdout, the slug, into a
   file, and is removed; `shepherd-build` uploads the slug to the admin's
   `/jenkins/projects/<id>/slug` and waits for its answer (`D_deploy_endpoint`).
4. The admin unpacks the slug's `app/` as root, owners kept, in a container from `shepherd-runtime`,
   commits it as `shepherd/<id>` with `/start web` as its command and the label
   `shepherd.project=<id>`, and removes it. Then it stops and
   removes `shepherd_<id>`, creates `<id>.shepherd` if the weekly prune took it, then starts the
   container again from the new image on that network, with `PORT=8080`,
   the runtime env vars, memory and CPU limits, and Traefik's labels: the `https` entrypoint, the
   `Host` rule, and port 8080, which the image does not expose (`R_traefik`). Custom domains add a
   router on `http` naming them all; with https on, it redirects to https, and each domain gets a
   router of its own on `https` under `custom_domains` (`D_custom_https`). Last, it prunes the
   project's images that lost the tag, the previous build's: no rollback (`D_deploy_endpoint`).
5. Traefik sees the new container and routes `<id>.v-herd.app` to it, and orders a certificate
   for each of its custom domains that has none, a failed one again at its next routing change
   (`R_traefik_acme`).

**A project is registered** (web admin or `shepherd-cli create`):

1. `Projects.validate()` checks the reserved ids (`D_admin_namespace`), the per-project
   maxima, the box's memory quota with this project added, and refuses an additional service.
2. The descriptor is written to `/var/opt/shepherd/admin/projects/<id>.json`, and a private
   project's deploy key to `deploy-keys/<id>`: the one the web form made when *private* was ticked,
   or a new one, which `shepherd-cli create` prints.
3. The network `<id>.shepherd` is created.
4. A private project's credential `deploy-<id>` is pushed to Jenkins, the Jenkins job is created and
   its first build started.

**A project is saved** (`updateProject`): a private project's credential is pushed to Jenkins
again first, so a Jenkins that lost it gets it back, and a project that lost its key file fails
before anything changes; then the descriptor is rewritten; then a change to what
the build sees starts a Jenkins build, a change only to the runtime restarts the container, and
anything else (a description, an owner) does neither.

**A project is deleted** (web admin or `shepherd-cli delete`): its Jenkins job goes first, so no
poll starts another build, its workspace wiped just before it, the last checkout, with its `@tmp`
sibling, where a private repo's clone keeps its key while it runs, since Jenkins' delete keeps both
(`R_jenkins_image`); its credential `deploy-<id>` after it; then `cache-<id>`, removed from Jenkins' podman store by a `docker exec`
into `int_jenkins` as `jenkins`, since the admin's Docker sees none of podman's volumes; then the
container `shepherd_<id>`, the image `shepherd/<id>` with any untagged one of the project's, and
the network `<id>.shepherd`; a private project's key file; the descriptor last. A project registered later under the same id starts with nothing of this one's.

## Where to start reading

`shepherd-web/src/main/kotlin/backend/Projects.kt`, then `BuildWorker.kt` and
`containers/TraefikDockerRuntimeContainerSystem.kt`; on the box's side, `prod-box/install`'s header
and `prod-box/docker-compose.yaml`.

## What is deliberately absent

- A scheduler or registry: a container is found by its name (`D_docker_traefik`).
- Builds from an app's own `Dockerfile` (`D_buildpack`).
- A Docker socket in Jenkins (`D_rootless_build`).
- Webhooks and push-to-deploy (`D_poll_scm`).
- Zero-downtime redeploys: the old container stops before the new one starts (`D_docker_traefik`).
- A second node (`D_docker_traefik`).
- A firewall on the box: no ufw, no iptables or nftables rules but Docker's (`D_hosting_firewall`).
