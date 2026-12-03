# Private repos: a deploy key per project, made by the admin

**Decided 2026-12-02 (the owner): option A below.** Two forges only, **GitHub and
gitlab.vaadin.com**; nothing else needs a private clone. **The procedure below agreed 2026-12-03**;
when this lands, its user's side becomes the README's *Private Repositories* section.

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

### The procedure, from ticking *private* to the first build

Steps 1–3 and 6 are the user's, and go into the README.

1. **The project form**: the user ticks *Private repo*, and the admin generates the pair at once,
   server-side. The private half stays in the form's state; the page gets only the public line,
   `ssh-ed25519 AAAA…`, with a copy button and, once the git URL is in, a link to that repo's
   deploy-key page. *Cancel* drops the pair, nothing written. Made at the tick rather than at
   *Save*, the key is on the forge before the first poll, and the first build already clones.
2. **The git URL is the SSH clone URL**: on GitHub, the repo's page → the green **<> Code** button
   → **Local** → **SSH** → `git@github.com:owner/repo.git`. `validate()` refuses an https URL on a
   private project.
3. **The user adds the public key on the forge** as a read-only deploy key (the click paths below),
   then comes back to the form.
4. **Save**: the admin stores the private half (`Q_deploy_key_home`), registers it as a Jenkins SSH
   credential through the credentials REST API under an id derived from the project's,
   `deploy-<id>`, and creates the job, whose SCM names it.
5. **Jenkins' poll and clone use the key**, and ssh checks the forge's host key against the ones
   `casc.yaml` pins (*What changes*). The build never sees the key, since `shepherd-build` streams
   the checkout without `.git` into the build container, nor does the app.
6. **A forgotten step 3** fails the clone with a public-key error. Adding the key on the forge fixes
   the next poll, with nothing to change in Shepherd. The project's page keeps showing the public
   key and where it goes.
7. **Deleting the project** deletes its credential and its key. A *new key* button rotates it: the
   user replaces the deploy key on the forge.

**On GitHub**, adding a deploy key takes admin on the repo, since only an admin sees its Settings
tab; a vaadin org repo whose user isn't one asks its admin, once:

1. `https://github.com/<owner>/<repo>` → the **Settings** tab (the gear; in a narrow window, under
   the `…` menu).
2. The sidebar → **Deploy keys**; straight there: `https://github.com/<owner>/<repo>/settings/keys`.
3. **Add deploy key**.
4. **Title**: anything, say `v-herd.app <id>`. **Key**: the public line.
5. **Allow write access** stays unticked, its default.
6. **Add key**. GitHub may ask for the password or 2FA first: its sudo mode covers adding an SSH
   key, and its docs don't say whether a deploy key too.

**On gitlab.vaadin.com**, it takes Maintainer or Owner: the project → **Settings** → **Repository**
→ expand **Deploy keys** → **Add new key**: a title, the key, and *Grant write permissions to this
key* left unticked.

### What it buys

- **One repo per key, read-only.** GitHub refuses a key already attached to another repo, *Key
  already in use*: "You can't reuse a deploy key for multiple repositories" (GitHub's *Managing
  deploy keys*, checked 2026-12-03), so a key per project is what GitHub wants anyway. GitLab lets
  one deploy key serve several projects; a key per project still holds it to one. Read-only is
  both forges' default: GitHub's deploy keys are "read-only by default", GitLab's write
  permission an opt-in checkbox.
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
- The owner of a demo repo is usually its admin on GitHub, its Maintainer on GitLab, so adds the
  key alone.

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
- **`shepherd-admin` gets `openssh-client`** to make the pair (the owner, 2026-12-03): the
  `Dockerfile`'s one `apt-get install -y --no-install-recommends openssh-client`, a distro package
  from the Ubuntu under `eclipse-temurin:21-jre`, rather than hand-encoding the OpenSSH key format
  or a library for it. The admin runs `ssh-keygen -t ed25519 -N '' -C deploy-<id>@v-herd.app -f
  <dir>/key` in a temp directory of its own, reads both halves and deletes the directory;
  `ssh-keygen -y -f` gives the public half back from a stored private one.
- **`casc.yaml` pins github.com's and gitlab.vaadin.com's SSH host keys**, so they live in this
  repo and in Jenkins (the owner, 2026-12-03); when a forge changes its key, the line here is
  updated by hand. The git client plugin's *Manually provided keys* strategy, under the keys its
  README's configuration-as-code sample gives (checked 2026-12-03):

  ```yaml
  security:
    gitHostKeyVerificationConfiguration:
      sshHostKeyVerificationStrategy:
        manuallyProvidedKeyVerificationStrategy:
          approvedHostKeys: |-
            github.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIOMqqnkVzrm0SdG6UOoqKLsabgH5C9okWi0dh2l9GKJl
            gitlab.vaadin.com ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAIHbM3BszeI/p6C1sTc9qE27rOHyaw6QnU8SGo9SN1X7G
  ```

  - github.com's from `gh api meta` (`ssh_keys`), GitHub's own API over TLS, 2026-12-03:
    `SHA256:+DiY3wvvV6TuJJhbpZisF/zLDA0zPMSvHdkr4UvCOqU`.
  - gitlab.vaadin.com's from `ssh-keyscan gitlab.vaadin.com` on the dev box, 2026-12-03, the same
    key the owner's own `~/.ssh/known_hosts` took on earlier connections:
    `SHA256:rTcVivhQFIUoK6C/Na5e/Bv0eEoThwF6Pw4LV7wH2AQ`.
  - The ed25519 key alone, as the plugin's sample pins: OpenSSH then negotiates that type
    **[unverified]**.
  - Unpinned, the plugin's default is *Known hosts file*: `~/.ssh/known_hosts` in `int_jenkins`,
    which nothing writes, so an SSH clone fails rather than accepts **[unverified: the README
    doesn't say what an unknown host does]**. Pinned, casc reapplies the strategy at every start,
    so *Accept first connection* picked in Jenkins' UI lasts until the next restart.
  - Public keys, fine in a public repo; a third forge would be one more line.
- **The README's section** is rewritten for the user's side: the procedure's steps 1–3 and 6, and
  the two forges' click paths.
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

- `Q_deploy_key_home`: where does the private half live?
  1. **In the admin's state**, `/var/opt/shepherd/admin/deploy-keys/<id>`, root-only, the source of
     truth like the descriptor, and Jenkins holds a copy the admin pushes whenever it creates or
     updates the job. A Jenkins that lost its credentials is repaired by the next push, and should
     `uninstall-keeps-projects.md` land, the keys survive with the descriptors and no repo owner
     adds a key again.
  2. **In Jenkins alone**, encrypted in `jenkins_home`: one copy, but an uninstall loses every key,
     and whether a credential made through the API survives a restart under `casc.yaml`, which
     declares none, is **[unverified]**.
- `Q_gitlab_ssh`: does the new box reach gitlab.vaadin.com over SSH? The dev box does, 2026-12-03:
  `ssh-keyscan gitlab.vaadin.com` answers on port 22, at the host the https URL names. The new box
  is still to check, with the same `ssh-keyscan` run on it.
- `Q_check_access`: a *test access* button running `git ls-remote` with the key, so the user learns
  at once that the key isn't on the forge yet rather than from a failed build. Where it runs: the
  admin has no `git` **[unverified]**; Jenkins does. Or the first build's failure is enough, with
  `build-failure-notifications.md`.

## Testbed check, when it lands

A private repo of the owner's on each forge: ticking *private* shows the public key before *Save*,
a build without the key on the forge fails and the next poll after adding it clones, the build
container has no `.git` and no key, and deleting the project deletes the Jenkins credential. The
pinned ed25519 key alone lets both forges clone, and one character changed in it fails the clone on
host key verification. With `Q_deploy_key_home` (1): Jenkins restarted, then its credential deleted
by hand, and the next build still clones.
