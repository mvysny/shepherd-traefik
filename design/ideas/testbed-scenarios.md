# Testbed scenarios still to run

The testbed (`testbed/testbed`, `design/testing.md`) has run fifteen scenarios in this repo by
2026-12-02, each written up in `testing.md`. This note lists the next ones in order, with what each
needs and checks. A scenario's write-up moves into `design/testing.md` once it has run, and this
note is deleted when the list is empty.

## 1. the https rehearsal, waiting on the owner

`design/testing.md`'s level 3: the same VM, with Traefik's resolver doing DNS-01 against
Cloudflare and pointed at Let's Encrypt **staging**. It needs v-herd.app's zone on Cloudflare and a
`Zone:DNS:Edit` token for it, which stays on the VM and never enters this repo. Checks: one order,
for `*.v-herd.app`; a new app answers with that certificate and triggers no order of its own; the
admin at `admin.v-herd.app` under the same certificate; all with `curl --resolve … :443:<vm>` and
staging's root, since `.app` is HSTS-preloaded and staging is untrusted. Then `uninstall`, which
deletes the certificate with `/var/opt/shepherd`, and a reinstall that orders it again.

## 2. later, as the work lands

- **The installer's TLS** (`D_wildcard_cert`): every router, the admin's included, answers on :443
  under the testbed's self-signed wildcard, checked with `--cacert`, with the installer writing
  what the testbed's runs write by hand (`testing.md` → *The testbed*); no container carries a TLS
  label; Traefik's log shows no ACME order and no `port is missing`.
- **The admin's login**: the seeded admin's random password (`D_admin_login`), and Google sign-in
  only on the real box, which alone has a certificate a browser trusts.
- **Postgres** (`postgres-support.md`), **a private repo** (`private-repo-credentials.md`),
  **build-failure mail** (`build-failure-notifications.md`), **the upgrade script and the doctor**
  (`safe-box-upgrade.md`), the doctor also after a reboot (`testing.md` → *reboot*): each note ends
  with its own check.

## Open, for the owner

- **A rebuild's old image waits a week** for the prune: about 300 MB for a `hello-maven` app, more
  for a Vaadin one. The admin could remove it once the new container runs.
- **Build-time values sit in plain text** in each job's `config.xml`, which Jenkins writes 0644
  under the 0755 `jenkins_home` `install` makes, so every local user on the box reads them
  (`testing.md` → *project-life*). `jenkins_home` at 0700 would hold them to Jenkins' uid and root.
- **A deleted project's Jenkins workspace stays**: `workspace/<id>`, its last checkout with the
  repo's `.env`, against `architecture.md`'s delete flow, under which a project registered later
  starts with nothing of this one's. The admin could wipe it (`doWipeOutWorkspace`) before deleting
  the job.
- **The project list's stats go stale after a delete**, still counting the deleted project until a
  reload: `ProjectListRoute` reloads its grid at every navigation, its stats only when it is built.
