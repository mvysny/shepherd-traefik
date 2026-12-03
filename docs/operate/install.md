---
title: Install
parent: Run the box
nav_order: 1
---

# Install

## What it needs

- **A VM with 8 to 16 GB of RAM**, x86-64 or arm64, with a public IPv4 address.
- **Ubuntu 26.04.** `install` is written for it and nothing else; on another distribution, don't run
  it: read it, and replicate its commands by hand.
- **The domain's DNS zone at Cloudflare**, with two `A` records pointing at the VM, `@` and `*`, both
  **DNS only**, not proxied, so that `v-herd.app` and every `<id>.v-herd.app` reach the box.
- **A Cloudflare API token**, saved on your own machine: see [Certificates](certificates.md).
- **The hosting provider's firewall** open on :22, :80 and :443. The box runs no firewall of its own.
- **On your own machine**, a checkout of the repo and JDK 21.

## Installing

ssh into the machine as root, update all packages and reboot. Then, from the checkout on your own
machine:

```bash
$ ./install-box ssh root@v-herd.app
```

It pushes `installer/` to `/opt/shepherd-traefik/installer` on the box and runs `install` there, then
builds the admin here and starts it there. The box needs no checkout of the repo, and nothing
installed beforehand: `install` installs Docker itself. Both prompt for nothing and are safe to run
again, since each step runs only when its result is missing.

`install` starts Traefik and Jenkins, and **ends by printing a numbered list of manual follow-up
steps**, the first sign-in among them. They are not optional, and not repeated here: work through
them from the terminal. Jenkins needs none: `install` builds its image, `shepherd-jenkins`,
configured as code with no setup wizard, and gives its one account a random password in
`/etc/shepherd/jenkins/admin-password`.

## The first sign-in

The admin, `mavi@vaadin.com`, signs in at https://admin.v-herd.app through Google. At its first start
the admin also gives that account a random password, in `/var/opt/shepherd/admin/admin-password`
(`sudo cat` it): the way in if Google sign-in ever breaks. Everyone else with a `@vaadin.com` Google
account registers by signing in.

## The bare domain

`https://v-herd.app` itself hosts nothing: Traefik redirects it, and `http://v-herd.app`, to this
guide.
