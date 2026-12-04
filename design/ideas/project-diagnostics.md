# Per-project diagnostics: what the box knows is wrong with my app

**The problem.** A project's owner sees its builds, their logs and the app's own log in the web
admin, and nothing else the box knows about it. A custom domain whose certificate order fails at
every deploy on the box (`D_custom_https`'s first cost), an app Traefik can't route, a container
killed for its memory: all of it sits in `docker logs int_traefik` or `docker inspect`, which only
the operator reaches, over SSH (`D_single_operator`). The owner, who is the one who can fix a DNS
record or raise a memory limit, never hears of it.

**The idea.** A diagnostics view per project, in the web admin and in `shepherd-cli`, both over
the admin's backend, showing its owner (and the admin) only what concerns that project.

**Not the doctor.** `shepherd-doctor` (`D_doctor`) is box-wide, for the operator, run by
`install-box` and later the upgrade script. This one is per project and for its owner. They may share probes,
and the doctor might run every project's (`Q_doctor_overlap`).

## What it could show

1. **Traefik's errors for this project**, from `int_traefik`'s log.
   - The ACME errors name the router and the domains: `Unable to obtain ACME certificate for
     domains error="…" domains=["broken.custom.test"] providerName=custom_domains.acme
     routerName=shepherd_demo_custom0@docker` (`testing.md` → *custom-https*). `port is missing`
     names the service, `shepherd_<id>`. So a project's lines are those naming a router or service
     `shepherd_<id>` / `shepherd_<id>_*`, or one of its domains.
   - A renewal failure comes from Traefik's renewal loop, not from a router (`R_traefik_acme`), so it
     probably names the domain only **[unverified]**: match the domains too, not only the routers.
   - Filtering the default `common` format means a regex over a line meant for humans.
     `--log.format=json` makes every line an object with `level`, `error`, `routerName`, `domains`
     as fields, and the operator's own `docker logs` reading uglier (`Q_traefik_log_format`).
   - The ERR line's `error` carries Let's Encrypt's own text: `connection refused`, an NXDOMAIN, the
     rate limit, and once the name is paused, the link to unpause it. Translate the common ones
     into a sentence the owner can act on ("demo.example.com does not point at v-herd.app").
   - Only the viewer's projects' lines: a line naming another project's router or domain never
     matches, by construction, since a user sees only their own projects.
2. **Each custom domain's state.**
   - Does it resolve to the box: its A records against `hostDNS`'s. A hint, not an error: a domain
     behind a proxy resolves to the proxy and works all the same.
   - Its certificate, by a TLS handshake to Traefik with the domain as SNI: issuer, names, days
     left; Traefik presents its default certificate for a name it holds none for. No read of
     `acme.json`, which holds every private key on the box.
   - With https off, only the DNS hint.
3. **The container**: running or not, `RestartCount`, the last exit code, `OOMKilled`
   (`docker inspect`). An app over its memory limit is the usual crash loop.
4. **The last build's outcome**: the builds page has it already; link there rather than repeat it.

## Open questions

- `Q_diag_where`: a panel on the project's page, its own route, `shepherd-cli diagnose -p <id>`;
  the CLI comes nearly free once the control API has the call.
- `Q_traefik_log_format`: `json` and parse, or `common` and a regex. JSON survives Traefik's
  wording changing between versions; a regex keeps the log readable over SSH.
- `Q_traefik_log_volume`: `int_traefik`'s log is never rotated. The installer's `daemon.json` sets
  no `log-opts`, and Docker's json-file driver keeps everything by default **[verify]**, while a
  never-pointed domain adds an ERR line at every routing change on the box. `docker logs --since`
  bounds what one read scans, not the file. Rotation in `daemon.json` (`max-size`, `max-file`)
  bounds both, and every app's log with them: a decision of its own, with `install` and `uninstall`
  symmetric about it.
- `Q_diag_push`: should a domain failing for days reach its owner unasked, by mail? That rides on
  `build-failure-notifications.md`'s transport.
- `Q_doctor_overlap`: does the doctor run every project's diagnostics, or only its own box checks?
