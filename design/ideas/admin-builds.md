# The admin drives the builds, and Jenkins goes

Raised by the owner on 2026-12-03, half-joking, as build-failure mail moved out of Jenkins'
`Mailer` into the admin (`build-failure-notifications.md`): "we're using so little functionality
from Jenkins, at some time we can just implement the builder ourselves in shepherd-web". **The
owner's yardstick, the same day: "if the amount of glue code is more than if we just wrote it
ourselves, then it's not a glue, it's a complexity."** Not decided.

**The plan (the owner, 2026-12-03): prototype `Q_worth_it` and let the code answer it.** On a
branch, the simplest shape that builds: the admin in its container as it is, each build a fresh
run, security out of scope. If the prototype cuts complexity, it is the path, and `Q_admin_on_host`
is brainstormed next, then `Q_exec_or_run`. If Jenkins turns out the simpler design, the branch is
deleted, `Q_admin_on_host` no longer matters, and this idea is rejected with its why-not line. The
prototype runs on the testbed only.

## What Jenkins does for us today

- **The poll**: each job's git trigger, `H/5`, with a private project's key taken from Jenkins'
  credential store, under the SSH host keys `casc.yaml` pins (`D_poll_scm`, `D_private_repos`).
- **One build at a time**: `numExecutors: 1`, with a queue that runs a project queued twice only
  once.
- **The checkout**, into the job's workspace, which `shepherd-build` streams into the build
  container.
- **Build history**: number, result, start time, duration and the console log, timestamped by
  `timestamper` and kept 3 days (`daysToKeep` in `getJobXml`). The admin reads it through
  `BuilderClient`: `getLastBuilds`, `getBuildLog`, `getLastCompletedBuilds`,
  `getCurrentlyBeingBuilt`, `getQueue`. The web admin offers a log as a download, with no live view.
- **Quiet-down** before an upgrade (`initiateShutdown`, `isShuttingDown`; `safe-box-upgrade.md`).
- **A 60-minute backstop** around the step. The real deadline is already `timeout` inside the build
  container (`D_build_timeout`).
- **The container rootless podman runs in**, under the AppArmor profile and the four relaxations
  (`D_rootless_build`). This is the security boundary, and Jenkins isn't what draws it.
- Already on its way out: the `Mailer` publisher.

The features this must keep are `features-to-preserve.md`'s `F_poll_rebuild`, `F_build_serial`,
`F_build_history` (`shepherd-cli builds` and `buildlog` included), `F_build_mem_limit`,
`F_build_cpu_limit` and `F_build_timeout`.

## What it costs

- **Our code**: `SimpleJenkinsClient` (569 lines: job XML, crumbs, credentials, the REST calls),
  about 60 lines of `JenkinsBasedShepherdClient` (its `builder` and `pushDeployKey`), and
  `JenkinsServlet` (89, the admin's only Javalin). Their tests: `SimpleJenkinsClientTest` (171),
  `RealJenkinsTest` (359, which needs the network), `JenkinsServletTest` (102) and
  `JenkinsContainer` (28).
- **On the box**: `casc.yaml`; `plugins.txt`; the `shepherd-jenkins` image on upstream's
  `lts-jdk21` with unpinned plugins (`R_jenkins_image`); `jenkins_home`; Jenkins' password and
  the deploy token; `config.json`'s `jenkins` key; `deploy-<id>` in the naming contract; the
  doctor's Jenkins check; and `safe-box-upgrade.md` emptying `jenkins_home/plugins` so a plugin
  dropped from the list doesn't linger. The `jenkins` service is 45 lines of
  `docker-compose.yaml`; `install`, `uninstall` and `shepherd-doctor` name Jenkins, its password or
  the token on 39, 10 and 14 lines.
- **Most of `D_deploy_endpoint` exists because the builder and the admin are two processes that
  can't see each other's state**: the token, Javalin beside Vaadin, the slug over HTTP, a build
  that needs the admin up at both ends, and a build that can reach `admin.int`.
- **The mail design asks Jenkins once a minute** what its builds did, which means polling the
  poller.
- **Memory**: Jenkins is the heaviest component on the box (`D_poll_scm`), and it sits inside the
  build cap, so a build gets the cap less about 500 MB (`D_quota`).
- **What a build that escapes podman finds**: uid 1000 in `int_jenkins`, which can read Jenkins'
  credential store, holding every private project's key, and the deploy token, which deploys any
  project with its runtime secrets (`D_deploy_endpoint`).

## The proposal

**Builds stay on rootless podman, one at a time, and the admin starts each one.** Where podman
runs is open (`Q_admin_on_host`, then `Q_exec_or_run`). The sketch below is the containerised
shape: **a fresh `shepherd-builder` container per build**, Debian with podman, crun, `uidmap`,
`passt` and git from the archive, `containers.conf` and `storage.conf`, under the same AppArmor
profile and the same four relaxations, on the same podman store, `/var/opt/shepherd/podman`, with
every `cache-<id>`. No JVM. The admin starts it through the Docker socket it already holds:

```
docker run -i --name int_build -m <cap> --cpus <cap> <the relaxations> -v /var/opt/shepherd/podman:… shepherd-builder \
  podman run -i --rm -v cache-<id>:/tmp/cache … <herokuish> bash -c '…'
```

What falls away:

- `SimpleJenkinsClient`, `JenkinsServlet` and Javalin; the deploy token and Jenkins' password;
  `casc.yaml`, `plugins.txt` and `jenkins_home`; the `deploy-<id>` credential; `config.json`'s
  `jenkins`; the build-failure mail's watcher, which isn't written yet.
- **`shepherd-build` as a script**: its admin calls, curl and token go, and the rest becomes Kotlin.
- **The build cap is the build's own**: `docker run -m` at each build, with no `docker update` of a
  shared container, no share for Jenkins (`D_quota`) and no `oom-score-adj` to spare Jenkins
  (`D_rootless_build`). An out-of-memory kill is the build container's `OOMKilled`, so the
  `oom_kills` diffing goes, and so does the tmpfs for podman's run state, since each build starts
  on a fresh container.
- **The build reaches nothing of the admin**: it needs no `admin.int`, only the internet, for Maven
  and npm.
- **A build that escapes podman finds the caches and this build's key**, and nothing else, as long
  as the key is handed over per build (`Q_key_handover`).
- **One JVM fewer to keep patched**: the builder image upgrades by `docker compose build --pull` of
  Debian packages (`R_jenkins_image`'s weekly rebuild, without the plugins).

What the admin writes, in `shepherd-java-api` behind `BuilderClient`, beside the fake in
`FakeShepherdClient`:

- **The poll**: every five minutes, `git ls-remote <url> refs/heads/<branch>` for each project,
  compared with the SHA of its last finished build (`Q_poll_where`).
- **The queue**: one worker thread over a set of project ids. The *Build* button and a moved branch
  both add to it; quiet-down stops the worker from taking the next one.
- **The build, a Kotlin function**: `shepherd-build` inlined (the owner, 2026-12-03). It picks the
  buildpack, writes the env dir and runs the command above. The checkout and the env dir go in as
  tar on stdin; stdout, the slug, goes to a file; stderr is the build's log. It returns the slug
  file's path, and the deploy takes it from there.
- **Build records**: `/var/opt/shepherd/admin/builds/<id>/<n>.json` (number, SHA, start, duration,
  result) beside `<n>.log` (`D_admin_state`).
- **The backstop**: the admin waits for the build with a timeout, then runs
  `docker rm -f int_build`.
- **The deploy**: what `JenkinsServlet` hands to `TraefikDockerRuntimeContainerSystem` today,
  called in-process with the slug's path.
- **The mail**, at the end of each build: "failed" when it failed, "fixed" when it passed after a
  failed one. The previous record is all it compares with, so mail keeps no state of its own.
- **At start**: `docker rm -f int_build`, before the worker takes anything.

## Decided (the owner, 2026-12-03)

- **The "Off-the-shelf, glued" promise is gone**: it shaped internals, so it never was a promise.
  Its proposed replacement, "simplest solution that does the job", was turned down, since both
  sides of any choice claim it. "**Cheap to keep running**" is what this idea is measured against:
  Jenkins' weekly upgrades, its JVM and its glue against the code that replaces them.
- **A fresh build container per build**, never `docker exec` into a long-lived one.
- **`shepherd-build` becomes a Kotlin function** that returns where the slug file is.
- **A build cut off by the admin's restart is killed outright.** A project's SHA is recorded only
  once its build is over, passed or failed, so a cut-off build left no record and the next poll
  builds it again. The SHA recorded is the one the build checked out, not the one the poll saw,
  since the branch can move between the two. A build container outlives the admin that started it
  **[unverified]**, hence the `docker rm -f int_build` at start.
- **History: each project's last 3 builds, kept until the project goes**, with the numbers counting
  on past the pruned ones, so a number never names two builds.
- **Build-failure mail waits for this decision**: the Gmail sender is written and stands either way;
  the Jenkins watcher is not written, and won't be if this goes ahead.

## What stands against it

- **`D_docker_traefik` rejects "a Dokku-less v2 without Jenkins, a cron line polling under
  `flock`"**, as "the same hand-made build lock, heartbeat and log filter, with nothing under
  them". That was Bash under cron. Here, the lock is one worker thread in a JVM that already runs,
  and there is nothing to filter, since only builds that ran are recorded. What the heartbeat
  guarded is **[unread: shepherd2-dokku's `design/decisions.md`, its question on dropping
  Jenkins]**; read it before the entry is rewritten.
- **`D_deploy_endpoint` records the owner rejecting "the admin building, Jenkins only polling"** on
  2026-12-02, to keep the picture of Jenkins as the one that clones and builds. With Jenkins gone,
  that picture goes with it.
- **The admin starts every build, so restarting it ends the build**, and every `install-box`
  restarts it. Today the same restart already fails the build at its deploy, so little is lost, and
  the poll builds it again.
- **Jenkins' git plugin has years of edge cases behind it**: credentials, a flaky forge, a hung
  connection. Our poll needs a timeout on every call and must not let one slow forge stall the rest
  (`Q_poll_where`).
- **The real test stays heavy**: `RealJenkinsTest` becomes a test of the real builder, still
  podman inside Docker on the dev box, and still on the network.
- **The testbed's scenarios proved the stack with Jenkins in it** (`testing.md`): the build step,
  podman's builds, the timeout and the shutdown are to be run again on the new one.

## Open questions

- `Q_worth_it` — Does the code shrink, or do we redevelop Jenkins? Measured, what goes: about 720
  lines of Kotlin, the Jenkins parts of `shepherd-build`, `casc.yaml`, `plugins.txt`, the compose
  service and the scripts' Jenkins lines, and 660 lines of tests. Guessed, what comes: 300 to 400
  lines of Kotlin (the poll about 50, the queue about 60, the records about 60, the build function
  about 120, `BuilderClient` about 40) and a few hundred of tests, the real-builder test among
  them. Moving parts: a JVM, its plugins, `jenkins_home`, a credential store, a token and a second
  web framework go; two threads and a folder of records come. **The agent leans yes, with the
  feature list closed**: the `F_` rows above and nothing more. A live log, an abort button,
  parallel builds, retries, webhooks or build parameters would be redeveloping Jenkins; any of them
  asked for is the moment to stop and weigh again.
  **Measured by the prototype** (branch `prototype/admin-builds`, 2026-12-03): +1107 −2073 lines
  against `main`. Main Kotlin +572 −905, tests +478 −701, `prod-box/jenkins/` −276, the box's
  scripts and compose file +57 −182, Javalin −9. The builder is `Builds.kt` and `BuildWorker.kt`,
  470 lines with their docs, about 330 without. `./gradlew build` passes; `BuildWorkerTest` runs 8
  real builds on local Docker in 6 s. On the testbed, `hello-maven` built cold in 66 s, herokuish
  pulled within it (97 s under Jenkins on podman, `testing.md` → *podman-build*), and answered on
  :443 with `marker=dotenv` and its runtime variable; the build-time secret stayed out of the log.
- `Q_admin_on_host` — Does the admin stay in a container, or move onto the host as a systemd unit?
  With Jenkins gone, the host's main objections fall: Jenkins isn't in Ubuntu's archive
  (`D_rootless_build`), it would sit on a host port, and the build step would need a road back
  (`D_java_admin`). **What the host buys**: Ubuntu's JRE and podman, patched by
  unattended-upgrades; podman capping each build itself, since `user@.service` delegates the memory
  and CPU controllers (`R_nested_podman`; podman applying `--memory` there **[unverified]**), so the
  relaxations, the AppArmor profile and every nested-podman workaround go, and `Q_exec_or_run` with
  them; a CLI that reads the host's files; no mounted `docker` binary. **What it costs**: a
  file-provider route in Traefik to the admin on `127.0.0.1` (it must not bind `0.0.0.0`, which
  every app container reaches: `R_bridge`); a unit, a JRE, a build user with its subuids and
  linger, all for `install` and `uninstall` to keep symmetric. **And the build loses its network
  isolation**: pasta opens a build's connections from the namespace podman runs in. On the host,
  that namespace reaches every app's container across their networks, Postgres included (a process
  on the host did: `R_bridge`; pasta's part **[unverified]**). Nested in `int_jenkins`, a build
  reached `admin.int` and no app (`R_nested_podman`), and nested in a fresh builder on a network of
  its own, it would reach only the internet. **The agent leans container**, for that isolation:
  the admin alone on the host, its builds still nested, gains only the JRE's patches, and a weekly
  `docker compose build --pull` gives it those once `safe-box-upgrade.md` is built.
- `Q_exec_or_run` — Where podman runs, if the admin stays in a container: in `int_shepherd` itself,
  or in the fresh `shepherd-builder` container sketched above. In `int_shepherd`, a build that
  escapes podman would land beside the Docker socket, every deploy key, every project's runtime env
  vars and the Gmail token, behind file permissions alone, in a container running with seccomp and
  AppArmor unconfined. The cap would go on the admin, so the web admin shares 4 GB with Maven. The
  four relaxations would move onto the container that faces the internet. And since the admin runs
  as root, rootless podman would need a second user there. The fresh container costs one command
  prefix. Deferred until `Q_admin_on_host` is answered.
- `Q_key_handover` — How a private project's key reaches the clone: a file the admin writes and
  mounts by its host path (the admin's state is a bind mount from the host), stdin, or an env var.
  Never a file in the builder image or the podman store.
- `Q_poll_where` — Where `ls-remote` runs. The admin's image has `ssh-keygen` but no git, so: git
  from the archive in it, JGit as a dependency, or a short `docker run` of the builder per tick. Also
  how the polls spread over the five minutes, as Jenkins' `H` does, and how each one times out.
- `Q_checkout` — A fresh `git clone --depth 1 --branch` per build, or a workspace kept per
  project, which would add another per-project name to the naming contract. The build cache lives
  in `cache-<id>`, so a fresh clone costs only the transfer.

## Follow-up: the web admin is the control plane, and the CLI its client

The owner, 2026-12-03, once the prototype built: "shepherd-web turned into a main controlling system
that is critical to keep it running, and shepherd-cli should now control shepherd-web." Until now
the web admin and the CLI were two equal clients of the same files and the same Docker, two JVMs
in `int_shepherd`. With the builds in the web admin, the box has a daemon that owns state the CLI
can't reach, and the prototype paid for that: **the build queue, the build under way and the
shutdown flag became files** (`BuildFolder`), only so that `shepherd-cli`'s JVM could see them.

**The proposal: the web admin offers a REST control API, and everything else is its client.** The
CLI becomes a convenience over the API, and `curl` drives the whole box as well; with a password,
from anywhere over https.

What it simplifies:

- **One writer of the admin's state.** Today two JVMs write the descriptors, the deploy keys and
  the builds, so every write has to be safe against the other process. One process, one owner.
- **The builds' shared files go back into memory**: the queue, the build under way and the
  shutdown flag are the worker's own, and a shutdown ends with the process, as decided. Only the
  records and logs stay files, as history. `BuildFolder` shrinks to them.
- **No JVM per CLI call, no `docker exec`**: `prod-box/shepherd-cli`'s stdin and TTY handling, and
  its long *why*, goes with the wrapper; `-f -` becomes a request body; the admin image carries one
  distribution, not two, and `install-box` builds one.
- **The doctor asks the API** whether builds are shut down, rather than reading a file.
- **The box is scriptable without SSH**, the testbed's runs included.

What it costs:

- **An HTTP API on the admin**, which this prototype just took Javalin out of: a few endpoints
  over `ShepherdClient`, JSON with kotlinx.serialization, which `Project` already speaks
  (`Q_api_framework`).
- **A credential**, which can do whatever the admin's own sign-in can, and that is root over every
  app (`D_admin_login`, `D_single_operator`): `Q_api_auth`.
- **The CLI needs the web admin up.** Today it needs only `int_shepherd` running, not the web app
  healthy; a wedged admin now takes the CLI with it, and the way out is `docker restart
  int_shepherd` or the doctor.

Decided (the owner, 2026-12-03):

- **It is built on the prototype's branch, before the docs graduate**: it removes the shared files
  the prototype added and changes `D_java_admin` again, so the docs would otherwise be rewritten
  twice.
- **The CLI is Bash over `curl` and `jq`**, both already on the box, as the other box scripts are;
  **Ruby if the Bash grows hairy**. Not Kotlin, which keeps a JVM start per call.
- **`shepherd-java-api` merges into `shepherd-web`** (the owner, 2026-12-03, reversing the same
  day's "stays a module of its own"): with one consumer left, the split cost `explicitApi()` and
  an interface, `ShepherdClient`, whose fake re-implemented the checks. Built; `D_java_admin` has
  the why.

Decided (the owner, 2026-12-03, before it was built):

- `Q_api_reach` — **Box-local**: the API answers on `admin.int` alone, and Traefik's admin router
  leaves `/api` out (`Host(…) && !PathPrefix(/api)`), as it left `/jenkins` out. The host's
  `shepherd-cli` calls `int_shepherd`'s address there, as the doctor already did; the dev box goes on
  with `ssh BOX shepherd-cli …`. Remote over https stays one label away, and wasn't taken because it
  would put a root-equivalent token on the internet for the one person who has SSH anyway.
- `Q_api_auth` — **A token file**, `/etc/shepherd/api-token`: random, root's, written by `install`
  when missing, read by the admin at every request (so a new one needs no restart), sent as
  `Authorization: Bearer`. Not the web admin's users over Basic auth: Google users have no password,
  and password `USER`s would need `canEdit` in every route.
- `Q_api_framework` — **Javalin back** (the owner chose it over the agent's plain servlet), as
  `ApiServlet` beside Vaadin's, the way `JenkinsServlet` was: its Jetty and Jackson excluded, JSON
  by kotlinx.serialization.

## Where the work stands, 2026-12-03

**The prototype is `4584106` on the branch `prototype/admin-builds`**, unpushed; this file's
follow-up and the testbed run below sit on that branch too. `main` has everything up to `e8bea83`.

**The testbed run, at `4584106`, on the 8 GB VM reset to `fresh`**: `testbed/testbed install`, whose
doctor passed with no Jenkins on the box; `testbed/hello-maven` served by `git daemon` on the VM,
registered with `shepherd-cli create -f -` as `hello`, a runtime variable and a build-time secret
in its descriptor. To move into `testing.md` as a scenario when this graduates.

- **Build #1**, queued by the create: 66 s cold, herokuish pulled within it; the app answered on
  :443 with `marker=dotenv` and its runtime variable; `/app` was `herokuishuser`'s; the secret
  wasn't in the log; no `int_build` left, `cache-hello` kept. `shepherd-cli stats`, another JVM,
  showed the build under way.
- **Build #2, by the poll alone**, at the next five-minute tick after a commit: 38 s warm, Maven's
  own 2 s.
- **A restart mid-build**: `docker restart int_shepherd` 10 s into build #3. The new admin removed
  the old `int_build`, recorded #3 `ABORTED`, and its first poll, 3 s after the start, built the
  same commit again as #4, 34 s. #1 was pruned, #2 to #4 kept.
- **Shutdown**: `shepherd-cli shutdown` returned at once with no build running; the doctor named
  the shutdown, and a restart of the admin cleared it.
- **The weekly purge** removed `cache-hello`. **Deleting `hello`** left no builds, container,
  volume or `shepherd/` image.
- **Not run**: a private repo with its deploy key, a Vaadin app, the deadline and an out-of-memory
  build on the box, a reboot, `uninstall`, build-failure mail (the testbed gets no Gmail token).

**The control API is built**, on the same branch, uncommitted at the time of writing:

- **`ApiServlet`**, Javalin under `/api/*` in `shepherd-web`, its doc comment listing the routes:
  the CLI's verbs over `ShepherdClient`, plus `POST …/build`, which the CLI gained as `build -p ID`
  so a test needn't wait for the poll. Refusals are plain text: 400, 401, 404, and 409 for what the
  box's state forbids (a lost key, mail off).
- **`BuildWorker` is the box's `BuilderClient`**: the queue, the build under way and the shutdown
  are its memory, taken and set under one lock so that a shutdown never misses a build starting.
  `BuildFolder` keeps records and logs alone. `DockerShepherdClient` takes the worker;
  `LocalFS.createClient()` makes both, and the web admin starts the worker.
- **`prod-box/shepherd-cli` is Bash over curl and jq**, the same verbs and flags, 237 lines with its
  header (164 without). `-f FILE` reads the host's file now, `-f -` stdin. The token reaches curl
  through a pipe and a descriptor through curl's stdin, so neither shows in `ps`. `ShepherdCliTest`
  runs the script itself against `ApiServlet` in a Jetty of its own.
- **Gone**: the `shepherd-cli` Gradle module (597 lines with its test) and the image's second
  distribution. **Changed**: `install` writes the token; the doctor asks `/api/stats` whether builds
  are shut down; the compose rule leaves `/api` out; `uninstall`'s header names the token.
- **Size**: +1085 −830 against `90fa076`, of which new tests +385; `ApiServlet` 227 lines with its
  docs and route table. `./gradlew build` passes, 225 tests.

**The testbed run of the API, on the VM reset to `fresh`**: `testbed/testbed install`, the doctor
passing through the API.

- **`/api` stays on admin.int**: through Traefik, with the token, Traefik's own 404; on admin.int
  without it, 401; from a container on `hello.shepherd`, no connection at all.
- **`create -f /root/hello.json`**, a host file, in a script fed to `ssh … 'bash -s'`, which ran to its
  end: build #1, 62 s cold; the app answered with its runtime variable, the build-time secret out of
  the log. `show > file`, edited, `update -f file` restarted the app with the new variable, no build.
- **A restart mid-build**: a commit, `build -p hello`, `docker restart int_shepherd` 10 s in: #2
  `ABORTED`, and the new admin's first poll built the moved commit as #3, 34 s.
- **Shutdown** with a build running and another queued: it waited 39 s for the running one, said the
  queued one wasn't started, the doctor named the shutdown, and a restart cleared it and the queue.
- **`ssh … 'sudo shepherd-cli create -f -' < hello2.json`** from the dev box registered a second
  project. Refusals: `deploy-key` of a public project 400, `test-mail` 409 (no Gmail token), an
  unknown project 404, `delete` without `-y` exit 2.
- **Deleting a project mid-build**, 8 s and 20 s in, killed `int_build` and left no records,
  container, network, volume or image. The first try found a race: the request and the worker both
  deleted the build folder, the walk failed, the delete answered 500 and stranded the network and
  the cache volume. Fixed: `BuildFolder.deleteAll` is synchronized, and runs last in `deleteProject`.
- **Known gap, older than the API**: a project deleted during its clone isn't stopped, since no
  `int_build` exists yet to kill; the build then runs on, recreates `cache-<id>` and commits
  `shepherd/<id>` before its deploy fails. A rare window; not fixed.

**The module merge is built**, on the same branch: `shepherd-java-api` is `shepherd-web`'s `backend`
package, `com.github.mvysny.shepherd.web.backend`. `ShepherdClient`, `BuilderClient`,
`ClientFeatures`, `FakeShepherdClient` and `LocalFS.createClient()` are gone; `Projects`, the old
`DockerShepherdClient` without its interface, keeps a project's parts in step, and the UI and the API
read each part directly. Dev mode and the tests run the real `Projects` over a temp folder and
`InMemoryRuntimeContainerSystem`, which moved into main; the fake's tests that checked real logic
(the quota, the maxima, the deploy keys) moved to `ProjectsTest`. The form's hidden services picker
went with `ClientFeatures`. `D_java_admin`'s module bullets, `architecture.md`'s wiring, `testing.md`'s
first level and `AGENTS.md`'s module map entry for the admin are updated; the Jenkins parts of each
wait for this file's graduation. `./gradlew build` passes, 205 tests.

**Next**: commit, then `Q_admin_on_host`, and only then the docs (`D_java_admin`: the CLI as the
API's client; `docs/operate/shepherd-cli.md`, which still says the CLI sees the container's files;
`AGENTS.md`'s module map and invariants).

## Where this graduates to

If built: `D_docker_traefik` (Jenkins leaves the inventory; why our own poll and queue now; the
yardstick), `D_poll_scm` (the poll moves into the admin), `D_rootless_build` (`int_jenkins` becomes
the builder container, with the same relaxations), `D_deploy_endpoint` (removed, or reshaped to
the in-process deploy), `D_quota` and `D_build_timeout` (the cap and the backstop on the build
container), and `D_java_admin`: the CLI as the API's client, and the admin on the host if it moves. Also `AGENTS.md`'s invariants,
naming contract and module map; `architecture.md`; the headers of `install`, `uninstall`,
`shepherd-doctor` and `shepherd-clearcache`; `docs/operate/` and `docs/user/rehearse-locally.md`.
`R_jenkins_image` stays as research.
`build-failure-notifications.md` takes the mail-at-build's-end design;
`safe-box-upgrade.md` and `features-to-preserve.md` lose their Jenkins parts. If rejected: one
why-not line in `D_docker_traefik`, with the reason.
