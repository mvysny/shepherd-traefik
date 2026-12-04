---
title: Maintenance
parent: Run the box
nav_order: 4
---

# Maintenance

## The OS

The box keeps itself up to date. Every Sunday morning, right after the cache purge,
`shepherd-upgrade` waits for the build under way, stops the admin, upgrades Ubuntu's packages,
restarts Docker if Docker was upgraded, pulls Traefik's newest patch release, rebuilds the image the
apps run on, and starts the admin again. Its log:

```bash
$ sudo journalctl -t shepherd-upgrade
```

Run it by hand at any time, as root; it takes a few minutes, while the admin is down and the apps
are not:

```bash
$ sudo /opt/shepherd/shepherd-upgrade
```

Between its runs, unattended-upgrades installs Ubuntu's security fixes every day, as on any Ubuntu
machine, but never Docker or the admin's JRE: each would be replaced under its running process, so
both move only in the weekly upgrade. Restarting Docker restarts every app. An app moves onto the
new image at its next build, a new commit or a *Build* click.

**Nobody is told how a weekly run went.** After one, run `shepherd-doctor`: it names anything that
is not working.

**It never reboots.** When an upgrade needs a reboot, a new kernel say, it says so, and so does the
login banner, `*** System restart required ***`. Reboot when it suits you:

1. Sign in to the admin, go to *Box* and click *Shut down builds*, or run `sudo shepherd-cli shutdown`,
   which returns once no build runs. No further build starts until the admin restarts.
2. Run `sudo reboot`.
3. Once the box is back and its apps have had half a minute to start, run `shepherd-doctor`: it
   names anything that did not come back.

Without the first step, a reboot, or `sudo systemctl restart shepherd-admin`, ends the build under
way, and the admin's first poll after it builds that commit again.

## The admin

From the checkout on your own machine, at the commit you want on the box:

```bash
$ ./install-box ssh root@v-herd.app
```

It builds the admin in production mode, ships it into `/var/opt/shepherd/shepherd-web`, restarts the
unit `shepherd-admin`, and waits until the admin answers. The admin's menu names the commit it was
built from. It runs the installer too, which on a live box does little or nothing. The restart ends
the build under way, and the next poll builds it again.

### A forge's SSH host key

The admin clones a private repo over SSH from github.com or gitlab.vaadin.com only, and checks the
forge against the host key `BuildWorker` pins for it; any other host is refused. When a forge
changes its key, every private project there fails to build with `Host key verification failed`.
Take the new key from the forge's own published list (GitHub's is `gh api meta --jq .ssh_keys`),
replace its line in `PINNED_HOST_KEYS` in
`shepherd-web/src/main/kotlin/backend/BuildWorker.kt`, and redeploy the admin as above. Another
forge is one more line there.

## Traefik

The weekly upgrade takes Traefik's patch releases: `prod-box/docker-compose.yaml` pins a minor
version, `traefik:v3.8`, and the upgrade pulls that tag. A new minor version is upgraded like any
compose service: change its tag in the repo's `prod-box/docker-compose.yaml` and push it with
`./install-box`, whose `install` recreates Traefik on the new image. It runs on the host's network and joins no app's, so a recreated Traefik routes to
every app at once (`D_network_per_project` in
[decisions.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/decisions.md)).
