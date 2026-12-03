# Testbed scenarios still to run

The testbed (`testbed/testbed`, `design/testing.md`) has run the scenarios `testing.md` writes up.
This note lists the next ones in order, with what each needs and checks. A scenario's write-up moves into `design/testing.md` once it has run, and this
note is deleted when the list is empty.

## Next, as the work lands

- **Postgres** (`postgres-support.md`), **build-failure mail** (`build-failure-notifications.md`): each
  note ends with its own check.

## Open, for the owner

- **Build-time values sit in plain text** in the descriptor, readable by the admin's user and
  root, and for a build's length in its env folder under the admin's private `/var/tmp`; Jenkins'
  copy in each job's `config.xml` went with Jenkins.
