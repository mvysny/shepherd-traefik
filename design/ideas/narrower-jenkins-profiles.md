# Narrower AppArmor and seccomp profiles for `int_jenkins`

Opened 2026-12-02, left open when `D_rootless_build` landed. `int_jenkins` runs with
`seccomp=unconfined` and under `shepherd-jenkins`, an AppArmor profile that is `flags=(unconfined)`
but for `userns,`. Both are off, not narrowed: podman needed something each default refuses, and
the spike took the shortest road (`R_nested_podman`). The question is whether two profiles of our
own could confine `int_jenkins` and still let podman build.

Spiked on the testbed 2026-12-03: both work. The run is `design/testing.md` → *narrow-profiles*,
what the tools did is in `R_nested_podman`, and the shapes are below.

## What it would buy

The premise was "defence after a build has escaped its podman container". The spike moved it:

- **The build is already seccomp-filtered** (`Q_build_already_filtered`), by podman's own
  `seccomp.json`, and a filter can't be shed: a build process that escapes its namespaces still
  carries it. Unfiltered today are Jenkins' JVM, git, `shepherd-build`, podman and conmon, so
  the outer seccomp profile guards against **a hole in Jenkins or in git** (a hostile repo's
  clone) more than against an escaped build. From there, `bpf`, `keyctl`, `add_key`,
  `io_uring_setup` and the rest of Docker's list stop reaching the kernel.
- **For the build, seccomp adds little**: podman's profile already refuses `bpf`,
  `perf_event_open`, `add_key`, `userfaultfd`, `kexec_*` and `io_uring_*`. The outer one adds
  `keyctl` and the new mount API.
- **The build has no AppArmor today**: its processes are `crun (unconfined)`, and podman's filter
  allows `unshare` and `mount`, so a build mounts a tmpfs or a procfs in a user namespace of its
  own. Narrowed, every process in `int_jenkins`, the build's included, is under `docker-default`'s
  `/proc` and `/sys` write denials, and mounts only where podman, crun and pasta do.
- **Still not user namespaces**: podman needs them, so either way a build or Jenkins creates one,
  where exploits for unprivileged users most often sit.

## What it would cost

- **seccomp**: Docker's default profile, which is not on the box (dockerd compiles it in), copied
  into `prod-box/` from Ubuntu's `docker.io-app` source (13 KB), plus one rule; and
  `keyring = false` in `containers.conf`. The copy drifts behind Docker: a syscall a later Docker
  allows stays refused here with `EPERM`, which glibc does not fall back from as it does from
  `ENOSYS`. Untried alternative: podman's own `seccomp.json` from the image, which already allows
  the rule's ten syscalls (below) and `keyctl`, answers `ENOSYS` by default and is upgraded with the image, plus
  `sethostname`; but Docker reads the profile from the host, so `install` would copy it out of
  `shepherd-jenkins` after every rebuild.
- **AppArmor**: `docker-default`'s rules, which change rarely, plus `userns,` and about twenty mount
  rules tied to podman's store path, `/run/user/1000` and how crun and pasta set up a container;
  and `default_sysctls = []` in `containers.conf`. One rule stays broad: crun mounts `cgroup2` with
  `MS_REC`, which a rule naming a type can't allow, so the build root's `sys/fs/cgroup/` takes any
  mount.
- **An upgrade that mounts somewhere new fails every build**, loudly: `crun: … Permission denied:
  OCI permission denied` in the build log, the mount named in the audit log or `dmesg`. A refusal
  by one of `docker-default`'s `deny` rules leaves no record.
- `install` already loads `shepherd-jenkins`, so the AppArmor half changes only its content; the
  seccomp half adds a file `docker-compose.yaml` names by path. Neither half was run through
  `install` and `uninstall`.

## The shapes

### `Q_seccomp_shape`

Docker's default profile, unchanged, plus one rule:

```json
{ "names": ["clone", "unshare", "setns", "mount", "umount2", "mount_setattr", "move_mount",
            "open_tree", "pivot_root", "sethostname"],
  "action": "SCMP_ACT_ALLOW", "comment": "rootless podman" }
```

Those ten are exactly what a build logged beyond the profile, besides `keyctl`, all from podman,
crun and pasta; Jenkins, git and Maven logged nothing. `clone3` stays Docker's `ENOSYS`, and the
tools fall back to `clone`. `keyctl`: crun doesn't fall back on `EPERM`, so podman's
`keyring = false` instead, and `keyctl` stays refused for everyone in `int_jenkins`.

### `Q_apparmor_shape`

`template.go`'s `docker-default`, renamed `shepherd-jenkins`, with `abi <abi/4.0>,`, its
`deny mount,` dropped, and:

```
@{store}=/var/opt/shepherd/podman
…
  userns,
  # podman: its store's own mounts, the build's root, and its /dev/shm.
  mount options=(rw,private) -> @{store}/overlay/,
  mount options=(rw,bind) @{store}/overlay/ -> @{store}/overlay/,
  mount fstype=overlay overlay -> @{store}/overlay/*/merged/,
  mount fstype=tmpfs shm -> @{store}/overlay-containers/*/userdata/shm/,
  umount @{store}/**,
  # podman: the build's network namespace, pasta's.
  mount options=(rw,rshared) -> /run/user/1000/netns/,
  mount options=(rw,rbind) /run/user/1000/netns/ -> /run/user/1000/netns/,
  mount options=(rw,rbind) / -> /run/user/1000/netns/netns-*,
  umount /run/user/1000/netns/netns-*,
  # crun: the build container's own mounts, under its root, and the switch into it.
  mount options=(rw,rprivate) -> /,
  umount /,
  mount fstype=(proc,sysfs,tmpfs,devpts,mqueue) -> @{store}/overlay/*/merged/{,**},
  # cgroup2 comes with MS_REC, which a rule naming a type or options cannot allow.
  mount -> @{store}/overlay/*/merged/sys/fs/cgroup/,
  mount options=(rw,bind) -> @{store}/overlay/*/merged/{,**},
  mount options=(rw,rbind) -> @{store}/overlay/*/merged/{,**},
  mount options=(rw,move) -> @{store}/overlay/*/merged/{,**},
  mount options=(rw,private) -> @{store}/overlay/*/merged/{,**},
  mount options=(rw,rprivate) -> @{store}/overlay/*/merged/{,**},
  remount @{store}/overlay/*/merged/{,**},
  pivot_root /var/opt/shepherd/podman/overlay/*/merged/,   # the parser takes no variable here
  # pasta: its own sandbox, an empty tmpfs.
  mount options=(rw,runbindable) -> /,
  mount fstype=tmpfs options=(ro,nosuid,nodev,noexec) -> /tmp/,
  pivot_root /tmp/,
```

`default_sysctls = []`: `docker-default` refuses writes under `/proc/sys` but for `kernel/shm*`,
and crun writes podman's default `net.ipv4.ping_group_range` there. The alternative, a hole in
the `/proc/sys` deny for `net/`, wasn't tried. The template's signal and ptrace rules were enough
for a Jenkins abort and a `docker restart`. The spike ran it with `fstype=(…,cgroup2)` in the
type rule, which the `cgroup2` rule below it made redundant.

### `Q_build_already_filtered`

Yes: every build process reads `Seccomp: 2`, one filter, podman's. Not AppArmor: podman applies
none, rootless.

## Leaning

The idea said "not worth it yet, worth it if `Q_build_already_filtered` says no". It said yes, so
**the seccomp half stays not worth it yet**: it mostly guards Jenkins and git, and costs a
vendored copy of Docker's profile that drifts with every Docker upgrade. **The AppArmor half is
worth weighing on its own**: it confines the build, which has no AppArmor today. Its upkeep follows
podman's mount layout rather than Docker's syscall list, and a miss fails every build loudly. The
trigger for both stays the same: the box building repos from outside Vaadin.
