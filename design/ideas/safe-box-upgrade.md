# One script that upgrades the box

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/safe-box-upgrade.md`; its shape was agreed
with the owner the same day. Not built: today it is a procedure in `README.md` → *Maintenance*:
shut the builds down from the admin, wait, `apt` upgrade, reboot. The point of a script is that the
waiting and the ordering are written down once rather than remembered, and on v-herd-next there is
more to upgrade than apt reaches.

## Agreed, 2026-12-01

Rewritten 2026-12-03 for the admin's own builder (`D_own_builder`), which replaced Jenkins and its
plugins, the upgrade this script was first for.

- **One script, `shepherd-upgrade`** (the name is not settled), **run by the weekly cron** and by
  the operator at will, so that the box stays current with nobody at the keyboard (the owner,
  2026-12-01; `D_docker_traefik`):
  1. `shepherd-cli shutdown`, which returns once no build runs.
  2. `apt full-upgrade`, without prompts; `docker.io` moves with it, and so do the admin's JRE, git
     and ssh (`D_admin_on_host`).
  3. Traefik's pinned tag pulled, and `shepherd-runtime` rebuilt on a freshly pulled
     `heroku/heroku:24`; `docker compose up -d` recreates what changed. Traefik on the host's network
     loses nothing in a recreate (`D_network_per_project`). The apps move onto the new runtime image
     only at their next build (`D_buildpack`), so an OS fix under an app waits for its build like a
     JDK fix does.
  4. A reboot if `/var/run/reboot-required` exists (`Q_reboot`); without one,
     `systemctl restart shepherd-admin`, which ends the shutdown and puts the admin on the new JRE.
  5. `shepherd-doctor` (`D_doctor`), once the apps have had time to start after a reboot.
- **Docker handles every restart, and the script does nothing special about it** (the owner): no
  `live-restore`, no stopping the apps first and starting them after. An upgraded daemon stops every
  container gracefully and starts the `restart: always` ones again, and so does a reboot. Live
  restore covers patch releases of the daemon only (`R_processes`), which Ubuntu's `docker.io` does
  not keep to within a release **[unverified]**, and a kernel update reboots anyway. Accepted: an
  upgrade bringing both a new daemon and a new kernel restarts every app twice within minutes.
- **unattended-upgrades stays as Ubuntu ships it, `docker.io` and the JRE included.** A daemon
  restart mid-build fails the build, whose `docker run` loses its daemon **[inferred]**, so the app
  keeps its old image and the build reads failed until the next commit or a *Build* click. A
  `needrestart` restarting the admin, should it, aborts the build under way, and the next poll
  builds it again (`D_own_builder`). The script's shutdown spares a build, it doesn't protect an
  app.
- **The doctor is built**: `prod-box/shepherd-doctor`, read-only, run last by `install-box`
  (`D_doctor`).
- **Recovery is running `install-box` again**, which converges a live box rather than overwriting
  it (`v-herd-next.md` → *The design still to build*), and ends with the doctor.

## What is already known

- **Quiescing is the admin's shutdown**: `shepherd-cli shutdown` and the web admin's *Shutdown*
  button let no further build start; `shutdown` returns once no build runs, so the script can wait
  on it (`testing.md` → *control-api*). It lives in the admin's memory, so a restart of the admin,
  or a reboot, ends it, and the doctor fails a box whose builds are shut down.
- **A reboot brings everything back**: the apps by `--restart always`, Traefik by `restart: always`
  in `docker-compose.yaml`, the admin by its enabled unit; run on the testbed, the doctor passing
  with every app answering (`testing.md` → *admin-on-host*).
- **The apps' JDKs are out of apt's reach.** Each app carries the JDK its buildpack installed at
  build time (`R_herokuish`), and the poll rebuilds only on a new commit, so a JDK fix such as
  Java4Shell's reaches an app only when its repo moves, or when someone rebuilds it. A "rebuild
  everything" verb is one build at a time across every project: hours.

## Open

- **`Q_reboot`**: reboot by itself when `/var/run/reboot-required` exists, or report it and leave the
  reboot to the operator? Under the weekly cron there is nobody to leave it to.
- **`Q_upgrade_report`**: who hears of a cron run whose doctor fails, an upgrade that broke the
  admin among them? Today nobody; mail is `build-failure-notifications.md`'s.
- **`Q_rebuild_all`**: does the script offer to rebuild every app after a JDK fix, or is that a
  separate verb, or nothing?

## Testbed check, when it lands

A box with two apps and a build running: the script waits for the build, upgrades, recreates
Traefik, rebuilds the runtime image, restarts the admin or reboots if asked; every app answers again
and the doctor passes.
