# Testbed scenarios still to run

The testbed (`testbed/testbed`, `design/testing.md`) has run ten scenarios in this repo by
2026-12-02, each written up in `testing.md`. This note lists the next ones in order, with what each
needs and checks. A scenario's write-up moves into `design/testing.md` once it has run, and this
note is deleted when the list is empty.

## Resuming in a fresh session

- **The VM `shepherd2-tb` exists.** `testbed/testbed reset` takes it back to the `fresh` snapshot in
  seconds.
- **libvirt access**: the script re-runs itself under `sg libvirt` when the shell predates the
  owner's group membership, so nothing needs restarting.
- **The admin under test is the working tree's**: its image built on the dev box and loaded into the
  VM by install's closing step 1, and `docker-compose.yaml` given `shepherd2.test` and the
  testbed's certificate by hand, as in `testing.md` → *deploy-endpoint*. A check reaches an app on
  :443 with `--cacert`.
- **Run a long install or build in the background with a log file**, and read the log when it ends.
- **Room**: the dev box balloons to 30 GB of RAM; ask the owner for more disk rather than trimming a
  scenario. The VM's 8 GB default holds a 4 GB build.
- **Stop the VM afterwards**: `virsh -c qemu:///system shutdown shepherd2-tb`; it holds 8 GB of the
  dev box.

## 1. the build step, what's left

*build-step*, *podman-build* and *deploy-endpoint* covered the rest; what none of them ran:

- **The buildpack pick** (`D_buildpack`): a root `package.json` beside `pom.xml` doesn't build Node;
  a repo's `.env` overriding the pick.
- **Runtime env vars** (`F_runtime_env`): one reaching the app, and a failed `docker run` reporting
  its value as `***`.
- **Measures** the disk one app takes, its image plus `cache-<id>` in podman's store, which the
  box's sizing still lacks.

## 2. a project's life through the admin

Create, save and delete through the host's `shepherd-cli` wrapper, the descriptor on stdin, then the
same through the web admin. A save that changes only a runtime setting restarts the container and
builds nothing; one that changes a build-time variable starts a build (`updateProject`). The
descriptor lands in `/var/opt/shepherd/admin/projects/<id>.json`, mode 0600, and `/etc/shepherd`
holds no project's file (`D_admin_state`); the README's recipe, `show` to a file, an edit of one
runtime variable, `update -f -`, restarts the container and builds nothing. After delete: no
container, no network, no Jenkins job, no `cache-<id>` volume in podman's store. This check fails
today: `deleteProject` removes `/var/cache/shepherd/docker/<id>` (`CacheFolder`), while the cache
is `cache-<id>` in the store inside `int_jenkins` (`D_rootless_build`), which a `docker volume rm`
from the admin wouldn't reach either.

## 3. isolation, and what an app's container reaches

Two apps. From app A's container: app B's name doesn't resolve and its IP doesn't answer (done by
hand on the 2026-11-19 trial; now on the installed box). Traefik, on the host's network, routes to
both while on neither's network, and still does after `docker compose up -d --force-recreate
traefik` (`D_network_per_project`, `R_traefik`). Then what `D_hosting_firewall` leaves open,
measured: nothing answers on :8080 anywhere; a host service on `0.0.0.0` answers through A's
gateway and one on `127.0.0.1` doesn't. A build's reach is done (`testing.md` → *podman-build*).

## 4. reboot

Reboot a box with apps on it: they come back by their restart policy; Traefik routes to every app
again; Jenkins polls again; the admin answers; the doctor passes (`safe-box-upgrade.md`). A build
after a reboot is done (`testing.md` → *podman-build*).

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
