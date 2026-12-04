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
docker run -d --name rehearsal-run --memory 256m --memory-swap 256m -e PORT=8080 -p 8080:8080 rehearsal-app /start web
docker logs -f rehearsal-run
```

`--memory-swap` equal to `--memory`, since v-herd.app gives apps no swap: an app that runs out is
killed there, not swapped.

`/start web` runs your `Procfile`'s `web:` line, as v-herd.app does. Open http://localhost:8080 and
click around. Whether the memory holds is [Size the memory](#size-the-memory), below.

**4. Clean up:** `docker rm -f rehearsal rehearsal-run && docker rmi rehearsal-app`.

## What to check in the output

| The output says | Check that |
|---|---|
| `Installing … OpenJDK 21…` | it is the JDK you meant. Anything else: `system.properties` |
| the build command it echoes | it has your goals and options from `.env` |
| `Procfile declares types -> web` | it says `web`. `No process types found` means the app never starts |
| the app's log, for a Vaadin app | production mode is on, not a development server looking for Vite |
| http://localhost:8080 | it answers |

## Size the memory

The worst case is a full heap on top of Java's own share ([Memory](project-settings.md#memory)).
Rehearse exactly that, and a few minutes tell you whether the project's memory holds:

1. **Run the app with its heap full from the start**, under the memory you mean to give the
   project. Put your `Procfile`'s `-Xmx` value in `-Xms`:

   ```bash
   docker run -d --name rehearsal-run --memory 256m --memory-swap 256m -e PORT=8080 -p 8080:8080 \
     -e JAVA_TOOL_OPTIONS="-Xms128m -XX:+AlwaysPreTouch" rehearsal-app /start web
   ```

   The log's `Picked up JAVA_TOOL_OPTIONS:` line shows that Java took them.
2. **Use the app as its users would**, with as many sessions at once as you expect: a headless
   browser such as Playwright, one browser context per session, through every view. `curl` can't
   hold a Vaadin session.
3. **Read the most it took:** `docker exec rehearsal-run cat /sys/fs/cgroup/memory.peak`, in bytes.
   If the kernel killed it, `docker inspect rehearsal-run | grep OOMKilled` says `true`.
4. **Give the project that peak plus 10 to 15 %.** Killed: raise the memory and run again. An
   `OutOfMemoryError` in the log: raise `-Xmx`, and the memory with it.

Your laptop may have fewer CPUs than v-herd.app's box, and then without `MALLOC_ARENA_MAX=2` in the
`Procfile` it measures glibc's share low ([Memory](project-settings.md#memory)).

**An agent can do this for you:** it knows your app. Ask it, for example:

> Size my app's memory for v-herd.app. Ask me how many people will use it at once. Then follow
> https://mvysny.github.io/shepherd-traefik/user/rehearse-locally.html#size-the-memory: rehearse the
> build, run the app with its heap full, drive that many sessions through it with a headless browser,
> and read the peak. Set `-Xmx` in the `Procfile`, and tell me what memory to give the project.

## What this doesn't tell you

v-herd.app runs your app on Heroku's run image, which is smaller than the build image: it has no
compilers and no `git`. An app that calls them at runtime works here and fails there.
