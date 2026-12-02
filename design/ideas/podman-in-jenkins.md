# Jenkins builds the slug on rootless podman, inside its own container

Opened 2026-12-02, the owner thinking out loud: install podman into `shepherd-jenkins`, build the
slug there, and take the Docker socket and the host's `docker` CLI away from `int_jenkins`. A
sibling of `admin-plane-on-the-host.md`, which wants the same thing by moving Jenkins out of Docker.
Spiked on the testbed the same day (`testing.md` → *nested-podman*), then **built on the branch
`podman-in-jenkins` and run there end to end** (`testing.md` → *podman-build*, `R_nested_podman`):
it works, at the price below. The owner decides; graduation waits for that.

## The point

The same as the host idea's: a hole in Jenkins drops from root on the box (the socket) to "can
replace any app's code" (the deploy token). What this one keeps that the host idea loses:

- **Jenkins stays the image it is**: `installer/jenkins/`, upstream's `lts-jdk21`, `jenkins-plugin-cli`,
  `casc.yaml`. `Q_jenkins_source`, the question the host idea says decides whether it lives (a
  third-party apt repo or a bare `.war` on the host), does not arise.
- **`RealJenkinsTest` keeps testing what the box runs**: it builds the image, podman included, but
  runs no build in it.
- **`admin.int`, `int_jenkins` and the naming contract stay**; no systemd units, no service users,
  no `loginctl enable-linger`, no file-provider route for the admin.
- `docker compose build --pull jenkins` stays the upgrade path (`safe-box-upgrade.md`), and podman
  comes from Debian's archive inside the image, so it is upgraded with it.

## What the branch changes

- **`installer/jenkins/`**: the `Dockerfile` adds `podman`, `crun`, `uidmap`, `passt` and
  `libcap2-bin`, swaps the setuid bit on `newuidmap` and `newgidmap` for file capabilities, and
  gives `jenkins` the subuid and subgid range 100000–165535. `containers.conf`: `cgroupfs`,
  events to a file, pasta's `--map-guest-addr none`. `storage.conf`: the rootless store at
  `/var/opt/shepherd/podman`. `shepherd-jenkins.apparmor`: the profile, `flags=(unconfined)` with
  `userns,`, the shape of Ubuntu's own `podman`. No `fuse-overlayfs`: without the fallback a broken
  overlay mount fails loudly rather than flipping the store for good.
- **`docker-compose.yaml`**: Jenkins loses the socket, the `docker` binary and `group_add`, and gets
  `seccomp=unconfined`, `apparmor=shepherd-jenkins`, `systempaths=unconfined`, `/dev/net/tun`, the
  store's mount, and `XDG_RUNTIME_DIR` on a tmpfs. None of `--privileged` or an added capability.
- **`install`** loads the profile into `/etc/apparmor.d` and makes `/var/opt/shepherd/podman`; it no
  longer writes `.env` or pulls herokuish into Docker. **`uninstall`** unloads and deletes the
  profile, and loses its `cache-*` volume loop: the caches go with `/var/opt/shepherd`.
- **`shepherd-build`** builds on podman: the slug is a tar the build container writes on its stdout
  once `/build`, its log on stderr, is done; `--oom-score-adj 1000`; no `--memory` or `--cpus`;
  an OOM read off the cgroup's `oom_kill` count across the build.
- **The admin**: `POST /jenkins/projects/<id>/build` replaces `GET /jenkins/build-limits`. It caps
  `int_jenkins` with `docker update`, the CPUs clamped to the host's, and answers the caps, the
  deadline and the herokuish image, read off `shepherd-runtime`'s label
  (`ShepherdClient.startBuild`). A POST, since it changes the box; per project, so a deleted
  project's job fails before it builds.
- **`shepherd-clearcache`** keeps `docker system prune -f` and adds `podman system prune --all
  --volumes` through `docker exec -u jenkins int_jenkins`, skipped while Jenkins is down.
- **`runtime/Dockerfile`**: the pin is fully qualified, `docker.io/…`, since Debian's podman
  searches no registry for a short name.
- **`concurrentJenkinsBuilders` is gone from `config.json`** (the owner, 2026-12-02): with every
  build under one container's cap, two builds would split it rather than get one each. The quota
  counts the build cap once, and none with no project (`D_quota`). A box's existing `config.json`
  must lose the key, or the admin won't start.

Two departures from the plan above, both the agent's: **the pin comes from the admin, not a file
read**: the label is what `/start` on the runtime image really is, where `runtime/Dockerfile` can
run ahead of the image between a `git pull` and the next `install`. And **the endpoint moved and
became a POST**, for the reasons in its bullet.

## What it costs (measured)

- **Four relaxations of `int_jenkins`**, two of them `unconfined`. What is left of its confinement:
  uid 1000, Docker's dropped capabilities (no `CAP_SYS_ADMIN`), its namespaces, and no socket. A
  build that escapes its podman container lands as uid 1000 in `int_jenkins`; out of there takes a
  kernel bug, most likely in user namespaces. The host idea accepts the same: a host service has no
  seccomp filter either, and rootless podman on the host uses the same user namespaces.
- **The build's own cap is gone; Jenkins shares it.** `/sys/fs/cgroup` is read-only in
  `int_jenkins`, so podman ignores `--memory` and `--cpus`; Docker caps `int_jenkins` as a whole,
  so a build gets the 4096 MB less Jenkins' JVM, about 500 MB resident. The Vaadin build passed in
  it, reclaiming at the cap with no kill. An overrun's OOM kills take the build's processes, not
  Jenkins', even when each is smaller than Jenkins' JVM.
- **A recreated `int_jenkins` is uncapped until the next build starts**, which caps it before it
  builds anything.
- **podman's `OOMKilled` is useless here**: it reads the shared cgroup's count, so every build after
  the box's first OOM would claim one. `shepherd-build` counts the kills across the build instead.
- **The build reaches `admin.int`**: the admin's 8080 by name, and Traefik's insecure dashboard,
  which a public box drops (`install`'s step 2); not Jenkins' own 8080, nor any app. What it buys a
  hostile build: the admin's UI, public through Traefik anyway, and the deploy endpoint, which
  wants a token the build never sees.
- **Two container engines on one box**: the herokuish image in podman's store for builds, 1.06 GB,
  and in Docker's for `shepherd-runtime`'s build.
- **An AppArmor profile on the host**, which `install` loads and `uninstall` removes.
- **podman's run state must sit on a tmpfs**, or a reboot of the box stops every build: Docker
  restarts `int_jenkins` rather than recreating it, and podman refuses state from another boot.
- **Speed**: about the same. `hello-maven` 43 s warm and 97 s on a fresh box, the herokuish pull
  included (39 s by hand), against 34 s and 55 s under Docker (`testing.md` → *deploy-endpoint*); the Vaadin app
  3 min 59 s cold.

## Before graduation

- **Docs**: `D_docker_traefik` (the socket's cost resolved), `D_buildpack` (where the build runs,
  the slug made inside it, the pin from the admin), `D_quota` (what the cap covers, who applies
  it), `D_deploy_endpoint` (the new endpoint; the token against the build), `D_build_timeout` (the
  podman client), `architecture.md`'s inventory and flows (`int_jenkins` without the socket, the
  store, `build-limits`), `AGENTS.md`'s module map (`installer/jenkins/`'s new files), README's
  Jenkins upgrade note ("holds the Docker socket"), and `features-to-preserve.md`'s
  `F_build_mem_limit`, `F_housekeeping` and `F_uninstall`.
- **The host idea** loses its point once this lands: it is deleted with a why-not, or this one is.

## Open questions

- `Q_narrower_profiles`: an AppArmor profile that confines (docker-default plus `userns,` and the
  mounts podman needs) and a seccomp profile that is Docker's default plus namespace creation,
  rather than two `unconfined`s. Worth a spike only if the idea is taken.
