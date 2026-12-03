---
title: Certificates
parent: Run the box
nav_order: 2
---

# Certificates

## The wildcard

Every app and the admin are on https under one certificate for `*.v-herd.app` and `v-herd.app`, which
Traefik orders from Let's Encrypt over DNS-01 at Cloudflare, where the zone is, and renews by itself
(`D_wildcard_cert` in
[decisions.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/decisions.md)). It needs
two things at Cloudflare:

- the zone's `@` and `*` A records pointing at the box, **DNS only**, not proxied;
- an API token with **Zone / Zone / Read** and **Zone / DNS / Edit**, on the zone `v-herd.app` alone,
  saved on your own machine as `~/.config/shepherd/cloudflare-token`, mode 0600.

`./install-box` refuses to install v-herd.app without that file. It carries the token in its push, and
`install` keeps it on the box as `/etc/shepherd/traefik/cloudflare-token`, root-only, and never
replaces it. For a new token: delete that file on the box, run `./install-box` again, then
`docker compose restart traefik` in `/opt/shepherd-traefik/installer`.

Until Traefik holds the certificate, every https request gets its own self-signed fallback; a failed
order shows in `docker logs int_traefik`.

## Custom domains

A project's custom domains get a certificate each from Let's Encrypt over HTTP-01, through Traefik's
second resolver, `custom_domains` (`D_custom_https`), so the box's port 80 must be open to the
internet as well as 443. The project's owner points the domain at the box, with an A record or a
CNAME; until then Traefik logs `Unable to obtain ACME certificate for domains` for it at every deploy
on the box. After about ten days of that, Let's Encrypt pauses the name, and the log line then
carries a link to Let's Encrypt's portal: open it once the DNS is right.

A custom domain's certificate outlives the domain by up to a week. Traefik never drops a certificate
from `acme.json`, so the weekly `shepherd-clearcache` drops those of the custom domains no project
lists any more. Until then, Traefik still presents a dropped domain's certificate, and renews it if it
falls due. The run restarts Traefik when it drops one, which takes every app offline for that
restart, about half a second; a week with no domain dropped restarts nothing. To drop them sooner, run
`shepherd-clearcache` by hand, which also empties every project's build cache.
