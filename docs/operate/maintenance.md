---
title: Maintenance
parent: Run the box
nav_order: 4
---

# Maintenance

## The OS

Keep the host's Linux up to date, with `apt`; unattended-upgrades does so on its own, the admin's JRE,
`git` and `ssh` included. A new JRE takes effect when the admin restarts:

```bash
$ sudo systemctl restart shepherd-admin
```

A restart, or a reboot, ends the build under way, and the admin's first poll after it builds that
commit again. To let a build finish first:

1. Sign in to the admin, go to *Admin* and click *Shutdown*, or run `sudo shepherd-cli shutdown`,
   which returns once no build runs. No further build starts until the admin restarts.
2. Run `sudo reboot`, or restart the admin as above.
3. Once the box is back and its apps have had half a minute to start, run `shepherd-doctor`: it
   names anything that did not come back.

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

Traefik is upgraded like any compose service: change its tag in the repo's
`prod-box/docker-compose.yaml` and push it with `./install-box`, whose `install` recreates Traefik on
the new image. It runs on the host's network and joins no app's, so a recreated Traefik routes to
every app at once (`D_network_per_project` in
[decisions.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/decisions.md)).
