# v-herd-next — the next Shepherd: v2 with buildpack builds, on v-herd.app

Opened 2026-11-19 in the owner's v-herd repo, moved here on 2026-12-01 together with
`herokuish-builds.md`, its older twin from 2026-09-11. **What is decided has graduated**: the
platform's shape (`D_docker_traefik`), buildpack builds (`D_buildpack`), the admin and its fixed
deployment (`D_java_admin` and the entries after it). This note keeps the design still to be built,
the trial, and what is open. The box is a new Hetzner VM for v-herd.app: x86-64, 16 vCPU, 30 GB
RAM, Ubuntu 26.04.1, the testbed's release and architecture (read 2026-12-01). v2's box is deleted
once its projects have moved; nothing migrates from its install.

## The design still to build

- **Jenkins**, hidden (no Traefik router any more), polls each repo and runs the build step on a
  change; one executor is the box's one-build-at-a-time, its console log and history (with the git
  SHA) are the build log, its credentials are the private-repo story. Set up by the installer,
  not by a first-run wizard in a browser.
- **The build step** (prototype: `v-herd-next/nx-build`, *The trial*): the checkout and the
  project's build-time config vars go into a `gliderlabs/herokuish` container as one tar stream;
  the cache is the volume `cache-<id>`, named on our command line; memory and CPU are capped on
  the container; the result is `docker commit`ed as `shepherd/<id>` with `/start web` as its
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
  on the box, so a JDK-only refresh is the same command, and the weekly cron could run it. The
  `Dockerfile` keeps only its runtime stage, on a JRE base. Open: the image's local name, and
  whether `install` expects the build on the box or ends by calling the redeploy.
- **Traefik** routes `https://<id>.v-herd.app` and issues the wildcard itself over Cloudflare
  DNS-01 (`D_wildcard_cert`).
- **The installer** writes the fixed values into `config.json`, prompts for nothing, and has an
  http mode for the testbed.

## The first cut

What the owner's nine apps on v2's 5678912.xyz need, and so what v-herd-next must do before its first
install on the v-herd.app box (the migration strategy of 2026-12-01, in the owner's v-herd repo). They
use buildpack builds and `https://<id>.<domain>`, nothing else:

- **the installer, with no hand steps**: Jenkins configured as code and hidden, the fixed values
  written into `config.json`, an http mode for the testbed;
- **the admin built on the box** by its redeploy script, since no image of it is published any more;
- **the build step**, herokuish under `docker run` (*The design still to build*), with the buildpack
  field in the admin;
- **the runtime env vars reaching the app**: `docker run` passes none today, and `PORT=8080` with them;
- **Google sign-in** held to `vaadin.com`, and the admin's random password (`D_admin_login`);
- **Traefik's wildcard certificate** over Cloudflare DNS-01 (`D_wildcard_cert`).

Rehearsed on the testbed first; the https half first runs on the real box, which stays disposable
until the first colleague's project lands. Everything in the next paragraph waits until before
v-herd.eu's projects move.

What it must add to v2: private repos (v2's `ClientFeatures` says unsupported, although Jenkins
clones; `private-repo-credentials.md`); Postgres as a container on the project's network
(`postgres-support.md`); https on custom domains (an HTTP-01 resolver beside the DNS-01 one);
`ingressConfig`'s body size and timeouts as Traefik middlewares; the buildpack field in the admin;
build-failure mail (`build-failure-notifications.md`).

What becomes dead weight in v2, from `herokuish-builds.md`: `--cache-from`/`--cache-to type=local`,
the containerd snapshotter the installer enables for it, `shepherd-clearcache`'s wipe of
`/var/cache/shepherd/docker`, and Jenkins' mounts of `docker-buildx` and that cache folder: the build
step needs only `docker run` and `docker commit`. The host keeps the `docker-buildx` package if the
admin's image build on the box needs it **[unverified]**. Housekeeping becomes pruning the `cache-<id>` volumes, per project,
and nothing garbage-collects a volume, so the weekly purge changes shape rather than going away.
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
  tooling (`R_vaadin_builds`, `R_memory_cap`): `Q_build_memory`.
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
  The repo keeps the last word through its `.env`. `Q_buildpack_select`.
- **Every app carries its own 211 MB JDK**, about 10 GB across 46 apps (`R_herokuish`): a point in
  `Q_builder`. v2's images are about 780 MB each, on `eclipse-temurin` layers they share.
- `latest-24` moves with each release (`R_herokuish`): pin the image by digest.

## Open

- `Q_builder`: herokuish or pack (CNB) with `heroku/builder:24`. herokuish caps a build's memory and
  CPU with plain `docker run` flags, is a Docker image rather than a binary outside Ubuntu's archive,
  and has been rehearsed twice. pack gives smaller app images on a separate run image, and is where
  Heroku itself went; it has no memory or CPU flags for a build as far as anyone checked
  **[unverified]**, which shepherd2-dokku counted against it (`R_pack`). **The choice reaches the
  repos**: herokuish reads `.env` and `.buildpacks`, CNB reads `project.toml`. Keeping the repo
  contract to `Procfile` + `system.properties`, with the buildpack and build settings named at
  registration, keeps the builder swappable without touching 46 repos. One point for CNB from the
  trial: herokuish puts a 211 MB JDK into every app's image, where CNB's layers could share one JDK
  across apps on the same version **[unverified]**.
- `Q_build_memory`: 3 GB per build, or tune the Gradle daemon and Node down to fit 2? The box's quota
  arithmetic budgets one build (`D_quota`).
- `Q_buildpack_select`: the lean, after the testbed: a buildpack field in the admin, required at
  registration and passed with `-e`, pinned by tag (`…heroku-buildpack-java.git#v84`); it then sits
  in the image's configuration, harmless for a URL. A repo may still override it in `.env` or name
  its own in `.buildpacks` (herokuish only), which costs no privilege: a buildpack cannot name the
  cache, and the real delta is supply chain, so a third-party one is pinned by SHA. Open: refuse a
  registration with no buildpack, or fall back to detection?
- `Q_build_settings`: settings like `GRADLE_TASK` and `MAVEN_CUSTOM_GOALS` — in the repo's `.env`
  (herokuish only) or as config vars at registration (a field in the admin)?
- `Q_commit_or_slug`: `docker commit` of the build container, or `herokuish slug-export` plus an
  import step? Commit is one command and keeps the image name; a slug lets the runtime image be
  chosen, at the cost of more moving parts.
- `Q_purge_cache`: does `shepherd-clearcache` gain a per-project mode (a volume `rm`), and does the
  admin need a button for it?
- `Q_descriptor`: the descriptor stays (`D_docker_traefik`). shepherd2-dokku blamed a descriptor plus
  converger for drift that "killed both predecessors"; with shepherd-java as the only edit path, how
  real was that drift on v1 and v2? Worth a look before the admin grows fields.
- `Q_traefik_reattach`: v2's 502s after a compose recreate of Traefik. Never recreate it, or run it
  on the host network **[unverified]**?
- `Q_jenkins_updates`: Jenkins and its plugins ask for updates almost weekly, which is tedious by
  hand (the owner, 2026-12-01). Hidden, it can stay un-updated, as on v2; or design an automatic
  update. Later. One part doesn't wait for that: hidden covers inbound only, Jenkins clones whatever
  URL a user registers, and Java4Shell (CVE-2026-114938, fixed in the JDK on 2026-11-17) is reachable
  from a TLS client talking to an attacker's server, so the JDK under Jenkins gets patched even if
  Jenkins itself stays put.
- `Q_dockerfile_escape`: a project whose build genuinely needs a `Dockerfile` has nowhere to go.
  Keeping a `Dockerfile` path as an escape hatch reopens the cache hole for exactly the projects
  that take it (`D_buildpack`). Refuse, or allow it per project for the owner's own repos only?
