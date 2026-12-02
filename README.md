# Shepherd

Shepherd is a small hosting platform for demos: it polls git repos, builds each one with a buildpack
and runs it as a container at `https://<id>.v-herd.app`, mostly Vaadin apps by Vaadin employees.
It is plain Docker, Traefik and Jenkins on one Linux box, glued by a Bash installer and a Vaadin web
admin where anyone with a vaadin.com Google account registers and runs their own projects.

> **Being rebuilt from the ground up, since 2026-12-01.** The code is still v2's, which builds each app
> from its own `Dockerfile` and installs half by hand; the sections below describe that v2 as it runs today.
> What changes is in [design/ideas/v-herd-next.md](design/ideas/v-herd-next.md). The admin, formerly
> [shepherd-java-client](https://github.com/mvysny/shepherd-java-client), lives here now; that repo stays
> frozen for the Kubernetes-based [shepherd](https://github.com/mvysny/shepherd) until v-herd.eu retires.
> The Dokku and Dokploy attempts, [shepherd2-dokku](https://github.com/mvysny/shepherd2-dokku) and
> [shepherd2-dokploy](https://github.com/mvysny/shepherd2-dokploy), are archived.

## Where things are

| If you want to… | Read |
|---|---|
| run, install or troubleshoot the box, or put your project on it | this file |
| know what one script does, its arguments and env knobs | the comment header at the top of that script, in `installer/` |
| configure the admin, or register a project from the CLI | [The admin](#the-admin-shepherd-web-and-shepherd-cli), below |
| see how the pieces fit together | [design/architecture.md](design/architecture.md) |
| know *why* it's built this way, and what was rejected | [design/decisions.md](design/decisions.md) (`D_` entries) |
| know what Docker, herokuish, Traefik or the PaaS products we didn't pick actually do | [design/research.md](design/research.md) (`R_` entries) |
| test a change before it reaches a real box | [design/testing.md](design/testing.md) |
| see what is still being figured out | [design/ideas/](design/ideas/) — `ls` is the index |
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

Then, from a checkout of this repo on your own machine, with JDK 21 and the Cloudflare token saved
there ([https](#https)):
```bash
$ ./install-box ssh root@v-herd.app
```

It pushes `installer/` to `/opt/shepherd-traefik/installer` on the box and runs `install` there,
then builds the admin here and starts it there. The box needs no checkout of this repo. `install`
installs Docker itself, so there is nothing to `apt install` beforehand. It is intended for Ubuntu
26.04; on anything else, don't run it — read it and replicate its commands by hand. Both prompt for
nothing and are safe to run again (each step runs only when its result is missing), and `install`
**ends by printing a numbered list of manual follow-up steps** (`docker compose up -d`, the
first sign-in). Those steps are not optional and are not repeated here — work through them
from the terminal. Jenkins needs none: `install` builds its image, `shepherd-jenkins`, configured as
code with no setup wizard, and gives its one account a random password in
`/etc/shepherd/jenkins/admin-password`.

Nothing in `/opt/shepherd-traefik` is edited on the box: the next `./install-box` replaces it. A
change goes into this repo and reaches the box by `./install-box` again.

## https

Every app and the admin are on https under one certificate for `*.v-herd.app` and `v-herd.app`,
which Traefik orders from Let's Encrypt over DNS-01 at Cloudflare, where the zone is, and renews by
itself (`design/decisions.md` → `D_wildcard_cert`). It needs two things at Cloudflare:

- the zone's `@` and `*` A records pointing at the box, **DNS only**, not proxied;
- an API token with **Zone / Zone / Read** and **Zone / DNS / Edit**, on the zone `v-herd.app`
  alone, saved on your own machine as `~/.config/shepherd/cloudflare-token`, mode 0600. Where to
  click is in the owner's `cloudflare` skill, «An API token».

`./install-box` refuses to install v-herd.app without that file. It carries the token in its push,
and `install` keeps it on the box as `/etc/shepherd/traefik/cloudflare-token`, root-only, and never
replaces it. A new token: delete that file on the box, run `./install-box` again, then
`docker compose restart traefik` in `/opt/shepherd-traefik/installer`.

Until Traefik holds the certificate, every https request gets its own self-signed fallback; a
failed order shows in `docker logs int_traefik`.

A project's custom domains get a certificate each from Let's Encrypt over HTTP-01, through Traefik's
second resolver, `custom_domains` (`design/decisions.md` → `D_custom_https`), so the box's port 80
must be open to the internet as well as 443. The project's owner points the domain at the box, an
A record or a CNAME; until then Traefik logs `Unable to obtain ACME certificate for domains` for it
at every deploy on the box. After about ten days of that, Let's Encrypt pauses the name, and the
log line then carries a link to Let's Encrypt's portal: open it once the DNS is right.

A custom domain's certificate outlives the domain by up to a week. Traefik never drops a
certificate from `acme.json`, so the weekly `shepherd-clearcache` drops those of the custom domains
no project lists any more. Until then, Traefik still presents a dropped domain's certificate and
renews it if it falls due. The run restarts Traefik when it drops one, which takes every app offline
for that restart, about half a second; a week with no domain dropped restarts nothing. To drop them
sooner, run `shepherd-clearcache` by hand, which also purges every project's build cache.

# Maintenance & Troubleshooting

## Scripts you run

All scripts are plain Bash. `install-box` lives at this repo's root and runs on your own machine; the
rest live in `/opt/shepherd-traefik/installer` on the box, where `install-box` pushes them, and run
as root. **Each one's comment header is its reference documentation** — arguments, env knobs,
prerequisites and warnings live there, not here.

| Script | When you run it |
|---|---|
| `./install-box ssh root@BOX` | on your own machine: to install a fresh box, push a change to `installer/`, or redeploy the admin (see [Installation](#installation)); safe to run again |
| `./install` | run by `install-box`; alone, it converges the box without touching the admin, and only does what is missing |
| `./shepherd-clearcache` | never by hand normally — `install` wires it as a weekly cron; run it manually if the disk fills, or to drop a removed custom domain's certificate now (see [https](#https)) |
| `./uninstall` | to tear the box down. **Kills *all* Docker containers, not just Shepherd's** |

`jenkins/shepherd-build` is **internal**: Jenkins' image carries it, every job runs it as
`shepherd-build PROJECTID`, and the maintainer does not. See its comment header if you're debugging
a build; an edit to it reaches Jenkins only through an image rebuild ([Maintenance](#maintenance)).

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
`int_shepherd` container, from the image `shepherd-admin`, which the box builds with this repo's `Dockerfile`
from what `./install-box` ships ([Updating the Web Admin container](#updating-the-web-admin-container)).

## Configuration

The admin requires a configuration file at `/etc/shepherd/config.json`, which `install` writes once and
never again: from then on it is yours to edit, and the admin only reads it. Its state, every project's
descriptor and the user registry, lives in `/var/opt/shepherd/admin`; that is the admin's, not for hand
editing (see [Updating a project](#updating-a-project)). Example `config.json`:

```json
{
  "memoryQuotaMb": 14102,
  "maxProjectRuntimeResources": {
    "memoryMb": 512,
    "cpu": 1
  },
  "buildResources": {
    "memoryMb": 4096,
    "cpu": 4
  },
  "buildTimeoutMinutes": 15,
  "jenkins": {
    "url": "http://jenkins:8080",
    "username": "admin"
  },
  "hostDNS": "v-herd.app",
  "adminEmail": "mavi@vaadin.com",
  "googleSSOClientId": "433590615467-vfnvcetfq04lk3o78itf153j21jrocvm.apps.googleusercontent.com",
  "ssoOnlyAllowEmailsEndingWith": "@vaadin.com"
}
```

The `memoryQuotaMb` is the memory available both for project runtime and for project builds.
Every project's runtime memory + one build's `buildResources` memory is guaranteed by Shepherd; if a project would be created
that overflows this quota, the project creation is prohibited. Calculate the quota value
as follows: take the total host machine memory, subtract memory for Traefik and the Web Admin, and
finally subtract memory for OS usage (say 200mb). Jenkins needs nothing of its own: it lives inside
`buildResources`, which caps Jenkins and its one build together, and takes about 500mb of it.

Additional configuration options:

* `buildResources`: every build's memory and CPUs, Jenkins' own included, the same for every project; a
  project can't ask for more or less. Each build reads it afresh, so an edit applies at the next build. A box with fewer CPUs
  than `cpu` gives a build all of its own.
* `buildTimeoutMinutes`: how long every build may run before it is killed, read afresh at each build
  too; at most 50. Jenkins aborts any job after 60 minutes regardless, a backstop for a hang outside
  the build.
* `hostDNS`: where Shepherd is running; apps are published at `https://PROJECTID.hostDNS`. Required.
* `adminEmail`: the one admin. Required. At its first start, with no users yet, the Web Admin creates it with a random
  password, written to `/var/opt/shepherd/admin/admin-password` (`sudo cat` it); the log names the file. On v-herd.app
  the admin signs in through Google, and the password is the way in if Google sign-in breaks.
* `googleSSOClientId` (Shepherd-Web only): enable Google SSO login and use this client ID; `install` writes v-herd.app's,
  and none for any other domain, since the client works on `admin.v-herd.app` alone. It is no secret: every login page
  hands it to the browser. See [vaadin-google-oauth](https://mvysny.github.io/vaadin-google-oauth/) for more details.
* `ssoOnlyAllowEmailsEndingWith` (Shepherd-Web only): if not null, only e-mails ending with this string are allowed. Example: `@vaadin.com`. If null or empty, all e-mails are allowed.
Jenkins runs in the same private Docker network as the Web Admin, which talks to it directly at
`http://jenkins:8080`, signing in as `jenkins.username` with the password in
`/etc/shepherd/jenkins/admin-password`. Jenkins reads that file too, at every start, so a new
password is the file deleted, `sudo ./install` run again, and `docker restart int_jenkins int_shepherd`.

Jenkins talks back the same way: each build fetches its caps from the Web Admin and hands it the
built app at `http://int_shepherd:8080/jenkins/`, with the token in
`/etc/shepherd/jenkins/deploy-token`. Both sides read the token at each use, so a new one is the
file deleted and `sudo ./install` run again, with no restart. Traefik doesn't route `/jenkins/`.

## Jenkins' own UI

Jenkins publishes no port and has no route, so reach its UI through an SSH tunnel to its address on
`admin.int`, then open http://localhost:8080 and sign in as `admin` with the password from the file
above:

```bash
$ ip=$(ssh root@v-herd.app "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' int_jenkins")
$ ssh -N -L 8080:$ip:8080 root@v-herd.app
```

Its configuration is `installer/jenkins/casc.yaml`, applied at every start: a setting changed in the
UI is gone after the next restart, so change the file and rebuild the image instead (see
[Maintenance](#maintenance)).

## shepherd-cli

The CLI lives inside the admin's container, and `install` puts a wrapper on root's PATH that runs it there, so
as root on the box:

```bash
$ shepherd-cli stats
$ shepherd-cli -h
```

The CLI sees the container's files, not the host's: hand it a descriptor on stdin, as `-f -`.

`shepherd-cli create -f - < my-project.json` requires the project descriptor json. Here's a very simple example for the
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
    "buildEnv": {
      "VAADIN_OFFLINE_KEY": "q3984askdjalkd9823"
    }
  },
  "publication": {
    "publishOnMainDomain": false,
    "https": true,
    "additionalDomains": [
      "demo.jdbiorm.eu"
    ]
  },
  "additionalServices": [
    {
      "type": "Postgres"
    }
  ]
}
```

The v2 backend supports custom domains, https on them included, but not private repositories or Postgres; the
admin refuses a project that asks for them.

### Updating a project

Do not edit the project's descriptor in place: export it, edit the copy, and hand it back:

```bash
$ shepherd-cli show -p PROJECT_ID > /root/PROJECT_ID.json
$ vim /root/PROJECT_ID.json
$ shepherd-cli update -f - < /root/PROJECT_ID.json && rm /root/PROJECT_ID.json
```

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

The credentials are all ultimately stored in Jenkins, at *Dashboard / Manage Jenkins / Credentials / System / Global credentials*,
reached through the tunnel in [Jenkins' own UI](#jenkins-own-ui).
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

Once you have the key, edit the project in the admin and add the build-time environment variable
`VAADIN_OFFLINE_KEY`, with the license key as its value. The build sees it as an environment variable, as
Vaadin's license check expects, and it lands in no image. Never put it in the repo's own `.env`: anyone who
can read the repo could read the key.

## Memory limit

Pay attention to the runtime memory: it is the hard limit on how much memory the container may use. If the JVM
asks for more, it will be hard-killed by the Linux OOM-killer, without any warning or any log message (only host
OS dmesg will log this). Make sure your `Procfile` runs Java with the `-Xmx???m` VM argument; that way the
app will crash with OutOfMemoryException which should be visible in the logs. The `-Xmx` value should be a bit
lower value than the hard limit, to give a bit of room for JVM itself.

# Maintenance

It's important to keep the host Linux up-to-date, via `apt`. However,
rebooting while Jenkins is building a project is not safe. To safely restart the host machine,
it's best to shut down Jenkins gracefully first.

1. Stop Jenkins, by logging to Shepherd Web, going to `/admin` and clicking the "Shutdown" button.
   Refresh the page until the text "Shutting down" changes to "Shepherd is shut down"
2. Run `sudo reboot`

Jenkins runs as a docker image and is never upgraded via `apt`. Its image, `shepherd-jenkins`, is
built on the box from `installer/jenkins/`: upstream's LTS and the newest of each plugin
`plugins.txt` names, and podman, which runs every build inside it. Jenkins fetches and builds every
registered repo, so keep it current: after shutting the builds down as above, rebuild it on the newest LTS and plugins, and
restart it:

```bash
$ cd /opt/shepherd-traefik/installer
$ docker compose build --pull jenkins && docker compose up -d jenkins
```

The same two commands apply a change to `plugins.txt`, `casc.yaml` or `shepherd-build`, once
`./install-box` has pushed it; for
`shepherd-build` alone, leave out `--pull`, and the LTS and the plugins stay as they are. One
exception: a plugin dropped from `plugins.txt` stays in `/var/opt/shepherd/jenkins_home/plugins` until that folder is
emptied while Jenkins is stopped, and the next start then copies in the image's plugins alone.

## Updating the Web Admin container

From a checkout of this repo on your own machine, the commit you want on the box:

```bash
$ ./install-box ssh root@v-herd.app
```

It builds the admin in production mode, ships it, has the box build the image `shepherd-admin` on
the newest JRE, recreates `int_shepherd` alone, and waits until the admin answers. The admin's menu
names the commit it was built from. It runs the installer too, which on a live box does little or
nothing. A build that hands its app to the admin during the restart fails; its next build
redeploys it.

To patch the admin's JRE with no new build, as root on the box:

```bash
$ cd /opt/shepherd-traefik/installer
$ docker compose build --pull shepherd && docker compose up -d shepherd
```

## Updating Traefik

Traefik is upgraded like any compose service: change its tag in this repo's
`installer/docker-compose.yaml`, push it with `./install-box`, then run `docker compose up -d
traefik` in `/opt/shepherd-traefik/installer` on the box. It runs on the host's network
and joins no app's, so a recreated Traefik routes to every app at once (`D_network_per_project`).
