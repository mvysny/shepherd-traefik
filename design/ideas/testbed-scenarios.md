# Testbed scenarios still to run

The testbed (`testbed/testbed`, `design/testing.md`) has run ten scenarios in this repo by
2026-12-02, each written up in `testing.md`. This note lists the next ones in order, with what each
needs and checks. A scenario's write-up moves into `design/testing.md` once it has run, and this
note is deleted when the list is empty.

**Paused 2026-12-02, partway**: scenarios 1 to 3 ran on the branch `testbed-scenarios` (`d61493c`)
and 2 nearly so; their results are under *Ran 2026-12-02, not yet written up*, below, until they
move into `testing.md` and their findings into `research.md`. Still to do, in order: scenario 4,
the reboot, which has not run at all; scenario 2's delete through the web admin; then the
write-ups, which delete that section.

## Resuming in a fresh session

- **The VM `shepherd2-tb` exists, and other sessions use it too**: `testbed/testbed lease` first,
  and `testbed/testbed status` names the session holding it. Then `testbed/testbed reset` takes it
  back to the `fresh` snapshot in seconds. One session reset it mid-run on 2026-12-02, before the
  lease existed, so nothing of this run is left on it.
- **libvirt access**: the script re-runs itself under `sg libvirt` when the shell predates the
  owner's group membership, so nothing needs restarting.
- **The admin under test is the working tree's**: its image built on the dev box and loaded into the
  VM by install's closing step 1, and `docker-compose.yaml` given `shepherd2.test` and the
  testbed's certificate by hand, as in `testing.md` → *deploy-endpoint*: the wildcard as the file
  provider's default certificate, `--entrypoints.https.http.tls=true`, `mydomain.me` replaced. A
  check reaches an app on :443 with `--cacert`. Traefik is on the host's network by the compose
  file itself now.
- **Repos**: copies of `testbed/hello-maven` under `/srv/git`, served by `git daemon` from a systemd
  unit, so they come back after a reboot, at `git://<admin.int's gateway>/<name>`.
- **The web admin, from the dev box's browser**: an SSH tunnel to `int_shepherd`'s address on
  `admin.int`, port 8080, then `http://localhost:<port>/`, signed in as `mavi@vaadin.com` /
  `admin`. Traefik's router wants `Host: admin.shepherd2.test`, which the browser can't send
  without an `/etc/hosts` line.
- **A script fed to `ssh … 'bash -s'`** loses its remaining lines to the first `shepherd-cli` call,
  whose wrapper passed `docker exec -i` whenever stdin was not a terminal; `< /dev/null` on each
  call kept them. The working tree's wrapper now hands over stdin only for `-f -` (`testing.md` →
  *shutdown*).
- **Run a long install or build in the background with a log file**, and read the log when it ends.
- **Room**: the dev box balloons to 30 GB of RAM; ask the owner for more disk rather than trimming a
  scenario. The VM's 8 GB default holds a 4 GB build.
- **Give the VM back afterwards**: `testbed/testbed release --shutdown`, which also stops it; it
  holds 8 GB of the dev box.

## Ran 2026-12-02, not yet written up

On the 8 GB VM reset to `fresh`: `install` in 3 min 53 s, the admin's image built from the working
tree and loaded, the hand configuration above. Projects, each from `/srv/git` at `admin.int`'s
gateway: `hello` (`hello-maven`, runtime `GREETING`), `node` (plus a root `package.json`), `bp`
(plus `BUILDPACK_URL=…heroku-buildpack-java#v83` in `.env`), `karibu`
(karibu-helloworld-application with `R_vaadin_builds`' `stage` task, its `.env` deleted), `ghost`
(no repo, a canary in a runtime variable), `life` and `web` (`hello-maven`, through the CLI and the
web admin).

**What the runs changed**, in `d61493c`: Traefik on the host's network with no API and no :8080;
the admin no longer connects it to app networks, and creates a project's network before each
`docker run` when the prune took it; `shepherd-traefik-connect-networks` deleted; delete removes
`cache-<id>` from podman's store by `docker exec` into `int_jenkins`, and the image `shepherd/<id>`;
the web admin shows a home page that is no `http(s)` URL as text; the Jenkins job's script starts
`#!/bin/sh -e`, tracing only the `shepherd-build` line.

### 1. the build step — all checks passed

- **The pick**: `node` built on `heroku-buildpack-java#v84` "for pom.xml", "Java app detected", no
  Node or npm line in its log, and answered `marker=dotenv`, its `package.json` in `/app`. `bp`
  logged "Buildpack: the one the repo names", herokuish fetched `heroku-buildpack-java#v83`, and it
  answered.
- **Runtime env vars**: `hello` answered `greeting=hi-runtime`. `ghost`'s build failed at its clone,
  and `shepherd-cli restart -p ghost` then failed on "pull access denied for shepherd/ghost", its
  command line reading `-e GREETING=*** -e TESTBED_SECRET=***`; the canary was in neither the CLI's
  output nor the admin's log, only in the 0600 descriptor.
- **karibu**, cold but for the herokuish image already in podman's store: `heroku-buildpack-gradle#v51`
  "for build.gradle", 4 min 50 s, Gradle's own 1 min 34 s, a 290 MB slug; production mode on, 176
  MiB of its 512.
- **Disk, measured**: deleting `life`, a `hello-maven` app with its 34 MB cache, freed 318 MB; its
  layer is 221 MB unpacked, and containerd's content store keeps a 77 MB compressed blob of it
  besides. `docker system df -v` called the image's unique size 472 MB, which overstates. karibu:
  `cache-karibu` 1268 MB, its layer 305 MB, 627 MB unique by `docker system df -v`, not measured by
  a delete. **Every rebuild leaves the previous image dangling** until the weekly `docker system
  prune`: `life`'s first image outlived its rebuild and its delete. The herokuish image is 1.06 GB in
  podman's store.

### 2. a project's life — all but the web admin's delete

- **Through the CLI**: `create -f -` wrote `life.json` 0600 root; `/etc/shepherd` held
  `config.json` and `jenkins/` only. The README's recipe, `show` to a file, `GREETING` edited,
  `update -f -`, replaced the container with no build, and the page read `greeting=v2`. A new
  description changed nothing. A build-time `MAVEN_CUSTOM_OPTS` started build #2, and the page read
  `marker=buildenv`: the build-time variable won over the repo's `.env`. Delete took 4.7 s and left
  no container, network, image, `cache-life` (its folder gone from the store), descriptor or Jenkins
  job.
- **Found, then fixed**: Jenkins printed every `+ export BUILD_ENV_…=value` into the build log, a
  licence key's included; the web admin's project list failed whole, with Vaadin's "uses a scheme
  that is not considered safe", once one project's home page was a `git://` URL; delete left
  `shepherd/<id>` behind.
- **Through the web admin, at `d61493c`'s admin**: the form created `web`, 0600, which built and
  answered `greeting=web1`; a runtime edit restarted it with no build, `greeting=web2`; a build-time
  `VAADIN_OFFLINE_KEY` canary started build #2, whose log showed `+ shepherd-build web` and no
  canary. The canary sits in Jenkins' `jobs/web/config.xml`, which is how the job gets it.
- **Not run**: the delete through the web admin, and `docker save` of `web`'s image after build #2,
  which was still running when the VM was reset.

### 3. isolation — all checks passed

- **From `hello`'s container**: `node`'s name did not resolve, its IP timed out at 6 s; `int_shepherd`
  by name did not resolve, by IP timed out; its own IP answered.
- **Traefik**, `network_mode: host`, on no network: `hello`, `node` and the admin answered 200 on
  :443 under the testbed's certificate, and again after `docker compose up -d --force-recreate
  traefik` gave it a new container. Its log stayed empty, no `port is missing` for itself under
  `traefik.enable=false`. An app has no router on :80: 404.
- **Measured**: the host listened on :22, :80, :443 and `git daemon`'s :9418, and on loopback only
  else. :8080 refused from the dev box, from the host's loopback, and from `hello` at its gateway
  and at the host's address. From `hello` at its gateway: a server on `0.0.0.0` answered 200, one on
  `127.0.0.1` refused; sshd's banner; `node` through Traefik, `--cacert` verified.
- **Docker took every network from the third pool**: `docker0` and each project's a `/24` of
  `10.99.0.0/16`, none from the `172.17.0.0/12` and `192.168.0.0/16` pools listed before it.

### For `research.md`

`R_bridge` re-verified on Ubuntu 26.04 and Docker 29.1.3; `R_traefik`: a compose service on the
host's network survives a forced recreate, nothing listens on :8080 without the API, and
`traefik.enable=false` quiets its own `port is missing`; `R_address_pools`: the third pool used
first; `R_jenkins_image`: a freestyle shell step runs `sh -xe` unless the script starts with `#!`;
the containerd image store's accounting, under `R_run_image`.

## 4. reboot — not run

Reboot a box with apps on it: they come back by their restart policy; Traefik, now on the host's
network, routes to every app again with nothing reattached; Jenkins polls again, a commit after the
reboot building "by an SCM change"; the admin answers; the doctor passes (`safe-box-upgrade.md`),
once there is one. A build after a reboot is done (`testing.md` → *podman-build*). Needs a fresh
setup: the VM was reset by another session before this ran.

## 5. the https rehearsal, waiting on the owner

`design/testing.md`'s level 3: the same VM, with Traefik's resolver doing DNS-01 against
Cloudflare and pointed at Let's Encrypt **staging**. It needs v-herd.app's zone on Cloudflare and a
`Zone:DNS:Edit` token for it, which stays on the VM and never enters this repo. Checks: one order,
for `*.v-herd.app`; a new app answers with that certificate and triggers no order of its own; the
admin at `admin.v-herd.app` under the same certificate; all with `curl --resolve … :443:<vm>` and
staging's root, since `.app` is HSTS-preloaded and staging is untrusted. Then `uninstall`, which
deletes the certificate with `/var/opt/shepherd`, and a reinstall that orders it again.

## 6. later, as the work lands

- **The installer's TLS** (`D_wildcard_cert`): every router, the admin's included, answers on :443
  under the testbed's self-signed wildcard, checked with `--cacert`, with the installer writing
  what the testbed's runs wrote by hand; no container carries a TLS label; Traefik's log shows no
  ACME order and no `port is missing`.
- **The admin's login**: the seeded admin's random password (`D_admin_login`), and Google sign-in
  only on the real box, which alone has a certificate a browser trusts.
- **Postgres** (`postgres-support.md`), **a private repo** (`private-repo-credentials.md`),
  **build-failure mail** (`build-failure-notifications.md`), **the upgrade script and the doctor**
  (`safe-box-upgrade.md`): each note ends with its own check.

## Open, for the owner

- **A rebuild's old image waits a week** for the prune: about 300 MB for a `hello-maven` app, more
  for a Vaadin one. The admin could remove it once the new container runs.
- **Build-time values sit in plain text** in each job's `config.xml` under `jenkins_home`, Jenkins'
  own uid's.
