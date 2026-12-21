---
title: Project settings
parent: Host your app
nav_order: 4
---

# Project settings

Everything you can set on a project lives in the admin: *Projects* → your project →
*Edit*. *Save & Apply* takes effect right away. A change to the branch or the build-time
variables starts a new build; a change to the memory, the runtime variables, `/data` or the domains
restarts the app.

## Co-admins

Colleagues who manage the project with you: they see it in their *Projects*, change its settings,
read its builds' logs, delete it, and get the mail when a build fails. Add each by their @vaadin.com
address, the one they sign in with. A co-admin can add and remove co-admins too. Only
mavi@vaadin.com hands the project to another owner.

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

## Files that outlive a deploy

Your app's disk is a fresh copy of the build at every deploy and every settings change: whatever the
app wrote is gone. What it writes there, in `/tmp` or beside its code, may take 1 GB, and a write past
that fails with `Disk quota exceeded`. Tick *Keep /data across builds*, and the app gets one folder,
`/data`, that stays through builds, settings changes and restarts of the box.

- **Point your app's data folder at `/data`**, with a runtime variable your app reads, such as
  `DATA_DIR=/data`. The path is the same for every project and can't be changed.
- **`/data` starts empty**, and your app can write to it. Files it needs there to start with, it copies
  at its first start itself: from a start script committed to the repo, or in its own code, since the
  [Procfile](prepare-your-repo.md#the-procfile) runs no `&&`.
- **Keep what comes from the repo out of `/data`.** A file copied there once stays as it was, and the
  next commit's version never reaches it; read such files from the build instead.
- **One copy of your app runs at a time**: the old one stops before the new one starts, so a lock
  file, H2's for one, is safe.
- **Clearing the tick deletes `/data`** at the app's next restart, which *Save & Apply* starts right
  away. Deleting the project deletes it too.
- **`/data` holds 1 GB**, beside the app's own files. A write past it fails with `Disk quota exceeded`,
  and the app goes on running.
- **Nothing is backed up, and the disk is everyone's.** Keep only what you can lose, and keep it small;
  an export in the app itself is your backup.

## Build-time environment variables

Variables the build sees, and the app's image never holds: for what the repo must not commit. A
setting that can be public belongs in the repo's `.env` instead
([Prepare your repo](prepare-your-repo.md#env)).

**v-herd.app never writes their values to the build log, and nothing masks them there either.** The
buildpack hands each to your build as an environment variable: if your build prints one, or dumps its
whole environment, the value shows in the log as it is. The log, like the values in the project's
settings, can be read by the project's owner, its co-admins and mavi@vaadin.com.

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

## Push and uploads

Neither has a setting, and neither needs one.

- **Push works over WebSocket**, `@Push` as it comes. The proxy in front of your app puts no idle
  timeout on an open WebSocket, so it never closes a quiet push connection. Should the connection
  drop anyway, say while the box restarts the proxy, Vaadin reopens it within a few seconds and sends
  what it held back.
- **An upload has no size limit, only a time limit**: the proxy waits up to ten minutes for a request
  to arrive, its body included, which carries about 750 MB over a 10 Mbit/s uplink. It is the same for
  every project; ask mavi@vaadin.com if yours needs longer.
- **Your app's own limits still apply.** An upload your app keeps in memory needs room for the whole
  file under its `-Xmx` ([Memory](#memory)). In a Spring Boot app, Spring's multipart limits, 1 MB a
  file and 10 MB a request unless you raise them, apply to a multipart upload, which Vaadin's
  `Upload` sends up to Vaadin 25.0.

A custom domain behind Cloudflare's proxy is held to Cloudflare's own limits as well, on upload size
among others.
