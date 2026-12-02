# Jenkins and the admin on the host, building on rootless podman

Opened 2026-12-02, the owner thinking out loud: take `int_shepherd` and `int_jenkins` out of Docker
and run them as systemd units, each under its own user, with Jenkins building on podman. Docker
would then hold only Traefik and the apps. Not decided; nothing spiked yet.

## The point: Jenkins loses the Docker socket

Getting rid of the mounts is a side effect. The real gain is the open item in `D_docker_traefik`'s
cost: "the one isolation that makes a hole in Jenkins less than root, at the price of redesigning
the build step". This is that redesign:

- **A hole in Jenkins drops from root on the box to "can replace any app's code"**: it can deploy a
  slug for any id (see the handoff below), and nothing more.
- **A build that escapes its container lands as the `jenkins` user**, not as root, since rootless
  podman's container root is the unprivileged user that started it.
- **The admin's own user buys nothing**: membership of the `docker` group is root on the box. Only
  Jenkins gains real isolation from having its own user.

## The slug handoff

Today `shepherd-build` builds and promotes the slug in one script, holding the Docker socket the
whole time (`architecture.md` → *Flows*, step 3). Split at the slug, as Heroku splits compiling a
slug from releasing it:

```
jenkins  (rootless podman): build container runs  tar -xi -C /tmp && /build >&2 && tar -c -C / app
                            stdin = source + env dir, stderr = build log, stdout = slug.tar
                            sudo -u shepherd shepherd-deploy <id> < slug.tar
shepherd (docker group):    docker run -i --user root shepherd-runtime tar -x -C / app
                            docker commit → shepherd/<id>; shepherd-cli restart -p <id>
```

- **The tar must be made inside the build container.** Rootless `podman cp ctr:/app -` writes
  every owner as `0/0`; a `tar -c` run inside the container keeps `32767/32767`. Losing
  `herokuishuser` makes `/start` exit 8 (`R_run_image`). (Dev box, ubuntu:26.04 image, 2026-12-02.)
  An alternative: `shepherd-deploy` runs `chown -R herokuishuser: /app` before the commit, so the
  owners in the tar stop mattering and `podman cp` would do too.
- **`shepherd-deploy` stays Bash**, the `docker run` and `docker commit` lines moved from
  `shepherd-build`; the Kotlin doesn't change.
- **The slug is now bytes Jenkins crafted**, where today Docker writes the tar from the container's
  filesystem. It is unpacked as root, but inside a container from `shepherd-runtime`, never on the
  host. Extracting only `app/` members keeps a crafted slug from replacing `/start` or `setuidgid`;
  GNU tar strips a leading `/`, refuses `..`, and delays symlinks it extracts **[inferred]**.
- `D_buildpack` rejected herokuish's `slug generate` / `slug import` as "the same move in more
  commands". It gains a reason now: the slug crosses a privilege boundary.

## The two move together

If only Jenkins leaves, the containerised admin needs a road to Jenkins on the host: Jenkins on the
bridge gateway, or `host.docker.internal`. That is `D_java_admin`'s "Jenkins published on a host
port" in reverse. If both leave, they talk over `127.0.0.1` and `admin.int` disappears. Of
`D_java_admin`'s reasons against running the admin on the host, what stays is:

- **A second way for Traefik to route**: a file-provider route to the admin on `127.0.0.1`, one
  static file, beside the Docker provider. Traefik itself stays in Docker: it reads the socket
  anyway, and it is not in 26.04's archive.
- **A unit, a user, a JRE and a folder** for `install` and `uninstall` to keep symmetric, now twice.

## What goes away

- `/usr/bin/docker` mounted into two containers, `DOCKER_GID` in `.env`, `group_add`.
- `/opt/shepherd-traefik` mounted into Jenkins at the host's path.
- The `installer/shepherd-cli` wrapper's `docker exec`, its TTY juggling, and `-f -` over stdin:
  the CLI reads the host's files again. The operator's wrapper shrinks to `runuser -u shepherd`,
  so files under `/var/opt/shepherd/admin` aren't written as root.
- `admin.int`, `int_jenkins`, `int_shepherd`: the naming contract in `AGENTS.md` shrinks to the
  per-project names.
- **Stale JREs.** `openjdk-21-jre-headless` (and 25) is in 26.04's archive, so unattended-upgrades
  patches both JVMs. That removes `D_java_admin`'s "its JDK is as fresh as the last redeploy" and
  `D_docker_traefik`'s "a fix to the git, curl or JDK inside reaches the box when upstream publishes
  an image".
- The repo-root `Dockerfile`: a redeploy of the admin is a copied `installDist` and a
  `systemctl restart`.
- **Rootless is required, not just nicer**: pasta networking runs in userspace and writes no
  nftables rules, where rootful podman's netavark does, which would break the no-firewall invariant
  (`D_hosting_firewall`) **[unverified: `nft list ruleset` before and after a build]**.

## What it costs

- **Two container engines on one box.** `cache-<id>` becomes a podman volume under Jenkins' home;
  `shepherd-clearcache` prunes both stores; the herokuish image lives in podman's store for builds
  and in Docker's for `shepherd-runtime`'s `COPY --from`.
- **The herokuish pin moves to a file read.** `shepherd-build` can't run `docker image inspect
  shepherd-runtime` for its label any more, so it reads the `ARG HEROKUISH` line from
  `runtime/Dockerfile`. The pin still lives in one place.
- **Rootless setup for a system user**: subuid and subgid ranges (`useradd --system` allocates none
  **[unverified]**), `loginctl enable-linger jenkins`, and `XDG_RUNTIME_DIR` in Jenkins' unit, so
  podman finds a systemd user instance to put the build's cgroup under. 26.04's `user@.service`
  delegates `cpu memory pids` (dev box, 2026-12-02), so `--memory` and `--cpus` can apply.
- **Ports**: both JVMs default to 8080; each binds `127.0.0.1` on a port of its own.
- **`safe-box-upgrade.md` changes shape**: no `docker compose build --pull jenkins`; Jenkins core
  through apt or a new `.war`, plugins through the plugin tool, the JREs through apt.
- **`RealJenkinsTest`** builds `installer/jenkins/` as an image; with no image on the box, the test
  would exercise a packaging the box doesn't run.

## Open questions

- `Q_jenkins_source`: Jenkins is not in Ubuntu's archive (`apt-cache policy jenkins`: no
  candidate, 2026-12-02). On the host it comes from pkg.jenkins.io's apt repo (a third-party apt
  source, with a unit file and a `jenkins` user) or as the `.war`. Either way plugins need
  `jenkins-plugin-cli`, a jar from GitHub releases, which the image bundles today (`R_jenkins_image`).
  Same publisher as the image, but a new channel onto the host: the owner's call. This is the
  question that decides whether the idea lives.
- `Q_rootless_build`: does herokuish's `/build` run under rootless podman? It chowns, and drops to
  `herokuishuser` with `setuidgid`. Is the 3 GB cap applied (`D_quota` budgets it), and is
  `.State.OOMKilled` reported, for a lingering service user started from a system unit? A testbed
  spike.
- `Q_slug_handoff`: a sudoers line letting `jenkins` run exactly `shepherd-deploy` as `shepherd`
  (lean), a drop folder watched by a systemd path unit, or a localhost endpoint on the admin. The
  sudoers line is one file and keeps the call synchronous, so the Jenkins build fails when the
  deploy does.
- `Q_owners`: tar made inside the build container, or a `chown -R` on the deploy side? The chown is
  more robust against how the slug was made; the in-container tar keeps the deploy side a pure
  unpack.

## Not this idea

- **Apps on podman too, Docker gone.** Rootless app networks live in a network namespace Traefik on
  the host can't reach, so every app would need a published port; rootful podman writes nftables
  and has no daemon to restart containers (quadlets instead). A different idea.
- **Jenkins in its container, building with podman inside**: `podman-in-jenkins.md`, which sidesteps
  `Q_jenkins_source`.

## On graduation

`D_docker_traefik` (the socket cost resolved), `D_java_admin` (its "why not on the host" paragraph
reversed), `D_buildpack` (the slug move and the `slug import` rejection), `D_single_operator`
(emergency path through `systemctl`, Jenkins' password file), `D_admin_state` (the folder owned by
`shepherd`), a new `R_` for rootless podman as measured, `architecture.md`'s inventory and flows,
`AGENTS.md`'s naming contract and module map, `testing.md` for the spike.
