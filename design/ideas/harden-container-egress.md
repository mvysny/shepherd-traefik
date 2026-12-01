# Harden container egress — what a container reaches that is not another app

Ported 2026-12-01 from two archived notes: shepherd2-dokku's `design/ideas/harden-container-egress.md`
(Dokku's bridges, measured on a box) and shepherd2-dokploy's `ideas/harden-container-egress.md`
(Swarm, the stance and the RFC1918 rule). Both deferred it to a later version; so does this, until
after go-live. `D_network_per_project` walls app off from app; **this is the axis it leaves open**,
and it has no decision.

**The stance**, from the Dokploy note: a hosted app must reach the internet, for dependencies and
third-party APIs, and its own Postgres on its own network. It has no reason to address the host's
ports, the provider's private network or the cloud metadata endpoint, so **a container reaching one
of those is an attempt on the box or its neighbours**, not a feature. So this is not "block
egress", it is "block the parts that are not the internet".

## What a container reaches today

**Measured on Docker bridges** (`R_bridge`, 2026-09-11, from inside an app container on a Dokku
box). It is Docker's behaviour, not Dokku's, so it transfers here:

- **A host service bound to `0.0.0.0` is reachable from every app container through its bridge
  gateway; one bound to `127.0.0.1` is not.** Half of this note's value is therefore free: bind
  what the box runs for itself to loopback.
- **The metadata endpoint, `169.254.169.254`, was untested**: the VM was KVM on the dev box, with
  nothing listening there. On a Hetzner VM it answers.
- **Outbound internet: open**, as it must be.

What that means on a v-herd-next box, read off `docker-compose.yaml` and `nx-build`:

- **sshd on :22**, keys only, open to every container.
- **Traefik shares every app's network**; it has to, to route (`D_network_per_project`). So every
  app reaches Traefik's container directly, and while `--api.insecure=true` stays, its API and
  dashboard on :8080, which list every router, host and backend on the box **[inferred from the
  compose file, unverified on a box]**. The same :8080 is published on the host's `0.0.0.0`, where
  the Hetzner firewall hides it from the internet but not from the containers. The installer's
  printed steps already say to remove it in production; `features-to-preserve.md` proposes removing
  it outright. Traefik also holds the Docker socket and, in v-herd-next, the Cloudflare token: it is
  the one container on every app's wire, and keeping its attack surface to :80 and :443 matters
  more than any rule below.
- **Jenkins and the admin sit on `admin.int`**, which no app joins. An app reaches them only through
  a Traefik router; hidden Jenkins has none, and the admin's is public anyway.
- **The build container** runs the repo's Gradle or Maven build, which is any code a registered
  repo carries, on Docker's default bridge with full egress (`nx-build` passes no `--network`). It
  is the bigger surface of the two: it runs before anyone has seen the app work.
- **The provider's network**: other Hetzner VMs, a private network if the box ever joins one, and
  the metadata service. Hetzner's metadata serves the server's hostname, addresses, private-network
  configuration and its cloud-init user-data, and, as far as known, no API credential, unlike AWS's
  instance roles **[unverified]**. So the worst case is smaller than the Dokku note feared: whatever
  the box was provisioned with in its user-data.

**The Hetzner Cloud Firewall cannot help.** It filters traffic in front of the VM, for the VM as a
whole: it cannot tell a container's packet from the host's own apt, and container → host traffic
never reaches it. Whether it filters the metadata endpoint at all is unknown **[unverified]**.

## The mechanism

**`DOCKER-USER` for anything the containers forward; `INPUT` for the host itself.** Docker inserts
`DOCKER-USER` into `FORWARD` ahead of its own rules so an operator can filter container traffic
without fighting the daemon, and leaves it alone across daemon restarts. But a packet from a
container to an address of the host, the bridge gateway included, is delivered locally and goes
through `INPUT`, never `FORWARD` **[docs]**. So the Dokku note's "drop the gateway IP in
`DOCKER-USER`" would have done nothing; the host half needs an `INPUT` rule.

**Matching every app's bridge is solved.** The Dokku note worried that `-i br-*` is no glob
iptables understands. It isn't, but iptables' own wildcard is a trailing `+`: `-i br-+` matches every
interface whose name begins with `br-`, which is every user-defined bridge **[docs]**. So the rules
need no per-project state, and the admin's `createProject` writes none.

A shape to argue with, not copy:

```
# DOCKER-USER, before its RETURN: what containers forward
-i br-+    -d 169.254.169.254/32 -j DROP     # metadata, from apps
-i docker0 -d 169.254.169.254/32 -j DROP     # metadata, from the build container
-i br-+    ! -o br-+ -d 10.0.0.0/8 -j DROP   # the provider's private ranges; see the pools caveat
# INPUT: the host itself
-i br-+    -p tcp --dport 22 -j DROP         # or everything but what the box serves them
```

**The pools caveat.** The installer's `default-address-pools` hand out `172.17.0.0/12`,
`192.168.0.0/16` and `10.99.0.0/16` to Docker's own networks, all RFC1918. A blanket "drop RFC1918"
from the Dokploy note would catch an app talking to its own Postgres, if Docker's
`br_netfilter` sends bridged traffic through `FORWARD` **[unverified]**; hence the `! -o br-+`, or
excluding the pools by destination.

## Open questions

- **`Q_egress_worth`**: is any of it worth it, given the threat is "someone's demo app is
  compromised"? The cheap, unambiguous part is the metadata drop and binding the box's own services
  to loopback; the rest has caveats. If v-herd-next does one thing here, it is those two.
- **`Q_egress_host`**: an `INPUT` rule is a host firewall rule, which v-herd's invariant keeps off
  the boxes ("ufw stays off on every box; filtering is the Hetzner Cloud Firewall's job", for the
  boot-order race between ufw's chains and Docker's; v-herd's `design/decisions.md` → *Why a Hetzner
  Cloud Firewall rather than ufw on the box?*). A narrow rule matching only `br-+` interfaces is not
  ufw, but it is hand-written iptables on the box. Bind to loopback instead, and leave `INPUT` alone?
- **`Q_egress_dns`**: what upstream resolver do the containers use? On Ubuntu Docker reads
  systemd-resolved's real upstreams, Hetzner's, which are public addresses **[unverified]**, so an
  RFC1918 drop would leave DNS alone; a private resolver would break name resolution for every app.
  Check a container's `/etc/resolv.conf` and the daemon's upstreams on the box.
- **`Q_egress_persist`**: where do the rules live so a reboot and a reinstall reproduce them? A
  systemd unit ordered after `docker.service`, written by the installer and removed by `uninstall`
  (a rule we add is a rule we remove). And which firewall backend Docker 29 uses on 26.04: with its
  nftables backend there is no `DOCKER-USER` chain at all **[unverified]**.
- **`Q_egress_build`**: put the build container on a network of its own, so its rules can differ from
  the apps'? It needs the internet as much as they do, so probably not.

## Where this lands on graduation

Not before go-live, and possibly never; a decision against is a graduation too, and
`Q_egress_worth` decides which. The rule, its match and how it persists → a `D_` in
`design/decisions.md`, the step in the installer's header and in `uninstall`; what Docker's and
Hetzner's netfilter and metadata actually do → `design/research.md`. If against: a one-line why-not
in `D_network_per_project`, where the open axis is.
