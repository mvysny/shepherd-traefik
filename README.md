# Shepherd

Shepherd is a small hosting platform for demos: it polls git repos, builds each one with a buildpack
and runs it as a container at `https://<id>.v-herd.app`, mostly Vaadin apps by Vaadin employees.
It is plain Docker and Traefik on one Linux box, glued by a Bash installer and a Vaadin web admin
that polls and builds, where anyone with a vaadin.com Google account registers and runs their own
projects.

> **Live at v-herd.app since 2026-12-04**, rebuilt from the ground up since 2026-12-01, and taking
> no colleague's project yet: until the first lands, the box is disposable. What is still to be
> built is in [design/ideas/](design/ideas/).
> The admin, formerly [shepherd-java-client](https://github.com/mvysny/shepherd-java-client), lives
> here now; that repo stays frozen for the Kubernetes-based [shepherd](https://github.com/mvysny/shepherd)
> until v-herd.eu retires. The Dokku and Dokploy attempts,
> [shepherd2-dokku](https://github.com/mvysny/shepherd2-dokku) and
> [shepherd2-dokploy](https://github.com/mvysny/shepherd2-dokploy), are archived.

## Documentation

**The guide is at [mvysny.github.io/shepherd-traefik](https://mvysny.github.io/shepherd-traefik/)**,
and [https://v-herd.app](https://v-herd.app) leads there too. Its source is [docs/](docs/).

| If you want to… | Read |
|---|---|
| put your app on v-herd.app | [Host your app](https://mvysny.github.io/shepherd-traefik/user/) |
| install, configure or maintain the box | [Run the box](https://mvysny.github.io/shepherd-traefik/operate/) |
| change Shepherd itself | [AGENTS.md](AGENTS.md): the module map, the conventions and the commands |
| see how the pieces fit together | [design/architecture.md](design/architecture.md) |
| know *why* it's built this way, and what was rejected | [design/decisions.md](design/decisions.md) (`D_` entries) |
| know what Docker, herokuish, Traefik or the PaaS products we didn't pick actually do | [design/research.md](design/research.md) (`R_` entries) |
| test a change before it reaches a real box | [design/testing.md](design/testing.md) |
| see what is still being figured out | [design/ideas/](design/ideas/): `ls` is the index |
| know what one script does, its arguments and environment knobs | the comment header at the top of that script, in [prod-box/](prod-box/) |
