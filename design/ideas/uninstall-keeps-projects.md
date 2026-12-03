# An `uninstall` that keeps the projects, and `--purge` that doesn't

Deferred 2026-12-01 (the owner): for now `uninstall` removes everything and `install` starts from
no state (`D_admin_state`). This is the version that carries the box's projects across an
uninstall and a reinstall: `uninstall` keeps `/etc/shepherd` and `/var/opt/shepherd/admin`, and
`uninstall --purge` removes them too. apt's `remove` and `purge` split the same way, as do GitLab's
`gitlab-ctl uninstall` and `cleanse` (docs.gitlab.com → *Uninstall the Linux package*, read
2026-12-01).

## Keeping the folders is now nearly enough

Since the admin polls and builds itself (`D_own_builder`, 2026-12-03), a kept descriptor brings its
project back by itself after a reinstall: the admin's first poll finds no finished build in a fresh
`builds/` and builds the project, and the deploy makes its network and starts its container. A
private project's key is kept with the state. What it doesn't do:

- **One build at a time**: every project of the box, one after another, hours across fifty.
- **A kept `builds/` builds nothing**: a project whose last finished build names the branch's head
  isn't built again, though its image went with the uninstall. Keeping the descriptors and the keys,
  not the builds, avoids that, or an `apply` below.
- **`update` still decides by diffing against the stored file**, so a descriptor edited in place
  between the two installs takes at the next build, unvalidated.

## The idea: `shepherd-cli apply`

`shepherd-cli apply [-p <id> | --all]` makes Docker match the descriptors from whatever state it is
in, and is safe to run any number of times:

- the network `<id>.shepherd` created if missing;
- the container restarted if started from a different descriptor;
- a build queued if there is no image, or if the build's inputs changed.

"Made from a different descriptor" needs no copy of the old descriptor. Each derived thing carries a
hash of the slice of the descriptor it was made from: the runtime slice on the container, as a label,
the build slice on the image. `docker compose up` decides what to recreate the same way, by its
`com.docker.compose.config-hash` label **[unverified]**.

With it:

- **`install-box` ends with `apply --all`**, and a reinstall brings every project back, built one
  at a time: hours across fifty projects (`safe-box-upgrade.md`).
- **`update` becomes validate, write, `apply -p <id>`**, deciding nothing by diffing against the
  stored file, so it no longer depends on the stored file being the last one applied.
- **A descriptor edited in place takes at the next `apply`**, unvalidated, as `D_quota` already
  accepts of the operator.
- **The doctor's descriptor check gets its fix** (`safe-box-upgrade.md`: every descriptor with its
  network and a running container).

## What an uninstall loses even then

- Nothing of the private repos: the admin's state holds their deploy keys, `deploy-keys/<id>`
  (`D_private_repos`), so a kept state keeps them.
- The build history; the wildcard certificate, issued again.
- The user registry, which need not survive (`D_admin_login`), unless it is kept with the projects.

## Open

- `Q_apply_when`: does `apply` come before the first install on v-herd.app, or with this idea? The
  doctor wants it either way.
- `Q_purge_default`: which one is the default? apt keeps on `remove`; a testbed rerun wants
  everything gone.
