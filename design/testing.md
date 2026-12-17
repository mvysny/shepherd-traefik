# Testing

How Shepherd is tested before anything reaches v-herd.app: the test levels, the testbed on the dev
box, and the scenarios that have run, each with what it proves and what it cannot. Not here: the
commands that run a level (`AGENTS.md` → *Commands*, and `testbed/testbed`'s own header), what
Docker, Traefik, herokuish or systemd do (`research.md` — a scenario that teaches something about
them sends that finding there), why the box is built as it is (`decisions.md`), and the scenarios
still to run (`ideas/testbed-scenarios.md`). A scenario gets a section once it has run, under its
date; a re-run on a later state of the installer adds a dated bullet rather than rewriting the first.

---

## The levels

1. **Gradle tests, in the inner loop and in CI.** `./gradlew build` runs them, and GitHub Actions
   runs the same on every push; Kover measures their coverage. The web UI is tested through
   Karibu-Testing without a browser, and the CLI over the control API, both on
   `Services.newFake()`: the real `Projects` over a temp folder and `InMemoryRuntimeContainerSystem`.
   The real backend runs against real tools on the local Docker daemon: `BuildWorkerTest` runs real
   builds through the worker, a repo served by `git daemon` on loopback, cloned, built in a
   container on a stand-in for herokuish, deployed, failed and mailed; `ShepherdCliTest` runs
   `prod-box/shepherd-cli` itself against the control API in a Jetty of its own; `RealDockerTest`
   creates, runs, restarts and deletes a project's network, container and image through the
   `docker` CLI, with the installer's Traefik image as the app. Box-free, and blind to the
   installer, the admin's unit, Traefik's routing and herokuish's real buildpacks.
2. **The testbed: a real box in a VM on the dev box**, reset to a fresh Ubuntu 26.04 in seconds
   (`D_host_os`). The installer, Docker, Traefik, the admin and its builds run for
   real, laid out as on the box (`D_docker_traefik`), and builds fetch their buildpacks and
   dependencies from the internet as the box's do (`D_buildpack`, `R_herokuish`). No ACME for its
   own domain: the testbed's domain is `shepherd2.test`, which no ACME order can reach, so Traefik
   serves a self-signed wildcard for it, and routes as on the box (`D_wildcard_cert`). Custom
   domains' HTTP-01 orders, which need no DNS provider, run against Pebble, Let's Encrypt's test CA,
   on the VM (*custom-https*). Everything that can be tested before Hetzner is tested here.
3. **The https rehearsal, before go-live**: the same VM, with Traefik issuing the wildcard for
   v-herd.app's Cloudflare zone against Let's Encrypt **staging**, where `testbed/testbed install`
   points every test box (`D_wildcard_cert`, *https-rehearsal*). DNS-01 never
   contacts the box, so a VM behind NAT issues as well as the real box does. It needs the zone on
   Cloudflare and a token for it, which stays on the VM. Staging's certificates are untrusted, and
   all of `.app` is on the browsers' HSTS preload list, so its checks run with `curl`, never in a
   browser.
4. **What only the real box shows**: the Hetzner machine, its firewall and its network, the cloud
   metadata endpoint (`D_hosting_firewall`), production ACME issuance, real DNS
   pointing at the box, and Google sign-in, which needs a certificate a browser trusts.

## The testbed

**Test boxes live on the dev box and nowhere else, and the agent drives them** (the owner,
2026-11-18). The dev box is itself a VM, with nested KVM; its memory balloons up to 30 GB on
demand, and its disk is extended on request, so a scenario that needs more is sized up rather than
trimmed.

- **One VM, `shepherd2-tb`**, under libvirt's `qemu:///system`, on the `default` NAT network, with
  outbound access for apt, Docker Hub, Maven Central and git hosts. Its disk is a qcow2 overlay on
  the base image, so the host pays only for what the VM writes. **It keeps shepherd2-dokku's names**
  — the VM, the pool, the domain — because it is that archived repo's VM, reused, and libvirt cannot
  rename a domain that has snapshots.
- **One session drives it at a time, under a lease**: `testbed lease` before a run's first
  command, `release --shutdown` after its last. Every command that changes or enters the VM refuses
  a session without the lease and names the one that holds it, so no other session's `reset` or
  `install` lands in the middle of a run. A lease lapses when its session exits; `testbed/testbed`'s
  header has how it is held.
- **The base image is Ubuntu's 26.04 cloud image**, fetched by `testbed image`, accepted only
  against Ubuntu's signed `SHA256SUMS`, and read back through libvirt after the upload. It lives in
  the pool `shepherd2`, at `/var/lib/libvirt/images/shepherd2/`.
- **The snapshot `fresh`** is the VM right after cloud-init: the `ubuntu` user with the owner's key,
  hostname `shepherd2-tb.shepherd2.test`, nothing installed. `reset` reverts to it, so every run
  starts from the same vanilla box Hetzner would hand over.
- **`install` installs the working tree as the operator installs a box**: it runs `install-box`
  through the testbed's own ssh, with `SHEPHERD_DOMAIN` set to the testbed's domain, so the VM gets
  the working tree's `prod-box/` and its admin, built on the dev box, and nothing else of the repo.
  It also sets `SHEPHERD_ACME_CASERVER` to Let's Encrypt staging's directory: no test box orders
  from production (`D_wildcard_cert`).
- **The testbed's domain is `shepherd2.test`**, a reserved TLD, and an app's vhost is reached with
  `curl --resolve` on :443, the box's self-signed certificate passed as `--cacert`, so the check
  also proves the wildcard is what Traefik served; `testbed/testbed`'s header has the line. Never
  `-k`, which accepts any certificate, never an `/etc/hosts` line, and never a `.app` name, which
  browsers hold to https and to a trusted certificate.
- **`testbed/hello-maven` is the testbed's own app**: the smallest Maven project on the repo
  contract, so a builder is tried in a minute rather than with a cold Vaadin build. Its `pom.xml`
  header says what it is, `hello.Main` what its page tells a check. The owner's Vaadin apps stay
  the realistic run.
- **The installer gives the testbed its certificate** (`D_wildcard_cert`): a self-signed wildcard
  for `shepherd2.test`, `tls-certificates/testbed.crt`, which Traefik serves for every name, and
  which a check copies out once as its `--cacert` (`testbed/testbed`'s header has the line).
- **Custom domains' https runs against Pebble on the VM**: `ghcr.io/letsencrypt/pebble` and
  `pebble-challtestsrv` on a network of their own, Pebble's config validating on :80 and :443
  rather than its test ports, resolving through challtestsrv, whose default AAAA answer, `::1`,
  is cleared first (*custom-https*). Traefik's `custom_domains` gets Pebble's directory as
  `caServer` and Pebble's CA in `LEGO_CA_CERTIFICATES`. A check passes Pebble's root, from its
  management port's `/roots/0`, as `--cacert`.
- **Repos come from `git daemon` on the VM**: copies of `testbed/hello-maven` under `/srv/git`,
  committed to in place, served by a systemd unit so that they survive a reboot, and cloned by the
  admin at `git://127.0.0.1/<name>`. A buildpack a build fetches is served on every
  address and named at the VM's LAN address, which a build on `build.int` reaches and not loopback.
- **A private repo is the owner's `mvysny/shepherd-private-test` on GitHub**, a private copy of
  `testbed/hello-maven`, pushed to from the dev box with `gh`'s credentials; a test box's deploy key
  is added to it by hand, and removed after the run.
- **The web admin is driven from the dev box's headless browser**, through an SSH tunnel to the
  VM's `127.0.0.1:8080`, where the admin listens: Traefik's router wants
  `Host: admin.shepherd2.test`, which the browser does not send without an `/etc/hosts` line.
  **Through Traefik**, the Playwright session launches a Chromium of its own
  (`page.context().browser().browserType().launch()`, the MCP's `/snap/bin/chromium`) with
  `--host-resolver-rules=MAP admin.shepherd2.test <VM's address>`, Chromium's `curl --resolve`,
  and `--ignore-certificate-errors-spki-list=<pin>`, which accepts the box's self-signed
  certificate and no other: the `--cacert` of a browser. The pin is
  `openssl x509 -pubkey -noout -in CERT | openssl pkey -pubin -outform der | openssl dgst -sha256 -binary | base64`.
  The Playwright code runs sandboxed, with no `fs` and no state kept between calls, so the whole
  check is one call that closes its browser; the admin's password reaches it as a `file://` page
  under `~/snap/chromium/common/`, the snap's own, so it never lands in the transcript.
- **Defaults: 4 vCPU, 8 GB, 40 GB.** 8 GB is the least `docs/operate/install.md` asks of a box, and a
  test VM gets no less (the owner, 2026-12-01): one 4 GB build beside Traefik, the admin
  and a handful of apps. `TESTBED_*` sizes the VM at `create`; `reset` keeps the size the snapshot
  was taken with, so another size is `destroy` and `create`.

## Scenarios

### v2-install — v2's installer on a vanilla 26.04 box

`reset`, `push`, `install`, then checks over `ssh`. **First run 2026-12-01**, on Ubuntu 26.04.1:
the first run of this repo's installer on 26.04 (`D_host_os`). The installer is still v2's, which
installs Docker and lays down the box's files, then prints the manual steps it leaves to the
operator.

- **It ran to the end**, its prompts answered with ENTER. Docker 29.1.3 and Compose v2 2.40.3 came
  from Ubuntu's archive; apt took `docker-compose-v2` for the `docker-compose` the installer asks
  for.
- **Checked from inside the box**: the containerd snapshotter active; `/etc/shepherd/java/config.json`
  written, with `shepherdHome` `/opt/shepherd-traefik/installer`; the weekly `shepherd-clearcache`
  link in `/etc/cron.weekly/`; the `admin.int` network.
- **Not run**: the installer's manual follow-up steps — the `docker` group id into
  `docker-compose.yaml`, `docker compose up`, Jenkins' first-run wizard — so Traefik, Jenkins and the
  admin never started, and no app was built.
- **It does not prove** anything about apps, Traefik's routing or the admin; the build step, which
  still runs `docker build` rather than a buildpack (`D_buildpack`); https (level 3, above); a
  second run on the installed box; or `uninstall`.

### builder-spikes — the slug on a run image, and CNB's phases without `pack`

**Run 2026-12-01**, on the fresh 8 GB VM with only `docker.io` installed, no installer: the two
alternatives to committing herokuish's build container (the slug, since `D_buildpack`, and
`ideas/cnb-builder.md`). The scripts were `nx-build` with `NX_RUNTIME` and
`nx-runtime.Dockerfile`, since become `prod-box/jenkins/shepherd-build` and `prod-box/runtime/Dockerfile`,
and `ideas/cnb-builder/nx-build-cnb`; the apps `testbed/hello-maven`,
karibu-helloworld-application (Gradle) and vaadin-boot-example-maven (Maven, its repo files
recreated from the recipe now in `docs/user/prepare-your-repo.md`). What the stack did is research: `R_run_image`,
`R_cnb_lifecycle`, and new bullets in `R_herokuish` and `R_install`.

- **The slug runs on Heroku's run image**: all three apps, built by herokuish and moved onto
  `heroku/heroku:24` plus herokuish's `/start`, answered, with no compiler in the image. It took a
  fixed build user and a root `tar` for the move.
- **CNB's phases run under our own `docker run`s**: the cap on the builder phase alone, no socket
  in it, the cache in `cache-<id>`, the image written into Docker on the containerd store. It took
  a launch cache and an explicit run image.
- **CNB shares the JDK**: two apps' `openjdk` layers had one digest.
- **CNB passes a build only the variables its buildpack names**: `.env`'s Maven settings arrived,
  karibu's production-mode flag did not, so karibu built in development mode.
- **It does not prove**: a run under Jenkins, the cache volume's purge, a build-time secret under
  CNB, or anything about arm64.
- **2026-12-01, the `stage` recipe**: karibu-helloworld-application with a grouped `stage` task
  and `productionMode` keyed on it, its `.env` deleted, built for production under herokuish with
  the slug and under CNB (`R_vaadin_builds`). It needed `group = "build"` for `heroku/gradle`
  (`R_cnb_lifecycle`); herokuish took it without.

### build-step — `prod-box/jenkins/shepherd-build` on the testbed, outside Jenkins

**Run 2026-12-01**, on the 8 GB VM with `docker.io` and the pushed `installer/`, the runtime image
built as `install` builds it, and a stand-in `int_shepherd` whose `shepherd-cli` only echoes. Each
case ran `shepherd-build` as root in a checkout, as the Jenkins job would.

- **The Java pin**: `hello-maven` built on `heroku-buildpack-java#v84`, picked for its `pom.xml`;
  the restart reached the stand-in; the page read `marker=dotenv`, so the repo's `.env` still
  applies.
- **The env dir**: with that `.env` deleted and its settings passed as `BUILD_ENV_*`, the page read
  `marker=buildenv`, and a secret canary passed the same way was nowhere in `docker save` of the
  image. A `BUILD_ENV_` variable also reached Maven's own environment, read through
  `${env.…}`, the path `VAADIN_OFFLINE_KEY` takes (`R_cache_volume`).
- **The Gradle pin**: karibu with its `stage` task built cold on `heroku-buildpack-gradle#v51` in
  277 s, in production mode.
- **A refusal**: a checkout with no build file exits 1 naming what is missing.
- **An abort**: TERM to the build's process group mid-build left no build or slug container behind.
- **The runtime image** built in 9 s with no apt (`R_run_image`); Ubuntu's archive was unreachable
  that afternoon, which is why.
- **It does not prove**: a run under Jenkins, the admin's restart, an out-of-memory build's
  message, or the weekly purge.

### traefik-tls — Traefik's TLS settings, before the installer writes them

**Run 2026-12-01**, on the VM still holding v2's install, with `traefik:v3.8` started by hand on the
host's network and four containers of `hello-maven`'s image on `shepherd-runtime`, each on its own
`<id>.shepherd` network, with label sets that differed. What Traefik did is research:
`R_traefik_tls`, and new bullets in `R_traefik`.

- **The testbed's configuration works**: TLS on the `https` entrypoint and the self-signed wildcard
  as the file provider's default certificate. A router with no TLS label answered on :443, verified
  by `curl --cacert`, and not on :80.
- **v-herd.app's configuration works up to the order**: the resolver and the wildcard pair on the
  entrypoint reached every router with no TLS label, and two such routers made one ACME order,
  against a CA address that refused the connection, so nothing left the VM.
- **A router's own TLS label opts it out**: `tls=true` alone lost it the resolver.
- **Traefik reached every app from the host's network**, joined to none of theirs.
- **The admin's labels route nothing to an app on `shepherd-runtime`**, which exposes no port:
  Traefik logged `port is missing` until a label named 8080.
- **It does not prove**: an order that succeeds (level 3), the installer writing either
  configuration, or the admin's own router.

### installer — the rewritten `install`, re-run, then `uninstall`

**Run 2026-12-01**, on the 8 GB VM reset to `fresh`: the from-scratch `installer/install`, which
prompts for nothing and runs each step only when its result is missing, with
`SHEPHERD_DOMAIN=shepherd2.test`; then `uninstall`, and `install` again on the same VM. It installs
only what is built, so Jenkins, Traefik and the admin never started.

- **The first run** installed everything in 91 s: the packages, `daemon.json` with a Docker
  restart, `admin.int`, `shepherd-runtime` on the pinned herokuish and that image, the folders,
  the links, `.env` and `config.json`.
- **What it installed passed 24 checks**: the folders' modes and owners (`admin` and
  `tls-certificates` 0700, `jenkins_home` owned by uid 1000), `config.json` alone in
  `/etc/shepherd`, 0600, with `hostDNS` `shepherd2.test` and the `vaadin.com` allowlist, the
  links, `.env` holding the docker group's id, and Compose resolving Jenkins' `group_add` from it.
  The admin's mounts were tried with `docker compose run` of the `shepherd` service, on
  `shepherd-runtime` tagged as its image: `/etc/shepherd` read-only, `config.json` readable,
  `/var/opt/shepherd/admin` writable (`D_admin_state`).
- **A second run did nothing**, and Docker's start time stayed the same. With the CLI's link and
  `.env` deleted, a third run redid exactly those two. An edit to `config.json`'s
  `memoryQuotaMb` survived a fourth.
- **`uninstall` left nothing of Shepherd's**: no `/etc/shepherd`, `/var/opt/shepherd`, `.env`,
  links or `daemon.json`, no image, no `admin.int`, no `cache-` volume; the three packages stayed.
  `install` on that VM then skipped apt, did the rest in 48 s, and passed the same 24 checks.
- **It does not prove**: the stack under `docker compose up`, Jenkins, the admin's own image,
  TLS, or anything about an app.

### jenkins — `shepherd-jenkins` under the admin, an app polled, built and restarted

**Run 2026-12-01**, on the 8 GB VM reset to `fresh`: `install` with Jenkins' image and password,
then the admin's image built on the dev box and loaded into the VM by hand (install's closing step
1), and `docker compose up -d` of v2's compose layout but for Jenkins. `testbed/hello-maven` was
served from the VM by `git daemon` and registered with `shepherd-cli create`. What Jenkins,
Traefik and Compose did is research: new bullets in `R_jenkins_image`, `R_traefik` and
`R_install`.

- **`install` built `shepherd-jenkins` and wrote the password** in 2 min 46 s all told:
  `/etc/shepherd/jenkins` 0700 and its `admin-password` 0400, both uid 1000, 40 characters;
  `config.json` with no password in it.
- **Jenkins came up configured, with no wizard**, answering in 10 s: 403 to an anonymous request,
  401 to `admin`/`admin`, 200 to the file's password; one executor; 40 plugins. The host's
  `docker` ran inside it, as uid 1000 in the docker group.
- **The whole loop ran under Jenkins**: the admin created the job and started build #1, which
  cloned over `git://`, ran `shepherd-build` with the job's limits, built on the Java pin and
  restarted the app through the admin, in 61 s; the app answered `marker=dotenv`. A commit pushed at
  15:47:23 started build #2 "by an SCM change" at 15:50:08, 37 s on the warm cache, and the app
  then answered `marker=polled`. The job carried the timestamper, the 15-minute timeout and the
  mailer, with no warning in Jenkins' log.
- **Hidden**: Traefik had no router for Jenkins. Recreated with `traefik.enable=true`, it got
  `jenkins-installer@docker`, and its sign-in page answered 200 on :80 to that `Host`; back on the
  installer's `traefik.enable=false`, 404.
- **A re-run of `install` did nothing**: the password, the image and Jenkins' start time stayed.
  With the password file deleted, a re-run wrote a new one, and after a restart of both containers
  Jenkins took it and the admin reached Jenkins with it.
- **`uninstall` left nothing**: no `/etc/shepherd`, no `/var/opt/shepherd`, no image, no container.
- **It does not prove**: Traefik's own layout on the host's network, routing or TLS to an app, the
  build timeout firing, a private repo, the weekly rebuild of the image, or a plugin whose newest
  version needs a newer core than the image's.

### nested-podman — a build on rootless podman inside `shepherd-jenkins`, without the socket

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`, after `install`: the spike of
building on podman inside Jenkins, which `D_build_sandbox` now turns down. An image `FROM shepherd-jenkins` added podman, `uidmap`, `passt` and a
subuid range for `jenkins`, and ran by hand as `int_jenkins` on `admin.int`, with Compose's mounts
but neither the socket nor the host's `docker`; a stand-in `int_shepherd` (the JDK's `jwebserver`)
answered on 8080 beside it. The herokuish image went into podman's store by `docker save`, with no
second pull. Each probe ran `podman` as `jenkins` through `docker exec`. What Docker, AppArmor and
podman did is research: `R_nested_podman`.

- **It runs, under four relaxations of `int_jenkins`** and none of `--privileged` or an added
  capability: `seccomp=unconfined`; a host AppArmor profile with `userns,`; `systempaths=unconfined`;
  `/dev/net/tun`. Inside the image, `newuidmap` and `newgidmap` carry file capabilities instead of
  setuid. Dropping seccomp's, the system paths' or the device failed the run, and so did
  `docker-default` in the profile's place. AppArmor `unconfined` in its place worked after a
  reboot of the VM, Ubuntu's own `podman` and `crun` profiles attaching inside the container, but
  on the first boot a podman process missed them.
- **The whole build ran**: `hello-maven` built by herokuish on nested podman in 50 s cold and 21 s
  warm; the slug left on stdout as a tar made inside the build container, and Docker on the host
  unpacked its `app/` onto `shepherd-runtime`, committed it in 9 s, and the app answered
  `marker=dotenv`.
- **The build's cap is gone**: `--memory` and `--cpus` were silently ignored. A cap on
  `int_jenkins` as a whole held, and its OOM kill took the allocation, not Jenkins.
- **The build reaches `admin.int`**: the stand-in admin by name and address, and Jenkins' own 8080
  until pasta's guest mapping was turned off; a build on the default bridge, as today, reached none.
- **It does not prove**: a run under a Jenkins job, a Gradle or Vaadin build, the OOM kill order
  under `--oom-score-adj` with Jenkins competing, an AppArmor or seccomp profile narrower than
  unconfined, the admin's side of the slug's handoff, or `install` and `uninstall` laying the
  AppArmor profile down and taking it away.

### build-timeout — `shepherd-build`'s deadline and the box-wide caps, outside Jenkins

**Run 2026-12-02**, on the 8 GB VM still holding *nested-podman*'s install, with the working tree's
`installer/` pushed and a stand-in `shepherd-cli` that printed the build limits it was given and
echoed the rest. Each case ran `shepherd-build` as root in a checkout, as the Jenkins job would.
What `timeout` and Docker did is research: new bullets in `R_resource_limits`.

- **A hung build is cut**: a buildpack served by `git daemon` and named in the checkout's
  `.buildpacks`, whose `bin/compile` slept in the foreground and in the background. Under a
  1-minute limit the build step failed after 63 s with its deadline message and exit 124; no build
  or slug container, no `sleep` and no `shepherd/hang` image were left.
- **A normal build is untouched**: `hello-maven` under the 15-minute limit and the 4096 MB, 4-CPU
  cap built in 42 s, committed its image and called the restart; the app answered `marker=dotenv`.
- **It does not prove**: the deadline under a Jenkins job, Jenkins' 60-minute backstop firing,
  the caps as the real admin answers them, or the CPU clamp on a box with fewer CPUs than the cap.

### deploy-endpoint — the build step handing the built app to the admin over HTTP

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `install`, the admin's image built on the dev
box and loaded into the VM (install's closing step 1), and `docker-compose.yaml` given
`shepherd2.test` and the testbed's certificate by hand, as `D_wildcard_cert` has it: a self-signed
wildcard as the file provider's default certificate, no resolver. `testbed/hello-maven` was served
from the VM by `git daemon` and registered with `shepherd-cli create`. What Traefik did is research:
a new bullet in `R_traefik`.

- **`install` wrote the token**: `deploy-token` beside `admin-password`, 0400, uid 1000, 40
  characters, a secret of its own. A re-run kept it; deleted, a re-run wrote a new one, which the
  next call from Jenkins passed with neither container restarted.
- **From `int_jenkins`, as uid 1000**: `build-limits` answered `4096 4.0 15` with the token, 401
  with none or a wrong one; a slug for an unknown project got 404.
- **Through Traefik on :443**, verified by `curl --cacert` against the testbed's wildcard: `/`
  answered 200 from the admin, and `/jenkins` and `/jenkins/build-limits`, token or not, Traefik's
  own 404.
- **The whole loop ran under Jenkins**: build #1 logged "Deploying hello: 211M to the admin" and
  "Deployed hello", 55 s all told, of which the admin's deploy took 14.0 s; the app answered
  `marker=dotenv` on :443, its `/app` owned by `herokuishuser` and `/start` root's. A commit
  started build #2 "by an SCM change", 34 s on the warm cache, the deploy 13.6 s, and the app then
  answered `marker=endpoint`. No `slug-hello` container and no temp folder in `int_jenkins` were
  left.
- **A slug that is not a tar** got 500 with tar's error in the body, as `--fail-with-body` puts it
  in a build log; no slug container was left, and the app ran on, not restarted.
- **With the admin stopped**, `shepherd-build` run as Jenkins in the job's workspace failed at once,
  on `curl: (6) Could not resolve host: int_shepherd`.
- **It does not prove**: a Vaadin app's slug, a deploy that meets the admin restarting, the
  certificate and labels as the installer will write them, or an existing box's upgrade.

### podman-build — every build on rootless podman inside `int_jenkins`, Jenkins without the socket

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`, from the branch `podman-in-jenkins`: the
podman builds `D_build_sandbox` now turns down, built for real. `install`, the admin's image built on the dev
box and loaded, and `docker-compose.yaml` given `shepherd2.test` and the testbed's certificate by
hand, as in *deploy-endpoint*. Three repos served from the VM by `git daemon` and registered with
`shepherd-cli create`: `testbed/hello-maven`; `karibu-helloworld-application` (Vaadin 25.2.8,
Gradle) with the `stage` task and `productionMode` switch of `R_vaadin_builds` added, as the
published repo has neither; and `hog`, an app on a buildpack of the run's own, rewritten between
builds to allocate, hang and probe. What podman, Docker, Jenkins and the kernel did is research:
new bullets in `R_nested_podman`.

- **`int_jenkins` ran with no socket and no `docker`** under `seccomp=unconfined`,
  `apparmor=shepherd-jenkins`, unmasked system paths and `/dev/net/tun`; its processes read
  `shepherd-jenkins (unconfined)`. podman ran rootless on crun, its store at
  `/var/opt/shepherd/podman`.
- **The whole loop ran under Jenkins**: `hello-maven`'s build #1 pulled the herokuish pin into
  podman's store and built, deployed and answered `marker=dotenv` on :443 in 97 s; `/app` was
  `herokuishuser`'s, `/start` root's. A commit started build #2 "by an SCM change", 43 s warm,
  Maven's own 2 s. The admin logged each build's caps and image as it capped `int_jenkins`.
- **The Vaadin app built cold in 3 min 59 s**, 237 MB of slug, and ran in production mode at
  114 MiB, answering 200 on :443. `int_jenkins` reached its 4096 MB and was reclaimed 3313 times,
  with no OOM kill.
- **An overrun's OOM kills took the build, not Jenkins**: twenty processes holding 250 MB each, every
  one smaller than Jenkins' JVM at 497 MB, lost six of their number, every kill a build process at
  `oom_score_adj` 1000. Jenkins' JVM kept its PID and its uptime, `int_jenkins` was not restarted,
  and the build failed with "ran out of memory" and left `shepherd/hog` as it was.
- **The deadline cut a hung build** at 61 s under a 1-minute `buildTimeoutMinutes`, exit 124, no
  container and no `sleep` left. Its first run blamed memory: podman's `OOMKilled` is not the
  build's own here, so `shepherd-build` now counts the cgroup's kills across the build, and a
  re-run of the hung build and of the overrun each named its own cause.
- **Jenkins' abort left nothing**: a hung build stopped through Jenkins' API was `ABORTED` within
  16 s, with no build container, conmon, pasta or `sleep` left.
- **An edit to `config.json` reached the next build**: at 3072 MB and 8 CPUs, `int_jenkins` took
  3072 MB, no swap, and the VM's 4 CPUs. A recreated `int_jenkins` ran uncapped until the next
  build began.
- **A reboot broke every build, until podman's run state moved to a tmpfs**: Docker restarted
  `int_jenkins` rather than recreating it, and podman refused "an unhandled reboot has occurred".
  With `XDG_RUNTIME_DIR` on a tmpfs in `docker-compose.yaml` and podman's store reset, a build
  after a reboot passed in 35 s; the profile was attached at boot.
- **A build reached** the admin's `/jenkins/` endpoint, refused 401 without the token, and Traefik's
  insecure dashboard on `admin.int`; **not** Jenkins by name or as `host.containers.internal`, nor
  an app's container.
- **The weekly purge** emptied podman's store, 1.1 GB to 196 KB: the caches and the herokuish
  image. With `int_jenkins` stopped it said so and kept them, and its `docker system prune`
  removed the stopped `int_jenkins`, which `docker compose up -d` recreated.
- **`install` re-run did nothing; `uninstall` left nothing**: no profile loaded or on disk, no
  `/var/opt/shepherd` with podman's subuid-owned files, no container, image or volume. `install`
  then laid it all down again in 1 min 46 s.
- **It does not prove**: an existing box's upgrade, the CPU cap's effect on a build's time, a build
  thrashing at its cap the way `R_memory_cap`'s did, or AppArmor and seccomp profiles narrower than
  unconfined.

### shutdown — `shepherd-cli shutdown` waiting on the running build, not the queue

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `install`, the admin's image built on the dev
box at `d61493c` and loaded, and only Jenkins and the admin brought up, `docker compose up -d
jenkins shepherd`, since nothing here goes through Traefik. `testbed/hello-maven` was served from
the VM by `git daemon` and registered with `shepherd-cli create`; Jenkins' state was read, and a
build queued, through its REST API from inside `int_jenkins`, as `admin`.

- **It waited for the running build**: started 3 s into build #1, it printed "Waiting for the
  running build: hello" and returned within 2 s of the build's end, 115 s in, `SUCCESS`. Jenkins
  stayed in quiet-down.
- **It did not wait for the queue**: a build queued under quiet-down sat there as "Jenkins is about
  to shut down"; `shutdown` returned within a second, naming it as still queued, and 30 s later it
  had not started.
- **Leaving quiet-down started it**: Jenkins' `cancelQuietDown`, and the queued build ran within a
  second, `SUCCESS` in 35 s, the app restarted on it; `stats` read "Is shutting down: false".
- **The wrapper took the caller's stdin**: run from a script fed to `bash -s` over SSH, `shutdown`
  swallowed the script's remaining lines, since the wrapper passes `docker exec -i` whenever stdin
  is not a terminal. `< /dev/null` kept them; the wrapper now hands stdin on only when an argument
  is `-`, checked against a stub `docker` on the dev box, not yet on the testbed.
- **It does not prove**: a reboot or an upgrade under quiet-down, nor whether Jenkins comes back
  out of it (*upgrade*); the web admin's *Shutdown* button.
- **2026-12-02, in *reboot***: the new wrapper on the testbed. `create -f -` took its descriptor
  from a pipe over SSH; a script fed to `bash -s` was not tried.

### build-step-jenkins — the buildpack's pick, runtime variables and a Vaadin build, under Jenkins

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`, from the branch that became `d61493c`:
`install` in 3 min 53 s, then
the testbed's hand configuration and the working tree's admin (*The testbed*), with Traefik on the
host's network by the compose file itself. The projects, registered with `shepherd-cli create`:
`hello` (`testbed/hello-maven`, the runtime variable `GREETING`), `node` (the same plus a root
`package.json`), `bp` (plus `BUILDPACK_URL=…heroku-buildpack-java#v83` in its `.env`), `karibu`
(karibu-helloworld-application with `R_vaadin_builds`' `stage` task, its `.env` deleted) and
`ghost` (no repo, a canary in a runtime variable). *project-life* and *isolation* ran on the same
install. What Docker did is research: new bullets in `R_run_image` and `R_cache_volume`.

- **The build file picks the buildpack**: `node` built on `heroku-buildpack-java#v84` "for
  pom.xml", logged "Java app detected" and no Node or npm line, and answered `marker=dotenv`, its
  `package.json` in `/app`.
- **A repo's own buildpack wins**: `bp` logged "Buildpack: the one the repo names", herokuish
  fetched `heroku-buildpack-java#v83`, and the app answered.
- **Runtime variables reach the app, and nothing prints them**: `hello` answered
  `greeting=hi-runtime`. `ghost`'s build failed at its clone, and `shepherd-cli restart -p ghost`
  then failed on "pull access denied for shepherd/ghost", its command line reading
  `-e GREETING=*** -e TESTBED_SECRET=***`; the canary was in neither the CLI's output nor the
  admin's log, only in the 0600 descriptor.
- **The Vaadin app built cold**, but for the herokuish image already in podman's store:
  `heroku-buildpack-gradle#v51` "for build.gradle", 4 min 50 s, Gradle's own 1 min 34 s, a 290 MB
  slug; it ran in production mode at 176 MiB of its 512.
- **What an app costs on disk**: deleting `life` (*project-life*), a `hello-maven` app, freed
  318 MB, its 34 MB build cache included; `cache-karibu` held 1268 MB after its one build; the
  herokuish image takes 1.06 GB in podman's store. Every rebuild leaves the previous image
  dangling until the weekly prune, a delete or not (`R_run_image`). Fixed since: the admin prunes
  them once the new container runs, and at a delete (`D_buildpack`), which `RealDockerTest`
  checks, and *deploy-cleanup* ran.
- **It does not prove**: a Node or Python app, which no pin covers; a Vaadin app on Maven under
  Jenkins; a cold build that also pulls the herokuish image.

### project-life — a project created, updated and deleted, through the CLI and the web admin

**Run 2026-12-02**, on *build-step-jenkins*' install: `life` through the CLI and `web` through the
web admin from the dev box's browser, each from `testbed/hello-maven`. Its last two checks, the
build-time canary against the app's image and the web admin's delete, ran later that day in
*reboot*, on `26f9f63`'s admin with *reboot*'s slug fix, `web` registered again through the CLI.
What Jenkins did is research: new bullets in `R_jenkins_image`.

- **Through the CLI**: `create -f -` wrote `life.json` 0600 root; `/etc/shepherd` held
  `config.json` and `jenkins/` only. The recipe of `docs/operate/shepherd-cli.md`, `show` to a file, `GREETING` edited and
  `update -f -`, replaced the container with no build, and the page read `greeting=v2`; a new
  description changed nothing. A build-time `MAVEN_CUSTOM_OPTS` started build #2, and the page read
  `marker=buildenv`: the build-time variable won over the repo's `.env`. Delete took 4.7 s and left
  no container, network, image, `cache-life` (its folder gone from podman's store), descriptor or
  Jenkins job.
- **Through the web admin**: the form created `web`, 0600, which built and answered
  `greeting=web1`; a runtime edit restarted it with no build, `greeting=web2`; a build-time
  `VAADIN_OFFLINE_KEY` canary started build #2, whose log showed `+ shepherd-build web` and no
  canary.
- **Three bugs found, fixed in `d61493c`**: Jenkins printed every `+ export BUILD_ENV_…=value` into
  the build log, a licence key's included (`R_jenkins_image`); the job's script now starts
  `#!/bin/sh -e` and traces only the `shepherd-build` line. The web admin's project list failed
  whole, with Vaadin's "uses a scheme that is not considered safe", once one project's home page
  was a `git://` URL; such a page is shown as text now. Delete left `shepherd/<id>` behind, which a
  project registered later under the same id would have run; it goes with the project now.
- **The build-time canary stays out of the app**: after build #2, started by the web admin's edit,
  `docker save` of `shepherd/web`, 11 files, held no canary, nor did the app's environment or the
  build's log. It sits in `web.json`, 0600 root, and in the job's `config.xml`, which Jenkins
  writes 0644 under a 0755 `jenkins_home`: `nobody` on the host read it. `install` makes
  `jenkins_home` 0700 since, not yet run on the testbed.
- **The web admin's delete**, confirmed in its dialog, took about 3 s and reported "Project web
  deleted successfully"; it left no container, network, image, `cache-web` (its folder gone from
  podman's store), descriptor or Jenkins job. **Left behind**: the job's workspace,
  `workspace/web`, 364 KB, the last checkout with its `.env` (`R_jenkins_image`); and the stats
  above the list, which counted 3 projects until a reload. Both fixed since: the delete wipes the
  workspace first, which `RealJenkinsTest` checks, and the stats reload with the list, which its
  Karibu test checks and *deploy-cleanup* ran; Jenkins has gone since.
- **It does not prove**: a second user, who should see only their own projects; a delete during a
  build; custom domains.

### isolation — app to app, app to admin, and Traefik on the host's network

**Run 2026-12-02**, on *build-step-jenkins*' install, with `hello` and `node` running: probes from
inside `hello`'s container, from the host and from the dev box. What Docker and Traefik did is
research: new bullets in `R_bridge`, `R_address_pools` and `R_traefik`.

- **An app reaches no other app, nor the admin**: from `hello`'s container, `node`'s name did not
  resolve and its IP timed out at 6 s; `int_shepherd`'s name did not resolve and its IP timed out;
  `hello`'s own IP answered.
- **Traefik, on the host's network and joined to none, routed every app**: `hello`, `node` and the
  admin answered 200 on :443 under the testbed's certificate, and again after
  `docker compose up -d --force-recreate traefik` gave it a new container. Its log stayed empty,
  with no `port is missing` for itself under `traefik.enable=false`. An app has no router on :80:
  404.
- **The host listens where it should**: :22, :80, :443 and `git daemon`'s :9418, and on loopback
  only otherwise. :8080 refused from the dev box, from the host's loopback, and from `hello` at its
  gateway and at the host's address.
- **What an app does reach on the host**, from `hello` at its gateway: a server on `0.0.0.0`
  answered 200, one on `127.0.0.1` refused; sshd answered with its banner; `node` answered through
  Traefik, `--cacert` verified.
- **Docker took every network from the third pool**: `docker0` and each project's a `/24` of
  `10.99.0.0/16`, none from the `172.17.0.0/12` and `192.168.0.0/16` pools listed before it.
- **It does not prove**: the cloud metadata endpoint or the hosting firewall (level 4), an app with
  a Postgres of its own, or a build's network (*podman-build*).

### reboot — a box with apps on it, rebooted

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`, at `26f9f63`: `install`, then the testbed's
hand configuration and the working tree's admin (*The testbed*). `hello` and `second`, each
`testbed/hello-maven` with a `GREETING` of its own, were registered with `shepherd-cli create -f -`;
their first builds took 1 min 46 s, the herokuish image's pull into podman's store included, and
55 s. Then `systemctl reboot`. What Docker, Traefik and Jenkins did is research: new bullets in
`R_processes`, `R_traefik`, `R_run_image` and `R_jenkins_image`.

- **Every container came back by its restart policy**: Docker started all five 27 s after the
  reboot command, as the boot's 15 s ended, with the same IDs. On :443, under the testbed's
  certificate, `hello` answered at 30 s, `second` at 31 s and the admin at 34 s.
- **Traefik routed them again with nothing reattached**, from the host's network, and logged
  nothing after the boot.
- **Not every address held**: each app kept its own on its own network, but `int_jenkins` and
  `int_shepherd` swapped theirs on `admin.int`. Everything on the box reaches them by name.
- **The build side came back**: the AppArmor profile was loaded at boot and `int_jenkins` ran
  under it, podman's run directory empty on its tmpfs. A commit at 12:15:31 UTC, after the reboot,
  started `hello`'s build #2 "by an SCM change" at 12:18:07, 35 s on the warm cache, and the page
  then read `marker=rebooted`; `second`, with no commit, was not rebuilt.
- **The admin answered**: `shepherd-cli stats` and `list`, and the web admin's sign-in.
- **Found, then fixed**: Traefik logged `service "slug-hello" error: port is missing` at every
  deploy, for the admin's short-lived slug container, which carries no Traefik label
  (`R_traefik`). The admin now runs it under `traefik.enable=false`. The first try hid the app as
  well: `docker commit` kept the label, `web`'s image carried it, and Traefik answered 404 for
  `web` (`R_run_image`). The commit now turns it back on and `RealDockerTest` checks the image's
  label; the next deploy left Traefik's log empty, and `web` answered.
- **It does not prove**: a reboot during a build, or under `shutdown`'s quiet-down
  (*upgrade*); the doctor, which does not exist yet.

### custom-https — https on custom domains, against Pebble

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `install`, the testbed's hand configuration,
the working tree's admin, and Pebble (*The testbed*), both images `latest`, built 2026-11-11 from
Pebble's `5caaab3`. challtestsrv pointed `demo.custom.test` and `m1` to `m3.custom.test` at the
VM, and left `broken.custom.test` and `m4.custom.test` at its default, 127.0.0.1, which refused :80
inside Pebble's container as a domain pointed elsewhere would. The app was `shepherd-runtime` with a
perl server on `$PORT`, tagged `shepherd/demo` and started with `shepherd-cli restart`; its Jenkins
build failed on a repo that doesn't exist. What Traefik and Let's Encrypt do is research:
`R_traefik_acme`, `R_le_rate_limits`, and a bullet in `R_traefik_tls`.

- **A custom domain on https**: `demo`, registered on its main domain plus `demo.custom.test` and
  `broken.custom.test` with https on, ran with a router per domain under `custom_domains` and the
  redirect on its `http` router. `demo.custom.test` answered 200 on :443 under Pebble's
  certificate, verified with `--cacert`, and 302 on :80, path and query kept;
  `demo.shepherd2.test` answered under the testbed's wildcard as before.
- **A domain that doesn't reach the box costs no other its certificate**: `broken.custom.test`'s
  order failed, and it was served the testbed's wildcard, which `curl` refused for the name, while
  `demo.custom.test` got its own. By hand, one router naming `m1` and `m2` got one certificate for
  both, and one naming `m3` and `m4` got none, `m3` included.
- **The challenge outranks the redirect**: `/.well-known/acme-challenge/<unknown>` on :80 got
  Traefik's 404, not the 302.
- **A failed domain is ordered again at every routing change, never on a timer**: nothing in 150 s
  idle; two orders within a second when an unrelated container started; one at Traefik's
  recreate; one when `demo` was restarted with https back on.
- **https off and on**: `shepherd-cli update` with `https: false` restarted the container without
  the per-domain routers and the redirect: 200 on :80, 404 on :443, no order. Back on: 302 and
  200, the stored certificate reused without an order.
- **Traefik recreated** presented the stored certificate, the same serial, with no order.
- **Delete** took the container and its routers: the domain answered 404 on both ports, and its
  certificate stayed in `acme.json`, still presented for the name.
- **Found on the way**: challtestsrv answers every AAAA query with `::1` unless told otherwise, and
  Pebble dialled that first: both first orders failed with `dial tcp [::1]:80: connect: connection
  refused` until the default was cleared.
- **Re-run 2026-12-02, the weekly cleanup**, on a fresh install with Pebble: `alpha` with
  `demo.custom.test` and `m1.custom.test`, `beta` with `m2.custom.test` and later `m3.custom.test`.
  An edit of `acme.json` while Traefik ran was undone at its next save (`R_traefik_acme`). Then
  `alpha` dropped `m1` and took `m2` from `beta`, and `shepherd-clearcache` dropped `m1`'s
  certificate alone, in 1.6 s for the whole script: `demo.custom.test`, polled every 0.2 s, failed
  twice while Traefik restarted. `m2`, `m3` and `demo` kept theirs, presented with no order, and
  the file stayed 0600 root. Run again, it dropped nothing and left Traefik running. Deleting
  `beta` freed `m3`, which the next run dropped. A descriptor that doesn't parse stops the drop:
  checked on the dev box, not the VM.
- **It does not prove**: Let's Encrypt itself, a real domain's DNS, or :80 through the hosting
  firewall (level 4); a renewal, which `R_traefik_acme` has from the source alone; a domain behind
  Cloudflare's proxy with https on; the cleanup's restart with requests in flight.

### install-box — the working tree installed from the dev box, the admin included

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `testbed/testbed install`, which runs
`install-box` through the testbed's ssh with `SHEPHERD_DOMAIN=shepherd2.test`; the working tree at
`430c857-dirty`. Run first on a box installed by the earlier flow, then on a fresh one.

- **A fresh box was installed in 219 s by one command**: the admin built on the dev box in
  production mode, with no `vaadin-dev` jar; `installer/` pushed to `/opt/shepherd-traefik`, which
  did not exist; `install` in full, `.env` with `SHEPHERD_DOMAIN=shepherd2.test` among its steps;
  `shepherd-admin` built on `eclipse-temurin:21-jre`; `int_shepherd` started and answering on
  `admin.int` in a few seconds. Install's closing block listed the ACME email, `docker compose up
  -d` and the sign-in.
- **The push left no trace of itself**: no `.incoming.*`, `installer.old` or `admin-image.old`;
  `admin-image` held `Dockerfile`, `shepherd-web` and `shepherd-cli`; the cron and CLI links pointed
  into the pushed folder. `docker compose config` resolved the admin's labels to
  `admin.shepherd2.test` and `*.shepherd2.test`.
- **The stamp reached the code**: the jar's manifest carried `Implementation-Version:
  430c857-dirty`, and `Bootstrap`'s package reported it on the JVM.
- **`docker compose up -d` then started Traefik and Jenkins** and left `int_shepherd` running as
  built; `shepherd-cli stats` answered.
- **A redeploy on that running box took 26 s**: `install` rewrote only `.env`, which the push had
  replaced, `int_shepherd` alone was recreated and answered, and `int_jenkins` and `int_traefik`
  kept their creation time.
- **`uninstall` then left only `/opt/shepherd-traefik/installer`**, as its header says: no `.env`,
  no `/var/opt/shepherd` with the admin's build, no `/etc/shepherd`, no image, no container.
- **Re-run 2026-12-03, after `installer/` became `prod-box/`, pushed as `/opt/shepherd`** (until
  then `/opt/shepherd-traefik/installer`, as the runs above name it), at `c1582bf-dirty`, on the VM
  reset to `fresh`: one command installed it, and `/opt` held `shepherd`, with `prod-box/`'s files,
  its `README.md` among them, and `.env`, and nothing else of ours. The Compose project was
  `shepherd`, from the file's pinned `name:`, with `int_traefik`, `int_jenkins` and `int_shepherd`
  in it and `/opt/shepherd` as its working directory; the cron and CLI links pointed there, `docker
  compose up -d` there found all three running, and `shepherd-cli stats` answered. A redeploy
  replaced `/opt/shepherd` whole, left no `/opt/.shepherd-incoming.*` or `/opt/shepherd.old`, and
  recreated `int_shepherd` alone. `uninstall` then left `/opt/shepherd` without its `.env`, and no
  `/etc/shepherd`, `/var/opt/shepherd`, link or container.
- **It does not prove**: a push over a real ssh login as root, rather than the testbed's `ubuntu`
  with sudo; a build handing its app over during the admin's restart; the admin's menu in a
  browser, where the stamp is shown.

### admin-login — the admin's random password, signed in through the browser

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `testbed/testbed install` at `b5b96b3-dirty`,
then the web admin driven from the dev box's headless browser through an SSH tunnel to
`int_shepherd`'s 8080.

- **`config.json` held `adminEmail` and no `googleSSOClientId`**, the testbed's domain not being
  v-herd.app; the login page showed no Google button.
- **The admin's first start seeded the registry**: `admin-password`, 41 bytes, and `users.json`, both
  0600 root in `/var/opt/shepherd/admin`; the log said `No users: created the admin
  mavi@vaadin.com, with the password in /var/opt/shepherd/admin/admin-password`, and no password.
  Install's closing block named the file and `sudo cat`.
- **`admin` was refused** with *Incorrect username or password*; the file's password signed in as
  the `ADMIN`, with *Users* and *Admin* in the menu.
- **The menu's foot read `Shepherd b5b96b3-dirty`**, the stamp `install-box` gave the build.
- **Found on the way, not a bug**: the first page after signing in failed on
  `UnresolvedAddressException` until `docker compose up -d` started Jenkins, install's step 3; the
  project list asks Jenkins.
- **It does not prove**: Google sign-in, which needs v-herd.app's origin (level 4); a restart
  keeping the password, which `UserRegistryTest` covers.

### installer-tls — the installer writing Traefik's TLS, on the testbed

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `testbed/testbed install` at `692dcc3-dirty`,
then `docker compose up -d` (install's step 2), then a container of `traefik:v3.8` on its own
`hello.shepherd` network, serving `/ping` on 8080, with the three labels the admin gives an app and
no TLS label. The certificate was copied out and passed as `--cacert`. What Traefik did is
research: new bullets in `R_traefik_tls`.

- **The first run stopped at Jenkins' image**: `install` built it through compose before writing
  `.env`, and compose read Traefik's `command`, whose resolver had no value yet (`R_install`). The
  image is now built after `.env`. The re-run finished the box; a second fresh box then installed in
  246 s, in the new order: `config.json`, the TLS folders, the certificate, `.env`, Jenkins' image.
- **`install` made the testbed's TLS**: `testbed.crt`, EC P-256, `CN=shepherd2.test` with
  `shepherd2.test` and `*.shepherd2.test` as SANs and `CA:TRUE`, ten years; `testbed.key` 0600;
  `dynamic/testbed.yaml`; `/etc/shepherd/traefik` empty. `.env` held the domain, the email
  `mavi@vaadin.com` and an empty `SHEPHERD_CERT_RESOLVER`. A re-run of `install` logged no step, and
  the certificate's and key's checksums stayed.
- **Every router got the certificate with no TLS label**: `admin.shepherd2.test` answered 200 and
  the app's `/ping` `OK`, both verified by `curl --cacert`; a name no router has got a verified 404;
  :80 had no router for the admin, a 404.
- **Traefik logged nothing**, from its start through both routers: neither the empty resolver nor
  `default_shepherd`, declared with Cloudflare and no token, drew a line.
- **`shepherd-cli stats` answered** once Jenkins was up; a minute before, a 503.
- **It does not prove**: v-herd.app's half, an order over Cloudflare DNS-01 with the token
  `install-box` carries (level 3 or 4); the token's trip, run only as the `tar` invocation on the
  dev box, the token at 0600 in the archive; `uninstall` taking `/etc/shepherd/traefik`, which its
  `rm -rf /etc/shepherd` covers.

### install-up — `install` starting Traefik and Jenkins

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `testbed/testbed install` at `eb1b4c8-dirty`,
then again on the running box, then `install` alone after an edit of the box's compose file.

- **A fresh box came up in 223 s with no step by hand**: `install` ended with `docker compose up -d
  traefik jenkins`, which created and started both; `install-box` then built and started the admin.
  The closing block listed only the admin and the sign-in. The admin answered over https, verified
  by `--cacert`, and `shepherd-cli stats` once Jenkins was up.
- **A redeploy recreated neither**, in 17 s: compose reported `int_traefik` and `int_jenkins`
  `Running`, their creation times unchanged; `int_shepherd` alone was recreated, on the new build.
- **A changed service was recreated, and only it**: with Traefik's https read timeout edited in the
  box's `docker-compose.yaml`, `install` alone recreated `int_traefik` with the new flag, left
  `int_jenkins` and `int_shepherd` running, and the admin answered over https again.
- **It does not prove**: a recreate of Jenkins while a build runs, which kills the build as
  `install`'s header says; v-herd.app, where the same lines run.

### acme-staging — every test box pointed at Let's Encrypt staging

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `testbed/testbed install` at `098ed1f-dirty`,
then `install` alone on the box, with no knob and with a bad one.

- **The testbed's install named staging**: in 227 s, `.env` held
  `SHEPHERD_ACME_CASERVER=https://acme-staging-v02.api.letsencrypt.org/directory`, and `int_traefik`
  ran with it as both resolvers' `caserver`. Its log stayed empty, and the admin answered 200 over
  https, verified by `--cacert`.
- **`install` alone went back to production**: it rewrote `.env` with production's directory and
  recreated `int_traefik` alone, with both flags changed and an empty log; `int_jenkins` and
  `int_shepherd` kept their creation times.
- **A directory that isn't https stopped `install`** before anything ran, naming the value.
- **It does not prove**: an order from staging, which needs v-herd.app's token (the https
  rehearsal).

### https-rehearsal — v-herd.app's wildcard from Let's Encrypt staging, over Cloudflare DNS-01

**Run 2026-12-02**, on the 8 GB VM reset to `fresh`: `TESTBED_DOMAIN=v-herd.app testbed/testbed
install` at `82102b3`, with the dev box's Cloudflare token, Zone:Read and DNS:Edit on v-herd.app's
zone; then `uninstall` and the same install again. Every check ran from the dev box with `curl
--resolve <name>:443:<vm>` and staging's root, `(STAGING) Pretend Pear X1`, as `--cacert`
(`testbed/testbed`'s header has where it comes from); the zone was read at Cloudflare's own
nameservers with `dig`. The app was `demo`, registered with `shepherd-cli create` on a repo that
doesn't exist, its image `shepherd-runtime` with a perl server on `$PORT`, tagged `shepherd/demo`
and started with `shepherd-cli restart`, as in *custom-https*. What Traefik, lego and Let's Encrypt
did is research: bullets in `R_tls_wildcard`, `R_traefik_tls`, `R_traefik_acme` and `R_dns_api`.

- **The token reached the box and Traefik ordered at once**: in 228 s, `install` wrote
  `/etc/shepherd/traefik/cloudflare-token`, 0400 root in a 0700 folder, the dev box's 53 bytes, and
  `.env` named `default_shepherd` and staging's directory. Once the admin's router was up, Traefik
  registered a staging account and stored one certificate in `acme.json`, 0600 root, within about a
  minute. Traefik's log stayed empty throughout.
- **One order, for both names**: the leaf `CN=v-herd.app`, SANs `*.v-herd.app` and `v-herd.app`,
  issued by `(STAGING) Dastardly Durum YR1` and served with its chain; `curl` and `openssl verify`
  accepted it against Pretend Pear X1 alone. No `_acme-challenge` TXT record was left in the zone.
- **The admin at `admin.v-herd.app`** answered 200 under that certificate, verified; without the
  root, `curl` refused it, `unable to get local issuer certificate`. A name no router has got a
  verified 404.
- **A new app took the wildcard and ordered nothing**: `demo` got the admin's labels, none for TLS,
  and answered `hello from demo` at `demo.v-herd.app` under the same serial. A minute later
  `acme.json` was byte for byte the same, its mtime the order's, Traefik's log empty and the zone
  without a challenge record.
- **A restart of Traefik** presented the stored certificate, the same serial, with `acme.json`
  unchanged and no log line.
- **`uninstall` took the certificate and the token**: no `/var/opt/shepherd`, no `/etc/shepherd`,
  no `.env`, no container and no image were left.
- **The reinstall ordered again**: in 165 s, the token written again from the push, a new staging
  account, and a new certificate for the same pair 28 s after `int_shepherd` started, with a new
  serial, from `(STAGING) Ersatz Emmer YR2`. The admin answered 200, verified, and the zone held no
  challenge record.
- **It does not prove**: production's issuance, a browser trusting the certificate, and Google
  sign-in (level 4); DNS pointing at the box, since every check resolved the name by hand; a
  renewal, which `R_traefik_acme` has from the source alone; a failed order, as with a revoked or
  under-scoped token; a custom domain on v-herd.app, whose HTTP-01 Let's Encrypt can't reach behind
  the VM's NAT.

### bare-domain — the bare domain redirected to the guide

**Run 2026-12-03**, on the dev box's rootless Docker, not the testbed: `traefik:v3.8` on a bridge
network with both entrypoints and the `https` entrypoint's TLS, and a stand-in for `int_shepherd`
(a `traefik:v3.6` answering `/ping` on the one port its image exposes) carrying the labels
`docker compose config` rendered for the `shepherd` service with `SHEPHERD_DOMAIN=shepherd2.test`.

- **Both redirects work**: `https://shepherd2.test/some/path?q=1` and `http://shepherd2.test/`
  answered 302 to `https://mvysny.github.io/shepherd-traefik/`, the path and query dropped.
- **The admin's router is untouched**: `admin.shepherd2.test/ping` reached the stand-in, 200;
  `/jenkins/x` and a host no router names got Traefik's 404.
- **It does not prove**: Traefik on the host's network, the wildcard from a resolver on the bare
  domain (the wildcard pair names it as its main domain, `D_wildcard_cert`), or a run on the testbed.

### private-repo — a private GitHub repo cloned with its deploy key, through Jenkins recreated

**Run 2026-12-03**, on `f694250`'s install, with `mvysny/shepherd-private-test`; the project
`private-test` registered through the CLI. What Jenkins did is research: new bullets in
`R_jenkins_image`, and `R_deploy_keys`.

- **Create**: `create -f -` printed the repo's `settings/keys` page and the key, wrote
  `deploy-keys/private-test` 0600 in a 0700 folder, a descriptor holding `"private": true` and no
  key, and credential `deploy-private-test` in Jenkins.
- **Before the key was on the repo**, build #1 logged "using credential deploy-private-test",
  "Verifying host key using manually-configured host key entries", and failed with `git@github.com:
  Permission denied (publickey).`
- **With the key added**, read-only, through GitHub's UI by the click path of
  `docs/user/private-repos.md`, build #2 cloned and built, and the app answered at
  `private-test.shepherd2.test`. Its image held no `.git` and no private key; nor did any file under
  Jenkins' `workspace*` once the clone was done.
- **Jenkins recreated**, `docker compose up -d --force-recreate jenkins`: `credentials.xml` still
  held the credential, and a commit pushed after it was cloned by a build "Started by an SCM
  change", the poll reaching the repo with the key.
- **Its credential deleted by hand**, through the REST API: a build failed with `CredentialId
  "deploy-private-test" could not be found`; an `update` with no change created it again, and the
  next build cloned.
- **`deploy-key --new`**: the next build failed with `Permission denied (publickey)`; with the
  new key swapped in on the repo, through `gh api`, the one after cloned.
- **Delete** took the job, the credential, the key file, the descriptor and the container. **Left
  behind**: `workspace/private-test@tmp`, empty, where the clone kept its temporary key; the delete
  wiped `workspace/<id>` alone. Fixed since: the delete removes `@tmp` too, which `RealJenkinsTest`
  checks; not yet run on the testbed.
- **It does not prove**: the web admin's form and the project page on the box (Karibu's tests cover
  them), gitlab.vaadin.com past the sign-in (`RealJenkinsTest` gets that far with a key it holds
  on no repo), a Jenkins whose `jenkins_home` was wiped, and the cutover's six repos.

### doctor — `shepherd-doctor` on a healthy box, on one broken at a time, and after a reboot

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, at `2af74bc-dirty`: `testbed/testbed install`,
whose `install-box` ran the doctor last. Then three projects through `shepherd-cli create -f -`:
`hello`, `testbed/hello-maven` from `git daemon` on the main domain; `hello-plain`, the same repo on
the custom domain `hello.plain.test` over http alone; and `never`, whose repo is not there.

- **A fresh box passed as `install-box`'s last step**: the three `int_*` running, Jenkins and the
  admin answering, the testbed's wildcard with 3649 of its 3650 days left, "no project
  registered". With the apps built: both answering 200, `hello` at `https://hello.shepherd2.test/`
  and `hello-plain` at `http://hello.plain.test/`, `never` listed as never built and no problem.
- **Each breakage failed it, named, with exit 1, and each restore passed it again**: an app
  stopped (`exited`, with its exit code 143) and another paused, in one run; `int_shepherd`
  stopped; the testbed's `dynamic/testbed.yaml` moved away, after which Traefik served its default
  certificate for `admin.shepherd2.test`; a descriptor naming a domain no router has, answered by
  Traefik's own 404; `shepherd_hello` disconnected from its network, which Traefik answered not
  with a 504 but by holding the request past the doctor's 15 s.
- **A quiet-down failed it, and a reboot cleared the quiet-down**: after `shepherd-cli shutdown`
  the doctor named Jenkins quieting down; after `systemctl reboot` it passed 13 s after the boot,
  Jenkins out of quiet-down and both apps answering, and again 54 s later (`R_jenkins_image`).
- **It does not prove**: v-herd.app's real wildcard, its Traefik default certificate before the
  DNS-01 order and its days left near a renewal; an app answering 502, which this run found no
  way to cause; a slow Vaadin app after a reboot; a Go app's own `404 page not found`, which the
  doctor would read as a missing route.

### narrow-profiles — `int_jenkins` under seccomp and AppArmor profiles narrower than unconfined

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, at `778eec6`: `testbed/testbed install`, then
`auditd` from Ubuntu's archive for the records, and Docker's default seccomp profile and AppArmor
template taken from Ubuntu's `docker.io-app` 29.1.3 source package. `hello`, `testbed/hello-maven`
from `git daemon`, built through Jenkins' API; `vboot`, `vaadin-boot-example-gradle` from GitHub.
For each pair of profiles `int_jenkins` was recreated by hand from an edited
`docker-compose.yaml`, and `containers.conf` edited in the running container. What podman, crun,
Docker and AppArmor did is research: new bullets in `R_nested_podman`.

- **Today's build already runs filtered**: every process of a build read `Seccomp: 2`, podman's
  own profile, and `crun (unconfined)` for AppArmor; Jenkins, the build step, podman and conmon
  read `Seccomp: 0`.
- **Docker's seccomp profile, logging instead of refusing**, passed a build and logged eleven
  syscalls beyond itself, all podman's, crun's and pasta's. With ten of them allowed and `keyctl`
  refused, the build failed on crun's keyring; with `keyring = false` in `containers.conf` it
  passed.
- **`docker-default` with `userns,` and every mount allowed but audited** failed on crun's
  sysctl; with `default_sysctls = []` it passed and logged 125 mount operations, all under
  podman's store, `/run/user/1000/netns`, `/` and pasta's `/tmp`. Narrow rules written from them
  failed three builds, once on a rule that mixed mount kinds and twice on `cgroup2`'s `MS_REC`,
  then passed.
- **The narrowed pair built both apps**: `hello` warm in 36–40 s, as under today's pair, and
  `vboot` cold in 142 s, deployed, with no AppArmor denial. Every process in `int_jenkins` read
  `shepherd-jenkins (enforce)`, with one seccomp filter for Jenkins, podman and conmon and two for
  the build and pasta. A build Jenkins aborted was `ABORTED` 6 s after the stop, with no
  container, conmon, pasta or build process left; `docker restart int_jenkins` took 1 s.
- **What the narrowed pair refused**, probed as `jenkins` in `int_jenkins` and as root in a
  container on the herokuish image, against today's pair restored: from Jenkins, `bpf`, `keyctl`,
  `add_key` and `io_uring_setup` reached the kernel today and got `EPERM` narrowed, and a tmpfs or
  a procfs mounted in its own user namespace today and was refused narrowed; from the build,
  `keyctl` reached the kernel and a tmpfs mounted in its own user namespace today, both refused
  narrowed. `bpf`, `add_key`, `perf_event_open`, `userfaultfd` and `io_uring_setup` were refused
  in the build either way. A user namespace was created either way.
- **Today's pair restored** built `hello` in 39 s.
- **It does not prove**: `install` and `uninstall` laying the profiles down and taking them away,
  a reboot under them, a private repo over SSH, an upgrade of Docker, podman or crun under them,
  or podman's own `seccomp.json` as the outer profile.

### admin-builds — the admin polling and building, Jenkins gone, the admin still in a container

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, at `4584106`, the prototype of
`D_own_builder`: the admin in `int_shepherd`, each build a `docker run` through its socket, before
the hardening of `D_build_sandbox`. `testbed/testbed install`, whose doctor passed with no Jenkins
on the box; `testbed/hello-maven` served by `git daemon` and registered with `shepherd-cli create
-f -` as `hello`, with a runtime variable and a build-time secret.

- **Build #1, queued by the create**: 66 s cold, herokuish pulled within it, against 97 s under
  Jenkins on podman (*podman-build*); the app answered with `marker=dotenv` and its runtime
  variable, `/app` was `herokuishuser`'s, the secret wasn't in the log, and no build container was
  left.
- **Build #2 by the poll alone**, at the next five-minute tick after a commit: 38 s warm.
- **A restart mid-build**, `docker restart int_shepherd` 10 s into build #3: the new admin removed
  the old build container, recorded #3 `ABORTED`, and its first poll, 3 s after the start, built
  the same commit as #4. #1 was pruned, #2 to #4 kept.
- **Shutdown** with no build running returned at once; the doctor named it, and a restart of the
  admin cleared it.
- **The weekly purge** removed `cache-hello`; **deleting `hello`** left no builds, container,
  volume or `shepherd/` image.
- **It does not prove**: anything of the hardening, the admin on the host, or the control API, which
  came after (*control-api*, *admin-on-host*).

### control-api — `shepherd-cli` as Bash over the admin's control API

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, at the control API of `D_control_api`, the admin
still in `int_shepherd`: `testbed/testbed install`, the doctor passing through the API.

- **`/api` stays off the internet**: through Traefik, with the token, Traefik's own 404; on the
  admin's own address without the token, 401; from a container on `hello.shepherd`, no connection
  at all.
- **`create -f /root/hello.json`**, a host file, from a script fed to `ssh … 'bash -s'`: build #1,
  62 s cold, the app with its runtime variable, the secret out of the log. `show > file`, edited,
  `update -f file` restarted the app with the new variable, with no build.
- **A restart mid-build**: #2 `ABORTED`, and the new admin's first poll built the moved commit as
  #3.
- **Shutdown** with a build running and another queued waited 39 s for the running one, said the
  queued one wasn't started, and the doctor named it; a restart cleared it and the queue.
- **`ssh … 'sudo shepherd-cli create -f -' < hello2.json`** from the dev box registered a second
  project. Refusals: `deploy-key` of a public project 400, `test-mail` 409 with no Gmail token, an
  unknown project 404, `delete` without `-y` exit 2.
- **Deleting a project mid-build**, 8 s and 20 s in, killed the build and left no records,
  container, network, volume or image. The first try found a race: the request and the worker both
  deleted the build folder, the walk failed, the delete answered 500 and stranded the network and
  the cache volume. Fixed since: `BuildFolder.deleteAll` is synchronized, and runs last.
- **It does not prove**: a project deleted during its clone, which no build container yet exists to
  stop (`D_own_builder`).

### admin-on-host — the admin as a systemd unit, every build hardened on Docker

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, at `8bbf9fb-dirty`, committed as `00dc48a`
with the JRE moved from 21 to 25: `testbed/testbed install`, the doctor passing with `shepherd-admin` active.
`hello`, `testbed/hello-maven` from `git daemon` at `git://127.0.0.1/hello`, and `vboot`,
`mvysny/vaadin-boot-example-gradle` from GitHub. What Docker did is research: new bullets in
`R_resource_limits` and `R_memory_cap`.

- **The admin**: user `shepherd`, groups `docker,shepherd`, `CapEff` 0, `NoNewPrivs` 1, listening
  on `127.0.0.1:8080` alone, and nothing else on 8080, Traefik included. In its mount namespace, as
  its user: a write outside its state refused as a read-only file system, the testbed's TLS key,
  `/etc/shepherd/traefik` and `/root` denied, the API token and `config.json` read. No warning in its
  journal; `systemd-analyze security` 6.8, MEDIUM.
- **Traefik's file route**: `admin.shepherd2.test` 200, its `/api` Traefik's own 404, the bare
  domain 302 to the guide over https and http.
- **`hello`'s build #1**: 57 s, the herokuish image already pulled by `install`; the app answered
  with `marker=dotenv` and its runtime variable, the secret out of the log. While it ran, the build
  container was on `build.int` with the seven capabilities, `no-new-privileges`, 4096 tasks and the
  cap, mounting `cache-hello` alone; a build process read uid 32767, `CapEff` 0, `NoNewPrivs` 1,
  seccomp on, AppArmor `docker-default (enforce)`.
- **From `build.int`**, a container under the same flags: the app's address timed out at 6 s; the
  admin at the network's gateway and at the host's LAN address refused at once; through Traefik,
  the admin's page 200 and `/api` 404, as from the internet; Maven Central 200; `unshare -U`
  refused.
- **A restart mid-build**, `systemctl restart shepherd-admin` 10 s into a build: no build container
  left, the build `ABORTED`, and the new admin's first poll built the commit again, 50 s.
- **`vboot`**, Gradle with `vaadinBuildFrontend`, 143 s cold, its app 200; 157 tasks at the peak.
- **A reboot**: the unit started with Docker, in the same second, and the doctor passed with both
  apps answering.
- **`uninstall`** left no unit file, user, group, `/var/opt/shepherd`, `/etc/shepherd`, link,
  container, volume or network of ours. The unit read `failed` after its stop, the JVM exiting 143
  on `SIGTERM`; with `SuccessExitStatus=143`, on the VM reset and installed again, a stop left it
  `inactive` with no warning in its journal.
- **It does not prove**: the deadline, an out-of-memory build or a private repo on the box
  (*build-edges*); whether needrestart restarts the unit after an unattended JRE upgrade.

### build-edges — the deadline, out of memory, a private repo and the weekly purge, on JRE 25

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, at `00dc48a`, the admin on Ubuntu's
`openjdk-25-jre-headless`. Repos from `git daemon` on every address: `hello`; `bp`, a buildpack whose
compile hangs, overruns its memory or does nothing, by a `mode` file in the app; and `hang` and
`oom`, apps naming `bp` at the VM's LAN address in their `.buildpacks`. `config.json` edited in place
between cases.

- **JRE 25**: the admin started on 25.0.5.1 in 2 s, with no warning in its journal but the first
  start's password; `hello` built in 57 s and answered.
- **A private repo**: `mvysny/shepherd-private-test` registered as `private`; the build the
  registration queued failed at `ls-remote`, `Permission denied (publickey)`. With its key added
  read-only through `gh api`, `build -p private` cloned over SSH, built in 57 s and answered 200;
  `deploy-keys/private` was `shepherd`'s, 0600, in a 0700 folder. The key came off GitHub after,
  and from then on each poll logged that it couldn't reach the forge.
- **The deadline**, `buildTimeoutMinutes` 1: `hang` failed after 61 s, "the build ran past its
  1-minute limit", with no `sleep` left on the box; its compile ran as `herokuishuser`.
- **Out of memory**, `buildResources.memoryMb` 512: the kernel killed `oom`'s `tail`, uid 32767,
  in the build's cgroup, and the build failed with "the build ran out of its 512 MB". The first try
  passed, the test buildpack carrying on after the kill.
- **The weekly purge** removed `build.int` and four caches; the next `build -p hello` made the
  network again and passed in 44 s.
- **The doctor right after a deploy** found no route for `hello`, its container recreated a second
  before; run again, it passed. The doctor retries a failing app since (`D_doctor`,
  *deploy-cleanup*).
- **It does not prove**: build-failure mail, since the dev box has no Gmail token to put on the VM;
  gitlab.vaadin.com; `deploy-key --new` on the box.

### upgrade — `shepherd-upgrade` under a build, with Docker and the JRE held from unattended-upgrades

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, from the working tree on `bc3de57` and then on
`ffcc85b`, committed with this write-up. `hello` and `hello2`, `testbed/hello-maven` twice from
`git daemon`. The JRE and `docker.io` downgraded to the release pocket's, 25.0.3-ea and
29.1.3-0ubuntu4, so that each run had them to upgrade. What Ubuntu's packages did is research:
`R_ubuntu_upgrades`, and a bullet in `R_processes`.

- **The JRE replaced under the running admin**, by the downgrade: in the second before needrestart
  restarted the unit, every process the admin started failed, `jspawnhelper` refusing its JVM's
  release, `docker rm -f int_build` on its way out among them.
- **First run, the JRE alone held**, started a second into a build of `hello`: the shutdown waited
  37 s for the build, which passed. unattended-upgrades, which the VM's own timer had started 10
  minutes after the boot, held dpkg's lock, and the script's `full-upgrade` waited two minutes for
  it, then upgraded the JRE among 8 packages; unattended-upgrades had taken the rest, `docker.io`,
  libc and the kernel among them, skipping the JRE as blacklisted. Traefik's tag was current; `shepherd-runtime` was rebuilt; the admin
  started 14 s after the JRE's unpack, mapping no deleted file; the run named the reboot that
  `libc6`, `linux-base` and `linux-image-7.0.0-44-generic` asked for. Three minutes in all, the
  same lines in `journalctl -t shepherd-upgrade`. A second run started 5 s in exited 2, "another
  shepherd-upgrade is running".
- **Docker was not restarted**: unattended-upgrades had upgraded `docker.io`, and `dockerd` still ran
  as `/usr/bin/dockerd (deleted)`, needrestart deferring it. Hence the script's restart of Docker,
  and `docker.io` on the blacklist (the owner, 2026-12-03).
- **Second run**: Docker restarted onto its new binary, the three containers started again within
  one second, and the doctor passed.
- **The reboot**, by hand after `shepherd-cli shutdown`: kernel 7.0.0-44, no
  `/var/run/reboot-required`, the doctor passing.
- **A failed step**: with a malformed apt source, the script exited 100 at `apt-get update` and
  started the admin on its way out, its builds no longer shut down. An unreachable source only
  warns, and the run goes on.
- **Both held**: `apt-config dump` listed `openjdk-` and `docker.io` after Ubuntu's empty entry. With
  both downgraded and the admin up, a real `unattended-upgrade` upgraded neither, "Package docker.io
  is blacklisted", and left the admin's PID alone. The third run, started a second into a build of
  `hello2`: the build passed, the admin stopped at 17:36:31, both packages upgraded at 17:37:45-46,
  Docker restarted at 17:37:50 and the admin started at 17:37:55; the doctor passed.
- **`run-parts --test /etc/cron.weekly`** listed `man-db`, `shepherd-clearcache`,
  `shepherd-upgrade`. **`uninstall`** left no cron link and no apt file of ours.
- **It does not prove**: cron itself firing on a Sunday, which runs without a terminal stand in for;
  Traefik's tag moving; the shutdown's wait timing out; an upgrade of `containerd` or `runc`.

### build-mail — the admin's build-failure mail, with the real Gmail token

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, at `ffcc85b` from a clean worktree:
`testbed/testbed install`, the doctor passing. The owner's token from `gmail-consent` copied in by
hand to `/etc/shepherd/gmail-token.json`, root's, group `shepherd`, 0440, as `install` leaves it,
since `install-box` sends no secret to `shepherd2.test`; then `systemctl restart shepherd-admin`.
`mail`, `testbed/hello-maven` from `git daemon`, owned by `mavi@vaadin.com`.

- **The unit reads the token**: its journal said "The Gmail token refreshed: mail is on" at its
  start, from the `gmail-refresh` thread.
- **`shepherd-cli test-mail`** answered "Sent a test mail to mavi@vaadin.com".
- **Build #1**, queued by the create, passed in 57 s and mailed nobody. A commit adding a source
  that doesn't compile, then `build -p mail`: #2 failed in 20 s, and "[shepherd2.test] mail: build #2
  failed" arrived a second after its end. A commit removing it: #3 passed in 37 s, and "… build #3
  is fixed" arrived a second after. All three mails, the test one included, landed in the inbox, not
  spam, each body a line and the link to `https://admin.shepherd2.test/project/builds/mail`. No
  mail warning in the admin's journal.
- **After**: the token deleted from the VM, no copy left on its disk.
- **The doctor's mail check, a second run the same day**, on the VM reset, at `96d21e2` with the
  check uncommitted, the token put in and taken out as above. No token on `shepherd2.test`: `--`.
  No token, on a copy of `config.json` naming v-herd.app: FAIL. The token put in with the admin
  running: FAIL, the admin having started without it. After a restart: `ok`, refreshed 0 min ago.
  Its `refresh_token` swapped for one Google never issued, and a restart: FAIL, quoting Google's
  answer on one line, `invalid_grant`, `Bad Request`, beside an ERROR in the admin's journal.
- **It does not prove**: the token's road through `install-box` and `install`, which hand it over
  to v-herd.app alone; another colleague's spam filters, every mail here going to the owner's own
  address; `additionalAdmins` as recipients; the scheduled refresh a day on; a token revoked or
  lapsed rather than never issued.

### deploy-cleanup — the doctor during a deploy, one image per project, and the stats after a delete

**Run 2026-12-03**, on the 8 GB VM reset to `fresh`, at `0496742` with the doctor's retry
uncommitted: `testbed/testbed install`, the doctor passing. `hello` and `hello2`, both
`testbed/hello-maven` from `git daemon`, built in 45 s and 56 s. What Traefik did is research: a
bullet in `R_traefik`.

- **Traefik's gap across a deploy**: polling `hello` through Traefik every 0.1 s around
  `shepherd-cli restart -p hello`, three times, answered 502 as the old container went, then Traefik's
  own 404, then 200 again 1.8, 2.0 and 2.1 s after the new container's `StartedAt`.
- **The doctor right after a restart** passed, `hello` "answers 200 …, at the second try", in 5.8 s
  in all. With `shepherd_hello2` stopped it failed `hello2` alone, "is exited, 0 restart(s), last
  exit code 143", after the same 5 s wait, and exited 1.
- **One image per project**: a commit and a `build -p` of each, both passing in 34 s, left
  `shepherd/hello` and `shepherd/hello2` with new IDs and no image of either untagged; the images'
  total in `docker system df` stayed at 3.036 GB.
- **The stats after the web admin's delete**, from the dev box's browser: deleting `hello2` turned
  the stats above the list from 2 projects, 512 Mb of quota and 6305 Mb of disk to 1, 256 Mb and
  5971 Mb, with no reload. The box kept no image, container, network or descriptor of `hello2`, and
  the images' total fell to 2.737 GB.
- **It does not prove**: a deploy that lands during the doctor's run rather than before it; an app
  slow to listen, which a 5 s retry may not wait out (`D_doctor`).

### dress-rehearsal — v-herd.app's first install at HEAD, against Let's Encrypt staging

**Run 2026-12-04**, on the 8 GB VM reset to `fresh`, at `0f25cc9`, the doctor's wait for the first
order added uncommitted mid-run: `TESTBED_DOMAIN=v-herd.app testbed/testbed install` with the dev
box's Cloudflare and Gmail tokens. v-herd.app's branch had not run since *https-rehearsal*, before
the admin moved onto the host and before the facelift, and the Gmail token's road through
`install-box` never had. Checks from the dev box with `curl --resolve` and staging's root, as in
*https-rehearsal*; the web admin through the SSH tunnel to the VM's `127.0.0.1:8080`.

- **The install** took 176 s. `config.json` named Google's client and a quota of 6911 MB,
  `MemTotal`'s 7935 MiB less 1024 (`D_quota`), which the Box page split into 2815 MB for the apps
  beside the 4096 MB build. Both tokens landed, `gmail-token.json` root:shepherd 0440 and
  `cloudflare-token` root 0400; the admin refreshed the Gmail token as it started, and
  `shepherd-cli test-mail` sent.
- **The doctor at the install's end failed the wildcard**: Traefik had started seconds before, and
  stored the staging certificate 38 s after its start, `CN=v-herd.app`, SANs `*.v-herd.app` and
  `v-herd.app`. A second run passed. Hence the doctor's wait, below.
- **The routes to the admin on the host**: `admin.v-herd.app` 200 under the wildcard, verified
  against staging's root; `/api/` and `/api/projects` Traefik's 404; the bare domain a 302 to the
  guide; a name no router has, 404. Plain http to `admin.v-herd.app` or to an app is Traefik's 404,
  only the bare domain having an http router; all of `.app` is HSTS-preloaded, so no browser asks.
- **The facelift in production mode**: the login page with the Google button, which Google refused
  at the tunnel's origin, "The given origin is not allowed for the given client ID", as it should;
  signed in with the admin's password. The project list, a project's page and Box rendered, and a
  project was created through the new form. A project's page shows a build's state only after a
  reload: no page of the admin polls.
- **Two of the owner's Vaadin apps**: `karibu`, `karibu-helloworld-application` on Gradle, from the
  web form, built cold in 283 s; `boot-maven`, `vaadin-boot-example-maven`, from `shepherd-cli
  create`, in 145 s. Both answered 200 at `https://<id>.v-herd.app/` under the wildcard, at about
  120 MiB of their 256, `PORT=8080` in each container. The doctor: all well.
- **The admin's memory under `-Xmx450m`**: 285 MiB RSS after its start, 341 MiB at its highest
  (`VmHWM`) after both builds and the web admin, 317 MiB of it anonymous. Its cgroup peaked at
  817 MB, the rest reclaimable file cache from the checkouts and slugs in `/var/tmp`. Traefik:
  25 MiB.
- **`install` again, on the live box**: 17 s, Traefik left running, `config.json`, the API token,
  both tokens and the admin's password byte for byte the same, both apps answering, the doctor all
  well.
- **The doctor's wait**: `default_shepherd`'s certificates cleared from `acme.json` and Traefik
  restarted, the doctor run at once waited and passed, "just ordered: Traefik started 6 s ago";
  staging likely reused the account's authorization from the first order.
- **`uninstall`** left no `/etc/shepherd`, `/var/opt/shepherd` or `.env`, no copy of either token
  on the disk or in `/tmp`, `/run`, `/var/tmp` or `/root`, no container, volume or image, no user
  `shepherd` and no unit.
- **It does not prove**: production's issuance, a browser trusting the certificate, Google sign-in
  and the Hetzner firewall (level 4); the doctor's wait through a fresh account's first order, which
  the 6 s here didn't need; a failed build's mail through this token, which *build-mail* proved with
  one copied in by hand; the admin's heap under many sessions.

### go-live — v-herd.app installed on the real box, at `157d34d`

**Run 2026-12-04** by the owner, level 4: the Hetzner VM for v-herd.app, x86-64, 16 vCPU, 30 GB RAM,
Ubuntu 26.04.1 (read 2026-12-01), its packages upgraded and rebooted first, then `./install-box ssh root@v-herd.app` from the
dev box at `157d34d`, with the Cloudflare and Gmail tokens from `~/.config/shepherd`, ordering from
Let's Encrypt production. The Hetzner firewall admitting :22, :80 and :443 and the OAuth client's
origin `https://admin.v-herd.app` were set in their consoles beforehand. Checks from the dev box
with plain `curl` and `openssl s_client`, against its system roots.

- **The install** ended with the doctor all well, the wildcard "just ordered: Traefik started 28 s
  ago": the doctor's wait through a fresh production account's first order, which
  *dress-rehearsal* could not show.
- **Production's wildcard**: issuer Let's Encrypt `YR2`, `CN=v-herd.app`, SANs `*.v-herd.app` and
  `v-herd.app`, valid until 2027-03-04, verified against the dev box's system roots.
- **The routes**: `admin.v-herd.app` 200; `https://v-herd.app` and `http://v-herd.app` a 302 to the
  guide; `/api/projects` and a name no router has, Traefik's 404. So the firewall admits :80 and
  :443.
- **Google sign-in** as `mavi@vaadin.com` worked at the first try, in a browser at
  `https://admin.v-herd.app`, which trusted the certificate.
- **Mail**: `shepherd-cli test-mail` arrived, through the token `install-box` carried.
- **The first app**, `vaadin-boot-example-gradle`, built cold in 1:42 on the box's 16 vCPU, and
  answered 200 at `https://vaadin-boot-example-gradle.v-herd.app/`; plain http to it 404, as in
  *dress-rehearsal*.
- **Found**: `install`'s closing steps told the operator to run the `install-box` that was running
  it, and to sign in with the password on v-herd.app. Fixed after the run in `2762a23`, whose new
  closing block was run alone on the dev box, not through a whole install.
- **It does not prove**: that the firewall drops what it should, which no port scan has checked;
  the cloud metadata endpoint seen from an app (`D_hosting_firewall`); the wildcard's renewal, due
  about 2027-02-02; a colleague's sign-in and first project; a failed build's mail from the box; the
  admin's heap under many sessions.

### push — the *Box* page following the box live over a WebSocket, through Traefik

**Run 2026-12-04**, on the 8 GB VM reset to `fresh`: `testbed/testbed install` at `ee63e8f`, the
admin signed in as `mavi@vaadin.com` with `admin-password`, in a Chromium driven through Traefik
at `https://admin.shepherd2.test` as *The testbed* describes, the box's certificate pinned.

- **The push channel is a WebSocket through Traefik**: `wss://admin.shepherd2.test/VAADIN/push` with
  `X-Atmosphere-Transport=websocket`, opened, never closed or failed, and no long-polling request to
  `/VAADIN/push`, so Atmosphere never fell back. Traefik passed the upgrade with no configuration
  of its own, on the router that leaves out `/api`.
- **The 2-second refresh arrived**: the *Host* card showed 7 distinct texts in 29 s, its memory
  moving between 972 and 986 MB, over 30 frames received on the socket.
- **The builder's listener arrived across sessions**: `shepherd-cli shutdown` over the control API,
  at 29 s into the page, turned the *Builds* card to *Shepherd is shut down* within the second the
  check polled at, with no reload.
- **The admin's journal and Traefik's log** held no warning or error over the run.
- **Found, not fixed**: *Shut down builds* stays enabled after a shutdown made elsewhere, since
  only the page's own click disables it; a second click is harmless.
- **It does not prove**: a build queued, started and ended on the page, which needs a project;
  v-herd.app's own Traefik and its Let's Encrypt certificate; a WebSocket held past
  Traefik's idle timeouts, the run being 30 s; many open tabs.

### swap — the box's swap file, and every container in a slice that holds it from swap

**Run 2026-12-04**, on the 8 GB VM reset to `fresh`, at `220bbb5` with the change uncommitted:
`testbed/testbed install`, then `hello`, `testbed/hello-maven` from `git daemon`, built. What
Docker, runc and systemd did is research: `R_swap`.

- **Found, and the reason for the slice**: the first attempt held each app by its own
  `--memory-swap`, `-m`'s value, and the running ones by `docker update`. `hello` read
  `memory.swap.max` 0 until `install`'s own `daemon-reload`, for the fstab line, gave it back the
  256 MB it was started with, and a container started held read `max` after a reload (`D_swap`).
- **A fresh install** wrote the slice, then `daemon.json`, restarting Docker, then made
  `/shepherd.swap`, 0600 and its 4 GiB allocated in full, listed it in `/etc/fstab` and turned it
  on, `shepherd.swap.swap` active. The doctor: "swap on, 0 of 4095 MB used", and "no container may
  swap: 2 running, all in shepherd.slice".
- **Production's state, then the working tree**: on the VM with `daemon.json` as at `220bbb5`, no
  slice, no swap, and `hello` in `system.slice`, `install` ran the same three steps in that order;
  Docker's restart brought `hello` and `int_traefik` back in `shepherd.slice`, and the doctor was
  all well. A re-run ran none of the three.
- **A build** of `hello` ran in the slice, passed in 47 s, and the container it deployed ran there
  too.
- **No swap under the slice**: its `memory.swap.max` read 0 after a `daemon-reload`, and a
  `tail /dev/zero` under `-m 128m` alone was killed in 0.7 s with no swap. Outside the slice the
  same filled its 128 MB of swap first, 2.4 s.
- **A reboot**: swap on from `/etc/fstab`, the slice at 0, both containers in it, the doctor all
  well.
- **The doctor's failures**: a container started with `--cgroup-parent system.slice` failed
  "outside shepherd.slice …", named; the slice set to `MemorySwapMax=1M` failed
  "… memory.swap.max is 1048576, not 0 …".
- **`uninstall`** left no swap, no file, no fstab line and no slice unit. The first one left the
  empty slice active, its cgroup with it, hence its `systemctl stop`; the second left none.
- **v-herd.app, 2026-12-04**, level 4: `./install-box ssh root@v-herd.app` at `2c89ea5`, no build
  under way or queued. `install` ran the same three steps in that order; after Docker's restart
  the doctor was all well, "19 running, all in shepherd.slice", swap 0 of 4095 MB used, and all 18
  apps answered through Traefik.
- **It does not prove**: the box under real memory pressure, the admin's cold pages swapped out;
  whether 4 GB fits, which only the box's use over weeks shows.

### data-volume — a project's `/data` through a rebuild, a restart and a reboot, then deleted

**Run 2026-12-17**, on the 8 GB VM reset to `fresh`, at `608b550` with the change uncommitted:
`testbed/testbed install`, then `data` and `other`, two copies of `testbed/hello-maven` from
`git daemon`, `data` registered with `"dataVolume": true` and `DATA_DIR=/data`. The app appends a
line to `$DATA_DIR/starts` at every start, failing where it can't, and its page reads `starts=N`.
What Docker did is research: `R_named_volume`.

- **The first build**: `data` answered `starts=1`. `data-data` held `starts`, the volume's root
  herokuishuser's, 32767, 0755, and the file too; no container was left from the chown. `other`
  answered `starts=unset`: no mount, no `/data`.
- **Kept**: a commit and its build, `starts=2`; a runtime variable changed through `shepherd-cli
  show`, `jq` and `update`, a restart with no build, `starts=3`; a reboot of the VM, `starts=4`.
  `shepherd-clearcache` removed both `cache-` volumes and left `data-data`.
- **Deleted**: the tick cleared through the same recipe, `DATA_DIR` with it, restarted the app with
  no mount and left no `data-data`. Ticked again, the app started on an empty volume, `starts=1`; a
  restart of `other` left it alone; `shepherd-cli delete` removed it. `data` registered again under
  the same id started on an empty one, `starts=1`, and the doctor was all well.
- **`uninstall`**, with `data` ticked and built, left no volume.
- **The reboot took ten minutes**: shutdown waited on `unattended-upgrades.service`, finishing its
  first run on the fresh box, not on Docker or the admin.
- **It does not prove**: the tick cleared on an app that isn't running, which builds first; the web
  admin's tick box, which `EditProjectRouteTest` drives; an app filling the disk.

### disk-caps — the root's project quota in two reboots, and each project's `/data`, build cache and writable layer capped

**Run 2026-12-17**, on the 8 GB VM reset to `fresh`, at `1e9845a` with the change uncommitted:
`testbed/testbed install`, which reboots the VM and runs the installer again while it asks; then
`hello`, `testbed/hello-maven` from `git daemon`, `/data` ticked. What ext4, containerd and Docker did
is research: `R_disk_quota`.

- **Found, and fixed before the run**: the first attempt made the dracut module, then said the
  initramfs lacked its hook and asked for no reboot. `grep -q` quit at the match, `lsinitrd` died of
  SIGPIPE, and `pipefail` failed the test; the new pipelines' `grep`s read to the end now.
- **The two reboots**: the first install added the module and asked for a reboot, "(1 of 2)", the
  doctor all well with the caps at `--`. After it the root had `project` and `quota`; the second
  install removed the module, put `prjquota` on the root's fstab line and asked again, "(2 of 2)".
  After the second reboot the doctor read "the root's project quota enforced". Run once more, the
  installer changed nothing and asked for nothing.
- **Capped**: hello's first build logged "its cache capped at 3 GB"; `shepherd-quota check` read the
  cache at 3072 MB, 33 MB used, and the layer and `/data` at 1024 MB each; the doctor all well.
  `docker system df -v` listed both volumes.
- **A raise, with no restart**: `dataVolumeMb` and `writableLayerMb` set to 2048 in `config.json` and
  the admin restarted, hello's container kept its ID, and both read 2048 MB.
- **An app never capped**, its snapshot's project cleared by hand: the doctor failed naming it, and the
  admin's restart restarted it, capped at 2048 MB, "restarting it, to cap its disk"; the doctor all
  well again.
- **A cache over its cap**: at `buildCacheMb` 20, the cache removed, the build failed, Maven's "Could
  not transfer artifact … Disk quota exceeded"; at 3072 again, the cache removed, it passed.
- **At the edges**, in plain containers after the uninstall, the root still enforcing: a layer and a
  `/data` capped at 200 MB stopped a direct write at 199 MB, "Disk quota exceeded", and a layer raised
  to 400 MB took 301 MB at once, the container running on.
- **Found, not the caps'**: a buffered `dd` of 1.1 GB in hello, `-m 256m`, filled its memory with page
  cache before a cap, and the OOM killer took the JVM, Docker restarting the app; an uncapped 256 MB
  container died the same way at 673 MB (`R_swap`).
- **`uninstall`** left the root's fstab line without `prjquota`, no dracut module and no volume; the
  root kept `project` and `quota`.
- **v-herd.app, 2026-12-17**, level 4, at `bce41d3`, no build under way or queued:
  `./install-box ssh root@v-herd.app`, a reboot, `./install-box` again, a reboot. Both kernels'
  initramfs held the hook; the first reboot, 32 s, also took the box from kernel 7.0.0-44 to the
  7.0.0-48 an upgrade had left pending, and the hook's `tune2fs` exited 0. The second install put
  `prjquota` on the root's fstab line and left the curtin comment above it alone. After the second
  reboot, 22 s, the admin restarted all 23 apps, capped, and the doctor was all well, "each running
  app capped: 23".
- **Found on v-herd.app: those restarts lost what two apps kept in their writable layers**, as any
  deploy does: vaadin-prototypr's workspace in `/app/workspace`, written since its build of
  2026-12-11, and security-status's H2 drafts in `/app/.security-status`, since its build that
  morning. Neither had ticked `/data`, and no old snapshot folder held them (`D_disk_quota`).
- **It does not prove**: a box whose root isn't ext or whose initramfs isn't dracut's, where the
  installer says so and caps nothing.
