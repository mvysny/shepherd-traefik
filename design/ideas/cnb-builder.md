# Cloud Native Buildpacks in place of herokuish

Opened 2026-12-01, when herokuish became Shepherd's one builder and CNB was left for later, not
refused (`D_buildpack`). Reopened the same day: taking the build tools out of the app images
means a run image either way, and the slug route looked like half of CNB rebuilt by hand. Both
were spiked on the testbed (`design/testing.md` → *builder-spikes*), and the owner chose the slug
(`D_buildpack`). **For later**: what CNB would buy, and what still stands in its way.

## What CNB buys, measured

- **One JDK on disk.** Two apps on the same JDK share its 222 MB layer (`R_cnb_lifecycle`), where
  herokuish puts it in every app's `/app`, about 10 GB across 46 apps (`R_herokuish`). An app's own
  layer: 85 MB for vaadin-boot-example-maven, against its 292 MB `/app` (`R_run_image`). v2's
  `Dockerfile` images, about 780 MB each, shared `eclipse-temurin`'s layers the same way.
- **A run image without build tools**, with the app as the container's only process.
- **Where Heroku went**: its own platform builds with CNB on `heroku/builder:24`. herokuish rides
  Heroku's classic buildpacks, so its future is theirs.
- **Rebase**: an OS patch to the run image without a rebuild, which the spike did not try.

## What stood in the way, and what the spike found

- **The 3 GB cap: solved.** The lifecycle's phases run as five `docker run`s from the pinned
  builder, no `pack`; the builder phase alone runs the build, and it is capped and has no socket.
  The analyzer and the exporter, the lifecycle's own code, get the socket (`R_cnb_lifecycle`). That
  is `cnb-builder/nx-build-cnb`, about twice the slug route's glue.
- **Jenkins' missing socket: gone with Jenkins.** The admin starts each build through its own
  socket (`D_build_sandbox`), so the five `docker run`s would be the admin's, the analyzer and the
  exporter given the socket as the spike had them; the builder phase, the one that runs the repo's
  code, still gets none.
- **`pack` from outside Ubuntu's archive: gone** with it.
- **The cache's name: ours.** `cache-<id>` holds both the build cache and the launch cache, which
  the exporter needs on Docker 29 (`R_cnb_lifecycle`).
- **The repo files: Maven carries over, Gradle wants a `stage` task.** Heroku's CNB JVM buildpacks
  read a short list of variables by name and nothing else (`R_cnb_lifecycle`). Maven's `.env`
  settings carry over. `GRADLE_TASK` is one task, so a Vaadin Gradle app keys `productionMode` on
  a grouped `stage` task in its build file instead; that builds for production under herokuish
  too, with no `.env` (`R_vaadin_builds`), so a repo written so is ready for either builder.
- **Build-time secrets: no route yet.** The admin's build-time variables exist for the Vaadin
  licence key (`D_buildpack`), and no variable outside a buildpack's list reaches Maven or Gradle.
  For Maven, `MAVEN_CUSTOM_OPTS` could carry `-Dvaadin.proKey` **[unverified]**; for both, a file
  at the build user's `~/.vaadin/proKey`, mounted into the builder phase only **[unverified that
  the licence checker reads it there]**.
- **Per-build overhead: about 25 s**, most of it the exporter writing the image into Docker
  (`R_cnb_lifecycle`). A warm hello-maven takes 32 s against herokuish's 17 s; for a Vaadin app
  the build dominates either way.
- **Two Docker 29 snags found in an afternoon**, both worked around: the exporter's read-back
  without a launch cache, and the analyzer's 16 s mirror lookup. More surface for an upgrade to
  break.

## Open

- `Q_cnb_secret`: how does the licence key reach a CNB build: the mounted `~/.vaadin/proKey`, tried
  on a project with a Pro component?
- `Q_cnb_when`: what would trigger the move: herokuish unmaintained, Heroku retiring its classic
  buildpacks, or the disk?

## Where this graduates to

Adopted: `D_buildpack` rewritten for CNB, the build step's comment header,
`docs/user/prepare-your-repo.md` and `rehearse-locally.md`, `R_cnb_lifecycle` as it stands. Rejected: `D_buildpack`'s why-not-CNB paragraph rewritten
with what the spike found, the cap no longer among the reasons.
