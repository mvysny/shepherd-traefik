# An `uninstall` that keeps the projects, and `--purge` that doesn't

Deferred 2026-12-01 (the owner): for now `uninstall` removes everything and `install` starts from
no state (`D_admin_state`). This is the version that carries the box's projects across an
uninstall and a reinstall: `uninstall` keeps `/etc/shepherd` and `/var/opt/shepherd/admin`, and
`uninstall --purge` removes them too. apt's `remove` and `purge` split the same way, as do GitLab's
`gitlab-ctl uninstall` and `cleanse` (docs.gitlab.com → *Uninstall the Linux package*, read
2026-12-01).

## Why keeping the folders is not enough

A kept descriptor doesn't bring its project back. `uninstall` takes Jenkins' home with every job,
and every network, image and container; `install` reads no descriptor. After a reinstall the admin
lists every project, and none of them builds or runs:

- nothing polls its repo: its Jenkins job is gone;
- saving it fails: `updateProject` writes the descriptor, then `SimpleJenkinsClient.updateJob`
  posts to the job's `config.xml`, and Jenkins answers 404 for a job it doesn't have, which
  `HttpUtils` throws as `FileNotFoundException` **[inferred, from the code]**;
- `restart` fails: there is no `shepherd/<id>` image to run.

By hand, each project comes back through `show`, `delete -y`, and `create` from the saved file:
`deleteProject` tolerates a missing job and container, and `create` registers and builds anew. That
is a loop over every project, through a file the admin's container can read (`-f -`). Keeping the folders pays off only with an `apply`.

## The idea: `shepherd-cli apply`

`shepherd-cli apply [-p <id> | --all]` makes Jenkins and Docker match the descriptors from whatever
state they are in, and is safe to run any number of times:

- the network `<id>.shepherd` created if missing;
- the Jenkins job created if missing, rewritten if made from a different descriptor;
- the container restarted if started from a different descriptor;
- a build started if there is no image, or if the build's inputs changed.

"Made from a different descriptor" needs no copy of the old descriptor. Each derived thing carries a
hash of the slice of the descriptor it was made from: the build slice on the Jenkins job, in its
description (comparing the XML would trip on what Jenkins rewrites in the copy it stores
**[unverified]**), and the runtime slice on the container, as a label. `docker compose up` decides
what to recreate the same way, by its `com.docker.compose.config-hash` label **[unverified]**.

With it:

- **`install` ends with `apply --all`**, and a reinstall brings every project back, built one at a
  time: hours across fifty projects (`safe-box-upgrade.md`).
- **`update` becomes validate, write, `apply -p <id>`**, deciding nothing by diffing against the
  stored file, so it no longer depends on the stored file being the last one applied.
  `F_smart_update`'s rules become the hash slices.
- **A descriptor edited in place takes at the next `apply`**, unvalidated, as `D_quota` already
  accepts of the operator.
- **The doctor's descriptor check gets its fix** (`safe-box-upgrade.md`: every descriptor with its
  network and a running container).

## What an uninstall loses even then

- Nothing of the private repos: the admin's state holds their deploy keys, `deploy-keys/<id>`
  (`D_private_repos`), so a kept state keeps them, and Jenkins gets its copies back with the jobs.
- The build history; the wildcard certificate, issued again.
- The user registry, which need not survive (`D_admin_login`), unless it is kept with the projects.

## Open

- `Q_apply_when`: does `apply` come before the first install on v-herd.app, or with this idea? The
  doctor wants it either way.
- `Q_purge_default`: which one is the default? apt keeps on `remove`; a testbed rerun wants
  everything gone.
