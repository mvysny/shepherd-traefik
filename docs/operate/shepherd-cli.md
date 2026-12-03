---
title: shepherd-cli
parent: Run the box
nav_order: 5
---

# shepherd-cli

The admin's command line lives inside its container, and `install` puts a wrapper on root's `PATH`
that runs it there, so, as root on the box:

```bash
$ shepherd-cli stats
$ shepherd-cli -h
```

The CLI sees the container's files, not the host's: hand it a descriptor on stdin, as `-f -`.

## Creating a project

`shepherd-cli create -f - < my-project.json` takes the project's descriptor. A very simple one, for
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

## Updating a project

Don't edit the project's descriptor in place: export it, edit the copy, and hand it back:

```bash
$ shepherd-cli show -p PROJECT_ID > /root/PROJECT_ID.json
$ vim /root/PROJECT_ID.json
$ shepherd-cli update -f - < /root/PROJECT_ID.json && rm /root/PROJECT_ID.json
```

That way Shepherd sees what changed, and restarts or rebuilds the project only if the change needs it.
