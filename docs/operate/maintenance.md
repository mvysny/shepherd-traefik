---
title: Maintenance
parent: Run the box
nav_order: 4
---

# Maintenance

## The OS

Keep the host's Linux up to date, with `apt`. Rebooting while Jenkins builds a project is not safe,
though, so shut Jenkins down gracefully first:

1. Sign in to the admin, go to *Admin* and click *Shutdown*. Refresh the page until "Shutting down"
   changes to "Shepherd is shut down".
2. Run `sudo reboot`.
3. Once the box is back and its apps have had half a minute to start, run `shepherd-doctor`: it
   names anything that did not come back.

## Jenkins

Jenkins runs as a Docker image and is never upgraded through `apt`. Its image, `shepherd-jenkins`, is
built on the box from `prod-box/jenkins/`: upstream's LTS and the newest release of each plugin
`plugins.txt` names, and podman, which runs every build inside it. Jenkins fetches and builds every
registered repo, so keep it current: after shutting the builds down as above, rebuild it on the newest
LTS and plugins, and restart it:

```bash
$ cd /opt/shepherd
$ docker compose build --pull jenkins && docker compose up -d jenkins
```

The same two commands apply a change to `plugins.txt`, `casc.yaml` or `shepherd-build`, once
`./install-box` has pushed it; for `shepherd-build` alone, leave out `--pull`, and the LTS and the
plugins stay as they are. One exception: a plugin dropped from `plugins.txt` stays in
`/var/opt/shepherd/jenkins_home/plugins` until that folder is emptied while Jenkins is stopped; the
next start then copies in the image's plugins alone.

### A forge's SSH host key

Jenkins clones a private repo over SSH from github.com or gitlab.vaadin.com only, and checks the
forge against the host key `prod-box/jenkins/casc.yaml` pins for it; any other host is refused. When
a forge changes its key, every private project there fails to build with `Host key verification
failed`. Take the new key from the forge's own published list (GitHub's is `gh api meta --jq
.ssh_keys`), replace its line in `casc.yaml`, push it with `./install-box`, and rebuild Jenkins as
above. Another forge is one more line there.

## The admin

From the checkout on your own machine, at the commit you want on the box:

```bash
$ ./install-box ssh root@v-herd.app
```

It builds the admin in production mode, ships it, has the box build the image `shepherd-admin` on the
newest JRE, recreates `int_shepherd` alone, and waits until the admin answers. The admin's menu names
the commit it was built from. It runs the installer too, which on a live box does little or nothing. A
build that hands its app to the admin during the restart fails; its next build redeploys it.

To patch the admin's JRE with no new build, as root on the box:

```bash
$ cd /opt/shepherd
$ docker compose build --pull shepherd && docker compose up -d shepherd
```

## Traefik

Traefik is upgraded like any compose service: change its tag in the repo's
`prod-box/docker-compose.yaml` and push it with `./install-box`, whose `install` recreates Traefik on
the new image. It runs on the host's network and joins no app's, so a recreated Traefik routes to
every app at once (`D_network_per_project` in
[decisions.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/decisions.md)).
