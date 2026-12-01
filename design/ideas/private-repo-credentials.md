# `Q_credentials` — private repos, with Jenkins holding the credentials

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/private-repo-credentials.md`. There the
question was whether Dokku's per-host `git:auth` token was scoping enough. **Jenkins dissolves it**:
its credentials store holds one credential per entry, referenced per job, so per-project scoping
comes free. What is left is wiring and who registers a credential. `v-herd-next.md` lists private
repos as something v-herd-next must add.

Six of v-herd.eu's projects build from private repos, on a company GitLab and on GitHub over SSH.

## What v2 already has

- **The descriptor field**, `gitRepo.credentialsID`: a Jenkins credentials UUID (`Project.kt`
  checks the shape).
- **The job XML carries it** (`SimpleJenkinsClient.getJobXml`), so Jenkins' git plugin clones with
  it.
- **And the admin refuses it**: `TraefikDockerRuntimeContainerSystem`'s `ClientFeatures` says
  `supportsPrivateRepos = false`, so `validate()` rejects any project that sets it.
- **v1's procedure**, in `README.md` → *Private Repositories & Credentials*: a machine user with an
  SSH key, invited read-only to the repo; the box's admin creates the credential in Jenkins and
  hands its id to the project.

## What v-herd-next adds to the picture

- **The credential never reaches the build.** Jenkins clones; the build step streams the checkout
  into the build container without `.git` (`shepherd-build`'s `--exclude=.git`). The build runs whatever
  code the repo carries, and it never sees the key, nor does the app.
- **Jenkins is hidden** (`D_single_operator`), so the box's admin can no longer click a credential
  into Jenkins' UI from a browser at `jenkins-admin.<domain>`; it is an SSH tunnel, or the admin
  does it.
- **`casc.yaml` is applied at every start and declares no credential.** Whether a credential made
  through the UI or the API survives a restart untouched is **[unverified]**; the testbed check
  below restarts Jenkins once to see. The SSH host-key strategy, if it needs setting, is a
  `casc.yaml` line.

## Open, in the order it needs answering

- **`Q_credentials_who`**: who registers a credential?
  1. **The box's admin, by hand**, as on v1: the owner of a private repo asks, the admin creates the
     credential in Jenkins and sets its id on the project. The box's admin in the loop once per
     private repo; six at the cutover. Turning the feature on is one flag.
  2. **The project's owner, in the web admin**: a key field in the form; the admin creates or
     updates the credential through Jenkins' credentials API and stores only its id. Self-service,
     at the price of the admin handling a secret in transit, and of a check that a project may only
     reference a credential its own owner registered: today any UUID is accepted.
- **`Q_credential_kind`**: an SSH deploy key per repo (read-only, one repo each on GitHub, which is the
  scoping we want), a machine user's SSH key (one key, many repos), or an https token as a
  username-password credential. Jenkins takes all three; the form should offer one. **A hole in
  Jenkins takes every credential with it**, since it is root on the box and patched only as fast as
  upstream publishes (`D_docker_traefik`): a deploy key leaks read access to one repo, a machine
  user's key to all of its repos, and a token whatever its owner reaches. So never a colleague's
  personal token, and the deploy key where the forge has one.
- **SSH host keys**: Jenkins' git client checks the host key on an SSH clone, and its default
  strategy wants a `known_hosts` the container may not have **[unverified]**. The first private
  clone on the testbed will say.
- **A reinstall loses them.** The credentials live encrypted in `jenkins_home`, under
  `/var/opt/shepherd`, which `uninstall` deletes along with the descriptors (`D_admin_state`), so
  each private repo is registered again with its credential. Should `uninstall-keeps-projects.md`
  land, the kept descriptors would name ids that no longer exist: re-enter them, or keep Jenkins'
  credentials too?

## Testbed check, when it lands

A private repo of the owner's, registered with a deploy key: the first build clones, the build
container has no `.git` and no key, and a project whose descriptor names someone else's credential
is refused (under 2).
