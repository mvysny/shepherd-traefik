# Jenkins builds the slug on rootless podman, inside its own container

Opened 2026-12-02, the owner thinking out loud: install podman into `shepherd-jenkins`, build the
slug there, and take the Docker socket and the host's `docker` CLI away from `int_jenkins`. A
sibling of `admin-plane-on-the-host.md`, which wants the same thing by moving Jenkins out of Docker.
Spiked on the testbed the same day (`testing.md` → *nested-podman*, `R_nested_podman`): it works,
at a price. Not decided.

## The point

The same as the host idea's: a hole in Jenkins drops from root on the box (the socket) to "can
replace any app's code" (the handoff below). What this one keeps that the host idea loses:

- **Jenkins stays the image it is**: `installer/jenkins/`, upstream's `lts-jdk21`, `jenkins-plugin-cli`,
  `casc.yaml`. `Q_jenkins_source`, the question the host idea says decides whether it lives (a
  third-party apt repo or a bare `.war` on the host), does not arise.
- **`RealJenkinsTest` keeps testing what the box runs.**
- **`admin.int`, `int_jenkins` and the naming contract stay**; no systemd units, no service users,
  no `loginctl enable-linger`, no file-provider route for the admin.
- `docker compose build --pull jenkins` stays the upgrade path (`safe-box-upgrade.md`), and podman
  comes from Debian's archive inside the image, so it is upgraded with it.

**Jenkins clones and builds the slug; the admin deploys it**: decided, and landed on today's
Docker build (`D_deploy_endpoint`).

## What `int_jenkins` needs instead of the socket (measured)

None of `--privileged` or an added capability. Four relaxations, each one needed
(`R_nested_podman`):

- `security_opt: seccomp=unconfined`: Docker's default profile refuses the user namespace.
- `security_opt: apparmor=shepherd-jenkins`, a profile `install` loads on the host:
  `flags=(unconfined)` with `userns,`, the shape of Ubuntu's own `podman` profile. `docker-default`
  refuses podman's overlay mount; plain `unconfined` worked only while Ubuntu's path-attached
  `podman` and `crun` profiles reached into the container, which on one boot they didn't.
- `security_opt: systempaths=unconfined`: Docker's masked `/proc` stops crun mounting the build's
  own.
- `devices: /dev/net/tun`, for pasta.
- **In the image**: `podman`, `uidmap`, `passt` from Debian 13; `newuidmap` and `newgidmap` with
  file capabilities instead of setuid (`libcap2-bin` for `setcap`); a subuid and subgid range for
  `jenkins`; `containers.conf` with `cgroup_manager = "cgroupfs"`, `events_logger = "file"`, and
  pasta's `--map-guest-addr none`. **Not** `fuse-overlayfs`: native overlay works, and without the
  fallback a broken mount fails loudly rather than flipping storage for good.

**What is left of the container's confinement**: uid 1000, Docker's dropped capabilities (no
`CAP_SYS_ADMIN`), its namespaces, and no socket. A build that escapes its podman container lands as
uid 1000 in `int_jenkins`; out of there takes a kernel bug, most likely in user namespaces. That is
the exposure the host idea accepts too: a host service has no seccomp filter either, and rootless
podman on the host uses the same user namespaces.

## What it costs (measured)

- **The build's own cap is gone, silently.** `/sys/fs/cgroup` is read-only in `int_jenkins`, so
  podman ignores `--memory` and `--cpus` without a word. The cap moves to `int_jenkins` as a whole:
  see *The build quota*. An overrun's OOM kill took the build, not Jenkins, and both engines
  reported `OOMKilled`; the build runs with `--oom-score-adj 1000`, so it goes first even when its
  biggest process is smaller than Jenkins' JVM **[the kill order under it untested]**.
- **The build reaches `admin.int`.** Its traffic leaves through Jenkins' network namespace, so it
  reaches the admin's 8080 by name; today's build, on the default bridge, reaches nothing there.
  Jenkins' own 8080 is reachable through pasta's guest mapping until `--map-guest-addr none` turns
  it off. What it buys a hostile build: the admin's UI, public through Traefik anyway, and the
  deploy endpoint, which wants a token the build never sees.
- **Two container engines on one box**: the herokuish image in podman's store for builds and in
  Docker's for `shepherd-runtime`; `cache-<id>` a podman volume under `/var/opt/shepherd/jenkins_home`;
  `shepherd-clearcache` prunes both, the podman side through `docker exec -u jenkins int_jenkins`.
- **The herokuish pin moves to a file read**: no `docker image inspect shepherd-runtime` from
  Jenkins, so `shepherd-build` reads `ARG HEROKUISH` from `runtime/Dockerfile`, and podman pulls it.
- **An AppArmor profile on the host**, which `install` loads and `uninstall` removes.
- **Speed**: about the same. `hello-maven` cold in 50 s nested against 43 s under Docker, warm in 21 s.

## The caches

Unchanged in what they are: one per project, named `cache-<id>` by the platform, mounted at
`/tmp/cache`, never named by the repo, so `D_buildpack`'s isolation holds. They become podman
volumes instead of Docker's, and they persist across builds: the warm rebuild took 21 s against
50 s cold.

- **Where: `/var/opt/shepherd/podman`** (the owner, 2026-12-02), podman's whole store, mounted
  into `int_jenkins` and named as its root in `storage.conf`: the caches at
  `volumes/cache-<id>/_data`, beside the herokuish image's 1.06 GB. Not podman's default, a
  dot-directory in Jenkins' home, where an operator's `du` would not look for a gigabyte image and
  every project's cache. Files are owned by uid 132766 (`herokuishuser` through `jenkins`' subuid
  range), so Jenkins can't `rm` them, root on the host can, and `podman volume rm` can
  (`R_nested_podman`). One more mount, and one more folder for `install` and `uninstall`.
- **The weekly purge** keeps its shape, one level in: `shepherd-clearcache` runs `docker exec -u
  jenkins int_jenkins podman volume ls` and `podman volume rm` for each `cache-`, and podman refuses
  a volume in use as Docker does, so "kept: in use" carries over. A `podman image prune` beside it
  drops a herokuish image the pin moved off.
- **`uninstall`** loses its `docker volume rm cache-*` loop: the caches go with `/var/opt/shepherd`.

## The build quota

**One static build quota for every project, in `config.json`** (the owner, 2026-12-02), landed
first on today's Docker build: `buildResources`, 4096 MB and 4 CPUs as `install` writes it,
which `shepherd-build` asks the admin for at each build (`D_quota`). The owner accepts the OOM
catch below for now: a kill that takes Jenkins leaves the box with no builds until it restarts.
Under podman, what changes:

- **Docker enforces it on `int_jenkins` as a whole**, since podman can't from inside. The number is
  what Jenkins and its one build use together: Jenkins' JVM sat at 280 MB, so a build gets about
  3.7 GB of the 4096.
- **The admin applies it**, `docker update --memory X --memory-swap X --cpus Y int_jenkins`, when
  the build's first step calls `/jenkins/build-limits`, which today only answers the numbers.
  Not once at the admin's start: `docker compose up -d` after `docker compose build --pull jenkins`
  recreates `int_jenkins` uncapped while the admin keeps running. Not in `docker-compose.yaml`:
  Compose can't read `config.json`, and a copy in `.env` would be the fact in two places. A live
  container's cap moving under it **[untested]**.
- **The CPU clamp moves with it**: `shepherd-build` clamps to the host's CPUs today, since Docker
  refuses a `--cpus` above them; the admin would clamp before its `docker update`.
- **`concurrentJenkinsBuilders` goes**: with every build under one container's cap, two builds would
  share it rather than get one each.
- Not podman's own caps: they need a cgroup subtree writable by `jenkins` that holds Jenkins'
  processes too (cgroup v2 moves a process only for a writer of both cgroups' common ancestor,
  within its cgroup namespace) **[src, untested]**: a hand-made delegation fighting Docker's and
  systemd's ownership of the tree, or `--privileged`, or Sysbox, a runtime from outside Ubuntu's
  archive.

## The slug's road

**The handover landed first on today's Docker build** (2026-12-02, `D_deploy_endpoint`): the
build step uploads the slug to the admin's `/jenkins/projects/<id>/slug` with a token, through a
file, and the admin unpacks `app/` onto `shepherd-runtime`, commits and restarts; it reads its caps
from `/jenkins/build-limits`. Jenkins no longer calls into the admin's container. Under podman, what
changes:

- **The slug is made inside the build container**: `bash -c 'tar -xi -C /tmp && /build >&2 && tar
  -c -C / app'`, the build log on stderr, the slug on stdout into the file, its owners
  `herokuishuser` because the tar is made inside the container (rootless `podman cp` would write
  `0/0`), in place of today's `docker cp`. Spiked end to end, with the admin's half run by hand.
- **The token starts to matter against the build itself**, which reaches `admin.int` from Jenkins'
  network namespace (*What it costs*); today's build, on the default bridge, doesn't.

## Open questions

- `Q_narrower_profiles`: an AppArmor profile that confines (docker-default plus `userns,` and the
  mounts podman needs) and a seccomp profile that is Docker's default plus namespace creation,
  rather than two `unconfined`s. Worth a spike only if the idea is taken.
- `Q_rootless_build` from the host idea is answered for herokuish's Java buildpack; a Gradle and a
  Vaadin build are still to run, under a real Jenkins job.

## On graduation

If taken: `D_docker_traefik` (the socket cost resolved), `D_buildpack` (where the build runs, the
slug made inside it), `D_quota` (what the cap covers), `D_deploy_endpoint` (the token against the
build), `architecture.md`'s inventory and flows.
`R_nested_podman` and `testing.md`'s *nested-podman* are already where they belong. The host idea
loses its point once this lands, so it is deleted with a why-not, or the other way round.
