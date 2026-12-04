# Testbed scenarios still to run

The testbed (`testbed/testbed`, `design/testing.md`) has run the scenarios `testing.md` writes up.
This note lists the next ones in order, with what each needs and checks. A scenario's write-up moves into `design/testing.md` once it has run, and this
note is deleted when the list is empty.

## Next, as the work lands

- **Postgres** (`postgres-support.md`): its note ends with its own check.

## On v-herd.app

Level 4 (`testing.md` → *The levels*): what *go-live* left unproven on the real box. Most of it
happens by itself as the owner's nine apps move over from 5678912.xyz. Each, once seen, becomes a
dated bullet under `testing.md` → *go-live* and leaves this list.

- **A warm rebuild** from the project's `cache-<id>`, beside `vaadin-boot-example-gradle`'s cold
  1:42.
- **A build-time value**: the Vaadin key reaching a build as `VAADIN_OFFLINE_KEY`.
- **A runtime env var** reaching the app.
- **A private repo** cloned with its deploy key, from GitHub and from gitlab.vaadin.com
  (`D_private_repos`).
- **A custom domain on https**, its certificate from Let's Encrypt production over HTTP-01
  (`D_custom_https`).
- **A failed build's mail** from the box, and the fixed build's.
- **A colleague's** Google sign-in and first project, seeing only their own.
- **The first weekly run** of `shepherd-clearcache`, then `shepherd-upgrade`, with apps on the box:
  `shepherd-doctor` all well after it (`docs/operate/maintenance.md`).
- **A reboot with apps on it**, after `shepherd-cli shutdown`, as *reboot* ran it on the testbed.
- **The wildcard's renewal**, due about 2027-02-02, which the doctor's expiry check shows.
- **Two deliberate checks**: a port scan of the box from outside, which finds only :22, :80 and
  :443 open; and from an app's container, what `169.254.169.254` serves, to settle
  `D_hosting_firewall`'s **[unverified]** user-data (`D_hosting_firewall`).

## Open, for the owner

- **Build-time values sit in plain text** in the descriptor, readable by the admin's user and
  root, and for a build's length in its env folder under the admin's private `/var/tmp`; Jenkins'
  copy in each job's `config.xml` went with Jenkins.
