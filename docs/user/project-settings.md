---
title: Project settings
parent: Host your app
nav_order: 4
---

# Project settings

Everything you can set on a project lives in the admin: *Projects* → your project →
*Edit*. *Save & Apply* takes effect right away. A change to the branch or the build-time
variables starts a new build; a change to the memory, the runtime variables or the domains restarts
the app.

## Memory

The memory you give a project, at most 512 MB, is a hard limit. **If the app takes more, the Linux
OOM killer kills it**, with no warning and no line in your app's log.

**Java takes up to about 170 MB besides its heap**, and `-Xmx` caps the heap alone. In a Vaadin 25
CRUD demo on Java 21, class metadata, compiled code and the JVM's own tables came to about 130 MB,
and glibc's `malloc` added 15 to 30 MB on top. So set `-Xmx` about 170 MB under the project's
memory. A heap that fills up then fails with an `OutOfMemoryError`, which your app's log shows,
before the kernel kills anything.

A demo's heap stays small: that CRUD demo kept about 25 MB of live data. **320 MB with `-Xmx128m` is
a good start for a Vaadin app**, and demos on v-herd.app run on it. If the log shows an
`OutOfMemoryError`, raise both by the same amount. A Spring Boot app loads more classes; give it
400 MB with `-Xmx200m`.

`env MALLOC_ARENA_MAX=2` in front of the command keeps `malloc`'s share down: it saved 14 MB in that
demo.

Keep it as low as your app allows: every megabyte you take is one that nobody else's demo can use.
[Rehearse locally](rehearse-locally.md) shows what your app takes.

## Runtime environment variables

Variables your app sees when it runs, such as a URL or a feature flag. v-herd.app sets `PORT`
itself.

## Build-time environment variables

Variables the build sees, and the app's image never holds: for what the repo must not commit. A
setting that can be public belongs in the repo's `.env` instead
([Prepare your repo](prepare-your-repo.md#env)).

### Vaadin Pro and Prime components

These need a Vaadin licence key **while the app builds**; a runtime variable is not enough.

1. At [My Licenses](https://vaadin.com/myaccount/licenses), take the **server license key**, not the
   offline development license key: the build runs on a different machine every time, as far as the
   development key can tell.
2. Add it to the project as the build-time environment variable `VAADIN_OFFLINE_KEY`.

Never commit it to `.env` or anywhere else in the repo: anyone who can read the repo could read it.

## Custom domains

Your app is always at `https://<id>.v-herd.app`, unless you untick *Publish the project on the main
domain*. It can also answer at domains of your own, such as `demo.example.com`:

1. **Point the domain at v-herd.app first**: a `CNAME` record to `v-herd.app`, or an `A` record to
   its address.
2. Then add the domain to the project.

With *Use https for additional domains* ticked, each domain gets its own certificate from
Let's Encrypt, and plain http redirects to https. The certificate needs the DNS record from step 1. If
you add a domain before its DNS is right, every attempt to get the certificate fails, and after about
ten days of that Let's Encrypt stops trying for that name until mavi@vaadin.com unblocks it.

Untick it to serve the domains over plain http only, for example behind Cloudflare's proxy, which
handles https for you.
