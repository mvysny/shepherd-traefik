# Postgres for projects, as a container the admin starts

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/postgres-support.md`, written for the
`dokku-postgres` plugin. Shepherd has no plugin to lean on: **Postgres is ours to run**, a
container on the project's own network that the admin starts (`D_docker_traefik`).

**Deferred until after v-herd.app is live** (the owner, 2026-11-18), which it is since 2026-12-04;
**needed before v-herd.eu's projects move**, the one thing they need that is still unwritten. Five of v-herd.eu's projects
use Postgres; the owner's own `jdbi-orm-vaadin-crud-demo` moves to embedded H2 instead. **No data
is ever migrated**: the old boxes' Postgres data dies with them.

## What v2 already has

- **The model**: `additionalServices: [{"type": "Postgres"}]` in the descriptor. The web admin's
  tick-box, hidden while no service was supported, is gone.
- **A reserved name, `shepherd_<id>_psql`** (`TraefikDockerRuntimeContainerSystem`), killed when the
  project is deleted and when the descriptor drops Postgres. Nothing ever starts it:
  `Projects.validate()` and the container system's `createProject` refuse any additional service.
- **`restartProject` leaves the database alone**, by design: an app restart or rebuild never
  restarts its Postgres.
- **The isolation it needs**: a network per project, joined by the app alone, Traefik routing from
  the host's network (`D_network_per_project`); on the
  testbed no app reached another's (`testing.md` → *isolation*). A database on that network inherits it.
- **The road for the app's connection settings**: the runtime env vars, which the admin passes to
  `docker run` as `-e` (`testing.md` → *admin-on-host*).

## The shape, as brainstormed

- **The container**: `shepherd_<id>_psql` from the official `postgres` image at one major version
  pinned box-wide, `--restart always`, a memory limit, on `<id>.shepherd` only. Started before the
  app; the app's restart policy covers the seconds before Postgres accepts connections.
- **Its data in a volume**, `psql-<id>`, so that a container recreate keeps it; `project-volume.md`
  wants the same lifecycle for a volume of files, and the two are best built together. Since the 18 image,
  the data lives under `/var/lib/postgresql/<major>/docker` and the volume belongs at
  `/var/lib/postgresql` **[unverified]**.
- **Keep Traefik off it**: Traefik's Docker provider exposes every container by default, so without
  `traefik.enable=false` it makes a router for the database too **[docs; unverified on this
  Traefik]**. Or turn `exposedByDefault` off box-wide, which every container then opts into.
- **The lifecycle**:
  - **ticked**: create the volume, start the container, restart the app with the connection
    settings.
  - **cleared**: stop and remove the container; the volume goes behind a confirmation that names
    the data loss.
  - **project deleted**: container and volume both go. `deleteProject` kills the container today
    but has no volume to remove.
- **The quota counts it**: the database's memory joins the project's runtime figure in
  `memoryQuotaMb` (`D_quota`), and the box's sizing grows by one container per database project.
- **`uninstall` removes the volumes**: its `docker system prune -a -f` leaves named volumes behind.
- **Backups are out of scope**: the box hosts demos, as the old boxes did.

## The app side: `Q_psql_url`

v1 handed every app a fixed `jdbc:postgresql://postgres-service:5432/postgres`, the user `postgres`
and one hard-coded password, the same on every project (`EditProjectRoute`'s form text, and the
README's *PostgreSQL database* until 2026-12-03). Two
ways forward:

1. **v1-compatible**: give the container the network alias `postgres-service`. Each project has its
   own network, so the alias is unique where it resolves, and every existing app's configuration
   works unchanged. Keep v1's user and database names; the password can be v1's too, since only the
   app and Traefik share the network, or generated, which costs the app one variable.
2. **Generated and injected**: a password generated at creation and kept in the descriptor, which
   already holds licence keys, handed to the app as `JDBC_DATABASE_URL`, `JDBC_DATABASE_USERNAME` and
   `JDBC_DATABASE_PASSWORD`, plus Heroku's `DATABASE_URL`. The app's database configuration changes
   once.

Avoid the container's own name in a URL: `java.net.URI` treats a host with an underscore as no host
at all, and some libraries parse JDBC URLs through it **[unverified for PgJDBC]**.

The Java buildpack is known to derive the three `JDBC_*` variables from `DATABASE_URL` at startup,
through a `.profile.d` script. herokuish sources `.profile.d/*.sh` at startup (`R_herokuish`);
whether the Java buildpack v84 still writes that script is **[unverified]**. Under 2 it doesn't
matter, since we set all four ourselves.

## Open questions

- **`Q_psql_url`**: above. Option 1 moves the most apps with the least work.
- **`Q_psql_memory`**: a fixed default, 128 MB or 256 MB, or a field in the form.
- **`Q_psql_dump`**: can an owner get a dump of their own database from the admin, or does that stay
  a request to the owner of the box?
- **`Q_psql_upgrade`**: a pinned major means a major upgrade is a dump and restore per database.
  Pin, and leave each database on the major it was created with?

## Testbed checks, when it lands

A small Postgres app of the owner's on the testbed: the container on the project's network
only; from another app's container, its name doesn't resolve; the app connects; a rebuild leaves
the database running and its data in place; clearing the tick and deleting the project leave no
container and no volume.
