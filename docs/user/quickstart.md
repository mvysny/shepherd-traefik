---
title: Quickstart
parent: Host your app
nav_order: 1
---

# Quickstart

From a repo to a running app in about ten minutes. Your repo needs a few small files first, described
in [Prepare your repo](prepare-your-repo.md). To see it work before you touch your own repo, register
one of the Vaadin Boot examples, which already have them:
[vaadin-boot-example-maven](https://github.com/mvysny/vaadin-boot-example-maven),
[vaadin-boot-example-maven-tomcat](https://github.com/mvysny/vaadin-boot-example-maven-tomcat) or
[vaadin-boot-example-gradle](https://github.com/mvysny/vaadin-boot-example-gradle).

1. **Sign in** at [admin.v-herd.app](https://admin.v-herd.app) with your `@vaadin.com` Google account.
   Your first sign-in creates your account.
2. **Create the project**: *Projects* → *New project*. Fill in:
   - **The git repository URL**: the `https://` URL you would `git clone`. You can't change it later.
     A private repo takes its SSH URL instead: see [Private repos](private-repos.md). The URL fills
     in the project ID and the home page, and for a public GitHub repo the branch and the description
     too; check them.
   - **The branch** to follow, usually `main` or `master`.
   - **The project ID**: your app's name in its address, `https://<id>.v-herd.app`. Lowercase letters,
     digits and `-`, at most 54 characters. Ids that start with `admin` or end in `-admin` are
     reserved. You can't change the id later either.
   - **The description**: what the project is, in a line.
   - **The memory**: 256 MB, with `-Xmx128m` in your `Procfile`, is a good start for a small Vaadin
     demo. See [Memory](project-settings.md#memory).

   Leave the rest as it is, and save.
3. **Wait for the first build.** It starts right away. The first build of a project takes about five
   minutes, since it downloads a JDK and all of your dependencies; later builds reuse them and take one
   or two. The project list shows how each project's last build went; the project's page has its log.
4. **Open `https://<id>.v-herd.app`.**

From then on, a commit to that branch is live within about ten minutes. If something goes wrong,
[Builds and logs](builds-and-logs.md) shows where to look.
