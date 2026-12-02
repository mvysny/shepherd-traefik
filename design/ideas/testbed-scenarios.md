# Testbed scenarios still to run

The testbed (`testbed/testbed`, `design/testing.md`) has run the scenarios `testing.md` writes up.
This note lists the next ones in order, with what each needs and checks. A scenario's write-up moves into `design/testing.md` once it has run, and this
note is deleted when the list is empty.

## 1. the https rehearsal, waiting on the owner's token

`design/testing.md`'s level 3: the same VM, with Traefik's resolver doing DNS-01 against
Cloudflare and pointed at Let's Encrypt **staging**. v-herd.app's zone is on Cloudflare since
2026-12-02; what it waits on is the token, Zone:Read and DNS:Edit on that zone, in
`~/.config/shepherd/cloudflare-token` on the dev box, which `TESTBED_DOMAIN=v-herd.app testbed/testbed
install` carries to the VM as `install-box` does to a box (`D_wildcard_cert`). Staging takes a
`caserver` flag on `default_shepherd`, by hand in the box's compose file, which the next install
replaces. Checks: one order,
for `*.v-herd.app`; a new app answers with that certificate and triggers no order of its own; the
admin at `admin.v-herd.app` under the same certificate; all with `curl --resolve … :443:<vm>` and
staging's root, since `.app` is HSTS-preloaded and staging is untrusted. Then `uninstall`, which
deletes the certificate with `/var/opt/shepherd`, and a reinstall that orders it again.

## 2. later, as the work lands

- **The admin's login**: the seeded admin's random password (`D_admin_login`), and Google sign-in
  only on the real box, which alone has a certificate a browser trusts.
- **The fixes since the last run, at the next**: `jenkins_home` 0700 with `nobody` unable to read
  a job's `config.xml`; the web admin's delete leaving no `workspace/<id>`; the stats above the
  list counting one project fewer after it; a rebuild leaving one `shepherd/<id>` image, its
  running one, and a delete none, with `docker system df` showing the space back.
- **Postgres** (`postgres-support.md`), **a private repo** (`private-repo-credentials.md`),
  **build-failure mail** (`build-failure-notifications.md`), **the upgrade script and the doctor**
  (`safe-box-upgrade.md`), the doctor also after a reboot (`testing.md` → *reboot*): each note ends
  with its own check.

## Open, for the owner

- **Build-time values sit in plain text** in each job's `config.xml`, readable by Jenkins' uid and
  root now that `install` makes `jenkins_home` 0700 (`testing.md` → *project-life*).
