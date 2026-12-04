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

The memory you give a project, at most 512 MB, is a hard limit. It holds Java's heap, which `-Xmx`
caps, and what Java takes for itself besides the heap. The two fail differently when they run short:

- **The heap is too small:** Java throws an `OutOfMemoryError`, and your app's log shows it.
- **Too little is left for Java itself:** the Linux OOM killer kills the app, with no warning and no
  line in its log. It restarts over and over, and its log just stops.

So be generous with Java's own share, and frugal with the heap.

**Java's own share depends on what your app loads, not on how many people use it:** class metadata,
compiled code and the JVM's own tables, plus what glibc's `malloc` keeps. Use grows the heap instead,
by the size of each session. Rules of thumb, from the Vaadin demos on v-herd.app, on Java 21:

| Your app | Java's own share | Memory | `-Xmx` |
|---|---|---|---|
| a small Vaadin Boot demo | about 100 MB | 256 MB | `-Xmx128m` |
| one that adds an ORM, REST, Kotlin or a few libraries | 150 to 170 MB | 320 MB | `-Xmx128m` |
| Spring Boot | more; not measured yet | 400 MB | `-Xmx200m` |

For more people at once, raise `-Xmx`, and the memory with it, by the size of a session times the
sessions you expect at the same time. A Vaadin session takes from a few hundred KB to a few MB, so a
demo rarely needs more than the table gives.

**Always set `-Xmx`.** Without it the buildpack gives the heap 80 % of the memory, which leaves Java
too little for itself.

`env MALLOC_ARENA_MAX=2` in front of the command keeps `malloc`'s share down. It matters more on
v-herd.app than on your laptop: glibc keeps more memory pools the more CPUs it sees, and your app sees
all 16 of the box's, though it runs on one.

These numbers move with the JDK, the libraries and your app. **Measure yours:**
[Size the memory](rehearse-locally.md#size-the-memory) shows how, and an agent can do it for you.
Keep the memory as low as your app allows: every megabyte you take is one that nobody else's demo can
use.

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
