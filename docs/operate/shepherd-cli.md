---
title: shepherd-cli
parent: Run the box
nav_order: 6
---

# shepherd-cli

The admin's command line is a script on root's `PATH`, which `install` links there: each verb asks
the admin's control API on the box's own `127.0.0.1:8080`. As root on the box:

```bash
$ shepherd-cli stats
$ shepherd-cli -h
```

A descriptor is a file on the box, `-f FILE`, or stdin, `-f -`, which takes one from your own
machine: `ssh root@v-herd.app shepherd-cli create -f - < my-project.json`. The admin must be up; when
it isn't, `shepherd-doctor` says why.

## Creating a project

`shepherd-cli create -f my-project.json` takes the project's descriptor. A very simple one, for
[vaadin-boot-example-gradle](https://github.com/mvysny/vaadin-boot-example-gradle):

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

A fuller one, with runtime and build-time environment variables and a custom domain over plain http:

```json
{
  "id": "jdbi-orm-vaadin-crud-demo",
  "description": "JDBI-ORM example project",
  "gitRepo": {
    "url": "https://github.com/mvysny/jdbi-orm-vaadin-crud-demo",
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
    },
    "envVars": {
      "GREETING": "Hello from v-herd.app"
    }
  },
  "build": {
    "buildEnv": {
      "VAADIN_OFFLINE_KEY": "the server license key"
    }
  },
  "publication": {
    "publishOnMainDomain": false,
    "https": false,
    "additionalDomains": [
      "demo.jdbiorm.eu"
    ]
  }
}
```

## A private project

A private repo takes its SSH clone URL and `"private": true`, and nothing else; the descriptor never
holds a key:

```json
  "gitRepo": {
    "url": "git@github.com:vaadin/my-demo.git",
    "branch": "main",
    "private": true
  },
```

`create` makes the project's deploy key and prints it last, with the repo's page where its owner adds
it, read-only ([Private repos](../user/private-repos.md)):

```
my-demo clones with this deploy key: its repo's owner adds it, read-only, at https://github.com/vaadin/my-demo/settings/keys
ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAI… shepherd@v-herd.app
```

Until the key is on the repo, the project's builds fail with `Permission denied (publickey)`.
`shepherd-cli deploy-key -p PROJECT_ID` prints the key again, and with `--new` replaces it first; the
repo's owner then swaps the new one in. Its private half lives in
`/var/opt/shepherd/admin/deploy-keys/<id>`, and the admin polls and clones with it; the build never
sees it.

## Updating a project

Don't edit the project's descriptor in place: export it, edit the copy, and hand it back:

```bash
$ shepherd-cli show -p PROJECT_ID > /root/PROJECT_ID.json
$ vim /root/PROJECT_ID.json
$ shepherd-cli update -f /root/PROJECT_ID.json && rm /root/PROJECT_ID.json
```

That way Shepherd sees what changed, and restarts or rebuilds the project only if the change needs it.

Export it afresh each time. The file replaces the whole descriptor, and one without
`"dataVolume": true` under `runtime`, such as an older export of a project whose owner has since
ticked *Keep /data across builds*, deletes the app's `/data` at the restart that follows.
