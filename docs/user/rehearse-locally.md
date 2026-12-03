---
title: Rehearse the build locally
parent: Host your app
nav_order: 3
---

# Rehearse the build locally

v-herd.app builds with [herokuish](https://github.com/gliderlabs/herokuish), which is an ordinary
container image. So you can run the same build on your own machine, and start the app it makes, with
nothing but Docker. Every mistake costs a minute here, where on v-herd.app it costs a commit and a
build log.

Rehearse in your own checkout, not in a copy: the files you are tuning are the ones you will commit.

**1. Clean**, so the build starts from what a fresh clone has: `mvn clean`, or `./gradlew clean`.

**2. Build:**

```bash
docker run --name rehearsal -v "$PWD:/tmp/app:ro" \
  -v rehearsal-cache:/cache -e CACHE_PATH=/cache \
  -e BUILDPACK_URL=https://github.com/heroku/heroku-buildpack-java#v84 \
  gliderlabs/herokuish:latest-24 /build
```

For a Gradle app, use `BUILDPACK_URL=https://github.com/heroku/heroku-buildpack-gradle#v51` instead.
These are the buildpacks v-herd.app picks today; its own pins are in
[`BuildWorker.kt`](https://github.com/mvysny/shepherd-traefik/blob/main/shepherd-web/src/main/kotlin/backend/BuildWorker.kt),
and a `BUILDPACK_URL` in your `.env` wins over either.

- `:ro`: your checkout is copied into the build, never written to.
- The `rehearsal-cache` volume is your project's build cache. Keep it, and the next build is warm, as
  on v-herd.app; `docker volume rm rehearsal-cache` empties it.
- No `--rm`: the finished container is your built app, which step 3 runs.
- To pass a build-time environment variable, such as `VAADIN_OFFLINE_KEY`, add
  `-v /tmp/rehearsal-env:/tmp/env`, with one file per variable in that folder, named for the variable
  and holding its value. Don't mount it read-only: the build takes ownership of it.

**3. Run the app** under the memory you will give the project:

```bash
docker commit rehearsal rehearsal-app
docker run -d --name rehearsal-run --memory 256m -e PORT=8080 -p 8080:8080 rehearsal-app /start web
docker logs -f rehearsal-run
```

`/start web` runs your `Procfile`'s `web:` line, as v-herd.app does. Open http://localhost:8080, and
watch `docker stats rehearsal-run` while you click around: an app that idles close to its limit will
be killed on v-herd.app (see [Memory](project-settings.md#memory)).

**4. Clean up:** `docker rm -f rehearsal rehearsal-run && docker rmi rehearsal-app`.

## What to check in the output

| The output says | Check that |
|---|---|
| `Installing … OpenJDK 21…` | it is the JDK you meant. Anything else: `system.properties` |
| the build command it echoes | it has your goals and options from `.env` |
| `Procfile declares types -> web` | it says `web`. `No process types found` means the app never starts |
| the app's log, for a Vaadin app | production mode is on, not a development server looking for Vite |
| http://localhost:8080 | it answers |

## What this doesn't tell you

v-herd.app runs your app on Heroku's run image, which is smaller than the build image: it has no
compilers and no `git`. An app that calls them at runtime works here and fails there.
