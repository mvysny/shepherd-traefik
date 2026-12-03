# Which features must v-herd-next keep?

**The checklist.** Every feature v2 has, or v1 had and a v-herd.eu project uses, with a verdict for
v-herd-next (`v-herd-next.md`). Nothing here is decided except where a row says so and names the
`D_`; argue with it, cut from it, add to it. Once it is agreed, the surviving set goes into
`README.md` (what the box does), the forks resolved on the way into `D_` entries, the 🔧 rows into
code, and this file is deleted.

**Where it came from.** The `F_` slugs were coined in shepherd2-dokploy's
`ideas/features-to-preserve.md` (2026-09), from this repo's scripts and shepherd-java-client's
README, and are kept so the rows compare line for line with that file. Its answers were Dokploy's
and are all dropped. Every "v2 today" cell below is read off this repo's code and `README.md` on
2026-12-01; ⁿᵉʷ marks a row that file did not have.

**Verdicts.** ✅ v2 already does it · 🔧 glue to write · 🧪 written and run on the testbed, not yet on a box · 🕳️ gap, no answer yet · ✂️ propose
dropping (or *decided*, with its `D_`).

**The shape of the answer, up front.** The run, publish and admin halves are v2's and mostly ✅;
the build half is rewritten by `D_buildpack` and `D_own_builder` and is mostly 🧪, run by the admin's own builder on the testbed; and reading the code turned up four
things v2 claims and does not do: runtime env vars (`F_runtime_env`), build caps
(`F_build_mem_limit`), build mail (`F_build_notify`), and a reboot-safe wait (`F_safe_reboot`).

---

## A. Build

| `F_` | Feature | v2 today | v-herd-next | |
|---|---|---|---|---|
| `F_poll_rebuild` | Rebuild on a schedule, not on push: we host repos we don't own | a Jenkins job per project, git trigger `H/5 * * * *` (`SimpleJenkinsClient.getJobXml`) | the admin's own poll, `git ls-remote` every five minutes (`D_poll_scm`, `D_own_builder`) | ✅ |
| `F_build_dockerfile` | Build from the `Dockerfile` at the repo root | `shepherd-build` → `docker build` | never read (`D_buildpack`) | ✂️ decided |
| `F_build_buildpack` ⁿᵉʷ | Build with a named buildpack from a `Procfile` and `system.properties` | — | the admin's builder: herokuish in a fresh, hardened container per build (`D_build_sandbox`), its `/app` moved onto `shepherd-runtime` and committed as `shepherd/<id>`; build settings in the repo's `.env`; the buildpack the repo's own or picked from its `pom.xml` or `build.gradle` (`D_buildpack`); run on the testbed (`testing.md` → *admin-on-host*) | 🧪 |
| `F_build_mem_limit` | Cap build memory | `-m` on `docker build`, **which BuildKit ignores** (`R_buildkit_flags`): never applied | `docker run -m` and `--memory-swap` on each build's own container, `config.json`'s `buildResources`, the same for every project, 4 GB by default (`D_quota`); an overrun named in the log, run on the testbed (`testing.md` → *build-edges*) | 🧪 |
| `F_build_cpu_limit` | Cap build CPU | `--cpu-quota` on `docker build`, ignored the same way | `--cpus` on each build's own container, held to the host's CPUs | 🧪 |
| `F_build_args` | Per-project build-time values: the Vaadin licence key must exist at build time | `build.buildArgs` → `--build-arg`, received by the repo's own `ARG`/`ENV` | `BuildSpec.buildEnv`, exported as `BUILD_ENV_<name>` and written a file each into herokuish's env dir; the key arrives as `VAADIN_OFFLINE_KEY`, with no `Dockerfile` plumbing | 🧪 |
| `F_custom_dockerfile` | A per-project `Dockerfile` path | `build.dockerFile` → `DOCKERFILE` | no `Dockerfile` at all, no escape hatch (`D_buildpack`) | ✂️ decided |
| `F_build_cache` | A rebuild doesn't download the dependency tree again | per-project `--cache-to type=local`; on 5678912.xyz that directory held 4 KB while BuildKit's own cache held 3.2 GB (`R_buildkit_flags`) | the Docker volume `cache-<id>`, the one thing a build mounts; warm rebuilds measured (`R_herokuish`) | 🧪 |
| `F_cache_isolation` | …and that cache is the project's own | the layer cache per project; a `RUN --mount=type=cache` in the repo is shared box-wide | by construction: the volume's name is ours, and a buildpack has no syntax to name another (`D_buildpack`) | 🔧 |
| `F_build_serial` ⁿᵉʷ | Never two builds at once | `concurrentJenkinsBuilders: 1` in `config.json`, which only the quota reads; **the installer's printed step 5 sets Jenkins to 2 executors** | the admin's one build thread (`D_own_builder`); run on the testbed (`testing.md` → *admin-builds*) | 🧪 |
| `F_build_history` ⁿᵉʷ | Past builds and each one's log | Jenkins' job history, console log with the git SHA; `shepherd-cli builds` / `buildlog`; the web admin's builds page; kept 3 days (`LogRotator`) | each project's last three builds, record and log, kept until the project goes (`D_own_builder`); `shepherd-cli builds` / `buildlog` over the control API | ✅ |
| `F_build_timeout` ⁿᵉʷ | A hung build is killed | 15 minutes, absolute (build-timeout plugin, in the job XML) | `config.json`'s `buildTimeoutMinutes`, 15 by default, cut by `timeout` inside the build container; the admin's own timer a 60-minute backstop (`D_build_timeout`, `testing.md` → *build-edges*) | 🧪 |
| `F_build_notify` ⁿᵉʷ | Mail a project's admins when its build fails | a `Mailer` publisher in the job XML, to the owner and `additionalAdmins`; **the installer configures no SMTP**, so nothing leaves the box | the admin's builder mails as each build ends, a failed build and a fixed one, through the Gmail API with a send-only token (`build-failure-notifications.md`); run on the testbed with the real token (`testing.md` → *build-mail*), the token's road through `install-box` first on v-herd.app | 🧪 |
| `F_private_repos` ⁿᵉʷ | Build a private repo with a credential per project | the job XML carries `gitRepo.credentialsID`, but `ClientFeatures` says unsupported, so `validate()` refuses it | a deploy key per project, made by the admin; GitHub and gitlab.vaadin.com, their host keys pinned (`D_private_repos`, `testing.md` → *private-repo*) | 🧪 |

**`F_build_mem_limit` and `F_build_cache` were never what v2's code says.** Both rest on flags
`docker build` accepts and BuildKit drops or leaves unused (`R_buildkit_flags`). v2 builds have run
uncapped and from BuildKit's shared cache all along; v-herd-next does not lose those features, it
gets them for the first time.

**`F_build_serial`'s two numbers disagree.** `config.json` says one builder and the quota budgets
one build; the printed step 5 tells the operator to set Jenkins' executors to 2. A box set up by the
letter of the steps runs two builds at once against a quota sized for one. The admin's one build
thread replaced Jenkins' executors, and the step is gone.

**`F_build_timeout` moved into the build container.** Jenkins killing the shell leaves the
container building: the `docker` client forwards the signal to its PID 1, which ignores it
(`R_resource_limits`). So the deadline is `timeout` around `/build`, and the admin's own timer only a
backstop (`D_build_timeout`). Karibu's cold build took 250 s under 3 GB (`R_vaadin_builds`), well
inside 15 minutes.

## B. Run

| `F_` | Feature | v2 today | v-herd-next | |
|---|---|---|---|---|
| `F_run_limits` | Runtime memory and CPU per app | `docker run -m … --cpus …` from the descriptor (`TraefikDockerRuntimeContainerSystem`) | unchanged | ✅ |
| `F_keep_alive` | Restart on crash and after a host reboot | `--restart always`; Traefik, Jenkins and the admin `restart: always` | unchanged; a reboot brought every container back (`testing.md` → *reboot*) | ✅ |
| `F_runtime_env` | Per-project runtime env vars | `runtime.envVars` in the descriptor and the form, **but `calculateDockerRunCommand` passes none of them** | `-e` per variable, plus `PORT=8080` for `/start web`, which no variable may set; run on the testbed, the app answering with its variable (`testing.md` → *admin-on-host*) | 🧪 |
| `F_network_isolation` | No app reaches another app's ports | a network per project, Traefik on each (`D_network_per_project`); on the trial neither app reached the other (`v-herd-next.md`) | unchanged, but Traefik on the host's network instead of on each (`D_network_per_project`); what a container reaches beyond the apps stays open (`D_hosting_firewall`) | ✅ |
| `F_postgres` | Optional per-project Postgres | the name `shepherd_<id>_psql` reserved and killed on delete, never started; `ClientFeatures` lists no service | `postgres-support.md` | 🔧 |
| `F_restart` | Restart one app on demand | `shepherd-cli restart`, also how `shepherd-build` hands over | `shepherd-cli restart`; a build's deploy restarts the app in the admin's own process (`D_own_builder`) | ✅ |

**`F_runtime_env` is silently broken in v2.** The form saves the variables, `updateProject` sees the
run command unchanged and restarts nothing, and the app never gets them. None of v2's hosted apps
uses one, which is how it went unnoticed; six of v-herd.eu's projects do. The fix, in
`calculateDockerRunCommand`, is a prerequisite of `F_postgres`.

## C. Publish

| `F_` | Feature | v2 today | v-herd-next | |
|---|---|---|---|---|
| `F_subdomain` | The app at `https://<id>.<domain>` | Traefik `Host()` rule from a label | unchanged | ✅ |
| `F_port_contract` | The app listens on 8080 | the image's `EXPOSE 8080`, from its own `Dockerfile` | the committed image exposes nothing, and Traefik routes nothing to such a container (`R_traefik`): a `loadbalancer.server.port=8080` label beside `PORT=8080` (`architecture.md` → *A commit lands*); run on the testbed, the app answering on :443 through Traefik (`testing.md` → *admin-on-host*) | 🧪 |
| `F_wildcard_https` | One wildcard certificate, so a new app is on https at once | one resolver `default_shepherd` and wildcard `tls.domains` labels; the compose file has no `dnsChallenge`, left to the operator | Cloudflare DNS-01, configured by the installer on the `https` entrypoint, no TLS label on any router; a self-signed wildcard on the testbed (`D_wildcard_cert`); the testbed's half run there (`testing.md` → *installer-tls*), the order over Cloudflare first on a real zone | 🧪 |
| `F_custom_domains` ⁿᵉʷ | Extra domains per project | extra `Host()` rules on the `http` entrypoint, plain http only; `ClientFeatures` refuses https on them | plain http unchanged; https on them from a second resolver over HTTP-01, a router per domain, http redirected (`D_custom_https`); run against Pebble on the testbed (`testing.md` → *custom-https*) | ✅ http · 🧪 https |
| `F_apex_domain` ⁿᵉʷ | One project at the apex | **not a feature**: `publishOnMainDomain` only toggles the `<id>.<domain>` router, so that a project can live on its custom domains alone; nothing serves the apex | nothing serves the apex; the toggle stays, as custom domains do (`D_custom_https`) | ✂️ decided |
| `F_ingress_tuning` ⁿᵉʷ | Per-project max body size and read timeout | gone with `ingressConfig`; Traefik has neither limit, and its entrypoints take ten minutes per request | unchanged (`D_upload_timeout`) | ✂️ decided |

## D. Project lifecycle

| `F_` | Feature | v2 today | v-herd-next | |
|---|---|---|---|---|
| `F_project_descriptor` ⁿᵉʷ | One JSON file per project is the source of truth | `/etc/shepherd/java/projects/<id>.json`; `shepherd-cli create` / `update` / `delete` | stays, moved to `/var/opt/shepherd/admin/projects/<id>.json`, each write atomic; `/etc/shepherd` read-only to the admin (`D_admin_state`); run on the testbed with the admin on the host (`testing.md` → *admin-on-host*, *deploy-cleanup*) | 🧪 |
| `F_smart_update` ⁿᵉʷ | A save rebuilds only when a build input changed | `needsProjectRebuild` (build args, `Dockerfile`, build memory, repo, owner), else a restart when the run command changed, else nothing | `needsProjectRebuild` compares `buildEnv`, build memory, repo and owner; no buildpack field (`D_buildpack`) | ✅ |
| `F_memory_quota` ⁿᵉʷ | Refuse a project whose memory overflows the box | `memoryQuotaMb`: every project's runtime plus the largest builds, `concurrentJenkinsBuilders` of them (`validate()`, `D_quota`) | a Postgres container's memory joins the sum; the build figure is 3 GB (`D_buildpack`) | ✅ |
| `F_reserved_ids` ⁿᵉʷ | Refuse ids that collide with the admin plane | `admin` and `*-admin` (`D_admin_namespace`) | unchanged | ✅ |
| `F_project_owner` ⁿᵉʷ | Who owns a project | `owner` plus `additionalAdmins`, both may edit (`canEdit`) | unchanged | ✅ |

## E. Observability and administration

| `F_` | Feature | v2 today | v-herd-next | |
|---|---|---|---|---|
| `F_app_logs` | Per-app runtime logs | the web admin and `shepherd-cli logs`, from `docker logs` | unchanged | ✅ |
| `F_app_stats` | Per-app CPU and memory | the web admin and `shepherd-cli metrics` / `stats`, from `docker stats` | unchanged | ✅ |
| `F_admin_iface` | Create, build, restart, inspect | the web admin and `shepherd-cli`, over `ShepherdClient` | the web admin, and `shepherd-cli` as Bash over the admin's control API (`D_control_api`); the admin a systemd unit on the host (`D_admin_on_host`) | ✅ |
| `F_web_admin` | A browser UI | `shepherd-web` at `admin.<domain>` | unchanged | ✅ |
| `F_multi_user` ⁿᵉʷ | Each user sees and edits only their own projects; an admin sees all | `UserRoles.USER` / `ADMIN`; the list filters on `canEdit` | unchanged | ✅ |
| `F_user_login` ⁿᵉʷ | Google sign-in held to one domain, and passwords | `googleSSOClientId`, `ssoOnlyAllowEmailsEndingWith`; `webadmin-users.json`; **an empty registry seeds `mavi@vaadin.com` with the password `admin`, production included** | the seeded admin gets a random password in a root-only file (`D_admin_login`), run on the testbed (`testing.md` → *admin-login*); Google sign-in first on v-herd.app | 🧪 |

## F. Host operations

| `F_` | Feature | v2 today | v-herd-next | |
|---|---|---|---|---|
| `F_install` | Reproducible host provisioning | `install`: Docker, address pools, snapshotter, directories, cron, `config.json`; then seven printed manual steps | Ubuntu 26.04 only (`D_host_os`); the steps automated, no prompts, a self-signed certificate on the testbed (`D_wildcard_cert`); the Cloudflare token. Rewritten: no prompts, each step only when its result is missing, run on the testbed (`testing.md` → *installer*); the admin's unit, user and JRE installed by it, its build shipped and started by `install-box` (`testing.md` → *admin-on-host*); TLS, the token carried from the dev box, and Traefik started (`testing.md` → *installer-tls*, *install-up*); the first sign-in the one printed step | 🧪 |
| `F_uninstall` ⁿᵉʷ | Tear the box down, symmetric with `install` | `uninstall`; keeps `/etc/shepherd`; its `docker system prune -a -f` leaves named volumes | removes everything but the packages, `/etc/shepherd` and the admin's state included (`D_admin_state`); every `cache-<id>`, the admin's unit and user, and Postgres' volumes once they exist. Run on the testbed after builds (`testing.md` → *admin-on-host*), not yet on a real box. Keeping the projects is `uninstall-keeps-projects.md` | 🧪 |
| `F_housekeeping` | Periodic prune of images and build caches | weekly `shepherd-clearcache`: `docker system prune -f`, and a wipe of `/var/cache/shepherd/docker` | the same script, which also removes every `cache-<id>` no build is using; no per-project purge (`D_buildpack`). Run on the testbed (`testing.md` → *build-edges*). Also drops the certificates of custom domains no project lists (`D_custom_https`, `testing.md` → *custom-https*) | 🧪 |
| `F_safe_reboot` ⁿᵉʷ | Wait until no build runs before a reboot | `shepherd-cli shutdown` and the admin's *Shutdown* button: Jenkins' quiet-down, then a wait on the build **queue**, not on the running build | `shutdown` waits on the running build, not the queue; a restart of the admin ends a build, which its first poll builds again (`D_own_builder`); run on the testbed (`testing.md` → *control-api*, *admin-on-host*). `shepherd-upgrade` shuts the builds down before each weekly upgrade (`D_box_upgrade`, `testing.md` → *upgrade*) | 🧪 |
| `F_traefik_reattach` ⁿᵉʷ | Repair Traefik's per-app networks after a recreate | `shepherd-traefik-connect-networks` | unneeded: on the host's network Traefik has no attachments to lose (`D_network_per_project`); the script is gone, and a forced recreate and a reboot kept every route (`testing.md` → *isolation*, *reboot*) | ✂️ done |

## Proposed drops

Say so if any of these is wrong:

- **`F_build_dockerfile` and `F_custom_dockerfile`**: decided, `D_buildpack`, with no escape hatch
  for the tail that would want one.
- **Jenkins, and its public route `jenkins-admin.<domain>`**: decided and built, the admin polls
  and builds (`D_own_builder`).
- **Traefik's API on :8080** (`--api.insecure=true`, published on the host): decided and gone
  (`D_hosting_firewall`); nothing answers on :8080 (`testing.md` → *isolation*).
- **The containerd snapshotter and `/var/cache/shepherd/docker`**: both serve `docker build`'s local
  cache export only (`v-herd-next.md`).
- **`shepherd-java-api` on Maven Central and the Kubernetes backend**: decided when the admin moved
  in (`AGENTS.md`).
- **`F_ingress_tuning`, v1's per-project body size and proxy read timeout**: decided, one box-wide
  ten-minute `readTimeout` instead (`D_upload_timeout`).
- **`mvysny/shepherd-java` on Docker Hub**: decided, `install-box` ships the admin's build and the
  box runs it as a unit (`D_admin_on_host`).
