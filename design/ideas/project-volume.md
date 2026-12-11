# A data volume per project, for an app whose state is files

Filed 2026-12-11, from a request.

## The request

A colleague's prototyping tool, hosted on v-herd.app (its repo is private, so it stays unnamed
here). AI agents save HTML prototypes and their versions through its MCP server, reviewers pin
comments on them, and all of it is files in one folder that the app takes from `WORKSPACE_DIR`: an
HTML file per version, JSON for the comments and the guests. No database. Its Docker image declares
the folder a `VOLUME`, and its README asks for "a persistent volume" there, backed up by copying
the folder, with one container writing.

On v-herd.app today the files survive a crash and a reboot, since `--restart always` revives the
same container. Every build and every settings change starts a new container from the image
(`restartProject` stops and removes the old one first), so each commit wipes the folder. Its README
calls the v-herd.app instance a demo for that reason. The author asks for the files to stay.

## Heroku's answer, and why it fits badly here

Heroku keeps no file for an app (`R_heroku_storage`): a dyno's disk is scratch, and files go to S3,
in the owner's AWS account or an add-on vendor's (Bucketeer, Cloudcube), reached through config
vars. That works on v-herd.app today with nothing added to Shepherd, since runtime env vars are
config vars.

For this app it means rewriting its storage layer and the serving of prototype files onto S3, plus
an AWS account and its credentials: a rewrite of a tech preview whose design is plain files, done
to suit the host.

Dokku, on the same buildpacks, mounts a host directory into an app with `storage:mount`
**[unverified]**.

## Why it is no new promise

`D_no_backup` already accepts project data on the box with no backup: "A project's database goes
with it too, once the admin runs Postgres". `postgres-support.md` keeps that database in a
`psql-<id>` volume. A data volume makes the same promise for files instead of tables: kept across
builds and restarts, lost with the box. Its lifecycle is the same code, so the two are best built
together (`Q_when`).

## The shape, as brainstormed

- **Opt-in, one per project**, a tick box in the project's settings.
- **Named by the platform, `data-<id>`**, which joins the naming contract in `AGENTS.md`. The repo
  never names a volume or a host path, as with the build cache (`D_buildpack`); no free-form mounts
  as Dokku's.
- **Mounted at one fixed path**, `/data` (`Q_mount_path`), on the app's container alone: the build
  never sees it (`D_build_sandbox`).
- **Writable across builds**: the app runs as `herokuishuser`, uid 32767, fixed in
  `prod-box/runtime/Dockerfile`, so a file one build's app wrote, the next build's app can write.
  Create `/data` in the runtime image, owned by 32767: Docker copies the image's directory and its
  ownership into an empty named volume at its first mount **[unverified]**. The app's image is
  committed on top of the runtime image, so it inherits the folder.
- **One writer at a time**: `restartProject` stops the old container before `docker run`, so an
  app holding a lock file, H2's for one, never meets a second instance of itself.
- **The lifecycle**:
  - **ticked**: the volume is created, the app restarted with `-v data-<id>:/data`.
  - **cleared**: the app restarts without it; the volume goes behind a confirmation that names the
    data loss (`Q_clear_keeps`).
  - **project deleted**: the volume goes with it, in `deleteProject`.
  - **`install-box`** keeps it; **`uninstall`** removes it: its `docker system prune -a -f` leaves
    named volumes behind.
- **Disk, not memory, is the cost**: the memory quota doesn't change, and nothing caps a volume's
  size (`Q_disk_cap`). Show each volume's size on the admin's box page instead: `docker system df
  -v` reports it, at the cost of walking every volume (`R_cache_volume`).
- **The guide's promise changes**: `docs/user/index.md`'s "Your app's disk is a fresh copy of the
  build at every deploy" becomes "only `/data` survives a rebuild, and the box is not backed up";
  `project-settings.md` gets the tick box.

## What the requesting app changes on its side

- **`WORKSPACE_DIR=/data`** in its runtime variables.
- **Fill an empty volume at startup, in the app itself.** Its Docker entrypoint does it today, but
  v-herd.app never reads the Dockerfile, and a `Procfile` line runs without a shell (`R_herokuish`),
  so `&&` doesn't work there: a committed start script, or the app's own Java.
- **Keep repo-owned files out of the volume.** Its folder mixes what comes from the repo (the
  design system, a vendored Vaadin, the workspace's config) with what the app writes (prototypes,
  comments, guests). Once copied into the volume, a commit that changes the former never reaches
  the running app: read them from the build, or copy them again at every start.
- **No backup**: an "export workspace" in the app is the owner's backup.

## Open questions

- **`Q_when`**: with Postgres, sharing its volume lifecycle, or before it? Postgres is needed
  before v-herd.eu's projects move, so it comes anyway; the volume then costs little on top.
- **`Q_mount_path`**: `/data`, or a folder under `/app`? Under `/app`, `/start` chowns it at every
  start (`R_herokuish`), so no runtime-image change, but it shadows a repo folder of the same name
  and walks every file at every start.
- **`Q_disk_cap`**: visible only, or a hard cap? Docker's `local` driver takes no size for a plain
  volume on ext4 **[unverified]**; a cap would need a loop-mounted file per volume or an XFS
  project quota.
- **`Q_clear_keeps`**: does clearing the tick delete the volume at once, or keep it until the
  project is deleted, so that a tick cleared by mistake loses nothing?
- **`Q_owner_access`**: can an owner download or empty their volume from the admin, a tar of it,
  as `Q_psql_dump` asks of the database?

## Testbed checks, when it lands

An app that writes a file under `/data`: the file survives a rebuild, a runtime-variable change and
a reboot of the VM; another app's container doesn't see it; clearing the tick and deleting the
project leave no `data-` volume; `uninstall` leaves none either.
