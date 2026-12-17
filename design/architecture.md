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
  on the `https` entrypoint, so no router under v-herd.app carries a TLS setting (`D_wildcard_cert`).
  It orders it over Cloudflare DNS-01 with the token in `/etc/shepherd/traefik`, mounted at
  `/run/secrets`. On the testbed the entrypoint names no resolver, and its file provider serves the
  self-signed wildcard `install` made; the flags are the same, their values from `.env`.
  A project's custom domains get a certificate each from a second resolver, `custom_domains`, over
  HTTP-01, which their routers name (`D_custom_https`); `acme.json` holds both resolvers'.
  It gives a request ten minutes to arrive, upload body included (`D_upload_timeout`). Its file
  provider also reads `dynamic/admin.yaml`, which `install` writes from `config.json`'s domain: the
  route to the admin on `127.0.0.1:8080`, `/api` left out, and the bare `v-herd.app`, over https
  and http, redirected to the guide at `mvysny.github.io/shepherd-traefik`; the admin refuses the
  bare domain as a project's custom domain.
- **The admin**, the systemd unit `shepherd-admin`, on the host (`D_admin_on_host`): `shepherd-web`
  from `/var/opt/shepherd/shepherd-web`, which `install-box` ships from the dev box, on Ubuntu's
  `openjdk-25-jre-headless`, as the system user `shepherd` in the group docker, under systemd's
  sandbox, listening on `127.0.0.1:8080` alone. It serves the web admin behind Traefik at
  `admin.v-herd.app` (`D_java_admin`), and on the same port `/api/`, the control API, which
  `shepherd-cli` calls with the token in `/etc/shepherd/api-token` and Traefik leaves out
  (`D_control_api`). It polls every project's repo and runs the builds, one at a time
  (`D_poll_scm`, `D_own_builder`), and drives Docker with the host's own `docker`.
- **`int_build`**, while a build runs: a container from the herokuish image the runtime image is
  pinned to, which the admin starts per build and removes after, on `build.int`, a network of its
  own, capped and hardened (`D_build_sandbox`, `D_quota`, `D_build_timeout`).
- **`shepherd-runtime`**: the image every app runs on, built on the box from
  `prod-box/runtime/Dockerfile`: Heroku's run image `heroku/heroku:24` with herokuish's `/start`
  and daemontools' `setuidgid`, both copied from the pinned herokuish image, and `herokuishuser`,
  uid 32767; no build tools (`D_buildpack`). Its label `shepherd.herokuish` names that herokuish
  image, and the admin builds on the image the label names, so the pin lives in the `Dockerfile`
  alone and a new pin rebuilds it; an app moves onto a new one at its next build.
- Per project `<id>`: the descriptor `/var/opt/shepherd/admin/projects/<id>.json`, the source of
  truth; a private one's deploy key, its private half, in `/var/opt/shepherd/admin/deploy-keys/<id>`
  (`D_private_repos`); its last three builds, each a record and a log in
  `/var/opt/shepherd/admin/builds/<id>/` (`D_own_builder`); the network `<id>.shepherd`, joined by
  the app alone; the cache volume `cache-<id>` (`D_buildpack`); the image `shepherd/<id>`, on
  `shepherd-runtime`; the container `shepherd_<id>`, restarted by Docker's restart policy; while
  *Keep /data across builds* is ticked, the volume `data-<id>`, mounted at `/data` in the app
  alone (`D_data_volume`). The cache, the volume and the container's writable layer are each capped
  (`D_disk_quota`).
- **The root's ext4 project quota**, which `install` turns on in two reboots: a dracut module whose
  hook gives the root the features `project` and `quota` at the next boot, then removed, and
  `prjquota` on the root's line in `/etc/fstab`. Each capped folder is a project of its own, its ID
  the folder's inode number: a volume's `_data`, or the containerd snapshot folder of a container's
  writable layer. `/opt/shepherd/shepherd-quota` caps one, as root on the host; the admin runs it
  through a privileged one-off container that `nsenter`s the host (`D_disk_quota`).
- **`/etc/shepherd/config.json`**: the box-wide settings, written once by the installer, then the
  operator's: the memory quota, the per-project runtime maxima, every build's cap and deadline
  (`D_quota`, `D_build_timeout`), the disk caps, only ever raised (`D_disk_quota`), `hostDNS`, the one admin's address, Google sign-in
  (`D_admin_login`). Unknown keys, and a missing domain or admin, fail the load. Beside it
  `api-token`, the control API's (`D_control_api`); `traefik/cloudflare-token`, the DNS token on
  v-herd.app, which `install-box` brings from the dev box (`D_wildcard_cert`); and `gmail-token.json`,
  v-herd.app's Gmail token for the `gmail.send` scope alone, which `gmail-consent` makes on the dev
  box and `install-box` brings the same way (`D_build_mail`). Mail is on exactly when it is there. `config.json` and
  the two tokens the admin reads are root's and readable by the group `shepherd`; `traefik/` is
  root's alone.
- **`/var/opt/shepherd`**: Traefik's certificates, root's alone; `shepherd-web`, the admin's build;
  and `admin`, the admin's state, its user's, 0700: the descriptors in `projects/`, the deploy keys
  in `deploy-keys/`, 0700 with each key 0600 (`D_private_repos`), the builds in `builds/`, the user
  registry `users.json`, the admin's random password `admin-password` (`D_admin_state`,
  `D_admin_login`). The admin writes each file atomically, and nothing else writes them: the
  operator changes a descriptor through `shepherd-cli update -f -`.
- **`/etc/systemd/system/shepherd-admin.service`**, which `install` copies from `prod-box/` and
  enables (`D_admin_on_host`).
- **`/etc/systemd/system/shepherd.slice`**, which `install` writes with `MemorySwapMax=0` and
  `/etc/docker/daemon.json` names as Docker's `cgroup-parent`: every container runs in it, so no
  app, build or Traefik swaps (`D_swap`).
- **`/shepherd.swap`**, 4 GB, which `install` makes and lists in `/etc/fstab` on a box with no swap
  of its own: swap for the processes outside every container, the admin's among them (`D_swap`).
- **`/etc/cron.weekly/shepherd-clearcache`**, a link to the installer's script: weekly, it prunes
  Docker's stopped containers, unused networks, `build.int` among them, and dangling images, and
  removes every `cache-<id>` no build is using, never a `data-<id>`. Then it drops from `acme.json`
  the certificates of custom domains no project lists, with Traefik stopped around the edit, and
  only when there is one (`D_custom_https`).
- **`/etc/cron.weekly/shepherd-upgrade`**, a link to the installer's script, which `run-parts` runs
  after the purge: it shuts the builds down, stops the admin, upgrades Ubuntu's packages, restarts
  Docker onto a replaced daemon, pulls Traefik's tag, rebuilds `shepherd-runtime` and starts the
  admin; a pending reboot it names and leaves to the operator (`D_box_upgrade`). Its log is
  `journalctl -t shepherd-upgrade`.
- **`/etc/apt/apt.conf.d/51shepherd-unattended-upgrades`**, which `install` writes: unattended-upgrades'
  blacklist, `openjdk-` and `docker.io`, so that the JRE and Docker move only in the weekly upgrade
  (`D_box_upgrade`).
- **`/usr/local/bin/shepherd-cli`**, a link to the installer's script: Bash over `curl` and `jq`,
  each verb a request to the control API on `127.0.0.1:8080` (`D_control_api`).
- **`/usr/local/bin/shepherd-doctor`**, a link to the box's health check: read-only, it checks
  Traefik, the admin's unit and API, the admin's mail as the admin reports it, the certificate
  Traefik serves, the box's swap and every container in `shepherd.slice`, the root's project quota
  and every running app's caps, and every built project's
  container and app through Traefik, and exits 1 naming what is wrong; `install-box` runs it last
  (`D_doctor`).

## Wiring

- The admin is one Gradle module, `shepherd-web`; its `backend` package references no Vaadin, and
  the UI and `ApiServlet` depend on it, never the other way round.
- A project is created, updated and deleted through `Projects`, the one class that keeps its
  descriptor, deploy key, containers and builds in step; a read of one part goes to that part
  (`ProjectFolder`, `BuildFolder`, `BuildWorker`). The one interface is the seam with Docker,
  `RuntimeContainerSystem`: `Services.newReal()` wires `TraefikDockerRuntimeContainerSystem` (the
  `docker` CLI: networks, `docker create` with Traefik labels and `docker start`, logs and stats, the
  slug's import; the disk caps through `HostDiskQuota`, read from `config.json` as each is set), and
  `Services.newFake()`, for dev mode and the tests, `InMemoryRuntimeContainerSystem` under the same
  `Projects`, its `BuildWorker` never started.
- `BuildWorker` is the box's builder: one thread, started by `Services.newReal()`, that polls, keeps
  the queue in memory, and runs each build, its clone, its container and its deploy, in the admin's
  own process (`D_own_builder`). `BuildFolder` keeps the records and logs.
- The web UI and `ApiServlet` are two front-ends over the same `Projects`, `BuildWorker` and folders:
  the API is the CLI's road in, and the one writer of the state is the admin (`D_control_api`).
- A private project's deploy key is made by `Projects.generateDeployKey()`, `ssh-keygen` on the
  host, and stored by `DeployKeyFolder`; `BuildWorker` hands it to `git` through
  `GIT_SSH_COMMAND`, against the host keys it pins (`D_private_repos`).
- In `shepherd-web`, global services live in the `Services` singleton, set once at boot; dev mode
  and the tests set it with `Services.newFake()`.

## Flows

**A commit lands** (every five minutes, per project):

1. The admin's poll asks the forge for the branch's head, `git ls-remote`, and queues the project
   where that is not the commit of its last finished build (`D_poll_scm`). A private repo's poll and
   clone go over SSH with its deploy key, against the host keys `BuildWorker` pins.
2. When the project's turn comes, the admin records the build as under way, clones the branch with
   `--depth 1`, picks the buildpack the repo names, or else the one for its `pom.xml` or
   `build.gradle`, and refuses a repo with neither (`D_buildpack`). It writes the build env vars as
   files, then runs `int_build` from the herokuish image `shepherd-runtime` was built on, on
   `build.int`, under `buildResources` and with `cache-<id>` mounted, made if missing and capped at
   `buildCacheMb` first (`D_build_sandbox`, `D_quota`, `D_disk_quota`): the checkout and the env vars go in as a tar on its stdin, `/build` runs as
   `herokuishuser`, cut after `buildTimeoutMinutes` (`D_build_timeout`), and `/app` comes out as a
   tar on its stdout, the slug, into a file; the build's log is its stderr. The container is
   removed.
3. The admin unpacks the slug's `app/` as root, owners kept, in a container from `shepherd-runtime`,
   commits it as `shepherd/<id>` with `/start web` as its command and the label
   `shepherd.project=<id>`, and removes it. On a project with `/data` ticked, it chowns the root
   of `data-<id>`, created if missing, to herokuishuser, from a one-off container. Then it stops
   and removes `shepherd_<id>`; on a project without the tick it removes `data-<id>`, if any
   (`D_data_volume`). It creates `<id>.shepherd` if the weekly prune took it, then creates the
   container again from the new image on that network, with `data-<id>` at `/data` when ticked,
   `PORT=8080`, the runtime env vars, memory and CPU limits, and Traefik's
   labels: the `https` entrypoint, the `Host` rule, and port 8080, which the image does not expose
   (`R_traefik`). Custom domains add a router on `http` naming them all; with https on, it
   redirects to https, and each domain gets a router of its own on `https` under `custom_domains`
   (`D_custom_https`). It caps the container's writable layer at `writableLayerMb` and `data-<id>` at
   `dataVolumeMb`, neither in use yet, then starts the container (`D_disk_quota`). Last, it prunes the
   project's images that lost the tag, the previous build's: no rollback (`D_buildpack`).
4. The admin records the build as passed or failed, with the commit the clone checked out, keeps
   the project's last three builds, and mails a failure, or a pass after one, to the project's
   addresses (`D_build_mail`).
5. Traefik sees the new container and routes `<id>.v-herd.app` to it, and orders a certificate
   for each of its custom domains that has none, a failed one again at its next routing change
   (`R_traefik_acme`).

**The admin starts** (a boot, an `install-box`, `systemctl restart shepherd-admin`): before its
builds start, it gives every running app the caps `config.json` holds now. One helper run sets the
limit of each folder capped before, with no restart, so a raised cap reaches every app at once; an
app whose folders were never capped is restarted as step 3 above does, capped (`D_disk_quota`).

**A project is registered** (web admin, or `shepherd-cli create` through the control API):

1. `Projects.validate()` checks the reserved ids (`D_admin_namespace`), the per-project
   maxima, the box's memory quota with this project added, and refuses an additional service.
2. The descriptor is written to `/var/opt/shepherd/admin/projects/<id>.json`, and a private
   project's deploy key to `deploy-keys/<id>`: the one the web form made when *private* was ticked,
   or a new one, which `shepherd-cli create` prints.
3. The network `<id>.shepherd` is created.
4. Its first build is queued.

**A project is saved** (`Projects.update`): the descriptor is rewritten; then a change to what the
build sees, or any save while the app has never run, queues a build, a change only to the runtime
restarts the container, as step 3 above does, `/data`'s tick included; anything else (a
description) does neither.

**A project is deleted** (web admin or `shepherd-cli delete`): its descriptor goes first, so a
build under way finds it gone and records nothing; then the build is taken off the queue, or its
container killed if it runs; then `cache-<id>`; then the container `shepherd_<id>`, `data-<id>`, the image
`shepherd/<id>` with any untagged one of the project's, and the network `<id>.shepherd`; a private
project's key file; its builds last. A project registered later under the same id starts with
nothing of this one's.

## Where to start reading

`shepherd-web/src/main/kotlin/backend/Projects.kt`, then `BuildWorker.kt` and
`containers/TraefikDockerRuntimeContainerSystem.kt`; on the box's side, `prod-box/install`'s header,
`prod-box/shepherd-admin.service` and `prod-box/docker-compose.yaml`.

## What is deliberately absent

- A scheduler or registry: a container is found by its name (`D_docker_traefik`).
- Builds from an app's own `Dockerfile` (`D_buildpack`).
- A CI server: the admin polls and builds (`D_own_builder`).
- The Docker socket, or a user namespace, in a build (`D_build_sandbox`).
- Webhooks and push-to-deploy (`D_poll_scm`).
- Zero-downtime redeploys: the old container stops before the new one starts (`D_docker_traefik`).
- A second node (`D_docker_traefik`).
- A firewall on the box: no ufw, no iptables or nftables rules but Docker's (`D_hosting_firewall`).
- Swap for a container: an app that runs out of memory is killed (`D_swap`).
