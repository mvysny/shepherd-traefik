# Making a Vaadin build fast, and small enough, under herokuish

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/vaadin-build-under-herokuish.md`, written in
2026-09 for Dokku's herokuish builder. The build step is ours now (`D_buildpack`, `BuildWorker`), so
the cache lives at herokuish's default `/tmp/cache` in the volume `cache-<id>`, not Dokku's
`/cache`, and every platform-side fix is ours to make in the build step, not a Dokku setting.

**The state of play.** Maven and Gradle are warm and per project, enforced: the Java buildpack keeps
Maven's repository and the Gradle buildpack the whole `GRADLE_USER_HOME` inside the cache
(`R_herokuish`), and rebuilds were measured warm (a Maven app 169 s cold, 29 s warm). **The open
half is Vaadin's frontend build**: Node, `npm install` and Vite, which neither buildpack caches.

**What changed since the Dokku note.** It said every app on that box used Vaadin's pre-compiled
production bundle, so no frontend build ran at all, measured on a Vaadin 25.2 app in 2026-09. The
2026-11-19 trial disagrees: `karibu-helloworld-application`, Gradle and Vaadin 25.2.8, runs Node in
`vaadinBuildFrontend`, and Node is what the kernel killed when 2 GB was too little
(`R_vaadin_builds`, `R_memory_cap`). So the frontend costs time on every rebuild **and** memory under
the cap, which is why a build gets 3 GB (`D_buildpack`).

## Facts that shape every candidate

- **The cache is writable by the build**: herokuish chowns the cache path to its unprivileged build
  user and runs `bin/compile` as that user (`R_herokuish`).
- **The build step writes the env dir**, one file per variable (`R_herokuish`). So a box-wide
  default is one more file our build step writes for every project, and needs nothing in the repo.
  That settles the Dokku note's `.env` question: a committed `.env` hard-coding a platform path was
  only ever the fallback for a box-side setting Dokku might not pass to the build, and ours does.
- **`~/.vaadin`, where Vaadin downloads its Node, is never cached.** During a Maven build
  `user.home` is the build directory, `/tmp/build`, since the Java buildpack exports
  `-Duser.home=${build_dir}` (`R_cache_volume`). Under Gradle it is `/app`: that is `$HOME` during
  the build (`R_herokuish`) and `herokuishuser`'s home in `/etc/passwd`
  ([`include/default_user.bash` at v0.11.28](https://github.com/gliderlabs/herokuish/blob/v0.11.28/include/default_user.bash)),
  so whichever of the two Java reads **[src]**. Either way it is outside the cache volume.
- **herokuish wipes and moves exactly those two directories**
  ([`include/buildpack.bash` at v0.11.28](https://github.com/gliderlabs/herokuish/blob/v0.11.28/include/buildpack.bash))
  **[src]**: before the compile, `rm -rf /app && cp -r /tmp/app /app`, then `cp -r /app/. /tmp/build`;
  after it, `_move-build-to-app` runs `rm -rf /app/*` and `mv /tmp/build/* /app` under `dotglob`,
  dotfiles included, and all of it under `set -eo pipefail`. So Maven's `.vaadin` moves into the
  image, Gradle's is deleted, and the next build's fresh checkout has neither.
- **Vaadin has no knob for where `~/.vaadin` lives** (checked against the Vaadin 24 docs,
  2026-09-10): Node is installed into `~/.vaadin/node`, found globally, or installed project-locally
  by `frontend-maven-plugin`. `requireHomeNodeExec` only forces the `~/.vaadin` choice; moving it
  means moving `user.home`, or making `~/.vaadin` a link.
- **A system Node is out of reach**: `heroku/heroku:24-build` ships no language runtimes **[docs]**,
  and the Node buildpack exports no `PATH` for the next buildpack **[src]**.

## The candidates, best first

### 1. Don't build the frontend: Vaadin's pre-compiled production bundle

Vaadin 24.1+ skips npm and Vite entirely when the app uses no add-ons with frontend customisations
and no custom JS or TS **[docs]**. For an app that qualifies, the whole problem is
absent, the build fits a smaller cap, and the migration guide should say: **stay on the default
bundle.** An app that does customise can commit its compiled bundle from `src/main/bundles/`, as
Vaadin's own guidance suggests, and stay off 2 and 3.

`Q_why_frontend`: why does karibu run the frontend build? A theme, an add-on with frontend code, or
the Gradle plugin's defaults; if it is avoidable, the recipe says how, and the build has room to
spare under its 3 GB.

### 2. Warm the npm cache

```
npm_config_cache=/tmp/cache/npm        # a build-time config var, written by the build step for every project
```

`npm_config_*` variables are npm configuration by definition, and `/tmp/cache` is the project's own
volume. It doesn't stop `npm install` running, but stops it going to the network. Watch for:

- **pnpm**: if an app configures Vaadin to use pnpm, the knob is its store, not `npm_config_cache`.
- **`.npmrc` is worse**: recent pnpm stopped expanding env vars in a repository's `.npmrc` as a
  supply-chain fix **[docs]**, and Vaadin's recommended `.gitignore` excludes `.npmrc` anyway.

### 3. Move `~/.vaadin` into the cache volume

**A symlink, recommended.** `BuildWorker` puts `app/.vaadin -> /tmp/cache/.vaadin` into the input
tar beside the checkout, and the build container's `sh -c` runs `mkdir -p /tmp/cache/.vaadin` before
`/build`. `cp -r` copies a symlink as a symlink, so the link lands in both `/app` and `/tmp/build`:
one link covers Gradle's `~` and Maven's. `rm -rf` and `mv` take the link and leave its target, so
the cache survives the wipes and the image carries a dangling link instead of a Node toolchain
**[unverified]**. It needs nothing in the repo, and isolation holds: each project's link points
into its own volume. Watch for:

- **The target has to exist** before Vaadin creates the directory, since `Files.createDirectories`
  throws on a link to nothing; hence the `mkdir`, and herokuish then chowns it with the rest of the
  cache to `herokuishuser` **[unverified]**.
- **The same trick covers npm's cache**, `~/.npm`, `$HOME` being `/app` under both buildpacks;
  candidate 2 is the simpler knob for that.

Proved by one testbed run on karibu (Gradle) and one on a Maven Vaadin app: the second build of each
logs no Node download, and the image holds no Node.

**Moving `user.home` instead**, the first idea here. For Maven, `-Duser.home=/tmp/cache/home` in
`MAVEN_CUSTOM_OPTS`: the buildpack puts its own
`-Duser.home` in `MAVEN_OPTS` and then appends `MAVEN_CUSTOM_OPTS` on Maven's command line, and
Maven copies command-line `-D` properties into system properties, so ours should win
**[unverified]**. Check it doesn't move the `settings.xml` lookup somewhere unhelpful. The catch:
`MAVEN_CUSTOM_OPTS` is also where a repo's recipe goes, in its `.env` (`D_buildpack`;
`R_vaadin_builds`' Maven Vaadin Boot recipe sets it), so a box-wide value written to the env dir
would fight the repo's for the one variable **[unverified which wins]**: it has to be appended, not
replace it.

For Gradle, `user.home` is `$HOME`, `/app`, and the Gradle buildpack refuses `JAVA_OPTS` and
`JAVA_TOOL_OPTIONS` from the env dir (`R_cache_volume`), so moving it takes another route: the
symlink, or a property the Vaadin Gradle plugin reads **[unverified that one exists]**.

**Not a volume mounted over `~/.vaadin`**, the platform-side fix this note first proposed: the wipes
go through it. Mounted at `/app/.vaadin`, `rm -rf /app` empties the volume and then fails on the
mount point; it sits in an `&&` list, which `set -e` ignores, so the `cp` of the checkout is skipped
and the build runs on an empty tree. Mounted at `/tmp/build/.vaadin`, the `mv` of a mount point
fails (`EBUSY`), and with it the build **[inferred from src, unverified]**.

### Also check: what the image keeps

The app's image is `/app` on `shepherd-runtime` (`D_buildpack`): the checkout as the build left it,
moved there from the build directory, while whatever the build wrote under `$HOME` is deleted by
that move (`R_herokuish`). So under Maven, where `~/.vaadin` sits in the build directory, a
downloaded Node ships in the image, and under either buildpack so does the project's `node_modules`
**[inferred, unverified]**: every app image would carry a Node toolchain it never runs. The symlink
of 3 takes the Node out; `node_modules` stays. The Maven app's image held only the JDK, `target/`
and its sources (`R_herokuish`), so it downloaded none; karibu's has not been looked at.

## Rejected: a `heroku/nodejs` + `heroku/java` multi-buildpack

The obvious idea, and it doesn't work, recorded so nobody re-derives it:

- the Node buildpack's cache bracket opens and closes inside **its own** compile, before Maven runs,
  so what Maven creates is saved by nobody;
- it **prunes devDependencies** at the end of that compile, removing the Vite that Vaadin then
  reinstalls;
- it writes no `export` file carrying `PATH` **[src]**, so the Node it installed isn't on Maven's
  `PATH`;
- `heroku-buildpack-multi` **fails the whole build** if any listed buildpack's `detect` fails **[src]**,
  so it hard-requires a committed `package.json`.

What it would have bought, `node_modules` and the npm cache kept in the cache dir, is real, which is
why the idea keeps looking attractive. The ordering kills it.

## Memory, the other half

A build gets 3 GB (`D_buildpack`); these levers are for an app that outgrows it: Node's heap
(`NODE_OPTIONS=--max-old-space-size=…` as a build-time var), the Gradle daemon's (the buildpack
starts one at `-Xmx512m`, `R_herokuish`), and Kotlin's compiler daemon. Each is a box-wide default
the build step can write, and each is a measurement on the testbed before it is a decision.

## Where this graduates to

herokuish's wipes and moves, and what the box shows about 2 and 3 → `design/research.md`
(`R_herokuish`, `R_vaadin_builds`); the recommendation to stay on the bundle, and any recipe →
`docs/user/prepare-your-repo.md`; box-wide build variables and the symlink → `BuildWorker`'s doc
comment. Then delete this file.
