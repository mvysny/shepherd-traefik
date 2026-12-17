---
title: Builds and logs
parent: Host your app
nav_order: 6
---

# Builds and logs

## When a build runs

- When you create the project, and when you change its branch or its build-time variables.
- Within five minutes of a new commit on the branch: v-herd.app checks every project's branch for new
  commits every five minutes.
- When you press *Build now* on the project's page, say to pick up a dependency that moved while
  the branch didn't.

Builds run one at a time on the box, so yours may wait a few minutes behind another project's. Each
build may take 15 minutes at most, and is then stopped.

## Where to look

- **The last build**: in *Projects*, the badge by each project shows how its last build went:
  *Passed*, *Failed*, *Building*, or *Queued* while it waits its turn. It changes as the build
  goes, with no reload, as does the project's page.
- **Its log, and the builds before it**: open the project; under *Builds*, each build's *Log* opens
  in a tab of its own. The project keeps its last three builds.
- **What your app printed**: open the project, then *Runtime log*.

## When a build fails

The previous version keeps running, and the project's owner and co-admins get a mail from
`mavi@vaadin.com` with a link to the project; another follows when a build passes again. Read the
build's log from the bottom up. The usual suspects:

| The log says | What to do |
|---|---|
| `no pom.xml, build.gradle or build.gradle.kts, and no buildpack named` | The build file isn't at the root of the repo, or the buildpack isn't named: [Which buildpack](prepare-your-repo.md#which-buildpack) |
| `Task 'stage' not found` | A Gradle build needs a `stage` task: [Vaadin Boot, Gradle](prepare-your-repo.md#vaadin-boot-gradle) |
| a Vaadin licence error | `VAADIN_OFFLINE_KEY` is missing or isn't the server key: [Vaadin Pro and Prime components](project-settings.md#vaadin-pro-and-prime-components) |
| `Permission denied (publickey)` | A private repo's deploy key isn't on the repo: [Private repos](private-repos.md#later) |
| it stops after 15 minutes | Something hangs, or downloads far too much; [rehearse it locally](rehearse-locally.md) and time it |
| `Disk quota exceeded` | The build cache is full: [The build cache](#the-build-cache) |

## When the app doesn't come up

| What you see | What to do |
|---|---|
| The app restarts over and over, and its log just stops | Java had too little room besides its heap and was killed: raise the memory, or lower `-Xmx` ([Memory](project-settings.md#memory)) |
| The build succeeded, but the app never starts | The `Procfile` is missing or has no `web:` line: [The Procfile](prepare-your-repo.md#the-procfile) |
| `Disk quota exceeded` in the app's log | The app's files or its `/data` are full: [Files that outlive a deploy](project-settings.md#files-that-outlive-a-deploy) |
| The log says Vaadin runs in development mode, or looks for Vite | The build wasn't a production build: [Recipes](prepare-your-repo.md#recipes) |
| `Bad Gateway`, or a 404 from v-herd.app | The app isn't listening on `$PORT`, or hasn't started yet |

## The build cache

Every project has a build cache of its own, which keeps the JDK and the downloaded dependencies between
builds; no other project can read it. The cache is emptied once a week, so the first build after that
takes as long as the first build ever did. It holds 3 GB, over twice what a Gradle build keeps there; a
build that fills it fails with `Disk quota exceeded`, and builds again cold after the weekly emptying.
The log's first lines name the cap.
