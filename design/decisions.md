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

## D_docker_traefik — Why plain Docker, Traefik and Jenkins on one box, rather than Kubernetes, Dokku or a PaaS product?

Shepherd runs on one Linux box with Docker, and every part of it is an off-the-shelf tool glued by a
little code of ours. **Jenkins**, hidden from the internet, polls each project's repo and runs the
build step on a change (`D_poll_scm`); the build step runs a buildpack in a rootless podman container
inside Jenkins' own (`D_buildpack`, `D_rootless_build`). **The admin**, shepherd-java (`D_java_admin`), holds each project's descriptor in
`/var/opt/shepherd/admin/projects/<id>.json` (`D_admin_state`) and converges Docker onto it: it
starts each app as a container on a network of its own (`D_network_per_project`), and Docker's
restart policy keeps it up. **Traefik** routes `https://<id>.v-herd.app` to it through Docker labels, under one wildcard
certificate it issues itself (`D_wildcard_cert`). There is no scheduler and no registry: a
container is found again by its name, which is why the naming contract (`AGENTS.md`) is
load-bearing. Everything runs on one machine by choice; there is no story for a second node.

**Each of these is the smallest off-the-shelf answer to one job**, and the four jobs a cluster
would do — scheduling, isolation, routing, staying up — come from Docker itself: none, a bridge
network per app, labels read by Traefik, and the restart policy. **Jenkins does what the polled
farm needs and nothing else does whole**: its one executor is one build at a time on the box, its
job history is each build's log with the git SHA, its credentials reach private repos, and on v2
it has been reliable at no cost, hidden, running unpatched. **The per-project build cache, the one
requirement no product met off the shelf, comes from herokuish**, which runs as well under plain
Docker as inside a PaaS (`R_herokuish`). **Traefik needs no proxy file and no reload per app**,
and its ACME client issues the wildcard certificate with nothing else installed.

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
(`R_dokku`). Why not a Dokku-less v2 without Jenkins, a cron line polling under `flock`: that is
the same hand-made build lock, heartbeat and log filter, with nothing under them. Why not Dokploy:
tried on paper as [shepherd2-dokploy](https://github.com/mvysny/shepherd2-dokploy); a
`Dockerfile` build there takes no per-app cache flag, so its cache mounts are shared box-wide
unless each app's own `Dockerfile` names them apart, and nothing surveyed shows a per-app cache for
its buildpack builds; it also runs on Docker Swarm, takes about 1 GB for its control plane, is pre-1.0, keeps a
proprietary subdirectory and has no Google login (`R_dokploy`). Why not Coolify: the same
`Dockerfile` builds with no per-app cache flag, four mandatory containers idling at about 1 GB
before the first app, and a release that broke the build cache with per-build args
(`R_coolify`). Why not CapRover: a wildcard certificate and
resource limits both need hand-written overrides, and it keeps the last 50 lines of a build's log
in memory (`R_caprover`). Why not podman for the apps too, Docker gone: a rootless app's network
lives in a namespace Traefik on the host can't reach, so every app would need a published port, and
rootful podman has no daemon to restart a container, a systemd unit per app instead.

The cost. **Everything between the tools is ours**: the installer, the build step, the admin and
its backend, and their tests. **A redeploy stops the old container before it starts the new one**: accepted, not mitigated, since
Shepherd hosts demos and an app down for up to an hour is fine (the owner, 2026-12-01). **The
naming contract and the descriptor are ours to keep consistent with Docker.** **Jenkins and its
plugins move almost weekly, and the box follows them unattended** (the owner, 2026-12-01): Jenkins'
image is built on the box from upstream's `lts-jdk21` and a list of plugin names with no versions,
and the weekly upgrade rebuilds it on the newest of each (`R_jenkins_image`). A fix to the git,
curl or JDK inside reaches the box when upstream publishes an image with it, and nothing patches
them in between. Not yet so: there is no weekly upgrade, and the operator rebuilds the image by
hand (`safe-box-upgrade.md`). Hidden covers inbound only: Jenkins fetches and builds whatever repo
is registered, so a hole in it deploys any app's code, though not root on the box, since it holds
no Docker socket (`D_rootless_build`, `D_deploy_endpoint`). **Postgres is ours to run**, a container on the project's network that the admin starts, where a
PaaS makes it a click.

## D_buildpack — Why are apps built by a buildpack from a `Procfile`, never from their own `Dockerfile`?

Every app is built by a buildpack (the owner, 2026-11-19), run by herokuish and by nothing else
(the owner, 2026-12-01), in a container the build step starts on rootless podman inside Jenkins'
own (`D_rootless_build`), under the box's one build cap (`D_quota`). The repo
supplies its source, a `Procfile`, usually a `system.properties`, and in a `.env` whatever settings
its buildpack reads, such as `MAVEN_CUSTOM_GOALS`; the admin has no field for them. **A Gradle app
builds for production through a `stage` task** (the owner, 2026-12-01): grouped, depending on
`installDist`, with `productionMode` keyed on its name, and no `GRADLE_TASK` (`R_vaadin_builds`).
**The build step chooses the buildpack** (the owner, 2026-12-01): the one the repo names, as
`BUILDPACK_URL` in its `.env` or in a `.buildpacks`, and otherwise the Java buildpack for a
`pom.xml` or the Gradle one for a `build.gradle` or `build.gradle.kts`, each pinned to a release
tag in the build step itself. A repo with none of these is refused, never guessed. The build's cache is a podman volume the platform names for the project, `cache-<id>`, and
nothing in the repo can name another. A `Dockerfile` in the repo is never read, for any project.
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
caps never applied. **The build runs unprivileged**, as herokuish's own user in a rootless
container with no Docker socket, where `docker build` ran the repo's build as root. **herokuish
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
the build step's glue, needed two Docker 29 workarounds in their first afternoon, and add about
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
`build.gradle` is that detection without Node, a few lines of the build step. It costs the typical
repo no line, the admin no field, and keeps the versions in one place, so a bump of the Java or
Gradle buildpack is one commit here, reaching each project at its next build. The build step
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
(`D_deploy_endpoint`). The build runs as `herokuishuser` rather than herokuish's per-build random
user, whom no other image knows, and the tar made inside keeps that owner. Why not commit the
build container, one command: the build stack with every app is what this replaces. Why not
herokuish's `slug generate` and `slug import`: the same move in more commands. Why not `podman cp`
out of the build container: rootless, it writes every owner as root (`R_nested_podman`). Why not
`docker cp -a` into the runtime container: it writes every file as root too, and `/start` then
refuses to run (`R_run_image`, `R_herokuish`).

The cost. **Every hosted repo needs files it doesn't have**, colleagues' repos included: a
`Procfile`, usually a `system.properties`, and for some apps a recipe: a `stage` task in a Gradle
build file, a `.env` for Maven (`R_vaadin_builds` has both). **Those files are written for both
Heroku builders**: Heroku's Cloud Native Buildpacks read the `Procfile`, `system.properties`,
`MAVEN_CUSTOM_*` and the `stage` task too (`R_cnb_lifecycle`), which is why the Gradle recipe is a
task and not a `GRADLE_TASK` line, which `heroku/gradle` takes as a single task name; a move to CNB
needs no repo change, short of `.env` settings outside that list. Why not `GRADLE_TASK=clean
installDist -Pvaadin.productionMode` in `.env`, karibu's recipe until 2026-12-01: herokuish runs
it, CNB fails it. **Building from a `Dockerfile` is a dropped feature**, and build args go with it: a
buildpack sees the project's config vars at build time instead. **The build step carries a
detection of its own**: two build files and two pinned versions are ours to keep current, and a
repo that builds with neither Maven nor Gradle has to name its buildpack. **A build needs 3 GB**: a cold Vaadin Gradle build runs Node, failed at 2 GB and
passed at 3 GB (`R_vaadin_builds`, `R_memory_cap`); every build gets the box's one cap, 4 GB by
default, which the box reserves once, for its one build (`D_quota`). **Images are bigger**: each app carries its own JDK, 211 MB under
herokuish (`R_herokuish`). **The runtime image is ours to build**: `shepherd-runtime` holds
herokuish's binary, which must be the build's own version, so a bump of the herokuish pin rebuilds
it, and an app moves onto a new runtime image only at its next build. The admin hands each build
the herokuish image `shepherd-runtime`'s label names (`D_deploy_endpoint`), so a build never runs
ahead of the `/start` it will run on: `runtime/Dockerfile` can, between a `git pull` of a new pin
and the next `install`. **Isolation is paid in disk**: a cache volume per project, which nothing collects,
so a weekly purge removes every project's cache (the owner, 2026-12-01). Its cadence is the cache's
real lifetime: a nightly one would defeat the cache, and one fired by a full disk would let a broken
cache live until then. There is no per-project purge and no button for one: a broken cache waits
for the next purge, or for `shepherd-clearcache` run by hand.

## D_rootless_build — Why does every build run on rootless podman inside `int_jenkins`, rather than through the Docker socket?

**Jenkins holds no Docker socket** (the owner, 2026-12-02). Each build runs on rootless podman, as
Jenkins' own uid 1000, inside `int_jenkins`: `shepherd-build` creates the build container from the
herokuish image, streams the checkout in, and takes the slug from its stdout, which the admin then
deploys (`D_buildpack`, `D_deploy_endpoint`). podman, crun, `uidmap` and `passt` come from Debian's
archive inside `shepherd-jenkins`, so a rebuild of Jenkins' image upgrades them with it. Its store,
the herokuish image and every project's `cache-<id>`, is `/var/opt/shepherd/podman` on the host.

- **`int_jenkins` is relaxed four ways, and no further** (`R_nested_podman`): `seccomp=unconfined`,
  since Docker's profile refuses the user namespace; the AppArmor profile `shepherd-jenkins`, which
  `install` loads, unconfined but for `userns,` as Ubuntu's own `podman` profile is, since
  `docker-default` refuses podman's overlay mount; `systempaths=unconfined`, since Docker's masked
  `/proc` stops crun mounting the build's own; and `/dev/net/tun`, for pasta. No added capability,
  and not `--privileged`. In the image, `newuidmap` and `newgidmap` carry file capabilities in
  place of setuid, and `jenkins` gets the subuid range 100000–165535.
- **Docker caps `int_jenkins` as a whole, Jenkins and its build together**: `/sys/fs/cgroup` is
  read-only in there, and podman ignores a build's `--memory` and `--cpus` without a word. The admin
  applies the cap as each build starts (`D_quota`). The build runs at `--oom-score-adj 1000`, so an
  overrun's OOM kills take the build's processes, not Jenkins', and `shepherd-build` reads the
  cgroup's `oom_kill` count across the build, since podman's own `OOMKilled` reads that shared
  count too (`R_nested_podman`).
- **podman's run state lives on a tmpfs**, `XDG_RUNTIME_DIR` in `docker-compose.yaml`: a reboot
  restarts `int_jenkins` rather than recreating it, and with that state on the container's disk,
  podman refused every build after one (`R_nested_podman`).
- **pasta's guest mapping is off**, so a build doesn't reach Jenkins' own 8080. It does reach
  `admin.int`, where the admin's endpoints want the token (`D_deploy_endpoint`).
- **No `fuse-overlayfs`**: native overlay works, and with the fallback installed a refused mount
  would flip the store to FUSE for good rather than fail the build (`R_nested_podman`).
- **`shepherd-build` is baked into `shepherd-jenkins`**, on its `PATH`, rather than run from the
  repo's checkout (the owner, 2026-12-02): Jenkins mounts nothing of the box but its home, its
  podman store and its secrets, and `RealJenkinsTest` runs the very step the box runs. The cost:
  an edit to it ships with a rebuild of the image, not with a `git pull`.

**A hole in Jenkins is no longer root on the box.** Jenkins fetches and builds any registered repo;
with the socket, whatever took it over could start a privileged container. Now the worst it does is
deploy a slug for any project with the token it holds (`D_deploy_endpoint`). A build that escapes its
podman container lands as uid 1000 in `int_jenkins`, without `CAP_SYS_ADMIN` and without the
socket, and out of there takes a kernel bug. **Jenkins stays the image it was**: upstream's
`lts-jdk21`, `jenkins-plugin-cli` and `casc.yaml`, upgraded by one `docker compose build --pull
jenkins`, and `RealJenkinsTest` builds what the box runs.

Why not keep the socket, as until 2026-12-02: a hole in Jenkins was root on the box and every
secret there. Why not Jenkins and the admin on the host as systemd units, Jenkins building on
rootless podman there: unattended-upgrades would patch both JREs, and podman could cap a build
itself, since Ubuntu delegates the memory and CPU controllers to a user's systemd instance
(`R_nested_podman`). But Jenkins is not in Ubuntu's archive (`R_jenkins_image`), so it would come
from pkg.jenkins.io's apt repo or as a bare `.war`, a new channel onto the host, with
`jenkins-plugin-cli` from GitHub releases beside it; `admin.int` would give way to a file-provider
route for the admin and a port of its own for each JVM; two units, two users, two JREs and
`loginctl enable-linger` would be `install`'s and `uninstall`'s to keep symmetric; Jenkins' upgrade
would split into its core, its plugins and its JRE, each by its own road; and `RealJenkinsTest`
would test an image the box no longer ran. Why not let the admin build, Jenkins only polling:
`D_deploy_endpoint`. Why not podman's own caps on each build: they need a cgroup subtree `jenkins`
can write that also holds Jenkins' processes, which is a delegation made by hand against Docker's
and systemd's ownership of the tree, or `--privileged`, or Sysbox, a runtime from outside Ubuntu's
archive. Why not Docker-in-Docker, or rootful podman in `int_jenkins`: each needs `--privileged` or
the capabilities it is made of, which hands the build root on the box again. Why not Ubuntu's own
`podman` and `crun` profiles, attached by path, under AppArmor `unconfined`: on one boot of the
testbed a podman process missed them and was refused its user namespace (`R_nested_podman`). Why
not narrower seccomp and AppArmor profiles than unconfined (the owner, 2026-12-03): both work,
Docker's seccomp profile with ten syscalls more and `docker-default` with podman's mounts
(`testing.md` → *narrow-profiles*), but the build already runs inside podman's whole barrier, its
own seccomp filter included (`R_nested_podman`), and the rest would guard only Jenkins and git,
which run nothing a repo ships as long as the job doesn't recurse into submodules.

The cost. **Two of the four relaxations are `unconfined`**: Jenkins, git, podman and conmon run
with no seccomp filter, and nothing in `int_jenkins` has AppArmor confinement, the build included.
A build that escapes its podman container still carries podman's seccomp filter, and meets the
rest of the kernel, user namespaces included, as uid 1000. **A build shares its cap with Jenkins**
(`D_quota`). **Two container engines on one box**: the herokuish image sits in podman's store for
builds, 1.06 GB, and in Docker's to build `shepherd-runtime`; the weekly purge prunes both.
**An AppArmor profile on the host**, which `install` loads and `uninstall` removes. **A build
reaches `admin.int`**: the admin's endpoints, where the token is required. About the same speed: `hello-maven` built in 43 s warm, against 34 s under
the socket (`testing.md` → *podman-build*).

## D_poll_scm — Why does Jenkins poll each repo, rather than take a webhook or a push?

Each project is a Jenkins job whose git trigger polls the repo every five minutes (`H/5`) and builds
when the branch moved. Nothing is triggered by pushing, and nothing needs access to the repo beyond
reading it. A rebuild without a change is the admin's *Build* button.

**Shepherd hosts repos its operator does not own**: colleagues' demos, example projects and addons.
A webhook needs admin rights on every hosted repo to install it, which a farm of other people's
projects does not have. Push-to-deploy, the Heroku and Dokku model, makes this box each app's
canonical remote, so hosting someone else's repo would mean a mirror and a push mechanism for it;
that inverts who has to cooperate. A poll needs nothing from the repo's owner.

Why not rebuild every project on every tick, changed or not: it would pick up moved dependency
versions and new base images for free, but each tick would then rebuild the whole farm, which is
the load the build cache exists to absorb. Why not Dokku's `git:sync` from a cron line: tried in
shepherd2-dokku, where every tick left a build record behind and needed a filter to read past
(`D_docker_traefik`).

The cost. **Deploy latency is the poll interval**, five minutes, and that is accepted. **Jenkins is
the heaviest component on the box**, and exists for this requirement and for one build at a time.

## D_private_repos — Why does a private repo clone with a deploy key per project, made by the admin?

A private repo, on GitHub or gitlab.vaadin.com and nowhere else (the owner, 2026-12-02), clones
over SSH with an ed25519 key pair the admin makes for that one project. The admin keeps the private
half; the user only ever handles the public half, which the repo's owner adds to the repo as a
read-only deploy key. Jenkins clones with a copy of the private half, credential `deploy-<id>`,
and the build never sees it: `shepherd-build` streams the checkout without `.git` into the build
container (`D_rootless_build`). This is the one place a hosted repo's owner must do something for
Shepherd (`D_poll_scm`), once.

**What it buys.**

- **One repo per key, read-only.** GitHub refuses a deploy key already on another repo
  (`R_deploy_keys`), so a key per project is what GitHub wants anyway; GitLab would share one, a key
  per project still holds it to one repo. Both make a deploy key read-only unless write access is
  ticked.
- **No secret crosses the browser**: the public key goes out, nothing comes in.
- **No ownership check to write.** The credential's id derives from the project's, never typed, so
  a project can't name another's. A project registered from someone else's private repo gets a key
  that repo's owner will never add, so it never clones.
- **No box admin per repo, no expiry, no rotation chores.** Revoking is the repo's owner deleting the
  deploy key on the forge.
- **The same on both forges**, checked 2026-12-02: the Vaadin GitHub org allows deploy keys (`gh api
  orgs/vaadin` answers `deploy_keys_enabled_for_repositories: true`), and gitlab.vaadin.com runs
  GitLab 19.4.10 Community Edition (`glab api version`), whose every tier has them. Adding one takes
  a repo's admin on GitHub and a Maintainer on GitLab: a demo's owner usually is; a vaadin org repo
  whose user isn't asks its admin, once.

**Who holds the risk**: a hole in Jenkins takes every key with it, read access to each private
repo, as under any of the options below; Jenkins is patched only as fast as upstream publishes
(`D_docker_traefik`). A key per repo bounds it to read access on those repos, never to a person's
account.

**Where the pieces live** (the owner, 2026-12-03):

- **The descriptor holds the flag alone, `gitRepo.private`, neither half of the key.** A private
  half there would ride `D_admin_state`'s edit path, `show -p <id>` → an editor → `update -f -`,
  through the operator's terminal and temp file, and every `update` would have to bring it back
  intact, with no good meaning for a file that dropped it; and every listing and `validate()` loads
  every descriptor, so the key would travel wherever a project is printed or logged. The public half
  is derived, `ssh-keygen -y`: a stored copy is one that can disagree.
- **The private half lives in the admin's state, `deploy-keys/<id>`, and Jenkins holds a copy**,
  pushed with the job at each create and update. The project's page shows the public key for as long
  as the project lives, and Jenkins' API hands no secret back, so the public half would need a home
  outside Jenkins anyway; and the descriptor is the source of truth Jenkins is converged onto, the
  credential one more thing pushed with the job. Not the reason: a rebuilt or recreated
  `int_jenkins` loses nothing either way, `jenkins_home` being a bind mount, and a credential made
  through the API survives a recreated container (`R_jenkins_image`). The admin's copy guards
  against a wiped `jenkins_home`, and would keep the keys with the descriptors should an uninstall
  ever keep the projects. **The second copy opens nothing new**: the admin drives Jenkins as its
  admin, and a Jenkins admin reads any credential, through the script console or a job that uses
  it, so a hole in the admin reaches every key already. Uninstall removes it with the rest of the
  admin's state (`D_admin_state`); after a reinstall each private project's owner adds a new key.
- **`Projects` makes the pair, with `ssh-keygen` from Ubuntu's `openssh-client` in
  `shepherd-admin`**, so the web admin and the CLI share one keygen; rather than hand-encoding
  OpenSSH's private-key format, or a library for it.
- **The web form makes the key when *private* is ticked, not at *Save***, and hands it to
  `createProject`, so the key is on the forge before the first poll and the first build clones. The
  CLI has no such moment: `create` makes one and prints it, and the first poll fails until the owner
  adds it.

**A private repo takes its SSH URL, and an SSH URL a private repo**: no forge serves SSH without a
key. Since a project's URL can't change after it is created, neither can `private`: switching
between the two is deleting the project and registering it again.

**SSH checks the forge against host keys this repo pins**, in `prod-box/jenkins/casc.yaml`, through
the git client plugin's *Manually provided keys* strategy; any other host is refused, never asked
about and never trusted at first sight (`R_jenkins_image`). The keys are public, fine in a public
repo; a forge that changes its key is updated there by hand (the owner, 2026-12-03), and another
forge is one more line. The ed25519 key alone, as the plugin's own sample pins, which OpenSSH then
negotiates. Each came from where it can't be forged:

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
clicking it into Jenkins and typing its UUID into each project. One key opens every repo it was
invited to, a project can point at any of them, so no ownership check is possible, and the box's
admin is in the loop once per repo.

The cost. **A forgotten key is a failed build**, `Permission denied (publickey)` in its log, and
nothing tells the user sooner. **Each private project's owner adds a key once**, again after a
reinstall, and every v-herd.eu private project's owner at the cutover. **Another forge is a code
change**, a pinned host key.

## D_network_per_project — Why one Docker network per app, with Traefik on the host's network?

Each app runs on a private bridge network of its own, `<id>.shepherd`, with nothing else on it, its
Postgres aside once there is one. Jenkins and the admin get their own network, `admin.int`, which
no hosted app ever joins. **Traefik joins none of them**: it runs on the host's network and reaches
each container by its IP (the owner, 2026-12-01). The admin creates a project's network, if it is
missing, before every `docker run` of the app. The installer writes enlarged
`default-address-pools` into `/etc/docker/daemon.json`.

**The apps are mutually untrusted**: other people's example projects and addons, each listening on
8080, on one Docker daemon beside admin containers that hold the Docker socket and the Jenkins
credentials. On a network of its own an app reaches neither another app nor the admin
(`R_bridge`). Through Traefik an app reaches another only as the internet does, at its public URL,
so nothing routed may be private: Jenkins has no router, and Traefik has no API (`D_hosting_firewall`).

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
reach every other app's 8080 and the admin containers. Why not one shared network with
`enable_icc=false`: it walls the apps off from each other as well as a network each does
(`R_bridge`), and from their own Postgres too. Why not Docker's default `bridge`: the shared
network again, and no DNS by container name.

The cost. **Docker's default address pools cap the box at about 29 networks**, 28 projects once
`admin.int` is taken, so the installer enlarges them; the setting takes effect when the daemon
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
dashboard, and Jenkins and the admin publish no port.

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
decides the Docker the box runs; everything else is an image — Traefik's, Jenkins', the buildpack
builder's (`R_herokuish`) — or ours. On 2026-12-01 the testbed ran the installer on a fresh Ubuntu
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
the admin borrows the host's `docker` binary, which keeps it in step. **Anything passed
through `sudo` is passed by name** — `--preserve-env=NAME`, never `sudo -E`. **The installer's one
run on its own release is the testbed's**; the box it is for has not run it yet.

## D_java_admin — Why is the admin our own Vaadin web admin and CLI, kept in this repo?

**Anyone with a vaadin.com Google account registers and runs their own projects from the browser,
and sees only their own.** That takes four things together: a browser UI, a Google sign-in held to
one domain, a project list per owner, and registration from that browser. shepherd-java, the admin
v1 and v2 already ran, has all four: `googleSSOClientId` with `ssoOnlyAllowEmailsEndingWith`, a
`UserRegistry` with `USER` and `ADMIN`, and `Project.canEdit()` over the owner and
`additionalAdmins`.

- **One Gradle module, `shepherd-web`** (the owner, 2026-12-03): the Vaadin web admin, its
  control API, and the backend in its `backend` package, which imports no Vaadin. It was three
  modules, the library `shepherd-java-api` under a web admin and a Kotlin CLI; once the CLI was
  rewritten as Bash over the control API, the library had one consumer, and the split bought only
  the compiler's word that the backend stays free of Vaadin, while it cost `explicitApi()`'s
  modifiers on every declaration and `internal` out of the web tests' reach. `shepherd-cli`, through
  which the operator, a script or the agent drives a box over SSH, the testbed's or v-herd.app's,
  gains a verb when a script or the testbed needs one; it does not mirror the web admin. The code
  was copied from shepherd-java-client at its `b92c65a` on 2026-12-01, without its history, and
  lost the Kubernetes backend in the same pass.
- **No interface over the backend, one seam under it** (the owner, 2026-12-03): the UI and the
  API call `Projects` and the parts directly, and the one interface is `RuntimeContainerSystem`,
  at Docker, which dev mode and the tests fill with an in-memory twin under the real `Projects`.
  Not a `ShepherdClient` interface with a fake beside its one implementation, as the library
  had from its several backends: the fake re-implemented the checks and drifted from them (its
  delete kept the builds, its every project was always building), so the UI tests tested the fake.
- **The descriptor is the source of truth**: `/var/opt/shepherd/admin/projects/<id>.json`, written
  by the admin, with Docker and Jenkins converged onto it (`D_admin_state`).
- **The library is no longer published to Maven Central**, as `shepherd-java-api`; the published versions stay.
  The old repo is frozen as v1's admin until v-herd.eu retires.
- **It assumes its one deployment** (the owner, 2026-12-01): deployed on v-herd.app,
  `mavi@vaadin.com` the admin, Google sign-in held to `vaadin.com` addresses. These are values the
  installer writes into `/etc/shepherd/config.json` (`hostDNS`, `adminEmail`, `googleSSOClientId`,
  `ssoOnlyAllowEmailsEndingWith` and the rest), never a prompt and never a literal in the Kotlin
  code: `Config` defaults neither the domain nor the admin, so a `config.json` without them stops
  the admin. The testbed is the one box that gets other values (`D_admin_login`, `D_wildcard_cert`).
- **It runs in a container, `int_shepherd` on `admin.int`, from the image `shepherd-admin`, which
  the box builds** (the owner, 2026-12-01); a `shepherd-` name never collides with a project's
  `shepherd/<id>`. No image is published: `install-box`, run on the dev box, builds `shepherd-web`
  and `shepherd-cli` in production mode, stamped with `git describe` for the menu's foot, and ships
  them into `/var/opt/shepherd/admin-image`, the build context `docker-compose.yaml` names; there
  `docker compose build --pull shepherd && docker compose up -d shepherd` builds the image on a
  freshly pulled JRE and recreates `int_shepherd` alone. The same two commands with no new build
  are how the admin's JRE gets patched. It drives Docker with the host's own `docker` binary,
  mounted in, so its CLI always matches the daemon.
- **One command from the dev box installs the box, updates it and redeploys the admin** (the
  owner, 2026-12-02): `install-box` pushes the working tree's `prod-box/` to the box as
  `/opt/shepherd`, file for file (the owner, 2026-12-03), runs `install` there, which does only
  what is missing, and then ships the admin. The box holds no checkout of this repo and no git, and
  its installer and admin come from one working tree; the testbed is installed by the same command.
  `install` runs on the box as root, builds nothing of the admin, and stays runnable alone. A push
  replaces `/opt/shepherd` whole, so nothing is edited there by hand: what the box's compose file
  needs of the box, its domain, `install` writes beside it into `.env`, from `config.json`.

**It already exists, and it is the only road that meets the requirement whole**: every road below
either writes a browser UI with sign-in and ownership from scratch or goes without one. **It is a
Vaadin app, which suits Vaadin the company** and the Vaadiners who use it. **One repo describes the
box**: the naming contract (`shepherd_<id>`, `shepherd/<id>`, `<id>.shepherd`) is written twice, in
the installer's Bash and in the admin's Kotlin, and the two call each other — every Jenkins job the
admin creates runs `shepherd-build`, and `shepherd-build` ends by handing the
built app to the admin's `/jenkins/` endpoint — so a change to either side lands in one commit
(`D_docker_traefik`). **The
library stops being published** for the same reason: its scope is one box, and reuse by anybody
else is doubtful. **One deployment needs no configuration surface**: a knob nobody turns is a code
path nobody drills, so a value becomes configurable only when someone else wants to run the box.

**In a container, the admin is wired like the rest of the box**: Traefik routes it by its labels,
as it routes every app, and serves it https under the same wildcard; it reaches Jenkins as
`jenkins:8080` on `admin.int`, with no port published; the build step calls it back on the same
network, at `int_shepherd:8080` (`D_deploy_endpoint`); and the host carries nothing but Docker. The
CLI reaches the operator's PATH anyway, as `prod-box/shepherd-cli`, a wrapper that `docker exec`s
it, linked into `/usr/local/bin` the way the cache purge is linked into cron. It costs the CLI the host's files: a
descriptor goes in on stdin, as `-f -`. Isolation plays no part: the admin is trusted, and the
Docker socket makes it root on the box wherever it runs.

Why not CLI only, over SSH, which shepherd2-dokku chose until 2026-11-18 when the requirement had
been relaxed so that the JVM could go: a Vaadiner has nothing to log in to, and every user needs a
key and a shell on a box where a shell reaches Docker (`D_single_operator`). Why not a TUI on
Tuile, reached over SSH: the cheapest to build, and the same key per user. Why not Jenkins' own UI,
the third-party UI already on the box: Jenkins knows jobs, not projects, so it knows neither the
descriptor, the container nor the runtime limits; its per-job permissions are a plugin the
installer turns off;
and it would have to face the internet, though a hole in it is root on the box (`D_docker_traefik`).
Why not oauth2-proxy held to vaadin.com in front of something small, a read-only status page
or a small web UI over the CLI: a gate without ownership, through which everyone could destroy
every app; the status page answers "is everything up", not "let me register my project"; and the
small web UI is a web UI written from scratch when one exists. Why not a PaaS's own UI, Dokploy's,
Coolify's or CapRover's: each comes with its platform, which `D_docker_traefik` turns down, and
Dokploy's has no Google sign-in; Dokku has no web UI outside Dokku Pro, which is proprietary, paid
and licence-checked against the public internet (shepherd2-dokku's `design/decisions.md` → *Why is
the admin shepherd-java-client, driving Dokku directly?*). Why not keep shepherd-java-client a repo
of its own, consumed from Maven Central: two repos describing one box, a release between every
change and its first use, and the naming contract mirrored across a repo boundary. Why not ask for
the deployment's values at install: the answer would be the same every time, and the testbed
installs unattended. Why not literals in the code: the testbed runs the same build with other
values, and the box's own `config.json` is where the operator looks for them. Why not run it on the
host, as a systemd unit on Ubuntu's JRE, as shepherd2-dokku decided (its `design/decisions.md` →
*Why does the admin run on the host rather than as a Dokku app?*): unattended-upgrades would patch
the JRE and `shepherd-cli` would read the host's files, but the web admin is the control
surface and the redeploy pulls a patched JRE anyway, while the host costs a second way for Traefik
to route (a file-provider route to the host gateway), Jenkins published on a host port, a new road
for the build step's call back, and a unit, a user, a JRE and a folder more for `install` and
`uninstall` to keep symmetric. Why not keep publishing the image to Docker Hub: the library's
reason again, one deployment and a release between every change and its first use. Why not a
Docker client of the admin's own, docker-java over the socket or a CLI inside the image: a library
can fall below the daemon's minimum API version after an apt upgrade of `docker.io`, as Traefik's
built-in client did (`docker-compose.yaml` needs Traefik 3.6+), while the mounted binary moves with
the daemon; and Ubuntu packages no CLI apart from the daemon. The mounted binary runs in any current base image: Ubuntu 26.04's,
from docker.io 29.1.3, needs glibc 2.34 at most (read on the dev box, 2026-12-01). Why not drop
the CLI once Jenkins stopped calling it (`D_deploy_endpoint`), since the web admin does all it
does: only through a browser, while the CLI makes a box scriptable over SSH, the testbed's above
all, where a project is registered in one line rather than through a form behind a tunnel; and it
costs one module and one wrapper (the owner, 2026-12-02).

The cost. **A JVM runs on the box**, the admin's, beside Jenkins'. **Its JDK is as fresh as the
last redeploy**: nothing else pulls the base image. **A redeploy restarts the admin**, so a build
that hands its app over in those seconds fails, and the app keeps its previous image until its next
build. **The admin holds root over every app**: it drives Docker through
its socket, so its sign-in is the box's real security perimeter (`D_single_operator`,
`D_admin_login`). **The Vaadin app is ours to keep up**: Vaadin, Kotlin and every other dependency
move, and nobody else upgrades them. **A fix v1 also needs is made twice** until v-herd.eu retires,
in the frozen repo and here. **Another deployment edits the installer**, since the values are
written there and never asked for.

## D_doctor — Why is the box's health check a script on the host that fails `install-box`, rather than a verb of the admin's CLI?

**`shepherd-doctor` checks what nothing else watches** (the owner, 2026-12-01; built 2026-12-03).
Every part of the box restarts itself: Docker's restart policy, the compose file's
`restart: always`, Traefik's renewal ticker. So a part that stays down goes unnoticed until a user
reports it: a Jenkins left quieting down after an upgrade, an app whose container is gone, a
wildcard whose renewals fail. It checks the three `int_*` containers, the admin and Jenkins
answering, Jenkins out of quiet-down, the certificate Traefik serves for `admin.<hostDNS>`, and
every built project's container and its app through Traefik; its header has each check and its
threshold. It only reads, so it is safe at any hour, and it exits 1 naming what is wrong.

**On the host, in Bash, because the admin is one of the things it checks**: `shepherd-cli` runs
inside `int_shepherd` and stops with it. The doctor reads what the admin reads anyway, the
descriptors with `jq`, Docker with `docker inspect`, Jenkins' JSON API with the password `install`
wrote, and probes each app the way users reach it: through Traefik on the box's own :443, by name.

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
15 s, and Jenkins, the slowest to start, a minute and a half. On the testbed every app answered
within 34 s of the reboot command (`testing.md` → *reboot*), and the doctor passed 13 s after the
boot (*doctor*); an app slower to boot than that reads as a problem until a second run.

The cost. **An app's own failure fails `install-box`**: a demo its owner broke reads as a problem
of the box until it is fixed or deleted. **A first install on v-herd.app fails the doctor for a
minute or two**: the wildcard's order over DNS-01 takes that long, and until then Traefik serves
its default certificate.

## D_single_operator — Why is there exactly one SSH keyholder, with every other user in the admin?

Shepherd has always had users, each seeing, creating, editing and deleting only their own projects,
and nothing under the admin can carry that. **Docker has no users**: whoever reaches its socket
starts any container, privileged ones included, and so holds every app and the host. **Jenkins'
permissions per job are a plugin** the installer turns off, and Jenkins is meant to be hidden from
the internet anyway. So "every user gets a shell" is not a mapping of the old model; it is its
removal.

- **Exactly one person holds a key: the operator**, root over SSH, keys only. They run `docker`,
  `docker compose` and `shepherd-cli` from one shell, and are the one person who reaches Jenkins.
- **Every other user is in the web admin and never gets a key** (`D_java_admin`). Ownership lives
  in the admin: a user sees and edits the projects `Project.canEdit()` allows, those they own or
  are an additional admin of, and only an `ADMIN` sees all of them, registers a project for someone
  else or names its additional admins.
- **Jenkins has one account**, `admin`, with a random password that `install` writes to
  `/etc/shepherd/jenkins/admin-password`. Jenkins reads that file at every start (JCasC), and the
  admin reads the same file to drive it, so the password has one copy, and a new one is the file
  deleted, `install` run again and both containers restarted (the owner, 2026-12-01). Jenkins is
  hidden from the internet: no router, no published port; the operator reaches it through an SSH
  tunnel. Why not keep the password in `config.json` as well: two copies, and a re-run could make
  no new one once `config.json` exists, since it is never rewritten. Why not no account at all,
  since nothing routes to Jenkins: one missing label routes it (`R_traefik`), and its script
  console is root on the box.
- **Root over every app is acceptable for the admin.**
- **The emergency path is the operator over SSH with plain `docker` and `docker compose`.**
  Stopping, starting, inspecting and reading the logs of any container, the admin's own included,
  needs no JVM. What needs the admin is turning a descriptor into a container: a registration, a
  changed setting, the deploy at the end of a build.

**Every way of giving a second person a shell gives them the Docker socket**, and with it every app
and the host, while still giving nobody a browser sign-in. **The admin enforces ownership in its
own code**, where shepherd-java already had it written, and drives Docker with power over every
app. **The apps don't depend on the admin**: Docker's restart policy keeps them up, so a broken
admin, Google client or JVM costs the users their self-service and their deploys, never their
running apps, and never the operator their box.

Why not a key per user in the `docker` group: root on the box for everyone, with no line between
one user's containers and another's. Why not a Docker authorization plugin holding each user to
their own containers: a security-critical component in Docker's own request path, ours to write or
adopt and keep, and still no browser sign-in and no self-registration. Why not Jenkins' users with
per-project permissions: Jenkins knows jobs, not containers or descriptors; its per-job permissions
are the plugin the installer turns off; and Jenkins would have to face the internet. Why not a TUI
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

## D_quota — Why does the admin enforce the memory quota, and nothing enforce it on the operator?

Each project claims a runtime memory limit, every build gets the box's one build cap, and Docker
enforces each: `docker run -m` on the app's container, and `docker update` on `int_jenkins`, which
holds the build and Jenkins with it (`D_rootless_build`). A limit is a ceiling, not a reservation, so the box's memory is shared
on promise, and nothing in Docker sums the promises or refuses the one that doesn't fit.

- **`Projects.validate()` refuses any create or update that would take the box over
  `memoryQuotaMb`**: every project's runtime memory plus the build cap once, since Jenkins runs one
  build at a time, `numExecutors: 1` in `prod-box/jenkins/casc.yaml`. It also holds each project
  under `maxProjectRuntimeResources`.
- **One build cap for every project** (the owner, 2026-12-02): `buildResources` in `config.json`,
  4 GB and 4 CPUs as `install` writes it; a project can't ask for more or less. "That's also how
  Heroku used to work: unconfigurable caps for projects I think". As each build starts,
  `shepherd-build` calls the admin's `/jenkins/projects/<id>/build` (`D_deploy_endpoint`), which
  caps `int_jenkins` at it with `docker update`, memory and swap alike, so an edit to `config.json`
  applies at the next build, and a recreated `int_jenkins` is capped before it builds anything. The
  cap holds Jenkins too, so `memoryQuotaMb` sets nothing aside for it. A box with fewer CPUs than the cap
  gives a build all of its own, since Docker refuses a `--cpus` above the host's count.
- **The sum is read from the descriptors**, the source of truth Docker is converged onto, so a
  project counts from its registration, before its first build has made a container.
- **Both front-ends go through it**: the web admin and the CLI create and update through the same
  client.
- **A hand `docker run` or `docker update`, or a descriptor edited in place, bypasses it**, and
  that is accepted; the operator's supported edit, `shepherd-cli update -f -`, is validated
  (`D_admin_state`). `stats`, in the CLI and in the web admin, shows the quota beside the host's
  own memory.
- **`memoryQuotaMb`, the runtime maxima and the build cap are in `config.json`**, written by the
  installer for the one box (`D_java_admin`).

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
anyway, so a lower cap protected nothing, and a higher one was the box's raised for all. Why not
hand the cap to the Jenkins job as an env var: a job is rewritten only when its project is saved,
so an edited `config.json` would not reach it. Why not cap `int_jenkins` once, at the admin's
start or in `docker-compose.yaml`: `docker compose up -d` after a rebuild of Jenkins' image recreates
it uncapped while the admin runs on, and Compose can't read `config.json`, so a copy in `.env` would
be the fact twice. Why no setting for the builds that run at once,
`concurrentJenkinsBuilders` until 2026-12-02 (the owner): it repeated `casc.yaml`'s executors by
hand, and every build runs under `int_jenkins`' one cap, so a second executor would split that cap
rather than add one (`D_rootless_build`). Not explored: `--memory-reservation`, a soft claim
in place of limits, letting the kernel arbitrate (`R_resource_limits`).

The cost. **The quota holds on the operator's path only as far as their discipline does**, and a
lapse shows only in the host's memory, since the quota counts descriptors. **The build cap is
claimed box-wide whether a build needs it or not**: raising it for one hungry project raises it for
all, and lowers what every project's runtime may claim. **A build gets the cap less Jenkins' share**,
about 500 MB. **A build needs the admin up**: the admin caps it as it starts, and takes the app over
after (`D_deploy_endpoint`). **One executor is assumed, not read**: a second in `casc.yaml` would
split the one cap between two builds.

## D_build_timeout — Why is every build cut at one deadline, inside its own container, rather than by Jenkins?

**Every build gets the same time, `buildTimeoutMinutes` in `config.json`, 15 as `install` writes
it** (the owner, 2026-12-02: "for a demo, 15 minutes should be plenty", "a global setting"). The
build step asks the admin for it with the build's caps (`D_quota`) and runs herokuish's `/build`
under `timeout`, inside the build container: at the deadline the build's processes die, the
container exits by itself, and the build step removes it and fails the job with "the build ran past
its 15-minute limit". **Jenkins' own timeout stays, at 60 minutes**, a backstop for a hang outside
the build container, the clone or the deploy; the setting is held to 50, so those still fit.
Fifteen minutes is room to spare: `hello-maven` builds in under a minute and a Vaadin Gradle app
cold in under five (`R_vaadin_builds`), while a build thrashing at its memory cap ran 27 minutes
before the kernel killed it (`R_memory_cap`), the one executor held all along.

Why not Jenkins' timeout alone, at the configured minutes, which every job carried at 15 until
2026-12-02: a job's XML is written when its project is saved, so an edited `config.json` would not
reach the jobs already there, and the build's own deadline names its cause in the log. An abort
left nothing of a podman build behind (`R_nested_podman`); under the Docker socket it left the
build running until Jenkins escalated to KILL, since the `docker` client forwarded the signal to the
build container's PID 1, which ignores it (`R_resource_limits`). Why not a deadline per project: the same answer as the build cap's
(`D_quota`).

The cost. **A build that genuinely needs longer fails**, every time, until the operator raises the
deadline for every project. **Two timers**, the build's and Jenkins' backstop, which the config's
ceiling keeps in order.

## D_deploy_endpoint — Why does the build step hand the built app to the admin over HTTP, with a token, rather than through the admin's CLI or a shared folder?

**Jenkins clones and builds; the admin deploys** (the owner, 2026-12-02). The build step reaches the
admin at `http://int_shepherd:8080/jenkins/` on `admin.int`: `POST projects/<id>/build` as the build
starts, which caps `int_jenkins` and answers the caps, the deadline and the herokuish image to
build on (`D_quota`, `D_build_timeout`, `D_buildpack`), and `PUT projects/<id>/slug` with the built
`/app` as a tar. The admin unpacks it as root in a container from `shepherd-runtime`, `app/` alone, commits that
as `shepherd/<id>`, restarts the project on it, and answers once the container is up; the job fails
with the admin's error in its log when the deploy does (`curl --fail-with-body`). The endpoints are
Javalin in a servlet beside Vaadin's, `JenkinsServlet`, the way Vaadin Boot documents REST.

- **Every request carries a token** (the owner, 2026-12-02), `/etc/shepherd/jenkins/deploy-token`,
  random, which `install` writes beside Jenkins' password: Jenkins reads it under `/run/secrets` at
  every build, the admin under `/etc/shepherd` at every request. **`admin.int` is not private from
  the two sides that matter**: Traefik routes every path on the admin's port to the internet unless
  told otherwise, and every build runs in Jenkins' own network namespace (`D_rootless_build`), so it
  reaches `admin.int` itself: a build's call without the token was refused 401 there
  (`R_nested_podman`). Without the token, anyone on the internet or any
  project's build would replace any app's code, and the replacement would start with that project's
  runtime env vars, secrets included.
- **Traefik leaves `/jenkins` out**: the admin's router rule is `Host(…) && !PathPrefix(/jenkins)`
  (`prod-box/docker-compose.yaml`), so a leaked token isn't open to the whole internet.
- **The slug reaches curl through a file**, in the build step's temp folder: from a pipe, curl holds
  the whole body in memory, about 210 MB for a Vaadin app, and would upload an empty or cut-off tar
  after a failed build. From a file it sends the length, so an upload cut short fails at Jetty
  rather than deploying a short tar. The file lives one build, never in the checkout, which the next
  build streams in whole.
- **The request stays open through the commit and the restart**: Jetty's idle timeout cuts a stalled
  read or write, not a handler at work (`R_jetty_idle_timeout`).
- **One image per project, and no rollback** (the owner, 2026-12-02). Each commit carries the label
  `shepherd.project=<id>`; once the new container runs, the admin prunes the project's images that
  lost the tag to it, and a delete prunes them all. A build that passes replaces the app for good: a
  broken app is repaired by a commit and the rebuild it starts. A build that fails, in the build
  step or at the slug's import, leaves the running app and its image as they were, and the prune
  never takes an image a container runs (`R_run_image`).
- **Starting a build is a POST, per project**: it changes the box, and a job whose project was
  deleted fails with 404 before it builds anything.

**It is a road to the admin that needs no Docker socket**, which Jenkins doesn't have
(`D_rootless_build`). **The deploy lives where the app's container is run**: the
image's name and the commit sit in `TraefikDockerRuntimeContainerSystem` beside the `docker run`
that starts it, so the build step no longer names `shepherd/<id>`. **Extracting `app/` alone** keeps
a crafted slug off the runtime image's `/start` and `setuidgid`.

Why not the CLI through `docker exec`, until 2026-12-02: it needs the Docker socket in Jenkins, and
a JVM start per call. Why not a slugs folder, `/var/opt/shepherd/slugs/<id>.tar` with the id alone
over HTTP: the last slug is kept already, as the top layer `docker commit` gives `shepherd/<id>`,
and a redeploy without a rebuild is that image's restart. Moving a slug onto a new `shepherd-runtime`
isn't a use either: a slug runs only on the herokuish that built it, so a pin bump rebuilds
(`D_buildpack`). The folder would be a second copy of every app, 200 to 300 MB each; a folder and two
mounts for `install` and `uninstall`; and a file nobody removes, since the admin mounts it read-only
and Jenkins never hears that a project was deleted. Why not leave the endpoint open on `admin.int`,
the owner's first thought: the token bullet. Why not hand the admin the checkout, the admin building
and Jenkins only polling: one engine and the build's own cap, but it breaks the picture of Jenkins as
the one that clones and builds (the owner, 2026-12-02). Why not leave the old images to the weekly
prune: they pile up per build, not per app, 200 to 300 MB each, so a project with ten commits in a
week left about 3 GB. Why not keep the previous build as `shepherd/<id>:previous` for a rollback:
nothing rolls back, and it would double every app's images (the owner, 2026-12-02).

The cost. **A build needs the admin up at both ends**: a deploy that meets the admin restarting
fails, and the next commit or the *Build* button retries it. **A deploy whose `docker run` fails
after the commit leaves the app down**: the old container goes before the new one starts under its
name, and the new image already holds the tag. Accepted (the owner, 2026-12-02): it takes a broken
daemon or a full disk, and closing it would start every restart's container under a second name. **The slug crosses `admin.int` once
per build**, and sits on Jenkins' disk for the build's last minute. **A second web framework in the
admin**, Javalin beside Vaadin, for two routes. **Whoever holds the token deploys any project**:
Jenkins holds it, so a hole in Jenkins replaces any app's code, and the replacement starts with that
project's runtime env vars, secrets included. It is the worst such a hole does, with no socket in
Jenkins (`D_rootless_build`).

## D_admin_namespace — Why are project ids beginning with `admin` or ending in `-admin` reserved?

A project's id is its hostname, `https://<id>.v-herd.app`, and hostnames there are first-come. The
admin plane lives under the same wildcard: the web admin at `admin.<domain>`, and in v2 Jenkins at
`jenkins-admin.<domain>`, a router gone now that Jenkins is hidden. Any admin surface still to
come, a status page or a build-log view, is reached over https as well, and so needs a name under
the wildcard.

- **`admin`, any id ending in `-admin`, and any id beginning with `admin` are refused**:
  `jenkins-admin` as well as `admin-status` and `admintools`.
- **The admin checks it at its own entry point**, in `createProject` and in `validate()`, so the
  web admin and the CLI refuse alike. Nothing else is reserved.

**A namespace is far cheaper to reserve than to reclaim.** Reclaiming one means renaming a live
project, and the id is its URL, its container, image and network, its Jenkins job, its descriptor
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

- **`/etc/shepherd/config.json` is configuration alone**: the installer writes it once, root-only,
  and never rewrites it; the operator edits it; `int_shepherd` mounts `/etc/shepherd` read-only, so
  the admin cannot write there even by mistake. Jenkins' password is beside it, in
  `jenkins/admin-password`, owned by Jenkins' uid 1000 (`D_single_operator`).
- **The state is in `/var/opt/shepherd/admin`**: each project's descriptor as `projects/<id>.json`,
  the user registry as `users.json`, and the admin's random password as `admin-password`, 0600
  (`D_admin_login`). The folder
  is root-only and mounted read-write into `int_shepherd` at the same path, so a path the admin logs
  is one the operator can open.
- **One JSON file per record, each write atomic**: the new content goes to a temp file beside the
  old one, is flushed, and is renamed over it; a listing reads only `*.json`.
- **The operator changes a descriptor through the admin**: `shepherd-cli show -p <id>` into a file,
  an edit, `shepherd-cli update -f -` from it, validated and compared against the stored descriptor
  like any save. Editing the stored file in place is unsupported.
- **`uninstall` removes all of it, `/etc/shepherd` included, and `install` starts from no state**
  (the owner, 2026-12-01).

**A file in `/etc` invites an edit, and nothing makes that edit take.** A project's settings live
three times: in its descriptor, in its Jenkins job (the build env vars and limits, the repo and
branch) and in its container (the runtime env vars, limits and labels). A descriptor edited in place
reaches the container at the next build unvalidated, since the build step's `restart` reads it
afresh and never calls `validate()`; it never reaches the Jenkins job; and an `update` from the same
file sees no change, since `updateProject` picks a rebuild or a restart by comparing against the
stored descriptor. Through `update -f -` the same edit is validated and lands everywhere it must.
Where the file lives is what says "not yours to edit"; the format need not. **`/var/opt` is where a
package under `/opt` keeps its variable data** (`hier(7)`, read on the dev box 2026-12-01), and
`/var/opt/shepherd` already held Jenkins' home and the certificates. GitLab's Linux package splits
the same way, its settings in `/etc/gitlab/gitlab.rb` and its data under `/var/opt/gitlab`
([configuration](https://docs.gitlab.com/omnibus/settings/configuration/), read 2026-12-01).
**Files are enough**: about fifty records of a dozen fields, read far more often than written, so
transactions buy nothing, and the files stay readable with `cat` and `jq` on the emergency path,
when the JVM is what's broken (`D_single_operator`). **A torn file would break every user**: the
project list and `validate()`'s quota both load every descriptor. **Nothing survives an uninstall
because nothing kept would come back by itself**: `uninstall` takes every Jenkins job, image and
container, and `install` reads no descriptor, so a kept project lists but neither builds nor runs;
the registry need not survive (`D_admin_login`); and a box comes back the way a lost one does, each
project registered again (`D_no_backup`).

Why not keep the state in `/etc/shepherd`, as v2 did: the edit above, invited and then lost. Why not
`/etc/opt/shepherd` for the settings, where `hier(7)` puts a `/opt` package's configuration:
`/etc/shepherd` is where an operator looks, and GitLab keeps `/etc/gitlab` the same way. Why not
SQLite: a native JDBC driver, schema migrations, and `sqlite3` for every read by hand. Why not H2:
two JVMs use the store, the web admin and every `shepherd-cli` that `docker exec` starts, the build
step's `restart` among them, and an embedded H2 database "may only be open in one virtual machine
(and class loader) at any time"; its mixed mode lets a second process in by making the first its
server ([features](https://h2database.com/html/features.html), read 2026-12-01), and either way
`cat` and `jq` are lost. A database would earn its place with history (who changed what) or build
records. Why not keep the projects across an uninstall, as apt's `remove` keeps what `purge`
deletes, and GitLab's `gitlab-ctl uninstall` keeps what `cleanse` deletes: a kept descriptor needs
something to converge Jenkins and Docker back onto it, a missing job, network and image, and
nothing does that yet.

The cost. **Lost updates are possible, and accepted**: the web admin and a CLI `update` can both
read, change and write one descriptor at once, and two creates, even both in the web admin, can
both pass the quota; the rename prevents a torn file, not that. They are rare, and the next save
repairs them. **An uninstall loses every project**: each is registered again, its env vars and
licence keys entered again. **An edit in place is unsupported but not prevented**: root can still
write the file, and the next build's `restart` runs it unvalidated, as `D_quota` already accepts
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
keys, which their owners enter again. **A project's database goes with it too**, once the admin
runs Postgres.
