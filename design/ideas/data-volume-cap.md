# A size cap on each project's `/data`

Filed 2026-12-17, as the data volume's v2: `D_data_volume` shipped with no cap.

## Why

One app can fill the box's disk through its `/data`, and the files outlive a rebuild. "It's easy to
accidentally fill in the whole disk" (the owner). v1's only alarm is the box page's disk meter.

## What to investigate

- **Docker's `local` driver** takes no size for a plain volume on ext4 **[unverified]**.
- **A loop-mounted file per volume**: an ext4 image of the cap's size, handed to the `local` driver
  as `-o type=ext4 -o device=…`, its loop device set up outside Docker and again at every boot
  **[unverified]**.
- **A project quota** on the filesystem under `/var/lib/docker/volumes`: ext4's `project,quota`
  features with the `prjquota` mount option, or XFS's `pquota`. Turning it on for the root
  filesystem is an offline `tune2fs` **[unverified]**.
- **Short of a cap**: each volume's size on the admin's box page, from `docker system df -v`, at the
  cost of walking every volume (`R_cache_volume`); or a mail to the admin past a threshold.
