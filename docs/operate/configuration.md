---
title: Configuration
parent: Run the box
nav_order: 3
---

# Configuration

## config.json

The admin reads `/etc/shepherd/config.json`, which `install` writes once and never again: from then on
it is yours to edit, and the admin only reads it. The admin's own state, every project's descriptor,
each private project's deploy key and the user registry, lives in `/var/opt/shepherd/admin`; that is
the admin's, not for editing by hand (see [shepherd-cli](shepherd-cli.md#updating-a-project)). As
`install` writes it for v-herd.app:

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

The admin refuses an unknown key and won't start.

- `memoryQuotaMb`: the memory for every project's runtime and one build together. Shepherd guarantees
  every project's runtime memory plus one build's `buildResources` memory, and refuses to create a
  project that would overflow the quota. To work it out, take the machine's total memory, then
  subtract the memory for Traefik and the admin, and about 200 MB for the OS. Jenkins needs nothing of
  its own: it lives inside `buildResources`, which caps Jenkins and its one build together, and takes
  about 500 MB of it.
- `maxProjectRuntimeResources`: the most memory and CPU a project may ask for.
- `buildResources`: every build's memory and CPUs, Jenkins' own included, the same for every project;
  a project can't ask for more or less. Each build reads it afresh, so an edit applies at the next
  build. A box with fewer CPUs than `cpu` gives a build all of its own.
- `buildTimeoutMinutes`: how long every build may run before it is killed, read afresh at each build
  too; at most 50. Jenkins aborts any job after 60 minutes regardless, a backstop for a hang outside
  the build.
- `hostDNS`: where Shepherd runs; apps are published at `https://PROJECTID.hostDNS`. Required.
- `adminEmail`: the one admin. Required. At its first start, with no users yet, the admin creates it
  with a random password, written to `/var/opt/shepherd/admin/admin-password`; the log names the
  file. On v-herd.app the admin signs in through Google, and the password is the way in if Google
  sign-in breaks.
- `googleSSOClientId`: enables Google sign-in with this client ID. `install` writes v-herd.app's, and
  none for any other domain, since the client works on `admin.v-herd.app` alone. It is no secret:
  every login page hands it to the browser. See
  [vaadin-google-oauth](https://mvysny.github.io/vaadin-google-oauth/) for more.
- `ssoOnlyAllowEmailsEndingWith`: if set, only e-mails ending with it may sign in, and the first
  sign-in of such an address creates its account. If null or empty, every e-mail may.

## Jenkins and the admin

Jenkins runs in the same private Docker network as the admin, which talks to it directly at
`http://jenkins:8080`, signing in as `jenkins.username` with the password in
`/etc/shepherd/jenkins/admin-password`. Jenkins reads that file too, at every start, so for a new
password: delete the file, run `sudo ./install` again, and `docker restart int_jenkins int_shepherd`.

Jenkins talks back the same way: each build fetches its caps from the admin and hands it the built app
at `http://int_shepherd:8080/jenkins/`, with the token in `/etc/shepherd/jenkins/deploy-token`. Both
sides read the token at each use, so for a new one: delete the file and run `sudo ./install` again,
with no restart. Traefik doesn't route `/jenkins/`.

## Jenkins' own UI

Jenkins publishes no port and has no route, so reach its UI through an SSH tunnel to its address on
`admin.int`, then open http://localhost:8080 and sign in as `admin` with the password from the file
above:

<!-- {% raw %} -->
```bash
$ ip=$(ssh root@v-herd.app "docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' int_jenkins")
$ ssh -N -L 8080:$ip:8080 root@v-herd.app
```
<!-- {% endraw %} -->

Its configuration is `installer/jenkins/casc.yaml`, applied at every start: a setting changed in the UI
is gone after the next restart, so change the file and rebuild the image instead
([Maintenance](maintenance.md#jenkins)).
