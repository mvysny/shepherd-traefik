# The admin's state in `/var/opt/shepherd/admin`, `/etc/shepherd` for configuration alone

Opened 2026-12-01 from `v-herd-next.md`'s `Q_descriptor`, which carried shepherd2-dokku's warning
that a descriptor plus a converger drifts. There, Dokku was meant to hold each app's data, which
made the JSON a second copy (the owner, 2026-12-01). Here the descriptor is the only store and
Jenkins and Docker are derived from it, so the warning doesn't carry over. What was left is whether
`/etc` is the place for it. Not built.

## What is wrong today

`/etc/shepherd/java/` mixes two kinds of file:

- **Configuration**: `config.json`, written by `install`, edited by the operator, read by the admin.
- **State**: `projects/<id>.json`, `webadmin-users.json`, and `admin-password` once `D_admin_login`
  is built. The admin writes them as users work; nobody is meant to edit them by hand.

A file in `/etc` invites the operator to edit it and expect the edit to take, and nothing makes it
take. A project's settings live three times: in its descriptor, in its Jenkins job's XML (the build
env vars and limits, the repo and branch: `SimpleJenkinsClient.getJobXml`), and in its container
(the runtime env vars, limits and labels). A descriptor edited by hand:

- reaches the container at the next build, unvalidated: `shepherd-build` ends in
  `shepherd-cli restart`, which reads the descriptor afresh and never calls `validate()`;
- never reaches the Jenkins job;
- is invisible to `shepherd-cli update -f` on the same file: `updateProject` picks a rebuild or a
  restart by diffing the new descriptor against the stored one, and they are the same file.

`README.md` → *Updating a project* (copy the file to `/root`, edit it, `update -f /root/file.json`)
is v1's, when the CLI ran on the host. It now runs inside `int_shepherd`, where `/root` isn't
mounted.

## The shape, agreed 2026-12-01

- **`/etc/shepherd` holds configuration alone**: `config.json`, flattened to
  `/etc/shepherd/config.json` now that nothing sits beside it. The installer writes it, the operator
  edits it, the admin only reads it: `docker-compose.yaml` mounts it `:ro`, so the admin can't write
  there even by mistake.
- **The admin's state lives in `/var/opt/shepherd/admin`** (the owner, 2026-12-01): `projects/`,
  the user registry and `admin-password`, mounted read-write into `int_shepherd` at the same path,
  so a path the admin logs is one the operator can open. `/var/opt/<package>` is where the FHS puts
  the variable data of a package installed under `/opt` **[unverified]**, and `/var/opt/shepherd`
  already holds Jenkins' home and Traefik's certificates. GitLab's Omnibus package has the same
  shape: `/opt/gitlab`, `/etc/gitlab`, `/var/opt/gitlab` **[unverified]**.
- **Still one JSON file per project, not a database.** About fifty records of a dozen fields, read
  far more often than written: transactions buy nothing. Two JVMs use the store, the web admin and
  every `shepherd-cli` that `docker exec` starts, the build step's `restart` among them. H2's
  embedded file mode admits one process **[unverified]**; SQLite admits both, but brings a native
  JDBC driver, schema migrations, and `sqlite3` for every read by hand. Files stay readable with
  `cat` and `jq` on the emergency path, when the JVM is what's broken (`D_single_operator`). The
  location, `/var` rather than `/etc`, is what says "not yours to edit", not the format. What would
  turn it into SQLite: keeping history (who changed what), or build records.
- **Writes are atomic**: a temp file in the same directory, then a rename. `JsonUtils.saveToFile`
  truncates and writes in place today, and since the project list and `validate()`'s quota both load
  every descriptor, one torn file breaks them for every user.
- **The operator's hand edit goes through the admin**, with `shepherd-cli update -f -` reading the
  descriptor from stdin, so the procedure runs from the host's shell:

  ```bash
  docker exec int_shepherd shepherd-cli show -p <id> > <id>.json
  $EDITOR <id>.json
  docker exec -i int_shepherd shepherd-cli update -f - < <id>.json
  ```

  Validated, and diffed against the stored descriptor as `update` does today. Editing the stored
  file in place stays unsupported.
- **`uninstall` removes everything, `/etc/shepherd` and all of `/var/opt/shepherd` included, and
  `install` starts from no state** (the owner, 2026-12-01). The one deliberate survivor goes, and
  with it the exception in `AGENTS.md`'s symmetry invariant. Running `install` again on a live box
  still converges it and keeps the secrets it finds (`v-herd-next.md`): that is a box never
  uninstalled. An uninstall that keeps the projects is `uninstall-keeps-projects.md`.

## Not decided here

- **Lost updates.** The web admin and a CLI `update` can both read, change and write one
  descriptor at once, and two creates can both pass the quota. The atomic rename prevents a torn
  file, not that. Only the operator uses the CLI; accepted unless it bites.
- **The registry's file name**: `webadmin-users.json` as today, or `users.json` now that it sits in
  the admin's own folder.

## What changes when it's built

- `installer/install` (its `mkdir`s, the `config.json` heredoc, the printed steps 3 and 6),
  `installer/uninstall` (`WHAT SURVIVES` and its `rm`s), `installer/docker-compose.yaml` (the
  admin's two mounts).
- `LocalFS.kt`: `ConfigFolder` derives every path from one root, `/etc/shepherd`; it becomes the
  config file plus a state root. `Services.kt`'s registry path; the paths in the KDoc of
  `ShepherdClient.kt`, `LocalFS.kt` and `UserRegistry.kt`; `JsonUtils.saveToFile`; the CLI's `-f -`.
- On graduation: `AGENTS.md`'s symmetry invariant; `architecture.md`'s inventory and the
  registration flow; the paths in `D_docker_traefik`, `D_java_admin`, `D_admin_login` and
  `D_no_backup`; why the state is not in `/etc` and not in a database, into `D_java_admin` or an
  entry of its own; `README.md` → *Configuration* and *Updating a project*; `testing.md`'s check
  from inside the box.

## Testbed check, when it lands

`install` on a reset VM: `config.json` in `/etc/shepherd`, nothing else there; a project created
through the admin lands in `/var/opt/shepherd/admin/projects/`; a write to `/etc/shepherd` from
inside `int_shepherd` fails. The hand-edit procedure above, changing one runtime variable, restarts
the container and builds nothing. `uninstall` leaves neither `/etc/shepherd` nor `/var/opt/shepherd`.
