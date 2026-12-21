# Decisions

Why Shepherd is the way it is and not otherwise — FAQ-shaped: each entry is a question and its
current answer. Rewrite the answer when it changes; delete the entry when nobody asks any more. An
entry is earned by what it would cost to reverse — reverse it and the README's first paragraph
changes — or by research the next person would otherwise redo (cited as its `R_`). Not an entry:
windows → panels "because that's the trend", this red over that red, `get_foo` over `is_foo?`, the
testing library, the CI host, a version bump — a comment at the site of the choice, or nothing;
nothing about `design/` itself. Cite by slug, `D_<slug>`, never by position; `grep '^## D_'
design/decisions.md` is the index. An entry is as long as its question needs: every road not taken
keeps all of its losing reasons. When you have written an entry, re-read it against the one above
for consistency, and open the doc comments it touches and delete what they already say. The
archived variants decided things for themselves in their own repos, cited here by repo, file and
question, never by slug: a `D_` slug here is always this repo's.

---

## D_docker_traefik — Why plain Docker and Traefik on one box, rather than Kubernetes, Dokku or a PaaS product?

Shepherd runs on one Linux box with Docker, and every part of it but the admin is an off-the-shelf
tool. **The admin**, our own Vaadin web admin, a systemd unit on the host (`D_java_admin`,
`D_admin_on_host`), holds each project's descriptor in `/var/opt/shepherd/admin/projects/<id>.json`
(`D_admin_state`) and converges Docker onto it: it polls each project's repo and builds a change
itself, one build at a time, by a buildpack in a container of its own (`D_poll_scm`,
`D_own_builder`, `D_buildpack`, `D_build_sandbox`), and starts each app as a container on a network
of its own (`D_network_per_project`), which Docker's restart policy keeps up. **Traefik** routes
`https://<id>.v-herd.app` to it through Docker labels, under one wildcard certificate it issues
itself (`D_wildcard_cert`). There is no scheduler and no registry: a container is found again by
its name, which is why the naming contract (`AGENTS.md`) is load-bearing. Everything runs on one
machine by choice; there is no story for a second node.

**Each tool is the smallest off-the-shelf answer to one job**, and the four jobs a cluster would do
— scheduling, isolation, routing, staying up — come from Docker itself: none, a bridge network per
app, labels read by Traefik, and the restart policy. **The per-project build cache, the one
requirement no product met off the shelf, comes from herokuish**, which runs as well under plain
Docker as inside a PaaS (`R_herokuish`). **Traefik needs no proxy file and no reload per app**,
and its ACME client issues the wildcard certificate with nothing else installed. **The poll, the
build queue and the build history are ours**, a few hundred lines in the admin, since the CI server
that did them took more glue than they take to write (`D_own_builder`).

Why not Kubernetes, in any distribution: it was the first implementation, the
[shepherd](https://github.com/mvysny/shepherd) repo that still runs v-herd.eu, and was thrown away
because the cluster's own upkeep dominated running a box of demos: it spends a substantial share
of a small box's CPU on itself and makes the system far more complicated than one host needs. The
rejection is of the model, not of one distribution's weight. Why not Dokku: tried as
[shepherd2-dokku](https://github.com/mvysny/shepherd2-dokku), archived on 2026-12-01 before it
hosted a project. It won on deleting Jenkins for one cron line while a CLI was an acceptable
admin; once the Vaadin web admin came back, Dokku no longer subtracted anything. The box became
Dokku plus the same JVM admin, plus a Dokku backend for it, plus workarounds against a
push-to-deploy tool: a `flock` around every build, since Dokku has no box-wide build limit; a
filter to read past the build records the poll fills; per-app metadata only in config vars that
leak into the app's environment; certbot and a plugin for the wildcard certificate
(`R_dokku`). Why not Dokploy: tried on paper as
[shepherd2-dokploy](https://github.com/mvysny/shepherd2-dokploy); a `Dockerfile` build there takes
no per-app cache flag, so its cache mounts are shared box-wide unless each app's own `Dockerfile`
names them apart, and nothing surveyed shows a per-app cache for its buildpack builds; it also runs
on Docker Swarm, takes about 1 GB for its control plane, is pre-1.0, keeps a proprietary
subdirectory and has no Google login (`R_dokploy`). Why not Coolify: the same `Dockerfile` builds
with no per-app cache flag, four mandatory containers idling at about 1 GB before the first app,
and a release that broke the build cache with per-build args (`R_coolify`). Why not CapRover: a
wildcard certificate and resource limits both need hand-written overrides, and it keeps the last
50 lines of a build's log in memory (`R_caprover`). Why not podman for the apps too, Docker gone: a
rootless app's network lives in a namespace Traefik on the host can't reach, so every app would
need a published port, and rootful podman has no daemon to restart a container, a systemd unit per
app instead. Why not Jenkins for the poll and the builds, as from v1 until 2026-12-03:
`D_own_builder`.

The cost. **Everything between the tools is ours**: the installer, the admin with its poll, queue
and builds, and their tests. **A redeploy stops the old container before it starts the new one**:
accepted, not mitigated, since Shepherd hosts demos and an app down for up to an hour is fine (the
owner, 2026-12-01). **The naming contract and the descriptor are ours to keep consistent with
Docker.** **Traefik's minor version moves by hand**: the weekly upgrade pulls its pinned tag,
`traefik:v3.8`, which brings that minor's patches and no more; Docker and the admin's JRE move in
the same weekly run, the rest of Ubuntu daily (`D_box_upgrade`). **Postgres is ours to run**, a container on the project's network that the
admin starts, where a PaaS makes it a click.

## D_buildpack — Why are apps built by a buildpack from a `Procfile`, never from their own `Dockerfile`?

Every app is built by a buildpack (the owner, 2026-11-19), run by herokuish and by nothing else
(the owner, 2026-12-01), in a container of its own that the admin starts (`D_build_sandbox`),
under the box's one build cap (`D_quota`). The repo
supplies its source, a `Procfile`, usually a `system.properties`, and in a `.env` whatever settings
its buildpack reads, such as `MAVEN_CUSTOM_GOALS`; the admin has no field for them. **A Gradle app
builds for production through a `stage` task** (the owner, 2026-12-01): grouped, depending on
`installDist`, with `productionMode` keyed on its name, and no `GRADLE_TASK` (`R_vaadin_builds`).
**The admin chooses the buildpack** (the owner, 2026-12-01): the one the repo names, as
`BUILDPACK_URL` in its `.env` or in a `.buildpacks`, and otherwise the Java buildpack for a
`pom.xml` or the Gradle one for a `build.gradle` or `build.gradle.kts`, each pinned to a release
tag in `BuildWorker` itself. A repo with none of these is refused, never guessed. The build's cache
is a Docker volume the platform names for the project, `cache-<id>`, and nothing in the repo can
name another. A `Dockerfile` in the repo is never read, for any project.
**The app runs on Heroku's run image, not on the image that built it** (the owner, 2026-12-01):
the built `/app` moves onto `shepherd-runtime`, which is `heroku/heroku:24` with herokuish's
`/start`, and that is committed as `shepherd/<id>`.

**A scheduled rebuild must not download the dependency tree again, and that cache must be the
project's own.** A shared cache has two hazards. Concurrent writers corrupt it: Maven has no
locking on its local repository, and Gradle times out on its lock files. And one project's
artifacts reach another's build: the farm is full of forks of one starter, so two projects
legitimately share a `1.0-SNAPSHOT` coordinate, and over a shared cache the second resolves the
first one's jar in a green build, since Maven never re-verifies what is already in its local
repository (`R_maven_gradle_cache`). Shepherd hosts repos it does not own, so the second hazard is
also lateral movement: a hostile build owns itself anyway, but a shared cache hands it every other
project's artifacts. **Whoever writes the build recipe names the cache.** A `Dockerfile` names its
own cache mounts, and no flag on `docker build` can remap them, so in a repo we don't own,
isolation is that repo's cooperation (`R_dockerfile_cache`). A buildpack never sees a cache name:
the platform mounts the volume, and the buildpack keeps Maven's repository and Gradle's home
inside it (`R_herokuish`). It warms: a Vaadin Boot Maven app built in 169 s cold and 29 s warm.
**A buildpack build can be capped**: it is one container of ours, which a cap around it holds
whole, where BuildKit ignores the caps under `docker build` (`R_buildkit_flags`), so v2's build
caps never applied. **The build runs unprivileged**, as herokuish's own user in a container
with no Docker socket (`D_build_sandbox`), where `docker build` ran the repo's build as root. **herokuish
makes the build one container**, so the image and the cache volume are arguments on our own
command line, and it ships as an image, with no binary from outside Ubuntu's archive
(`R_herokuish`). **A build's
settings go in the repo's `.env`**, beside the code they build, which herokuish loads before it
runs the buildpack (`R_herokuish`, `R_cache_volume`). And in the owner's words, a buildpack is
"way better way to build apps than Dockerfile, and that solves per-project build cache which is a
big thing".

Why not keep the `Dockerfile`, with a per-project cache id as a convention: v2's state until 2026,
isolation only while every repo gets it right, and the failure is a silent green build. Why not
keep it with one shared cache mount and `sharing=locked`: that fixes corruption only. Why not keep
it and rewrite each app's cache mounts before the build: a parser for someone else's `Dockerfile`,
defeated by any syntax it misses. Why not keep it and prune the cache mounts between builds:
enforced, but every build is cold. Why not one buildx builder per project: it does isolate the
mounts, but every builder keeps its own layer cache, and the disk balloons. Why not render the
`Dockerfile` ourselves from a build spec: that is writing a buildpack, base images and an escape
hatch for native dependencies included (rejected on 2026-09-11). Why not a Maven repository proxy:
a sharing answer to an isolation problem; every repo would have to point its build at it, and it
cannot be forced on the network, since Central is https. Why not build in each repo's own CI and
deploy the image: a different product, with no rebuild on the poll and a pipeline for every hosted
project to keep. Why not no cache: a rebuild that downloads the internet is the problem. Why not a
`Dockerfile` as an escape hatch, for the project whose build genuinely needs one or for the
owner's own repos only: it reopens the cache hole for exactly the projects that take it, and is a
second build path to cap and test (the owner, 2026-12-01: herokuish only).

Why not Cloud Native Buildpacks on `heroku/builder:24`, where Heroku itself went: a run image by
design, and one JDK layer shared by the apps on the same JDK, where herokuish puts 211 MB into each
(`R_cnb_lifecycle`). The lifecycle's phases run under our own `docker run`s, the build capped and
without the socket, with no `pack` binary. But Heroku's CNB JVM buildpacks hand Maven and Gradle
only the variables they name: `GRADLE_TASK` is one task, so a Vaadin Gradle app's production flag
would move into its build file, and the licence key reaches no build. The phases are also twice
the build's glue, needed two Docker 29 workarounds in their first afternoon, and add about
25 s to a build (`R_cnb_lifecycle`). `pack` would fold the phases into one command, but it lists
no memory or CPU limit for the build, it is a binary from outside Ubuntu's archive (`R_pack`), and
it runs the same buildpacks. Left for later, not refused. Why not build settings as fields in the admin, named at registration: the repo
contract would stay `Procfile` and `system.properties`, so another builder could take over without
touching a repo, but every setting would be a field in the model, the form and the rebuild check,
where `.env` costs the admin nothing. The admin keeps build-time variables for what a repo must not
commit, the Vaadin licence key.

**The buildpack is picked from the build file because herokuish's own detection builds Vaadin apps
as Node**: it tries Node before Java and Gradle, Vaadin repos commit a root `package.json`, and
the Node buildpack exits 0 without running Maven or Gradle (`R_herokuish`). Picking by `pom.xml` or
`build.gradle` is that detection without Node, a few lines of `BuildWorker`. It costs the typical
repo no line, the admin no field, and keeps the versions in one place, so a bump of the Java or
Gradle buildpack is one commit here, reaching each project at its next build. The admin
passes its pick with `-e` only when the repo names nothing, since a `BUILDPACK_URL` in the
environment makes herokuish ignore a `.buildpacks` (`R_herokuish`). A buildpack the repo names
costs no privilege, since no buildpack can name the cache; what it adds is supply chain, so it is
pinned with `#<ref>`, a third-party one to a commit SHA (`R_herokuish`). Why not a buildpack field in
the admin, required at registration: a field in the model, the form and the rebuild check, filled
in at every registration with what the build file already says. Why not `BUILDPACK_URL` in every
repo's `.env`: a `.env` even in a repo with no settings, and every repo frozen on the version it
named, with a bump a commit in each; an old buildpack may not know a JDK that `system.properties`
asks for. Why not fall back to herokuish's detection when nothing matches: the guess is what
builds nothing, green. Why not tune Node, the Gradle daemon and Kotlin's compiler daemon
down to fit 2 GB: a measurement per kind of app and a knob in every recipe, to save 1 GB that a
box running one build at a time reserves once (`D_quota`).

**The app gets its own image because the build's own image is the build stack**: compilers,
headers, git and the buildpacks, plus whatever the build left in `/tmp` (`R_herokuish`), in every
app. Heroku's run image has none of it, 365 packages against 559 (`R_run_image`), and it is the
split the classic buildpacks are written for: a slug compiled on the build stack and run on the run
stack, which is why the JDK lives in `/app`. The move is a tar of `/app` that the build container
writes on its stdout once `/build` is done, its log going to stderr, into a root `tar -x` of
`app/` alone in a container from `shepherd-runtime`, then `docker commit`, by the admin
as the build ends (`D_own_builder`). The build runs as `herokuishuser` rather than herokuish's
per-build random user, whom no other image knows, and the tar made inside keeps that owner.
**One image per project, and no rollback** (the owner, 2026-12-02): each commit carries the label
`shepherd.project=<id>`; once the new container runs, the admin prunes the project's images that
lost the tag to it, and a delete prunes them all. A build that passes replaces the app for good: a
broken app is repaired by a commit and the build it starts. A build that fails, in the build
container or at the slug's import, leaves the running app and its image as they were, and the
prune never takes an image a container runs (`R_run_image`). Why not commit the
build container, one command: the build stack with every app is what this replaces. Why not
herokuish's `slug generate` and `slug import`: the same move in more commands. Why not
`docker cp -a` into the runtime container: it writes every file as root, and `/start` then
refuses to run (`R_run_image`, `R_herokuish`). Why not a slugs folder, each project's last slug kept
for a redeploy without a build: the last slug is kept already, as the top layer `docker commit`
gives `shepherd/<id>`, and a slug runs only on the herokuish that built it, so a pin bump rebuilds
anyway. Why not leave the old images to the weekly prune: they pile up per build, not per app,
200 to 300 MB each, so a project with ten commits in a week left about 3 GB. Why not keep the
previous build as `shepherd/<id>:previous` for a rollback: nothing rolls back, and it would double
every app's images (the owner, 2026-12-02).

The cost. **Every hosted repo needs files it doesn't have**, colleagues' repos included: a
`Procfile`, usually a `system.properties`, and for some apps a recipe: a `stage` task in a Gradle
build file, a `.env` for Maven (`R_vaadin_builds` has both). **Those files are written for both
Heroku builders**: Heroku's Cloud Native Buildpacks read the `Procfile`, `system.properties`,
`MAVEN_CUSTOM_*` and the `stage` task too (`R_cnb_lifecycle`), which is why the Gradle recipe is a
task and not a `GRADLE_TASK` line, which `heroku/gradle` takes as a single task name; a move to CNB
needs no repo change, short of `.env` settings outside that list. Why not `GRADLE_TASK=clean
installDist -Pvaadin.productionMode` in `.env`, karibu's recipe until 2026-12-01: herokuish runs
it, CNB fails it. **Building from a `Dockerfile` is a dropped feature**, and build args go with it: a
buildpack sees the project's config vars at build time instead. **The admin carries a
detection of its own**: two build files and two pinned versions are ours to keep current, and a
repo that builds with neither Maven nor Gradle has to name its buildpack. **A build needs 3 GB**: a cold Vaadin Gradle build runs Node, failed at 2 GB and
passed at 3 GB (`R_vaadin_builds`, `R_memory_cap`); every build gets the box's one cap, 4 GB by
default, which the box reserves once, for its one build (`D_quota`). **Images are bigger**: each app carries its own JDK, 211 MB under
herokuish (`R_herokuish`). **The runtime image is ours to build**: `shepherd-runtime` holds
herokuish's binary, which must be the build's own version, so a bump of the herokuish pin rebuilds
it, and an app moves onto a new runtime image only at its next build. The admin builds on
the herokuish image `shepherd-runtime`'s label names, so a build never runs ahead of the `/start`
it will run on: `runtime/Dockerfile` can, between a push of a new pin and the next `install`. **Isolation is paid in disk**: a cache volume per project, which nothing collects,
so a weekly purge removes every project's cache (the owner, 2026-12-01). Its cadence is the cache's
real lifetime: a nightly one would defeat the cache, and one fired by a full disk would let a broken
cache live until then. There is no per-project purge and no button for one: a broken cache waits
for the next purge, or for `shepherd-clearcache` run by hand. **A deploy whose `docker run` fails
after the commit leaves the app down**: the old container goes before the new one starts under
its name, and the new image already holds the tag. Accepted (the owner, 2026-12-02): it takes a
broken daemon or a full disk, and closing it would start every restart's container under a second
name.

## D_build_sandbox — Why does each build run in a hardened Docker container of its own, rather than on rootless podman?

**The admin starts each build through the Docker socket it holds**, a fresh container from the
pinned herokuish image (`D_buildpack`), and the repo's code never sees the socket (the owner,
2026-12-03). The checkout and the build-time env vars go in as a tar on its stdin, the slug comes
out on its stdout, and `cache-<id>` is the one thing mounted. `BuildWorker` hardens it: the repo's
code runs as `herokuishuser` with no capability and `no-new-privileges`, herokuish's root keeps
only the few capabilities it needs, the container sits on `build.int`, a network of its own, and a
pids limit caps its tasks, all under the box's build cap and deadline (`D_quota`,
`D_build_timeout`). On the testbed a Maven build and a Vaadin Gradle build passed so, the latter at
157 tasks, and from `build.int` an app's address timed out, the admin on loopback refused, Maven
Central answered and `unshare -U` was refused (`testing.md` → *admin-on-host*).

**Docker's profiles keep the kernel narrower than podman's**: Docker's seccomp profile refuses the
build a new user namespace and any mount, the door recent kernel escapes came through
(CVE-2024-1086, in nf_tables, takes an unprivileged user namespace for its `CAP_NET_ADMIN`
**[unverified]**). Rootless podman, nested or on the host, opens that door for itself, and
containers-common's seccomp profile leaves it open to the build as well (`R_nested_podman`): it
trades a smaller runtime surface for a larger kernel one, and a kernel bug is root under either.
**The move to podman on 2026-12-02 was for Jenkins**, which held the socket, so a hole in it was
root on the box; the build never needed the socket, and the admin, which holds it, starts the build
either way. **A network of its own** reaches the internet, for Maven and npm, and no app
(`R_bridge`); the admin makes it before a build, since the weekly prune removes it whenever no build
is on it. **Only `cache-<id>` is mounted**, so the per-project cache holds until the kernel breaks
(`D_buildpack`). **No deploy key enters the build**: the admin clones, and the checkout goes in
without `.git` (`D_private_repos`). **The cap and an out-of-memory kill are the build container's
own** (`D_quota`): no shared cgroup, no `oom_score_adj` to spare a JVM beside the build, no count of
kills to diff.

Why not rootless podman nested in Jenkins' container, as from 2026-12-02 to 2026-12-03, or in a
fresh builder container per build: four relaxations on the outer container, `seccomp=unconfined`,
an AppArmor profile of ours with `userns,`, `systempaths=unconfined` and `/dev/net/tun`; that
profile on the host, for `install` and `uninstall` to keep; a second image store, herokuish's
1.06 GB again; podman's run state on a tmpfs; and the whole store, every project's cache, in each
builder; all for the larger kernel surface (`R_nested_podman`). Why not rootless podman on the
host, as a build user of its own: no relaxation, and podman would cap each build through the
controllers systemd delegates (`R_nested_podman`, its `--memory` there **[unverified]**), but pasta
opens the build's connections from the host's network namespace, which reaches every app's
container across their networks, Postgres included (a host process does: `R_bridge`; pasta's part
**[unverified]**); keeping it out would take the box's first packet filter (`D_hosting_firewall`),
and a build that escapes lands as a user of the host itself. Why not Docker-in-Docker, or rootful
podman in a container: each needs `--privileged` or the capabilities it is made of, which hands the
build root on the box. Why not Sysbox or gVisor: runtimes from outside Ubuntu's archive.

The cost. **A build that breaks out of its container is root on the host**, through a bug in the
kernel or in Docker's runtime: nothing nests the build a second time. **A build reaches the host's
own ports on `0.0.0.0` and the cloud metadata endpoint**, as every app does
(`D_hosting_firewall`). **A build can't start containers of its own**: no socket and no user
namespace, so a repo whose tests start containers skips them or fails.

## D_poll_scm — Why does the admin poll each repo, rather than take a webhook or a push?

Every five minutes the admin asks each project's forge for the head of its branch, `git ls-remote`,
and queues a build where that is not the commit of the project's last finished build
(`D_own_builder`). A failed build counts as finished, so a broken commit is not built again until
the branch moves. Nothing is triggered by pushing, and nothing needs access to the repo beyond
reading it. A rebuild without a change is *Build now* on the project's page, or `shepherd-cli build`.

**Shepherd hosts repos its operator does not own**: colleagues' demos, example projects and addons.
A webhook needs admin rights on every hosted repo to install it, which a farm of other people's
projects does not have. Push-to-deploy, the Heroku and Dokku model, makes this box each app's
canonical remote, so hosting someone else's repo would mean a mirror and a push mechanism for it;
that inverts who has to cooperate. A poll needs nothing from the repo's owner.

Why not rebuild every project on every tick, changed or not: it would pick up moved dependency
versions and new base images for free, but each tick would then rebuild the whole farm, which is
the load the build cache exists to absorb. Why not build a failed commit again at the next tick:
the commit is the same, and so, almost always, is the failure, mailed every five minutes. Why not
Dokku's `git:sync` from a cron line: tried in shepherd2-dokku, where every tick left a build record
behind and needed a filter to read past (`D_docker_traefik`).

The cost. **Deploy latency is the poll interval**, five minutes, and that is accepted. **Every tick
asks every forge**, one `ls-remote` per project in turn (`D_own_builder`).

## D_own_builder — Why does the admin poll, queue and build itself, rather than Jenkins?

**The admin's `BuildWorker` is the box's builder** (the owner, 2026-12-03): one thread in the web
admin's JVM polls every five minutes (`D_poll_scm`), keeps a queue in which a project waits at most
once, and builds the oldest: it clones the branch, a private repo with its deploy key
(`D_private_repos`), runs herokuish in a fresh container (`D_build_sandbox`) and deploys the slug
itself (`D_buildpack`). Each build is a record and a log in `builds/<id>/` (`D_admin_state`). A
project keeps its last three builds until it goes, the numbers counting on past the pruned ones, so
a number never names two builds (the owner, 2026-12-03). A build that fails, and one that passes
after a failure, is mailed at its end (`D_build_mail`).

**The owner's yardstick, 2026-12-03: "if the amount of glue code is more than if we just wrote it
ourselves, then it's not a glue, it's a complexity."** Jenkins did six things for the box: the poll,
one build at a time, the checkout, the build history, quiet-down before an upgrade, and a backstop
timeout. The glue around them was a REST client of 569 lines, a deploy endpoint with its token, a
credential per private repo, `casc.yaml` and a plugin list, Jenkins' home and password, and the
Jenkins lines of every script. A prototype measured the swap: +1107 −2073 lines against `main`, the
builder about 330 lines without its docs, and a test running eight real builds on local Docker in
six seconds. A JVM and its plugins, a credential store, a token and a second process went; a thread
and a folder of records came.

**One process sees all the state.** Jenkins and the admin were two processes that couldn't see each
other's, so a build called the admin back over HTTP with a token, needed it up at both ends, and
reached `admin.int` to do it; build-failure mail would have polled Jenkins for what its builds did.
Now the deploy is a method call, and the queue, the build under way and a shutdown are the worker's
memory, which the CLI asks for through the control API (`D_control_api`).

**The feature list is closed**: a poll that rebuilds a moved branch, one build at a time, each
project's last builds with their logs, and a memory cap, a CPU cap and a deadline on each build. A
live log, an abort button, parallel builds, retries, webhooks or build parameters would be
redeveloping Jenkins: any of them asked for is the moment to weigh again.

**A restart of the admin ends the build under way, outright** (the owner, 2026-12-03): the stopping
admin removes the build's container, and a starting one removes any a crash left and records a
build still marked under way as aborted. A build is finished only once it passed or failed, so the
first poll of the new admin builds that commit again; the commit recorded is the one the clone
checked out, not the one the poll saw, since the branch can move between the two. On the testbed a
restart 10 s into a build left nothing running, and the next admin built the commit again
(`testing.md` → *admin-on-host*). **A fresh container per build** (the owner, 2026-12-03), never
`docker exec` into a long-lived one: each build starts clean, its cap and its out-of-memory kill are
its own (`D_quota`), and nothing one build leaves reaches the next but its cache.

Why not Jenkins, which polled and built from v1 until 2026-12-03: the glue above; a JVM and its
plugins upgraded weekly from unpinned names (`R_jenkins_image`); the heaviest component on the box,
inside the build cap, which left a build about 500 MB short; and the store of every private
project's key and the token that deployed any project, in the container the builds ran in. Why not
a cron line polling under `flock`, as the Dokku variant had it: a lock, a heartbeat for a poll that
would otherwise die unseen, and a filter for the records its ticks leave (shepherd2-dokku's
`design/decisions.md` → *Why does the admin run on the host rather than as a Dokku app?* and *Why
raise Dokku's build retention and add `last-build` rather than fix the poll?*). Here the lock is one
thread in a JVM that runs anyway, the doctor checks that the admin is up and its builds not shut
down (`D_doctor`), and only builds that ran are recorded. That variant turned down a poll inside the
web admin for building only while the web admin is up; here the admin is a unit systemd restarts
(`D_admin_on_host`), and a box whose admin is down is down for every user anyway. Why not the admin
building and Jenkins only polling, turned down on 2026-12-02 to keep Jenkins the one that clones and
builds: with Jenkins gone, the picture went too. Why not Jenkins' history, three days of every
build: three builds a project, however old, still show the last change that broke it. Why not a
workspace kept per project, as Jenkins kept one, rather than a fresh `--depth 1` clone per build:
one more name per project for the naming contract, to save a shallow clone's transfer, since the
build's cache lives in `cache-<id>` anyway.

The cost. **A restart of the admin ends the build under way**, and every `install-box` restarts it:
the poll builds it again, at the price of the minutes it had run. **Builds run only while the admin
runs**, and a wedged admin holds every build until it is restarted. **The poll is ours, and plain**:
every tick asks every forge in turn, each `ls-remote` cut at a minute, where Jenkins' `H` spread the
polls over the interval and its git plugin carried years of edge cases. **A project deleted during
its clone is not stopped**: no build container exists yet to kill, so the build runs on, makes
`cache-<id>` again and commits `shepherd/<id>` before its deploy fails; a rare window, not closed.
**The tests of the builder need Docker** on the dev box, as the build itself does.

## D_build_mail — Why does the admin mail a failed build to the project's owner and co-admins, from `mavi@vaadin.com` through the Gmail API?

**The admin mails as each build ends** (the owner, 2026-12-03): a failed build as failed, and a
passed one after a failed one as fixed, against the project's build before it, so the build records
are the mail's only memory (`D_own_builder`). A clone that fails is a failed build, so a private
project whose deploy key isn't on the forge yet is mailed like any other (`D_private_repos`); an
aborted build is not mailed, since the next admin builds that commit again and mails its result. A
send that fails is logged and dropped. The mail goes to the project's owner and its
`additionalAdmins`, never to a commit's author; it leaves from `mavi@vaadin.com` through the Gmail
API, with a refresh token for the `gmail.send` scope alone, which the admin holds and no build sees;
and it carries a link to the project's page, never the build's log.

**The recipients are who can act, at addresses someone vouched for** (the owner, 2026-11-18, in
shepherd2-dokku, as v2's Jenkins jobs had it). A commit's author address is whatever the committer
typed, so mailing it would make the box mail any address on the strength of a string in a git
object; the CI services that mail the author first check the address against an account of their
own (`R_build_notifications`). A poll has no actor, and GitHub, for a scheduled workflow, which has
none either, mails the workflow's creator. The owner is who can act on a failure: raise the build
memory, change a build setting, read the log, all in the admin. Many real commits carry an address
nobody reads: `…@users.noreply.github.com`, dependabot, CI committers. And the box mails no address
nobody vouched for: the owner's is the account that signed in, held to vaadin.com
(`D_admin_login`), and only the admin hands a project to another owner. In a team project the owner
is not who broke the build: that is what `additionalAdmins` is for.

**The owner and its co-admins name the co-admins, from vaadin.com alone** (the owner, 2026-12-21).
A co-admin manages the project as the owner does, delete included, so naming another is less than
they can already do, and the one who names an address vouches for it. The admin takes a new
co-admin only in the sign-in domain, `Config.ssoOnlyAllowEmailsEndingWith`: the box still mails no
address outside it, and every co-admin is a colleague who can sign in to act on the mail. One named
but unwanted gets the project's mails until someone takes them off. `canEdit()` ignores case, as
an address typed by hand rarely matches Google's.

**The mail comes from an address colleagues trust, through a token that can only send.** Mail from
`mavi@vaadin.com` passes Google's filters, colleagues trust it, and replies reach the owner. A
stolen `gmail.send` token sends as the owner but cannot read the mailbox, where an app password, or
SMTP's OAuth scope, opens the whole work mailbox (`R_gmail_api`). The token lives in the admin,
never where builds run: a build runs other people's code, and a mail credential it could reach would
let that code mail anyone as a vaadin.com address; a build's container holds its checkout and its
cache and nothing else (`D_build_sandbox`). Vaadin's Workspace grants the scope to the owner's Cloud
project `v-herd`, whose consent screen is *Internal*, so the 7-day lapse of a *Testing* app's tokens
does not apply (`R_gmail_api`). The token is made once on the dev box by `gmail-consent`, a consent
of its own, since the admin's Google sign-in yields an ID token and never an authorization code;
`install-box` carries it to v-herd.app alone, as it does the Cloudflare token, so the testbed mails
nobody. Google drops a refresh token unused for six months, and a box whose builds stay green sends
nothing for that long, so the admin refreshes it as it starts and daily after, and `shepherd-doctor`
reports the last refresh (`D_doctor`).

**The mail carries a link, not the log**: build output can leak a project's settings, so it never
enters a mailbox; the project's page lists its builds with their logs, behind the admin's sign-in.
**A fixed mail** is one comparison, and tells the owner the fix took without opening the admin, as
v-herd.eu's Jenkins does (the owner, 2026-12-03). A failed commit is mailed once, since it is not
built again until the branch moves (`D_poll_scm`).

Why not mail the commit's author too: the reasons above. Why not Jenkins' Mailer with the owner's
app password, as v-herd.eu does, while Jenkins built here: a whole-mailbox credential in the
container where other people's builds ran, and a mail carrying the console log's last 250 lines and
a link no user could open. Why not a dedicated account, say `shepherd@vaadin.com`, whose app
password the admin uses over SMTP: the fallback, should Vaadin's Workspace ever refuse `gmail.send`
to `v-herd`, and still the admin's, never the build's. Its mailbox would hold nothing but
notifications, so the whole-mailbox objection goes; but it costs a Workspace licence, a request to
IT, 2-step verification on a shared account (whose phone?) and a `Reply-To:` the owner, since nobody
reads its inbox, and a thief can still mail anyone as a vaadin.com address. A Google Group added as
a "Send mail as" alias on the owner's account gives a bot-looking From without a licence, and
changes nothing about the credential. Why not Workspace's SMTP relay with the box's IP allowed: no
credential and no code, but then every process on the box can send, builds and apps included, since
they reach the internet; depending on the relay's allowed-senders setting, which nobody has checked,
they could send as any vaadin.com user, and with SMTP authentication it needs an account again, the
fallback above. Why not a send-only mail provider on the box's own domain: the narrowest key, but
mail from an unknown domain reads as phishing at vaadin.com, and it adds a vendor. Why not Slack
direct messages: a Slack app approved in Vaadin's workspace. Why not ntfy: every recipient installs
an app and subscribes to a topic, which nobody will. Why not a red build in the admin and nothing
else: a dashboard nobody opens is not a notification.

The cost. **A dead token stops the mail with no word to the users**: Google drops it when
`mavi@vaadin.com`'s password changes or the app's access is removed (`R_gmail_api`), and a send that
fails is only logged. The doctor tells whoever runs it, and the admin's UI shows nothing (the owner,
2026-12-03); a new token is made by hand: `gmail-consent`, the box's copy deleted, then
`install-box` (`docs/operate/mail.md`). **A failed send is not retried**: the next build's result is
mailed as usual, and a fixed mail compares with the build before it alone.

## D_private_repos — Why does a private repo clone with a deploy key per project, made by the admin?

A private repo, on GitHub or gitlab.vaadin.com and nowhere else (the owner, 2026-12-02), clones
over SSH with an ed25519 key pair the admin makes for that one project. The admin keeps the private
half; the user only ever handles the public half, which the repo's owner adds to the repo as a
read-only deploy key. The admin polls and clones with it, and the build never sees it: the
checkout goes into the build container without `.git` (`D_build_sandbox`). This is the one place a hosted repo's owner must do something for
Shepherd (`D_poll_scm`), once.

**What it buys.**

- **One repo per key, read-only.** GitHub refuses a deploy key already on another repo
  (`R_deploy_keys`), so a key per project is what GitHub wants anyway; GitLab would share one, a key
  per project still holds it to one repo. Both make a deploy key read-only unless write access is
  ticked.
- **No secret crosses the browser**: the public key goes out, nothing comes in.
- **No ownership check to write.** The key's file is named by the project's id, never typed, so
  a project can't name another's. A project registered from someone else's private repo gets a key
  that repo's owner will never add, so it never clones.
- **No box admin per repo, no expiry, no rotation chores.** Revoking is the repo's owner deleting the
  deploy key on the forge.
- **The same on both forges**, checked 2026-12-02: the Vaadin GitHub org allows deploy keys (`gh api
  orgs/vaadin` answers `deploy_keys_enabled_for_repositories: true`), and gitlab.vaadin.com runs
  GitLab 19.4.10 Community Edition (`glab api version`), whose every tier has them. Adding one takes
  a repo's admin on GitHub and a Maintainer on GitLab: a demo's owner usually is; a vaadin org repo
  whose user isn't asks its admin, once.

**Who holds the risk**: a hole in the admin takes every key with it, read access to each private
repo, as under any of the options below; the admin's git and ssh are Ubuntu's, patched by
unattended-upgrades (`D_admin_on_host`). A key per repo bounds it to read access on those repos,
never to a person's account. On the testbed `mvysny/shepherd-private-test` failed its first build
with `Permission denied (publickey)`, and cloned and built once its key was on GitHub (`testing.md`
→ *build-edges*).

**Where the pieces live** (the owner, 2026-12-03):

- **The descriptor holds the flag alone, `gitRepo.private`, neither half of the key.** A private
  half there would ride `D_admin_state`'s edit path, `show -p <id>` → an editor → `update -f -`,
  through the operator's terminal and temp file, and every `update` would have to bring it back
  intact, with no good meaning for a file that dropped it; and every listing and `validate()` loads
  every descriptor, so the key would travel wherever a project is printed or logged. The public half
  is derived, `ssh-keygen -y`: a stored copy is one that can disagree.
- **The private half lives in the admin's state, `deploy-keys/<id>`**, 0600 in a 0700 folder, the
  admin's user's (`D_admin_on_host`). The project's page shows the public key for as long as the
  project lives, derived from it. Uninstall removes it with the rest of the admin's state
  (`D_admin_state`); after a reinstall each private project's owner adds a new key.
- **`Projects` makes the pair, with `ssh-keygen` from Ubuntu's `openssh-client` on the host**,
  rather than hand-encoding OpenSSH's private-key format, or a library for it.
- **The web form makes the key when *private* is ticked, not at *Save***, and hands it to
  `Projects.create`, so the key is on the forge before the first build clones. The CLI has no such
  moment: `create` makes one and prints it, and the first build fails until the owner adds it.

**A private repo takes its SSH URL, and an SSH URL a private repo**: no forge serves SSH without a
key. Since a project's URL can't change after it is created, neither can `private`: switching
between the two is deleting the project and registering it again.

**SSH checks the forge against host keys this repo pins**, in `BuildWorker`, written to a
`known_hosts` of the admin's own and handed to `ssh` with `StrictHostKeyChecking=yes`; any other
host is refused, never asked about and never trusted at first sight. The keys are public, fine in a
public repo; a forge that changes its key is updated there by hand (the owner, 2026-12-03), and
another forge is one more line. The ed25519 key alone, which OpenSSH then negotiates. Each came
from where it can't be forged:

- github.com's from `gh api meta` (`ssh_keys`), GitHub's own API over TLS, 2026-12-03:
  `SHA256:+DiY3wvvV6TuJJhbpZisF/zLDA0zPMSvHdkr4UvCOqU`.
- gitlab.vaadin.com's from `ssh-keyscan` on the dev box, 2026-12-03, the key the owner's own
  `known_hosts` took on earlier connections, and the one `ssh-keyscan` on v-herd.app saw the same
  day: `SHA256:rTcVivhQFIUoK6C/Na5e/Bv0eEoThwF6Pw4LV7wH2AQ`. v-herd.app reaches it over SSH, on
  port 22 at the host the https URL names.

Why not **a token the user pastes**: GitHub's are the weak half. A classic token's `repo` scope
opens everything its owner reaches; a fine-grained one belongs to a person, expires, acts as them,
dies when they leave, and the org may require an owner to approve it. And the user carries a secret
into the admin. GitLab's deploy token is as good as a deploy key (one repo, `read_repository`, no
person behind it, https so no host keys), and would have been the fallback for GitLab alone, had
the box not reached gitlab.vaadin.com over SSH.

Why not **a GitHub App**, what Vercel, Netlify and Render do: installed on a repo with a click, it
lets the platform mint a token per clone that lasts an hour. **The ownership gap**: users sign in to
the admin through Google (`D_admin_login`), so Shepherd can't tell who installed the app on GitHub,
and once it sits on a vaadin org repo any Vaadiner could register a project from it; closing that
needs a GitHub sign-in on top. And a vaadin org owner approves each installation, and GitLab gets
nothing from it.

Why not **a machine user**, v1's way: one SSH key, invited read-only to each repo, the box's admin
clicking it into v1's Jenkins and typing its UUID into each project. One key opens every repo it was
invited to, a project can point at any of them, so no ownership check is possible, and the box's
admin is in the loop once per repo.

The cost. **A forgotten key is a failed build**, `Permission denied (publickey)` in its log, and
nothing tells the user sooner. **Each private project's owner adds a key once**, again after a
reinstall, and every v-herd.eu private project's owner at the cutover. **Another forge is a code
change**, a pinned host key.

## D_network_per_project — Why one Docker network per app, with Traefik on the host's network?

Each app runs on a private bridge network of its own, `<id>.shepherd`, with nothing else on it, its
Postgres aside once there is one. A build gets a network of its own too, `build.int`, which no app
joins (`D_build_sandbox`), and the admin runs on the host, on loopback (`D_admin_on_host`).
**Traefik joins none of them**: it runs on the host's network and reaches
each container by its IP (the owner, 2026-12-01). The admin creates a project's network, if it is
missing, before every `docker run` of the app. The installer writes enlarged
`default-address-pools` into `/etc/docker/daemon.json`.

**The apps are mutually untrusted**: other people's example projects and addons, each listening on
8080, on one Docker daemon beside the admin, which holds the Docker socket and every deploy key. On
a network of its own an app reaches neither another app nor a build, nor the admin on the host's
loopback (`R_bridge`). Through Traefik an app reaches another only as the internet does, at its
public URL, so nothing routed may be private: the admin's control API has no route, and Traefik has
no API (`D_hosting_firewall`, `D_control_api`).

**On the host, Traefik reaches every network without joining one.** Docker's isolation drops
packets forwarded from one bridge to another; a host process sends its own, and a reverse proxy on
the host reached apps on isolated networks (`R_bridge`, `R_traefik`), which is how Dokku's nginx
works. So Traefik has no attachments to lose: a compose recreate, a new Traefik image, a daemon
restart and a reboot all leave routing as it was, and Traefik is upgraded like any compose service.
The apps reach it at their gateway on :80 and :443, as they reached its container before.

Why not Traefik in a container attached to every `*.shepherd` network, as v2 runs it: a compose
recreate of Traefik brings it back on `admin.int` alone, and every app answers 502 while its route
still shows; it took an invariant (restart Traefik, never recreate it), a repair script,
`shepherd-traefik-connect-networks`, and an upgrade path of its own, all for a problem the host
network does not have. Why not one shared network for all apps: the simplest, but every app could
reach every other app's 8080 and the build. Why not one shared network with
`enable_icc=false`: it walls the apps off from each other as well as a network each does
(`R_bridge`), and from their own Postgres too. Why not Docker's default `bridge`: the shared
network again, and no DNS by container name.

The cost. **Docker's default address pools cap the box at about 29 networks**, 28 projects once
`build.int` is taken, so the installer enlarges them; the setting takes effect when the daemon
starts, so it must be in place before the 29th network is wanted (`R_address_pools`). **Nothing
keeps an idle network alive**: a project with no container, its first build pending or failed, has
a network no container uses, which the weekly `docker system prune` deletes; hence the admin
creating it before each start. **Traefik shares the host's network namespace**, so whatever it
listens on is on the host; it holds the Docker socket, root on the box, either way.

## D_hosting_firewall — Why does the hosting provider's firewall guard the box, with no ufw and no firewall rules of ours?

**The box's only packet filter is the hosting provider's firewall**, the Hetzner Cloud Firewall on
v-herd.app, in front of the machine, admitting SSH, http and https. On the box, ufw stays off and
nothing of ours writes iptables or nftables rules; Docker writes its own (the owner, 2026-12-01).
What the box serves itself and is not public listens on loopback or nowhere: Traefik has no API or
dashboard, and the admin listens on 127.0.0.1 alone (`D_admin_on_host`).

**A host firewall and Docker collide**: Docker writes the kernel's rules for its networks and
published ports, and "Docker and ufw use firewall rules in ways that make them incompatible with
each other", traffic to a published port being diverted before ufw's rules see it (`R_bridge`).
Then there is the order the two load their rules in at boot. Finding out what goes subtly wrong
between them is time the owner won't spend; v-herd decided the same for its boxes (v-herd's
`design/decisions.md` → *Why a Hetzner Cloud Firewall rather than ufw on the box?*).

Why not narrow rules of our own instead of ufw, in `DOCKER-USER` for what containers forward and
`INPUT` for the host, to keep the containers off the metadata endpoint and the host's ports: still
hand-written rules beside Docker's, made to survive reboots and daemon restarts by a unit of ours,
against a firewall backend that on nftables may have no `DOCKER-USER` chain at all (`R_bridge`),
and the threat they answer is one compromised demo. Why not Traefik's API bound to loopback, to be
reached over an SSH tunnel: nobody needs the dashboard (the owner, 2026-12-01), and an API that
exists is one more thing in the one process every app can reach.

The cost. **What a container sends to the host or the provider never reaches the hosting
firewall**, which filters the machine's traffic from outside. So every app and every build reaches
the host's sshd (keys only) and anything listening on the host's `0.0.0.0`, through its gateway
(`R_bridge`), and the cloud metadata endpoint, `169.254.169.254`, which on Hetzner serves the
server's cloud-init user-data **[unverified]**: nothing secret goes into the user-data.

## D_wildcard_cert — Why one wildcard certificate that Traefik issues over Cloudflare DNS-01, and why does the testbed serve a self-signed one?

**A new app is on https the moment Traefik sees its container, and nobody orders a certificate per
app, ever.**

- **One certificate for `*.v-herd.app`, with `v-herd.app` as its second name**, since a wildcard
  does not cover the apex (`R_tls_wildcard`). The pair and the resolver are the `https`
  entrypoint's TLS defaults, so every router on it for a name under v-herd.app, the apps' and the
  admin's alike, shares the one certificate and carries no TLS label of its own: a router's own `tls` labels replace the
  entrypoint's settings, resolver included, rather than add to them, and Traefik orders the pair
  once however many routers inherit it (`R_traefik_tls`).
- **Traefik's own ACME client issues and renews it**, through the resolver `default_shepherd` with
  the DNS-01 challenge against Cloudflare, and keeps it in `acme.json` under
  `/var/opt/shepherd/tls-certificates`. The ACME email is `config.json`'s `adminEmail`.
- **The zone is v-herd.app's, at Cloudflare, where the domain is registered** (Cloudflare Registrar,
  2026-12-02): `@` and `*` A records pointing at the box, DNS only. Proxied, Cloudflare would
  terminate TLS in front of the box, which is another design. The box holds one API token, scoped to
  that one zone: DNS edits, and reading the zone, which lego needs to find it (`R_dns_api`). It is
  `/etc/shepherd/traefik/cloudflare-token`, root-only, which lego reads through
  `CF_DNS_API_TOKEN_FILE`.
- **The token comes from the dev box**: `install-box` carries `~/.config/shepherd/cloudflare-token`
  in its push when it installs v-herd.app, and refuses to install v-herd.app without it; the
  installer keeps it when the box has none, and never replaces one. A fresh box, a box after
  `uninstall` and the rehearsal (`design/testing.md`, level 3) all get it with no step by hand.
- **The testbed serves a self-signed wildcard for `shepherd2.test`**: the installer makes it with
  `openssl` into `/var/opt/shepherd/tls-certificates`, and Traefik serves it as its default
  certificate through its file provider, the one place a certificate file is configured
  (`R_traefik_tls`); no resolver on the entrypoint, no token, password sign-in (`D_admin_login`).
  Everything else is v-herd.app's: Traefik's flags, the router labels, the `https://` URLs. The
  admin knows no mode. **One set of Traefik flags serves both**, in `docker-compose.yaml`, and the
  installer writes what differs into `.env` beside it: the domain, and the entrypoint's resolver,
  `default_shepherd` on v-herd.app and empty on the testbed, which Traefik takes as none
  (`R_traefik_tls`). The file provider reads a folder there, which holds the testbed's certificate
  and is empty on v-herd.app; the resolver is declared on the testbed too, and idles there. A check
  verifies the certificate with `curl --cacert`, never `-k` (`design/testing.md`). Which of the two
  a box runs is fixed at install by the domain the installer writes as `hostDNS` (`D_java_admin`),
  and never switched on a live box.
- **Every test box orders from Let's Encrypt staging**: `testbed/testbed install` hands staging's
  directory to `install-box` as `SHEPHERD_ACME_CASERVER`, and `install` writes it into `.env` at
  every run, for both resolvers; unset, as on the real box, it is production's. The https
  rehearsal (`design/testing.md`, level 3) is the testbed installed for v-herd.app, the same flags
  ordering the same wildcard, from staging.

**A wildcard is DNS-01 by definition** (`R_tls_wildcard`), and DNS-01 issues before any app exists,
without the box answering anything. **On `.app`, a certificate error is a dead end**: all of `.app`
is on the browsers' HSTS preload list, so browsers use https from the first visit and give no way
past a bad certificate; a certificate that exists before the first app does is the one shape in
which no app is ever caught without one. **Traefik already terminates TLS and keeps the certificate
it serves**, and its ACME client is lego, with Cloudflare among its providers (`R_dns_api`), so
issuance and renewal are configuration, with no timer, hook or certificate file of ours.
**Cloudflare over GoDaddy**, the provider v2 used: GoDaddy holds its DNS API to accounts with ten or
more domains or a paid plan, and its key reaches every domain on the account, where a Cloudflare
token is scoped to one zone (`R_dns_api`). **One provider**, because each provider is a code path
nobody drills. **Rate limits stop mattering**: one certificate, renewed every sixty days or so, is
far below every Let's Encrypt limit. **The rehearsal orders from staging, set by the testbed rather
than by hand**: production allows five certificates a week for one set of names, counted whichever
account orders (`R_le_rate_limits`), so a rehearsal run a few times, its reinstall included, could
leave the real box without its wildcard for a week; and a hand edit of the compose file comes too
late, since `install` starts Traefik and `install-box` the admin in one run, whose router has
Traefik order at once, and the next push replaces the file. **A mode is its domain, so it is never switched**: no browser
gets past a self-signed certificate on v-herd.app, all of `.app` being preloaded, and
`shepherd2.test`, a reserved name with no public zone, can never get a certificate over DNS-01.
Switching a box is therefore a new `hostDNS`: every app's URL, the `Host` rule baked into every
running container at `docker run`, and the sign-in (`D_admin_login`) — a reinstall in all but name.
**The testbed's certificate is self-signed rather than absent**, so that the certificate is the
only difference: the testbed routes exactly as v-herd.app does, and the https rehearsal
(`design/testing.md`, level 3) is left to test issuance alone. Plain http there, the earlier
answer, put the mode into the admin, which would have written http-only labels and `http://` URLs
on the testbed, so the labels v-herd.app runs would first have run at the rehearsal or on the real
box. **One set of flags, its values in `.env`**, because Traefik takes its static configuration from
one source alone, flags, a file or env vars (`R_traefik_tls`), so the testbed's setting cannot be
laid over v-herd.app's; with two copies of the flags, one per mode, the testbed would drift from
what v-herd.app runs, which is what it is there to catch. **The token travels from the dev box**
because the repo is public and holds no secret, and the dev box already holds the one SSH key that
reaches the box (`D_single_operator`); a file put on the box by hand would be lost to every
`uninstall` and missing on every new box, a step nobody does often enough to remember.

Why not Traefik's generated certificate on the testbed, which costs nothing: a check can pass it
only with `curl -k`, which accepts any certificate, so it cannot tell the wildcard from the
fallback. Why not Pebble, Let's Encrypt's test CA, on the VM: Traefik's ACME client would run, but
against some DNS provider other than Cloudflare, so the token and the zone, the parts that break on
the real box, would stay untested. Why not a certificate per app over HTTP-01 or TLS-ALPN-01, a resolver's usual setup: an ACME order
per app at its first start, every one counted against Let's Encrypt's limits and all of them
ordered again on a fresh box, and on `.app` an app whose order fails cannot be opened at all. Why
not certbot beside Traefik, the Dokku variant's answer, chosen there because nginx has no ACME
client: here it is a second ACME client on the host, with a deploy hook and a file-provider
configuration of ours to hand Traefik each renewal, for what Traefik's resolver does in its own
process; and Ubuntu's `certbot-dns-cloudflare` runs on a `cloudflare` library its upstream excludes
(`R_dns_api`). Why not lego beside Traefik: the same client Traefik embeds, run a second time by us,
with no timer of its own, and in Ubuntu's archive a major version behind, on 24.04 at least
(`R_dns_api`). Why not another DNS provider: v-herd.app is registered at Cloudflare, so its zone is
there with nothing to move; no provider besides GoDaddy was weighed against it. Why not a compose
override per mode, picked by `.env`: Compose replaces a service's `command` rather than merging it
(`R_install`), so the override would carry Traefik's every flag again, the drift above. Why not the token copied
onto the box by hand: the step that every new box and every reinstall forgets.

The cost. **A wildcard covers no custom domain**; those get a certificate each, over HTTP-01
(`D_custom_https`). **The zone is tied to Cloudflare**; moving it is a change to the resolver's
configuration and a new token, not a flag. **A DNS API token lives on the box**, root-only, and on
the dev box; it can rewrite the zone, which makes it a bigger secret than any certificate, and one
more reason `D_single_operator` holds. **A new token reaches the box by hand**: the installer never
replaces the one it has, so rotating it is deleting the box's file, `install-box` again, and a
restart of Traefik. **The testbed exercises TLS but not issuance**: the resolver, the token
and Google sign-in first run on a box with a real zone.

## D_custom_https — Why does each custom domain get its own certificate over HTTP-01, on a router of its own?

**A project's own domain is on https once its DNS points at the box; nobody does anything else.**

- **A second resolver, `custom_domains`**, beside the wildcard's `default_shepherd`: Let's Encrypt
  over HTTP-01 on the `http` entrypoint, in the same `acme.json`, with the same email
  (`prod-box/docker-compose.yaml`). The file keeps each resolver's account and certificates under
  its own name (`R_traefik_acme`).
- **An https router per custom domain**, `shepherd_<id>_custom<n>`, its rule one `Host()`, its one
  TLS label `tls.certresolver=custom_domains`. A router's own TLS label replaces the entrypoint's
  (`R_traefik_tls`), so it leaves the wildcard for this resolver, and Traefik orders the domain's
  certificate the moment the router appears (`R_traefik_acme`).
- **The `http` router redirects to https, with a 302**, while `Publication.https` is on. Off, it
  serves plain http and there is no https router: the setting for a domain behind a proxy that
  terminates TLS itself, such as Cloudflare's. Traefik's own challenge router outranks the
  redirect, so a validation request never meets it (`R_traefik_acme`).
- **The weekly `shepherd-clearcache` drops the certificate of every custom domain no project lists
  any more**, Traefik stopped around the edit, and only when there is one to drop. A domain that
  moved to another project keeps its certificate.

**A wildcard reaches only names in our own zone** (`R_tls_wildcard`), and DNS-01 for a domain we
don't own would need its owner's DNS token on the box. HTTP-01 needs only the record the domain
needs anyway, to reach the app. **The order and the renewals are Traefik's**, in the process that
already keeps the wildcard: the glue is labels, with no timer, hook or certificate file of ours,
as in `D_wildcard_cert`. **One router per domain, because one router is one order**: two names in
one rule make one certificate for both, and one name whose DNS points elsewhere fails it for both
(`R_traefik_acme`). **302, not 301**: a browser keeps a permanent redirect, and would still send the
domain to https after its owner turned https off. **A resolver of its own is an account of its
own**, so the custom domains' failures and orders never count against the wildcard's renewals
(`R_le_rate_limits`). **The cleanup is ours because Traefik never does it**: it renews every
certificate in `acme.json` and drops none, so a domain taken off its project would be renewed every
sixty days while its DNS still reached the box, and fail once a day after, forever
(`R_traefik_acme`). **And it is weekly because it needs Traefik stopped**: Traefik keeps the
certificates in memory and writes the file back from them, so an edit made while it runs is undone
at its next save (`R_traefik_acme`), and a stopped Traefik is every app offline.

Why not HTTP-01 for the apps as well, a certificate per `<id>.v-herd.app`: `D_wildcard_cert`
answers that; custom domains are a handful, and no wildcard of ours can reach them. Why not
TLS-ALPN-01, which needs only :443: it fails behind a proxy that terminates TLS, and :80 is open
anyway, for the plain-http domains. Why not `default_shepherd` on a custom domain's router: it
does DNS-01 against our zone, which proves no name outside it. Why not hold a domain back until its DNS reaches the box: the admin can't tell from DNS alone,
since a domain behind a proxy resolves to the proxy, and an owner may register the project first
and set the record after. Why not drop a certificate the moment its project drops the domain, from
the admin: any owner's save would then stop Traefik for every app on the box, at any hour, for a
certificate that costs nothing by waiting a week.

The cost. **A domain whose DNS doesn't reach the box is ordered again at every routing change on
the box**, any project's deploy, restart, create or delete, since Traefik remembers no failure and
retries on no timer (`R_traefik_acme`). Let's Encrypt holds that to five failures an hour, refusing
further orders for that name alone, and after 1,152 failures in a row pauses the name for the
account, about ten days at that rate; from then on its order fails with a link to Let's Encrypt's
portal, which someone opens once the DNS is right (`R_le_rate_limits`). **A certificate outlives its
domain by up to a week**: until the next weekly run, Traefik still presents it for the name and
renews it if it falls due. **That run takes every app offline while Traefik restarts**: half a
second on the idle testbed, not yet tried with requests in flight; a week with no domain dropped
restarts nothing (`design/testing.md` → *custom-https*). **Until its order
succeeds, a domain is served the box's default certificate**, which no browser accepts for it: under
an HSTS-preloaded TLD such as `.app`, the domain cannot be opened at all until then.

## D_upload_timeout — Why does Traefik give every request ten minutes, with no proxy settings per project?

Both of Traefik's entrypoints take up to ten minutes to receive a request, where Traefik's default
is 60 s (`prod-box/docker-compose.yaml`), and a project's descriptor carries no proxy settings.
**The one limit Traefik puts on a request is time**: its `readTimeout` counts the whole request,
body included, so with the default an upload that takes longer than a minute fails at any size
(`R_traefik_timeouts`). Ten minutes carries 750 MB over a 10 Mbit/s uplink. **Nothing else needs
setting**: Traefik puts no limit on a body's size, and cuts neither an idle push WebSocket nor a
slow response (`R_traefik_timeouts`). Vaadin's own keep-alive on the socket, every 60 s since Flow
24.2.2, is not even needed behind it (`R_vaadin_push`).

Why not v1's per-project `ingressConfig`, a maximum body size and a proxy read timeout: both
loosened nginx limits that Traefik does not have. nginx answered 413 above 1 MB, and cut an idle
WebSocket after 60 s, which Vaadin up to Flow 24.2.1 left silent for good (`R_vaadin_push`). Why not an
upload timeout per project, which Traefik 3.8 can set on a router by label (`R_traefik_timeouts`):
a field in every project's form that one demo in many would touch, for a value that the box-wide
setting already covers. If an app ever outgrows ten minutes, the box-wide value is one line. Why
not 0, no limit at all: the 60 s default is Traefik's answer to clients that hold connections
open by sending a request slowly (CVE-2024-28869), and ten minutes keeps a bound on that.

The cost. **Every app, not only those with uploads, lets a slow client hold a connection for ten
minutes**, where Traefik's default lets it hold one for one.

## D_host_os — Why Ubuntu 26.04 rather than 24.04?

**Ubuntu 26.04 LTS, on the box and on the dev box**, deliberately the same, so a bug is never "the
dev box runs another release". Docker and Compose come from Ubuntu's archive, so the release
decides the Docker the box runs, and the admin's JRE, git and ssh come from it too
(`D_admin_on_host`); everything else is an image — Traefik's, the buildpack builder's
(`R_herokuish`) — or ours. On 2026-12-01 the testbed ran the installer on a fresh Ubuntu
26.04.1 to the end: Docker 29.1.3 and Compose v2 2.40.3 from Ubuntu's archive, the containerd
snapshotter active.
The installer is to accept that one release by name; today its header asks for 24.04 or higher,
and it checks nothing.

**A box lives for years, and the riskiest thing a single box does is a release upgrade under its own
apps**: `do-release-upgrade` moves Docker, containerd and Bash at once, with every app on the box
and no second box to fail over to. A box started on 24.04 inherits that upgrade by 2029, when
24.04's standard support ends; one started on 26.04 spends the same risk now, before anything
depends on it, and pushes the next to 2031. v-herd.app is a new box, so the choice costs no upgrade.

Why not 24.04: older and better trodden, and that is all; the reason it had in the Dokku variant,
Dokku's CI exercising 24.04 alone, went with Dokku. Two 26.04 platform changes reached Dokku's users
rather than its tests: Bash 5.3 turned a tolerated pattern into a hard error, and sudo-rs, 26.04's
`sudo`, ignores `-E` (shepherd2-dokku's `design/decisions.md` → *Why Ubuntu 26.04 rather than
24.04?*). Our installer and scripts are Bash run as root, so both classes reach us as well; the
installer has met them once, on the testbed, and ran to the end. Why not 22.04: older, for no
benefit. Why not another distribution: the dev box is Ubuntu, and one release on both is the point.

The cost. **The Docker it ships turns away old API clients**: Traefik must be 3.6 or newer
(`docker-compose.yaml`), and anything else that talks to the socket from its own image must keep up;
the admin runs the host's own `docker`, which keeps it in step. **Anything passed
through `sudo` is passed by name** — `--preserve-env=NAME`, never `sudo -E`. **The installer's one
run on its own release is the testbed's**; the box it is for has not run it yet.

## D_java_admin — Why is the admin our own Vaadin web admin, kept in this repo?

**Anyone with a vaadin.com Google account registers and runs their own projects from the browser,
and sees only their own.** That takes four things together: a browser UI, a Google sign-in held to
one domain, a project list per owner, and registration from that browser. shepherd-java, the admin
v1 and v2 already ran, has all four: `googleSSOClientId` with `ssoOnlyAllowEmailsEndingWith`, a
`UserRegistry` with `USER` and `ADMIN`, and `Project.canEdit()` over the owner and
`additionalAdmins`.

- **One Gradle module, `shepherd-web`** (the owner, 2026-12-03): the Vaadin web admin, its
  control API (`D_control_api`), and the backend in its `backend` package, which imports no Vaadin.
  It was three modules, the library `shepherd-java-api` under a web admin and a Kotlin CLI; once the
  CLI was rewritten as Bash over the control API, the library had one consumer, and the split bought
  only the compiler's word that the backend stays free of Vaadin, while it cost `explicitApi()`'s
  modifiers on every declaration and `internal` out of the web tests' reach. The code was copied
  from shepherd-java-client at its `b92c65a` on 2026-12-01, without its history, and lost the
  Kubernetes backend in the same pass.
- **No interface over the backend, one seam under it** (the owner, 2026-12-03): the UI and the
  API call `Projects` and the parts directly, and the one interface is `RuntimeContainerSystem`,
  at Docker, which dev mode and the tests fill with an in-memory twin under the real `Projects`.
  Not a `ShepherdClient` interface with a fake beside its one implementation, as the library
  had from its several backends: the fake re-implemented the checks and drifted from them (its
  delete kept the builds, its every project was always building), so the UI tests tested the fake.
- **The descriptor is the source of truth**: `/var/opt/shepherd/admin/projects/<id>.json`, written
  by the admin, with Docker converged onto it and every build reading it afresh (`D_admin_state`).
- **The library is no longer published to Maven Central**, as `shepherd-java-api`; the published versions stay.
  The old repo is frozen as v1's admin until v-herd.eu retires.
- **It assumes its one deployment** (the owner, 2026-12-01): deployed on v-herd.app,
  `mavi@vaadin.com` the admin, Google sign-in held to `vaadin.com` addresses. These are values the
  installer writes into `/etc/shepherd/config.json` (`hostDNS`, `adminEmail`, `googleSSOClientId`,
  `ssoOnlyAllowEmailsEndingWith` and the rest), never a prompt and never a literal in the Kotlin
  code: `Config` defaults neither the domain nor the admin, so a `config.json` without them stops
  the admin. The testbed is the one box that gets other values (`D_admin_login`, `D_wildcard_cert`).

**It already exists, and it is the only road that meets the requirement whole**: every road below
either writes a browser UI with sign-in and ownership from scratch or goes without one. **It is a
Vaadin app, which suits Vaadin the company** and the Vaadiners who use it. **One repo describes the
box**: the naming contract (`shepherd_<id>`, `shepherd/<id>`, `<id>.shepherd`) is written twice, in
the installer's Bash and in the admin's Kotlin, and the installer writes the admin's unit and its
route, so a change to either side lands in one commit (`D_docker_traefik`). **The
library stops being published** for the same reason: its scope is one box, and reuse by anybody
else is doubtful. **One deployment needs no configuration surface**: a knob nobody turns is a code
path nobody drills, so a value becomes configurable only when someone else wants to run the box.

Why not CLI only, over SSH, which shepherd2-dokku chose until 2026-11-18 when the requirement had
been relaxed so that the JVM could go: a Vaadiner has nothing to log in to, and every user needs a
key and a shell on a box where a shell reaches Docker (`D_single_operator`). Why not a TUI on
Tuile, reached over SSH: the cheapest to build, and the same key per user. Why not a CI server's
own UI, Jenkins' while it ran on the box: it knows jobs, not projects, so it knows neither the
descriptor, the container nor the runtime limits; its per-job permissions are a plugin; and it
would have to face the internet, though a hole in it reaches every app. Why not oauth2-proxy held
to vaadin.com in front of something small, a read-only status page or a small web UI over the CLI:
a gate without ownership, through which everyone could destroy every app; the status page answers
"is everything up", not "let me register my project"; and the small web UI is a web UI written
from scratch when one exists. Why not a PaaS's own UI, Dokploy's, Coolify's or CapRover's: each
comes with its platform, which `D_docker_traefik` turns down, and Dokploy's has no Google sign-in;
Dokku has no web UI outside Dokku Pro, which is proprietary, paid and licence-checked against the
public internet (shepherd2-dokku's `design/decisions.md` → *Why is the admin shepherd-java-client,
driving Dokku directly?*). Why not keep shepherd-java-client a repo of its own, consumed from Maven
Central: two repos describing one box, a release between every change and its first use, and the
naming contract mirrored across a repo boundary. Why not ask for the deployment's values at
install: the answer would be the same every time, and the testbed installs unattended. Why not
literals in the code: the testbed runs the same build with other values, and the box's own
`config.json` is where the operator looks for them. Why not publish the admin, as an image or a
package: the library's reason again, one deployment and a release between every change and its
first use. Why not a Docker client of the admin's own, docker-java over the socket: a library can
fall below the daemon's minimum API version after an apt upgrade of `docker.io`, as Traefik's
built-in client did (`docker-compose.yaml` needs Traefik 3.6+), while the host's own `docker`
moves with the daemon (`D_admin_on_host`).

The cost. **A JVM runs on the box**, the admin's, and it is the box's control plane: it polls and
builds too (`D_own_builder`). **A redeploy restarts the admin**, ending the build under way, which
the poll starts again. **The admin holds root over every app**: it drives Docker through
its socket, so its sign-in is the box's real security perimeter (`D_single_operator`,
`D_admin_login`). **The Vaadin app is ours to keep up**: Vaadin, Kotlin and every other dependency
move, and nobody else upgrades them. **A fix v1 also needs is made twice** until v-herd.eu retires,
in the frozen repo and here. **Another deployment edits the installer**, since the values are
written there and never asked for.

## D_admin_on_host — Why does the admin run on the host as a systemd unit, rather than in a container?

**The admin is the unit `shepherd-admin`** (the owner, 2026-12-03): `install` copies
`prod-box/shepherd-admin.service` into `/etc/systemd/system` and enables it, and it runs
`shepherd-web` as the system user `shepherd`, in the group docker, on Ubuntu's
`openjdk-25-jre-headless`, the latest LTS, though the build targets 21 (the owner, 2026-12-03). It
listens on 127.0.0.1:8080 alone. Traefik, on the host's network, reaches it there by a route
`install` writes from `config.json`'s domain, `dynamic/admin.yaml` beside the testbed's certificate
file, which also redirects the bare domain to the guide. It drives Docker with the host's own
`docker`, from `docker.io`.

- **One command from the dev box installs the box, updates it and redeploys the admin** (the
  owner, 2026-12-02): `install-box` pushes the working tree's `prod-box/` to the box as
  `/opt/shepherd`, file for file (the owner, 2026-12-03), and runs `install` there, which does only
  what is missing; then it builds `shepherd-web` on the dev box in production mode, stamped with
  `git describe` for the menu's foot, ships it into `/var/opt/shepherd/shepherd-web`, swaps it in
  and restarts the unit. The box holds no checkout of this repo and builds nothing of the admin,
  and its installer and admin come from one working tree; the testbed is installed by the same
  command. A push replaces `/opt/shepherd` whole, so nothing is edited there by hand: what the
  box's compose file needs of the box, its domain, `install` writes beside it into `.env`, from
  `config.json`.
- **A user of its own, under systemd's sandbox.** The group docker is root over the box anyway, so
  the user and the sandbox guard against a bug that only reads or writes a file, not one that runs
  code. The unit lets the admin write its state, `/var/opt/shepherd/admin`, the user's, and nothing
  else; `config.json` and the two tokens are root's and readable by its group, which `install`
  checks at every run; Traefik's certificates and the rest of `/etc/shepherd` it can't read. On the
  testbed, as the admin in its mount namespace: a write outside its state refused, the TLS key, the
  Cloudflare token's folder and `/root` denied (`testing.md` → *admin-on-host*).
- **Its temp folder and `HOME` are the unit's private `/var/tmp`**, on disk, since `/tmp` is RAM on
  Ubuntu 26.04 (`R_install`), and a build's checkout and slug pass through the temp folder.

**The container was packaging, not isolation**: the Docker socket makes the admin root on the box
wherever it runs (`D_single_operator`), and the builds are the same containers from either place
(`D_build_sandbox`), so the two barely differ in security (the owner, 2026-12-03). **The host
buys** the JRE, git and ssh from Ubuntu's archive, git and ssh patched by unattended-upgrades from
the next poll on and the JRE by the weekly upgrade (`D_box_upgrade`), where an image is patched only
when it is rebuilt; a redeploy that swaps a folder
and restarts, where the container needed an image built on the box, from Docker Hub's Temurin with
apt inside; a fixed address for the CLI and the doctor; and no admin network, `Dockerfile` or
mounted `docker` binary. **The admin is the box's control plane now** (`D_own_builder`,
`D_control_api`), and in the owner's words, "it feels weird if it's wrapped in a container,
mounting lots of host filesystem inside".

Why not the container, `int_shepherd` on `admin.int`, from the image `shepherd-admin` the box built,
as from 2026-12-01 to 2026-12-03: it was wired like the rest of the box, routed by its labels as
every app is, reaching Jenkins on `admin.int` and reached back by the build step there, with nothing
on the host but Docker. With Jenkins gone, only the labels were left of that, against the patch lag,
the image built on the box and four mounts, the host's `docker` binary among them; its file
confinement is what the user and the sandbox give back. Why not run the unit as root: a bug that
reads a file would read `acme.json` and the Cloudflare token. Why not Temurin from Adoptium's apt
repository: a channel from outside Ubuntu's archive, for nothing Ubuntu's JRE lacks. Why not
releases side by side with a link switching between them, as the Dokku variant planned for its admin
on the host (shepherd2-dokku's `design/decisions.md` → *Why does the admin run on the host rather
than as a Dokku app?*): a rollback is a redeploy of the commit before, from the dev box.

The cost. **A JRE patch waits for the weekly upgrade**, which stops the admin around it
(`D_box_upgrade`). **needrestart restarts the admin** when an upgrade replaces a library it has
loaded, which ends the build under way (`R_ubuntu_upgrades`). **The
host carries a user, a unit and three packages**, `openjdk-25-jre-headless`, `git` and
`openssh-client`, which `install` adds and `uninstall` removes, the packages aside. **Traefik's
route to the admin is a file**, not a label, which `install` rewrites at every run. **A port on
loopback is open to every process on the host**: the box runs nobody else's (`D_single_operator`),
and the API wants its token (`D_control_api`).

## D_control_api — Why does `shepherd-cli` call the admin's REST API, with a token, on the host's loopback?

**The web admin is the box's control plane, and the CLI its client** (the owner, 2026-12-03:
"shepherd-web turned into a main controlling system that is critical to keep it running, and
shepherd-cli should now control shepherd-web"). The admin answers `/api/*` with `ApiServlet`, Javalin
in a servlet beside Vaadin's, its own Jetty and Jackson left out and JSON by kotlinx.serialization;
its doc comment lists the routes. `shepherd-cli` is Bash over `curl` and `jq`, both on the box
already, as the other box scripts are, and Ruby if the Bash grows hairy (the owner, 2026-12-03). It
gains a verb when a script or the testbed needs one, and does not mirror the web admin.

- **Every request carries a token**, `/etc/shepherd/api-token`: random, written by `install` when
  missing, root's and readable by the admin's group, sent as `Authorization: Bearer`. The admin
  reads it at every request, so a new one is the file deleted and `install` run again, with no
  restart.
- **The API answers on the host's loopback alone**: Traefik's route to the admin leaves `/api` out,
  so `shepherd-cli` calls `127.0.0.1:8080` as root on the box, and the dev box reaches it through
  SSH, `ssh BOX shepherd-cli …`. Through Traefik it is Traefik's own 404, and no container reaches
  the loopback (`R_bridge`).

**One process owns the state**: the queue, the build under way and a shutdown are the build
worker's memory (`D_own_builder`), and the descriptors, the deploy keys and the build records have
one writer. With the CLI a JVM of its own over the same files, the prototype had to keep the queue,
the build under way and the shutdown flag as files only so the other JVM could see them, and every
write had to be safe against the other process. **No JVM per call and no `docker exec`**: `-f FILE`
reads the host's own file, `-f -` stdin, and the doctor asks the API whether builds are shut down.
**The box is scriptable without a browser**, the testbed's above all, where a project is registered
in one line rather than through a form behind a tunnel.

Why not the CLI in Kotlin, the `shepherd-cli` Gradle module until 2026-12-03, run in the admin's
container through `docker exec`: a JVM start per call, a second distribution in the image, the
queue as files, and stdin and a TTY passed through a wrapper. Why not drop the CLI once Jenkins
stopped calling it (asked 2026-12-02): the web admin does all it does, but only through a browser,
and the CLI makes a box scriptable over SSH (the owner, 2026-12-02). Why not the API over https,
through Traefik: one route away, but a root-equivalent token on the internet, for the one person
who has SSH anyway. Why not the web admin's users over Basic auth, rather than a token: Google
users have no password, and password `USER`s would need `canEdit` in every route. Why not a plain
servlet rather than Javalin: the owner chose Javalin (2026-12-03), the way Vaadin Boot documents
REST and the way the deploy endpoint for Jenkins had used it.

The cost. **The CLI needs the web admin up**: a wedged admin takes the CLI with it; the doctor,
which needs no admin, says so, and the way out is `systemctl restart shepherd-admin`. **The token is root over
every app**: whoever reads it registers a project from any repo and runs its code
(`D_single_operator`, `D_admin_login`). **A second web framework in the admin**, Javalin beside
Vaadin.

## D_doctor — Why is the box's health check a script on the host that fails `install-box`, rather than a verb of the admin's CLI?

**`shepherd-doctor` checks what nothing else watches** (the owner, 2026-12-01; built 2026-12-03).
Every part of the box restarts itself: Docker's restart policy, the compose file's
`restart: always`, Traefik's renewal ticker. So a part that stays down goes unnoticed until a user
reports it: builds left shut down after an upgrade, an app whose container is gone, a wildcard
whose renewals fail. It checks `int_traefik` running, the admin's unit active, the admin answering
with its builds not shut down, the admin's mail, the certificate Traefik serves for
`admin.<hostDNS>`, the box's swap and no container's (`D_swap`), and every built project's container
and its app through Traefik; its header has
each check and its threshold. It only reads, so it is safe at any hour, and it exits 1 naming what
is wrong.

**The admin's mail, by the admin's own word** (the owner, 2026-12-03). Whether a Gmail refresh
token still works shows only when it is used, and using it is the admin's job: `GmailSender`
refreshes it as the admin starts and daily after, so its answer is at most a day old. The doctor
reads that answer at `/api/mail` and never touches the token itself. No token fails on v-herd.app,
where mail is due, and nowhere else; a token the admin started without fails anywhere, since the
admin looks for the file only as it starts.

**On the host, in Bash, because the admin is one of the things it checks**: `shepherd-cli` is the
admin's client and stops with it (`D_control_api`). The doctor reads what the admin reads anyway,
the descriptors with `jq` and Docker with `docker inspect`, asks systemd for the admin's unit and
the admin's API, with the token `install` wrote, whether builds are shut down, and probes each app
the way users reach it: through Traefik on the box's own :443, by name.

**`install-box` runs it last and fails when it finds a problem**, though the box is installed by
then: after an install, a problem is for the operator to see, not to scroll past. Not `install`,
which on a fresh box ends before the admin exists. **A project that never built is no problem**:
it has no image `shepherd/<id>`, and nothing runs to check; one whose later build failed keeps its
app running on the previous image, which the doctor sees answer.

Why not also check each project's network `<id>.shepherd`, as first planned: a running container
holds its network, since Docker removes no network a container is attached to, and a stopped one
is reported anyway. Why not read Traefik's routers from its API: the API is off (the compose
file's Traefik flags), so a missing route shows as Traefik's own 404, the body `404 page not
found`, which a Go app answering the same text would hide. Why not wait for the apps: each gets
15 s. On the testbed every app answered
within 34 s of the reboot command (`testing.md` → *reboot*), and the doctor passed 13 s after the
boot (*doctor*); an app slower to boot than that reads as a problem until a second run.

**An app that fails is checked once more, 5 s later, and fails only then** (the owner,
2026-12-03). A deploy replaces its app's container, and Traefik routes the new one about 2 s after
it starts (`R_traefik`), so a doctor run in that moment failed an app that was fine: `install-box`'s
own run among them, while the restarted admin's first poll deploys (`testing.md` → *build-edges*,
*deploy-cleanup*). The failing apps wait out the 5 s together, so a box with many broken apps pays
it once. Not skipping a container that started seconds ago: one crash-looping under `--restart
always` always looks young. Not asking the admin whether it is deploying: it knows its deploy, not
Traefik's lag after it. Not `install-box` waiting for the admin's first poll to settle: the
operator's own run meets the same moment. Not leaving it: an honest FAIL that a second run clears
teaches re-running the doctor rather than reading it.

The cost. **An app's own failure fails `install-box`**: a demo its owner broke reads as a problem
of the box until it is fixed or deleted. **A first install on v-herd.app fails the doctor for a
minute or two**: the wildcard's order over DNS-01 takes that long, and until then Traefik serves
its default certificate.

## D_box_upgrade — Why does a weekly script upgrade the box, with Docker and the JRE held from unattended-upgrades, rather than unattended-upgrades alone?

**`shepherd-upgrade` keeps the box current with nobody at the keyboard** (the owner, 2026-12-01;
built 2026-12-03). `install` links it into `/etc/cron.weekly`, where it runs after
`shepherd-clearcache`, never beside it, and the operator runs it at will. It shuts the builds down
and waits for the one under way, stops the admin, runs `apt-get full-upgrade`, restarts Docker if
its daemon's binary was replaced, pulls Traefik's tag and rebuilds `shepherd-runtime` with
`--pull`, then starts the admin, which ends the shutdown; its header has each step. A failed step
still starts the admin again, so a failed cron run leaves no admin down. Its output goes to the
journal, since cron's would be mailed to nobody.

**Docker and the JRE never move under their running processes** (the owner, 2026-12-03:
"upgrading a jvm under a running process is not a good idea"). dpkg renames each new file over
the old one, so a running process keeps what it has open and gets the new release for whatever it
opens later. A JVM whose JRE was replaced starts no process at all, its `jspawnhelper` refusing a
JVM of another release, and the admin runs `docker` and `git` for everything it does. Ubuntu's
`docker.io`, upgraded, leaves the old daemon running, which its own debconf note warns often fails
to start containers, and needrestart leaves Docker alone (`R_ubuntu_upgrades`). So `install` puts
both on unattended-upgrades' blacklist, in `/etc/apt/apt.conf.d/51shepherd-unattended-upgrades`,
and they move only in the weekly run, with the admin stopped and Docker restarted after (the owner,
2026-12-03). **unattended-upgrades does the rest daily, as Ubuntu ships it**, and its needrestart
restarts the services an upgrade left on replaced libraries, the admin among them, which aborts
the build under way; the next poll builds it again (`D_own_builder`).

**The reboot and the doctor are the operator's** (the owner, 2026-12-03). The script names a
pending reboot, from `/var/run/reboot-required`, as Ubuntu's login banner does; the operator shuts
the builds down, reboots and runs `shepherd-doctor`, or runs the doctor alone after an upgrade
that needs no reboot (`docs/operate/maintenance.md`). **Docker restarts every app, and the script
does nothing special about it** (the owner, 2026-12-01): no `live-restore`, no stopping the apps
first. A daemon restart, like a reboot, stops every container and starts the `restart: always`
ones again within a second (`R_processes`).

Why not unattended-upgrades alone, the JRE and `docker.io` included, as agreed until the testbed
showed both: an unattended JRE upgrade leaves the admin unable to run `docker` or `git` until
needrestart restarts it at the end of the run, minutes later in a long one, and an unattended
`docker.io` upgrade leaves the old daemon running until a reboot (`testing.md` → *upgrade*). Why
not preseed `docker.io/restart` true, so that each upgrade restarts the daemon: every app would
restart at whatever hour unattended-upgrades runs, and the build under way would fail. Why not
`live-restore`: it covers patch releases of the daemon alone (`R_processes`), which Ubuntu's
`docker.io` does not keep to within a release **[unverified]**, and a kernel update reboots anyway.
Why not reboot by itself: a box that doesn't come back from a reboot nobody watched stays down
until someone notices; the operator reboots when watching. Why not rebuild every app after a JDK
fix: each app carries the JDK its buildpack installed (`R_herokuish`), and a rebuild of every
project is one build at a time, hours; nothing until a need for it arises (the owner, 2026-12-03).

The cost. **A fix to Docker or the JRE waits up to a week**, for the next weekly run. **A cron run
tells nobody**: an upgrade that broke the admin shows when the operator next runs the doctor, or
when a user notices. **The admin is down for the run's minutes**, its web page with it; the apps
are not, but **every app restarts when Docker was upgraded**, and again at the reboot when the
kernel was too. **A JDK or OS fix reaches an app only at its next build**: a new commit, or a
*Build* click (`D_buildpack`).

## D_single_operator — Why is there exactly one SSH keyholder, with every other user in the admin?

Shepherd has always had users, each seeing, creating, editing and deleting only their own projects,
and nothing under the admin can carry that. **Docker has no users**: whoever reaches its socket
starts any container, privileged ones included, and so holds every app and the host. So "every
user gets a shell" is not a mapping of the old model; it is its removal.

- **Exactly one person holds a key: the operator**, root over SSH, keys only. They run `docker`,
  `docker compose`, `systemctl` and `shepherd-cli` from one shell, `shepherd-cli` with the control
  API's token, which only root and the admin read (`D_control_api`).
- **Every other user is in the web admin and never gets a key** (`D_java_admin`). Ownership lives
  in the admin: a user sees and edits the projects `Project.canEdit()` allows, those they own or
  are an additional admin of, and only an `ADMIN` sees all of them or registers a project for
  someone else; the owner and its additional admins name more (`D_build_mail`).
- **Root over every app is acceptable for the admin.**
- **The emergency path is the operator over SSH with plain `docker`, `docker compose` and
  `systemctl`.** Stopping, starting, inspecting and reading the logs of any container, and of the
  admin's unit, needs no JVM. What needs the admin is turning a descriptor into a container: a
  registration, a changed setting, the deploy at the end of a build.

**Every way of giving a second person a shell gives them the Docker socket**, and with it every app
and the host, while still giving nobody a browser sign-in. **The admin enforces ownership in its
own code**, where shepherd-java already had it written, and drives Docker with power over every
app. **The apps don't depend on the admin**: Docker's restart policy keeps them up, so a broken
admin, Google client or JVM costs the users their self-service and their deploys, never their
running apps, and never the operator their box.

Why not a key per user in the `docker` group: root on the box for everyone, with no line between
one user's containers and another's. Why not a Docker authorization plugin holding each user to
their own containers: a security-critical component in Docker's own request path, ours to write or
adopt and keep, and still no browser sign-in and no self-registration. Why not a TUI
each user reaches over SSH: a key per user, which is the shell above.

The cost. **The admin's sign-in is the box's real security perimeter.** The Google domain
allowlist, who holds `ADMIN`, and `canEdit()` are security-critical code, because whoever gets past
them can register a project from any repo and run its code on the box (`D_admin_login`). **A
hand-typed `docker` command or a hand-edited descriptor bypasses every ownership rule**, accepted
because the only person who can type one is the operator.

## D_admin_login — Why do users sign in through Google, and the one admin with a random password?

`D_single_operator` puts every user but the operator in the web admin, so its sign-in decides who
may run code on the box. shepherd-java brings two mechanisms: Google sign-in held to one email
domain, and passwords in its own `UserRegistry` (`/var/opt/shepherd/admin/users.json`), which in
v1 and v2 seeded `mavi@vaadin.com` with the password `admin` into any empty registry, production
included.

- **Every user registers themselves through Google.** A first sign-in by an unknown address that
  the domain allowlist accepts creates an ordinary `USER`: shepherd-java's `loginViaGoogleSSO`, and
  the self-service of `D_java_admin`. The allowlist is `ssoOnlyAllowEmailsEndingWith`, which the
  installer sets to `@vaadin.com`; the button also asks Google for that domain's accounts only. On
  top of both, the OAuth clients sit in the owner's Google Cloud project `v-herd`, in Vaadin's
  organisation, whose consent screen is *Internal* (2026-12-02), so Google itself refuses any
  account outside Vaadin's Workspace.
- **`mavi@vaadin.com` is the one `ADMIN`**, its address read from `config.json` (`D_java_admin`).
  On first start with an empty registry the admin creates it with a random long password, written
  to `/var/opt/shepherd/admin/admin-password`, mode 0600, root-only (`D_admin_state`); the log
  names the file, never the password. On v-herd.app the operator signs in through Google, and the file is the way back in if
  Google sign-in ever breaks, a misconfigured or expired OAuth client say; on the testbed it is
  read once with `sudo cat`. Only the fake behind the `dummy` argument, which manages no box,
  seeds the password `admin`, for development and the tests.
- **v-herd.app signs in through Google; the testbed has password sign-in only**, under its
  self-signed certificate (`D_wildcard_cert`). The button gets a token only on a JavaScript origin
  registered on its OAuth client, and Google takes only `localhost` or a host under a public suffix
  there **[unverified]**, which `shepherd2.test` is not, so it cannot sign anyone in to a VM there:
  the installer writes v-herd.app's client ID as `googleSSOClientId` only when the domain is
  v-herd.app, and the testbed's `config.json` goes without, which hides the button. The ID is no
  secret, since every login page hands it to the browser; the client's secret is never used.
- **The registry need not survive a reinstall.** It caches who has signed in: Google users come back
  at their next sign-in, and the admin is created again at first start. Only the testbed's password
  users are lost, and the testbed is throwaway.

**A known password is root over every app on a box with a public IP**, since whoever logs in can
register a project from any repo and run its code. A random one costs the operator one `sudo cat`,
and the file is the break-glass sign-in v-herd.app needs anyway. **Google keeps every colleague's
password**: the operator hands out and resets none, and an address that leaves vaadin.com can no
longer sign in. **Password sign-in on the testbed keeps the admin testable** on a throwaway VM, with
no real zone and no Google client.

Why not shepherd-java's default, `admin` in any empty registry: the known password above, on
v-herd.app. Why not a known password for the testbed only, behind a flag: the seed would sit in the
same build that runs v-herd.app, one wrong flag away from production, to save one `sudo cat`. Why
not passwords for everyone: the operator would hand out and reset every colleague's, and nobody
could register themselves. Why not no admin on the testbed: testing the admin would then need a
real zone and a Google client every time.

The cost. **Passwords cross the wire in clear text on the testbed**, acceptable only because it is
a throwaway VM behind the dev box's NAT. **An unset allowlist lets every Google account in**: with
`ssoOnlyAllowEmailsEndingWith` missing or empty, any address may sign in, register a project and run
its code. The installer writing it is load-bearing, and nothing in the admin refuses a Google client
configured without it.

## D_admin_ui — Why does the admin look as it does: Aura made dense, and a project's actions on its own page alone?

The admin is a few tables and one long form, used now and then by colleagues on a laptop. Its first
look was Vaadin's defaults, and the owner named what was wrong with it (2026-12-04): components too
big, a project grid that scrolled sideways, row buttons placed at random and repeated on the
project's page, and a log link that saved a file rather than showing it.

- **Aura, Vaadin 25's default theme, made denser with `--aura-base-size: 14`** (`styles.css`): one
  property shrinks every field, button and grid row. Only `--aura-*` and `--vaadin-*` properties
  and the theme-neutral variants (`ButtonVariant.PRIMARY`, not `LUMO_PRIMARY`): Lumo isn't loaded,
  so a `--lumo-*` property is silently undefined and a `LUMO_*` variant does nothing.
- **Every page has one header** (`PageHeader`): its title on the left, its actions on the right.
  A page's buttons are there and nowhere else.
- **The project list finds, the project's page acts.** The grid has five columns that fit beside
  the drawer (the id over the description, the last build's badge, where the app runs, the owner,
  the memory) and not one button; a click on a row opens the project, whose header holds *Build
  now*, *Restart*, *Edit* and *Delete*.
- **A project's builds are on its page**, not on a page of their own: it keeps three
  (`BuildFolder.KEEP`). The build mail links that page.
- **A log opens in a tab of its own, as text** (`Logs`): the handler answers
  `Content-Disposition: inline` and the link has no `download` attribute, so the browser shows the
  log, and its search works on it.
- **The box's figures are a page of the admin's, *Box***; the project list keeps one line of them,
  the quota and the builder, which tell a user whether a project fits and when it builds.
- **The pages follow the box live, through push** (`@Push` on `AppShell`): while one is open, the
  figures are read anew every two seconds (`refreshEvery`): the *Box* page's quota and host, a
  project's *Runtime* card. What the builder does follows its own listener
  (`BuildWorker.addChangeListener`, `refreshOnChange`): the *Box* page's builds, a project's badge
  and builds, the project list's *Build* column and summary. Each starts its timer or listener on
  attach and stops it on detach. A slow read, `docker stats`'s second, runs off the session's lock,
  so the page stays responsive while Docker answers.

Why not keep the actions in the grid as well: one action in two places is what the owner named as
the fault, and the project's page, one click away, shows what the action changed. Why not a row
that expands into the project's details, as before: a second, smaller project page. Why not Lumo
with its compact variants: a variant on each component, which every new component must remember.
Why not a log viewer of our own: it would page and search worse than the browser does. Why push
rather than the browser polling (`UI.setPollInterval`): a poll is a round trip from every open tab
on every tick, changed or not, and a build would show up to a tick late.

The cost. **Restarting or deleting several projects takes a page visit for each.** **Aura is the
less familiar theme**: most Vaadin examples and add-ons still style for Lumo. **Every open tab holds
a WebSocket through Traefik**, which passes the upgrade with no configuration of its own.

## D_quota — Why does the admin enforce the memory quota, and nothing enforce it on the operator?

Each project claims a runtime memory limit, every build gets the box's one build cap, and Docker
enforces each: `docker run -m` on the app's container, and on the build's (`D_build_sandbox`). A
limit is a ceiling, not a reservation, so the box's memory is shared on promise, and nothing in
Docker sums the promises or refuses the one that doesn't fit.

- **`Projects.validate()` refuses any create or update that would take the box over
  `memoryQuotaMb`**: every project's runtime memory plus the build cap once, since the admin runs
  one build at a time (`D_own_builder`). It also holds each project under
  `maxProjectRuntimeResources`.
- **One build cap for every project** (the owner, 2026-12-02): `buildResources` in `config.json`,
  4 GB and 4 CPUs as `install` writes it; a project can't ask for more or less. "That's also how
  Heroku used to work: unconfigurable caps for projects I think". The admin reads it as each build
  starts and runs the build's container under it, memory and swap alike, so an edit to
  `config.json` applies at the next build. A box with fewer CPUs than the cap gives a build all of
  its own, since Docker refuses a `--cpus` above the host's count. An overrun is the build
  container's own out-of-memory kill, which the admin names in the build's log: on the testbed, a
  build over a 512 MB cap failed with "the build ran out of its 512 MB" (`testing.md` →
  *build-edges*).
- **The sum is read from the descriptors**, the source of truth Docker is converged onto, so a
  project counts from its registration, before its first build has made a container.
- **Both front-ends go through it**: the web admin and the CLI create and update through
  `Projects`, the CLI by the control API (`D_control_api`).
- **A hand `docker run` or `docker update`, or a descriptor edited in place, bypasses it**, and
  that is accepted; the operator's supported edit, `shepherd-cli update -f -`, is validated
  (`D_admin_state`). `stats`, in the CLI and in the web admin, shows the quota beside the host's
  own memory.
- **`memoryQuotaMb`, the runtime maxima and the build cap are in `config.json`**, written by the
  installer for the one box (`D_java_admin`).
- **`install` works the quota out from the host's `MemTotal`** (the owner, 2026-12-04): less 256 MB
  for the OS, 256 MB for Traefik and 512 MB for the admin, so 31 GB on a 32 GB box, of which the
  projects' runtimes share 27 GB beside the build's 4 GB. The build isn't taken off in `install`
  too, since the admin adds it to the sum itself. Not a fixed number: v2's 14102 was its 16 GB
  box's, and `config.json` is written once, so a wrong figure would outlive the install.

**Everyone but the operator goes through the admin** (`D_single_operator`), so the admin is an
enforcement point that leaves out only the one person trusted with the box. **Counting descriptors
rather than containers** keeps the descriptor the source of truth: a claim is real from
registration, whether or not its build has run yet.

Why not count Docker's own state, every container's memory limit, as the Dokku variant summed
Dokku's: a hand-started container would count, but a project whose first build has not finished
would not, and the hand-started containers are the operator's, whom this entry leaves out anyway.
Why not hold the operator too, with a Docker authorization plugin or a wrapper around `docker`: a
component in Docker's path, ours to keep, and the one person it would stop is the one who can remove
it. Why not report only, a cron that complains: users would over-commit the box first and hear of it
after, when every one of them already passes through the admin. Why not a build cap per project,
the descriptor's until 2026-12-02: one build runs at a time and the quota reserved the largest
anyway, so a lower cap protected nothing, and a higher one was the box's raised for all. Why no
setting for the builds that run at once, `concurrentJenkinsBuilders` until 2026-12-02 (the owner):
the quota reserves one build cap, for the one build, and a second build at once would want a second
reserved (`D_own_builder`). Not explored: `--memory-reservation`, a soft claim in place of limits,
letting the kernel arbitrate (`R_resource_limits`).

The cost. **The quota holds on the operator's path only as far as their discipline does**, and a
lapse shows only in the host's memory, since the quota counts descriptors. **The build cap is
claimed box-wide whether a build needs it or not**: raising it for one hungry project raises it for
all, and lowers what every project's runtime may claim.

## D_swap — Why does the box swap to a 4 GB file, and no container at all?

**Hetzner's Ubuntu image comes with no swap, and `install` gives the box 4 GB of it,
`/shepherd.swap`, for the box's own processes** (the owner, 2026-12-04): the admin, Docker's
daemons, apt, whatever runs outside a container, which nothing caps but the 1 GB that
`memoryQuotaMb` leaves out (`D_quota`). **No container swaps**: every one, an app's, a build's and
Traefik's, runs in `shepherd.slice`, which `install` writes with `MemorySwapMax=0` and names in
`daemon.json` as Docker's `cgroup-parent`. So an app that outgrows its memory is killed, as the
guide tells its owner (`docs/user/project-settings.md`), and never slowed to a crawl.

- **The swap is insurance, not room.** The quota admits projects by their limits, so the box runs
  out only when the processes outside every container outgrow their 1 GB; the kernel's OOM killer
  then takes the largest process on the box, an app or the admin. With swap, their cold pages go
  to disk first.
- **4 GB, flat.** The owner's rule, half the memory up to 4 GB, gives 4 GB on any box of 8 GB or
  more, the least `docs/operate/install.md` asks for; and what it serves, the processes outside the
  containers, about 1 to 2 GB, grows with neither the box nor its projects. The admin peaked at
  341 MiB (`testing.md` → *dress-rehearsal*).
- **The slice, and not each container's own limit.** Under Docker's systemd cgroup driver,
  `--memory-swap` equal to `-m` writes 0 into the container's cgroup but leaves systemd's record of
  it at infinity, which systemd writes back at its next `daemon-reload`, as the upgrade of any
  package with a systemd unit runs; `docker update` fares no better (`R_swap`). The slice's 0 is systemd's own, kept
  across reloads, and a cgroup's swap limit binds everything under it. Docker puts a container in
  its `cgroup-parent` at each start, so the Docker restart that a changed `daemon.json` brings
  moves every running container there.
- **A box with swap of its own gets no file**, so `uninstall` removes only what `install` made: the
  file, its line in `/etc/fstab`, and the slice (`D_admin_state`).
- **`shepherd-doctor` checks both**: swap on the box, the slice at 0, and every running container
  in it (`D_doctor`).

Why not let apps swap: the quota admits a project by its limit, not its use (`D_quota`), so a
swapping app frees no room for another; it only hides a memory setting too small, the app slowed
rather than killed and its disk traffic shared by every app on the box. Docker's default, `-m`
alone, gives each container as much swap again as its memory (`R_swap`), so swap on the box would
have doubled every app's room unasked. Why not hold each container by its own `--memory-swap`, as
the build's was: systemd's next reload undoes it (above). Why not zram, swap compressed in memory:
it takes its room from the memory it relieves, for a handful of processes, while the disk has
room to spare. Why not a swap partition: Hetzner's image is one ext4 root, and a file needs no
repartitioning.

The cost. **Swap is slow**: a box that does run short gets slow before anything is killed, the
admin's pages first. **Traefik can't swap either**, at 25 MiB. **A container started with another
`--cgroup-parent` escapes the slice**: only the operator can start one, as `D_quota` accepts, and
the doctor names it. **4 GB of the disk.**

## D_build_timeout — Why is every build cut at one deadline, inside its own container, rather than by the admin's own timer?

**Every build gets the same time, `buildTimeoutMinutes` in `config.json`, 15 as `install` writes
it** (the owner, 2026-12-02: "for a demo, 15 minutes should be plenty", "a global setting"). The
admin reads it as the build starts, with the build's caps (`D_quota`), and runs herokuish's `/build`
under `timeout`, inside the build container: at the deadline the build's processes die, the
container exits by itself, and the admin removes it and fails the build with "the build ran past
its 15-minute limit". On the testbed a buildpack that hung under a 1-minute limit was cut after
61 s, with nothing of it left running (`testing.md` → *build-edges*). **The admin's own timer
stays, at 60 minutes**, a backstop around the build container's `docker run` for a hang `timeout`
can't reach, the image's pull or the tars in and out; the setting is held to 50, so those still
fit. Fifteen minutes is room to spare: `hello-maven` builds in under a minute and a Vaadin Gradle
app cold in under five (`R_vaadin_builds`), while a build thrashing at its memory cap ran 27
minutes before the kernel killed it (`R_memory_cap`), the one build slot held all along.

Why not the admin's timer alone, or Jenkins', which every job carried at 15 until 2026-12-02: the
build's own deadline names its cause in the log, and killing the `docker` client leaves the build
running, since the client forwards the signal to the build container's PID 1, which ignores it
(`R_resource_limits`). Why not a deadline per project: the same answer as the build cap's
(`D_quota`).

The cost. **A build that genuinely needs longer fails**, every time, until the operator raises the
deadline for every project. **Two timers**, the build's and the admin's backstop, which the config's
ceiling keeps in order.

## D_admin_namespace — Why are project ids beginning with `admin` or ending in `-admin` reserved?

A project's id is its hostname, `https://<id>.v-herd.app`, and hostnames there are first-come. The
admin plane lives under the same wildcard: the web admin at `admin.<domain>`, and in v2 Jenkins at
`jenkins-admin.<domain>`, gone with Jenkins. Any admin surface still to
come, a status page or a build-log view, is reached over https as well, and so needs a name under
the wildcard.

- **`admin`, any id ending in `-admin`, and any id beginning with `admin` are refused**:
  `jenkins-admin` as well as `admin-status` and `admintools`.
- **The admin checks it at its own entry point**, in `Projects.create` and in `validate()`, so the
  web admin and the CLI refuse alike. Nothing else is reserved.

**A namespace is far cheaper to reserve than to reclaim.** Reclaiming one means renaming a live
project, and the id is its URL, its container, image and network, its descriptor, its builds
and its build cache volume (`D_buildpack`): a destroy-and-recreate that loses the cache and breaks
every link to the app. Reserving costs one expression, paid once. **The wildcard certificate already
covers the name** (`D_wildcard_cert`), so an admin surface needs no certificate work, only a name
that is still free. **A prefix leaves room** for whatever admin surface comes next, where a list of
names needs extending each time one is wanted, by which time it may be taken. **The suffix is a name
v2 actually chose**, `jenkins-admin`. **Neither form costs a rename**: no project on the two old boxes, 47
on v-herd.eu and 9 on 5678912.xyz, has such an id (read 2026-12-01).

Why not reserve nothing: a free namespace is a property of today, and the rule cannot be added later,
once someone owns the name. Why not keep only the prefix, as the Dokku variant did on the grounds
that the suffix protects names nobody will choose (shepherd2-dokku's `design/decisions.md` → *Why
are app ids beginning with `admin` reserved?*): v2 chose one, and a reserved name once freed cannot
be taken back from whoever registers it. Why not put admin surfaces on the apex, `v-herd.app`
itself, and reserve nothing: the apex is one name, so the second surface needs a subdomain anyway.
Why not enforce it below the admin, refusing such a router in Traefik or such a container in Docker:
the only person who can start a container by hand is the operator the rule is for
(`D_single_operator`); the admin validates its own entry point and leaves Docker's alone.

## D_admin_state — Why is the admin's state a JSON file per record in `/var/opt/shepherd/admin`, rather than in `/etc` or a database?

The admin keeps two kinds of file: the box-wide settings, which the installer writes and the
operator edits, and its state, which it writes as users work. v2 kept both in `/etc/shepherd/java`.

- **`/etc/shepherd/config.json` is configuration alone**: the installer writes it once, root's and
  readable by the admin's group, and never rewrites it; the operator edits it; the admin's unit
  keeps `/etc` read-only, so the admin cannot write there even by mistake (`D_admin_on_host`).
- **The state is in `/var/opt/shepherd/admin`**: each project's descriptor as `projects/<id>.json`,
  a private project's deploy key as `deploy-keys/<id>` (`D_private_repos`), each project's builds
  as `builds/<id>/<n>.json` with `<n>.log` beside it (`D_own_builder`), the user registry as
  `users.json`, and the admin's random password as `admin-password`, 0600 (`D_admin_login`). The
  folder is the admin's user's, 0700, and the one place its unit lets it write.
- **One JSON file per record, each write atomic**: the new content goes to a temp file beside the
  old one, is flushed, and is renamed over it; a listing reads only `*.json`.
- **The operator changes a descriptor through the admin**: `shepherd-cli show -p <id>` into a file,
  an edit, `shepherd-cli update -f -` from it, validated and compared against the stored descriptor
  like any save. Editing the stored file in place is unsupported.
- **`uninstall` removes all of it, `/etc/shepherd` included, and `install` starts from no state**
  (the owner, 2026-12-01).

**A file in `/etc` invites an edit, and nothing makes that edit take.** A project's settings live
twice: in its descriptor and in its container (the runtime env vars, limits and labels). A
descriptor edited in place reaches the container at the next build unvalidated, since the build's
deploy reads it afresh and never calls `validate()`; and an `update` from the same file sees no
change, since `Projects.update` picks a build or a restart by comparing against the stored
descriptor. Through `update -f -` the same edit is validated and lands everywhere it must.
Where the file lives is what says "not yours to edit"; the format need not. **`/var/opt` is where a
package under `/opt` keeps its variable data** (`hier(7)`, read on the dev box 2026-12-01), and
`/var/opt/shepherd` already held the certificates. GitLab's Linux package splits
the same way, its settings in `/etc/gitlab/gitlab.rb` and its data under `/var/opt/gitlab`
([configuration](https://docs.gitlab.com/omnibus/settings/configuration/), read 2026-12-01).
**Files are enough**: about fifty records of a dozen fields, read far more often than written, so
transactions buy nothing, and the files stay readable with `cat` and `jq` on the emergency path,
when the JVM is what's broken (`D_single_operator`). **A torn file would break every user**: the
project list and `validate()`'s quota both load every descriptor. **Nothing survives an uninstall**
(the owner, 2026-12-01): a box comes back the way a lost one does, each project registered again
(`D_no_backup`), and the registry need not survive (`D_admin_login`).

Why not keep the state in `/etc/shepherd`, as v2 did: the edit above, invited and then lost. Why not
`/etc/opt/shepherd` for the settings, where `hier(7)` puts a `/opt` package's configuration:
`/etc/shepherd` is where an operator looks, and GitLab keeps `/etc/gitlab` the same way. Why not
SQLite: a native JDBC driver, schema migrations, and `sqlite3` for every read by hand. Why not H2:
the admin is the one process over the store now (`D_control_api`), as an embedded H2 database
wants, since it "may only be open in one virtual machine (and class loader) at any time"
([features](https://h2database.com/html/features.html), read 2026-12-01), but `cat` and `jq` would
be lost on the emergency path. A database would earn its place with history (who changed what);
three builds a project are three small files. Why not keep the projects across an uninstall, as
apt's `remove` keeps what `purge` deletes, and GitLab's `gitlab-ctl uninstall` keeps what
`cleanse` deletes: deferred, not refused (the owner, 2026-12-01); a kept descriptor would come back
by itself now, built at the admin's first poll, and `uninstall-keeps-projects.md` holds the rest.

The cost. **Lost updates are possible, and accepted**: the web admin and a CLI `update` can both
read, change and write one descriptor at once, and two creates, even both in the web admin, can
both pass the quota; the rename prevents a torn file, not that. They are rare, and the next save
repairs them. **An uninstall loses every project**: each is registered again, its env vars and
licence keys entered again. **An edit in place is unsupported but not prevented**: root can still
write the file, and the next build's deploy runs it unvalidated, as `D_quota` already accepts
of the operator.

## D_no_backup — Why is there no backup of the box?

Losing the box is recovered by a reinstall: the installer on a fresh Ubuntu, then each project
registered again and rebuilt from its repo. Nothing on the box is backed up (the owner, 2026-09-09).

**The hosted apps are demos**, and a demo is re-created from its git repo; nobody needs its old
state back. What has to be reproducible is the box itself, from this repo alone, which is the
installer's whole job anyway.

Why not back up `/var/opt/shepherd/admin` and the volumes nightly: one more job to run, watch and rehearse,
on a platform whose upkeep has to stay small next to the apps it hosts, for state nobody misses.

The cost. **The descriptors go with the box**, and with them each project's env vars and licence
keys, which their owners enter again. **A project's `/data` goes with it too** (`D_data_volume`),
and its database once the admin runs Postgres.

## D_data_volume — Why does a project keep files in one volume at `/data`, which the admin names, chowns and deletes?

An app whose state is files, not a database, asked to keep them: a colleague's prototyping tool,
whose prototypes, comments and guests are files in one folder. Every build and every settings change
starts a new container, so each commit wiped them. The owner decided on 2026-12-17: **a tick box per
project, *Keep /data across builds*, mounts the volume `data-<id>` at `/data` in the app's container
alone.** Kept across builds, restarts and reboots; lost with the box, as all project data is
(`D_no_backup`).

Why not Heroku's answer, S3 through config vars (`R_heroku_storage`): it works on v-herd.app with
nothing added, but asks the app to rewrite its storage onto S3 and its owner to keep an AWS account,
to suit the host.

**Why one fixed path, named by the platform**: the repo never names a volume or a host path, as with
the build cache (`D_buildpack`), so no project can mount another's, and the app takes its data folder
from a runtime variable. The build never sees it (`D_build_sandbox`).

**Why the admin chowns the volume's root, at every restart with the tick on**: a new volume's root is
root's where the image has no `/data`, and the app runs as herokuishuser, uid 32767
(`R_named_volume`). A `/data` owned by 32767 in `shepherd-runtime` would hand its owner to a new
volume, but only to an app built after it: a tick restarts the app on its old image, which has no
`/data`. So a one-off root container on `shepherd-runtime` chowns it, before the old container is
stopped, so that a failure leaves the app running; `docker run` creates the volume when it is
missing. **`/data` stays out of the runtime image**: a root-owned one would hand root back to an
emptied volume at the next start.

**Why the restart deletes the volume, rather than the weekly cron**: clearing the tick changes the
run command, so the app restarts, or builds first when it isn't running. The first restart without
the tick removes `data-<id>` after the old container is gone, since Docker removes no volume a
container uses (`R_named_volume`). `shepherd-clearcache` sees volumes and not ticks, and "no container
uses it" also holds for a ticked project between a kill and a run, so it removes `cache-` volumes
alone. A project's delete removes the volume at once: a project registered later under the same id
would otherwise mount the old one's files. Clearing the tick is confirmed by *Save & Apply*, with no
dialog; the tick's help says what it deletes.

The cost. **A volume holds at most `dataVolumeMb`**, 1 GB, as the app's writable layer and its build
cache are capped too (`D_disk_quota`). **A stale descriptor deletes the data**: `shepherd-cli update -f` takes the whole descriptor,
and one saved before the tick reads as unticked. Only the operator runs it, from a fresh `show`.

## D_disk_quota — Why does an ext4 project quota on the root cap each project's /data, build cache and writable layer, set by the admin rather than by Docker?

"It's easy to accidentally fill in the whole disk" (the owner): an app through its `/data`, which
outlives a rebuild (`D_data_volume`), through the files it writes beside its code, or a build
through its cache. The owner decided on 2026-12-17: **each project's `/data`, build cache and
writable layer is capped, one size each for every project**, `config.json`'s `dataVolumeMb`,
`buildCacheMb` and `writableLayerMb`, 1 GB, 3 GB and 1 GB as `install` writes them, and the admin's
defaults for a `config.json` written before them. A write past a cap fails "Disk quota exceeded" in
that app or that build alone.

- **The mechanism is the root's ext4 project quota.** Each capped folder is a project of its own:
  a volume's `_data`, or the snapshot folder containerd keeps a container's writable layer in. Its
  ID is the folder's inode number, unique on the root while the folder exists, and its hard block
  limit is the cap. `prod-box/shepherd-quota` sets both on the host, `chattr` and `xfs_quota`
  (`R_disk_quota`).
- **The admin runs it through Docker**: a privileged one-off container in the host's PID namespace
  that `nsenter`s the host's mounts. The admin runs as `shepherd` under `NoNewPrivileges`
  (`D_admin_on_host`), and the group docker it holds is root over the box already, so the
  container is its one way to root and no new trust.
- **A folder is capped while nothing writes there.** The app's container is created, capped with its
  `/data`, then started, the old container gone; a build's cache is made and capped before the build
  mounts it. A folder made a project while an app writes there can fail the app's renames
  ("Invalid cross-device link", `R_disk_quota`), so a running app only ever has its limits set.
- **The admin, as it starts, gives every running app the current caps**, before its builds start:
  a folder capped before takes the new limit at once, with no restart; an app never capped, one that
  ran before the quota, is restarted, capped.
- **A cap is only ever raised** (the owner, 2026-12-17). Lowered under what a folder holds, it would
  fail every write there, and a full cache every build until the weekly clear. Raising is an edit of
  `config.json` and the admin's restart; without the restart each app takes it at its next start,
  each cache at its next build.
- **The sizes come from the box.** On 2026-12-17 its 23 apps' writable layers held 90 kB to 2.8 MB
  after 6 to 12 days up, so 1 GB is some 350 times the largest. A cold Maven cache held 135 to 352 MB
  and a Gradle one 1 to 1.3 GB (`R_cache_volume`), and a full cache fails the build, so its cap sits
  over twice the largest; 23 full caches would take 69 GB of the root's 268 GB free.
- **The root's quota takes two reboots, defensively** (the owner: "check that `/` is ext2/3/4 before
  we run tune2fs … I'd rather reboot multiple times, rather than break the OS booting"). `tune2fs`
  takes the features only on an unmounted filesystem, so `install` adds a dracut module whose
  `pre-mount` hook turns them on at the next boot; on any doubt, a device not there or a type not
  ext, the hook only logs. Only then does `install` remove the module and put `prjquota` on the
  root's fstab line, after a live remount accepted it: ext4 refuses the option without the features,
  and a root whose remount fails at boot stays read-only (`R_disk_quota`). Each stage asks for its
  reboot, and the doctor names the step the caps wait for.

Why not Docker's own `size` on a volume: it is fixed when the volume is created and applied again at
every mount, so a raised key would never reach an existing `/data`, short of copying it into a new
volume; and `docker system df -v` leaves out every volume with an option. Why not `--storage-opt
size` on a container: Docker caps a writable layer that way only under overlay2 over XFS, and with the
containerd image store, the box's, it ignores the option (`R_disk_quota`). Why not one XFS image for
all volumes, mounted at `/var/lib/docker/volumes`, which needs no reboot: a filesystem in a file, a
second ceiling for every volume together with a size of its own, and no cap on a writable layer,
which lives in containerd's folder, not Docker's. Why not a loop image per volume: Docker can't set
up a loop device, so something outside it binds one per volume at every boot, an app whose device
isn't bound stays down after a reboot, and a loop image given to Docker as a bind volume, unmounted,
lets the app write to the root unseen. Why not an XFS root, or a Hetzner Volume: Hetzner's image is
one ext4 root, and a Volume costs money, sits outside the box page's disk meter, and can't be
rehearsed on the testbed. Why not only measure, and mail the admin past a threshold: the mail arrives
once the disk is full, and the owner chose a cap. Why not leave an app never capped alone until its
next deploy, rather than restart it as the admin starts: that happens once, as a box's root gets its
quota, and a box installed since has no app before its quota, so it won't recur (the owner,
2026-12-17).

The cost. **Two reboots per box**, every app down for each, the first one's apps capped only after
the admin's start restarted them. **That restart loses what an app kept beside its code**, as any
deploy does: on v-herd.app on 2026-12-17, vaadin-prototypr's workspace and security-status's H2
drafts, neither app on `/data` yet. **The root's features outlive `uninstall`**, which can't remove them
from a mounted root: unenforced, they only count, and they bend `D_admin_state`'s "nothing but the
packages survives". **A lowered key isn't refused**, only documented. **On ext4, `CAP_SYS_RESOURCE`
lifts a cap**; no container of ours has it. **A deleted folder's limit stays in the quota file**, its
project emptied, and is set anew should its inode number be another capped folder's. **A cap that
can't be set is logged, and the app or the build goes on uncapped**, rather than not at all; the
doctor shows the gap.
