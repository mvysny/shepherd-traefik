# Shepherd — AGENTS.md

## What this is

Shepherd is a small hosting platform for demos: it polls git repos, builds each one with a buildpack
and runs it as a container at `https://<id>.v-herd.app`, mostly Vaadin apps by Vaadin employees.
It is plain Docker and Traefik on one Linux box, glued by a Bash installer and a Vaadin web admin
that polls and builds, where anyone with a vaadin.com Google account registers and runs their own
projects.

## Promises

- **Self-service for every Vaadiner.** Anyone with a vaadin.com Google account registers and runs their own projects from the browser, and sees only their own.
- **Polled, not pushed.** A repo is hosted without push access and without a webhook, so Shepherd can host demos from repos we don't own.
- **Per-project build cache.** One project's build can never read or resolve another project's artifacts.
- **Every app at `https://<id>.v-herd.app` from the moment it exists**, under one wildcard certificate, with no per-app certificate work.
- **Cheap to keep running.** The platform's own upkeep stays small next to the apps it hosts.

## Design docs

| File | Owns | Loaded |
|---|---|---|
| `README.md` | the pitch, and where each reader goes | — |
| `docs/` | the guide at mvysny.github.io/shepherd-traefik: `user/` for whoever hosts a project (the repo contract, recipes, the admin's settings, builds), `operate/` for the operator (install, certificates, `config.json`, upkeep, `shepherd-cli`) | — |
| `AGENTS.md` (this) | promises, invariants, the module map, conventions, commands | every turn |
| `design/architecture.md` | the box's inventory, the wiring, the flows; normative | lazy |
| `design/decisions.md` | why this and not that — `D_` entries, FAQ-shaped | lazy |
| `design/research.md` | what Docker, BuildKit, herokuish, Traefik, Let's Encrypt and the PaaS products surveyed actually do — `R_` entries, each claim with provenance | lazy |
| `design/testing.md` | how a change is tested before a real box: the levels, the testbed, each scenario that has run and what it proved | lazy |
| `design/ideas/` | not yet decided — one file per idea, `ls` is the index, deleted on graduation | transient |
| a script's comment header (`prod-box/*`, `testbed/testbed`) | that script's usage, env knobs, prerequisites, and why where the what isn't self-evident | at the script |
| doc comments | what one symbol does and why it is shaped so | at the symbol |

Every fact lives in exactly one of these; the others link to it.

## Invariants

- **The naming contract is load-bearing**: container `shepherd_<id>`, image `shepherd/<id>`, network `<id>.shepherd`, cache volume `cache-<id>`, data volume `data-<id>`, admin containers `int_*`: `int_traefik`, and the build's `int_build` on `build.int`. With no scheduler or registry, a rename strands every running project. See `D_docker_traefik`.
- **The platform names a project's build cache; the repo never does.** Isolation is a property of the build command. See `D_buildpack`.
- **No firewall on the box.** ufw stays off and nothing but Docker writes iptables or nftables rules; the hosting provider's firewall filters the box. See `D_hosting_firewall`.
- **Traefik runs on the host's network and joins no app network**, so a project's network is the admin's to create before each `docker run`. See `D_network_per_project`.
- **A build never sees the Docker socket**: the admin starts each in a hardened container of its own on `build.int`, mounting its `cache-<id>` alone, so a repo's code reaches neither the box nor another project. See `D_build_sandbox`.
- **One build at a time on the box**, the admin's one build thread: the memory quota counts the build cap once. See `D_quota`.
- **No container swaps**: every one runs in `shepherd.slice`, Docker's `cgroup-parent`, at `MemorySwapMax=0`, so an app that runs out is killed; a container's own `--memory-swap` lasts only until systemd's next reload. The box's swap is its own processes'. See `D_swap`.
- **The admin listens on the host's loopback alone, and Traefik's route to it leaves `/api` out**: the control API's token is root over every app. See `D_control_api`.
- **`config.json` takes only keys `Config` declares.** The admin rejects an unknown key and won't start, so a key the installer writes lands in `Config.kt` in the same change.
- **`install` and `uninstall` stay symmetric** about what they create and remove, and nothing but the packages, and the root's ext4 quota features, survives an uninstall. See `D_admin_state`, `D_disk_quota`.
- **Every project's `/data`, build cache and writable layer is capped**, by the root's ext4 project quota, which the admin sets while nothing writes to the folder; a cap in `config.json` is only ever raised. See `D_disk_quota`.
- **The box's `/opt/shepherd` is `install-box`'s**: every push replaces it whole with `prod-box/`, so a change lands in this repo, never on the box. See `D_admin_on_host`.
- **v-herd.app is production since 2026-12-04**, hosting colleagues' projects: inspect it read-only; an `install-box` run or a `shepherd-cli` change waits for the owner's go-ahead in the session.
- **The registrations and DNS records of v-herd's domains are owned outside this repo**: when a record has to change, hand the owner the request (name, type, value, TTL, why, by when). The exception is the `_acme-challenge` TXT records Traefik writes at runtime. What v-herd needs from the zone, and the DNS token's upkeep: `docs/operate/certificates.md`.
- **No secrets in this repo; it is public.** Not an API token, a DNS token, a licence key or a project's env var: name the file on the box that holds it.

## Module map

- `prod-box/` — the box's `/opt/shepherd` file for file, pushed there by `install-box`: Bash scripts and `docker-compose.yaml`, Traefik's; `README.md`, the box's pointer to the guide and this repo; `install`, `uninstall`, `runtime/Dockerfile` (`shepherd-runtime`, the image apps run on, and the herokuish pin), `shepherd-clearcache` (weekly cron), `shepherd-upgrade` (weekly cron after it: apt, Docker, the JRE, Traefik's tag, the runtime image), `shepherd-admin.service` (the admin's systemd unit), `shepherd-cli` (the admin's CLI on root's PATH, Bash over its control API), `shepherd-doctor` (the box's read-only health check on root's PATH, run last by `install-box`), `shepherd-quota` (caps a project's folder with the root's project quota, which the admin runs on the host through a privileged container).
- `shepherd-web` — the admin, the one Gradle module, run on the box's host as the systemd unit `shepherd-admin`: the web UI (Vaadin Flow, Karibu-DSL, Vaadin Boot, Google sign-in); `ApiServlet`, Javalin under `/api/`, which `shepherd-cli` calls; and `backend/`, which imports no Vaadin: the project model, `Projects`, `BuildWorker`, and `RuntimeContainerSystem`, the one seam with Docker.
- `install-box` — run on the dev box: pushes `prod-box/` to a box and runs it, then builds the admin, ships it there and restarts its unit.
- `gmail-consent` — run once on the dev box: the consent that yields the admin's send-only Gmail token, `~/.config/shepherd/gmail-token.json`.
- `testbed/` — throwaway Ubuntu 26.04 boxes in a libvirt VM on the dev box, installed by `install-box`; `hello-maven`, the smallest app on the repo contract.

## Conventions

- **Rebuilt from the ground up since 2026-12-01, in production since 2026-12-04**: a change keeps every hosted project running across `install-box`, its descriptor and its repo's files included. The docs describe the target and the code catches up.
- **It assumes its one deployment**: v-herd.app, `mavi@vaadin.com` the admin, Google sign-in held to `vaadin.com`. The installer writes them into `config.json`, never Kotlin literals; the testbed's `shepherd2.test`, under a self-signed certificate, is the one exception.
- **Bash with `set -euo pipefail`, shellcheck-clean**; a script's comment header stands alone: usage, env knobs, prerequisites, and a `WHY THIS IS NEEDED` block where the what isn't self-evident.
- **`docs/` is public once pushed**, built by GitHub Pages from `main` with no workflow: it describes the target but leaves out what isn't built yet, hard-codes v-herd.app, `@vaadin.com` and `mavi@vaadin.com`, has no screenshots until the admin's facelift, and hides any `{{` from Liquid (`docs/_config.yml`).
- **`install` is a script whose output is documentation**: its trailing block lists the manual steps; `bash -n` it after every edit.
- **`install` prompts for nothing, and each step runs only when its result is missing**, so a re-run is safe; it never rewrites `config.json`.
- **Kotlin on JDK 21**; versions in `gradle/libs.versions.toml` only.
- **UI tests with Karibu-Testing**, extending `AbstractAppTest`; no browser.
- **Test boxes live in the testbed VM and nowhere else**, and the agent drives them, one session at a time under `testbed/testbed lease`.
- **Cite an archived repo's entry by repo, file and question, never by slug**: the tripwire reads every slug here as this repo's own.
- **No CHANGELOG**: git is the changelog.

## Commands

```bash
./gradlew build                     # the admin: build and all tests (JDK 21); CI runs it on push (.github/workflows/gradle.yml)
./gradlew :shepherd-web:test --tests "com.github.mvysny.shepherd.web.backend.ProjectTest"   # one test class
./gradlew koverHtmlReport koverLog            # test coverage: build/reports/kover/html/index.html
./gradlew build -Pvaadin.productionMode       # the web admin in production mode, as install-box builds it
./install-box ssh root@v-herd.app            # install or update the box from this working tree, the admin included
design/verify_design_tripwires.sh             # the doc tripwires, after every doc change; CI runs it too
testbed/testbed lease && testbed/testbed reset && testbed/testbed install   # install the working tree into the testbed VM, held by this session alone
testbed/testbed release --shutdown            # give the VM back and stop it afterwards; it holds 8 GB of the dev box
```

The web admin in dev mode: run `com.github.mvysny.shepherd.web.MainKt` with the program argument `dummy`, which
wires the real backend over a temp folder and `InMemoryRuntimeContainerSystem`, no Docker and no builds
(`Services.newFake()`, which the UI tests share): one project built once and running, and the admin `mavi@vaadin.com`
/ password `admin`. Some tests start real containers, through Testcontainers and the `docker` CLI, and need a working
local Docker daemon.

## Skills this project follows

- **The doc layer** (this file's shape, the `design/` files and their tripwire) follows the `design-docs` skill.
- **`design/ideas/`** is a one-file-per-idea scratchpad, deleted on graduation and never indexed; the `ideas-folder` skill has the procedure.
- **Component-oriented UI**: self-sufficient Vaadin components that reach the backend directly, no MVP layers; the `cop` skill has the rules.
- **Karibu-Testing** for browserless UI tests; the `karibu-testing` skill has the API.
- **Gradle**: wrapper, sources and test output per the `gradle` skill; versions per the `maven-versions` skill.

## Maintenance of this file

Loaded every turn; cap 34 KB. Over it, in this order:
delete what has no home — status, history, class lists, what the code already says; trim
each line to its fact plus one clause and send the explanation home — why →
`design/decisions.md`, how across symbols → `design/architecture.md`, how in one symbol →
its doc comment, what upstream does → `design/research.md`; only then a module's own
`AGENTS.md`, peripheral modules first, never the core. Never paraphrase a lazy entry into a
line here. `design/verify_design_tripwires.sh` checks the cap and the cites.
