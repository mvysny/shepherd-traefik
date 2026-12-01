# Cloud Native Buildpacks in place of herokuish

Opened 2026-12-01, when herokuish became v-herd-next's one builder and CNB was left for later, not
refused (`D_buildpack`). **For later.** Nothing here is decided.

## What CNB would buy

- **Smaller app images.** CNB exports onto a separate run image, where herokuish commits the build
  container onto its 1.1 GB build base (`R_herokuish`).
- **One JDK on disk, maybe.** herokuish puts a 211 MB JDK into every app's image, about 10 GB across
  46 apps (`R_herokuish`); under CNB the JDK is a layer, which apps on the same JDK build might share
  **[unverified]**.
- **Where Heroku went**: its own platform builds with CNB on `heroku/builder:24`. herokuish rides
  Heroku's classic buildpacks, so its future is theirs.

## What stands in the way

- **The 3 GB cap.** `pack build` runs the build in a container of its own and, as far as anyone
  checked, takes no memory or CPU limit for it **[unverified]** (`R_pack`). The way around is to skip
  `pack` and run the builder image's `/cnb/lifecycle/creator` under our own `docker run --memory`,
  as CNB platforms do. But `creator` exports to a registry, or with `-daemon` to Docker through its
  socket **[unverified]**, and the socket in the build container is the privilege `D_buildpack` took
  away. A registry on the box is a component more.
- **`pack` is a binary from GitHub**, outside Ubuntu's archive. The `creator` route needs none.
- **The repo files are herokuish's.** Build settings live in the repo's `.env`, and a repo may name
  its buildpack there or in `.buildpacks` (`D_buildpack`); CNB reads `project.toml` and its own
  variables. A move touches every repo, or translates: `pack build` takes `--env-file` and `-b`
  (`R_pack`), so the build step could pass the `.env` as build env and its `BUILDPACK_URL`, or its
  own pick from `pom.xml` or `build.gradle`, as `-b` **[inferred]**. That
  works only if Heroku's CNB buildpacks read `GRADLE_TASK`, `MAVEN_CUSTOM_GOALS` and
  `MAVEN_CUSTOM_OPTS` as the classic ones do, which nobody has checked.
- **The cache's name.** `pack` names its cache volume itself unless `--cache` says otherwise
  (`R_pack`), so the build step passes `cache-<id>`; `creator` takes a cache directory, our volume
  mounted. Heroku's CNB Maven buildpack keeps the repository in a cached layer, Paketo's doesn't
  (`R_pack`), so it is Heroku's builder or no warm Maven build.

## Open

- `Q_cnb_cap`: can a CNB build be capped without the Docker socket in the build container?
- `Q_cnb_env`: do Heroku's CNB JVM buildpacks read the settings herokuish repos carry in `.env`?
- `Q_cnb_size`: measured, not inferred: one app's image under each builder, and whether two apps on
  the same JDK share its layer on disk.
- `Q_cnb_when`: what would trigger the move: herokuish unmaintained, Heroku retiring its classic
  buildpacks, or the disk?

## Where this graduates to

Adopted: `D_buildpack` rewritten for CNB, the build step's comment header, `README.md`'s migration
guide, and what the testbed shows into `R_pack`. Rejected: `D_buildpack` already carries the why-not;
add the reason that decided it.
