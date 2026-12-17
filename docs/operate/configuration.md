---
title: Configuration
parent: Run the box
nav_order: 4
---

# Configuration

## config.json

The admin reads `/etc/shepherd/config.json`, which `install` writes once and never again: from then on
it is yours to edit, and the admin only reads it. The admin's own state, every project's descriptor,
each private project's deploy key and the user registry, lives in `/var/opt/shepherd/admin`; that is
the admin's, not for editing by hand (see [shepherd-cli](shepherd-cli.md#updating-a-project)). As
`install` writes it for v-herd.app, on a machine with 32 GB:

```json
{
  "memoryQuotaMb": 31744,
  "maxProjectRuntimeResources": {
    "memoryMb": 512,
    "cpu": 1
  },
  "buildResources": {
    "memoryMb": 4096,
    "cpu": 4
  },
  "buildTimeoutMinutes": 15,
  "dataVolumeMb": 1024,
  "buildCacheMb": 3072,
  "writableLayerMb": 1024,
  "hostDNS": "v-herd.app",
  "adminEmail": "mavi@vaadin.com",
  "googleSSOClientId": "433590615467-vfnvcetfq04lk3o78itf153j21jrocvm.apps.googleusercontent.com",
  "ssoOnlyAllowEmailsEndingWith": "@vaadin.com"
}
```

The admin refuses an unknown key and won't start.

- `memoryQuotaMb`: the memory for every project's runtime and one build together. Shepherd guarantees
  every project's runtime memory plus one build's `buildResources` memory, and refuses to create a
  project that would overflow the quota. `install` works it out from the machine's memory, less
  256 MB for the OS, 256 MB for Traefik and 512 MB for the admin: on 32 GB that is 31 GB, and the
  projects' runtimes share 27 GB of it beside the build's 4 GB.
- `maxProjectRuntimeResources`: the most memory and CPU a project may ask for.
- `buildResources`: every build's memory and CPUs, the same for every project;
  a project can't ask for more or less. Each build reads it afresh, so an edit applies at the next
  build. A box with fewer CPUs than `cpu` gives a build all of its own.
- `buildTimeoutMinutes`: how long every build may run before it is killed, read afresh at each build
  too; at most 50. The admin kills a build still running after 60 minutes regardless, a backstop for
  a hang the build's own deadline can't reach.
- `dataVolumeMb`, `buildCacheMb`, `writableLayerMb`: the caps on each project's `/data`, its build
  cache and its app's own files, the same for every project; see [The disk caps](#the-disk-caps). A
  `config.json` written before them gets these values.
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

## The disk caps

Each project's `/data`, its build cache and what its app writes beside its code, its writable layer,
each hold at most `dataVolumeMb`, `buildCacheMb` and `writableLayerMb`. A write past a cap fails with
`Disk quota exceeded` in that app or build alone, and the box's disk keeps its room. The admin sets a
cap as it starts the app or the build, through the root disk's ext4 project quota, which `install`
turns on ([Install](install.md#installing)); `sudo shepherd-doctor` checks every running app's.

**Only ever raise a cap.** Lowered under what a folder holds, it would fail every write there, and a
full build cache every build until the weekly emptying. To raise one:

```bash
$ sudo nano /etc/shepherd/config.json   # say "dataVolumeMb": 2048
$ sudo systemctl restart shepherd-admin
```

As the admin starts, it gives every running app the caps `config.json` holds, with no restart of the
apps; only an app that was never capped, one that runs since before the quota, is restarted, capped.
Without the admin's restart, each app gets them at its next build or restart, and each build
cache at its next build.

## The admin

The admin runs on the host as the systemd unit `shepherd-admin`, as the user `shepherd`, and listens
on `127.0.0.1:8080` alone; Traefik routes `admin.v-herd.app` there, and leaves `/api` out. Its log:

```bash
$ sudo journalctl -u shepherd-admin
```

`config.json`, the API token and the Gmail token are root's and readable by the group `shepherd`, the
admin's. `install` checks that at every run, so if saving `config.json` left the admin unable to read
it, run `sudo ./install` again.

`shepherd-cli` and `shepherd-doctor` call the admin's control API at `http://127.0.0.1:8080/api/`,
with the token in `/etc/shepherd/api-token`. The admin reads it at every request, so for a new one:
delete the file and run `sudo ./install` again, with no restart.
