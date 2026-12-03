# A *test access* button for a private project's deploy key

**Postponed past the first version of private repos (the owner, 2026-12-03).** Builds on
`private-repo-credentials.md`, and waits for it to land.

## The idea

A *test access* button beside the public key on a private project's page, and its CLI twin
`shepherd-cli deploy-key -p <id> --check`: runs `git ls-remote <ssh-url>` with the project's key and
answers *works* or the forge's refusal. The user learns at once that the key isn't on the forge yet,
or went to the wrong repo, rather than from a failed build five minutes later. Until then the first
build's failure tells, with `build-failure-notifications.md`.

## What it takes

- **The key**: the admin holds the private half already, `/var/opt/shepherd/admin/deploy-keys/<id>`
  (`private-repo-credentials.md`), so nothing new goes into `int_shepherd` for it.
- **`git`**: `shepherd-admin` gets `openssh-client` for `ssh-keygen`, but no `git`
  **[unverified]**: one more distro package, `apt-get install git`.
- **The host keys**: the check must verify the forge as strictly as Jenkins' clone does, so the
  admin needs the keys `casc.yaml` pins, as a `known_hosts` file passed with
  `GIT_SSH_COMMAND="ssh -i <key> -o IdentitiesOnly=yes -o UserKnownHostsFile=<file> -o
  StrictHostKeyChecking=yes"`. Two copies of the pins would drift; `Q_host_keys_once`.

## Open

- `Q_where_it_runs`: in the admin, as above; or in Jenkins, which has `git`, the key and the pins
  already, through a parameterised job or its script console; or no `git` at all, `ssh -T
  git@github.com` with the key, which GitHub answers naming the repo a deploy key belongs to
  **[unverified]**, and GitLab with something else **[unverified]**.
- `Q_host_keys_once`: the pinned host keys in one file both read, `casc.yaml` and the admin's
  `known_hosts`: `casc.yaml` interpolating a file, or the installer writing both from one.
