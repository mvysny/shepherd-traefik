---
title: Run the box
nav_order: 3
has_children: true
---

# Run the box

For v-herd.app's operator: one Ubuntu 26.04 machine running Docker, with Traefik in front, and the
admin, the systemd unit `shepherd-admin`, which builds the apps and which users sign in to. How the pieces fit together
is in [design/architecture.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/architecture.md),
and why they are built this way in
[design/decisions.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/decisions.md).

- [Install](install.md): the machine, its DNS, and `install-box`.
- [Certificates](certificates.md): the wildcard certificate, the DNS zone and Cloudflare token it needs, and
  custom domains'.
- [Mail](mail.md): the failed-build mail, its Gmail token, and `shepherd-cli test-mail`.
- [Configuration](configuration.md): `config.json`, and the admin's unit and token.
- [Maintenance](maintenance.md): the weekly upgrade and reboots, the admin, Traefik, a forge's SSH host key.
- [shepherd-cli](shepherd-cli.md): the admin's command line, on the box.

## Scripts you run

All of them are plain Bash. `install-box` and `gmail-consent` live at the repo's root and run on your
own machine. The rest live in `/opt/shepherd` on the box, where `install-box` pushes them, and run as
root. **Each one's comment header is its reference documentation**: arguments, environment knobs,
prerequisites and warnings live there, not here.

| Script | When you run it |
|---|---|
| `./install-box ssh root@BOX` | on your own machine: to install a fresh box, push a change to `prod-box/`, or redeploy the admin ([Install](install.md)); safe to run again |
| `./gmail-consent CLIENT_JSON` | on your own machine, once, and again for a new token: the Gmail token the admin mails with ([Mail](mail.md)) |
| `./install` | run by `install-box`; alone, it converges the box without touching the admin, and only does what is missing |
| `./shepherd-clearcache` | not normally by hand: `install` wires it as a weekly cron. Run it if the disk fills, or to drop a removed custom domain's certificate now ([Certificates](certificates.md)) |
| `./shepherd-upgrade` | not normally by hand: `install` wires it as a weekly cron, run right after `shepherd-clearcache`. Run it to upgrade the box now ([Maintenance](maintenance.md)) |
| `shepherd-doctor` | any time, on the box or as `ssh root@BOX shepherd-doctor`: checks Traefik, the admin and its mail, the wildcard certificate, the disk caps and every app, and changes nothing. `install-box` runs it last. A `FAIL` line names what is wrong |
| `./uninstall` | to tear the box down. **It kills *all* Docker containers, not just Shepherd's** |

Nothing in `/opt/shepherd` is edited on the box: the next `./install-box` replaces it. A change
goes into the repo and reaches the box by `./install-box` again.
