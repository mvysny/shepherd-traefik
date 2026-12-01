# v-herd-next — the next Shepherd: v2 with buildpack builds, on v-herd.app

Opened 2026-11-19 in the owner's v-herd repo, moved here on 2026-12-01 together with
`herokuish-builds.md`, its older twin from 2026-09-11. **What is decided has graduated**: the
platform's shape and how Jenkins stays current (`D_docker_traefik`), buildpack builds under
herokuish alone, 3 GB each, with their settings in the repo's `.env` (`D_buildpack`; CNB is
`cnb-builder.md`), the admin and its fixed deployment (`D_java_admin` and the entries after it).
This note keeps the design still to be built, the trial, and what is open. The box is a new
Hetzner VM for v-herd.app: x86-64, 16 vCPU, 30 GB RAM, Ubuntu 26.04.1, the testbed's release and architecture (read 2026-12-01). v2's box is deleted
once its projects have moved; nothing migrates from its install.

## The design still to build

- **Jenkins**, hidden (no Traefik router any more), polls each repo and runs the build step on a
  change; one executor is the box's one-build-at-a-time, its console log and history (with the git
  SHA) are the build log, its credentials are the private-repo story. Set up by the installer,
  not by a first-run wizard in a browser.
- **Jenkins' image, built on the box** like the admin's (`D_docker_traefik`, `R_jenkins_image`):
  `installer/jenkins/Dockerfile` on upstream's `jenkins/jenkins:lts-jdk21`, its plugins installed
  by the image's own `jenkins-plugin-cli` from `installer/jenkins/plugins.txt`, configured as code
  (JCasC), no setup wizard. `plugins.txt` names plugins without versions, so every rebuild takes the
  newest of each, with their dependencies; the weekly upgrade rebuilds it (`safe-box-upgrade.md`).
  **The plugin set** is what `SimpleJenkinsClient.getJobXml` names, plus JCasC, one line each with a
  comment saying who needs it: `git` (the job's SCM and its poll), `timestamper` and `build-timeout`
  (the job's wrappers), `mailer` (the job's publisher, until `build-failure-notifications.md`
  decides), `configuration-as-code`. Everything else the wizard suggests (Pipeline, Folders, LDAP,
  Matrix Auth and the rest) is never installed; Jenkins' own user database and the CSRF crumb the
  admin uses are core.
- **The build step** (prototype: `v-herd-next/nx-build`, *The trial*): the checkout and the
  project's build-time config vars go into a `gliderlabs/herokuish` container as one tar stream;
  the cache is the volume `cache-<id>`, named on our command line; memory and CPU are capped on
  the container; the buildpack is the repo's own, or picked from its `pom.xml` or `build.gradle`
  (`D_buildpack`); the result is `docker commit`ed as `shepherd/<id>` with `/start web` as its
  command. It replaces `installer/shepherd-build`'s `docker build`.
- **The admin** as in v2: the descriptor in `/etc/shepherd/java/projects/<id>.json`, the container
  on its own `<id>.shepherd` network, Traefik labels; it starts the app with `PORT=8080`. **Check
  before believing it**: that the admin passes no command of its own to `docker run`, so the
  image's `/start web` runs, and that `PORT` is all the port contract needs.
- **The admin's redeploy**, a script in this repo run on the dev box (`D_java_admin`): it builds
  `shepherd-web` and `shepherd-cli` with `-Pvaadin.productionMode`, stamped with `git describe` for
  the admin's footer, copies them to the box, and there runs `docker compose build --pull shepherd
  && docker compose up -d shepherd`, which recreates `int_shepherd` alone; compose's `build:`
  replaces `image: mvysny/shepherd-java:latest`. With no new build it rebuilds from what is already
  on the box, so a JDK-only refresh is the same command, and the weekly upgrade runs it. The
  `Dockerfile` keeps only its runtime stage, on a JRE base. Open: the image's local name, and
  Jenkins' with it, neither under `shepherd/`, where a project called `jenkins` would collide with
  the naming contract; and whether `install` expects the build on the box or ends by calling the
  redeploy.
- **Traefik** routes `https://<id>.v-herd.app` from the host's network, joining no app's
  (`D_network_per_project`), with no API (`D_hosting_firewall`), and issues the wildcard itself over
  Cloudflare DNS-01 (`D_wildcard_cert`).
- **The installer** writes the fixed values into `config.json`, prompts for nothing, and has an
  http mode for the testbed. **Running it again is the recovery** (the owner, 2026-12-01), so it
  converges a live box: it keeps the secrets it finds, restarts Docker only when `daemon.json`
  changed, and ends with `docker compose up -d` and the doctor (`safe-box-upgrade.md`). v2's
  overwrites `config.json`, restarts Docker every time and runs `apt dist-upgrade` with prompts.

## The first cut

What the owner's nine apps on v2's 5678912.xyz need, and so what v-herd-next must do before its first
install on the v-herd.app box (the migration strategy of 2026-12-01, in the owner's v-herd repo). They
use buildpack builds and `https://<id>.<domain>`, nothing else:

- **the installer, with no hand steps**: Jenkins' image built from `plugins.txt`, configured as code
  and hidden, the fixed values written into `config.json`, an http mode for the testbed;
- **the admin built on the box** by its redeploy script, since no image of it is published any more;
- **the build step**, herokuish under `docker run`, picking the buildpack (*The design still to
  build*);
- **the runtime env vars reaching the app**: `docker run` passes none today, and `PORT=8080` with them;
- **Google sign-in** held to `vaadin.com`, and the admin's random password (`D_admin_login`);
- **Traefik's wildcard certificate** over Cloudflare DNS-01 (`D_wildcard_cert`).

Rehearsed on the testbed first; the https half first runs on the real box, which stays disposable
until the first colleague's project lands. Everything in the next paragraph waits until before
v-herd.eu's projects move.

What it must add to v2: private repos (v2's `ClientFeatures` says unsupported, although Jenkins
clones; `private-repo-credentials.md`); Postgres as a container on the project's network
(`postgres-support.md`); https on custom domains (an HTTP-01 resolver beside the DNS-01 one);
build-failure mail (`build-failure-notifications.md`).

What becomes dead weight in v2, from `herokuish-builds.md`: `--cache-from`/`--cache-to type=local`,
the installer's step enabling the containerd snapshotter, which a fresh `docker.io` already runs
on (`R_install`), `shepherd-clearcache`'s wipe of
`/var/cache/shepherd/docker`, and Jenkins' mounts of `docker-buildx` and that cache folder: the build
step needs only `docker run` and `docker commit`. Traefik on the host's network
(`D_network_per_project`) adds to the list `shepherd-traefik-connect-networks`, the admin's
`networkConnect` and `networkDisconnect` of Traefik, and Traefik's `admin.int` and published ports.
The host keeps the `docker-buildx` package if the admin's image build on the box needs it
**[unverified]**. Housekeeping becomes pruning the `cache-<id>` volumes, per project, and nothing
garbage-collects a volume, so the weekly purge changes shape rather than going away.
Build args become config vars in the env dir. The model's `BuildSpec.dockerFile` and `buildArgs`
go.

What carries over from shepherd2-dokku (archived, readable on GitHub): the herokuish research (its
`R_herokuish`, `R_cache_volume`, ported here where they still hold), the repo contract and its
migration guide (its `README.md` → *Rehearse the build locally* is this build step, run by hand),
Ubuntu 26.04, the testbed.

## The trial, 2026-11-19

On the testbed VM (4 vCPU, 4 GB), two of the owner's apps: `karibu-helloworld-application`
(Gradle, Kotlin, Vaadin 25.2.8; its `Procfile`, `system.properties` and `.env` from the 2026-09-11
rehearsal) and `vaadin-boot-example-maven` (Maven, Vaadin 25.3.0; repo files written for the trial).
The build step is the sidecar `v-herd-next/nx-build`. What the stack did is research:
`R_herokuish`, `R_buildkit_flags`, `R_memory_cap`, `R_vaadin_builds`. What it means here:

- **The design holds.** Each project's cache warms and stays its own, no config var reaches the
  image, the tar stream frees the build from Jenkins' paths, and the apps run as `/start web` on
  `PORT=8080` at about 140 MiB (`R_herokuish`). With both apps up, neither reached the other's IP on
  its `<id>.shepherd` network, and each reached itself.
- **2 GB is too little for a cold Vaadin Gradle build**, and karibu's build runs Vaadin's frontend
  tooling (`R_vaadin_builds`, `R_memory_cap`): a build gets 3 GB (`D_buildpack`).
- **v2's build caps never applied** (`R_buildkit_flags`), so v2 building karibu said nothing about
  2 GB. Capping a build takes `docker run`, as `nx-build` does.
- **A Maven Vaadin Boot app needs a recipe** (`R_vaadin_builds`). What worked, for the migration
  guide: `MAVEN_CUSTOM_GOALS=clean package dependency:copy-dependencies`, `MAVEN_CUSTOM_OPTS=-DskipTests
  -DincludeScope=runtime -DexcludeArtifactIds=vaadin-dev,vaadin-dev-server,vaadin-dev-bundle,flow-devloop-daemon,copilot`,
  and `web: env SERVER_PORT=$PORT java -Xmx200m -cp target/*:target/dependency/* com.vaadin.starter.skeleton.Main`.
  The project jar goes on the classpath because only it carries `flow-build-info.json`.
- **The buildpack has to be named, and `-e` names it** (`R_herokuish`). A root `package.json`, which
  Vaadin's guidance commits, makes detection build a Node app that exits 0 without running Gradle: a
  green build of nothing. `BUILDPACK_URL` passed with `-e` wins over detection, as does a repo's
  `.buildpacks`; the env dir is never read for it, which is why the first round showed no fetch.
  The repo keeps the last word through its `.env`. Hence the build step's own pick (`D_buildpack`).
- **Every app carries its own 211 MB JDK**, about 10 GB across 46 apps (`R_herokuish`): CNB's case
  (`cnb-builder.md`). v2's images are about 780 MB each, on `eclipse-temurin` layers they share.
- `latest-24` moves with each release (`R_herokuish`): pin the image by digest.

## Open

- `Q_commit_or_slug`: `docker commit` of the build container, or its `/app` moved onto a run
  image? The move works (`R_run_image`, testing's *builder-spikes*): `heroku/heroku:24` plus
  herokuish's `/start`, `v-herd-next/nx-runtime.Dockerfile`, and `nx-build` with `NX_RUNTIME`, a
  dozen lines over the commit. It drops the build stack's compilers and the build's leftovers in
  `/tmp`, at the cost of a runtime image built on the box whose herokuish matches the build's. It
  is also the choice against CNB, which keeps every repo's `.env` as it is (`cnb-builder.md`).
- `Q_purge_cache`: does `shepherd-clearcache` gain a per-project mode (a volume `rm`), and does the
  admin need a button for it?
- `Q_descriptor`: the descriptor stays (`D_docker_traefik`). shepherd2-dokku blamed a descriptor plus
  converger for drift that "killed both predecessors"; with shepherd-java as the only edit path, how
  real was that drift on v1 and v2? Worth a look before the admin grows fields.
