# shepherd-runtime — the image every hosted app runs on (D_buildpack in design/decisions.md).
#
#   docker build --pull -t shepherd-runtime /opt/shepherd-traefik/installer/runtime
#
# Heroku's run stack, heroku/heroku:24, without the build stack's compilers and headers, plus what
# herokuish's `/start web` needs on it: herokuish's own binary and daemontools' `setuidgid`, both
# taken from the herokuish image, and `herokuishuser` with uid and gid 32767 as in that image.
# `shepherd-build` builds as that user and moves the built /app onto this image. `setuidgid` comes
# from the herokuish image rather than apt: that image is Ubuntu 24.04 too, the binary needs only
# libc, and the build then depends on the two images alone, not on Ubuntu's archive answering.
#
# The herokuish pin lives here and nowhere else: the label shepherd.herokuish names the image this
# one took /start from, and the admin hands `shepherd-build` exactly that image to build on, because
# /start must be the build's own herokuish. A bump is this line, then a rebuild of this image; each
# app moves onto it at its next build. `--pull` takes the run stack's newest OS patches with each
# rebuild. The name is fully qualified: the build's podman, as Debian configures it, searches no
# registry for a short name (R_nested_podman).
ARG HEROKUISH=docker.io/gliderlabs/herokuish:latest-24@sha256:a2de8c47c5ac7d936a752757b27d3b36f2224cd57a64cfb433c59bc1f4f7caf1

FROM ${HEROKUISH} AS herokuish

FROM heroku/heroku:24
ARG HEROKUISH
LABEL shepherd.herokuish=${HEROKUISH}
USER root
COPY --from=herokuish /bin/herokuish /bin/herokuish
COPY --from=herokuish /usr/bin/setuidgid /usr/bin/setuidgid
RUN groupadd --gid 32767 herokuishuser \
 && useradd --uid 32767 --gid 32767 --home-dir /app --no-create-home --shell /bin/bash herokuishuser \
 && ln -s /bin/herokuish /start && ln -s /bin/herokuish /exec
# USER names whom /start runs the app as; unset, it would read /app's owner.
ENV STACK=heroku-24 BASH_BIN=/usr/bin/bash USER=herokuishuser
CMD ["/start", "web"]
