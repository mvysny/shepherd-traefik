# A *test access* button for a private project's deploy key

**Postponed past the first version of private repos (the owner, 2026-12-03).** Builds on
`D_private_repos`.

## The idea

A *test access* button beside the public key on a private project's page, and its CLI twin
`shepherd-cli deploy-key -p <id> --check`: runs `git ls-remote <ssh-url>` with the project's key and
answers *works* or the forge's refusal. The user learns at once that the key isn't on the forge yet,
or went to the wrong repo, rather than from a failed build five minutes later. Until then the first
build's failure tells, with `build-failure-notifications.md`.

## What it takes

- **The key**: the admin holds the private half already, `/var/opt/shepherd/admin/deploy-keys/<id>`
  (`D_private_repos`), so nothing new goes into the admin for it.
- **`git` and the host keys**: the admin polls with both already, `BuildWorker.lsRemote` through
  the pins `BuildWorker` holds (`D_own_builder`), so the check is that very call.

## Open

- `Q_where_it_runs`: answered by the admin's own builder: in the admin, through
  `BuildWorker.lsRemote`. Still open: `ssh -T git@github.com` with the key, which GitHub answers
  naming the repo a deploy key belongs to **[unverified]**, for a sharper message.
