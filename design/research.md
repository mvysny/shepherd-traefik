# Research — the stack under Shepherd: Docker and BuildKit, herokuish and the Heroku buildpacks, Cloud Native Buildpacks, Traefik, Let's Encrypt and DNS APIs, Maven and Gradle caches, Vaadin builds, Push and uploads, Jetty's idle timeout, Jenkins' git and credentials, GitHub's and GitLab's deploy keys, the Gmail API and Google's refresh tokens, whom CI services mail, Ubuntu's unattended-upgrades and needrestart, ext4's and XFS's project quotas, Hetzner's rescue system and Volumes, Heroku's dyno filesystem and its S3 add-ons; and the PaaS products surveyed before building on it

What the things we don't own actually do. About *them*, never us: a sentence starting "we chose"
is a `D_`. `## R_<slug> — <title>`, one claim per bullet, one provenance marker per claim —
**[docs]**, **[src]**, **[verified <date>, <version>]**, **[unverified]** (a hypothesis; a design
built on it says so). A claim is earned by its provenance, or by having cost real work to find
out. Checked against Docker 29.1.3 and Ubuntu 26.04 from Ubuntu's archive, herokuish v0.11.27, and
the upstream docs as of 2026-11; a version-sensitive claim names the version it was seen on. The
trials ran on the testbed VM (`design/testing.md`). Entries ported from the archived shepherd2-dokku
keep their slugs and their dates. Cite by slug, `R_<slug>`, never by position; `grep '^## R_'
design/research.md` is the index. When you have written an entry, re-read it against the one above
for consistency; a marker already says where a claim came from, so the prose doesn't repeat it.

---

## R_herokuish — herokuish run by plain Docker, without Dokku

- `gliderlabs/herokuish:latest-24` was herokuish v0.11.27 on 2026-11-19, bundling twelve
  buildpacks, among them heroku-buildpack-java v84 and heroku-buildpack-gradle v50. The tag moves
  with each release. **[verified 2026-11-19, herokuish v0.11.27]**
- On 2026-12-01 the tag was v0.11.28, `sha256:a2de8c47c5ac…`, with heroku-buildpack-java still v84
  and heroku-buildpack-gradle v51. **[verified 2026-12-01, herokuish v0.11.28]**
- The image has no entrypoint, and `/bin/bash` as its command. **[verified 2026-11-19, herokuish
  v0.11.27]**
- `/build` takes the app from `/tmp/app` and config vars from `/tmp/env`, one file per variable
  named for it, uses `/tmp/cache` as the cache, and leaves the built app in `/app`. **[verified
  2026-11-19, herokuish v0.11.27]**
- Both directories can arrive as one tar stream on the container's stdin, extracted before `/build`
  runs, so the build needs no bind mount. **[verified 2026-11-19, herokuish v0.11.27]**
- The bundled buildpacks sit in `/tmp/buildpacks` in detection order, `02_buildpack-nodejs` ahead of
  `05_buildpack-java` and `06_buildpack-gradle`. **[verified 2026-11-19, herokuish v0.11.27]**
- With a root `package.json` beside a Gradle build and no buildpack named, detection reports both
  ("Detected buildpacks: nodejs gradle") and uses Node.js: the build exits 0 in 21 s without
  running Gradle. **[verified 2026-11-19, herokuish v0.11.27]**
- herokuish v0.11.27 selects the buildpack from `BUILDPACK_URL` in its own environment, else from
  the repo's `.buildpacks`, else by detection. `/tmp/env` it never reads; it only hands it to the
  buildpack's `bin/compile`. **[src]**
- So a `BUILDPACK_URL` written only to `/tmp/env` is ignored: the logs show detection and no fetch.
  **[verified 2026-11-19, herokuish v0.11.27]**
- Passed with `-e`, or as the one line of the repo's `.buildpacks`, a named buildpack is fetched
  ("Fetching custom buildpack heroku/heroku-buildpack-gradle#v50") and used, a root `package.json`
  notwithstanding. **[verified 2026-11-19, herokuish v0.11.27]**
- A named buildpack is checked with `git ls-remote` and fetched with `git clone --branch <ref>
  --depth 1`; a ref that is neither branch nor tag falls back to a full clone and a checkout.
  **[src]**
- herokuish v0.11.27 loads the repo's `.env` into its own environment before it selects the
  buildpack. **[src]**
- So a `BUILDPACK_URL` in the repo's `.env` beats one passed with `-e`: with `-e` naming Gradle and
  `.env` naming Node.js, Node.js was fetched. **[verified 2026-11-19, herokuish v0.11.27]**
- The Java and Gradle buildpacks keep Maven's repository and `GRADLE_USER_HOME` inside the cache,
  at `/tmp/cache/.m2/repository` and `/tmp/cache/.gradle`. **[verified 2026-11-19, java v84,
  gradle v50]**
- A rebuild on a kept cache is warm: a Vaadin Boot Maven app took 169 s with 918 downloads cold and
  29 s with none warm; a Vaadin Gradle app took 250 s cold and 68 s warm. **[verified 2026-11-19,
  java v84, gradle v50]**
- For `java.runtime.version=21` both installed Azul Zulu OpenJDK 21.0.13.1, the build that fixes
  Java4Shell, CVE-2026-114938. **[verified 2026-11-19, java v84, gradle v50]**
- The Java buildpack runs `./mvnw $MAVEN_CUSTOM_OPTS $MAVEN_CUSTOM_GOALS` in a repo with the Maven
  wrapper. **[verified 2026-11-19, java v84]**
- The Gradle buildpack starts a Gradle daemon of its own with `-Xmx512m` and
  `-XX:MaxMetaspaceSize=384m`. **[verified 2026-11-19, gradle v50]**
- The JDK stays in the app, at `/app/.jdk`: 211 MB for Zulu 21. **[verified 2026-11-19, java v84,
  gradle v50]**
- A build container committed with `docker commit` adds `/app` to the base image: 367 MB for
  a Vaadin Boot Maven app, of which the JDK is 211 MB, `target/` 147 MB and the sources 9 MB. The
  base itself is 1.1 GB, shared by every app's image. **[verified 2026-11-19, herokuish v0.11.27]**
- The commit also keeps what the build left outside `/app`: for `testbed/hello-maven`,
  `/tmp/buildpacks` (12 MB, every file chowned to the build's user), a 10 MB temp file in `/tmp`,
  and the build's user in `/etc/passwd`. **[verified 2026-12-01, herokuish v0.11.28]**
- `docker commit` stores the container's configuration, its environment included, in the image,
  and leaves mounted volumes out. **[docs]**
- A config var written to `/tmp/env` and deleted before the commit leaves no trace: a canary was in
  neither the image's configuration nor any of its files. **[verified 2026-11-19, herokuish
  v0.11.27]**
- `/start web` runs the `Procfile`'s `web` line, and `docker stop` ended it in 263 ms. **[verified
  2026-11-19, herokuish v0.11.27]**
- The container's PID 1 stays `/start` itself, as root; the `web` line runs as its child, as the
  unprivileged user. **[verified 2026-12-01, herokuish v0.11.28]**
- `/start` runs the app as `$USER` when it is set, else as whoever owns `/app`, by name; it first
  sets that user's home to `/app` with `usermod` and chowns whatever under `/app` the user does not
  own ([`include/procfile.bash` at v0.11.28](https://github.com/gliderlabs/herokuish/blob/v0.11.28/include/procfile.bash)).
  **[src]**
- With `/app` owned by root and no `$USER`, `/start` exits 8 and prints nothing; 8 is `usermod`'s
  "user currently logged in", and root is running PID 1. **[verified 2026-12-01, herokuish
  v0.11.28]**
- herokuish v0.11.27 runs a `Procfile` line as `exec setuidgid <user> $(eval echo <line>)`, with
  no shell of its own. **[src]**
- So shell operators act on that hidden `echo`, not on the command: `web: echo a && echo b` printed
  `a b`. **[verified 2026-11-19, herokuish v0.11.27]**
- The result of that `$(…)` is unquoted, so a wildcard that matches files becomes one argument per
  file. Quotes on the line don't help, since `eval` strips them: with `-cp lib/*`, quoted or not,
  `java` took the second jar for the main class. **[verified 2026-12-28: unquoted on v-herd.app;
  both in bash on the dev box, with v0.11.28's `exec` line]**
- A classpath of `target/*:target/dependency/*` on a `Procfile` line reaches `java` unexpanded,
  and java's own wildcard resolves it: with the `:` in it, the pattern matches no file.
  **[verified 2026-11-19, herokuish v0.11.27]**
- The image is built `FROM heroku/heroku:24-build`
  ([`Dockerfile` at v0.11.17](https://github.com/gliderlabs/herokuish/blob/v0.11.17/Dockerfile)).
  **[src]**
- At v0.11.17 the bundled buildpacks, in detection order, were `multi, ruby, nodejs, clojure, python,
  java, gradle, scala, php, go, static, null`, each pinned — `heroku-buildpack-java` v81,
  `heroku-buildpack-nodejs` v366, `heroku-buildpack-gradle` v49, `dokku/heroku-buildpack-multi`
  v1.2.0. **[src]**
- When no bundled buildpack detects the app, the build fails at detection; herokuish's last
  bundled buildpack is `null`, which may match anything. **[unverified]**
- The cache path is `CACHE_PATH`, one of herokuish's path variables with a default
  ([README](https://github.com/gliderlabs/herokuish/blob/master/README.md)): a build run with
  `--env=CACHE_PATH=/cache` and the cache volume mounted at `/cache` uses it. **[src]**
- Each buildpack's `bin/compile` receives the build, cache and env directories as `BUILD_DIR
  CACHE_DIR ENV_DIR`, so a buildpack sees the cache as `CACHE_DIR`. **[src]**
- A `.buildpacks` with exactly one entry is treated as `BUILDPACK_URL`, bypassing
  `heroku-buildpack-multi`; two or more entries go through multi. **[src]**
- `heroku-buildpack-multi` runs each listed buildpack's `bin/compile` with the same `BUILD_DIR
  CACHE_DIR ENV_DIR`, and sources each buildpack's `export` file afterwards if it has one. **[src]**
- `heroku-buildpack-multi` fails the whole build if any listed buildpack fails to detect. **[src]**
- Under multi, an entry's `<url>#<ref>` is fetched by a full `git clone` and `git checkout "$ref"`,
  so a commit SHA works as the ref. **[src]**
- A named buildpack is cloned into `/tmp/buildpacks/custom`, and the pinned copies baked into the
  image are not consulted
  ([`include/buildpack.bash` at v0.11.17](https://github.com/gliderlabs/herokuish/blob/v0.11.17/include/buildpack.bash)).
  **[src]**
- So a buildpack named without a `#<ref>` builds against whatever its repository's default branch
  holds that day, where detection would have used the version pinned in the image. **[src]**
- A JVM app gets the newest LTS JDK unless `system.properties` pins `java.runtime.version`: on
  2026-09-11 that was Azul Zulu OpenJDK 25, and the buildpack printed a warning naming the file.
  **[verified 2026-09-11, `gliderlabs/herokuish:latest-24`]**
- The java, gradle and scala buildpacks share that default, all installing the JDK through
  `jvm-common`. **[verified 2026-09-11, `gliderlabs/herokuish:latest-24`]**
- The JDK is kept in the cache, so a rebuild asking for the same version does not download it again.
  **[unverified]**
- herokuish chowns the app, build, cache, env and buildpack paths to an unprivileged user and runs
  `bin/compile` through `unprivileged`, so the build runs unprivileged and the cache is writable to
  it. The user is `$USER` when set; else v0.11.28 creates one per build, `u<RANDOM+1000>` with that
  uid and gid and `/app` as home, although the image also has `herokuishuser`, uid 32767
  ([`include/herokuish.bash` at v0.11.28](https://github.com/gliderlabs/herokuish/blob/v0.11.28/include/herokuish.bash)).
  **[src]**
- So without `$USER` the built `/app` belongs to a user only that build's container knows:
  `u32130` in one image of `testbed/hello-maven`. **[verified 2026-12-01, herokuish v0.11.28]**
- `_move-build-to-app` empties `/app` and moves everything out of `/tmp/build` into it, dotfiles
  included, so the image holds the checkout as the build left it plus what the buildpack wrote there:
  `.jdk`, `.profile.d/*.sh`, `.heroku` and `.release`. **[src, observed against
  `gliderlabs/herokuish:latest-24`]**
- The `.profile.d/*.sh` scripts are sourced at startup, and are what puts the JDK on `PATH`.
  **[src]**
- `$HOME` is `/app` during the build, so anything the build writes under `$HOME` is destroyed by
  that move rather than shipped. **[src]**
- `/start <type>` is a symlink into herokuish that reads that type's line out of `/app/Procfile`
  ([`include/procfile.bash` at v0.11.17](https://github.com/gliderlabs/herokuish/blob/v0.11.17/include/procfile.bash)).
  **[src]**
- `$PORT` on a `Procfile` line is expanded, but a leading environment assignment fails at startup
  with `setuidgid: fatal: unable to run FOO=bar: file does not exist`; a process that needs a
  variable is prefixed with `env`. **[src, reproduced locally against
  `gliderlabs/herokuish:latest-24`]**

## R_run_image — A herokuish-built `/app` on Heroku's run image

- `heroku/heroku:24` is the heroku-24 stack's run image, on Ubuntu 24.04.5: 365 packages against
  the herokuish image's 559, with no `gcc`, `make` or `git`. **[verified 2026-12-01]**
- Unpacked it is 518 MB of layers, 170 MB as pulled, where the herokuish image is 363 MB as
  pulled. **[verified 2026-12-01, herokuish v0.11.28]**
- Its default user is `heroku`, uid 1000. It has `useradd` and `usermod`, but not daemontools'
  `setuidgid`, which herokuish's `/start` execs. **[verified 2026-12-01]**
- herokuish's `/start` runs a built `/app` on it once the image adds four things: herokuish's
  binary with `/start` linked to it, `setuidgid` from Ubuntu's `daemontools` package, the build's
  user with the same uid, and `USER` naming that user. That image is 10 MB over the run image.
  **[verified 2026-12-01, herokuish v0.11.28]**
- The herokuish image's own `setuidgid`, daemontools 1:0.76-10 from Ubuntu 24.04, links against
  libc alone, and copied onto `heroku/heroku:24` it runs `/start`, so that image needs nothing from
  apt. **[verified 2026-12-01, herokuish v0.11.28]**
- `testbed/hello-maven`, karibu-helloworld-application (Gradle, Vaadin) and vaadin-boot-example-maven
  (Maven, Vaadin), each built by herokuish and moved onto that image, answered on `$PORT`; the two
  Vaadin apps took about 160 MiB each. **[verified 2026-12-01, herokuish v0.11.28]**
- The app's layer is its `/app`, the same bytes as under a commit: 212 MB for hello-maven, 239 MB
  for karibu, 292 MB for vaadin-boot-example-maven. **[verified 2026-12-01, herokuish v0.11.28]**
- `docker cp CONTAINER:/app -` writes a tar that keeps each file's uid and gid, but
  `docker cp -a - CONTAINER:/` writes every file from that tar as 0:0. Piped into `tar -x` run
  as root in a container from the run image, the owners stay. **[verified 2026-12-01, Docker
  29.1.3, containerd image store]**
- `docker commit` keeps the container's labels, those `docker run --label` gave it included, and a
  container run from the image carries them: an image committed from a container run with
  `traefik.enable=false` gave an app that Traefik did not route. `--change 'LABEL
  traefik.enable=true'` on the commit replaced the value. **[verified 2026-12-02, Docker 29.1.3]**
- A commit to a tag another image holds leaves that image dangling, and `docker rmi` of the tag
  removes only the newest: a `hello-maven` app's first image outlived its rebuild and the
  project's delete. **[verified 2026-12-02, Docker 29.1.3, containerd image store]**
- Such an image keeps its labels, yet `docker image ls --filter label=<k>=<v>` does not list it;
  with `--filter dangling=true` added, it does. **[verified 2026-12-02, Docker 29.1.3, containerd
  image store]**
- `docker image prune --force --filter label=<k>=<v>` passed over such an image while a container
  ran it, removed it once that container was gone, and left alone the dangling images without the
  label. **[verified 2026-12-02, Docker 29.1.3, containerd image store]**
- Deleting a `hello-maven` app, its image, container and 34 MB build cache, freed 318 MB: the
  image's layer is 221 MB unpacked, and containerd's content store keeps a 77 MB compressed blob
  of it besides. `docker system df -v` called the image's unique size 472 MB, which overstates.
  **[verified 2026-12-02, Docker 29.1.3, containerd image store]**

## R_cache_volume — The herokuish cache, and what the Heroku buildpacks keep in it

- A herokuish build has no Dockerfile, so the app has no syntax in which to open a mount: it sees
  only the cache directory the caller mounts, and never learns the volume's name. **[src]**
- Two projects built from one repository, each on its own cache volume, share nothing: both cold
  Maven builds logged 924 `Downloaded from central` lines (1:00 and 1:02 min), and the second, built
  minutes after the first, resolved none of the `1.0-SNAPSHOT` jar the first had installed.
  **[verified 2026-09-11]**
- So two ids on one repository cost two full copies of its cache: 205.2 MB each. **[verified
  2026-09-11]**
- `docker system df -v --format '{{json .}}'` returns `Images`, `Containers` and `Volumes` arrays,
  each volume carrying `Name`, `Mountpoint` and `Size`. **[verified, Docker 29.1.3]**
- That `Size` is a human string in SI units (`"1.2GB"`, `"67B"`), so adding sizes up means parsing
  them back to bytes, with 3–4 significant figures surviving. **[verified, Docker 29.1.3]**
- The daemon walks each volume's directory to produce `Size`, so the call costs what `du` would over
  every cache, scaling with the file count rather than the size
  ([`service.go`](https://github.com/moby/moby/blob/docker-v29.1.3/daemon/volume/service/service.go),
  `directory.Size`). **[src at docker-v29.1.3]**
- Cache sizes after one build: 205.2 MB for a Maven app, 282.1 MB for Maven plus the Kotlin
  compiler, and 1.3 GB for a Gradle app — 787.5 MB `.gradle/wrapper` (the distribution and the JDK),
  560.3 MB `.gradle/caches` and 480 KB `.gradle-project` — so Gradle costs about 4.5× Maven.
  **[verified 2026-09-11]**
- The Heroku Java buildpack's `lib/maven.sh` exports `MAVEN_OPTS` with `-Duser.home=${build_dir}`
  and `-Dmaven.repo.local=${cache_dir}/.m2/repository`. **[src]**
- It also caches `.m2/wrapper` and the Maven it downloads, under `${cache_dir}/.maven`. **[src]**
- Its default goals are `clean dependency:list install` and its default opts `-DskipTests`,
  overridden by `MAVEN_CUSTOM_GOALS` and `MAVEN_CUSTOM_OPTS`. **[src]**
- `MAVEN_SETTINGS_PATH` or `MAVEN_SETTINGS_URL` supplies a `settings.xml`. **[src]**
- With `user.home` set to the build directory, `~` during the Maven build is the fresh checkout,
  so anything the build writes under `$HOME` other than `.m2` — Vaadin's `~/.vaadin`, for one — is
  not cached. **[src]**
- The Heroku Gradle buildpack writes a `gradle.properties` into `GRADLE_USER_HOME` setting
  `org.gradle.caching=true` and `org.gradle.projectcachedir=${CACHE_DIR}/.gradle-project`
  ([`bin/compile` at v49](https://github.com/heroku/heroku-buildpack-gradle/blob/v49/bin/compile)).
  **[src]**
- The wrapper's Gradle distribution lands in the cache too, under `.gradle/wrapper/dists`, so Gradle
  itself, its dependency cache and its build cache are all warm per project. **[src]**
- It deletes `.gradle/daemon` at the start of every build. **[src]**
- It deletes `.gradle/nodejs` at the end of every successful build (heroku-buildpack-gradle#49), so a
  Node toolchain downloaded under `GRADLE_USER_HOME` is never cached. **[src]**
- It refuses to take `GRADLE_USER_HOME`, `JAVA_OPTS` and `JAVA_TOOL_OPTIONS` from the ENV_DIR, so
  setting any of them as a config var has no effect on the build. **[src]**
- Every other variable in the ENV_DIR it exports into the build's environment, and so does
  heroku-buildpack-java v84, all but `JAVA_OPTS` and `JAVA_TOOL_OPTIONS`; Maven and Gradle inherit
  them ([`bin/compile` at v51](https://github.com/heroku/heroku-buildpack-gradle/blob/v51/bin/compile),
  [at v84](https://github.com/heroku/heroku-buildpack-java/blob/v84/bin/compile)). **[src]**
- So a variable in the ENV_DIR is in Maven's environment: `${env.LICENCE_PROBE}` in a `pom.xml`
  property took the value the env dir held. **[verified 2026-12-01, heroku-buildpack-java v84]**
- It runs `./gradlew $GRADLE_TASK`; unset, the task is `stage` if `./gradlew tasks --all` lists one,
  else the task of a framework read from a dependency report (`spring-boot-webapp-runner`,
  `spring-boot`, `micronaut`, `quarkus`, `ratpack`;
  [`lib/frameworks.sh`](https://github.com/heroku/heroku-buildpack-gradle/blob/v49/lib/frameworks.sh)),
  else `stage` again, which then fails. **[src]**
- `GRADLE_TASK` is word-split, so flags travel in it. **[src]**
- Its `bin/release` supplies a default `web` process only for those frameworks, so any other app must
  commit a `Procfile`
  ([`bin/release` at v49](https://github.com/heroku/heroku-buildpack-gradle/blob/v49/bin/release)).
  **[src]**
- A committed `Procfile` short-circuits `bin/release` entirely. **[src]**
- A committed `gradlew` is mandatory: the buildpack no longer ships a fallback wrapper. **[src]**
- A `GRADLE_TASK` in the repo's committed `.env` reaches the Gradle buildpack verbatim: the log of
  `karibu-helloworld-application`'s build echoed `$ ./gradlew clean installDist
  -Pvaadin.productionMode`. **[verified 2026-09-11]**
- `-Pvaadin.productionMode` gets a Vaadin Gradle project a production build: `> Task
  :vaadinBuildFrontend` ran and the app logged `Vaadin is running in production mode`. **[verified
  2026-09-11]**
- The Heroku Node.js buildpack caches into the same `CACHE_DIR`: the npm, pnpm and yarn caches and
  `node_modules` under `${CACHE_DIR}/node/cache/`, plus any relative paths in the app's
  `package.json` `cacheDirectories`. **[src]**
- It skips `node_modules` when that directory is checked into source control, and honours
  `NODE_MODULES_CACHE=false`. **[src]**
- It prunes devDependencies at the end of its own compile. **[src]**
- So a Node app needs no cache configuration: one build of `heroku/node-js-getting-started` left a
  45 MB `node/cache/npm` in the cache with nothing set. **[verified 2026-09-11]**
- Its `bin/compile` sets `NPM_CONFIG_CACHE` to a `mktemp -d` directory when unset, and `lib/cache.sh`
  moves `${CACHE_DIR}/node/cache/npm` there on restore and back on save, so the variable relocates
  the buildpack's own cache rather than adding one. **[src at v367]**
- The lowercase `npm_config_cache`, the spelling npm itself reads, is never consulted by the
  buildpack and has no effect. **[src at v367; verified 2026-09-11]**
- Pointed inside the cache directory, `NPM_CONFIG_CACHE` makes the buildpack move a directory to a
  sibling of itself and back, and npm then recreates the emptied path during the devDependency
  prune, leaving a decoy directory holding only `_logs`. **[unverified]**
- Nothing garbage-collects a cache volume: unlike a BuildKit mount cache it has no TTL and no GC
  policy, and grows until it is removed. **[unverified]**
- After one cold build, under Docker: vaadin-on-kotlin's cache (Gradle) held 1017 MB, 573 MB of it
  `.gradle/wrapper` and 443 MB `.gradle/caches`; master-detail-example's (Maven, Vaadin 25.2) 347 MB,
  328 MB of it `.m2/repository` and 19 MB `.m2/wrapper`. **[verified 2026-12-17, heroku-buildpack-gradle
  v51]**
- After one cold build, under rootless podman: karibu-helloworld-application's cache held 1268 MB,
  `testbed/hello-maven`'s 34 MB; the herokuish image took 1.06 GB of the same store. **[verified
  2026-12-02]**

## R_build_cache — What a warm herokuish cache saves

- Rebuilt after a trivial commit on its warm cache, a Maven app's Maven run fell from 2m12s cold to
  15.0s. **[verified 2026-09-11]**
- So dependency resolution is the whole of a cold Maven build's cost; the warm log shows `Installing …`
  into the cache's `.m2/repository`. **[verified 2026-09-11]**
- A Gradle app's Gradle run fell only from 46s cold to 33s warm. **[verified 2026-09-11]**
- The warm Gradle build took tasks out of Gradle's build cache in the cache directory:
  `> Task :compileKotlin FROM-CACHE`. **[verified 2026-09-11]**

## R_vaadin_builds — Vaadin apps under the Heroku buildpacks

- `karibu-helloworld-application` (Vaadin 25.2.8, Gradle, Kotlin) runs Node in
  `vaadinBuildFrontend`: the OOM kill of its cold build was invoked by `V8Worker`, Node's thread.
  **[verified 2026-11-19, Vaadin 25.2.8, gradle v50]**
- Its cold build needs more than 2 GB, and passes at 3 GB in 250 s on 2 CPUs. **[verified
  2026-11-19, Vaadin 25.2.8, gradle v50]**
- In `vaadin-boot-example-maven` (Vaadin 25.3.0), `vaadin:build-frontend` leaves
  `flow-build-info.json` out of `target/classes`; the packaged project jar carries it, with
  `"productionMode": true`. **[verified 2026-11-19, Vaadin 25.3.0]**
- Vaadin Boot turns production mode on only when it finds that file on the classpath, and logs
  where it looked. **[verified 2026-11-19, Vaadin Boot 13.7]**
- Without the file, Vaadin starts in development mode: with `vaadin-dev` on the classpath the app
  outgrew 256 MB and was OOM-killed in a loop; without it, every request answered 500, "Frontend
  development bundle is expected to be in the project or on the classpath, but not found".
  **[verified 2026-11-19, Vaadin 25.3.0]**
- `dependency:copy-dependencies -DincludeScope=runtime` copies the optional `vaadin-dev` and what
  it pulls in, and `-DexcludeArtifactIds` has to name each: `vaadin-dev-server`,
  `vaadin-dev-bundle`, `flow-devloop-daemon`, `copilot`, and transitively `flow-build-tools`,
  `jackson-dataformat-yaml`, `snakeyaml-engine`, `license-checker`, `nimbus-jose-jwt`, `open`,
  `javaparser-core`, `directory-watcher` and `jna`. **[verified 2026-12-28, Vaadin 25.4.1]**
- With only the first four and `vaadin-dev` excluded, the app still started in production mode.
  **[verified 2026-12-28, Vaadin 25.4.1]**
- An assembly that excludes `com.vaadin:vaadin-dev` with `useTransitiveFiltering` leaves all of them
  out. **[verified 2026-12-28, Vaadin 25.4.1, maven-assembly-plugin 3.8.0]**
- That app has no `production` profile, so `-Pproduction`, its `Dockerfile`'s included, only warns.
  **[verified 2026-11-19, Vaadin 25.3.0]**
- Under a 256 MB limit with `-Xmx200m`, both apps idled at about 140 MiB. **[verified 2026-11-19,
  Vaadin 25.2.8 and 25.3.0]**
- The Vaadin Gradle plugin takes `productionMode` from the build file's `vaadin {}` block, and
  turns it on by itself for `bootJar` and `bootBuildImage`. **[docs — Vaadin 25.3, Gradle
  configuration]**
- With `vaadin { productionMode = gradle.startParameter.taskNames.contains("stage") }` and a
  `stage` task depending on `installDist`, a dry run of `stage` lists `vaadinBuildFrontend` and one
  of `installDist` does not, so a developer's own build stays a development build. **[verified
  2026-12-01, Vaadin 25.2.8, Gradle 9.7.1]**
- So set up, karibu-helloworld-application built for production with no `.env` at all under both
  builders: herokuish's Gradle buildpack ran `./gradlew stage`, `heroku/gradle` ran
  `./gradlew stage -x check`, and each app logged "Vaadin production mode is on", at 183 and
  168 MiB. **[verified 2026-12-01, Vaadin 25.2.8, gradle v51, heroku/gradle 7.0.19]**
- Those production builds peaked at 3011 MB under herokuish and 2846 MB under CNB, on warm caches
  and a 3 GB cap. **[verified 2026-12-01, Vaadin 25.2.8]**
- Cold, on nested rootless podman inside `int_jenkins` under a 4096 MB cap it shared with Jenkins,
  the same app built for production in 3 min 59 s, Gradle's own part 1 min 5 s, to a 237 MB slug.
  The cap was reached and reclaimed 3313 times (`memory.events` `max`), with no OOM kill.
  **[verified 2026-12-02, Vaadin 25.2.8, gradle v51]**

## R_memory_cap — A build under `docker run --memory`

- `docker run --memory 2g --memory-swap 2g` caps the container's cgroup; an overrun ends with the
  kernel killing the largest process inside it (`CONSTRAINT_MEMCG`), and nothing outside the
  container is touched. **[verified 2026-11-19, Docker 29.1.3, kernel of Ubuntu 26.04]**
- Close to the cap, a build thrashes long before the kill: a cold Vaadin Gradle build ran 27
  minutes before its Gradle daemon was killed. **[verified 2026-11-19, Docker 29.1.3]**
- cgroup v2's `memory.peak` counts the page cache, so a build that passes can still read at the
  cap: the same app's warm build peaked at 2048 MB of 2048 and succeeded. **[verified 2026-11-19,
  Docker 29.1.3]**
- When the memcg OOM killer takes a process that is not the container's PID 1, `docker inspect`
  still reads `.State.OOMKilled` true once the container exits: a `tail` reading `/dev/zero`,
  killed under a 512 MB cap. **[verified 2026-12-03, Docker 29.1.3, kernel 7.0.0-43]**

## R_resource_limits — Docker's limits on a herokuish build container

- `--cpus 2 --memory 2g` on a herokuish build container are real limits: mid-build, `docker
  inspect` read `mem=2147483648` and `nanocpus=2000000000`, and `docker stats` showed
  `146.3MiB / 2GiB`. **[verified 2026-09-11]**
- A Maven build under that cap peaked at 202 % CPU on a 4-core host, capped and using the cap.
  **[verified 2026-09-11]**
- Docker takes a `--memory` of `256m` as binary (MiB), and a bare number as bytes. **[src]**
- `docker start -a` forwards the signals its client receives to the container ("Attach
  STDOUT/STDERR and forward signals"). **[docs, Docker 29.1.3]**
- A namespace's init ignores a signal it has no handler for, `SIGTERM` included, when it comes from
  inside its namespace; from an ancestor namespace only `SIGKILL` and `SIGSTOP` reach it regardless
  (`pid_namespaces(7)`). So a forwarded `SIGTERM` leaves a `bash -c` PID 1 running. **[docs]**
- `timeout -k 10 1m /build` inside the build container ended a `bin/compile` that slept in the
  foreground with a second `sleep` in the background: herokuish logged `signal: terminated`, the
  container exited 124 by itself after 60 s, and no `sleep` outlived it. **[verified 2026-12-02,
  herokuish v0.11.28, coreutils of heroku-24]**
- herokuish's `/build` needs no more of Docker's default capabilities than `CHOWN`,
  `DAC_OVERRIDE`, `FOWNER`, `FSETID`, `KILL`, `SETUID` and `SETGID`: under `--cap-drop ALL` with
  those added back and `--security-opt no-new-privileges`, a Maven build and a Vaadin Gradle build,
  its frontend included, ran to the end, `bin/compile` as `herokuishuser` with `CapEff` 0, and
  `timeout` killed a hung one at its deadline. **[verified 2026-12-03, Docker 29.1.3, herokuish
  v0.11.28]**
- That Vaadin Gradle build peaked at 157 tasks, its cgroup's `pids.peak`. **[verified 2026-12-03,
  kernel 7.0.0-43]**
- Under Docker's default seccomp profile, `unshare -U true` in a container with every capability
  dropped fails: `unshare failed: Operation not permitted`. **[verified 2026-12-03, Docker
  29.1.3]**

## R_swap — Swap and Docker's containers, under the systemd cgroup driver

Docker 29.1.3, runc 1.4.0, systemd 259 and cgroup v2, as on Ubuntu 26.04 with Ubuntu's `docker.io`,
whose cgroup driver is systemd's.

- `docker run -m` without `--memory-swap` gives the container as much swap again:
  `HostConfig.MemorySwap` reads twice `Memory`, and the cgroup's `memory.swap.max` equals its
  `memory.max`, on a host with no swap too, where it lies idle until the host gets some.
  **[verified 2026-12-04, v-herd.app's 18 app containers]**
- On a host with swap, a `tail /dev/zero` under `-m 128m` alone filled its 128 MB of swap,
  `memory.swap.peak` 133988352, before the OOM kill, 2.4 s after `docker run`; under
  `--memory-swap 128m` as well, it was killed with no swap in 0.5 s. **[verified 2026-12-04, the
  testbed]**
- A container's swap limit lives in two places: the cgroup's `memory.swap.max`, which runc writes,
  and its scope unit's `MemorySwapMax`, which systemd writes back into the cgroup at every
  `systemctl daemon-reload`. runc hands systemd no limit of 0. `--memory-swap` equal to `--memory`
  starts the container at `memory.swap.max` 0 with `MemorySwapMax` `infinity`, and the next reload
  lifts it to `max`, unlimited. `docker update` to equal values writes 0 and leaves `MemorySwapMax`
  as it was, which the next reload restores; a non-zero swap limit reaches both. **[verified
  2026-12-04, the testbed]**
- `cgroup-parent` in `daemon.json`, a slice under the systemd driver, places a container in that
  slice at each start, its `HostConfig.CgroupParent` left empty: after `systemctl restart docker`,
  every running container, `int_traefik` included, was in `shepherd.slice`, and so was a build's.
  **[verified 2026-12-04, the testbed]**
- A slice with `MemorySwapMax=0` keeps its `memory.swap.max` at 0 across reloads, and nothing under
  it swaps: the same `tail /dev/zero` under `-m 128m` alone, its own `memory.swap.max` 134217728,
  was killed with `memory.swap.peak` 0 in 0.7 s. **[verified 2026-12-04, the testbed]**
- A fast buffered write of a large file fills a small container's memory with page cache that can't
  be freed until it is written back: in an uncapped 256 MB container with no swap, `dd` of 1100 MB
  was killed at 673 MB, its own page-cache allocation invoking the OOM killer (`GFP_WRITE`); in an
  app's container, the killer took the JVM, and Docker restarted the app. **[verified 2026-12-17,
  kernel 7.0, the testbed]**
- A slice that a container's scope brought up stays active once empty and its unit file gone, its
  cgroup with it, until `systemctl stop` or a reboot. **[verified 2026-12-04, the testbed]**
- `mkswap --file --size 4G` makes the file 0600 and allocates it in full; `swapon` takes it on ext4.
  **[verified 2026-12-04, util-linux 2.41.3, the testbed]**

## R_nested_podman — Rootless podman inside a Docker container, without the socket

The trials ran podman 5.4.2 from Debian 13's archive, in an image on `shepherd-jenkins`
(`jenkins/jenkins:lts-jdk21`), as uid 1000 in a container from it with no Docker socket and no
added capability, on the testbed's Docker 29.1.3 and kernel 7.0.0-43 of Ubuntu 26.04.

- Under Docker's default seccomp profile, podman cannot create its user namespace: `cannot clone:
  Operation not permitted`. `seccomp=unconfined` lets it. **[verified 2026-12-02, Docker 29.1.3]**
- Ubuntu 26.04 sets `kernel.apparmor_restrict_unprivileged_userns=1` and ships profiles for
  `podman` and `crun`, each `flags=(unconfined)` with `userns,`, attached by path. In a container
  run with AppArmor `unconfined`, they attached to the container's own `/usr/bin/podman` and
  `/usr/bin/crun`: its processes read `podman (unconfined)` and `crun (unconfined)`, and no
  namespace creation was transitioned. **[verified 2026-12-02, Ubuntu 26.04]**
- On the VM's previous boot, in the same setup, a podman process ran as `unconfined` and was moved
  into the `unprivileged_userns` profile as it created its namespace (the kernel logged
  `userns_create … target="unprivileged_userns"`). Why it missed the `podman` profile then is not
  known. **[verified 2026-12-02, Ubuntu 26.04]**
- A profile of the same shape as Ubuntu's, loaded on the host and named with `--security-opt
  apparmor=<name>`, covers every process in the container whatever its path, and the trials' runs
  under it went through. **[verified 2026-12-02, Ubuntu 26.04]**
- Under `docker-default`, podman's native overlay mount is refused: `mount
  …/storage/overlay … permission denied`. **[verified 2026-12-02, Docker 29.1.3]**
- After that refusal, containers/storage writes `true` to `.has-mount-program` in its overlay
  directory and mounts through `fuse-overlayfs` from then on, after the cause is gone too; `podman
  system reset` clears it. Without `/dev/fuse` that fails as `fuse-overlayfs: cannot mount`.
  **[verified 2026-12-02, podman 5.4.2]**
- Debian's `newuidmap` is setuid root, and in the container it fails to write a multi-range map:
  `write to uid_map failed: Operation not permitted`. With the setuid bit dropped and file
  capabilities in its place, `cap_setuid=ep` on `newuidmap` and `cap_setgid=ep` on `newgidmap`, the
  map is written: `0 1000 1`, `1 100000 65536`. **[verified 2026-12-02, uidmap 1:4.17.4-2+deb13u1]**
- Why the setuid form fails: the kernel wants the writer to hold `CAP_SYS_ADMIN` over the new
  namespace, which a euid-0 writer without it in the container lacks, and which the namespace's
  owner, the caller's own uid, has. **[unverified]**
- Docker masks parts of `/proc` and mounts `/proc/sys` read-only, so crun cannot mount a fresh
  procfs for the nested container (`mount proc to proc: Operation not permitted`); with podman's
  default sysctls it fails first, on the read-only `/proc/sys/net/ipv4/ping_group_range`.
  `--security-opt systempaths=unconfined` on the outer container lifts both, and the nested
  container gets its own PID namespace. **[verified 2026-12-02, Docker 29.1.3, podman 5.4.2]**
- pasta needs `/dev/net/tun` in the outer container: `Failed to open() /dev/net/tun`.
  **[verified 2026-12-02, podman 5.4.2]**
- Docker mounts `/sys/fs/cgroup` read-only in an unprivileged container, and podman under the
  `cgroupfs` manager then ignores `--memory` and `--cpus` without a warning: under `--memory 256m
  --cpus 1` the nested container read `memory.max` `max` and `cpu.max` `max 100000`, and a 600 MB
  allocation survived. **[verified 2026-12-02, Docker 29.1.3, podman 5.4.2]**
- With the outer container capped at 1 GB, a 1.5 GB allocation in the nested container was killed
  (`tail`, 760 MB resident), and Jenkins' JVM beside it (280 MB) lived; `docker inspect` and
  `podman inspect` both read `OOMKilled=true`, podman's not from the container's own kill (next
  bullet). **[verified 2026-12-02, Docker 29.1.3, podman 5.4.2]**
- podman's `OOMKilled` there is not the nested container's own: once the outer container's cgroup
  had seen an OOM kill, a nested container that ran `true` and exited 0 read `OOMKilled=true`. The
  nested processes stay in the outer container's cgroup, whose `memory.events` reads, at
  `/sys/fs/cgroup/memory.events` inside the outer container, an `oom_kill` that only grows: by six
  for one overrun and by seven for the next. **[verified 2026-12-02, podman 5.4.2]**
- With twenty nested processes holding 250 MB each at `oom_score_adj` 1000 under a 4096 MB cap on
  the outer container, the memcg OOM killer took six of them, every one at adj 1000 and uid 132766,
  and not Jenkins' JVM beside them at 497 MB resident, adj 0 and `oom_score` 707. Twenty such
  processes that each read their 250 MB and exited at once were never all resident together, and
  nothing was killed. **[verified 2026-12-02, kernel 7.0.0-43]**
- `podman run --oom-score-adj 1000` reaches the nested container's processes
  (`/proc/self/oom_score_adj` read 1000), raised without privilege. **[verified 2026-12-02, podman
  5.4.2]**
- A nested container's traffic leaves through the outer container's network namespace: inside a
  container on a user-defined network, it resolved another container on that network by name,
  through Docker's DNS, and reached it (HTTP 200). A container on Docker's default bridge reached
  neither its name nor its address. **[verified 2026-12-02, Docker 29.1.3, podman 5.4.2]**
- podman 5.4 maps `host.containers.internal` to 169.254.1.2, which pasta translates to the outer
  namespace's own address, so a nested container reached a port the outer container listens on.
  `pasta_options = ["--map-guest-addr", "none"]` under `[network]` in `containers.conf` drops the
  entry and the route. The outer container's address and its 127.0.0.1 were unreachable either
  way. **[verified 2026-12-02, podman 5.4.2]**
- So set up inside `int_jenkins`, a build reached `int_shepherd:8080` and `int_traefik:8080` by
  name on `admin.int`, but not `int_jenkins:8080` by name, nor an app's container on its own
  network. **[verified 2026-12-02, podman 5.4.2]**
- Rootless podman writes no firewall rules on the host: `nft -s list ruleset` was the same before
  and after a nested run. **[verified 2026-12-02, Ubuntu 26.04]**
- On a host, rather than nested, Ubuntu 26.04's `user@.service` delegates the `cpu`, `memory` and
  `pids` controllers to a user's systemd instance, which rootless podman puts a container's cgroup
  under. **[verified 2026-12-02, the dev box's 26.04; podman applying `--memory` there unverified]**
- herokuish's `/build` runs in a nested rootless container: `testbed/hello-maven` built on
  heroku-buildpack-java v84 in 50 s cold and 21 s warm on a podman volume as its cache, where the
  same build under Docker took 43 s cold. **[verified 2026-12-02, herokuish v0.11.28]**
- A rootless podman volume is a directory under the user's storage root,
  `$HOME/.local/share/containers/storage/volumes/<name>/_data`. A herokuish cache in one is owned
  on the host by the subuid `herokuishuser` (32767) maps to: 132766, with the range starting at
  100000. The directories are 0755, so the user itself cannot delete in them without `podman
  unshare`. **[verified 2026-12-02, podman 5.4.2, herokuish v0.11.28]**
- `podman volume rm` refuses a volume a container is using (`volume is being used`, exit 2), as
  `docker volume rm` does, and removes it once the container is gone. **[verified 2026-12-02,
  podman 5.4.2]**
- The herokuish image takes 1.06 GB in podman's store. **[verified 2026-12-02, herokuish
  v0.11.28]**
- Rootless `podman cp <container>:/app -` writes every entry's owner as `0/0`, where a `tar -c`
  run inside the container keeps `32767/32767`. **[verified 2026-12-02, podman on the dev box, an
  `ubuntu:26.04` container]**
- `tar -c -C / app` run inside that build container writes every entry as `herokuishuser`
  (32767); the tar, unpacked by `tar -x -C / app` as root in a container from the run image and
  committed, gives an image whose app answers on `$PORT`, with `/start` still root's.
  **[verified 2026-12-02, herokuish v0.11.28]**
- podman pulls a reference with both a tag and a digest,
  `docker.io/gliderlabs/herokuish:latest-24@sha256:…`, by the digest, and `podman image exists`
  and `podman create` find it by that same reference; it lists with the tag `<none>`.
  **[verified 2026-12-02, podman 5.4.2]**
- Debian 13's `/etc/containers/registries.conf` names no `unqualified-search-registries`, and its
  `shortnames.conf` has no alias for `gliderlabs/herokuish`, so that short name has nowhere to
  resolve. **[verified 2026-12-02, by reading the files in `shepherd-jenkins`; the refusal itself
  unverified]**
- With `XDG_RUNTIME_DIR` unset, rootless podman keeps its run state under `/tmp`
  (`/tmp/storage-run-1000`, `/tmp/podman-run-1000`). A host's reboot restarts a container rather
  than recreating it, so that state survived, and podman then refused every command: `current
  system boot ID differs from cached boot ID; an unhandled reboot has occurred`. **[verified
  2026-12-02, podman 5.4.2, Docker 29.1.3]**
- podman keeps the storage run root it first ran with in its database under the graph root: with
  `XDG_RUNTIME_DIR` then set, libpod's state moved there but the run root stayed in `/tmp` until
  `podman system reset`, after which it was `$XDG_RUNTIME_DIR/containers`. **[verified 2026-12-02,
  podman 5.4.2]**
- Docker's `--tmpfs` takes `uid=`, `gid=` and `mode=`, and mounts `noexec,nosuid,nodev`; podman's
  run state works there, and a build after a reboot passed. **[verified 2026-12-02, Docker 29.1.3,
  podman 5.4.2]**
- A build Jenkins aborts mid-`podman start -ai` leaves no nested container, conmon, pasta or build
  process: gone within seconds of the abort. **[verified 2026-12-02, Jenkins LTS, podman 5.4.2]**
- Rootless podman's pause process, started by a Jenkins build's first `podman`, was gone after that
  build, as Jenkins' end-of-build process killer would take it; one started by `docker exec` lived
  on. The next builds ran, starting another. **[verified 2026-12-02; the killer as the cause
  inferred]**
- `docker update --memory --memory-swap --cpus` caps a running container in place, and the cap
  survives the container's restart, a host reboot included. **[verified 2026-12-02, Docker 29.1.3]**
- `--security-opt systempaths=unconfined` shows in `docker inspect` as empty `MaskedPaths` and
  `ReadonlyPaths`, not in `SecurityOpt`. **[verified 2026-12-02, Docker 29.1.3]**
- `podman system prune --all --volumes --force` removes every unused named volume and every unused
  image, one pulled by digest included. **[verified 2026-12-02, podman 5.4.2]**
- `docker system prune -f` removes a stopped Compose service's container, `int_jenkins` included;
  `docker compose up -d` recreates it. **[verified 2026-12-02, Docker 29.1.3]**
- podman filters a nested container with its own seccomp profile when the outer container runs
  `seccomp=unconfined`: `podman info` reads `seccompEnabled` true and
  `/usr/share/containers/seccomp.json`, and every process of a build, container root's and
  `herokuishuser`'s, read `Seccomp: 2` with one filter. pasta installs a filter of its own; tini,
  Jenkins' JVM, the build step's shell, podman and conmon read `Seccomp: 0`. **[verified
  2026-12-03, podman 5.4.2, crun 1.21, golang-github-containers-common 0.62.2]**
- Rootless podman applies no AppArmor profile there (`apparmorEnabled` false). Under an outer
  profile that is `flags=(unconfined)`, a build's processes read `crun (unconfined)` and podman's
  `podman (unconfined)`, Ubuntu's host profiles attached by path; under an enforcing outer profile
  whose `file,` rule allows exec, every process, the build's included, stayed in it.
  **[verified 2026-12-03, Ubuntu 26.04, AppArmor 5.0.2]**
- containers-common's `seccomp.json` and Docker's default profile both refuse `bpf` and
  `perf_event_open` without the capability, and `add_key`, `request_key`, `userfaultfd` and
  `kexec_load` outright. containers' allows without condition what Docker's allows only with
  `CAP_SYS_ADMIN`, or never: `clone`, `clone3` and `unshare` with namespace flags, `setns`,
  `mount`, `umount2`, the new mount API (`fsopen`, `fsconfig`, `fsmount`, `fspick`, `move_mount`,
  `open_tree`, `mount_setattr`), `pivot_root`, `keyctl`, `syslog`, `reboot`. Its default answer is
  `ENOSYS`, Docker's `EPERM`. **[src: Debian's golang-github-containers-common 0.62.2; Ubuntu's
  docker.io-app 29.1.3 source, `engine/vendor/github.com/moby/profiles/seccomp/default.json`]**
- Docker's AppArmor profile, `docker-default`, is a Go template in the same source,
  `engine/vendor/github.com/moby/profiles/apparmor/template.go`: `file`, `network` and
  `capability` allowed, `mount` denied, writes refused under `/proc` but for `/proc/<pid>/` and
  `/proc/sys/kernel/shm*`, and under `/sys` but for `/sys/fs/cgroup`. **[src: docker.io-app
  29.1.3]**
- With `int_jenkins` under Docker's default profile, its default action turned to `SCMP_ACT_LOG`,
  a build under Jenkins logged eleven syscalls beyond the profile, all from podman, crun and pasta:
  `clone` with namespace flags, `unshare`, `setns`, `mount`, `umount2`, `mount_setattr`,
  `move_mount`, `open_tree`, `pivot_root`, `sethostname`, `keyctl`. Jenkins, git, the build step
  and the build's Maven logged none. **[verified 2026-12-03, Docker 29.1.3, podman 5.4.2, crun
  1.21]**
- crun makes a session keyring per container and fails the container when `keyctl` is refused
  with `EPERM`: `crun: create keyring …: Operation not permitted`. `keyring = false` under
  `[containers]` in `containers.conf` skips the keyring, and the build passes. **[verified
  2026-12-03, crun 1.21, podman 5.4.2]**
- Docker's profile with the first ten of those syscalls allowed, `keyctl` still refused and the
  keyring off, passed `testbed/hello-maven`'s build and `vaadin-boot-example-gradle`'s, Gradle and
  Vaadin's frontend build included. **[verified 2026-12-03, Docker 29.1.3, podman 5.4.2]**
- Under `docker-default`'s `/proc` rules, crun cannot set podman's default sysctl in the nested
  container's own procfs: `open /proc/sys/net/ipv4/ping_group_range: Permission denied`.
  `default_sysctls = []` under `[containers]` drops it. **[verified 2026-12-03, podman 5.4.2]**
- An AppArmor `deny` rule refuses without an audit record: that refused sysctl left none.
  **[verified 2026-12-03, AppArmor 5.0.2]**
- One build's mounts, as `audit mount` logged them: podman binds its store's `overlay/` onto itself
  as private, mounts each container's root as `overlay` on `overlay/<id>/merged/` and its
  `/dev/shm` as a tmpfs on `overlay-containers/<id>/userdata/shm/`, binds
  `$XDG_RUNTIME_DIR/netns/` onto itself as rshared and the network namespace onto
  `netns/netns-<uuid>`; crun makes `/` rprivate, mounts `proc`, `sysfs`, `tmpfs`, `devpts`,
  `mqueue` and `cgroup2` under the container's root, binds, moves and remounts there, and
  `pivot_root`s into it; pasta makes `/` runbindable, mounts a read-only tmpfs on `/tmp` and
  `pivot_root`s into it. Nothing else. **[verified 2026-12-03, podman 5.4.2, crun 1.21]**
- crun mounts `cgroup2` with `MS_REC` among its flags, `0x20400e`, which the audit record leaves
  out (`flags="rw, nosuid, nodev, noexec, relatime"`). The first mount fails with `EBUSY`; crun
  then mounts a tmpfs there, remounts it, and mounts `cgroup2` again, which must succeed.
  **[verified 2026-12-03, crun 1.21, kernel 7.0.0-43]**
- AppArmor has no mount option for `MS_REC` but inside `rbind` and the `r…` propagation types, so
  a rule naming a type or options refuses a new mount that carries it (`failed flags match`), even
  `mount fstype=cgroup2 -> PATH,`; `mount -> PATH,` allows it. **[verified 2026-12-03, AppArmor
  5.0.2]**
- `apparmor_parser` refuses a variable as `pivot_root`'s target (`syntax error, unexpected
  TOK_SET_VAR`), where a mount rule takes one. **[verified 2026-12-03, AppArmor 5.0.2]**
- util-linux's `mount` uses the new mount API, which Docker's profile refuses without
  `CAP_SYS_ADMIN`, and reports that as `permission denied`; `LIBMOUNT_FORCE_MOUNT2=always` makes
  it call `mount(2)`. **[verified 2026-12-03, Debian 13's util-linux]**

## R_buildkit_flags — What BuildKit makes of `docker build`'s resource flags

- BuildKit ignores `docker build -m`: a `RUN` built with `-m 512m` saw `memory.max` = `max`.
  **[verified 2026-11-19, Docker 29.1.3 with Ubuntu's docker-buildx]**
- BuildKit ignores `--cpu-period` and `--cpu-quota` too, which v2's `shepherd-build` passes beside
  `-m`: under a 50 % quota a `RUN` saw `cpu.max` = `max 100000`, where `docker run` with the same
  flags gives `50000 100000`. **[verified 2026-11-19, Docker 29.1.3 with Ubuntu's docker-buildx]**
- Without the `docker-buildx` package, Ubuntu's `docker.io` builds with the deprecated legacy
  builder, which rejects `--progress`. **[verified 2026-11-19, Docker 29.1.3]**
- On 5678912.xyz, `/var/cache/shepherd/docker`, where v2's `shepherd-build` exports each project's
  layer cache, held 4 KB, while BuildKit's own build cache held 3.2 GB. **[verified 2026-11-19]**

## R_dockerfile_cache — BuildKit's caches for a Dockerfile build

- `RUN --mount=type=cache,target=…` keeps a directory across builds, surviving changes that
  invalidate every layer
  ([reference](https://docs.docker.com/reference/dockerfile/#run---mounttypecache)). **[docs]**
- A cache mount's `id` defaults to its `target`, so unkeyed mounts from every Dockerfile on the box
  resolve to one directory unless each Dockerfile opts into its own `id=`; since the app writes that
  `id`, keying is the app's cooperation, never a boundary. **[docs]**
- A cache mount's contents are part of no cache key: it is mutable state, writable by every build
  that mounts it, and the reference warns that "your build should work with any contents of the
  cache directory as another build may overwrite the files". **[docs]**
- `sharing=locked` makes concurrent builds take turns on one mount; it serializes writers and says
  nothing about what a writer leaves behind. **[docs]**
- `--cache-to type=local,dest=<dir>,mode=max` and `--cache-from type=local,src=<dir>` sit on the
  build command, not in the repo, so the app cannot name another project's cache
  ([background](https://mvysny.github.io/docker-build-cache/)). **[unverified]**
- They carry the layer cache only; what a `RUN --mount=type=cache` holds stays outside them.
  **[unverified]**
- `type=local` cache export needs `docker build` to go through buildx, which Docker Engine 23 and
  later does by default; `R_buildkit_flags` has what Ubuntu's `docker.io` does without
  `docker-buildx`. **[unverified]**
- buildkitd runs its own GC, independent of any prune cron; its defaults are reported to evict
  unused entries after roughly 48 h, so a cache mount is not a durable store
  ([report](https://www.loopwerk.io/articles/2026/docker-buildkit-cache-coolify/)). **[unverified]**
- A buildx builder on the `docker-container` driver needs `--load` or `--output` to land the image
  in the daemon; only the default `docker` driver builder puts it there without either.
  **[unverified]**

## R_maven_gradle_cache — What Maven and Gradle do with a dependency cache that two builds share

- Maven has no locking on its local repository: two builds writing one repository at once fail with
  random errors and can corrupt it; Gradle writes lock files instead, and the second build times out
  waiting on them. Seen on this farm's predecessor, [shepherd issue
  #3](https://github.com/mvysny/shepherd/issues/3). **[unverified]**
- Maven checks an artifact's checksum when it downloads it, and never again: an artifact already in
  the local repository is used as it is. `dependency:purge-local-repository` is the manual escape
  hatch. **[unverified]**
- `mvn install`, and a multi-module build, put the project's own artifacts into the local
  repository, where a later build of another project with the same coordinates resolves them.
  **[unverified]**
- Gradle's module store is content-addressed (`caches/modules-2/files-2.1/…/<sha1>/…`), so a swapped
  artifact is harder there. **[unverified]**
- A shared `GRADLE_USER_HOME` also shares `init.d/`, whose init scripts run in every later Gradle
  build, and `wrapper/dists/`, whose downloads are verified only when the wrapper sets
  `distributionSha256Sum`. **[unverified]**

## R_pack — pack (Cloud Native Buildpacks)

- `heroku/builder:24` is Heroku's CNB builder, and `pack build <image> --builder heroku/builder:24
  --path <dir> --default-process web` is a whole invocation. **[src]**
- `pack build` names buildpacks with `-b`/`--buildpack`, and takes `--buildpack-registry`,
  `--cache`, `--cache-image`, `--volume`, `--env`, `--env-file`, `--extension`, `--network`,
  `--platform`, `--pull-policy`, `--run-image`, `--previous-image`, `--clear-cache`,
  `--trust-builder`, `--uid`/`--gid` and `--workspace`, among others. **[src]**
- pack keeps its build cache in a volume it names itself,
  `pack-cache-<sanitized image ref>-<sha256[:6]>.build`, unless `--cache` says otherwise.
  **[unverified]**
- Heroku's CNB Maven buildpack creates a `CachedLayerDefinition` named `repository`, points
  `-Dmaven.repo.local` at it and restores it with `KeepLayer`. **[src, heroku/buildpacks-jvm]**
- Paketo's Java buildpack does not cache Maven dependencies between builds and documents
  bind-mounting `$HOME/.m2` instead, so a Maven cache is a property of Heroku's buildpack, not of
  CNB. **[docs]**
- pack v0.40.11, of 2026-11-13, has no memory or CPU flag on `pack build`
  ([`internal/commands/build.go`](https://github.com/buildpacks/pack/blob/v0.40.11/internal/commands/build.go)).
  **[src]**
- pack trusts `heroku/builder:24` by default, and for a trusted builder runs the lifecycle's
  `creator`, every phase in one container with the Docker socket; with `--trust-builder=false` it
  runs the five phases, the socket only in the analyzer, the restorer and the exporter
  ([`internal/builder/trusted_builder.go`](https://github.com/buildpacks/pack/blob/v0.40.11/internal/builder/trusted_builder.go),
  [`internal/build/lifecycle_execution.go`](https://github.com/buildpacks/pack/blob/v0.40.11/internal/build/lifecycle_execution.go)).
  **[src]**
- `--cache` takes the build cache and the launch cache as separate volumes, each named or random.
  **[docs — `pack build --help`, v0.40.11]**
- mise installs pack through its aqua backend, `aqua:buildpacks/pack`, as one static binary.
  **[verified 2026-12-01, pack 0.40.11]**
- On Docker 29.1.3's containerd image store, `pack build` with `heroku/builder:24` failed before
  building, trusted or not: "failed to fetch base layers: open /tmp/imgutil.local.image…/blobs/…:
  no such file or directory", the missing blob the builder's config. It warns that a daemon on the
  containerd store "may be significantly degraded"
  ([pack#2272](https://github.com/buildpacks/pack/issues/2272)). **[verified 2026-12-01, pack
  0.40.11, Docker 29.1.3]**
- The cause is Docker's export: `docker save heroku/builder:24` writes three blobs and no layers,
  and `docker save --platform linux/amd64` refuses, "does not provide the specified platform",
  although containers from the image run; `heroku/heroku:24` exports whole. The builder, pulled by
  its amd64 manifest's digest, exported two blobs. **[verified 2026-12-01, Docker 29.1.3,
  containerd image store]**

## R_cnb_lifecycle — The CNB lifecycle's phases, run without `pack`

- `heroku/builder:24` was `sha256:94ae7a754284…` on 2026-12-01: lifecycle 0.21.30, 402 MB as
  pulled, its user `heroku` with `CNB_USER_ID` and `CNB_GROUP_ID` 1000, and its run image
  `docker.io/heroku/heroku:24`, named in `/cnb/run.toml`. **[verified 2026-12-01]**
- Its order puts the group with `heroku/java` 7.0.19 ahead of the Node.js-only group; `heroku/java`
  is `heroku/jvm` with `heroku/maven`, or with `heroku/gradle`. **[verified 2026-12-01,
  `/cnb/order.toml`]**
- Each phase is its own binary in `/cnb/lifecycle`. The analyzer, the restorer and the exporter
  take `-daemon`, to read and write images through the Docker socket, or `-layout` with
  `-layout-dir`, an OCI layout on disk instead. **[verified 2026-12-01, `-help` of lifecycle
  0.21.30]**
- Run as five `docker run`s from the builder image with `CNB_PLATFORM_API=0.14`, sharing
  `/layers`, `/workspace` and `/platform` as volumes, the phases built `testbed/hello-maven` into
  Docker: the analyzer and the exporter as root with the socket and `-daemon`, the detector and the
  builder as uid 1000 without it, the restorer as root with the cache directory. **[verified
  2026-12-01, lifecycle 0.21.30, Docker 29.1.3 on the containerd image store]**
- The builder phase alone runs the buildpacks' build, and with it Maven or Gradle, so a
  `--memory` on its container caps the build: 470 MB peak for hello-maven, 984 MB for
  vaadin-boot-example-maven. **[verified 2026-12-01, lifecycle 0.21.30]**
- `heroku/maven` reads `MAVEN_CUSTOM_GOALS` and `MAVEN_CUSTOM_OPTS` from the platform's env dir: it
  ran `mvn -DskipTests '-Dtestbed.marker=dotenv' clean package`. **[verified 2026-12-01,
  heroku/maven 7.0.19]**
- `heroku/gradle` reads `GRADLE_TASK` from the env dir but hands it to `./gradlew` as one argument:
  `clean installDist -Pvaadin.productionMode` failed as "Task … not found". **[verified 2026-12-01,
  heroku/gradle 7.0.19]**
- `heroku/gradle` runs `GRADLE_TASK` if set; else `stage` if `./gradlew --quiet tasks` lists one;
  else `build`, `installDist` or `shadowJar` for Spring Boot, Quarkus, Ratpack or Micronaut, read
  off the dependency report; else it fails
  ([`main.rs`](https://github.com/heroku/buildpacks-jvm/blob/main/buildpacks/gradle/src/main.rs)).
  **[src]**
- `gradlew tasks` without `--all` lists only tasks with a group, so a `stage` task without one
  failed the build: "your project does not contain a 'stage' task". With `group = "build"` it ran.
  **[verified 2026-12-01, heroku/gradle 7.0.19]**
- `GRADLE_TASK` is the one variable `heroku/gradle` documents, its default task `stage`; `heroku/maven`
  documents `MAVEN_SETTINGS_PATH`, `MAVEN_SETTINGS_URL`, `MAVEN_CUSTOM_OPTS`, `MAVEN_CUSTOM_GOALS`
  and `MAVEN_JAVA_OPTS`. **[docs — the buildpacks' READMEs in heroku/buildpacks-jvm, 2026-12-01]**
- Both declare `clear-env = true` in their `buildpack.toml`, so the lifecycle copies nothing from
  the env dir into their environment; they read the variables they document themselves.
  **[verified 2026-12-01, heroku/builder:24]**
- The lifecycle passes a buildpack nothing of its own environment but `CNB_STACK_ID`, `HOSTNAME`,
  `HOME` and the proxy variables
  ([`env/build.go` at v0.21.30](https://github.com/buildpacks/lifecycle/blob/v0.21.30/env/build.go)).
  **[src]**
- So a variable reaches Maven or Gradle only if its buildpack reads it by name:
  `ORG_GRADLE_PROJECT_vaadin.productionMode=true`, in the env dir or as `--env-file` on the builder
  phase's container, left karibu-helloworld-application a development-mode build that ran at
  280 MiB. **[verified 2026-12-01, heroku/gradle 7.0.19]**
- The image is the run image, a layer per buildpack layer marked for launch, the launcher and the
  app: for hello-maven `openjdk` 222 MB, `runtime` 2.8 MB, `maven` 12 MB (no wrapper, so Maven
  ships), the launcher 3.5 MB and the app 131 kB. Its entrypoint is `/cnb/process/web`, its user
  `heroku`. **[verified 2026-12-01, heroku/jvm 7.0.19]**
- Two apps on the same JDK share its layer: hello-maven's and vaadin-boot-example-maven's
  `openjdk` layer had one digest, so Docker stores it once. vaadin-boot-example-maven's own layer
  was 85 MB. **[verified 2026-12-01, heroku/jvm 7.0.19]**
- The launcher execs the process: the app's `java` is the container's only process, as uid 1000,
  and `docker stop` ended it in 673 ms. **[verified 2026-12-01, lifecycle 0.21.30]**
- The exporter keeps `heroku/jvm:openjdk`, `heroku/maven:maven` and `heroku/maven:repository` in
  the cache directory. **[verified 2026-12-01, heroku/jvm 7.0.19]**
- A rebuild whose every layer is reused, exported with `-daemon` and no launch cache, fails: the
  exporter reads the previous image back through `/images/get`, and Docker answers "singleton
  connection already in use". **[verified 2026-12-01, lifecycle 0.21.30, Docker 29.1.3 on the
  containerd image store]**
- With a launch cache, `-launch-cache` on the analyzer and the exporter, the same rebuild exports.
  **[verified 2026-12-01, lifecycle 0.21.30, Docker 29.1.3 on the containerd image store]**
- Left to pick the run image from `/cnb/run.toml`, which lists a mirror on `public.ecr.aws`, the
  analyzer spent 16.7 s in "Parsing inputs" and 8 ms analysing; given `-run-image`, it finished in
  1 s. **[verified 2026-12-01, lifecycle 0.21.30]**
- The exporter's daemon write takes about 17 s for hello-maven's image, unchanged or not: the
  exporter took 20 s, of which "Saving" was 17. **[verified 2026-12-01, lifecycle 0.21.30, Docker
  29.1.3 on the containerd image store]**
- Wall-clock times on the testbed (4 vCPU, the builder phase at 2 CPUs and 3 GB), cold then warm:
  hello-maven 89 s, then 32 s with the build phase 8 s; vaadin-boot-example-maven 110 s cold, its
  build phase 65 s; karibu-helloworld-application, in development mode, 187 s, then 67 s.
  **[verified 2026-12-01, lifecycle 0.21.30, heroku/jvm 7.0.19]**

## R_nixpacks_railpack — nixpacks and railpack

- Both are Railway's. **[docs]**
- nixpacks' default cache identifier is a hash of the absolute build-directory path. **[docs]**
- So a nixpacks build run from a fresh temporary directory each time, as `mktemp -d` gives, starts
  cache-cold unless `--cache-key` is passed. **[unverified]**
- railpack builds through a long-running privileged `moby/buildkit` container, reached with
  `BUILDKIT_HOST='docker-container://buildkit'`. **[docs]**
- railpack's `--cache-key` is documented as "unique id to prefix to cache keys". **[docs]**
- So without it, railpack's cache keys are unprefixed and shared box-wide. **[unverified]**
- Railpack's Java support detects `pom.xml` or `gradlew`, defaults to JDK 21, and caches `~/.gradle`
  and `.m2/repository`. **[docs]**

## R_bridge — What a Docker bridge network does and does not buy

- "Using a user-defined network provides a scoped network in which only containers attached to that
  network are able to communicate"; containers on two different user-defined bridges have no route
  to each other ([bridge driver](https://docs.docker.com/engine/network/drivers/bridge/)).
  **[docs]**
- A bridge lives in the host's root network namespace, so container-to-container packets traverse
  the host's `FORWARD` chain, which is where Docker implements inter-network isolation
  (`DOCKER-ISOLATION-STAGE-1/2`) and the `icc` setting
  ([packet filtering](https://docs.docker.com/engine/network/packet-filtering-firewalls/)).
  **[docs]**
- Two app containers on Docker's default bridge reached each other's unpublished port 5000 by IP
  with 200; each moved onto a user-defined bridge of its own, neither reached the other, while each
  still reached itself. **[verified 2026-09-11]**
- Between two bridges, packets are dropped rather than refused: from a container on the default
  bridge, an app's IP:5000 on another bridge timed out at 6 s, while the container's own gateway on
  :22 refused at once. **[verified 2026-09-11]**
- One shared network made with `docker network create -o
  com.docker.network.bridge.enable_icc=false` isolates its containers from each other as well as one
  network per app does: app to app failed both ways, on one subnet instead of one per app.
  **[verified 2026-09-11]**
- On that `enable_icc=false` network, a reverse proxy running on the host, not in a container,
  still reached both apps and served 200. **[verified 2026-09-11]**
- "Containers on the default bridge network can only access each other by IP addresses, unless you
  use the `--link` option, which is considered legacy"
  ([legacy links](https://docs.docker.com/engine/network/links/)). **[docs]**
- On a user-defined bridge, a container's network alias resolves through Docker's embedded DNS from
  the same network only: from another network the name does not resolve (`could not translate host
  name … Temporary failure in name resolution`). **[verified 2026-09-11, postgres:18.4]**
- A legacy `--link` on a user-defined bridge is accepted without a warning and recorded
  network-scoped — `HostConfig.Links` stays `null` while `NetworkSettings.Networks[<net>].Links`
  carries it — and is redundant: a container with no link reached the same database by its alias.
  **[verified 2026-09-11, postgres:18.4]**
- A build container on an `--internal` network has no egress, so its dependency downloads fail.
  **[unverified]**
- Every container keeps a route to its bridge gateway, which is the host, so from inside any app
  container a host service bound to `0.0.0.0` answered (200) and one bound to `127.0.0.1` did not,
  whichever network the container was on. **[verified 2026-09-11]**
- A reverse proxy listening on the host is reachable from inside every app container, by gateway IP
  and by the box's LAN IP, so an app reaches any other app through it by sending that app's `Host:`
  header (200). **[verified 2026-09-11]**
- An app container's outbound HTTPS is open: `https://repo.maven.apache.org/` answered 200.
  **[verified 2026-09-11]**
- A cloud VPS answers on `169.254.169.254`, its metadata address, which every app container can
  then reach; the 2026-09-11 probe ran on a KVM VM with no metadata service, so it could not show
  this. **[unverified]**
- Re-run with one network per app: from an app's container, another app's name did not resolve and
  its IP timed out at 6 s, and so did the admin's on its own network; at its gateway, a host server
  on `0.0.0.0` answered 200, one on `127.0.0.1` refused, and sshd answered with its banner.
  **[verified 2026-12-02, Docker 29.1.3, Ubuntu 26.04]**
- A container re-created from its definition loses the networks that `docker network connect`
  attached to it. **[unverified]**
- "Docker and ufw use firewall rules in ways that make them incompatible with each other": traffic
  to a published port "gets diverted before it goes through the ufw firewall settings"
  ([packet filtering](https://docs.docker.com/engine/network/packet-filtering-firewalls/)).
  **[docs, read 2026-12-01]**
- Under Docker's nftables firewall backend there is no `DOCKER-USER` chain for an operator's own
  rules; the packet-filtering page does not say either way. **[unverified]**

## R_address_pools — Docker's address pools: the ceiling, and how it is lifted

- A bridge network draws its subnet from Docker's local-scope pools: `172.17.0.0/12` at size 16,
  then `192.168.0.0/16` at size 20. **[verified 2026-09-11 on Docker 29.1.3, Ubuntu's `docker.io`,
  with `daemon.json` absent]**
- The allocator walks them in order: 14 × `/16` out of the first (`172.18` … `172.31`; `172.17` is
  `docker0`'s), then `/20`s out of the second. **[verified 2026-09-11 on Docker 29.1.3, Ubuntu's
  `docker.io`, with `daemon.json` absent]**
- On a stock daemon 29 user-defined networks succeed and the 30th fails with `all predefined address
  pools have been fully subnetted`, so one network per app walls a stock box at 29 apps.
  **[verified 2026-09-11 on Docker 29.1.3, Ubuntu's `docker.io`, with `daemon.json` absent]**
- Docker skips a pool subnet that overlaps an existing host route: on a host on
  `192.168.122.0/24`, allocation went `192.168.96.0/20` → `192.168.128.0/20`, skipping
  `192.168.112.0/20`, and connectivity stayed intact; not a claim about older daemons.
  **[verified on 29.1.3]**
- Enlarging `default-address-pools` in `/etc/docker/daemon.json` lifts the ceiling: `172.16.0.0/12`
  at size 24 is 4096 networks. **[unverified]**
- The daemon reads the pools at start, so a change takes a daemon restart. **[unverified]**
- With `default-address-pools` listing `172.17.0.0/12` at size 16, `192.168.0.0/16` at 20 and
  `10.99.0.0/16` at 24, in that order, `docker0` and every network got a `/24` of `10.99.0.0/16`,
  the last pool listed, and none came from the first two; why is not known. **[verified 2026-12-02,
  Docker 29.1.3]**

## R_processes — Restart policies, and a Docker daemon restart under `live-restore`

- Docker's restart policies are `no`, `always`, `unless-stopped`, `on-failure` and `on-failure:N`.
  **[docs]**
- With `live-restore` on, `systemctl restart docker` leaves running containers running: one read
  `Up About an hour` afterwards, its uptime never interrupted. **[verified 2026-09-11]**
- A daemon restart leaves the kernel and the bridges untouched, so it does not stand in for a
  reboot. **[verified 2026-09-11]**
- Live restore across a daemon upgrade "is only supported when installing patch releases
  (`YY.MM.x`), not for major (`YY.MM`) daemon upgrades", and restores containers only if daemon
  options such as bridge IP addresses did not change
  ([live restore](https://docs.docker.com/engine/daemon/live-restore/)). **[docs, read 2026-12-01]**
- At a reboot, Docker started every container under `restart: always` as the boot ended, all five
  within the same second, each with the ID it had before and `RestartCount` still 0. **[verified
  2026-12-02, Docker 29.1.3]**
- Without `live-restore`, `systemctl restart docker` did the same: the three containers under
  `restart: always` started again within the same second, `RestartCount` still 0. **[verified
  2026-12-03, Docker 29.1.3]**
- A container's address can change at a reboot: of the two containers on one user-defined
  network, each came back with the other's, while an app alone on its network kept its own.
  **[verified 2026-12-02, Docker 29.1.3]**

## R_bind_mount — A bind-mounted file, and an edit that replaces it

- A bind mount of a single file binds its inode. `sed -i` on the host, which writes a new file and
  renames it over the old one, left the container reading the old content; a mount of the folder
  holding the file showed the new content at once. **[verified 2026-12-01, Docker 29.1.3]**
- `docker restart` mounts the file afresh, and the container then reads the new content.
  **[verified 2026-12-01, Docker 29.1.3]**
- Docker's maintainers call it "a known limitation of file-mounts", "not fixable"
  ([moby/moby#15793](https://github.com/moby/moby/issues/15793)). **[docs, read 2026-12-01]**

## R_named_volume — A named volume: its root's owner, a volume in use, and what the prunes keep

- `docker run -v <name>:<path>` creates a named volume that doesn't exist yet. **[verified
  2026-12-17, Docker 29.1.3]**
- Mounted where the image has no such folder, a new volume's root is root's, mode 0755: a process
  under another uid can't write to it. **[verified 2026-12-17, Docker 29.1.3]**
- Where the image has the folder, Docker gives the volume's root that folder's owner while the volume
  is empty, at every mount, and leaves a volume that holds a file alone. A new volume took uid 32767
  from an image folder owned by it; an empty volume chowned to 32767 went back to root under an image
  whose folder was root's; one holding a file kept 32767 under that image. **[verified 2026-12-17,
  Docker 29.1.3]**
- `docker volume rm --force` refuses a volume that a stopped container uses, "volume is in use",
  exit 1; on a volume that doesn't exist it exits 0. **[verified 2026-12-17, Docker 29.1.3]**
- `docker system prune` removes no named volume: `--volumes` adds anonymous ones alone, and
  `docker volume prune` takes named ones only with `--all`, since API 1.42
  ([volume prune](https://docs.docker.com/reference/cli/docker/volume/prune/)). **[docs, read
  2026-12-17]**

## R_disk_quota — A size cap on a container's disk: the local driver's `size`, `--storage-opt`, project quotas on ext4 and XFS, a loop device per volume

- The `local` driver takes four options, `type`, `device`, `o` and `size`, the last a quota in
  Docker's units, `100m`
  ([`local_unix.go`](https://github.com/moby/moby/blob/docker-v29.1.3/daemon/volume/local/local_unix.go)).
  **[src at docker-v29.1.3]**
- `docker volume create`'s reference documents the mount options and not `size`
  ([volume create](https://docs.docker.com/reference/cli/docker/volume/create/)). **[docs, read
  2026-12-17]**
- The daemon decides once, as it starts, whether `/var/lib/docker/volumes` takes `size`: only where
  its filesystem reports project quotas both accounted and enforced, and a test limit set on it holds
  ([`projectquota.go`](https://github.com/moby/moby/blob/docker-v29.1.3/daemon/internal/quota/projectquota.go)).
  **[src at docker-v29.1.3]**
- Anywhere else `size` is refused: `docker volume create --opt size=100m`, and `docker run --mount
  type=volume,…,volume-opt=size=100m`, both failed "quota size requested but no quota support" on an
  ext4 with neither the `quota` nor the `project` feature. **[verified 2026-12-17, Docker 29.1.3]**
- Hetzner's Ubuntu 26.04 image gives a cloud server one ext4 root with neither feature, 256-byte
  inodes, mounted `rw,relatime`, and an initramfs built by dracut: v-herd.app's, 301 GB.
  **[verified 2026-12-17, read on v-herd.app]**
- Given `size`, Docker gives the volume's `_data` a project ID of its own, which what is created
  under it inherits, and sets that project's limit each time a container mounts the volume, not at
  create. **[src at docker-v29.1.3]**
- Docker numbers those projects upward from one above the project of `/var/lib/docker/volumes`
  itself, 0 unless set, and past the highest it finds under that folder as it starts; it looks
  nowhere else, so a project ID set by hand outside the folder can collide with a volume's
  ([`projectquota.go`](https://github.com/moby/moby/blob/docker-v29.1.3/daemon/internal/quota/projectquota.go)).
  **[src at docker-v29.1.3]**
- So a new volume's `_data` read project 0 until its first container, and a limit changed behind
  Docker lasts until the next mount: one raised to 300 MB with `xfs_quota` read 100 MB again after a
  container mounted the volume. **[verified 2026-12-17, Docker 29.1.3]**
- `size` reaches only a volume created with it: `docker volume create --opt size=50m` on a volume
  that existed without one answered its name, exit 0, and left its options `null` and the volume
  uncapped. **[verified 2026-12-17, Docker 29.1.3]**
- `docker run -v <name>:<path>` creates a volume with no options; `docker run --mount
  type=volume,src=<name>,dst=<path>,volume-opt=size=50m` creates it capped. **[verified 2026-12-17,
  Docker 29.1.3]**
- The cap held across a Docker restart. **[verified 2026-12-17, Docker 29.1.3]**
- Inside the container, `df` on the mount reads the cap as the filesystem's size: 100M for
  `size=100m`. **[verified 2026-12-17, Docker 29.1.3]**
- `docker system df -v` and `docker volume prune` skip every volume with options, `size` among
  them: "Typically volumes with mount options are not really local"
  ([`service.go`](https://github.com/moby/moby/blob/docker-v29.1.3/daemon/volume/service/service.go)).
  **[src at docker-v29.1.3]**
- So a capped volume is missing from `df -v`'s volumes, which listed an uncapped one beside it.
  **[verified 2026-12-17, Docker 29.1.3]**
- ext4 enforces project quotas only with the `project` and `quota` features and the `prjquota` mount
  option: with the features alone, `xfs_quota -f -x -c 'state -p'` read accounting on and
  enforcement off, and Docker refused `size`. **[verified 2026-12-17, kernel 7.0]**
- `tune2fs` turns those features on only on an unmounted filesystem: on the mounted root, `tune2fs
  -O project,quota` refused, "The quota feature may only be changed when the filesystem is unmounted
  and not in use.", exit 1, and changed nothing. **[verified 2026-12-17, e2fsprogs 1.47.2]**
- `project` also needs inodes larger than 128 bytes
  ([`tune2fs.c`](https://github.com/tytso/e2fsprogs/blob/v1.47.2/misc/tune2fs.c)). **[src at
  v1.47.2]**
- ext4 refuses `prjquota` without the `project` feature, at a mount and at a remount alike, "Project
  quota feature not enabled. Cannot enable project quota enforcement.", exit 32; the refused remount
  left the mount as it was. **[verified 2026-12-17, kernel 7.0]**
- A remount turns ext4's enforcement on only when it takes the filesystem from read-only to
  read-write: a read-only mount remounted `rw,prjquota` enforced; `prjquota` added by a remount of a
  read-write mount showed among the options and left enforcement off. **[verified 2026-12-17, kernel
  7.0]**
- Ubuntu 26.04's root comes up that way: the initrd mounts it read-only, as the kernel's `ro` asks,
  and `systemd-remount-fs` remounts it read-write with `/etc/fstab`'s options, so `prjquota` there is
  enforced from the next boot. **[verified 2026-12-17, Ubuntu 26.04]**
- A dracut module whose `pre-mount` hook runs `tune2fs -O project,quota` on the root converts it at
  the next boot, before it is mounted: 0.26 s on a 38 GB root with 9.3 GB used, after which Docker
  capped a volume in the root's own `/var/lib/docker/volumes`. Run again on the converted root it
  exited 0 in 7 ms; with the module removed and the initrd rebuilt, the features and the enforcement
  stayed. **[verified 2026-12-17, dracut 110, e2fsprogs 1.47.2]**
- Hetzner's rescue system is the other way to an unmounted root: "Enable rescue & power cycle" in the
  Console restarts the server into it, it stays enabled for 60 minutes, and the next restart ends it
  ([Rescue system](https://docs.hetzner.com/cloud/servers/getting-started/rescue-system/)).
  **[docs, read 2026-12-17]**
- On ext4 a process with `CAP_SYS_RESOURCE` writes past a project limit: a container given
  `--cap-add SYS_RESOURCE` wrote 150 MB into a 100 MB volume, where one without it stopped at 99 MB.
  **[verified 2026-12-17, kernel 7.0]**
- On XFS `CAP_SYS_RESOURCE` lifts no project limit: the same container stopped at 100 MB.
  **[verified 2026-12-17, kernel 7.0]**
- A write past an ext4 project limit fails "Disk quota exceeded", past an XFS one "No space left on
  device". **[verified 2026-12-17, kernel 7.0]**
- XFS takes project quotas from the `pquota` mount option at mount alone: added by a remount, from
  read-only or not, it was dropped and the mount read `noquota`. **[verified 2026-12-17, kernel
  7.0]**
- `xfs_quota -x -c 'report -p'` lists each project's use without walking a file, on ext4 with `-f`,
  its mode for other filesystems; a volume's project ID is `lsattr -pd` of its `_data`. **[verified
  2026-12-17, xfsprogs 6.18]**
- `docker run --storage-opt size=…`, a cap on the container's writable layer, is documented for the
  btrfs, overlay2, windowsfilter and zfs drivers alone, overlay2's over XFS with `pquota`
  ([docker run](https://docs.docker.com/reference/cli/docker/container/run/#storage-opt)).
  **[docs, read 2026-12-17]**
- With the containerd image store, Docker takes the option into its layer options and never passes
  them on: it prepares the container's snapshot with none
  ([`image_snapshot.go`](https://github.com/moby/moby/blob/docker-v29.1.3/daemon/containerd/image_snapshot.go)).
  **[src at docker-v29.1.3]**
- So `--storage-opt size=100m` is accepted and ignored: the container wrote 150 MB. **[verified
  2026-12-17, Docker 29.1.3, containerd 2.2.2]**
- containerd's overlayfs snapshotter has no quota option: its settings are `root_path`,
  `upperdir_label`, `sync_remove`, `slow_chown` and `mount_options`
  ([`plugin.go`](https://github.com/containerd/containerd/blob/v2.2.2/plugins/snapshots/overlay/plugin/plugin.go)).
  **[src at v2.2.2]**
- A container's writable layer is the snapshot folder
  `/var/lib/containerd/io.containerd.snapshotter.v1.overlayfs/snapshots/<n>`, whose `fs` is the
  overlay's upper layer and `work` its work folder; `ctr -n moby snapshots --snapshotter overlayfs
  mounts <target> <container ID>` names it, the container's ID being the snapshot's key. **[verified
  2026-12-17, Docker 29.1.3, containerd 2.2.2]**
- A project quota set on the snapshot folder, its `fs` and its `work` between `docker create` and
  `docker start` caps the writable layer: writes stopped at 99 MB of 100 MB, "Disk quota exceeded",
  as root and as uid 32767, and a 5 MB file copied up from the image counted toward the cap.
  **[verified 2026-12-17, Docker 29.1.3, containerd 2.2.2]**
- Inside the container, `df /` then reads the cap as the size of the root, and the cap held across
  `docker restart`. **[verified 2026-12-17, Docker 29.1.3, containerd 2.2.2]**
- overlayfs makes `work/work` as it mounts, so on a running container that folder keeps project 0;
  with the project set on `fs` and `work` alone, or on `fs` alone, every new file and every copy-up
  failed "Invalid cross-device link". **[verified 2026-12-17, kernel 7.0]**
- On a running container, `chattr -R -p <id> +P` over the whole snapshot folder, `work/work`
  included, capped it with writes working. **[verified 2026-12-17, kernel 7.0]**
- `docker rm` removes the snapshot folder, and the project's use with it. **[verified 2026-12-17,
  Docker 29.1.3]**
- A project's limit raised while its container runs holds at once: a container whose layer was
  capped at 200 MB wrote 301 MB into it after the cap went to 400 MB, with no restart. **[verified
  2026-12-17, kernel 7.0]**
- A volume capped by a project quota set outside Docker carries no options, so `docker system df -v`
  lists it with its size, as it does no volume Docker caps itself. **[verified 2026-12-17, Docker
  29.1.3]**
- An ext4 filesystem mounted at `/var/lib/docker/volumes` shows Docker its `lost+found` as a volume:
  `docker volume ls` listed it, `docker system df -v` at `-1B`. **[verified 2026-12-17, Docker
  29.1.3]**
- The `local` driver mounts with the `mount` system call, not with mount(8), which is what sets up a
  loop device: an option the kernel doesn't know passes to the filesystem as data
  ([`flags_unix.go`](https://github.com/moby/sys/blob/mount/v0.3.4/mount/flags_unix.go)). **[src at
  moby/sys/mount v0.3.4]**
- So `device=` an image file failed "block device required", and `o=loop` failed "loop: invalid
  argument". **[verified 2026-12-17, Docker 29.1.3]**
- A loop device bound outside Docker, `losetup --find --show <image>`, works as `device=`: an app
  filled a 64 MB ext4 image's 56 MB and got "No space left on device". **[verified 2026-12-17,
  Docker 29.1.3]**
- udev links a bound loop device under `/dev/disk/by-uuid/`, by its filesystem's UUID. **[verified
  2026-12-17, Ubuntu 26.04]**
- A container whose volume names a loop device no longer bound fails to start, "input/output error":
  a stopped `--restart always` container failed at `docker start`, again when Docker restarted, and
  stayed exited. **[verified 2026-12-17, Docker 29.1.3]**
- A sparse image keeps the blocks of a file deleted inside it: 59 MB allocated after an app wrote and
  removed 54 MB. **[verified 2026-12-17, kernel 7.0]**
- `fstrim` gives them back from the host alone: in the container it failed, "Operation not
  permitted"; on the host the image went back down to 4.2 MB. **[verified 2026-12-17, kernel 7.0]**
- A mounted ext4 image grows online, the file extended with `truncate`, then `losetup -c` and
  `resize2fs`: 56 MB to 120 MB. **[verified 2026-12-17, e2fsprogs 1.47.2]**
- An empty 1 GB ext4 image made with `-m 0` offers 958 MB and takes 33 MB of the host's disk.
  **[verified 2026-12-17, e2fsprogs 1.47.2]**
- A loop image mounted from `/etc/fstab` and given to Docker as a bind volume, `type=none,o=bind,
  device=<dir>`, is swapped for the bare mount point while it isn't mounted: the container started,
  and its write landed on the root. **[verified 2026-12-17, Docker 29.1.3]**
- A Hetzner Cloud Volume is 10 GB to 10 TB, grown while in use and never shrunk, up to 5000 IOPS and
  200 MB/s sustained, with no backups or snapshots
  ([overview](https://docs.hetzner.com/cloud/volumes/overview/),
  [FAQ](https://docs.hetzner.com/cloud/volumes/faq/)). **[docs, read 2026-12-17]**

## R_traefik — Traefik: an unreachable backend, and a container's port

- With Traefik (`traefik:v3.7.10`, `--providers.docker`) on Docker's default bridge and an app on a
  user-defined bridge Traefik was not attached to, a request through Traefik hung with no response
  until `curl` gave up at 20 s, rather than answering 502; `R_bridge` has why. **[verified
  2026-09-11]**
- Traefik's log showed nothing for that request. **[verified 2026-09-11]**
- Traefik on the host's network (`network_mode: host`) routes to a container on a user-defined
  bridge it shares no network with, by that container's IP, as a host process reaches any bridge
  (`R_bridge`). **[verified 2026-12-01, Traefik v3.8]**
- A container whose image exposes no port, with no `traefik.http.services.<s>.loadbalancer.server.port`
  label, gets no route: Traefik logged `service "shepherd-a" error: port is missing` and answered 404
  for its host. An image committed on `shepherd-runtime` exposes none. **[verified 2026-12-01,
  Traefik v3.8]**
- Traefik's own container, on the host's network, drew the same error for itself. **[verified
  2026-12-01, Traefik v3.8]**
- `traefik.enable=false` on its own container ended it, and so it did on a short-lived container
  from `shepherd-runtime` that drew it otherwise at each deploy. **[verified 2026-12-02, Traefik
  v3.8]**
- With no `--api` flag nothing listens on :8080, the API's default port. **[verified 2026-12-02,
  Traefik v3.8]**
- Traefik as a Compose service on the host's network kept every route through
  `docker compose up -d --force-recreate`, and through a reboot of the box, after which it routed
  each app again as Docker restarted it and logged nothing. **[verified 2026-12-02, Traefik v3.8]**
- **The Docker provider routes a container that carries no Traefik label**, under a rule made from
  its Compose service and project: Traefik's own container on `admin.int` got the router
  `traefik-installer@docker`, ``Host(`traefik-installer`)``, and `int_jenkins` labelled only
  `traefik.enable=true` got `jenkins-installer@docker`, its sign-in page answering 200 on :80 to
  `Host: jenkins-installer`. **[verified 2026-12-01, Traefik v3.8]**
- `traefik.enable=false` on the container removed its router, and the same request answered 404.
  **[verified 2026-12-01, Traefik v3.8]**
- A router rule ``Host(`admin.shepherd2.test`) && !PathPrefix(`/jenkins`)`` is accepted and
  enabled; `/` on that host reached the container, while `/jenkins` and `/jenkins/build-limits`
  answered Traefik's own `404 page not found`. **[verified 2026-12-02, Traefik v3.8]**
- **A replaced container is routed about 2 s after it starts.** Across a `docker rm` and `docker
  run` of an app under the same labels, Traefik on the host's network answered 502 while the old
  container went, then its own `404 page not found`, then the app's 200 again 1.8 to 2.1 s after
  the new container's `StartedAt`, in three runs; the app, a small Java server, listened within
  that. **[verified 2026-12-03, Traefik v3.8]** It matches Traefik's default
  `providers.providersThrottleDuration` of 2 s, the wait before a provider's change is applied
  **[unverified]**.

## R_traefik_timeouts — Traefik's timeouts and body size: uploads, WebSockets, slow responses

The trials ran `traefik:latest` (3.8.0) in podman on the dev box's own network, with a file provider,
a plain-http entrypoint, and an HTTP/1.1 client and backend in stdlib Python.

- An entrypoint's `transport.respondingTimeouts` default to `readTimeout` 60 s, `idleTimeout` 180 s
  and no `writeTimeout`, alike on 3.6.25 and 3.8.0. **[src]**
- The 60 s `readTimeout` came in v2.11.2 and v3.0.0-rc5 (2024-04) against CVE-2024-28869, a slow
  client holding connections; before, it was 0, and the maintainers named large uploads as the
  one case it hurts (traefik#10598). **[docs]**
- `readTimeout` bounds the whole request, headers and body, from its start, not the gap between two
  reads as nginx's `client_body_timeout` does: a 10 MB body trickled over 150 s was cut at 60 s with
  `499 Client Closed Request`, the backend holding 4 MB of it. **[verified 2026-12-01, Traefik 3.8.0]**
- Over HTTP/2 the same deadline runs per stream from the request's headers, and closes the request
  body when it fires. **[src]**
- Traefik puts no limit on a body's size: a 500 MB body passed. **[verified 2026-12-01, Traefik
  3.8.0]**
- The `buffering` middleware's `maxRequestBodyBytes` answers 413 at once to a `Content-Length` above
  it. **[verified 2026-12-01, Traefik 3.8.0]**
- That middleware reads the whole body before forwarding any of it, past 1 MiB into a temp file.
  **[src]**
- Unless `disableResponseBuffer` (new in 3.8) is set, it holds back the whole response too, which
  breaks a streamed response; a WebSocket, once upgraded, bypasses it. **[docs]**
- An idle WebSocket stayed open for 11 minutes, when the probe stopped waiting. **[verified
  2026-12-01, Traefik 3.8.0]**
- No entrypoint timeout reaches a WebSocket: the upgrade hijacks the connection, and Go's hijack
  clears the read and write deadlines the timeouts set. **[src]**
- Go's HTTP/2 server leaves WebSocket over HTTP/2 (RFC 8441) off unless `GODEBUG=http2xconnect=1`,
  which Traefik's image does not set. **[src]**
- A response silent for 150 s, before its headers or between two chunks, came through whole.
  **[verified 2026-12-01, Traefik 3.8.0]**
- `serversTransport.forwardingTimeouts` cut neither by default: `dialTimeout` is 30 s,
  `idleConnTimeout` 90 s over pooled idle connections only, `responseHeaderTimeout` 0. **[src]**
- 3.8 adds `forwardingTimeouts.readTimeout` and `writeTimeout`, default 0, counting the gap between
  two reads from the backend like nginx's `proxy_read_timeout`. **[src]**
- Since 3.8.0 a router overrides the entrypoint's `readTimeout` and `writeTimeout`, by label
  `traefik.http.routers.<r>.respondingtimeouts.readtimeout`; `idleTimeout` stays per entrypoint.
  **[docs]**
- With `readTimeout: 10m` on one router, a body trickled over 150 s passed there, while the same
  upload through another router was cut at 60 s. **[verified 2026-12-01, Traefik 3.8.0]**
- `--entrypoints.<ep>.transport.respondingtimeouts.readtimeout=10m` lands as a 10-minute
  `readTimeout` in the static configuration. **[verified 2026-12-01, Traefik 3.6.25 and 3.8.0]**

## R_vaadin_push — Vaadin Push and Upload behind a reverse proxy

- Vaadin's `heartbeatInterval`, 300 s by default, is a plain POST of its own and never travels over
  the push WebSocket. **[src]**
- Up to Flow 24.2.1, Flow switched Atmosphere's `HeartbeatInterceptor` off, so nothing crossed an
  idle push WebSocket at all. **[src]**
- Since Flow 24.2.2 (vaadin/flow#17845), Atmosphere sends the client an `X` text frame after every
  60 s in which the server sent nothing. **[src]**
- Nothing travels from client to server over the socket to keep it open: Atmosphere's client
  heartbeat is off by default. **[src]**
- Vaadin 25.3's reverse-proxy page raises nginx's `proxy_read_timeout` to 300 s, the 60 s default
  being "exactly the heartbeat interval, which leaves no margin at all". **[docs]**
- When a proxy closes the socket, Atmosphere reopens it after 5 s; under the default `WEBSOCKET_XHR`
  transport the client shows nothing meanwhile. **[src]**
- The server keeps the changes it could not push until the client is back. **[src]**
- On Vaadin 8, a write into a socket a proxy had silently dropped froze the client; the owner's post
  *Vaadin 8 Push issues* (mvysny.github.io, 2020-11-11) advised a 10–20 minute proxy timeout. **[docs]**
- Upload sends each file as one request, never chunked: multipart up to Vaadin 25.0, and by default
  since 25.1 the raw bytes with an `X-Filename` header. **[src]**
- Neither the component nor Vaadin's servlet limits a file's size by default. **[docs]**
- In a Spring Boot app, Spring's own multipart limits, 1 MB a file and 10 MB a request, still apply
  to a multipart upload. **[docs]**

## R_jetty_idle_timeout — Jetty's idle timeout and a request whose handler is at work

- A Jetty connector's idle timeout is 30 s unless set: `AbstractConnector._idleTimeout = 30000`.
  **[src, Jetty 12.1.15]**
- Vaadin Boot 13.8 creates a plain `ServerConnector` and sets no idle timeout on it. **[src]**
- A servlet that read a 5 MB request body whole, then slept 3 s without reading or writing, answered
  200 under a 500 ms idle timeout: the timeout cuts a stalled read or write, not a handler at work.
  **[verified 2026-12-02, Jetty 12.1.15]**

## R_traefik_tls — Traefik's TLS: entrypoint defaults, a certificate from a file, and HSTS

The trial ran `traefik:v3.8` (pulled 2026-12-01) on the testbed VM, on the host's network with
`--providers.docker`, before containers from an image on `shepherd-runtime`, each on its own
`<id>.shepherd` network. The docs read are v3.8's reference pages.

- `entryPoints.<ep>.http.tls` enables TLS "on every router attached to the `entryPoint`", and
  `.certResolver` and `.options` apply to each of those routers
  ([entrypoints](https://doc.traefik.io/traefik/reference/install-configuration/entrypoints/)).
  **[docs, read 2026-12-01]**
- A router with no `tls` label of its own, on an entrypoint with `http.tls`, answered over https.
  **[verified 2026-12-01, Traefik v3.8]**
- `--entrypoints.<ep>.http.tls.domains[0].main` and `.sans` are accepted, and every router on the
  entrypoint without a `tls` label of its own showed the resolver and both names in the API's view
  of it, though the entrypoints reference lists no `domains` option. **[verified 2026-12-01, Traefik
  v3.8]**
- A router's own `tls` section "replaces the entrypoint TLS configuration for that router (no
  merge)". **[docs, read 2026-12-01]**
- A bare `tls=true` label left a router with neither the entrypoint's resolver nor its domains; one
  with only `tls.domains` kept its own domains and lost the resolver. **[verified 2026-12-01,
  Traefik v3.8]**
- With two routers inheriting the resolver and the pair `shepherd2.test`, `*.shepherd2.test`,
  Traefik attempted one ACME order, for the pair, not one per router. **[verified 2026-12-01,
  Traefik v3.8]**
- With the pair issued and stored, a router that appeared later and inherited the entrypoint's
  resolver and domains was served that certificate, the same serial, and Traefik ordered nothing:
  `acme.json` stayed byte for byte the same. **[verified 2026-12-02, Traefik v3.8.0, Let's Encrypt
  staging]**
- A certificate resolver "requests certificates for a set of domain names inferred from routers"
  ([ACME](https://doc.traefik.io/traefik/reference/install-configuration/tls/certificate-resolvers/acme/)).
  **[docs, read 2026-12-01]**
- Without a `tls.domains` declaring the wildcard, that is one certificate per router, for the
  domains of its rule (`R_traefik_acme`). **[source, Traefik v3.8.0; verified 2026-12-02, Traefik
  v3.8.0]**
- Certificates, TLS options and stores are configured through the file provider: "It is the only
  available method", the one exception being a store's ACME-generated default, which a Docker label
  can name ([TLS certificates](https://doc.traefik.io/traefik/reference/routing-configuration/http/tls/tls-certificates/)).
  **[docs, read 2026-12-01]**
- A self-signed certificate for `shepherd2.test` and `*.shepherd2.test` from `openssl req -x509`
  (EC P-256), set as the default store's `defaultCertificate` in a file named by
  `--providers.file.filename`, was served for every name, an unknown SNI included, and
  `curl --cacert` with that certificate verified it. **[verified 2026-12-01, Traefik v3.8]**
- With no default certificate, Traefik falls back to one it generates, self-signed, and logs
  `No default certificate, fallback to the internal generated certificate`. **[docs; the log line
  verified 2026-12-01, Traefik v3.8]**
- The static configuration comes from "three different, mutually exclusive (i.e. you can use only
  one at the same time)" sources: a configuration file, command-line arguments, environment variables
  ([configuration overview](https://doc.traefik.io/traefik/getting-started/configuration-overview/)).
  **[docs, read 2026-12-02]**
- `--entrypoints.https.http.tls.certresolver=` with an empty value, beside the entrypoint's
  `domains[0]` pair, acted as no resolver: every router on the entrypoint with no TLS label answered
  over https with the default certificate, which `curl --cacert` verified, and Traefik logged
  nothing. **[verified 2026-12-02, Traefik v3.8.0]**
- A resolver declared with `dnschallenge.provider=cloudflare` and no credentials, which no router or
  entrypoint names, logged nothing at Traefik's start or since, at the default log level.
  **[verified 2026-12-02, Traefik v3.8.0]**
- `--providers.file.directory` read the default store's `defaultCertificate` from a file in that
  folder, as `--providers.file.filename` does. **[verified 2026-12-02, Traefik v3.8.0]**
- Traefik adds no `Strict-Transport-Security` header unasked: the headers reference lists only the
  `X-Forwarded-*` headers and `X-Real-Ip` as added by default
  ([headers](https://doc.traefik.io/traefik/reference/routing-configuration/http/middlewares/headers/)).
  **[docs, read 2026-12-01]**
- An https response through a router with no middleware carried no `Strict-Transport-Security`
  header. **[verified 2026-12-01, Traefik v3.8]**

## R_traefik_acme — Traefik's ACME resolvers: when they order, retry, renew and keep

Read from Traefik v3.8.0's `pkg/provider/acme/provider.go`
([source](https://github.com/traefik/traefik/blob/v3.8.0/pkg/provider/acme/provider.go)), and run on
the testbed VM with `traefik:v3.8` (3.8.0), an HTTP-01 resolver pointed at Pebble
(`design/testing.md` → *custom-https*).

- A resolver orders for each router whose `tls.certresolver` names it, whenever a dynamic
  configuration message carries that router: the names of its `tls.domains`, else those of its
  rule's `Host()`s (`watchNewDomains`). It orders nothing for a name it already holds a
  certificate for. **[source, v3.8.0]**
- Several `Host()`s in a rule with no `tls.domains` make one order, the first name as main and the
  rest as SANs (`resolveDomains`). A rule naming `m1` and `m2` got one certificate for both; one
  naming `m3` and `m4`, `m4`'s validation refused, got none, `m3` included. **[source, v3.8.0;
  verified 2026-12-02, Traefik v3.8.0]**
- A failed order is logged at `ERR`, `Unable to obtain ACME certificate for domains`, and remembered
  nowhere: no backoff, no cooldown, no negative cache. `resolvingDomains` only keeps two orders for
  one name from running at once. **[source, v3.8.0]**
- So a failed name is ordered again at the next configuration message that carries its router, and
  on no timer: idle for 150 s, Traefik ordered nothing; one unrelated container started with a
  router, and it ordered the failed names again, twice within a second; recreated, it ordered the
  failed name once at startup. **[verified 2026-12-02, Traefik v3.8.0]**
- Renewal runs at startup and then on a ticker, over every certificate the resolver holds, without
  a look at the routers; for 90-day certificates, 30 days before expiry, checked once a day
  (`renewCertificates`, `getCertificateRenewDurations`). Nothing removes a certificate from the
  store, and every stored certificate is published to the TLS store (`buildMessage`). **[source,
  v3.8.0]**
- After its project was deleted, a custom domain's certificate stayed in `acme.json`, and Traefik
  still presented it for the name, the request answering 404. **[verified 2026-12-02, Traefik
  v3.8.0]**
- An edit of `acme.json` while Traefik runs is undone: with `m1`'s certificate taken out of the
  file, Traefik kept presenting it, and its next save, for a newly ordered name, wrote it back.
  Taken out while Traefik was stopped, it was gone after the start, and the certificates left in
  the file were presented with no order. **[verified 2026-12-02, Traefik v3.8.0]**
- Recreated, Traefik presented the certificate it had stored, the same serial, without an order; a
  router that came back for a name with a stored certificate made no order either. **[verified
  2026-12-02, Traefik v3.8.0]**
- An HTTP-01 resolver adds the router `acme-http@internal` on its entrypoint, rule
  ``PathPrefix(`/.well-known/acme-challenge/`)``, priority 9223372036854775807. A request there for a
  token Traefik doesn't hold got its 404, where the rest of the domain got the router's redirect.
  **[verified 2026-12-02, Traefik v3.8.0]**
- Two resolvers with one `storage` file keep their data under their own names in it, each with its
  own `Account` and `Certificates`; a resolver that has ordered nothing holds no account.
  **[verified 2026-12-02, Traefik v3.8.0]**
- A `redirectscheme` middleware without `permanent` answered 302, path and query kept. **[verified
  2026-12-02, Traefik v3.8.0]**
- A DNS-01 order that succeeded logged nothing at the default log level, from the account's
  registration to the stored certificate; nor did a restart that presented the stored certificate.
  The entrypoint's pair was in `acme.json` 28 s after the first router to inherit it appeared, the
  admin's container started. **[verified 2026-12-02, Traefik v3.8.0, Let's Encrypt staging]**

## R_tls_wildcard — Let's Encrypt wildcards

- Let's Encrypt issues a wildcard certificate over the DNS-01 challenge only: HTTP-01 and
  TLS-ALPN-01 "cannot be used to issue wildcard certificates"
  ([challenge types](https://letsencrypt.org/docs/challenge-types/)). **[docs]**
- A `*.example.com` certificate does not cover the apex `example.com`, which has to be requested as a
  second name on the same certificate. **[docs]**
- Staging, asked by Traefik v3.8.0 for `v-herd.app` with `*.v-herd.app` as its SAN, issued one
  certificate holding both names: RSA 4096, with Traefik's `keyType` left at its default, valid 64
  days, its `notBefore` an hour before the order. **[verified 2026-12-02, Let's Encrypt staging]**
- Staging's chain that day: the leaf from `(STAGING) Dastardly Durum YR1`, and at the next order
  from `(STAGING) Ersatz Emmer YR2`; that intermediate under `(STAGING) Yonder Yam Root YR`, which
  the served chain carries cross-signed by `(STAGING) Pretend Pear X1`. Pretend Pear X1, from
  [letsencrypt-stg-root-x1.pem](https://letsencrypt.org/certs/staging/letsencrypt-stg-root-x1.pem)
  (SHA-256 `E7:05:70:A9:…:02:91:21:98`), was enough on its own for `curl --cacert` and `openssl
  verify` to accept it. **[verified 2026-12-02, Let's Encrypt staging]**

## R_le_rate_limits — Let's Encrypt's limits, for a name that keeps failing validation

From [Rate Limits](https://letsencrypt.org/docs/rate-limits/), "Last updated: August 5, 2026", read
2026-12-02. The page says "identifier" for a DNS name.

- "Up to 5 authorization failures per identifier can be incurred by one account every hour",
  refilling "at a rate of 1 per identifier every 12 minutes"; once exceeded, "preventing any new
  orders for the same identifier, by the same account until the limit resets". **[docs]**
- "Up to 1,152 consecutive authorization failures per identifier can be incurred by one account",
  refilling "at a rate of 1 per identifier every day" and resetting to zero on a successful
  validation. Once exceeded, the account cannot request certificates for that identifier, and each
  attempt gets "an error containing a link to our Self-Service Portal where they can unpause
  issuance". The page's table: 120 failures a day pause in 10 days, 1 a day never. **[docs]**
- "Up to 300 new orders can be created by a single account every 3 hours." **[docs]**
- "Up to 50 certificates can be issued per registered domain … every 7 days", and up to 5 per exact
  set of identifiers; both are global, counted whichever account orders. A renewal of the same set
  is exempt from the orders-per-account and per-registered-domain limits, not from the failure
  limits. **[docs]**
- The failure limits and the orders limit are per account; an account's failures for one name
  block no other name and no other account. **[docs]**

## R_dns_api — DNS-provider APIs and ACME clients for a wildcard certificate

- Ubuntu 26.04 packages certbot 4.0.0 and `python3-certbot-dns-cloudflare` 4.0.0, both in universe,
  with `python3-cloudflare` 2.20.0 underneath; 24.04 has 2.9.0, 2.0.0 and 2.11.1
  ([packages.ubuntu.com](https://packages.ubuntu.com/search?keywords=certbot-dns-cloudflare&searchon=names&suite=all&section=all)).
  **[docs — packages.ubuntu.com, 2026-11-18]**
- The `certbot` deb ships `certbot.service`, `certbot.timer` and `/etc/cron.d/certbot`, so renewal
  comes with the package
  ([resolute](https://packages.ubuntu.com/resolute/all/certbot/filelist),
  [noble](https://packages.ubuntu.com/noble/all/certbot/filelist)). **[docs — packages.ubuntu.com,
  file list, 2026-11-18]**
- Upstream certbot-dns-cloudflare wants `cloudflare` < 2.20 from 2.11.0, and pins 2.19 from 3.2.0
  "in anticipation of backwards incompatible changes"
  ([CHANGELOG](https://github.com/certbot/certbot/blob/main/certbot/CHANGELOG.md)). **[docs —
  certbot CHANGELOG]**
- Debian's 4.0.0 relaxes that to `python3-cloudflare (<< 3.0)`, so 26.04's plugin runs on a
  `cloudflare` library upstream excludes. **[src — the deb's `Depends`]**
- python-cloudflare 2.20.0's own log is deprecation warnings and new endpoints, with no removal
  ([releases](https://github.com/cloudflare/python-cloudflare/releases)). **[docs — python-cloudflare
  releases]**
- That 26.04's certbot-dns-cloudflare works on `python3-cloudflare` 2.20.0 is **[unverified]**.
- certbot's first-party DNS plugins are thirteen: Cloudflare, DigitalOcean, DNSimple, DNS Made Easy,
  Gehirn, Google, Linode, LuaDNS, NS1, OVH, RFC 2136, Route53 and Sakura Cloud
  ([user guide](https://eff-certbot.readthedocs.io/en/stable/using.html)). **[docs — certbot]**
- GoDaddy is not among them; `certbot-dns-godaddy` is a third-party pip package. **[docs —
  certbot]**
- `dns-cloudflare` reads an INI file holding `dns_cloudflare_api_token = …`, and "the Token needed by
  Certbot requires `Zone:DNS:Edit` permissions for only the zones you need certificates for"
  ([certbot-dns-cloudflare](https://certbot-dns-cloudflare.readthedocs.io/en/stable/)). **[docs —
  certbot-dns-cloudflare]**
- API tokens need the `cloudflare` module ≥ 2.3.1. **[docs — certbot-dns-cloudflare]**
- certbot warns if other users can read the credentials file, and "records the path to this file for
  use during renewal, but does not store the file's contents". **[docs — certbot-dns-cloudflare]**
- `dns-cloudflare` does no propagation check of its own: it sleeps
  `--dns-cloudflare-propagation-seconds`, default 10. **[docs — certbot-dns-cloudflare]**
- Renewal replays the issuance: "the same plugin and options that were used at the time the
  certificate was originally issued will be used for the renewal attempt", kept in
  `/etc/letsencrypt/renewal/<name>.conf`, where the documented example carries a staging `server =`
  line. **[docs — certbot user guide]**
- A certificate is due when fewer than 30 days remain before certbot 4.0.0 (24.04's), and when less
  than ⅓ of its lifetime remains from 4.0.0 (26.04's): for a 90-day certificate, the same 30 days.
  **[docs — certbot user guide, CHANGELOG]**
- Servers are told to point at `/etc/letsencrypt/live/<name>/fullchain.pem` and `privkey.pem`
  directly, symlinks into `archive/`. **[docs — certbot user guide]**
- "The containing directories are created with permissions of 0700", so "certificates are accessible
  only to servers that run as the root user". **[docs — certbot user guide]**
- A wildcard certificate's default name drops the `*.`; `--cert-name` sets it. **[docs — certbot user
  guide]**
- "Do not manually delete certificate files from inside `/etc/letsencrypt/`"; `certbot delete
  --cert-name` is the sanctioned way. **[docs — certbot user guide]**
- At 2.9.0, and so at 26.04's 4.0.0, executables in `/etc/letsencrypt/renewal-hooks/deploy/` run
  inside `renew` only, each with `$RENEWED_LINEAGE` and `$RENEWED_DOMAINS` set, through the same
  function that runs a `--deploy-hook`
  ([`hooks.py` at v2.9.0](https://github.com/certbot/certbot/blob/v2.9.0/certbot/certbot/_internal/hooks.py)).
  **[src — `certbot/_internal/hooks.py` at v2.9.0]**
- The deploy directory runs under `certonly` and `run` too from 5.3.0; 3.2.0 did that for the pre
  and post directories alone. **[docs — certbot CHANGELOG]**
- A `--deploy-hook` given at issuance runs then too; directory hooks do not. **[src —
  `certbot/_internal/hooks.py` at v2.9.0]**
- On `--dry-run` every deploy hook is skipped unless `--run-deploy-hooks` is passed. **[src —
  `certbot/_internal/hooks.py` at v2.9.0]**
- Traefik "relies internally on Lego for ACME", and its DNS-provider list is lego's, so Traefik's
  DNS-01 against GoDaddy runs lego's `godaddy` provider
  ([ACME reference](https://doc.traefik.io/traefik/reference/install-configuration/tls/certificate-resolvers/acme/)).
  **[docs — Traefik]**
- lego's `cloudflare` provider takes `CF_DNS_API_TOKEN`, a token with `DNS:Edit`, and
  `CF_ZONE_API_TOKEN`, one with `Zone:Read`: "It is possible to use the same api token for both
  variables if it is given `Zone:Read` and `DNS:Edit` permission for the zone"
  ([lego Cloudflare](https://go-acme.github.io/lego/dns/cloudflare/)). **[docs — lego, 2026-12-02]**
- The same page asks one token for "Zone / Zone / Read" and "Zone / DNS / Edit", and calls
  `CF_ZONE_API_TOKEN` optional; it says nothing of what lego uses for the zone lookup without it.
  **[docs — lego, 2026-12-02]**
- "The environment variable names can be suffixed by `_FILE` to reference a file instead of a
  value" (lego's Cloudflare page), so `CF_DNS_API_TOKEN_FILE` names a file holding the token.
  **[docs — lego, 2026-12-02]**
- With `CF_DNS_API_TOKEN_FILE` and `CF_ZONE_API_TOKEN_FILE` naming one file, one token with
  Zone:Read and DNS:Edit on the one zone, Traefik v3.8.0's lego ordered `v-herd.app` and
  `*.v-herd.app` over DNS-01 at Cloudflare, and Cloudflare's nameservers answered no TXT record at
  `_acme-challenge.v-herd.app` afterwards. **[verified 2026-12-02, Traefik v3.8.0, Let's Encrypt
  staging]**
- "All domains acquired via Cloudflare Registrar use Cloudflare nameservers", so such a domain's zone
  can't move to another DNS host while it is registered there
  ([register](https://developers.cloudflare.com/registrar/get-started/register-domain/)). **[docs —
  Cloudflare, read 2026-12-02]**
- lego's `godaddy` provider page carries GoDaddy's own warning: "GoDaddy has recently (2024-04)
  updated the account requirements … Management and DNS APIs: Limited to accounts with 10 or more
  domains and/or an active Discount Domain Club plan"
  ([lego GoDaddy](https://go-acme.github.io/lego/dns/godaddy/)). **[docs — lego]**
- lego ships no timer: renewal is a daily `lego renew` from a cron line. **[docs]**
- lego's renew hook gets `LEGO_CERT_PATH` and `LEGO_CERT_KEY_PATH`
  ([`cmd/hook.go`](https://github.com/go-acme/lego/blob/master/cmd/hook.go)). **[src — `cmd/hook.go`]**
- lego's certificates land under `.lego/certificates/`, a wildcard as `_.example.com.crt`
  ([obtain](https://go-acme.github.io/lego/obtain/)). **[docs]**
- Ubuntu packages lego in universe, 4.1.3 on 22.04 and 4.9.1 on 24.04, against upstream v5.4.1 — a
  major version behind, so the renewal window (`--days`) has to be passed by hand
  ([packages.ubuntu.com](https://packages.ubuntu.com/search?keywords=lego&searchon=names&exact=1&suite=all&section=all)).
  **[docs — packages.ubuntu.com, GitHub releases, 2026-09-10]**

---

## R_install — Docker, Compose, sudo and the admin's JRE from Ubuntu's archive

- Ubuntu 26.04's archive carries `docker.io` 29.1.3, `docker-buildx` 0.30.1 and `docker-compose-v2`
  2.40.3. **[src — versions from the Ubuntu archive, checked 2026-11-18]**
- On 26.04 `docker-compose` is only a virtual name, which `docker-compose-v2` declares with
  `Provides: docker-compose`. **[src — versions from the Ubuntu archive, checked 2026-11-18]**
- On 24.04 `docker-compose` is a real package, the obsolete Python v1 1.29.2, and 24.04's release
  pocket carried `docker-compose-v2` 2.24.6 without the `Provides`. **[src — versions from the Ubuntu
  archive, checked 2026-11-18]**
- Ubuntu's `docker.io` creates no `/etc/docker` directory, so a fresh install has no `daemon.json`.
  **[verified 2026-09-11]**
- Even so, a fresh `docker.io` 29.1.3 on 26.04 runs on the containerd image store: `docker info`
  reports the driver type `io.containerd.snapshotter.v1`. **[verified 2026-12-01]**
- `docker.io` does not pull in `docker-buildx`; without it `docker build` warns that the legacy
  builder is deprecated, and still builds a multi-stage `Dockerfile`. **[verified 2026-12-01, Docker
  29.1.3]**
- On the containerd store, `docker image inspect`'s `Size` is the image's content as stored, which
  for a pulled image is its compressed layers, and `docker image ls` adds the unpacked layers to it:
  688 MB for `heroku/heroku:24`, 170 MB as pulled plus 518 MB unpacked. **[verified 2026-12-01,
  Docker 29.1.3]**
- sudo-rs, 26.04's `sudo`, ignores `-E` — "preserving the entire environment is not supported, '-E'
  is ignored" — and the bare long `--preserve-env` likewise
  ([dokku#9044](https://github.com/dokku/dokku/issues/9044)). **[docs — issue]**
- Only `--preserve-env=LIST` passes anything through sudo-rs: its `sudo --help` lists
  `--preserve-env=list` and no other form. **[docs — `sudo --help` on sudo-rs 0.2.13]**
- A `VAR=value` on sudo-rs's command line, before the command, does reach it, `-E` or not.
  **[verified 2026-12-01, Ubuntu 26.04]**
- A Compose service with both `build:` and `image:`, its image missing, is pulled first, and only
  after `pull access denied` is it built; with `pull_policy: never` it is built with no pull. Either
  way a present image is used as it is, not rebuilt. **[verified 2026-12-01, Compose 2.40.3]**
- Merging Compose files, a later file's `command`, `entrypoint` and `healthcheck.test` replace the
  earlier one's rather than add to it
  ([merge](https://docs.docker.com/reference/compose-file/merge/)). **[docs — read through a mirror
  of that page, 2026-12-02]**
- `docker compose build jenkins` failed on a `${VAR?…}` in the `traefik` service's `command` whose
  variable `.env` did not set: `error while interpolating services.traefik.command.[]: required
  variable SHEPHERD_CERT_RESOLVER is missing a value`. Until then the same build ran, with no
  `.env`, past a `${VAR:?…}` in another service's labels. **[verified 2026-12-02, Compose on Ubuntu
  26.04; the difference unexplained]**
- The host's `docker` CLI from Ubuntu 26.04, mounted into the Jenkins image, which is Debian, ran
  there against the host's daemon: client and server 29.1.3. **[verified 2026-12-01]**
- Ubuntu 26.04's archive carries `openjdk-25-jre-headless` 25.0.5.1, and its cloud image already
  has `git` and `openssh-client`: `install` installed the JRE alone on a fresh testbed.
  **[verified 2026-12-03]**
- Ubuntu 26.04 mounts `/tmp` as a tmpfs: `findmnt /tmp` reads `tmpfs`. **[verified 2026-12-03,
  Ubuntu 26.04.1 on the dev box]**

## R_ubuntu_upgrades — unattended-upgrades, needrestart, docker.io's restart and a JRE replaced in place

- Ubuntu 26.04's cloud image ships `unattended-upgrades` 2.12ubuntu9, `needrestart` 3.11 and
  `update-notifier-common`, and no `anacron`. **[verified 2026-12-03]**
- Without `anacron`, `/etc/crontab` runs `/etc/cron.weekly` by `run-parts --report` on Sundays at
  06:47. **[verified 2026-12-03]**
- `run-parts` runs a folder's scripts one after another, in name order: `run-parts --test
  /etc/cron.weekly` listed `man-db`, `shepherd-clearcache`, `shepherd-upgrade`. **[verified
  2026-12-03]**
- `apt-daily-upgrade.timer`, which runs unattended-upgrades, fires daily at 06:00 with a randomized
  delay of up to an hour. **[verified 2026-12-03, on the dev box's 26.04]**
- On the testbed VM booted from its snapshot, unattended-upgrades started 10 minutes after the boot,
  whatever the hour. **[verified 2026-12-03]**
- unattended-upgrades matches each `Unattended-Upgrade::Package-Blacklist` entry against a package's
  name with Python's `re.match`: a regular expression anchored at the name's start. **[src —
  `/usr/bin/unattended-upgrade`, 2.12ubuntu9]**
- A blacklisted package with an update pending stays, the log reading `Package docker.io is
  blacklisted.`; the rest are upgraded, though a dry run first logs `sanity check failed` for the
  whole set. **[verified 2026-12-03]**
- apt adds a list's entries from every file: a later `apt.conf.d` file's `Package-Blacklist { … };`
  adds to `50unattended-upgrades`' list, since reopening a scope "will *not* override previously
  written entries" and only `#clear` erases a list (apt.conf(5)). `apt-config dump` listed Ubuntu's
  empty entry and both of ours. **[docs — apt.conf(5), apt 3.2.1; verified 2026-12-03]**
- `apt-get -o DPkg::Lock::Timeout=1800 full-upgrade` waited while unattended-upgrades held
  `/var/lib/dpkg/lock-frontend`, printing `Waiting for cache lock: Could not get lock
  /var/lib/dpkg/lock-frontend. It is held by process 9962 (unattended-upgr)...` about once a
  second, and went on two minutes later, when unattended-upgrades finished. **[verified 2026-12-03]**
- `apt-get update` with an unreachable source only warns, `Some index files failed to download`,
  and exits 0; a malformed source line exits 100, `Malformed entry 1 in list file`. **[verified
  2026-12-03, apt 3.2.1]**
- Ubuntu's needrestart restarts services by itself when apt's hook runs it: its config reads "the
  default restart mode when running as part of the APT hook is 'a'". After `apt-get install`
  replaced the JRE, it ran `systemctl restart shepherd-admin.service` at the end of that apt run.
  **[docs — `/etc/needrestart/needrestart.conf`, 3.11-1ubuntu2; verified 2026-12-03]**
- needrestart never restarts a unit matching `^docker`, by its default `override_rc`: with the
  daemon's binary replaced, it listed `systemctl restart docker.service` under "Service restarts
  being deferred". **[src — `needrestart.conf`; verified 2026-12-03]**
- Ubuntu's `docker.io` restarts its daemon on upgrade only when the debconf question
  `docker.io/restart` is true. Its template defaults to false, and warns that a daemon left running
  after an upgrade "will often have trouble starting new containers, and in some cases even
  maintaining the containers it is currently running" (LP#1658691). **[src — `docker.io.templates`
  and `postinst`, 29.1.3-0ubuntu4.1]**
- Under unattended-upgrades and under `DEBIAN_FRONTEND=noninteractive` alike, it stayed false: from
  29.1.3-0ubuntu4 to …4.1 and back, the daemon ran on as `/usr/bin/dockerd (deleted)` until
  `systemctl restart docker`. **[verified 2026-12-03]**
- A JVM whose `openjdk-25-jre-headless` was replaced in place fails every `ProcessBuilder.start()`:
  the `jspawnhelper` it runs is the new release's, which refuses it, `Incorrect Java version:
  25.0.5.1+2-1-26.04.1-Ubuntu` / `jspawnhelper version 25.0.3-ea+7-Ubuntu-2`, and the exception
  suggests "Restart JVM, especially after in-place JDK updates". Seen replacing 25.0.5.1 with the
  release pocket's 25.0.3-ea under a running 25.0.5.1. **[verified 2026-12-03]**
- `update-notifier-common` writes `/var/run/reboot-required`, and in `reboot-required.pkgs` the
  packages that asked for it: `libc6`, `linux-base` and `linux-image-7.0.0-44-generic` after a libc
  and kernel upgrade. The reboot removed both. **[verified 2026-12-03]**
- Its `/etc/update-motd.d/98-reboot-required` runs `update-motd-reboot-required`, which puts the
  notice in the login banner. **[src — update-notifier-common 3.207.2, on the dev box]**

## R_jenkins_image — The official Jenkins image and its plugin list

- `jenkins/jenkins:lts` and `:latest` are the newest LTS and weekly releases; `lts-jdk21` runs the
  LTS on JDK 21. **[docs — jenkinsci/docker README, 2026-12-01]**
- The image carries `jenkins-plugin-cli`, the plugin installation manager. Its documented use is a
  Dockerfile on the image that copies a `plugins.txt` to `/usr/share/jenkins/ref/plugins.txt` and
  runs `jenkins-plugin-cli -f` on it. **[docs — jenkinsci/docker README, 2026-12-01]**
- `plugins.txt` holds one plugin per line, `<artifactId>` or `<artifactId>:<version>`, the version
  also `latest`; a line from `#` on is a comment. A YAML form exists too. **[docs —
  plugin-installation-manager-tool README, 2026-12-01]**
- With no version the tool takes the latest, from the update center specific to the core in the
  image's war when one exists, else from `updates.jenkins.io`. **[docs —
  plugin-installation-manager-tool README, 2026-12-01]**
- Whether that skips a plugin version needing a newer core than the image's, or fails the build,
  the README doesn't say. **[unverified]**
- It resolves each plugin's dependencies itself, at their latest versions unless `--latest=false`.
  **[docs — plugin-installation-manager-tool README, 2026-12-01]**
- It downloads into `/usr/share/jenkins/ref/plugins`, which it deletes and recreates on every run.
  **[docs — plugin-installation-manager-tool README, 2026-12-01]**
- At start the container copies what `/usr/share/jenkins/ref` holds into `JENKINS_HOME`, overwriting
  no file already there unless the reference file is named `<name>.override`. **[docs —
  jenkinsci/docker README, 2026-12-01]**
- A plugin is the exception: the image's replaces the one in `JENKINS_HOME` when it is newer and
  nobody upgraded that plugin from Jenkins' UI, which a marker file records; `PLUGINS_FORCE_UPGRADE=true`
  replaces it even then. **[docs — jenkinsci/docker README, 2026-12-01]**
- A plugin left in `JENKINS_HOME` after it leaves the image stays there, loaded and never upgraded
  again: neither README mentions removing one. **[unverified]**
- The image's README recommends Jenkins Configuration as Code for configuring Jenkins, and names no
  way to skip the setup wizard. **[docs — jenkinsci/docker README, 2026-12-01]**
- `-Djenkins.install.runSetupWizard=false` in `JAVA_OPTS`, with `CASC_JENKINS_CONFIG` naming a YAML
  outside `ref/`, started Jenkins with no wizard, configured by the YAML: one executor, sign-up off,
  the one local user, 403 to an anonymous request. **[verified 2026-12-01, `lts-jdk21`]**
- JCasC replaced `${admin-password}` with the content of `/run/secrets/admin-password`, its trailing
  newline trimmed: the password without it signed in, the password with it was refused.
  **[verified 2026-12-01, `lts-jdk21`]**
- The image's `jenkins.sh` passes `-Djenkins.model.Jenkins.slaveAgentPort=50000`, yet with JCasC's
  `slaveAgentPort: -1` nothing listened but 8080. **[verified 2026-12-01, `lts-jdk21`]**
- `configuration-as-code`, `git`, `timestamper`, `build-timeout` and `mailer` came with 35
  dependencies, 40 plugins in all, `credentials` among them. **[verified 2026-12-01]**
- At `-Xmx256m` and idle, the container used 457 MiB. **[verified 2026-12-01, `lts-jdk21`]**
- Neither README says whether an image is published only with a Jenkins release, or also when its
  Debian base or its JDK moves. **[unverified]**
- The git plugin clones with the command-line `git`: a job's log shows `git init` and `git fetch` as
  commands, so the TLS client that fetches a registered repo is git's libcurl, not Jenkins' JDK.
  **[verified 2026-12-01]**
- A git plugin job checks out a `git://` URL, served by `git daemon` on the host and reached at
  `admin.int`'s gateway, and its poll sees a push to it. **[verified 2026-12-01]**
- It refuses a local path or `file://` unless `hudson.plugins.git.GitSCM.ALLOW_LOCAL_CHECKOUT` is
  set. **[unverified]**
- A build's `logText/progressiveText` carries Jenkins' console notes encoded in place: `Started by
  user` is followed by `ESC[8mha:////…ESC[0m` and then `admin`. **[verified 2026-12-01]**
- Ubuntu 26.04's archive has no Jenkins: `apt-cache policy jenkins` shows no candidate. It comes
  from pkg.jenkins.io's own apt repository or as the `.war`. **[verified 2026-12-02, Ubuntu
  26.04]**
- A freestyle job's shell step runs its script under `sh -xe` unless the script starts with `#!`,
  so every line is traced into the build log, an `export` of a secret included; a script starting
  `#!/bin/sh -e` traced only what it `set -x` for. **[verified 2026-12-02, `lts-jdk21`]**
- Jenkins writes a job's `config.xml` 0644. **[verified 2026-12-02, `lts-jdk21`]**
- Deleting a job through `doDelete` keeps its workspace on the built-in node: `workspace/<job>`,
  the last checkout, stayed after the job was gone. **[verified 2026-12-02, `lts-jdk21`]**
- A POST to the job's `doWipeOutWorkspace` just before removed it, and nothing was left under
  `workspace/`; on a job never built it answered with success too. **[verified 2026-12-02,
  `lts-jdk21`]**
- A job's SCM poll resumed after a reboot of the box restarted Jenkins' container: a commit after
  it started a build "by an SCM change" within the poll's 5 minutes. **[verified 2026-12-02,
  `lts-jdk21`]**
- The git client plugin verifies an SSH host key by one of four strategies, *Accept first
  connection*, *Known hosts file*, *Manually provided keys* and *No verification*, and defaults to
  *Known hosts file*. Configuration as code sets the third as
  `security.gitHostKeyVerificationConfiguration.sshHostKeyVerificationStrategy.manuallyProvidedKeyVerificationStrategy.approvedHostKeys`,
  `known_hosts` lines in a block scalar. **[docs — jenkinsci/git-client-plugin README, 2026-12-03]**
- Under the default, with no `known_hosts` in Jenkins' home, a clone of `git@github.com:` logged
  "Verifying host key using known hosts file" and failed with "No ED25519 host key is known for
  github.com and you have requested strict checking. Host key verification failed.": it neither asks
  nor accepts. **[verified 2026-12-03, git-client 6.7.1]**
- With the manual strategy, the log reads "Verifying host key using manually-configured host key
  entries"; github.com and gitlab.vaadin.com, each pinned by its ed25519 line alone, got through to
  the sign-in, and bitbucket.org, not listed, failed "Host key verification failed". Jenkins keeps
  the setting in `org.jenkinsci.plugins.gitclient.GitHostKeyVerificationConfiguration.xml`.
  **[verified 2026-12-03, git-client 6.7.1]**
- A job's SCM names an SSH credential by `credentialsId`; the clone logs "using GIT_SSH to set
  credentials" and passes the key in a temp file under `workspace/<job>@tmp`, and after the clone no
  file under `workspace*` held it. `doWipeOutWorkspace` leaves that `@tmp` folder, empty.
  **[verified 2026-12-03, `lts-jdk21`]**
- A script POSTed to `/scriptText` removed it, `WorkspaceList.tempDir(ws).deleteRecursive()` on the
  job's workspace, and ran without error on a job that had none. A script that throws is answered
  200, with the stack trace as the output. **[verified 2026-12-03, `lts-jdk21`]**
- A job whose credential is gone logs `Warning: CredentialId "<id>" could not be found.` and clones
  without one, and then without the pinned host keys too: plain `ssh` failed "Host key verification
  failed". **[verified 2026-12-03, `lts-jdk21`]**
- The credentials plugin's REST API, on Jenkins' own store and its global domain: a POST of a
  credential's XML to `credentials/store/system/domain/_/createCredentials` creates it, to
  `…/credential/<id>/config.xml` replaces it, and a POST to `…/credential/<id>/doDelete` deletes it;
  a GET of `…/credential/<id>/api/json` answers 404 for none. An SSH key is a
  `BasicSSHUserPrivateKey` of scope `GLOBAL` with a `DirectEntryPrivateKeySource`.
  **[verified 2026-12-03, `lts-jdk21`]**
- Such a credential lands in `jenkins_home/credentials.xml`, and survived
  `docker compose up -d --force-recreate jenkins` with a `casc.yaml` that declares no credentials:
  the next poll cloned with it. **[verified 2026-12-03, `lts-jdk21`]**
- A quiet-down does not outlive a restart: quieted down by the admin's `quietDown` call
  (`shepherd-cli shutdown`), then the box rebooted, Jenkins answered `quietingDown: false` at
  `/api/json` once it was up, with no `cancelQuietDown`. **[verified 2026-12-03, `lts-jdk21`]**

## R_deploy_keys — GitHub's and GitLab's deploy keys, and their SSH host keys

- GitHub: the repo → *Settings* → the sidebar's *Deploy keys* → *Add deploy key*, with a *Title*, a
  *Key* and *Allow write access*. "Deploy keys are read-only by default". **[docs — GitHub,
  "Managing deploy keys", 2026-12-03]**
- GitHub takes a deploy key on one repo only: "You can't reuse a deploy key for multiple
  repositories"; adding one in use is the error *Key already in use*. **[docs — GitHub, "Managing
  deploy keys" and "Error: Key already in use", 2026-12-03]**
- Adding one takes the repo's admin, since only an admin sees its *Settings* tab. **[unverified]**
- GitHub's sudo mode re-authenticates before "adding a new SSH key"; whether before a deploy key
  too, the page doesn't say. **[docs — GitHub, "Sudo mode", 2026-12-03]**
- An organisation can forbid deploy keys; `gh api orgs/vaadin` answers
  `deploy_keys_enabled_for_repositories: true`. **[verified 2026-12-02]**
- GitHub answers a clone with a key it holds on no repo with `git@github.com: Permission denied
  (publickey).`, and so a repo's deploy key once it is deleted. **[verified 2026-12-03]**
- GitHub publishes its SSH host keys in `GET /meta`, `ssh_keys`, with their fingerprints in
  `ssh_key_fingerprints`. **[verified 2026-12-03]**
- GitLab: the project → *Settings* → *Repository* → *Deploy keys* → *Add new key*, for the
  Maintainer or Owner role; *Grant write permissions to this key* is an opt-in checkbox. A deploy
  key is "Shareable between multiple projects, even those in different groups". **[docs — GitLab,
  "Deploy keys", 2026-12-03]**
- gitlab.vaadin.com runs GitLab 19.4.10 Community Edition; deploy keys and deploy tokens are in
  every tier. **[verified 2026-12-02, `glab api version`]**
- gitlab.vaadin.com answers SSH on port 22 with RSA, ECDSA and ED25519 host keys, the same three
  from the dev box and from v-herd.app, and refuses a key it doesn't hold with `Permission denied
  (publickey)`. **[verified 2026-12-03]**

## R_gmail_api — The Gmail API's send-only scope, and Google's refresh tokens

- A token for the scope `https://www.googleapis.com/auth/gmail.send` sends mail as its account and
  cannot read the mailbox. **[docs]**
- Gmail's SMTP takes OAuth only with the scope `https://mail.google.com/`, the whole mailbox; an app
  password opens the whole mailbox too. **[docs]**
- Google drops a refresh token unused for six months, and one that holds a Gmail scope when the
  account's password changes. **[docs — developers.google.com/identity/protocols/oauth2, *Refresh
  token expiration*, 2026-12-03]**
- A refresh token issued under a consent screen that is *External* and in *Testing* lapses after
  7 days. **[docs — the same page, 2026-12-03]**
- Vaadin's Workspace grants `gmail.send` to the owner's Cloud project `v-herd`, whose consent screen
  is *Internal*: with the Gmail API enabled, a *Desktop app* client and no scope declared on the
  consent screen, the consent page asked only to send mail, and one Accept granted exactly that
  scope, with a refresh token. **[verified 2026-12-03]**
- A `users.messages.send` through that token, from `mavi@vaadin.com` to itself, landed in the inbox,
  not spam; revoking the token afterwards worked. **[verified 2026-12-03]**
- A *Desktop app* client takes a loopback redirect, `http://127.0.0.1:<port>`, registered nowhere.
  **[verified 2026-12-03, `gmail-consent`]**
- Google's token endpoint answers a refresh token it never issued with `400 Bad Request`,
  `invalid_grant`. **[verified 2026-12-03]**

## R_build_notifications — Whom CI services mail about a build

- Travis CI mails a build's committer and author "only if they have access to the repository".
  **[docs]**
- Jenkins `email-ext`'s `culprits` recipient provider makes the address from the committer's id and
  checks it against Jenkins' own user registry. **[docs]**
- GitLab mails a pipeline's result to the user who created the pipeline. **[docs]**
- GitHub Actions notifies of a scheduled workflow's runs "the user who initially created the
  workflow". **[docs — GitHub, [Notifications for workflow runs](https://docs.github.com/en/actions/concepts/workflows-and-actions/notifications-for-workflow-runs)]**

## R_heroku_storage — Heroku's dyno filesystem, and S3 through config vars and add-ons

- Read on 2026-12-11: the Dev Center's *Dynos* (updated 2026-08-21), *Using AWS S3 to Store Static
  Assets and File Uploads* (2025-09-10), *Bucketeer* (2024-04-15), *Cloudcube* (2021-04-20) and
  *Active Storage on Heroku* (2024-12-05). **[docs]**
- Each dyno's filesystem is "a fresh copy of the most recently deployed code", and what one dyno
  writes no other dyno sees. ([source](https://devcenter.heroku.com/articles/dynos)) **[docs]**
- "Any files written get discarded the moment the dyno stops or restarts, including automatic
  restarts." ([source](https://devcenter.heroku.com/articles/dynos)) **[docs]**
- A dyno restarts daily, and is replaced at every deploy: "Whenever you replace a dyno or
  when it restarts, which happens daily, all files that aren't part of your application's slug are
  lost." ([source](https://devcenter.heroku.com/articles/s3)) **[docs]**
- The *Dynos* page names no persistent volume, attached disk or other way to keep a file, on Cedar
  or on Fir. ([source](https://devcenter.heroku.com/articles/dynos)) **[docs]**
- The S3 guide has the app's owner bring an AWS account of their own: an IAM user's credentials and
  the bucket's name reach the app as the config vars `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`
  and `S3_BUCKET_NAME`. ([source](https://devcenter.heroku.com/articles/s3)) **[docs]**
- It describes two upload paths, from the browser straight to S3 or through the app, and warns that
  large uploads through a single-threaded app block its web dynos and can cause request timeouts.
  ([source](https://devcenter.heroku.com/articles/s3)) **[docs]**
- For an owner without an AWS account, it points to the Bucketeer add-on.
  ([source](https://devcenter.heroku.com/articles/s3)) **[docs]**
- Bucketeer, run by C2 Industries, "manages your S3 credentials and account" and hands the app
  `BUCKETEER_AWS_ACCESS_KEY_ID`, `BUCKETEER_AWS_SECRET_ACCESS_KEY`, `BUCKETEER_AWS_REGION` and
  `BUCKETEER_BUCKET_NAME`. ([source](https://devcenter.heroku.com/articles/bucketeer)) **[docs]**
- Its page shows the plans `hobbyist` at $5 a month and `standard` at $125.
  ([source](https://devcenter.heroku.com/articles/bucketeer)) **[docs]**
- Removing Bucketeer "will destroy all associated data and cannot be undone"; an export beforehand
  is the owner's, with an S3 client. ([source](https://devcenter.heroku.com/articles/bucketeer)) **[docs]**
- Cloudcube, run by CLOUDFORGED, gives an app a "cube": a key prefix inside its own shared buckets,
  not a bucket, reached through `CLOUDCUBE_URL`, `CLOUDCUBE_ACCESS_KEY_ID` and
  `CLOUDCUBE_SECRET_ACCESS_KEY`. ([source](https://devcenter.heroku.com/articles/cloudcube)) **[docs]**
- A Cloudcube file is public when a directory named `public` appears anywhere in its path, and
  private otherwise. ([source](https://devcenter.heroku.com/articles/cloudcube)) **[docs]**
- Removing Cloudcube loses every file in the cube.
  ([source](https://devcenter.heroku.com/articles/cloudcube)) **[docs]**
- Rails' Active Storage keeps uploads on the local disk by default, where they "will not persist
  after the application is restarted"; Heroku's guide moves them to S3, through Bucketeer's config
  vars. ([source](https://devcenter.heroku.com/articles/active-storage-on-heroku)) **[docs]**
- None of the five pages offers file storage that Heroku runs itself: a file outlives its dyno only
  in the owner's AWS account or an add-on vendor's, and Heroku's part is the config vars. **[docs]**

## R_dokku — Dokku, as surveyed for retiring shepherd-traefik

- Checked against Dokku v0.38.27, released 2026-08-12 and the current release on 2026-09-09, with
  its `builds` plugin read at that tag and its builders at `dokku/dokku@master` that day. MIT, 32.1k
  GitHub stars. ([source](https://github.com/dokku/dokku)) **[docs]**
- Bash and Go plugins, with no control-plane database: its state is files under `/home/dokku` and
  git remotes. **[unverified]**
- Apps run as plain Docker containers under stable names, without Swarm. **[unverified]**
- An app's builder is one of five: `builder:set APP selected dockerfile|herokuish|pack|lambda|null`.
  ([source](https://dokku.com/docs/deployment/builders/builder-management/)) **[docs]**
- The Dockerfile's path can move within the tree (`builder-dockerfile:set APP dockerfile-path
  .dokku/Dockerfile`), never outside it.
  ([source](https://dokku.com/docs/deployment/builders/dockerfiles/)) **[docs]**
- `builder-null` with `git:from-image` or `git:load-image` deploys an image built elsewhere, Dokku
  only running it. ([source](https://dokku.com/docs/deployment/methods/git/)) **[docs]**
- `git:from-archive` deploys a tree assembled outside any repo.
  ([source](https://dokku.com/docs/deployment/methods/git/)) **[docs]**
- The dockerfile builder's docs show BuildKit cache mounts with a `RUN --mount` example; Docker
  Engine 24 and later need nothing, an older engine `export DOCKER_BUILDKIT=1` in
  `/etc/default/dokku`.
  ([source](https://dokku.com/docs/deployment/builders/dockerfiles/)) **[docs]**
- `docker-options:add APP build '<flags>'` reaches the dockerfile builder, which passes the flags
  through an allowlist and appends them to `docker image build`.
  ([source](https://github.com/dokku/dokku/blob/master/plugins/builder-dockerfile/builder-build)) **[src]**
- The allowlist holds `--build-arg`, `--cache-from`, `--cache-to`, `--secret`, `--ssh`, `--target`,
  `--no-cache`, `--platform`, `--network`, `--memory`, `--shm-size`, `--ulimit`, `--label`,
  `--progress`, `--provenance` and `--sbom`; any other flag is dropped silently.
  ([source](https://github.com/dokku/dokku/blob/master/plugins/builder-dockerfile/builder-build)) **[src]**
- On Docker 23 and later `docker image build` is buildx (`docker image build --help` prints `Usage:
  docker buildx build` and lists `--cache-to`), so a per-app `type=local` cache export works.
  **[verified 2026-09-09, Docker 29.1.3]**
- The herokuish builder hands the same build options to `docker container create`, where they are
  container options; that is what the docs' "does not support mounted volumes" note is about.
  ([source](https://github.com/dokku/dokku/blob/master/plugins/builder-herokuish/builder-build)) **[src]**
- The herokuish builder creates a Docker volume `cache-$APP` per app, mounts it at `/cache` and
  sets `CACHE_PATH=/cache`; the app never learns the volume's name.
  ([source](https://github.com/dokku/dokku/blob/master/plugins/builder-herokuish/builder-build)) **[src]**
- `dokku repo:purge-cache APP` empties that one app's cache.
  ([source](https://dokku.com/docs/advanced-usage/repository-management/)) **[docs]**
- The pack (Cloud Native Buildpacks) builder passes `--cache` and `--cache-image` to `pack`.
  ([source](https://github.com/dokku/dokku/blob/master/plugins/builder-pack/builder-build)) **[src]**
- `resource:limit --cpu --memory` caps an app's containers, and `--process-type build` its build.
  ([source](https://dokku.com/docs/advanced-usage/resource-management/)) **[docs]**
- An `EXPOSE 8080` in the Dockerfile publishes the app on port 8080; it reaches 80 and 443 only
  after `dokku ports:set APP http:80:8080 https:443:8080`.
  ([source](https://dokku.com/docs/networking/port-management/)) **[docs]**
- `git:sync APP URL` alone fetches and "does not trigger an application build"; `--build` builds on
  every run, `--build-if-changes` only when the ref moved.
  ([source](https://dokku.com/docs/deployment/methods/git/)) **[docs]**
- Nothing in Dokku runs `git:sync` on a schedule; a poll is a host cron line.
  ([source](https://dokku.com/docs/deployment/methods/git/)) **[docs]**
- The core `builds` plugin, shipped in v0.38.27, keeps each build's output in
  `/var/lib/dokku/data/builds/<app>/<build-id>.log` and in journald as `dokku-<build-id>`.
  ([source](https://dokku.com/docs/advanced-usage/builds/)) **[docs]**
- It keeps 20 records per app; `builds:set [--global|<app>] retention N` changes that.
  ([source](https://dokku.com/docs/advanced-usage/builds/)) **[docs]**
- `dokku_setup_build_capture()` redirects the whole deploy with
  `exec &> >(tee -a "$LOG" >(logger -i -t "dokku-${DOKKU_BUILD_ID}"))`, whatever started it.
  ([source](https://github.com/dokku/dokku/blob/v0.38.27/plugins/common/functions)) **[src]**
- `plugins/git/internal-functions` calls it with the source `git:sync`, so a cron-started sync is
  captured too. **[src]**
- The log file outlives journald's rotation. ([source](https://github.com/dokku/dokku/tree/v0.38.27/plugins/builds)) **[src]**
- A bare `builds:output APP` resolves the build from the app's deploy lock, so on an idle app it
  prints `App not currently deploying` instead of the last build.
  ([source](https://github.com/dokku/dokku/tree/v0.38.27/plugins/builds)) **[src]**
- `builds:list` sorts newest first, and its JSON carries each build's `id` and `log_path`.
  ([source](https://github.com/dokku/dokku/tree/v0.38.27/plugins/builds)) **[src]**
- `logs:failed` shows the failed deploy's container, not the build's output.
  ([source](https://dokku.com/docs/deployment/logs/)) **[docs]**
- Up to v0.38.27 a `git:sync` that builds nothing still leaves a build record, which the next deploy
  reaps as `failed` with exit code -1 while pruning older real builds past the retention; v0.38.28
  (#9033) discards such records, except after a `--build` whose clone fails.
  ([source](https://github.com/dokku/dokku/pull/9033)) **[src]**
- An app's deploy lock is exclusive and does not wait: a second deploy of the same app fails at
  once, and deploys of different apps do not contend, so nothing serializes builds box-wide.
  **[src]**
- No per-app metadata is user-settable: `apps:set` takes one key, `disable-autocreation`, globally
  only, and the nearest slot, a config var, is injected into the app's environment. **[src]**
- Dokku "will never manage monitoring", in its maintainer's words.
  ([source](https://github.com/dokku/dokku/discussions/5681)) **[docs]**
- Its interface is its CLI, run over SSH: the `dokku` user's `authorized_keys` uses a forced
  command, so `ssh dokku@host <command>` is the remote interface. **[unverified]**
- It has no HTTP API. **[unverified]**
- Its `*:report` commands take `--format json`: `apps:report --format json` prints a JSON array,
  `[]` with no apps, keyed by flag names with their prefix stripped.
  ([source](https://dokku.com/docs/advanced-usage/docker-options/)) **[docs]**
- A single-value report flag prints one bare value, as in `docker-options:report APP
  --docker-options-build`. ([source](https://dokku.com/docs/advanced-usage/docker-options/)) **[docs]**
- Its official web UI is Dokku Pro, which is paid.
  ([source](https://github.com/dokku/dokku/blob/master/docs/enterprise/pro.md)) **[docs]**
- Of the third-party web UIs on 2026-09-09, only wharf was alive: AGPL-3.0, 262 stars, last pushed
  2026-09-03, by a single maintainer. ([source](https://github.com/palfrey/wharf)) **[docs]**
- Pruvon advertises itself as open source under AGPLv3, but no public repository could be found on
  2026-09-09. ([source](https://pruvon.dev/)) **[unverified]**
- ledokku (MIT, 642 stars), which Dokku endorsed on Twitter in 2021, was last pushed 2023-10-04.
  ([source](https://github.com/ledokku/ledokku)) **[docs]**
- atlas (MIT, 59 stars) was last pushed 2022-01-16, and HarborJS (MIT, 111 stars) 2018-05-27.
  ([source](https://github.com/cywio/atlas)) **[docs]**
- Its proxy is nginx by default; Traefik, Caddy, HAProxy and OpenResty are first-party
  alternatives, chosen per app or globally (`proxy:set --global type traefik`).
  ([source](https://dokku.com/docs/networking/proxy-management/)) **[docs]**
- The Traefik plugin routes by Docker labels on the app's `web` containers;
  `traefik:labels:add APP <directive> <value>` adds labels, and `traefik:show-config` prints the
  generated compose configuration. ([source](https://dokku.com/docs/networking/proxies/traefik/)) **[docs]**
- It issues certificates over Let's Encrypt, TLS-ALPN-01 by default; `traefik:set --global
  challenge-mode dns` with a `dns-provider` and its credentials switches to DNS-01.
  ([source](https://dokku.com/docs/networking/proxies/traefik/)) **[docs]**
- Those credentials are global, and masked in `traefik:report` except under `--format json`.
  ([source](https://dokku.com/docs/networking/proxies/traefik/)) **[docs]**
- The Traefik plugin ignores certificates from the `certs` plugin: it "only supports automatic ssl
  certificates from its letsencrypt integration".
  ([source](https://dokku.com/docs/networking/proxies/traefik/)) **[docs]**
- It declares no wildcard SAN, so each app gets its own ACME order unless `tls.domains` labels are
  added by hand. ([source](https://dokku.com/docs/networking/proxies/traefik/)) **[docs]**
- The official `dokku-letsencrypt` plugin (MIT, 1118 stars) issues wildcards over DNS-01 since
  v0.20.0, through a lego DNS provider; its credentials can be global, but each app is issued its
  own certificate. ([source](https://github.com/dokku/dokku-letsencrypt)) **[docs]**
- The community `dokku-global-cert` plugin (MIT, 20 stars, last pushed 2026-07-20) imports one
  certificate for every new app, applies it to every existing app without one, and re-applies it on
  update; obtaining and renewing it is left to the host.
  ([source](https://github.com/dokku-community/dokku-global-cert/blob/master/README.md)) **[docs]**
- Without a plugin, a `server.crt` and `server.key` in `/home/dokku/tls` serve every app once the
  `ssl_certificate` lines in `/etc/nginx/conf.d/dokku.conf` are uncommented.
  ([source](http://dokku.viewdocs.io/dokku/configuration/ssl/)) **[docs]**
- A managed database, Postgres among them, is a plugin away. **[unverified]**

## R_dokploy — Dokploy, as surveyed for retiring shepherd-traefik

- Checked against Dokploy v0.30.6, released 2026-09-08, with the source read at
  `Dokploy/dokploy@canary`, its default branch, on 2026-09-09, and its user model at the `v0.30.6`
  tag. Pre-1.0, 37.2k GitHub stars. ([source](https://github.com/Dokploy/dokploy)) **[docs]**
- Apache-2.0, except "all content that resides under a `/proprietary` directory", which is licensed
  under `LICENSE_PROPRIETARY`. ([source](https://github.com/Dokploy/dokploy/blob/canary/LICENSE.MD)) **[src]**
- A Node 24 / Next.js control plane in three containers, two of them Docker Swarm services.
  ([source](https://dokploy.com/install.sh)) **[src]**
- `dokploy` is a Swarm service of one replica placed on a manager, publishing 3000 in `mode=host`
  and binding `/var/run/docker.sock` and `/etc/dokploy`. ([source](https://dokploy.com/install.sh)) **[src]**
- `dokploy-postgres` is a Swarm service of `postgres:16`, its password a Docker secret, its data the
  `dokploy-postgres` volume. ([source](https://dokploy.com/install.sh)) **[src]**
- `dokploy-traefik` is `traefik:v3.6.7`, started by a plain `docker run --restart always` on 80 and
  443, TCP and UDP; a Swarm-service variant sits commented out in the installer.
  ([source](https://dokploy.com/install.sh)) **[src]**
- Redis left the control plane in v0.29.9, when the deployment queue moved into memory (#4645);
  #4930 removed the leftover health check and `bullmq`.
  ([source](https://github.com/Dokploy/dokploy/pull/4645)) **[src]**
- The `redis` code still in the tree is the managed Redis service a user can deploy. **[src]**
- Postgres is its only state store: the container runs
  `wait-for-postgres.mjs && migration.mjs && server.mjs`, migrating with drizzle at every start.
  ([source](https://github.com/Dokploy/dokploy/blob/canary/Dockerfile)) **[src]**
- The installer has no setting for an external Postgres; moving it off the box means editing the
  service definition. ([source](https://dokploy.com/install.sh)) **[src]**
- Per-server monitoring, once enabled, starts a fourth container, the `dokploy/monitoring` Swarm
  service (Go and SQLite, an image of about 24 MB).
  ([source](https://github.com/Dokploy/dokploy/blob/canary/packages/server/src/setup/monitoring-setup.ts)) **[src]**
- That monitoring shows CPU, memory, network and disk per service.
  ([source](https://dokploy.com/features/container-server-monitoring)) **[docs]**
- Documented minimum: 2 GB RAM and 30 GB disk, with no CPU figure.
  ([source](https://docs.dokploy.com/docs/core/installation)) **[docs]**
- `dokploy/dokploy:latest` is about 800 MB compressed.
  ([source](https://hub.docker.com/r/dokploy/dokploy/tags)) **[docs]**
- The image is that large because the Docker CLI 28.5.2, Nixpacks 1.41, Railpack 0.15.4, `pack`
  0.39.1, rclone and git-lfs all ship inside the control plane.
  ([source](https://github.com/Dokploy/dokploy/blob/canary/Dockerfile)) **[src]**
- Users report the `dokploy` container idling at 464 MiB fresh on v0.27.1, 633 MiB once configured,
  and 800–850 MiB on v0.28.8; `dokploy-postgres` at 30–60 MB, and `dokploy-traefik` at about 50 MB.
  ([source](https://github.com/Dokploy/dokploy/issues/3755)) **[unverified]**
- The maintainers hold 400–800 MB for the `dokploy` container, about 1 GB for the whole box, to be
  normal. ([source](https://github.com/Dokploy/dokploy/discussions/4728)) **[docs]**
- #3909, closed 2026-04-29, gathered OOM restarts on 2 GB boxes, shaved about 150 MB, and ended with
  a maintainer prototyping a move of the dashboard from Next.js's pages router to TanStack Start on
  Vite. ([source](https://github.com/Dokploy/dokploy/issues/3909)) **[docs]**
- It installs with one command, as root, on Linux and not inside a container:
  `curl -sSL https://dokploy.com/install.sh | sh`.
  ([source](https://docs.dokploy.com/docs/core/installation)) **[docs]**
- The installer aborts if anything listens on 80, 443 or 3000. ([source](https://dokploy.com/install.sh)) **[src]**
- It installs Docker pinned to 28.5.0 if it is missing, and holds the packages with `apt-mark hold`.
  ([source](https://dokploy.com/install.sh)) **[src]**
- It runs `docker swarm leave --force`, then `docker swarm init --advertise-addr <private IP, else
  public>`. ([source](https://dokploy.com/install.sh)) **[src]**
- It force-removes `dokploy-network` and recreates it as an attachable overlay network.
  ([source](https://dokploy.com/install.sh)) **[src]**
- It creates `/etc/dokploy` with mode 777. ([source](https://dokploy.com/install.sh)) **[src]**
- It stores the Postgres password and a Better-Auth secret as Docker secrets.
  ([source](https://dokploy.com/install.sh)) **[src]**
- It ends by printing `http://<ip>:3000`, where the first user registers.
  ([source](https://dokploy.com/install.sh)) **[src]**
- Its environment knobs are `DOKPLOY_VERSION` (`latest`, `canary` or a tag), `ADVERTISE_ADDR`,
  `DOCKER_SWARM_INIT_ARGS`, and `ENDPOINT_MODE=dnsrr` for kernels without IPVS.
  ([source](https://dokploy.com/install.sh)) **[src]**
- It leaves `/etc/docker/daemon.json` alone. ([source](https://dokploy.com/install.sh)) **[src]**
- Overlay networks take their subnets from the Swarm's own address pool, fixed at
  `docker swarm init`, and the installer passes no `--default-addr-pool` unless
  `DOCKER_SWARM_INIT_ARGS` carries one. ([source](https://dokploy.com/install.sh)) **[src]**
- Apps run as Swarm services, so their containers are tasks named `<app>.1.<task id>` rather than
  under stable names. **[unverified]**
- Traefik's static configuration is a host file, `/etc/dokploy/traefik/traefik.yml`, bind-mounted
  into Traefik and written by the `dokploy` container on its first start, hence the installer's
  `sleep 4`.
  ([source](https://github.com/Dokploy/dokploy/blob/canary/packages/server/src/setup/traefik-setup.ts)) **[src]**
- `traefik-setup.ts` deletes `traefik.yml` when Docker has already created it as a directory.
  ([source](https://github.com/Dokploy/dokploy/blob/canary/packages/server/src/setup/traefik-setup.ts)) **[src]**
- ACME state is kept in `/etc/dokploy/traefik/dynamic/acme.json`.
  ([source](https://github.com/Dokploy/dokploy/blob/canary/packages/server/src/setup/traefik-setup.ts)) **[src]**
- Certificates come over HTTP-01 by default; a wildcard over DNS-01 is a patch to `traefik.yml`.
  ([source](https://www.naps62.com/posts/wildcard-ssl-in-dokploy)) **[unverified]**
- An app's `sourceType` is `github`, `docker` (a prebuilt image), `git`, `gitlab`, `bitbucket`,
  `gitea` or `drop` (an uploaded zip).
  ([source](https://github.com/Dokploy/dokploy/blob/canary/packages/server/src/db/schema/application.ts)) **[src]**
- Its `buildType` is Nixpacks, Railpack, Dockerfile (a path, a context and a target), buildpacks
  (Heroku or Paketo) or static.
  ([source](https://docs.dokploy.com/docs/core/applications/build-type)) **[docs]**
- Build commands can be overridden only through `NIXPACKS_*` and `RAILPACK_*` variables.
  ([source](https://docs.dokploy.com/docs/core/applications/build-type)) **[docs]**
- A build takes build args and secrets, and no other `docker build` flag.
  ([source](https://github.com/Dokploy/dokploy/blob/canary/packages/server/src/db/schema/application.ts)) **[src]**
- It builds by shelling out to `docker build`, BuildKit by default since Docker 23, so an app's
  `RUN --mount=type=cache` lines work, sharing one cache box-wide unless each Dockerfile names an
  `id` of its own. **[unverified]**
- A per-app toggle builds with `--no-cache`. **[unverified]**
- Unbounded growth of unused build cache is filed as #1031.
  ([source](https://github.com/Dokploy/dokploy/issues/1031)) **[docs]**
- A deploy is triggered by a push webhook or by `POST /api/application.deploy`.
  ([source](https://docs.dokploy.com/docs/core/auto-deploy)) **[docs]**
- A Dokploy *Schedule*, a cron task of its own, can call that endpoint.
  ([source](https://docs.dokploy.com/docs/api/schedule)) **[docs]**
- That deploy is unconditional: nothing in the deployment path compares the repo's head with the
  last build's, so there is no build-if-changed (searched for, not found, on 2026-09-09). **[src]**
- Memory and CPU limits are set per app, on its Swarm service.
  ([source](https://docs.dokploy.com/docs/core/features)) **[docs]**
- The container port is a per-app setting. **[unverified]**
- Each deployment's log is a file, `/etc/dokploy/logs/<app>/<app>-<timestamp>.log`, whose path is
  the `logPath` of its `deployments` row.
  ([source](https://github.com/Dokploy/dokploy/blob/canary/packages/server/src/db/schema/deployment.ts)) **[src]**
- It keeps the last 10 deployments per service; `removeLastTenDeployments()` deletes the older ones'
  log files too.
  ([source](https://github.com/Dokploy/dokploy/blob/canary/packages/server/src/services/deployment.ts)) **[src]**
- `deployment.readLogs` returns a deployment's log, taking `deploymentId` and `tail` (default 100,
  max 10 000). ([source](https://docs.dokploy.com/docs/api/deployment)) **[docs]**
- The UI's log viewer has a standing run of "shows nothing" reports: #4305, #2607, #1255.
  ([source](https://github.com/Dokploy/dokploy/issues/4305)) **[docs]**
- The web UI is primary, and the HTTP API behind it is described in OpenAPI.
  ([source](https://docs.dokploy.com/docs/api/deployment)) **[docs]**
- The official CLI, `@dokploy/cli` (MIT, 148 stars, last pushed 2026-09-08), has 449 commands
  generated from the OpenAPI spec, so it covers the whole API.
  ([source](https://docs.dokploy.com/docs/cli)) **[docs]**
- It can restore the whole instance from a backup. ([source](https://docs.dokploy.com/docs/core/backups)) **[docs]**
- Self-hosted, registration closes after the first user, who becomes the `owner` of an
  auto-created organization; a later signup without an invitation fails with "Admin is already
  created". ([source](https://github.com/Dokploy/dokploy/blob/v0.30.6/packages/server/src/lib/auth.ts)) **[src]**
- An owner or admin adds a user by an invitation link, or, self-hosted only, by
  `user.createUserWithCredentials`, which cannot create an owner; neither needs SMTP.
  ([source](https://github.com/Dokploy/dokploy/blob/v0.30.6/apps/dokploy/server/api/routers/user.ts)) **[src]**
- It has three static roles: `owner`, one per organization; `admin`, everything but deleting the
  organization or changing another admin or the owner; and `member`.
  ([source](https://docs.dokploy.com/docs/core/permissions)) **[docs]**
- A `member` is read-only until per-member booleans are ticked (`canCreateProjects`,
  `canDeleteProjects`, `canCreateServices`, …), each `false` by default.
  ([source](https://github.com/Dokploy/dokploy/blob/v0.30.6/packages/server/src/db/schema/account.ts)) **[src]**
- A member sees only the projects, environments and services on its allowlists, empty at first;
  `project.create` puts the new project on its creator's list, and a member deletes only projects
  on it.
  ([source](https://github.com/Dokploy/dokploy/blob/v0.30.6/packages/server/src/services/permission.ts)) **[src]**
- Custom roles are an enterprise feature, behind a licence.
  ([source](https://github.com/Dokploy/dokploy/blob/v0.30.6/packages/server/src/lib/access-control.ts)) **[src]**
- Login is by password, always on, with TOTP and passkeys; API keys are per user.
  ([source](https://github.com/Dokploy/dokploy/blob/v0.30.6/packages/server/src/lib/auth.ts)) **[src]**
- Google and GitHub login are configured on the server, but every UI entry point to them is gated
  on `IS_CLOUD`, so a self-hosted Dokploy offers no Google login.
  ([source](https://github.com/Dokploy/dokploy/blob/v0.30.6/apps/dokploy/pages/index.tsx)) **[src]**
- Enterprise SSO, OIDC or SAML, shows only with a valid enterprise licence.
  ([source](https://github.com/Dokploy/dokploy/blob/v0.30.6/apps/dokploy/server/api/routers/proprietary/sso.ts)) **[src]**
- A managed database is a one-click service. **[unverified]**

## R_coolify — Coolify, as surveyed for retiring shepherd-traefik

- Checked against Coolify v4.3.18, released 2026-09-08 and the latest on 2026-09-09, with the source
  read at `coollabsio/coolify@main` that day. Apache-2.0, 61.6k GitHub stars.
  ([source](https://github.com/coollabsio/coolify)) **[docs]**
- A Laravel (PHP) control plane in four containers: `coolify` (nginx and php-fpm, with s6
  supervising Horizon, the scheduler and the database migrations), `coolify-db`
  (`postgres:15-alpine`), `coolify-redis` (`redis:7-alpine`) and `coolify-realtime` (Soketi and a
  terminal server, on 6001 and 6002).
  ([source](https://github.com/coollabsio/coolify/blob/main/docker-compose.yml)) **[src]**
- All four are mandatory: the app container `depends_on` each of the other three with
  `condition: service_healthy`.
  ([source](https://github.com/coollabsio/coolify/blob/main/docker-compose.yml)) **[src]**
- Its queue cannot leave Redis: `config/queue.php` defaults to `redis`, and production runs
  `php artisan horizon`, which serves Redis queues only, so with `QUEUE_CONNECTION=database`
  deployments are dispatched and nothing drains them.
  ([source](https://github.com/coollabsio/coolify/blob/main/config/queue.php)) **[src]**
- `config/cache.php` defaults to the Redis store.
  ([source](https://github.com/coollabsio/coolify/blob/main/config/cache.php)) **[src]**
- `ScheduledJobManager` locks scheduled jobs by calling the Redis facade directly
  (`Redis::connection('default')->ttl(...)`), with no configuration key in front of it.
  ([source](https://github.com/coollabsio/coolify/blob/main/app/Jobs/ScheduledJobManager.php)) **[src]**
- `HORIZON_ENABLED=false` in the s6 run script only parks the queue worker; the cache and the
  scheduler still need Redis.
  ([source](https://github.com/coollabsio/coolify/tree/main/docker/production/etc/s6-overlay/s6-rc.d)) **[src]**
- Postgres is the only supported database: `config/database.php` defaults to `pgsql`, and SQLite
  appears only as the `testing` connection (`:memory:`) that `phpunit.xml` drives.
  ([source](https://github.com/coollabsio/coolify/blob/main/config/database.php)) **[src]**
- The session driver is `database`, so sessions are kept in Postgres too. **[src]**
- Four of its ~390 migrations are guarded by `getDriverName() !== 'pgsql'` (fillfactor and
  autovacuum tuning, column retypes with `USING …::text`) and would do nothing on another
  database. **[src]**
- It backs up its own database with `pg_dump` of `coolify-db` (`SettingsBackup`,
  `DatabaseBackupJob`), and ships `scripts/upgrade-postgres.sh` for a major-version upgrade.
  **[src]**
- `DB_HOST`/`DB_PORT` and `REDIS_HOST`/`REDIS_PORT`/`REDIS_URL` come from the environment, defaulting
  to `coolify-db` and `coolify-redis`, so Postgres and Redis can run elsewhere but not be absent.
  ([source](https://github.com/coollabsio/coolify/blob/main/config/database.php)) **[src]**
- Restoring an instance's old state takes its Postgres dump and the `APP_KEY` the dump was made
  under. ([source](https://coolify.io/docs/knowledge-base/how-to/backup-restore-coolify)) **[docs]**
- Documented minimum: 2 cores, 2 GB RAM, 30 GB disk.
  ([source](https://coolify.io/docs/get-started/installation)) **[docs]**
- The installer checks disk space (30 GB total, 20 GB free) and only warns when it falls short.
  ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- The stack idles at about 1 GB RAM before the first app is deployed. **[unverified]**
- It installs with one command, as root:
  `curl -fsSL https://cdn.coollabs.io/coolify/install.sh | sudo bash`.
  ([source](https://coolify.io/docs/get-started/installation)) **[docs]**
- `scripts/install.sh` detects the distribution (the Debian, RHEL, Arch, Alpine and SLES families),
  installs `curl wget git jq openssl`, and installs Docker if it is missing, requiring 24 or newer.
  ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- It writes `/etc/docker/daemon.json`: json-file log rotation, and `default-address-pools` of
  `10.0.0.0/8` in /24s. ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- An already-configured `default-address-pools` is kept unless `DOCKER_POOL_FORCE_OVERRIDE=true`.
  ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- It creates `/data/coolify/{source,ssh,applications,databases,backups,services,proxy,sentinel,images}`,
  owned by uid 9999, mode 700.
  ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- It downloads `docker-compose.yml`, `docker-compose.prod.yml`, `.env.production`, `upgrade.sh` and
  `upgrade-postgres.sh` from `cdn.coollabs.io`, and generates `APP_ID`, `APP_KEY`, `DB_PASSWORD`,
  `REDIS_PASSWORD` and the `PUSHER_*` values with `openssl`.
  ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- It generates an ed25519 key pair and appends it to root's `authorized_keys`: Coolify manages
  even the host it runs on over SSH.
  ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- It ends by printing `http://<ip>:8000`, where the first user registers and becomes the root user.
  ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- The manual install ends in `docker network create --attachable coolify` and a
  `docker compose up -d` of the two compose files with `/data/coolify/source/.env`.
  ([source](https://coolify.io/docs/get-started/installation)) **[docs]**
- The installer starts no reverse proxy, only creating `/data/coolify/proxy/dynamic`; Coolify starts
  its Traefik, `coolify-proxy`, when the server is onboarded in the UI.
  ([source](https://github.com/coollabsio/coolify/blob/main/scripts/install.sh)) **[src]**
- It attaches that proxy to each resource's network with `docker network connect <uuid>
  coolify-proxy`. **[src]**
- Its proxy is Traefik or Caddy, and the docs carry a recipe that switches Traefik's certificate
  resolver to a DNS challenge and declares a wildcard.
  ([source](https://coolify.io/docs/knowledge-base/proxy/traefik/wildcard-certs)) **[docs]**
- Its build packs are Nixpacks, static, Dockerfile, Docker Compose, and Docker Image, which deploys
  a prebuilt image. ([source](https://coolify.io/docs/applications/)) **[docs]**
- Custom install, build and start commands exist for the Nixpacks build pack only.
  ([source](https://coolify.io/docs/applications/)) **[docs]**
- No setting adds a flag to `docker build`, so a build takes no per-app `--cache-to` and no builder
  of its own. ([source](https://coolify.io/docs/applications/)) **[docs]**
- It builds by shelling out to `docker build`, BuildKit by default since Docker 23, so an app's
  `RUN --mount=type=cache` lines work. **[unverified]**
- A cache mount's `id` defaults to its `target`, so such a mount is shared by every app on the box
  unless the app's own Dockerfile names an `id` of its own.
  ([source](https://docs.docker.com/reference/dockerfile/#run---mounttypecache)) **[docs]**
- For a stretch of the v4 betas it passed `SOURCE_COMMIT`, `COOLIFY_CONTAINER_NAME` and
  `COOLIFY_BUILD_SECRETS_HASH` as build args on every build, and nothing cached at all (#7040).
  ([source](https://github.com/coollabsio/coolify/issues/7040)) **[docs]**
- A build arg changes the cache key of every layer whether or not the Dockerfile uses it, which is
  how per-build values broke the cache.
  ([source](https://www.loopwerk.io/articles/2025/coolify-docker-layer-caching/)) **[unverified]**
- It is fixed: build-arg injection is a toggle and `SOURCE_COMMIT` is excluded by default; the docs
  warn that including it "will cause Docker's build cache to be invalidated on every commit".
  ([source](https://coolify.io/docs/applications/build-packs/dockerfile)) **[docs]**
- Coolify deploys are reported to start without a build cache at random, buildkitd's own garbage
  collection evicting unused entries after roughly 48 hours by default.
  ([source](https://www.loopwerk.io/articles/2026/docker-buildkit-cache-coolify/)) **[unverified]**
- A deploy is triggered by a push webhook; a scheduled rebuild is an external cron calling
  `/deploy?uuid=…` with an API token.
  ([source](https://github.com/coollabsio/coolify/discussions/2772)) **[docs]**
- Memory and CPU limits are set per app, under *Advanced*.
  ([source](https://coolify.io/docs/applications/)) **[docs]**
- The container port is a per-app setting, *Ports Exposes*.
  ([source](https://coolify.io/docs/applications/)) **[docs]**
- Apps run as plain Docker containers under stable names, without Swarm; further servers are
  optional and managed over SSH. **[unverified]**
- A build's log is kept in the control-plane Postgres, in the JSON column
  `application_deployment_queues.logs`, one entry per line.
  ([source](https://github.com/coollabsio/coolify/blob/main/app/Models/ApplicationDeploymentQueue.php)) **[src]**
- `logs` is `$hidden` on that model, and `DeployController` makes it visible only to a token with
  `can_read_sensitive`; any other token gets the deployment's metadata without its output.
  ([source](https://github.com/coollabsio/coolify/blob/main/app/Http/Controllers/Api/DeployController.php)) **[src]**
- `GET /api/v1/deployments/{uuid}` returns one deployment; `/applications/{uuid}/logs` is the app's
  runtime output, not its build's.
  ([source](https://github.com/coollabsio/coolify/blob/main/routes/api.php)) **[src]**
- `cleanup:database` runs daily, deleting deployments older than 60 days while keeping the most
  recent 10.
  ([source](https://github.com/coollabsio/coolify/blob/main/app/Console/Commands/CleanupDatabase.php)) **[src]**
- *Sentinel* records per-container CPU and memory history as graphs, though not for Docker Compose
  resources. ([source](https://coolify.io/docs/knowledge-base/server/sentinel)) **[docs]**
- The web UI is primary, and every action is also in a documented REST API.
  ([source](https://coolify.io/docs/api-reference/api/)) **[docs]**
- The official CLI, `coollabsio/coolify-cli` (Go, MIT, 461 stars, last pushed 2026-09-05), is a
  client of that API. ([source](https://next.coolify.io/docs/cli/what-is-the-coolify-cli)) **[docs]**
- A managed database, Postgres among them, is a one-click resource. **[unverified]**

## R_caprover — CapRover, as surveyed for retiring shepherd-traefik

- Checked against CapRover v1.15.4, released 2026-08-30, with the source read at
  `caprover/caprover@master` on 2026-09-09. Apache-2.0, 15.2k GitHub stars.
  ([source](https://github.com/caprover/caprover)) **[docs]**
- A Node control plane running apps on Docker Swarm behind nginx. **[unverified]**
- An app is a Swarm service; anything its UI does not set, resource limits included, goes in as raw
  *Service Update Override* JSON. ([source](https://caprover.com/docs/service-update-override.html)) **[docs]**
- Its containers are therefore tasks named `<app>.1.<task id>` rather than under stable names.
  **[unverified]**
- An app's build recipe is its `captain-definition`: a `templateId`, a `dockerfilePath`,
  `dockerfileLines` (the Dockerfile inline, as a JSON array), or an `imageName` to deploy prebuilt.
  ([source](https://caprover.com/docs/captain-definition-file.html)) **[docs]**
- `captain-definition` is a file in the deployed tree, so it comes from the repo unless the deployer
  assembles the tarball. ([source](https://caprover.com/docs/deployment-methods.html)) **[docs]**
- It builds through dockerode, not the Docker CLI, passing `version:
  CaptainConstants.configs.defaultDockerBuildVersion` in `DockerApi.buildImageFromDockerFile`.
  ([source](https://github.com/caprover/caprover/blob/master/src/docker/DockerApi.ts)) **[src]**
- That version is `'2'`, BuildKit, so an app's `RUN --mount=type=cache` lines work.
  ([source](https://github.com/caprover/caprover/blob/master/src/utils/CaptainConstants.ts)) **[src]**
- There is no way to pass an extra flag to the build, `--cache-to` included (#664), so the only
  build cache beyond the layer cache is a cache mount the app's own Dockerfile names.
  ([source](https://github.com/caprover/caprover/issues/664)) **[docs]**
- A deploy is triggered by a push webhook; a scheduled rebuild is an external cron calling the
  webhook URL. ([source](https://caprover.com/docs/deployment-methods.html)) **[docs]**
- Certificates are issued per app over HTTP-01 by default. ([source](https://caprover.com/docs/certbot-config.html)) **[docs]**
- DNS-01, and so a wildcard, is reached only through a *Certbot override*.
  ([source](https://caprover.com/docs/certbot-config.html)) **[docs]**
- DNS-01 support has long-open issues, #1444 and #1761.
  ([source](https://github.com/caprover/caprover/issues/1444)) **[docs]**
- A build's log is an in-memory ring buffer per app, `clear()`ed when a build starts and gone when
  `captain` restarts. ([source](https://github.com/caprover/caprover/blob/master/src/user/BuildLog.ts)) **[src]**
- That buffer holds 50 lines (`buildLogSize: 50`), and no setting grows it.
  ([source](https://github.com/caprover/caprover/blob/master/src/utils/CaptainConstants.ts)) **[src]**
- It is readable in the UI and through `appData` while it lasts, by the admin only. **[src]**
- The CLI shows no build log when deploying with an app token.
  ([source](https://github.com/caprover/caprover-cli/blob/master/src/utils/DeployHelper.ts)) **[src]**
- It bundles NetData, which charts the server and, through cgroups, each container.
  ([source](https://caprover.com/docs/resource-monitoring.html)) **[docs]**
- The web UI is primary, over an HTTP API of its own. **[unverified]**
- The official CLI, `caprover` on npm (80 stars, last pushed 2026-09-09), is deploy-focused
  (`deploy`, `login`, `list`, `logs`), with a raw `caprover api` passthrough for the rest.
  ([source](https://caprover.com/docs/cli-commands.html)) **[docs]**
- The container's HTTP port is a per-app setting. **[unverified]**
