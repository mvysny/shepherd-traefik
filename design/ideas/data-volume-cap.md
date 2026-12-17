# A size cap on each project's disk: `/data`, its build cache and its writable layer

Filed 2026-12-17, as the data volume's v2: `D_data_volume` shipped with no cap. Investigated the same
day on the testbed, Docker 29.1.3 and containerd 2.2.2 on Ubuntu 26.04; every fact about them is in
`R_disk_quota`.

## Why

One app can fill the box's disk through its `/data`, and the files outlive a rebuild. "It's easy to
accidentally fill in the whole disk" (the owner). v1's only alarm is the box page's disk meter. Its
build cache and its container's writable layer can fill the disk too, and are capped alike (the
owner, 2026-12-17).

## Decided (the owner, 2026-12-17)

- **Project quotas on the box's root**, ext4's `project` and `quota` features and the `prjquota`
  mount option, "the simplest solution". Rejected: one image for all volumes, a loop image per
  volume, measuring only.
- **The reboots are acceptable**, defensively: "check that `/` is ext2/3/4 before we run tune2fs …
  I'd rather reboot multiple times, rather than break the OS booting".
- **One global cap on `/data`, 1 GB**: "That should be enough".
- **No migration**: v-herd.app had no data volume on 2026-12-17, so every `data-<id>` is created
  capped.
- **The build cache is capped too**, and **the writable layer too**; sizes below.

## The conversion, two reboots

Each stage is an `install` step that runs only when its result is missing, and asks for a reboot in
its closing block.

1. **The features, from the initrd.** When the root lacks `project` or `quota`, `install` checks on
   the running box that `/` is ext2, ext3 or ext4, that its inodes are 256 bytes, and that dracut
   builds the initramfs; then it adds a dracut module whose `pre-mount` hook runs `tune2fs -O
   project,quota`, rebuilds the initrd and checks with `lsinitrd` that both are in it. The hook
   names the root by UUID, checks its type again with `blkid` before touching it, skips a root that
   already has the features, logs to `/run`, and never fails: on any doubt it does nothing, and the
   box boots as before.
2. **The mount option.** When the root has both features and its fstab line lacks `prjquota`,
   `install` removes the module, rebuilds the initrd, proves the kernel takes the option with `mount
   -o remount,prjquota /`, and only then writes it into fstab. The order is the safety: ext4 refuses
   `prjquota` without `project`, so an fstab line ahead of the features would leave the root
   read-only at boot. A refused remount changes nothing.
3. After the second reboot, the doctor checks that the root's project quota is accounted and
   enforced. Docker decides at its start whether it takes `size`, so the reboot covers that too.

`uninstall` takes `prjquota` out of fstab and the module out if it's still there; the features stay,
since `tune2fs` can't remove them from a mounted root. That bends "nothing but the packages survives
an uninstall", harmlessly. The testbed needs the same two reboots after `testbed install`; its script
can do them.

## The caps: one mechanism, the admin's own project quota (the owner agreed, 2026-12-17)

Docker's `size` is not used, though it works: it is fixed when the volume is created and applied
again at every mount, so a raised key would never reach an existing `/data`, short of copying it into
a new volume (`R_disk_quota`). The writable layer needs our own quota anyway, so all three caps use
it: the admin puts a project on the folder, recursively, and sets the project's limit from
`config.json`, each time it starts the container that writes there. The folders: the volume's
`_data` for `/data` and the build cache, the snapshot folder for the writable layer. The project ID
is the folder's inode number, unique on the root while the folder exists, and Docker allocates none
of its own without `size`. An app over a cap gets "Disk quota exceeded". A capped volume then carries
no options, so it stays in `docker system df -v`, which skips every volume that has some.

- **`/data`**, set before the app's container starts, beside the chown.
- **The build cache**, set before the build's container starts. A full cache fails the build, so the
  cap must sit well above a real one. Today's caches: the only one on
  v-herd.app, `cache-security-status` (Maven), held 352 MB, almost all `.m2`, the weekly clear having
  taken the rest; `R_cache_volume` measured 205 MB for Maven and 1.3 GB for Gradle in 2026-09.
  Cold Maven builds on v-herd.app logged 135 to 266 MB of downloads each. Two of its projects,
  built cold on the testbed: vaadin-on-kotlin (Gradle) left 1017 MB, master-detail-example (Maven)
  347 MB. The box builds 12 projects with Gradle and 11 with Maven.
- **The writable layer**, set between `docker create` and `docker start`, on the snapshot folder with
  its `fs` and its `work`: Docker ignores `--storage-opt size` with the containerd store. Set on part
  of the folder, every write in the app fails "Invalid cross-device link".

The admin runs as `shepherd` under `NoNewPrivileges`, so it does this through Docker, as it does the
chown: a `--privileged --pid=host` one-off container that `nsenter`s the host and runs its `chattr`
and `/usr/sbin/xfs_quota` (tried, 2026-12-17).
  - What the apps write today (v-herd.app, `docker ps -s`, 2026-12-17): 90 kB to 2.8 MB each, after
    6 to 12 days up. Jetty's and Tomcat's work folders, JVM perf data and herokuish's `bashenv` in
    `/tmp`; vaadin-prototypr keeps its workspace in `/app` (2.8 MB, `/data`'s first user), and
    security-status an H2 database, `/app/.security-status/drafts.mv.db`, which a rebuild loses.

## The sizes (the owner agreed, 2026-12-17)

- **Writable layer: 1 GB**, the same as `/data`: about 350× the largest seen, room for uploads
  buffered in `/tmp`, and still a small fraction of the disk.
- **Build cache: 3 GB**: over twice the largest seen, 1.3 GB, leaving room for a Gradle upgrade
  during the week (another distribution of about 150 to 300 MB in `.gradle/wrapper`) and changing
  dependencies before the Sunday clear. 23 caches all full would take 69 GB of the 268 GB free.

## The keys (the owner agreed, 2026-12-17)

Flat in `config.json`, a unit in the name, as `memoryQuotaMb` and `buildTimeoutMinutes` are:
`dataVolumeMb` 1024, `buildCacheMb` 3072, `writableLayerMb` 1024. Each has its value as a default in
`Config.kt`, since `install` never rewrites `config.json` and v-herd.app's has none of them; `install`
also writes all three into a new box's file, where they are seen and edited.

**A key is only ever raised** (the owner, 2026-12-17). Lowered under what a folder holds, the cap
would leave the folder over it: the app's writes would fail, and a full cache would fail every build
until the Sunday clear.

**Raising one** (the owner agreed, 2026-12-17): the operator edits `/etc/shepherd/config.json`, which the admin reads at
each use, and restarts the admin with `systemctl restart shepherd-admin`. At its start the admin sets
the current limits on every running project's folders, so the apps keep running, their caps raised.
The limit of an existing project takes a new value with no restart of the container, and the project
ID on the folders stays as it was. Without the admin's restart, each project picks the new value up
at its next build or restart. Untested: that a running app writes past its old limit at once.

## On deployment

- Remind the owner to tell security-status's owner that the app's H2 database,
  `/app/.security-status/drafts.mv.db`, is in the writable layer: every rebuild loses it, and it now
  counts against the 1 GB layer cap; *Keep /data across builds* keeps it (the owner, 2026-12-17).
