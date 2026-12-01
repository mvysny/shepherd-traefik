# Shepherd (Traefik)

> **Being rebuilt from the ground up, since 2026-12-01**, as the next Shepherd: apps built by a buildpack
> rather than from their `Dockerfile`, installed fresh on v-herd.app. Until then this file describes v2 as it
> runs today. The admin, formerly [shepherd-java-client](https://github.com/mvysny/shepherd-java-client), now
> lives here too.

Builds given git repos periodically and automatically deploys them to a Linux box running
[Traefik](https://traefik.io).
Serves as a homebrew "replacement" for Heroku, to publish your own pet projects.
Built with off-the-shelf tools: Jenkins and Traefik.

How this works:

* All apps run as docker images.
* Traefik listens on https 443 (or http 80 in toy mode) and proxies requests to appropriate docker images.
* Jenkins rebuilds project Docker images and restarts docker containers automatically.
* Docker service [keeps the docker containers up-and-running](https://mvysny.github.io/vaadin-docker-service/)
* The Shepherd Web Admin (`shepherd-web`, in this repo) allows easy Shepherd administration via a browser.

In more details:
* You have a DNS domain, e.g. `foo.com`, pointing to your machine.
* The machine runs Traefik which [proxies requests](https://mvysny.github.io/2-vaadin-apps-1-traefik/) to appropriate docker images.
  * Apps are then published at `myapp23.foo.com`
  * Traefik also unwraps https to http and uses Let's Encrypt to obtain and update https certificates.
* Jenkins runs in Docker like all other hosted apps, at `jenkins-admin.foo.com`
  * Traefik routes to Jenkins like to any other app.
  * To isolate Jenkins from other apps for security reasons, Jenkins runs on its own private Docker network, `admin.int`
  * Needs to be accessible from outside, so that plugins can be upgraded; also we can't restart Jenkins when there are ongoing builds...
  * Jenkins simply runs `/opt/shepherd-traefik/installer/shepherd-build PROJECTID` to rebuild the project and to start the docker container.
  * Jenkins **polls** each repo on a schedule rather than waiting for a push, so that Shepherd can host repos
    you don't own; see `D_poll_scm` in [DECISIONS.md](DECISIONS.md).
* Shepherd Web Admin runs in Docker as well, hosted at `admin.foo.com`
  * Also runs on private Docker network `admin.int`
* A https certificate for the wildcard DNS is obtained automatically by Traefik: [2 Vaadin apps 1 Traefik](https://mvysny.github.io/2-vaadin-apps-1-traefik/)
* Every project runs in docker container:
  * The main web service exposes port 8080 and has its own private network, which keeps the apps separated.
  * The docker container is named `shepherd_PROJECTID`; the docker image is named `shepherd/PROJECTID`; the docker network is named `PROJECTID.shepherd`
  * TODO Postgres Service

> Note: the [previous Vaadin Shepherd](https://github.com/mvysny/shepherd) ran the same thing on Kubernetes;
> this rewrite uses plain Docker + Traefik instead. Why, and what replaced each piece of Kubernetes:
> `D_kubernetes` and `D_docker_traefik` in [DECISIONS.md](DECISIONS.md).

## Where things are documented

| If you want to… | Read |
|---|---|
| run, install or troubleshoot this box | this file |
| know what one script does, its arguments and env knobs | the comment header at the top of that script |
| know *why* it's built this way, and what was rejected | [DECISIONS.md](DECISIONS.md) (`D_` entries) |
| know whether an off-the-shelf PaaS could replace it | [COMPARISON.md](COMPARISON.md) (`R_` requirements + product survey) |
| configure the admin, or register a project from the CLI | [The admin](#the-admin-shepherd-web-and-shepherd-cli), below |
| change the code without breaking something remote | [AGENTS.md](AGENTS.md) |

## Minimum requirements:

* A VM with 8-16 GB of RAM; both x86-64 and arm64 works. Ideally with a public ipv4 address.
* Fairly new Linux distribution, ideally Debian-based. Perfect is Ubuntu latest LTS, at least 24.04, so that
  all necessary apps are available in apt repository.
  * Docker 24 or higher, in order to be able to use docker build caches.
* A DNS domain, with the ipv4 "A" DNS record pointing to your VM.
  * Two "A" records are needed, with name "@" and "*" so that wildcard domains will work as well.

# Installation

ssh into the machine as root & update all packages & reboot.

Clone this project on the target machine, into `/opt` — the path matters, since it is what
`docker-compose.yaml` bind-mounts into Jenkins:
```bash
$ cd /opt && git clone https://github.com/mvysny/shepherd-traefik && cd shepherd-traefik
```

Then run the installer from its directory:
```bash
$ cd installer && sudo ./install
```

It installs Docker itself, so there is nothing to `apt install` beforehand. It is intended for
Ubuntu 24.04+; on anything else, don't run it — read it and replicate its commands by hand. It
prompts twice for ENTER, and **ends by printing a numbered list of manual follow-up steps** (the
`docker` group id for `docker-compose.yaml`, the Jenkins first-run wizard, your DNS domain). Those
steps are not optional and are not repeated here — work through them from the terminal.

## https

Configure Traefik to use https via Let's Encrypt in DNS wildcard mode:
[2 Vaadin Apps 1 Traefik](https://mvysny.github.io/2-vaadin-apps-1-traefik/).

# Maintenance & Troubleshooting

## App routes 502 after restarting Traefik (missing networks)

**Symptom:** an app's router shows up in the Traefik dashboard, but requests to it return **502**.

**Cause:** Traefik can only route to a container whose network it *shares*, and a
`docker compose up` / recreate brings Traefik back attached only to `admin.int` — silently dropping
every per-app `*.shepherd` attachment.

**Fix:** reconnect it. Idempotent, safe to run repeatedly, restarts Traefik if anything changed:

```bash
$ /opt/shepherd-traefik/installer/shepherd-traefik-connect-networks
```

**Avoid it:** prefer `docker restart int_traefik` over a compose recreate — a plain restart preserves
the existing attachments.

The full account of the failure mode is the `WHY THIS IS NEEDED` block at the top of that script;
why apps get a network each at all is `D_network_per_project` in [DECISIONS.md](DECISIONS.md).

## Scripts you run

All scripts live in `/opt/shepherd-traefik/installer` and are plain Bash. **Each one's comment header is its
reference documentation** — arguments, env knobs, prerequisites and warnings live there, not here.
Run them as root.

| Script | When you run it |
|---|---|
| `./install` | once, to provision a fresh box (see [Installation](#installation)) |
| `./shepherd-traefik-connect-networks` | after any Traefik recreate, or on a 502 (above) |
| `./shepherd-clearcache` | never by hand normally — `install` wires it as a weekly cron; run it manually if the disk fills |
| `./uninstall` | to tear the box down. **Kills *all* Docker containers, not just Shepherd's** |

`shepherd-build PROJECTID` is **internal**: Jenkins calls it, the maintainer does not. See its
comment header if you're debugging a build.

# Adding Your Project To Shepherd

> Tip: the admin ([below](#the-admin-shepherd-web-and-shepherd-cli)) is a far easier way to add your projects.
> This way also works, but is more low-level, requires you to write docker compose yaml config files and fiddle with Jenkins,
> and is more error-prone. shepherd-cli calls this project anyway, but its project config file is far simpler.

Shepherd expects the following from your project:

1. It must have `Dockerfile` at the root of its git repo.
2. The Docker image can be built via the `docker build --no-cache -t test/xyz:latest .` command;
   The image can be run via `docker run --rm -ti -p8080:8080 test/xyz` command.
3. You can now register the project to Shepherd. **Continue to the "Adding a project" chapter** below.

Generally, all you need is to place an appropriate `Dockerfile` to the root of your project's git repository.
See the following projects for examples:

1. Gradle+Embedded Jetty packaged as zip: [vaadin-boot-example-gradle](https://github.com/mvysny/vaadin-boot-example-gradle),
   [vaadin14-boot-example-gradle](https://github.com/mvysny/vaadin14-boot-example-gradle),
   [karibu-helloworld-application](https://github.com/mvysny/karibu-helloworld-application),
   [beverage-buddy-vok](https://github.com/mvysny/beverage-buddy-vok),
   [vok-security-demo](https://github.com/mvysny/vok-security-demo)
2. Maven+Embedded Jetty packaged as zip: [vaadin-boot-example-maven](https://github.com/mvysny/vaadin-boot-example-maven)
3. Maven+Spring Boot packaged as executable jar: [Liukuri](https://github.com/vesanieminen/ElectricityCostDashboard),
   [my-hilla-app](https://github.com/mvysny/my-hilla-app).

## Maven+WAR

For Maven+war project, please use the following `Dockerfile`:

```dockerfile
# 1. Build the image with: docker build --no-cache -t test/xyz:latest .
# 2. Run the image with: docker run --rm -ti -p8080:8080 test/xyz

# The "Build" stage. Copies the entire project into the container, into the /app/ folder, and builds it.
FROM maven:3.9.1-eclipse-temurin-17 AS BUILD
COPY . /app/
WORKDIR /app/
RUN mvn -C clean test package -Pproduction
# At this point, we have the app WAR file in
# at /app/target/*.war
RUN mv /app/target/*.war /app/target/ROOT.war

# The "Run" stage. Start with a clean image, and copy over just the app itself, omitting gradle, npm and any intermediate build files.
FROM tomcat:10-jre17
COPY --from=BUILD /app/target/ROOT.war /usr/local/tomcat/webapps/
EXPOSE 8080
```

If your app fails to start, you can get the container logs by running:
```bash
$ docker exec -ti CONTAINER_ID /bin/bash
$ cat /usr/local/tomcat/logs/localhost.*
```

## Vaadin Addons

Vaadin addons are set up in a bit of an anti-pattern way:

* They package as jar, with the addon code only;
* The routes are packaged in the `src/test/` folder;
* They run via `mvn jetty:run`

The downside is that there's no support for production, and running via `mvn jetty:run`
requires Maven+Maven Repo+node_modules to be packaged in the docker image, increasing its size.

The solution is to:

* Replace Jetty with [Vaadin Boot](https://github.com/mvysny/vaadin-boot), adding Vaadin Boot as a test-scope dependency
* Creating a `Main.java` in `src/test/java/` which runs the app in Vaadin Boot.
* Creating Dockerfile which is able to build and run such app.

See [#16](https://github.com/mvysny/shepherd/issues/16) for more details; example project can be found at [parttio/breeze-theme](https://github.com/parttio/breeze-theme).

For addons that run via test-scoped Spring Boot, see the `Dockerfile` of the [parttio/parity-theme](https://github.com/parttio/parity-theme) example project.

# The admin: shepherd-web and shepherd-cli

The Web Admin and the CLI are the three Gradle modules in this repo: `shepherd-java-api` (the Kotlin library
both are built on), `shepherd-web` and `shepherd-cli`. They require Java 21. In v2 the Web Admin runs as the
`int_shepherd` container, from the image `mvysny/shepherd-java:latest` that this repo's `Dockerfile` builds.

## Configuration

The admin requires a configuration file at `/etc/shepherd/java/config.json`, which `install` writes. Example
contents:

```json
{
  "memoryQuotaMb": 14102,
  "concurrentJenkinsBuilders": 1,
  "maxProjectRuntimeResources": {
    "memoryMb": 512,
    "cpu": 1
  },
  "maxProjectBuildResources": {
    "memoryMb": 2500,
    "cpu": 2
  },
  "jenkins": {
    "url": "http://jenkins:8080",
    "username": "admin",
    "password": "admin"
  },
  "hostDNS": "mydomain.me",
  "shepherdHome": "/opt/shepherd-traefik/installer"
}
```

The `memoryQuotaMb` is the memory available both for project runtime and for project builds.
Every project's runtime memory + the build memory is guaranteed by Shepherd; if a project would be created
that overflows this quota, the project creation is prohibited. Calculate the quota value
as follows: take the total host machine memory, subtract memory for Jenkins (by default 512mb), for Traefik
and the Web Admin, and finally subtract memory for OS usage (say 200mb).

Additional configuration options:

* `hostDNS`: where Shepherd is running; apps are published at `https://PROJECTID.hostDNS`.
* `googleSSOClientId` (Shepherd-Web only): enable Google SSO login and use this client ID. See [vaadin-google-oauth](https://mvysny.github.io/vaadin-google-oauth/) for more details.
* `ssoOnlyAllowEmailsEndingWith` (Shepherd-Web only): if not null, only e-mails ending with this string are allowed. Example: `@vaadin.com`. If null or empty, all e-mails are allowed.
* `shepherdHome`: where the installer's scripts live on the box; each Jenkins job calls `shepherd-build` from there.

Jenkins runs in the same private Docker network as the Web Admin, which talks to it directly at
`http://jenkins:8080`.

## shepherd-cli

Build the CLI via `./gradlew shepherd-cli:build`, then scp `shepherd-cli/build/distributions/*.zip` to the box,
unzip it and run the `shepherd-cli` binary. In v2 it is also inside the admin's container:

```bash
$ docker exec -ti -w /opt/shepherd-cli/bin int_shepherd ./shepherd-cli stats
```

`shepherd-cli create` requires the project descriptor json. Here's a very simple example for the
[vaadin-boot-example-gradle](https://github.com/mvysny/vaadin-boot-example-gradle) project:

```json
{
  "id": "vaadin-boot-example-gradle",
  "description": "vaadin-boot-example-gradle",
  "gitRepo": {
    "url": "https://github.com/mvysny/vaadin-boot-example-gradle",
    "branch": "master"
  },
  "owner": {
    "name": "Martin Vysny",
    "email": "mavi@vaadin.com"
  },
  "runtime": {
    "resources": {
      "memoryMb": 256,
      "cpu": 1.0
    }
  },
  "build": {
    "resources": {
      "memoryMb": 2048,
      "cpu": 2.0
    }
  }
}
```

A more complex example:

```json
{
  "id": "jdbi-orm-vaadin-crud-demo",
  "description": "JDBI-ORM example project",
  "gitRepo": {
    "url": "https://github.com/mvysny/jdbi-orm-vaadin-crud-demo",
    "branch": "master",
    "credentialsID": "c4d257ce-0048-11ee-a0b5-ffedf9ffccf4"
  },
  "owner": {
    "name": "Martin Vysny",
    "email": "mavi@vaadin.com"
  },
  "runtime": {
    "resources": {
      "memoryMb": 256,
      "cpu": 1.0
    },
    "envVars": {
      "JDBC_URL": "jdbc:postgresql://postgres-service:5432/postgres",
      "JDBC_USERNAME": "postgres",
      "JDBC_PASSWORD": "mysecretpassword"
    }
  },
  "build": {
    "resources": {
      "memoryMb": 2048,
      "cpu": 2.0
    },
    "buildArgs": {
      "offlinekey": "q3984askdjalkd9823"
    },
    "dockerFile": "vherd.Dockerfile"
  },
  "publication": {
    "publishOnMainDomain": false,
    "https": true,
    "additionalDomains": [
      "demo.jdbiorm.eu"
    ],
    "ingressConfig": {
      "maxBodySizeMb": 2,
      "proxyReadTimeoutSeconds": 360
    }
  },
  "additionalServices": [
    {
      "type": "Postgres"
    }
  ]
}
```

The v2 backend supports custom domains but not private repositories, https on custom domains, ingress settings
or Postgres; the admin refuses a project that asks for them.

### Updating a project

The project config json files are located at `/etc/shepherd/java/projects/PROJECT_ID.json`.
Do not edit the file in-place: copy it to `/root/`, edit it there, then run `./shepherd-cli update -f /root/file.json` then delete it from /root/.
That way, Shepherd can track what has been changed, and can restart the project quickly if need be.

## Private Repositories & Credentials

Private repositories may need private SSH key to access them. For example:

* A private GitHub repository `foo-repo`. A GitHub user `foo-user` is created and a private SSH key is generated for him.
  The `foo-user` then needs to be invited to the private repository, in order to gain read-only access.
  Shepherd will have knowledge of the private SSH key. That way, Shepherd can impersonate the `foo-user` and can access `foo-repo`.

Every credential has a unique identifier which needs to be passed in via the `credentialsID` in the config json file.
Before that, the credential needs to be registered:

* Either the Shepherd admin can do that directly, by creating the credential in Jenkins directly,
* or the users can create their own credentials, via the Java functions offered by the `ShepherdClient` Java class (TBD)

The credentials are all ultimately stored in Jenkins, at *Dashboard / Manage Jenkins / Credentials / System / Global credentials*.
Every credential should contain information on which files it contains (e.g. `/root/.ssh/id_rsa`) and where it is used
(e.g. GitHub user `foo-user`).

## Enabling Additional Services

### PostgreSQL database

Adding a persistent postgresql database (not supported by the v2 backend yet):

1. Add the `Postgres` additional service to the project descriptor JSON: `"additionalServices": [{"type": "Postgres"}]`
2. Configure your app to connect to the `jdbc:postgresql://postgres-service:5432/postgres` URL, with the `postgres` username and `mysecretpassword` password.

# Tips and Tricks

## Vaadin Offline Key

For Vaadin Pro/Prime components you'll need a Vaadin License. The license must be present during
the **build time**; adding `VAADIN_OFFLINE_KEY` to runtime environment variables is not enough.

The license can be obtained at [My Licenses](https://vaadin.com/myaccount/licenses). You'll need the "Server license key",
NOT the "Offline development license key" since the Machine ID changes unpredictably in CI/CD Docker environment.

Once you have the key, edit the project in the admin and add the build argument
`offlinekey` with the value of the license key itself.

> Note: the name of the build argument can be anything, but you need to correctly refer to it in your `Dockerfile.`

Then, in your `Dockerfile`, you'll fetch the license key from the build argument into an environment variable:
```dockerfile
ARG offlinekey
ENV VAADIN_OFFLINE_KEY=$offlinekey
```
To test, build your app via
```bash
$ docker build -t test/xyz:latest --build-arg offlinekey=the_license_key .
```

Find the working `Dockerfile` example in the [vaadinplus](https://github.com/anezthes/vaadinplus) project.

## Memory limit

Pay attention to the runtime memory: it is the hard limit on how much memory the container may use. If the JVM
asks for more, it will be hard-killed by the Linux OOM-killer, without any warning or any log message (only host
OS dmesg will log this). Make sure to have your Dockerfile run Java with the `-Xmx???m` VM argument; that way the
app will crash with OutOfMemoryException which should be visible in the logs. The `-Xmx` value should be a bit
lower value than the hard limit, to give a bit of room for JVM itself.

# Maintenance

It's important to keep the host Linux up-to-date, via `apt`. However,
rebooting while Jenkins is building a project is not safe. To safely restart the host machine,
it's best to shut down Jenkins gracefully first.

1. Stop Jenkins, by logging to Shepherd Web, going to `/admin` and clicking the "Shutdown" button.
   Refresh the page until the text "Shutting down" changes to "Shepherd is shut down"
2. Run `sudo reboot`

Jenkins runs as a docker image and is never upgraded via `apt`. It is never exposed to public:
only Shepherd-Web has access to Jenkins, and therefore it's not important to keep Jenkins up-to-date.

## Updating the Web Admin container

1. `cd /opt/shepherd-traefik/installer`
2. `docker compose pull`
3. `docker compose up -d --no-deps shepherd`

Docker will re-create shepherd container from the newest image, and will automatically
join it to the correct 'admin.int' network.

Note that you must not update Traefik this way too, since docker compose will drop all container network bindings,
which means that Traefik won't be able to route to apps.
TODO Shepherd-Web could update Traefik and reconnect it to all app networks - investigate.
