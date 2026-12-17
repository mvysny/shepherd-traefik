---
title: Host your app
nav_order: 2
has_children: true
---

# Host your app on v-herd.app

v-herd.app is for demos: an app you want to show a customer, link from a blog post or try out with
colleagues. Anyone with a `@vaadin.com` Google account can host apps there. Your first sign-in at
[admin.v-herd.app](https://admin.v-herd.app) creates your account.

## How it works

1. You register your project in the admin at [admin.v-herd.app](https://admin.v-herd.app): an id, a
   git repo and a branch.
2. v-herd.app builds it with a Heroku buildpack, which reads a few small files in your repo
   ([Prepare your repo](prepare-your-repo.md)), and runs it at `https://<id>.v-herd.app`, with a valid
   certificate from the start.
3. Every five minutes it checks the branch for a new commit, and builds and restarts the app when it
   finds one. You don't push anything to v-herd.app and you don't need a webhook, so the repo can be
   anyone's: your own, a fork, a public repo on someone else's account.
4. If a build fails, the previous version keeps running.

## What you get, and what you don't

- **Your own projects.** You see and edit only the projects you own.
- **Up to 512 MB of memory and one CPU per app.** That is plenty for a Vaadin demo; see
  [Memory](project-settings.md#memory).
- **Builds of up to 15 minutes, with 4 GB and 4 CPUs.** That box is shared: one build runs at a time,
  so yours may wait for another project's.
- **Your own domain**, with a certificate of its own, if you want one: see
  [Custom domains](project-settings.md#custom-domains).
- **Public repos, and private ones on GitHub and gitlab.vaadin.com**, which v-herd.app clones with
  a read-only key you add to the repo: see [Private repos](private-repos.md).
- **No database**, and **no backups**. Your app's disk is a fresh copy of the build at every deploy,
  except a `/data` folder you can ask for: see
  [Files that outlive a deploy](project-settings.md#files-that-outlive-a-deploy). The box itself is
  not backed up. Keep your code in git, and keep nothing on v-herd.app you can't lose.

## The pages

- [Quickstart](quickstart.md): from a repo to a running app.
- [Prepare your repo](prepare-your-repo.md): the files the build reads, with recipes for Maven,
  Gradle and Vaadin, and what replaces your `Dockerfile`.
- [Rehearse the build locally](rehearse-locally.md): the same build, on your own machine.
- [Project settings](project-settings.md): memory, environment variables, the Vaadin licence key,
  custom domains, Push and uploads.
- [Private repos](private-repos.md): the deploy key v-herd.app clones a private repo with.
- [Builds and logs](builds-and-logs.md): when builds run, where to look, and what usually goes wrong.
