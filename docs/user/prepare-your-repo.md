---
title: Prepare your repo
parent: Host your app
nav_order: 2
---

# Prepare your repo

v-herd.app builds your app with a [Heroku buildpack](https://devcenter.heroku.com/articles/buildpacks)
and runs it the way Heroku would. A few small files at the root of your repo tell the buildpack what
to build and how to start it.

**A `Dockerfile` is never read.** If your repo has one, from v-herd.eu for example, it can stay;
v-herd.app ignores it. What replaces each of its lines is in
[Coming from a Dockerfile](#coming-from-a-dockerfile).

## What the repo needs

| File | What it says | When |
|---|---|---|
| `pom.xml`, or `build.gradle` / `build.gradle.kts` | how to build; v-herd.app picks the buildpack by it | always |
| `Procfile` | how to start the app: one `web:` line | always |
| `system.properties` | which JDK: `java.runtime.version=21` | any Java app |
| `.env` | settings for the buildpack, such as `MAVEN_CUSTOM_GOALS` | when the defaults don't do |
| `gradlew` and `gradle/wrapper/` | Gradle itself; the buildpack has none of its own | Gradle |

All of them committed: v-herd.app builds your commit, not your working tree.

### The Procfile

One line, naming the command that starts your app:

```
web: env SERVER_PORT=$PORT java -Xmx128m -jar target/my-app.jar
```

- **The process type must be `web`.** That is the one v-herd.app starts.
- **Listen on `$PORT`.** v-herd.app sets it, today to 8080; read the variable rather than counting on
  the number. Vaadin Boot and Spring Boot take the port from `SERVER_PORT`, hence the `env` above.
- **The line isn't run by a shell.** `$PORT` and other variables are expanded, and then the command
  runs as it is: no pipes, no `&&`. A leading `VAR=value` makes the app fail to start, so put `env`
  in front of a command that needs a variable.
- **No wildcards.** `-cp lib/*` turns into one argument per jar before `java` sees it, quoted or not,
  and `java` takes the second jar for the main class. Start a script that sets the classpath instead,
  as [Vaadin Boot, Maven](#vaadin-boot-maven) does.
- **Set `-Xmx`**, and leave Java room for itself besides it: see [Memory](project-settings.md#memory).

### system.properties

```
java.runtime.version=21
```

Without it you get the newest LTS JDK, 25 today, and your app moves to the next LTS on the first build
after it is released.

### .env

Settings for the buildpack, one `NAME=value` per line. They are part of how your app builds, so they
belong in the repo, next to the code. The recipes below show which ones you may need.

**Never put a secret in `.env`**, such as the Vaadin licence key: anyone who can read the repo can read
it. Secrets go into the project's build-time environment variables in the admin; see
[Vaadin Pro and Prime components](project-settings.md#vaadin-pro-and-prime-components).

### Which buildpack

v-herd.app uses the Java buildpack for a `pom.xml` and the Gradle buildpack for a `build.gradle` or
`build.gradle.kts`, each at a fixed release. It refuses a repo with neither.

To use a different buildpack, name it in `.env` as `BUILDPACK_URL=<its git URL>#<release tag>`, or as
the one line of a `.buildpacks` file. Add the tag: without it, every build takes whatever the
buildpack's main branch holds that day.

## Recipes

### A plain Java app, Maven

The Java buildpack runs `mvn -DskipTests clean dependency:list install`, through `./mvnw` if your repo
has the wrapper. An app that packages into a runnable jar needs nothing else. Here is
[hello-maven](https://github.com/mvysny/shepherd-traefik/tree/main/testbed/hello-maven), the smallest
app v-herd.app builds:

```
# Procfile
web: java -Xmx64m -jar target/hello-maven.jar

# system.properties
java.runtime.version=21
```

### Vaadin Boot, Maven

The recipe of [vaadin-boot-example-maven](https://github.com/mvysny/vaadin-boot-example-maven) and
[vaadin-boot-example-maven-tomcat](https://github.com/mvysny/vaadin-boot-example-maven-tomcat), on
Vaadin 25:

```
# .env
MAVEN_CUSTOM_GOALS=clean package
MAVEN_CUSTOM_OPTS=-DskipTests

# Procfile
web: env SERVER_PORT=$PORT JDK_JAVA_OPTIONS=-Xmx128m target/my-app-1.0-SNAPSHOT-zip/bin/app

# system.properties
java.runtime.version=21
```

It runs the app as Maven packages it, so your repo needs the packaging too. Copy these from
vaadin-boot-example-maven:

- the `maven-assembly-plugin` block of
  [`pom.xml`](https://github.com/mvysny/vaadin-boot-example-maven/blob/master/pom.xml), which runs the
  assembly in `package`;
- [`src/main/assembly/zip.xml`](https://github.com/mvysny/vaadin-boot-example-maven/blob/master/src/main/assembly/zip.xml),
  whose `dir` format leaves the app unpacked in `target/<artifactId>-<version>-zip/`;
- [`src/main/scripts/app`](https://github.com/mvysny/vaadin-boot-example-maven/blob/master/src/main/scripts/app),
  the start script, with your own main class in it. Commit it executable.

Why each piece is needed:

- The path in the Procfile spells out your `pom.xml`'s artifact id and version, since it can't hold a
  wildcard. Change it with either.
- `JDK_JAVA_OPTIONS` is how `-Xmx` reaches the `java` that the script starts.
- `zip.xml` leaves out `vaadin-dev` and everything it brings in: Vaadin's development-mode tooling,
  which a production app has no use for.
- `lib/` holds the project's own jar, not `target/classes`: only the jar carries
  `flow-build-info.json`, the file that switches Vaadin Boot to production mode.
- The script starts `java` with `exec`, so the app gets the stop signal and shuts down cleanly.

If your `pom.xml` has a `production` profile, as Vaadin 24 projects do (check with
`grep '<id>production</id>' pom.xml`), add `-Pproduction` to `MAVEN_CUSTOM_OPTS`. Vaadin 25 projects
have no such profile and need nothing more. The profile has run on v-herd.app in a Spring Boot app
([Spring Boot](#spring-boot)), not yet in a Vaadin Boot one.

### Vaadin Boot, Gradle

The Gradle buildpack runs `./gradlew stage`, so your build needs a `stage` task that installs the app
and builds Vaadin for production. As
[vaadin-boot-example-gradle](https://github.com/mvysny/vaadin-boot-example-gradle) does it, in
`build.gradle.kts`:

```kotlin
vaadin {
    productionMode = gradle.startParameter.taskNames.contains("stage")
}
tasks.register("stage") {
    group = "build"
    dependsOn("installDist")
}
```

Production mode keyed on the task's name keeps your own `./gradlew run` a development build. Then:

```
# settings.gradle.kts
rootProject.name = "my-app"

# Procfile
web: env SERVER_PORT=$PORT JAVA_OPTS=-Xmx128m build/install/my-app/bin/my-app

# system.properties
java.runtime.version=21
```

- `settings.gradle.kts` must name the root project. Otherwise Gradle names it after the folder it
  builds in, which on v-herd.app is not your repo's name, and the path in the Procfile is wrong.
- `installDist`, from Gradle's `application` plugin, leaves a start script at
  `build/install/<name>/bin/<name>`, which takes the JVM's options from `JAVA_OPTS`.
- Commit `gradlew` and `gradle/wrapper/`.

### One module of a multi-module Gradle build

When the app is one module of a bigger build, such as a library's demo, the `Procfile`,
`system.properties` and `gradlew` still sit at the repo's root, and so does `stage`, since the
buildpack runs `./gradlew stage` there. Have it install the app's module, here one called `demo`, as
[vaadin-tab-scope](https://github.com/mvysny/vaadin-tab-scope) does for its `testapp` module and
[vaadin-on-kotlin](https://github.com/mvysny/vaadin-on-kotlin) for `vok-example-crud`:

```kotlin
// build.gradle.kts, the root's
tasks.register("stage") {
    group = "build"
    dependsOn(":demo:installDist")
}

// demo/build.gradle.kts
vaadin {
    productionMode = gradle.startParameter.taskNames.contains("stage")
}
```

```
# Procfile
web: env SERVER_PORT=$PORT JAVA_OPTS=-Xmx128m demo/build/install/demo/bin/demo
```

- The module reads the task names the whole build started with, so the root's `stage` still switches
  it to production mode.
- The install folder and the start script are named after the module, not the root project, so here
  `rootProject.name` doesn't change the Procfile's path.

### Spring Boot

As [vaadin-spring-karibu-testing](https://github.com/mvysny/vaadin-spring-karibu-testing), a Spring
Boot app on Vaadin 24, builds with Maven:

```
# .env
MAVEN_CUSTOM_OPTS=-DskipTests -Pproduction

# Procfile
web: env SERVER_PORT=$PORT java -Xmx200m -jar target/my-app-1.0-SNAPSHOT.jar

# system.properties
java.runtime.version=21
```

- The buildpack's own `install` builds the jar, which Spring Boot's Maven plugin repackages with every
  dependency inside, so `-jar` is all the Procfile needs. Name the jar in full: the line has no
  wildcards.
- `-Pproduction` switches on Vaadin 24's production profile. `MAVEN_CUSTOM_OPTS` replaces the
  buildpack's default, `-DskipTests`, so keep that in. Vaadin 25's Spring Boot projects have no such
  profile; they haven't been tried on v-herd.app yet.
- Give the project 400 MB of memory ([Memory](project-settings.md#memory)).

### Vaadin add-ons

An add-on whose demo lives in `src/test` and runs with `mvn jetty:run` has no recipe yet. Ask
mavi@vaadin.com.

## Coming from a Dockerfile

| What the `Dockerfile` did | What does it here |
|---|---|
| `FROM eclipse-temurin:21-…` picked the JDK | `system.properties`: `java.runtime.version=21` |
| `RUN mvn … -Pproduction` built the app | the buildpack's own build, adjusted in `.env` ([Recipes](#recipes)) |
| `CMD java -jar …` started it | the `Procfile`'s `web:` line |
| `EXPOSE 8080` | nothing; listen on `$PORT` |
| `ARG` or `ENV VAADIN_OFFLINE_KEY` | a build-time environment variable in the admin ([Vaadin Pro and Prime components](project-settings.md#vaadin-pro-and-prime-components)) |
| `RUN --mount=type=cache …` | nothing: every project gets a build cache of its own, kept between builds |

## Before you register

[Rehearse the build locally](rehearse-locally.md): the same build v-herd.app runs, on your own machine,
in a minute instead of a round of commits. Then commit everything it needed, and check with
`git status` that nothing is left out.
