# Private repos: a deploy key per project, made by the admin

**Decided 2026-12-02 (the owner): option A below.** Two forges only, **GitHub and
gitlab.vaadin.com**; nothing else needs a private clone. Next session: the full procedure, step by
step, from the user ticking *private* to the first build, and from it the open questions answered.

Six of v-herd.eu's projects build from private repos, on gitlab.vaadin.com and on GitHub over SSH.
`v-herd-next.md` lists private repos as something v-herd-next must add (`F_private_repos` in
`features-to-preserve.md`).

## What was wrong with v1/v2's way

The README's *Private Repositories & Credentials*: a machine user with an SSH key, invited
read-only to each repo; the box's admin clicks the credential into Jenkins and types its UUID into
the project (`gitRepo.credentialsID`, a field only an `ADMIN` sees in the form). One key opens
every private repo, the box's admin is in the loop once per repo, and nothing ties a project to a
credential its own owner registered: any UUID is accepted.

## The idea

**The admin mints an ed25519 key pair per private project and keeps the private half; the user
only ever handles the public half.**

1. The user ticks *private repo* in the project form and gives the repo's SSH clone URL.
2. The admin generates the key pair, keeps it, registers the private half as a Jenkins SSH
   credential whose id derives from the project id (say `deploy-<id>`), and the job's SCM names it.
3. The project's page shows the public key with where to paste it: GitHub → the repo's Settings →
   Deploy keys; GitLab → Settings → Repository → Deploy keys. Write access stays off, which is
   both forges' default **[unverified]**.
4. Jenkins' poll and clone use the key; the build never sees it, since `shepherd-build` streams the
   checkout without `.git` into the build container, nor does the app.
5. Deleting the project deletes its credential and its key. A *new key* button rotates it: the
   user replaces the deploy key on the forge.

What it buys:

- **One repo per key, read-only.** GitHub refuses a key already attached to another repo ("Key is
  already in use") **[unverified]**, so a key per project is what GitHub wants anyway.
- **No secret crosses the browser**: the public key goes out, nothing comes in.
- **The ownership check disappears.** The credential id is derived, never typed, so a project
  cannot name another's credential. Registering a project from someone else's private repo gets a
  public key the repo's owner will never add, so it never clones.
- **No box admin per repo, no expiry, no rotation chores.** Revoking is the repo's owner deleting
  the deploy key on the forge.
- **Same on both forges**, both checked 2026-12-02:
  - The Vaadin GitHub org allows deploy keys: `gh api orgs/vaadin` answers
    `deploy_keys_enabled_for_repositories: true`.
  - gitlab.vaadin.com runs GitLab 19.4.10 Community Edition (`glab api version`); deploy keys and
    deploy tokens are in every tier.
- Adding a deploy key takes the repo's admin on GitHub and a Maintainer on GitLab: the owner of a
  demo repo usually is. A vaadin org repo whose user isn't asks the repo's admin, once.

Who holds the risk: **a hole in Jenkins takes every key with it**, read access to each private repo,
as under any option here (Jenkins is patched only as fast as upstream publishes,
`D_docker_traefik`). A key per repo bounds it to read access on those repos, never to a person's
account.

## What changes

- **The descriptor**: `gitRepo.credentialsID: UUID?` goes; `gitRepo.private: Boolean` (name open)
  comes. `ClientFeatures.supportsPrivateRepos` turns on, and the form's field becomes a checkbox
  every user sees, not only an `ADMIN`.
- **The job XML** (`SimpleJenkinsClient.getJobXml`) names the derived credential id, which it
  already has the slot for.
- **The admin creates, replaces and deletes the credential** through Jenkins' credentials REST API.
- **`casc.yaml` pins github.com's and gitlab.vaadin.com's SSH host keys**, through the git plugin's
  host key verification, the "manually provided keys" strategy **[unverified: the casc key names]**.
  Both are public keys, fine in a public repo; a third forge would be one more line.
- **The README's section** is rewritten for the user's side: tick, copy the key, paste it on the
  forge.
- **Cutover**: each of the six private projects' owners adds the new public key once.

## Rejected

- **B: a token the user pastes.** GitHub's are the weak half: a classic token's `repo` scope opens
  everything its owner reaches; a fine-grained one belongs to a person, expires, acts as them,
  dies when they leave, and the org may require an owner to approve it. And the user carries a
  secret into the admin. **GitLab's deploy token is as good as a deploy key** (one repo,
  `read_repository`, no person behind it, https so no host keys): the fallback for GitLab alone,
  should the box not reach gitlab.vaadin.com over SSH (`Q_gitlab_ssh`).
- **C: a GitHub App** (what Vercel, Netlify and Render do): installed on a repo with a click, it lets
  Shepherd mint a token per clone that lasts one hour; Jenkins' `github-branch-source` plugin has
  a credential type that mints them **[unverified]**. Rejected for **the ownership gap**: users sign
  in to the admin through Google, so Shepherd cannot tell who installed the app on GitHub, and once
  it sits on a vaadin org repo any Vaadiner could register a project from it. Closing that needs a
  GitHub sign-in on top. Also a vaadin org owner approves each installation, and GitLab gets nothing
  from it.
- **D: a machine user**, v1's way: one key opens every repo it was invited to, and a project can
  point at any of them, so no ownership check is possible.

## Open

- `Q_ssh_url`: the user gives the SSH clone URL (`git@github.com:owner/repo.git`), or the admin
  converts the https one? Converting is easy for GitHub and guesswork for GitLab's SSH host and
  port. Either way `validate()` refuses an https URL on a private project.
- `Q_deploy_key_home`: where does the private half live?
  1. **In the admin's state**, `/var/opt/shepherd/admin/deploy-keys/<id>`, root-only, the source of
     truth like the descriptor, and Jenkins holds a copy the admin pushes whenever it creates or
     updates the job. A Jenkins that lost its credentials is repaired by the next push, and should
     `uninstall-keeps-projects.md` land, the keys survive with the descriptors and no repo owner
     adds a key again.
  2. **In Jenkins alone**, encrypted in `jenkins_home`: one copy, but an uninstall loses every key,
     and whether a credential made through the API survives a restart under `casc.yaml`, which
     declares none, is **[unverified]**.
- `Q_keygen`: how the admin makes the pair. `shepherd-admin` is `eclipse-temurin:21-jre` with no
  `ssh-keygen` in it **[unverified]**. The JDK generates Ed25519 keys, but the OpenSSH private-key
  format is hand-written encoding or a library (Apache MINA SSHD's `sshd-common`?); or the image
  gets `openssh-client`.
- `Q_gitlab_ssh`: does the new box reach gitlab.vaadin.com over SSH, and on which host and port?
  The old box cloned it over SSH, so probably.
- `Q_check_access`: a *test access* button running `git ls-remote` with the key, so the user learns
  at once that the key isn't on the forge yet rather than from a failed build. Where it runs: the
  admin has no `git` **[unverified]**; Jenkins does. Or the first build's failure is enough, with
  `build-failure-notifications.md`.

## Testbed check, when it lands

A private repo of the owner's on each forge: the project shows its public key, the first build
fails until the key is added and clones after, the build container has no `.git` and no key, and
deleting the project deletes the Jenkins credential. With `Q_deploy_key_home` (1): Jenkins
restarted, then its credential deleted by hand, and the next build still clones.
