# One script that upgrades the box

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/safe-box-upgrade.md`; its shape was agreed
with the owner the same day. Not built: today it is a procedure in `docs/operate/maintenance.md` →
*The OS*: shut the builds down from the admin, wait, `apt` upgrade, reboot. The point of a script is
that the waiting and the ordering are written down once rather than remembered, and on v-herd-next
there is more to upgrade than apt reaches.

## Agreed, 2026-12-01

Rewritten 2026-12-03 for the admin's own builder (`D_own_builder`), which replaced Jenkins and its
plugins, the upgrade this script was first for; and again the same day, when the owner settled the
JRE, the reboot, the report and the rebuild.

- **One script, `shepherd-upgrade`** (the name is not settled), **run by the weekly cron** and by
  the operator at will, so that the box stays current with nobody at the keyboard (the owner,
  2026-12-01; `D_docker_traefik`):
  1. `shepherd-cli shutdown`, which returns once no build runs; then `systemctl stop
     shepherd-admin`, so that apt never replaces the JRE under a running admin.
  2. `apt full-upgrade`, without prompts; `docker.io` moves with it, and so do the admin's JRE, git
     and ssh (`D_admin_on_host`).
  3. Traefik's pinned tag pulled, and `shepherd-runtime` rebuilt on a freshly pulled
     `heroku/heroku:24`; `docker compose up -d` recreates what changed. Traefik on the host's network
     loses nothing in a recreate (`D_network_per_project`). The apps move onto the new runtime image
     only at their next build (`D_buildpack`), so an OS fix under an app waits for its build like a
     JDK fix does.
  4. `systemctl start shepherd-admin`, on the new JRE; the start also ends the shutdown, which lives
     in the admin's memory.
  5. If `/var/run/reboot-required` exists, the script says so, with the packages in
     `/var/run/reboot-required.pkgs`, and **leaves the reboot to the operator** (the owner,
     2026-12-03). Under the cron nobody reads that, but Ubuntu's login banner says it again at the
     operator's next SSH login, `update-notifier-common`'s `98-reboot-required` (on the dev box's
     26.04; on the box's cloud image **[unverified]**).
- **The JRE is never upgraded under the running admin** (the owner, 2026-12-03: "upgrading a jvm
  under a running process is not a good idea"). dpkg puts each new file in by renaming it over the
  old one, so what the JVM opened at start, `libjvm.so` and the `modules` image among them, stays
  the old release's, but what it opens later by path is the new one's: a native library loaded on
  first use, `libmanagement` say, and `cacerts`, `java.security`, `tzdb.dat`. A native library from
  another build than the running `libjvm` can fail to link or misbehave **[inferred]**. Hence step
  1's stop, and unattended-upgrades holding the JRE back.
- **unattended-upgrades stays as Ubuntu ships it, `docker.io` included, but leaves the JRE alone**:
  `openjdk-25-jre-headless` on its `Unattended-Upgrade::Package-Blacklist`, in an `apt.conf.d` file
  that `install` writes and `uninstall` removes, landing with the script, since until it runs nothing
  else upgrades the JRE. The cost: a JRE fix reaches the admin at the next weekly run, not the next
  morning. A daemon restart mid-build fails the build, whose `docker run` loses its daemon
  **[inferred]**, so the app keeps its old image and the build reads failed until the next commit or
  a *Build* click. A `needrestart` restarting the admin for a library it maps, libc say, should it,
  aborts the build under way, and the next poll builds it again (`D_own_builder`). The script's
  shutdown spares a build, it doesn't protect an app.
- **Docker handles every restart, and the script does nothing special about it** (the owner): no
  `live-restore`, no stopping the apps first and starting them after. An upgraded daemon stops every
  container gracefully and starts the `restart: always` ones again, and so does a reboot. Live
  restore covers patch releases of the daemon only (`R_processes`), which Ubuntu's `docker.io` does
  not keep to within a release **[unverified]**, and a kernel update reboots anyway. Accepted: an
  upgrade bringing both a new daemon and a new kernel restarts every app twice, the second time at
  the operator's reboot.
- **The doctor runs by hand, never under the cron** (the owner, 2026-12-03): the operator runs
  `shepherd-doctor` (`D_doctor`) after an upgrade, after the reboot if one is pending. Nobody is told
  of a cron run, so an upgrade that broke the admin shows when the operator next looks, or when a
  user does.
- **No "rebuild every app"**, neither in the script nor as a verb of its own, until a need to upgrade
  all apps arises (the owner, 2026-12-03). Until then a JDK or OS fix reaches an app at its next
  build: a new commit, or a *Build* click.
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

## On graduation

The JRE leaving unattended-upgrades changes what `D_admin_on_host` buys ("patched by
unattended-upgrades") and its needrestart cost, the cost line in `D_docker_traefik` that says the
same, and `docs/operate/maintenance.md` → *The OS*.

## Testbed check, when it lands

A box with two apps and a build running: the script waits for the build, stops the admin, upgrades,
recreates Traefik, rebuilds the runtime image, starts the admin on the new JRE and names a pending
reboot; every app answers again and the doctor passes, and again after the operator's reboot.
`unattended-upgrade --dry-run --debug` leaves the JRE out.
