# The doctor fails an app whose container a deploy recreated a moment ago

Seen 2026-12-03 on the testbed (`testing.md` → *build-edges*): `shepherd-doctor` run right after
`hello`'s deploy failed it with "Traefik has no route for hello.shepherd2.test", its container
recreated a second before; run again, it passed. Traefik learns a new container's labels from
Docker's events a moment after its start, and the doctor asked within that moment.

It bites wherever the doctor runs during a deploy: the operator's own run, and `install-box`, which
runs the doctor last and fails on what it finds, while the restarted admin's first poll may be
deploying a commit that moved. The FAIL line is honest about that second, but it fails an install
that went well, and teaches the operator to re-run the doctor rather than read it.

## Ways out

- **Retry the app's check once**, a few seconds later, when its answer is a 404 with no route or a
  502 to 504: cheap, and a real problem still fails.
- **Skip a container that started seconds ago**, `--` with its age, from `docker inspect`'s
  `.State.StartedAt`: no wait, but a container crash-looping under `--restart always` always looks
  young.
- **Ask the admin whether a build or deploy is under way**, through `/api/stats`, and name it on the
  app's line: the admin knows, the doctor doesn't.
- **Leave it**: the doctor is a snapshot, and a second's gap is a true one.

## Open

- `Q_how_long`: how long Traefik takes to route a new container on the box, and whether
  `providers.providersThrottleDuration` sets it; this decides the retry's wait.
- `Q_install_box_only`: whether `install-box` alone should wait for the admin's first poll to settle
  before the doctor, leaving the operator's own run as it is.
