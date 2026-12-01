# One script that upgrades the box, and a doctor that checks it

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/safe-box-upgrade.md`; its shape was agreed
with the owner the same day. Not built: today it is a procedure in `README.md` → *Maintenance*:
shut the builds down from the admin, wait, `apt` upgrade, reboot. The point of a script is that the
waiting and the ordering are written down once rather than remembered, and on v-herd-next there is
more to upgrade than apt reaches.

## Agreed, 2026-12-01

- **One script, `shepherd-upgrade`** (the name is not settled), **run by the weekly cron** and by
  the operator at will, so that Jenkins and its plugins stay current with nobody at the keyboard
  (the owner, 2026-12-01; `D_docker_traefik`):
  1. Jenkins' quiet-down, then a wait until no build runs.
  2. `apt full-upgrade`, without prompts; `docker.io` moves with it.
  3. The admin plane's images: Traefik's pinned tag pulled; `docker compose build --pull` rebuilds
     Jenkins' image on upstream's `lts-jdk21` with the newest of each plugin in `plugins.txt`
     (`architecture.md` → `int_jenkins`), and the admin's on a freshly pulled JRE (`D_java_admin`). A failed build
     stops the script with nothing recreated. Then Jenkins is stopped and `jenkins_home/plugins`
     emptied, so that its start copies in the image's plugins and only those; a plugin dropped from
     the list would otherwise stay, never upgraded again (`R_jenkins_image`). Emptying it under a
     running Jenkins would pull its loaded plugins from under it. Last, `docker compose up -d`, which
     starts Jenkins and recreates what changed. Traefik on the host's network loses nothing in a
     recreate (`D_network_per_project`). `shepherd-runtime` rebuilds too, on a freshly pulled
     `heroku/heroku:24`; the apps move onto it only at their next build (`D_buildpack`), so an OS
     fix under an app waits for its build like a JDK fix does.
  4. A reboot if `/var/run/reboot-required` exists (`Q_reboot`); without one, the quiet-down is
     cancelled.
  5. The doctor.
- **Docker handles every restart, and the script does nothing special about it** (the owner): no
  `live-restore`, no stopping the apps first and starting them after. An upgraded daemon stops every
  container gracefully and starts the `restart: always` ones again, and so does a reboot. Live
  restore covers patch releases of the daemon only (`R_processes`), which Ubuntu's `docker.io` does
  not keep to within a release **[unverified]**, and a kernel update reboots anyway. Accepted: an
  upgrade bringing both a new daemon and a new kernel restarts every app twice within minutes.
- **unattended-upgrades stays as Ubuntu ships it, `docker.io` included.** A daemon restart
  mid-build kills the build before its `docker commit` **[inferred]**, so the app keeps its old
  image and the build reads failed until the next commit or a *Build* click. The same holds for
  `needrestart` restarting the daemon. The script's quiet-down spares a build, it doesn't protect
  an app.
- **The doctor, `shepherd-doctor`** (the name is not settled): read-only and safe at any hour; the
  last step of `install` and of the upgrade; exits non-zero naming what is wrong. It checks:
  `int_traefik`, `int_jenkins` and `int_shepherd` running; every descriptor with its network and a
  running `shepherd_<id>`, unless it has never built; every running app answering through Traefik
  on its vhost, neither 502 nor a timeout; Jenkins out of quiet-down; on an https box, the wildcard
  certificate's days left.
- **Recovery is running `install` again**, which converges a live box rather than overwriting it
  (`v-herd-next.md` → *The design still to build*), and ends with the doctor.

## What is already known

- **Quiescing is Jenkins' quiet-down**: `shepherd-cli shutdown` and the web admin's *Shutdown*
  button both call it. **But `shutdown` waits on the wrong thing** **[unverified, read from the
  code]**: it loops until the build *queue* is empty. Under quiet-down Jenkins starts nothing from
  the queue, so a queued build keeps it waiting for ever; and the running build is not in the queue,
  so an empty queue lets it return mid-build. It should wait until `getCurrentlyBeingBuilt()` is
  empty. Fix that before the script relies on it.
- **Leaving quiet-down**: `SimpleJenkinsClient.cancelQuietDown` exists, no CLI verb calls it. After a
  reboot Jenkins starts without it **[unverified]**; after an upgrade with no reboot, the script has
  to cancel it.
- **A reboot brings everything back**: the apps by `--restart always`, Traefik, Jenkins and the
  admin by `restart: always` in `docker-compose.yaml`.
- **The apps' JDKs are out of apt's reach.** Each app carries the JDK its buildpack installed at
  build time (`R_herokuish`), and Jenkins rebuilds only on a new commit, so a JDK fix such as
  Java4Shell's reaches an app only when its repo moves, or when someone rebuilds it. A "rebuild
  everything" verb is one build at a time across every project: hours.

## Open

- **`Q_reboot`**: reboot by itself when `/var/run/reboot-required` exists, or report it and leave the
  reboot to the operator? Under the weekly cron there is nobody to leave it to.
- **`Q_upgrade_report`**: who hears of a cron run whose doctor fails, a plugin update that broke
  Jenkins among them? Today nobody; mail is `build-failure-notifications.md`'s.
- **`Q_rebuild_all`**: does the script offer to rebuild every app after a JDK fix, or is that a
  separate verb, or nothing?

## Testbed check, when it lands

A box with two apps and a build running: the script waits for the build, upgrades, recreates
Traefik and Jenkins, reboots if asked; every app answers again and the doctor passes. Jenkins comes
back with the plugins `plugins.txt` names and their dependencies, and none other: a plugin dropped
from the list is gone. A plugin whose newest version needs a newer core than the image's shows
whether `jenkins-plugin-cli` fails the build or picks an older version (`R_jenkins_image`). The doctor
fails, naming the app, when one app's container is stopped by hand.
