---
title: Private repos
parent: Host your app
nav_order: 5
---

# Private repos

v-herd.app clones a private repo on **GitHub** or **gitlab.vaadin.com** with a key of the project's
own, a *deploy key*: v-herd.app makes it, and you add it to the repo, read-only. It opens that one
repo and nothing else, nothing secret ever passes through your hands, and you can revoke it on the
repo at any time.

## Creating a private project

1. *Projects* → *New project*, as in the [Quickstart](quickstart.md).
2. **The git repository URL is the repo's SSH clone URL**, such as
   `git@github.com:vaadin/my-demo.git`. On GitHub: the repo's green **Code** button → **Local** →
   **SSH**. On GitLab: **Code** → **Clone with SSH**.
3. **The SSH URL ticks *Private repository*.** The key appears at once, with a link to the repo's
   page for deploy keys.
4. **Add the key to the repo**, as below, and come back to the form.
5. **Save.** The first build clones the repo with the key.

You can't change *Private repository* later, as you can't change the URL: to switch a project between
public and private, delete it and create it again.

## Adding the key on GitHub

It takes admin rights on the repo: only a repo's admins see its *Settings* tab. For a repo in the
vaadin organisation that you aren't an admin of, ask one of its admins to do it, once.

1. The repo's page → the **Settings** tab (in a narrow window it hides under the `…` menu).
2. The sidebar → **Deploy keys** → **Add deploy key**.
3. **Title**: anything, say `v-herd.app my-demo`. **Key**: the key from the form.
4. Leave **Allow write access** unticked.
5. **Add key.** GitHub may ask for your password or two-factor code first.

GitHub takes a key on one repo only, which is why every project gets its own.

## Adding the key on gitlab.vaadin.com

It takes the Maintainer or Owner role on the project: the project → **Settings** → **Repository** →
expand **Deploy keys** → **Add new key**. Give it a title, paste the key, leave *Grant write
permissions to this key* unticked, and add it.

## Later

- **Your project's page shows the key**, under *Deploy key*: *Projects* → your project.
- **If the build log says `Permission denied (publickey)`**, the key isn't on the repo, or was
  removed from it. Add it again; the next check for commits, within five minutes, builds the
  project.
- **A new key**: *New key* on your project's page. The old key stops working on v-herd.app at once,
  so replace it on the repo: delete the old deploy key, add the new one.
- **To shut v-herd.app out of the repo**, delete the deploy key on the repo. Deleting the project
  deletes the key on v-herd.app too.

Other forges, such as Bitbucket or gitlab.com, aren't supported: v-herd.app refuses to clone from a
host it doesn't know. Ask mavi@vaadin.com if you need one.
