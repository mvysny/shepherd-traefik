# Testbed scenarios still to run

The testbed (`testbed/testbed`, `design/testing.md`) has run one scenario in this repo,
*v2-install*, on 2026-12-01. This note lists the next ones in order, with what each needs and
checks. A scenario's write-up moves into `design/testing.md` once it has run, and this note is
deleted when the list is empty. Ported from shepherd2-dokku's `design/ideas/testbed-scenarios.md`,
which was written for Dokku and its Ruby CLI; only the order and the kinds of check carry over.

## Resuming in a fresh session

- **The VM `shepherd2-tb` exists.** `testbed/testbed reset` takes it back to the `fresh` snapshot in
  seconds; it was last left holding v2's install.
- **libvirt access**: the script re-runs itself under `sg libvirt` when the shell predates the
  owner's group membership, so nothing needs restarting.
- **Run a long install or build in the background with a log file**, and read the log when it ends.
- **Room**: the dev box balloons to 30 GB of RAM; ask the owner for more disk rather than trimming a
  scenario. The VM's 8 GB default holds a 3 GB build.
- **Stop the VM afterwards**: `virsh -c qemu:///system shutdown shepherd2-tb`; it holds 8 GB of the
  dev box.

## A gap in the rig, before anything past the installer

- **How a check reaches an app is settled** (`D_wildcard_cert`, `testing.md` → *traefik-tls*): on
  :443 with `--cacert` and the testbed's self-signed wildcard. Until the installer makes that
  certificate, v2's labels ask a resolver with no challenge, so a check uses `curl -k`, and what
  Traefik serves then is for scenario 1 to see.
- **`Q_testbed_admin_image`: how the admin reaches the VM.** `push` copies `installer/` only;
  `docker-compose.yaml` runs `mvysny/shepherd-java:latest` from Docker Hub, which is not this
  working tree. Build the image on the dev box and `docker save | testbed ssh 'sudo docker load'`,
  as a `push` option, or let the VM build it from a pushed tree? Whichever, the admin under test is
  the working tree's. Once the admin's redeploy exists (`v-herd-next.md`), it is the answer: aimed
  at the VM, it copies the working tree's build in and the VM builds the image, as the real box
  does (`D_java_admin`).

## 1. v2 end to end, as it stands (next)

The baseline before the build step changes, and a rehearsal of exactly the steps the new installer
will automate. From `fresh`: `push`, `install`, then the printed follow-up steps by hand: the
admin image (above), the domain in `docker-compose.yaml`, `docker compose up -d`, Jenkins'
first-run wizard with one executor (`features-to-preserve.md` → `F_build_serial`), and Jenkins'
password into `config.json`.

- **The app**: `vaadin-boot-example-gradle`, the owner's, with a v2 `Dockerfile`, registered through
  `shepherd-cli create` with the README's simple descriptor.
- **Checks**: the network `vaadin-boot-example-gradle.shepherd` with Traefik on it; the Jenkins job
  polling, its first build green; `shepherd_vaadin-boot-example-gradle` running with its memory and
  CPU limits; the app answering through Traefik on :443, with `curl -k` (above); the admin's login
  page through Traefik; Compose v2's view of `version: '3'` in the compose file.
- **What it finds out**: whether v2's stack runs on 26.04 at all (Docker 29, Compose v2 2.40, the
  admin's JRE, Jenkins' LTS), and how long each manual step takes to automate.

## 2. the herokuish build step

`shepherd-build` runs herokuish now (`testing.md` → *build-step*). The trial's two apps,
`karibu-helloworld-application` (Gradle) and `vaadin-boot-example-maven` (Maven), with the repo files
the trial used, now through Jenkins rather than by hand.

- **Checks**: `cache-<id>` created on the first build, warm on the second; the build container's
  `memory.max` and `cpu.max` as the project asks; the buildpack picked from `pom.xml` or
  `build.gradle`, so a root `package.json` doesn't build Node, a repo's `.env` or `.buildpacks`
  overriding the pick, and a repo with neither build file refused (`D_buildpack`); a canary
  build-time variable in neither the image's configuration nor its files; `shepherd/<id>` running `/start web` on `PORT=8080`, reached through
  Traefik by its port label (`features-to-preserve.md` → `F_port_contract`, `R_traefik`); a
  runtime env var reaching the app, and a failed `docker run` reporting its value as `***`
  (`F_runtime_env`).
- **The timeout**: a build killed by Jenkins' 15-minute timeout leaves no `build-<id>` container
  behind (`F_build_timeout`).
- **Measures** the disk one app takes, image plus cache volume, which the box's sizing still lacks,
  and each build's peak memory under its 3 GB cap.

## 3. a project's life through the admin

Create, save and delete through the host's `shepherd-cli` wrapper, the descriptor on stdin, then the
same through the web admin. A save that
changes only a runtime setting restarts the container and builds nothing; one that changes a
build-time variable starts a build (`updateProject`). The descriptor lands in
`/var/opt/shepherd/admin/projects/<id>.json`, mode 0600, and `/etc/shepherd` still holds
`config.json` alone (`D_admin_state`); the README's recipe, `show` to a file, an edit of one runtime
variable, `update -f -`, restarts the container and builds nothing. After delete: no container,
no network, no Jenkins job, no `cache-<id>` volume. `deleteProject` today removes
`/var/cache/shepherd/docker/<id>` instead, so this check fails until it learns the volume.

## 4. uninstall, then install again

From a box with one app, `uninstall` back to vanilla, checked against the box's inventory in
`design/architecture.md`, then `install` again on the same VM, not a reset. Nothing of Shepherd's
survives, `/etc/shepherd` and `/var/opt/shepherd` included (`D_admin_state`); the installer alone
already passed that (`testing.md` → *installer*), and this run adds a box with an app, its
`cache-<id>` volume among what goes.

## 5. isolation, and what a container reaches

Two apps. From app A's container: app B's name doesn't resolve and its IP doesn't answer (done by
hand on the 2026-11-19 trial; now on the installed box). Traefik, on the host's network, routes to
both while on neither's network, and still does after `docker compose up -d --force-recreate
traefik` (`D_network_per_project`, `R_traefik`). Then what `D_hosting_firewall` leaves open,
measured: nothing answers on :8080 anywhere; a host service on `0.0.0.0` answers through A's
gateway and one on `127.0.0.1` doesn't; the same from a build container.

## 6. reboot

Reboot a box with apps on it: they come back by their restart policy; Traefik routes to every app
again; Jenkins polls again; the admin answers; the doctor passes (`safe-box-upgrade.md`).

## 7. the https rehearsal, waiting on the owner

`design/testing.md`'s level 3: the same VM, with Traefik's resolver doing DNS-01 against
Cloudflare and pointed at Let's Encrypt **staging**. It needs v-herd.app's zone on Cloudflare and a
`Zone:DNS:Edit` token for it, which stays on the VM and never enters this repo. Checks: one order,
for `*.v-herd.app`; a new app answers with that certificate and triggers no order of its own; the
admin at `admin.v-herd.app` under the same certificate; all with `curl --resolve … :443:<vm>` and
staging's root, since `.app` is HSTS-preloaded and staging is untrusted. Then `uninstall`, which
deletes the certificate with `/var/opt/shepherd`, and a reinstall that orders it again.

## 8. later, as the work lands

- **The installer's TLS** (`D_wildcard_cert`): every router, the admin's included, answers on :443
  under the testbed's self-signed wildcard, checked with `--cacert`; no container carries a TLS
  label; Traefik's log shows no ACME order and no `port is missing`.
- **The admin's login**: the seeded admin's random password (`D_admin_login`), and Google sign-in
  only on the real box, which alone has a certificate a browser trusts.
- **Postgres** (`postgres-support.md`), **a private repo** (`private-repo-credentials.md`),
  **build-failure mail** (`build-failure-notifications.md`), **the upgrade script and the doctor**
  (`safe-box-upgrade.md`): each note ends with its own check.
