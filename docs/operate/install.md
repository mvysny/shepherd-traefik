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
  **DNS only**, not proxied, so that `v-herd.app` and every `<id>.v-herd.app` reach the box. The records
  are looked after outside this repo: see [Certificates](certificates.md#the-dns-zone).
- **A Cloudflare API token**, saved on your own machine: see
  [Certificates](certificates.md#the-cloudflare-token).
- **A Gmail token**, saved on your own machine, for the failed-build mail: see [Mail](mail.md).
  Without it the box installs all the same, and mails nobody.
- **The hosting provider's firewall** open on :22, :80 and :443. The box runs no firewall of its own.
- **On your own machine**, a checkout of the repo and JDK 21.

## Installing

ssh into the machine as root, update all packages and reboot. Then, from the checkout on your own
machine:

```bash
$ ./install-box ssh root@v-herd.app
```

It builds the admin here, pushes it with `prod-box/` to the box, where `prod-box/` becomes
`/opt/shepherd`, and runs `install` there. The box needs no checkout of the repo, and nothing
installed beforehand: `install` installs Docker itself. Both prompt for nothing and are safe to run
again, since each step runs only when its result is missing.

`install` also gives the box 4 GB of swap, `/shepherd.swap`, unless it has some already. That swap
is for the box's own processes: no app or build swaps, so one that runs out of memory is killed
rather than slowed to a crawl.

`install` also turns on the root disk's ext4 project quota, which caps every project's `/data`, build
cache and app files ([Configuration](configuration.md#the-disk-caps)). ext4 takes it only on a disk
that isn't mounted, so it takes **two reboots**: the first turns the quota on from the boot image,
before the disk is mounted, and the second enforces it. `install` asks for each in its closing lines:
reboot, then run `./install-box` again, twice. Every app is down for a reboot, and Docker starts each
again. `install` touches the disk only if it is ext2, ext3 or ext4, checks before each step, and on
any doubt leaves it as it is and says why; until both reboots are done no project's disk is capped,
and `shepherd-doctor` names the step the caps wait for.

`install` starts Traefik and installs the admin's systemd unit, and **ends by printing what is left
by hand**: the first sign-in, a reboot the quota waits for, and the fix for a token the box lacks. `install-box` then starts the
admin and runs `shepherd-doctor`, which checks the box and ends with `all well`.

## The first sign-in

The admin, `mavi@vaadin.com`, signs in at https://admin.v-herd.app through Google. At its first start
the admin also gives that account a random password, in `/var/opt/shepherd/admin/admin-password`
(`sudo cat` it): the way in if Google sign-in ever breaks. Everyone else with a `@vaadin.com` Google
account registers by signing in.

## The bare domain

`https://v-herd.app` itself hosts nothing: Traefik redirects it, and `http://v-herd.app`, to this
guide.
