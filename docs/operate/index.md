---
title: Run the box
nav_order: 3
has_children: true
---

# Run the box

For v-herd.app's operator: one Ubuntu 26.04 machine running Docker, with Traefik in front, Jenkins
building the apps, and the admin, `int_shepherd`, which users sign in to. How the pieces fit together
is in [design/architecture.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/architecture.md),
and why they are built this way in
[design/decisions.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/decisions.md).

- [Install](install.md): the machine, its DNS, and `install-box`.
- [Certificates](certificates.md): the wildcard certificate over Cloudflare, and custom domains'.
- [Configuration](configuration.md): `config.json`, Jenkins' wiring and its own UI.
- [Maintenance](maintenance.md): OS updates, Jenkins, the admin, Traefik.
- [shepherd-cli](shepherd-cli.md): the admin's command line, on the box.

## Scripts you run

All of them are plain Bash. `install-box` lives at the repo's root and runs on your own machine. The
rest live in `/opt/shepherd` on the box, where `install-box` pushes them, and run as
root. **Each one's comment header is its reference documentation**: arguments, environment knobs,
prerequisites and warnings live there, not here.

| Script | When you run it |
|---|---|
| `./install-box ssh root@BOX` | on your own machine: to install a fresh box, push a change to `prod-box/`, or redeploy the admin ([Install](install.md)); safe to run again |
| `./install` | run by `install-box`; alone, it converges the box without touching the admin, and only does what is missing |
| `./shepherd-clearcache` | not normally by hand: `install` wires it as a weekly cron. Run it if the disk fills, or to drop a removed custom domain's certificate now ([Certificates](certificates.md)) |
| `shepherd-doctor` | any time, on the box or as `ssh root@BOX shepherd-doctor`: checks Traefik, Jenkins, the admin, the wildcard certificate and every app, and changes nothing. `install-box` runs it last. A `FAIL` line names what is wrong |
| `./uninstall` | to tear the box down. **It kills *all* Docker containers, not just Shepherd's** |

`jenkins/shepherd-build` is **internal**: Jenkins' image carries it, every job runs it as
`shepherd-build PROJECTID`, and the operator does not. See its comment header if you're debugging a
build; an edit to it reaches Jenkins only when the image is rebuilt ([Maintenance](maintenance.md)).

Nothing in `/opt/shepherd` is edited on the box: the next `./install-box` replaces it. A change
goes into the repo and reaches the box by `./install-box` again.
