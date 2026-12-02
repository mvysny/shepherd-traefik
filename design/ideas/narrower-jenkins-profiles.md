# Narrower AppArmor and seccomp profiles for `int_jenkins`

Opened 2026-12-02, left open when `D_rootless_build` landed. `int_jenkins` runs with
`seccomp=unconfined` and under `shepherd-jenkins`, an AppArmor profile that is `flags=(unconfined)`
but for `userns,`. Both are off, not narrowed: podman needed something each default refuses, and
the spike took the shortest road (`R_nested_podman`). The question is whether two profiles of our
own could confine `int_jenkins` and still let podman build.

## What it would buy

Defence in depth after a build has already escaped its podman container: it would stand in
`int_jenkins` as uid 1000, without `CAP_SYS_ADMIN` and without the Docker socket, and its next step
is a kernel bug.

- **seccomp**: Docker's default profile blocks about 40 syscalls with a record of kernel bugs
  behind them (`bpf`, `keyctl`, `perf_event_open`, `add_key` and the like). Today none is blocked.
- **AppArmor**: `docker-default` denies writes to `/proc/sys` and `/sys` and most mounts. Today
  nothing is denied.
- **Not** user namespaces: podman needs them, so no profile can take that surface away, and it is
  where exploits for unprivileged users most often sit.

## What it would cost

- A spike: which syscalls and which mounts podman, crun, conmon and pasta use, on the testbed.
- Two files of ours, which `install` loads and `uninstall` removes, against "off-the-shelf, glued".
- An upgrade of podman, crun or Docker that needs one more syscall or mount fails every build until
  the profile follows. Loudly, at least: a refused mount fails the build (no `fuse-overlayfs`).

## Sketch

- `Q_seccomp_shape`: Docker's default profile plus namespace creation (`clone`/`unshare` with
  `CLONE_NEWUSER` and the other namespace flags), `setns`, `mount`, `umount2`, `pivot_root`? Docker
  allows some of these only with `CAP_SYS_ADMIN`, which `int_jenkins` doesn't have, so the profile
  would allow them unconditionally. `keyctl`: crun makes a session keyring per container; does it
  fall back when refused?
- `Q_apparmor_shape`: `docker-default` plus `userns,` and mount rules for overlay, `proc`, `sysfs`,
  tmpfs and bind mounts under `/var/opt/shepherd/podman` and podman's run directory.
- `Q_build_already_filtered`: does podman apply its own default seccomp filter
  (`/usr/share/containers/seccomp.json`) to the build container when the outer one runs unconfined?
  If so, the build already runs filtered, and what is unfiltered is Jenkins, podman, crun and
  conmon: then a narrower `int_jenkins` buys less. Read `/proc/self/status`'s `Seccomp:` from inside
  a build.

## Leaning

Not worth it yet: the jump from "no socket" to "kernel exploit" was the big gain. Worth it if
`Q_build_already_filtered` says no, or if the box ever builds repos from outside Vaadin.
