# A maintenance script for a safe upgrade of the box

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/safe-box-upgrade.md`. **For later**, after
go-live.

Today it is a procedure in `README.md` → *Maintenance*: shut the builds down from the admin, wait,
`apt` upgrade, reboot. v-herd's invariant for v-herd.eu says the same: quiesce Jenkins before a
reboot or an `apt upgrade`, or a build killed halfway leaves a half-deployed app. The point of a
script is that the waiting and the ordering are written down once rather than remembered, and on
v-herd-next there is more to upgrade than apt reaches.

## What is already known

- **Quiescing is Jenkins' quiet-down**: `shepherd-cli shutdown` and the web admin's *Shutdown*
  button both call it. **But `shutdown` waits on the wrong thing** **[unverified, read from the
  code]**: it loops until the build *queue* is empty. Under quiet-down Jenkins starts nothing from
  the queue, so a queued build keeps it waiting for ever; and the running build is not in the queue,
  so an empty queue lets it return mid-build. It should wait until `getCurrentlyBeingBuilt()` is
  empty. Fix that before a script relies on it.
- **Leaving quiet-down**: `SimpleJenkinsClient.cancelQuietDown` exists, no CLI verb calls it. After a
  reboot Jenkins starts without it **[unverified]**; after an upgrade with no reboot, the script has
  to cancel it.
- **Docker is Ubuntu's `docker.io`**, so `apt` moves it. The installer's `daemon.json` doesn't set
  `live-restore`, so a daemon upgrade restarts every container: the apps come back by `--restart
  always`, Traefik keeps its per-app networks because a restart is not a recreate **[unverified for
  a daemon restart]**, and a running build container dies.
- **A reboot brings everything back**: the apps by `--restart always`, Traefik, Jenkins and the
  admin by `restart: always` in `docker-compose.yaml`.

## What apt does not reach

- **The admin plane's images**: `jenkins/jenkins:lts`, `traefik:v3.6`, the admin's own image; and
  the herokuish image, pinned by digest (`v-herd-next.md`). Pulling them is part of an upgrade, and
  **recreating Traefik drops its per-app networks** until `shepherd-traefik-connect-networks` runs
  (`Q_traefik_reattach`). Jenkins' own update cadence is `Q_jenkins_updates`.
- **The apps' JDKs.** Each app carries the JDK its buildpack installed at build time (`R_herokuish`),
  and Jenkins rebuilds only on a new commit, so a JDK fix such as Java4Shell's reaches an app only
  when its repo moves, or when someone rebuilds it. A "rebuild everything" verb is one build at a
  time across every project: hours.

## Open questions

- **`Q_unattended`**: Ubuntu applies security updates daily through `unattended-upgrades`, and
  `docker.io` gets security updates, so the daemon can restart at any hour, mid-build, with every
  app with it. Leave it on, blacklist `docker.io` and `containerd` from it and let the script move
  them, or turn it off and make the script the only path?
- **`Q_needrestart`**: Ubuntu's `needrestart` restarts services whose libraries changed. Does it
  restart `docker.service` or `containerd`, which its default configuration may exclude
  **[unverified]**? If the admin runs on the host (`Q_admin_where`), its unit is in reach too.
- **`Q_live_restore`**: turn on `live-restore` in the installer's `daemon.json`, so a daemon upgrade
  leaves the apps running (`R_processes`: verified on a daemon restart)? Whether a build container,
  attached to Jenkins' shell through `docker start -a`, survives it too is unknown.
- **`Q_reboot`**: reboot automatically when `/var/run/reboot-required` exists, or report it?
- **`Q_healthy`**: what counts as healthy again: every app answering on its vhost through Traefik,
  Jenkins up and out of quiet-down, the admin up?
- **`Q_rebuild_all`**: does the script offer to rebuild every app after a JDK fix, or is that a
  separate verb, or nothing?

## Testbed check, when it lands

A box with two apps and a build running: the script waits for the build, upgrades, reboots if
asked, and every app answers again with Traefik still on its network.
