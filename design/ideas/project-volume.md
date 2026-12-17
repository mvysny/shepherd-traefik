# A data volume per project, for an app whose state is files

Filed 2026-12-11, from a request. Decided 2026-12-17: v1 is built now, ahead of Postgres; the cap
and the owner's download wait for v2.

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
builds and restarts, lost with the box. It comes first, and Postgres reuses its lifecycle.

## v1, as decided

- **Opt-in, one per project**, a tick box in the Runtime part of the project's settings: a field of
  `ProjectRuntime`, false when a descriptor lacks it, so every descriptor on the box reads as
  unticked.
- **Named by the platform, `data-<id>`**, which joins the naming contract in `AGENTS.md`. The repo
  never names a volume or a host path, as with the build cache (`D_buildpack`); no free-form mounts
  as Dokku's.
- **Mounted at one fixed path, `/data`**, on the app's container alone: the build never sees it
  (`D_build_sandbox`). The app takes its data folder from its configuration, as this one does from
  `WORKSPACE_DIR`, and the guide says so.
- **The platform chowns the volume.** Docker 29.1.3 on the dev box, 2026-12-17, a volume mounted
  at `/data`:

  | the image's `/data` | the volume | its root after the mount |
  |---|---|---|
  | none | new | root, 0755: the app, uid 32767, can't write |
  | owned by 32767 | new | 32767 |
  | owned by root | holds a file, owned by 32767 | 32767: kept |
  | owned by root | empty, chowned to 32767 | root: taken from the image |

  So Docker copies the image folder's owner into a volume only while it is empty, at every mount.
  A `/data` in the runtime image fails the first restart of every project built before it: a tick
  only restarts the app, on its old image. Instead `restartProject`, after its kill, creates a
  missing volume and chowns its root to 32767 with a one-off root container on `shepherd-runtime`,
  which works on any image. `/data` stays out of the runtime image for good.
- **One writer at a time**: `restartProject` stops the old container before `docker run`, so an
  app holding a lock file, H2's for one, never meets a second instance of itself.
- **The lifecycle, all in the admin**:
  - **ticked**: `restartProject` creates and chowns the volume when it is missing, then runs the
    app with `-v data-<id>:/data`. The run command changes, so `updateProjectConfig` restarts the
    app.
  - **cleared**: `restartProject` removes `data-<id>` after its kill, when no container uses it.
    A cleared tick on an app that isn't running queues a build instead, which ends in
    `restartProject`; if that build fails, the volume waits for the next successful build or
    restart. The tick's helper text says that clearing it deletes `/data`; Save is the
    confirmation, with no dialog.
  - **project deleted**: `deleteProject` removes it after its kill, at once: a project registered
    later under the same id would otherwise mount the old one's files, as `cache-<id>`'s comment
    says of the cache.
  - **not the weekly cron**: `shepherd-clearcache` sees volumes, not ticks, and "no container uses
    it" also holds for a ticked project during each restart and after a failed `docker run`. It
    removes `^cache-` volumes alone, and its `docker system prune -f` leaves volumes, so a `data-`
    volume survives it.
  - **`install-box`** keeps it; **`uninstall`**'s `docker volume prune --all --force` removes it
    already.
- **`shepherd-cli update -f`**: a descriptor file saved before the field existed reads as
  unticked, and the restart that follows deletes the data. A line in `shepherd-cli`'s usage says
  so; only the admin runs it.
- **Disk, not memory, is the cost**: the memory quota doesn't change, and nothing caps a volume's
  size. The risk isn't new: a container's writable layer has no cap either; the volume only makes a
  full disk survive a rebuild. The box page's disk meter is v1's alarm.
- **The guide's promise changes**: `docs/user/index.md`'s "Your app's disk is a fresh copy of the
  build at every deploy" becomes "only `/data` survives a rebuild, and the box is not backed up";
  `project-settings.md` gets the tick box, and how an app points its folder there.

## v2

- **`Q_disk_cap`**: a hard cap per volume, since one app can fill the box's disk. Docker's `local`
  driver takes no size for a plain volume on ext4 **[unverified]**; a cap would need a
  loop-mounted file per volume or an ext4 or XFS project quota on the volumes' filesystem. With
  it, each volume's size on the admin's box page: `docker system df -v` reports it, at the cost of
  walking every volume (`R_cache_volume`).
- **`Q_owner_access`**: an owner downloads or empties their volume from the admin, a tar of it, as
  `Q_psql_dump` asks of the database.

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

## Testbed checks, when it lands

An app that writes a file under `/data`: the file survives a rebuild, a runtime-variable change and
a reboot of the VM; another app's container doesn't see it. Ticking the box on a project built
before the change lets its app write without a rebuild. Clearing the tick leaves no `data-` volume
after the restart, nor does deleting the project. `shepherd-clearcache` leaves a ticked project's
volume, and `uninstall` leaves none.
