# The admin drives the builds, and Jenkins goes

Raised by the owner on 2026-12-03, half-joking, as build-failure mail moved out of Jenkins'
`Mailer` into the admin (`build-failure-notifications.md`): "we're using so little functionality
from Jenkins, at some time we can just implement the builder ourselves in shepherd-web". **The
owner's yardstick, the same day: "if the amount of glue code is more than if we just wrote it
ourselves, then it's not a glue, it's a complexity."** Not decided. The inventory below is the case
for it.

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
  most of `JenkinsBasedShepherdClient` (273), and `JenkinsServlet` (89, the admin's only Javalin).
  Their tests: `SimpleJenkinsClientTest` (171), `RealJenkinsTest` (359, which needs the network)
  and `JenkinsServletTest` (102).
- **On the box**: `casc.yaml`; `plugins.txt`; the `shepherd-jenkins` image on upstream's
  `lts-jdk21` with unpinned plugins (`R_jenkins_image`); `jenkins_home`; Jenkins' password and
  the deploy token; `config.json`'s `jenkins` key; `deploy-<id>` in the naming contract; the
  doctor's Jenkins check; and `safe-box-upgrade.md` emptying `jenkins_home/plugins` so a plugin
  dropped from the list doesn't linger.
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

**Keep the container Jenkins runs in, and drop Jenkins from it.** A `shepherd-builder` image:
Debian with podman, crun, `uidmap`, `passt`, git and curl from the archive; `containers.conf`,
`storage.conf` and `shepherd-build`; run under the same AppArmor profile and the same four
relaxations, on the same podman store, `/var/opt/shepherd/podman`, with every `cache-<id>`. No JVM.

**The admin drives it through the Docker socket it already holds.** A sketch of one build:
`docker run --rm --name int_build -m <cap> --cpus <cap> … shepherd-builder shepherd-build <id>`
(or `docker exec` into a long-lived one, `Q_exec_or_run`). Its output goes to the build's log file,
its exit code is the result, and the slug is taken out before the container goes (`Q_slug`).

What falls away:

- `SimpleJenkinsClient`, `JenkinsServlet` and Javalin; the deploy token and Jenkins' password;
  `casc.yaml`, `plugins.txt` and `jenkins_home`; the `deploy-<id>` credential; `config.json`'s
  `jenkins`.
- **The build cap is the build's own**: `docker run -m` at each build, with no `docker update` of a
  shared container, no share for Jenkins (`D_quota`) and no `oom-score-adj` to spare Jenkins
  (`D_rootless_build`).
- **The build reaches nothing of the admin**: it needs no `admin.int`, only the internet, for Maven
  and npm.
- **A build that escapes podman finds the caches and this build's key**, and nothing else, as long
  as the key is handed over per build (`Q_key_handover`).
- **Mail learns the result as the build ends**, so the watcher in `build-failure-notifications.md`
  isn't needed. That idea's commonest failure, a private project whose key isn't on the forge yet,
  becomes the admin's own failed `ls-remote` or clone.
- **One JVM fewer to keep patched**: the builder image upgrades by `docker compose build --pull` of
  Debian packages (`R_jenkins_image`'s weekly rebuild, without the plugins).

What the admin writes, in `shepherd-java-api` behind `BuilderClient`, beside the fake in
`FakeShepherdClient`:

- **The poll**: every five minutes, `git ls-remote <url> refs/heads/<branch>` for each project,
  compared with the SHA of its last *finished* build rather than the last one seen. A build cut off
  by a restart then runs again at the next tick (`Q_poll_where`).
- **The queue**: one worker thread over a set of project ids. The *Build* button and a moved branch
  both add to it; quiet-down stops the worker from taking the next one.
- **Build records**: `/var/opt/shepherd/admin/builds/<id>/<n>.json` (number, SHA, start, duration,
  result) beside `<n>.log` (`D_admin_state`), pruned as Jenkins' 3 days prune today (`Q_history`).
- **The backstop**: the admin waits for the build with a timeout, then runs
  `docker rm -f int_build`.
- **The deploy**: what `JenkinsServlet` hands to `TraefikDockerRuntimeContainerSystem` today,
  called in-process.
- **At start**: remove a build container left from before (`Q_orphans`).

Size: not measured. The guess is a few hundred lines, fewer than `SimpleJenkinsClient` alone.

## What stands against it

- **The "Off-the-shelf, glued" promise** (`AGENTS.md`): this would be the first engine we write
  rather than glue. The owner's yardstick answers it in spirit, but the promise's wording still has
  to say so (`Q_promise`).
- **`D_docker_traefik` rejects "a Dokku-less v2 without Jenkins, a cron line polling under
  `flock`"**, as "the same hand-made build lock, heartbeat and log filter, with nothing under
  them". That was Bash under cron. Here, the lock is one worker thread in a JVM that already runs,
  and there is nothing to filter, since only builds that ran are recorded. What the heartbeat
  guarded is **[unread: shepherd2-dokku's `design/decisions.md`, its question on dropping
  Jenkins]**; read it before the entry is rewritten.
- **`D_deploy_endpoint` records the owner rejecting "the admin building, Jenkins only polling"** on
  2026-12-02, to keep the picture of Jenkins as the one that clones and builds. With Jenkins gone,
  that picture goes with it. Here the admin still doesn't build in its own container; it starts the
  build's container.
- **The admin starts every build, so restarting it ends the build**, and every `install-box`
  restarts it. Today the same restart already fails the build at its deploy, so little is lost, and
  the poll builds it again.
- **Jenkins' git plugin has years of edge cases behind it**: credentials, a flaky forge, a hung
  connection. Our poll needs a timeout on every call and must not let one slow forge stall the rest
  (`Q_poll_where`).
- **The real test stays heavy**: `RealJenkinsTest` becomes a test of the real builder, still
  podman inside Docker on the dev box, and still on the network.

## Open questions

- `Q_promise` — How the promise reads afterwards. Perhaps: every part of the box is an
  off-the-shelf tool, or code of ours smaller than the glue the tool would need?
- `Q_exec_or_run` — A fresh `docker run --rm --name int_build` per build, or `docker exec` into a
  long-lived `int_builder`? Leaning towards run: the cap is `docker run -m`, podman's tmpfs run
  state starts empty each build, the name is a build lock Docker enforces, and nothing lingers
  between builds. Exec saves a container start, about a second **[unverified]**.
- `Q_slug` — How the slug leaves: `docker cp` of the file `shepherd-build` writes, or on stdout
  with the log on stderr, which the `docker` CLI keeps apart without a tty.
- `Q_key_handover` — How a private project's key reaches the clone: a file the admin writes and
  mounts by its host path (the admin's state is a bind mount from the host), stdin, or an env var.
  Never a file in the builder image or the podman store.
- `Q_poll_where` — Where `ls-remote` runs. The admin's image has `ssh-keygen` but no git, so: git
  from the archive in it, JGit as a dependency, or a short `docker run` of the builder per tick. Also
  how the polls spread over the five minutes, as Jenkins' `H` does, and how each one times out.
- `Q_checkout` — A fresh `git clone --depth 1 --branch` per build, or a workspace kept per
  project, which would add another per-project name to the naming contract. The build cache lives
  in `cache-<id>`, so a fresh clone costs only the transfer.
- `Q_orphans` — Does a build outlive the admin that started it? A `docker run` without `-d` keeps
  running when its client dies **[unverified]**, and so does a `docker exec`'d process
  **[unverified]**. Either way, the admin's start removes `int_build` before the worker starts.
- `Q_history` — How long build records stay: Jenkins' 3 days, or the last N per project.
- `Q_mail_order` — Decide this before the mail's Jenkins watcher is written. The Gmail sender is
  needed either way; the watcher would be thrown away.

## Where this graduates to

If built: `D_docker_traefik` (Jenkins leaves the inventory; why our own poll and queue now; the
yardstick), `D_poll_scm` (the poll moves into the admin), `D_rootless_build` (`int_jenkins` becomes
the builder container, with the same relaxations), `D_deploy_endpoint` (removed, or reshaped to
the in-process deploy and the slug's road), `D_quota` and `D_build_timeout` (the cap and the
backstop on the build container). Also `AGENTS.md`'s promise, invariants, naming contract and module
map; `architecture.md`; the headers of `install`, `uninstall`, `shepherd-doctor` and
`shepherd-clearcache`; `docs/operate/` and `docs/user/rehearse-locally.md`. `R_jenkins_image` stays
as research. `build-failure-notifications.md`, `safe-box-upgrade.md` and `features-to-preserve.md`
lose their Jenkins parts. If rejected: one why-not line in `D_docker_traefik`, with the reason.
