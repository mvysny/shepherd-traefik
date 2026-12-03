---
title: Project settings
parent: Host your app
nav_order: 4
---

# Project settings

Everything you can set on a project lives in the admin: *Project List* → your project →
*Edit Project*. *Save & Apply* takes effect right away. A change to the branch or the build-time
variables starts a new build; a change to the memory, the runtime variables or the domains restarts
the app.

## Memory

The memory you give a project, at most 512 MB, is a hard limit. **If the JVM asks for more, the
Linux OOM killer kills it**, with no warning and no line in your app's log. So start Java with
`-Xmx` a little under the limit, about 50 MB less, leaving room for the JVM itself. The app then
fails with an `OutOfMemoryError` that shows up in its log instead.

256 MB with `-Xmx200m` is a good start for a Vaadin app; a Spring Boot app may need 350 MB or more.
Keep it as low as your app allows: every megabyte you take is one that nobody else's demo can use.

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
