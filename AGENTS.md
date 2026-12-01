# Shepherd (Traefik) — AGENTS.md

> **Being rebuilt from the ground up, since 2026-12-01.** This repo is where the next Shepherd is built
> and documented, under one roof: v2's Bash installer, the admin (shepherd-java-client, copied in), and
> a testbed. The next Shepherd builds apps with a buildpack rather than from their `Dockerfile`, and is
> installed fresh on v-herd.app; nothing needs to stay compatible with the v2 box at 5678912.xyz,
> which keeps running the old layout and is never `git pull`ed again. Until the docs move into
> `design/`, the sections below describe v2 as it runs today, in the new layout.

## What this is

Shepherd-Traefik is a homebrew Heroku replacement: it builds git repos and deploys them as Docker
containers behind a Traefik reverse proxy on a single Linux box. The repo holds three things:
`installer/`, Bash scripts plus a `docker-compose.yaml`, deployed to `/opt/shepherd-traefik/installer`
on the target machine; the admin, three Gradle modules (`shepherd-java-api`, `shepherd-cli`,
`shepherd-web`) that build a Vaadin web admin and a CLI; and `testbed/`, which installs the box into a
VM on the dev box.

**Project category: a self-hosted mini-PaaS (Platform-as-a-Service).** The same family as Dokku, CapRover, Coolify,
Dokploy and Piku: a "Heroku-like" single-host platform that turns git repos into running containers behind an
auto-TLS reverse proxy. Two well-known sub-categories it combines: a *poll-SCM CI/CD pipeline* (Jenkins rebuilds
on a schedule — not git-push-to-deploy like Dokku) and *Docker-label-driven ingress with automatic Let's Encrypt
certificates* (Traefik, the same pattern Caddy/Traefik "docker auto-proxy" setups use).

**Main responsibilities** (what this repo does itself vs. delegates):

- **Builds the app in Docker.** `installer/shepherd-build` runs `docker build` on the project's `Dockerfile` into
  image `shepherd/PROJECTID`, with a per-project buildx cache and memory/CPU limits on the *build*. Jenkins
  schedules it.
- **Runs the app in Docker.** `shepherd-build` execs `shepherd-cli restart` inside `int_shepherd`, and the admin
  does the actual `docker run` as `shepherd_PROJECTID` on network `PROJECTID.shepherd` (with runtime memory/CPU
  quotas from `/etc/shepherd/java/config.json`).
- **Serves each app at `https://PROJECTID.<domain>`.** Traefik terminates TLS with a wildcard Let's Encrypt cert
  (DNS challenge), routes by host to the app container via Docker labels, and also fronts `admin.<domain>` and
  `jenkins-admin.<domain>`.
- **Keeps apps up.** Docker's restart policy restarts containers on crash and after host reboot; Traefik, Jenkins
  and the Web Admin are `restart: always` in `docker-compose.yaml`.
- **Runtime resource control, not observation.** Build and runtime CPU/memory *limits* are enforced (see above), but
  no script *observes* runtime stats (CPU/mem usage, logs). Observation happens in the Web Admin / `shepherd-cli`,
  which read them straight from Docker, or by plain `docker stats` / `docker logs`.
- **Host housekeeping.** `install` provisions the box, `shepherd-clearcache` prunes images and build caches weekly,
  `shepherd-traefik-connect-networks` repairs Traefik's per-app network attachments, `uninstall` tears it down.
- **Self-service administration.** The Web Admin lets a user register and manage their own projects, signing in
  with Google; `shepherd-cli` does the same from a shell on the box.

The predecessor [Vaadin Shepherd](https://github.com/mvysny/shepherd) used Kubernetes; this rewrite drops k8s for
plain Docker + Traefik (`D_kubernetes` → `D_docker_traefik`). Its admin, the frozen
[shepherd-java-client](https://github.com/mvysny/shepherd-java-client) repo, still serves v1 on v-herd.eu until
that box retires; the copy here dropped the Kubernetes backend and is no longer published to Maven Central.

## Documentation targets

This repo's *durable* prose lives in six places, each with a distinct audience and *what it is allowed
to own* — plus `ideas/`, which is deliberately not durable (see *Ideas & their graduation* below).
Match the target before writing a line — the failure mode is a fact explained twice, which then drifts.

| Target | Audience | Scope & length | Owns |
|---|---|---|---|
| **README.md** | the operator at the front door | thin: positioning, requirements, install, troubleshooting, how to onboard a project | *how to run this box* — and routing the reader onward |
| **AGENTS.md** (this file; `CLAUDE.md` is a symlink to it) | a contributor / coding agent | invariant-focused; pointers, not reference | what you must not break *from a distance*: the naming contract, the network-sharing gotcha, the per-project-cache rule — plus the **script index** below |
| **Script comment headers** (`installer/install`, `installer/shepherd-build`, …) | someone reading or invoking that one script | dense, per-script, standalone | the precise technical truth of that script: arguments, env knobs, prerequisites, and a `WHY THIS IS NEEDED` block where the *what* isn't self-evident (`shepherd-traefik-connect-networks` is the model) |
| **`install`'s printed follow-up steps** | the operator, mid-install | a numbered list, emitted at the end of a run | the manual steps `install` deliberately does *not* automate (docker GID in compose, Jenkins first-run, DNS) |
| **DECISIONS.md** | someone asking "why is it like this?" | one coherent, mutable entry per live decision *already made* (`D_` slugs) | the *why-we-chose*, including the roads not taken |
| **COMPARISON.md** | someone deciding whether to retire this repo | requirements as `R_` boxes + a survey of replacement products | *what else exists*, and which product this could be retired into |

Rules that make six targets survivable:

- **Single source of truth per fact.** Each fact has one home and the others link to it. When tempted
  to explain something twice, link instead — the failure mode to watch for is compressing a `D_` entry
  into a bullet here, which reads like a summary and is really a third copy.
- **But don't over-link into unreadability.** A one-line load-bearing restatement is fine when it saves
  a jump ("per-project caches are mandatory; see `D_no_shared_cache` for why"). Repeat the *fact*, defer
  the *explanation*.
- **A script's comment header must stand alone.** It is read by whoever is about to run the thing, who
  will not go looking for a rationale first. It may defer *motivation* ("see `D_no_shared_cache`"), never
  *usage*.
- **COMPARISON.md answers "should we replace this", DECISIONS.md answers "why is it like this".** Don't
  argue a Shepherd design decision in COMPARISON.md — link to the `D_`; and don't migrate the `R_` boxes
  or the product survey into DECISIONS.md.
- **DECISIONS.md records only decisions already taken.** Shipped, or accepted-and-not-yet-implemented (that
  is what its `Status:` line is for). A speculative feature, an idea, an open question or a TODO is *not* a
  decision and gets no `D_` — the roads-not-taken inside an existing entry are the only "what we didn't do"
  content the file carries. Known-missing features stay a TODO in `README.md` (Postgres service) or an `R_`
  gap in `COMPARISON.md`.
- **Enumerated items get slugs, not numbers** — `R_build_cache`, `D_no_shared_cache`, underscores
  throughout, backticked in prose. Stable once published; rename only with a sweep of every reference.
- There is deliberately **no CHANGELOG** (git *is* the changelog) and no glossary — the naming contract in
  *Conventions when editing* is the whole vocabulary.

## Ideas & their graduation

`ideas/` holds designs not yet acted on, one per file, kebab-named after what the idea *is*
(`ideas/herokuish-builds.md`). `ls ideas/` is the index — never add one. An idea file is a
scratchpad: brainstorm freely, and none of the doc rules above apply to it, because it is going to be
deleted. That also means **nothing durable may live only there**, and nothing durable should *point*
there — an idea file links out to `R_`/`D_` slugs, never the other way round, so graduation is never a
dangling-reference sweep. (Deep research an idea accumulates goes in a same-stem sidecar folder,
`ideas/herokuish-builds/`, split only when the one file becomes unreadable.)

**An idea graduates the moment it is acted on, and graduation is not done until the file is gone.**
Before deleting, backport what lasts to the durable place for that kind of fact — the six targets above,
which for ideas in this repo means in practice:

| Nugget | Goes to |
|---|---|
| the decision itself, once taken, with the roads not taken | a `D_` entry in `DECISIONS.md` (and its `Status:` line) |
| a requirement it moves, or a scored product comparison | the `R_` boxes / feature matrix in `COMPARISON.md` |
| how to invoke or configure the thing that got built | the comment header of the script that implements it |
| a manual step `install` won't automate | `install`'s trailing `echo` block |
| operator-facing how-to, or a known-missing feature | `README.md` (prose, or its TODO list) |
| an invariant a future editor could break from a distance | the sections above in this file |

A rejected idea leaves at most a one-line why-not, in the place a future reader would look, and only if
the trap is invisible in the scripts themselves. Otherwise it just gets deleted.

## Architecture

Three long-lived admin containers, defined in `installer/docker-compose.yaml`, all on a private `admin.int`
Docker network:

- **`int_traefik`** — reverse proxy. Terminates https (Let's Encrypt wildcard cert via DNS challenge, resolver
  `default_shepherd`) on :443, plain http on :80, dashboard on :8080. Discovers apps via the Docker socket.
- **`int_jenkins`** — CI. Rebuilds each project on a schedule and calls `shepherd-build PROJECTID`. Exposed at
  `jenkins-admin.<domain>` so plugins can be upgraded. Has the host `docker` binary + buildx plugin bind-mounted in
  (docker-in-docker) and is added to the host `docker` group via `group_add`.
- **`int_shepherd`** — the Web Admin (`mvysny/shepherd-java:latest`, built from this repo's `Dockerfile`), at
  `admin.<domain>`. Reads config from `/etc/shepherd/java/config.json`. `shepherd-build` execs `shepherd-cli
  restart` inside this container.

**Per-app model:** each hosted app is a Docker container `shepherd_PROJECTID` from image `shepherd/PROJECTID`, on
its own private network `PROJECTID.shepherd`, exposing port 8080. Apps must ship a `Dockerfile` at their repo root
buildable with `docker build -t x .` and runnable with `docker run -p8080:8080 x`. Published at `PROJECTID.<domain>`.

**The network-sharing gotcha:** Traefik can only *route* to a container if it *shares that container's network*.
A `docker compose up`/recreate reattaches Traefik only to `admin.int`, silently dropping every `*.shepherd`
attachment — routers then appear in the dashboard but requests 502. `shepherd-traefik-connect-networks` fixes this
(see below). Prefer `docker restart int_traefik` over a compose recreate to preserve attachments. This fragility is
the accepted price of per-app network isolation — don't "fix" it by consolidating networks; see
`D_network_per_project`, which also owns why `/etc/docker/daemon.json` carries enlarged address pools.

### The admin: three Gradle modules

Dependencies flow strictly downward:

- **`shepherd-java-api`** — the Kotlin library: the project model and the backend. Uses `kotlin { explicitApi() }`,
  so every new public API needs an explicit `public` modifier. No Vaadin dependency here.
- **`shepherd-cli`** — thin `kotlinx-cli` wrapper around `ShepherdClient`. Packaged as a zip/tar distribution via
  the `application` plugin.
- **`shepherd-web`** — Vaadin Flow web UI built with Karibu-DSL and Vaadin Boot (embedded Jetty, no Spring). Also
  `application`-plugin-packaged; the `Dockerfile` produces a single image serving the web UI on 8080 and exposing
  the CLI via `docker exec`.

The central abstraction is `ShepherdClient` (`shepherd-java-api/src/main/kotlin/ShepherdClient.kt`) — CRUD over
projects plus build/run log/metrics access. Two implementations:

- `FakeShepherdClient` — in-memory, for dev mode and unit tests. Stores projects in a temp dir.
- `JenkinsBasedShepherdClient` — production impl, wired in `LocalFS.createClient()`. Composes two collaborators:
  - `SimpleJenkinsClient` — talks to Jenkins REST API for create/update/build/log/queue. Job name == `ProjectId`;
    each job calls `<shepherdHome>/shepherd-build`.
  - `RuntimeContainerSystem` — runs the project containers; its one implementation is
    `TraefikDockerRuntimeContainerSystem`.

Project config lives on disk as JSON (kotlinx.serialization): `ProjectConfigFolder`
(`/etc/shepherd/java/projects/<id>.json`) is the source of truth for project definitions, and Docker is converged
onto it. `ConfigFolder.loadConfig()` reads the global `/etc/shepherd/java/config.json` into `Config`, which
rejects unknown keys.

`JenkinsBasedShepherdClient.updateProject` encodes the non-obvious "what kind of restart does this change need"
logic: full Jenkins rebuild only if `BuildSpec.buildArgs`/`dockerFile` changed
(`SimpleJenkinsClient.needsProjectRebuild`), else just restart the container with the new runtime settings, else
no-op. `gitRepo.url` is immutable after creation.

`ShepherdClient.validate(project)` (free function at the bottom of `JenkinsBasedShepherdClient.kt`) enforces the
memory/CPU quota, reserved-ID rules (`admin`, `*-admin`), and `ClientFeatures` (private repos, custom domains,
HTTPS-on-custom-domains, supported service types — the backend declares what it can do).

**shepherd-web specifics:**

- `Main.main` with arg `dummy` → dev mode with `FakeShepherdClient`; otherwise production wiring via
  `LocalFS().createClient()` in `Bootstrap.contextInitialized`.
- Global services go through `Services` object (`client`, `userRegistry`) — a singleton initialized once at boot.
  Tests call `Services.newFake()` from `AbstractAppTest`.
- Auth is DIY: `vaadin-simple-security` + local `UserRegistry` (JSON file at
  `<configFolder>/java/webadmin-users.json`). Optional Google SSO toggled by `Config.googleSSOClientId`.
- UI tests use Karibu Testing. `AbstractAppTest` discovers routes once in `@BeforeAll`, then each test sets up
  `MockVaadin` and logs in via `UserLoginService`. Extend that class when adding new UI tests.

## Script index

A map, not a reference: each entry is a pointer plus what the thing is for. **Every script's own comment
header is the authority** on its arguments, env knobs and prerequisites — read that before invoking or
editing one, and put new technical truth *there*, not here. All live in `installer/`, except the testbed.

| Script | What it is | Read before editing |
|---|---|---|
| `install` | one-time host setup, root, Ubuntu 24.04+; run from its own directory; also prints the manual follow-up steps | `D_network_per_project` (address pools), `D_no_shared_cache` |
| `shepherd-build PROJECTID` | Jenkins-only: builds `shepherd/PROJECTID`, then execs `shepherd-cli restart` in `int_shepherd` | `D_no_shared_cache` (the cache flags are load-bearing), `D_poll_scm` |
| `shepherd-traefik-connect-networks` | repairs Traefik's `*.shepherd` attachments; idempotent. The model for what a header should be | `D_network_per_project` |
| `shepherd-clearcache` | weekly cron: prunes images and wipes the per-project caches | `D_no_shared_cache` (keep the cadence weekly) |
| `uninstall` | tears the box down; kills **all** containers, keeps `/etc/shepherd` | — |
| `docker-compose.yaml` | the three `int_*` admin containers and their Traefik labels | `D_docker_traefik` |
| `testbed/testbed` | runs on the dev box: a throwaway Ubuntu 26.04 VM, reset from a snapshot, with `installer/` pushed in and installed | its header |

Two invariants that are easy to break from here: the `install`/`uninstall` pair must stay symmetric about
what it creates and removes (`/etc/shepherd` is the deliberate exception), and `install` is a *script whose
output is documentation* — a quoting slip in its trailing `echo` block silently costs the operator the
follow-up steps, so `bash -n installer/install` after touching it.

## Conventions when editing

- All scripts are Bash with `set -e -o pipefail` (or `set -euo pipefail`). Keep that.
- Per-project caches must stay separate, and the separation must be enforced by flags on the *build
  command* — not by convention inside a project's `Dockerfile`. A shared cache breaks parallel builds
  (shepherd issue #3, why `install` pins `concurrentJenkinsBuilders: 1`) **and** lets one project
  pollute another's Maven/Gradle artifacts. See `D_no_shared_cache` in DECISIONS.md for the full
  reasoning, the rejected alternatives, and the two places this is currently only half-implemented.
- Naming is load-bearing and mirrored in the admin: container `shepherd_PROJECTID` / `int_*` for admin,
  image `shepherd/PROJECTID`, network `PROJECTID.shepherd`, admin network `admin.int`. It is load-bearing
  because there is no scheduler or registry — the name *is* how a container is found again (`D_docker_traefik`).
- `mydomain.me` is the placeholder DNS domain throughout `docker-compose.yaml` and `install`; the operator
  replaces it (or adds `/etc/hosts` entries for a toy/debug setup).
- Traefik is pinned to `v3.6` (needs 3.6+ so its docker client can talk to newer docker daemons).
- Kotlin: versions live in the catalog `gradle/libs.versions.toml`, never in a module's build file; JDK 21.

## Commands

```bash
./gradlew build                     # the admin: build and all tests (JDK 21); the default task chain is `clean build`
./gradlew :shepherd-java-api:test --tests "com.github.mvysny.shepherd.api.ProjectTest"   # one test class
./gradlew build -Pvaadin.productionMode       # the web admin in production mode, as the Dockerfile builds it
./gradlew :shepherd-cli:installDist && shepherd-cli/build/install/shepherd-cli/bin/shepherd-cli list   # the CLI
docker build -t mvysny/shepherd-java:latest .  # the admin image docker-compose.yaml runs
bash -n installer/install                     # after touching the installer
testbed/testbed reset && testbed/testbed push && testbed/testbed install   # install the box into the testbed VM
virsh -c qemu:///system shutdown shepherd2-tb  # stop the VM afterwards; it holds 4 GB of the dev box
```

The web admin in dev mode: run `com.github.mvysny.shepherd.web.MainKt` with the program argument `dummy`, which
wires `FakeShepherdClient` and pre-creates the admin `mavi@vaadin.com` / password `admin`. Some tests start real
containers through Testcontainers (`JenkinsContainer`, `shepherd-java-api/src/test/kotlin/containers/`) and need a
working local Docker daemon.
