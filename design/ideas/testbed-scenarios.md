# Testbed scenarios still to run

The testbed (`testbed/testbed`, `design/testing.md`) has run the scenarios `testing.md` writes up.
This note lists the next ones in order, with what each needs and checks. A scenario's write-up moves into `design/testing.md` once it has run, and this
note is deleted when the list is empty.

## Next, as the work lands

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
