# nx-runtime — spike: the image a herokuish-built app runs on, in place of herokuish's build image.
#
#   docker build --build-arg HEROKUISH=<image> -t shepherd-runtime - < nx-runtime.Dockerfile
#
# Heroku's run stack, heroku/heroku:24, without compilers or headers, plus what herokuish's
# `/start web` needs on it: herokuish's own binary, `setuidgid` (daemontools, from Ubuntu's
# archive) and `herokuishuser`, uid 32767 as in herokuish's image, whom nx-build builds as. HEROKUISH must
# name the image the build ran on, so /start matches the herokuish that built the app.
ARG HEROKUISH=gliderlabs/herokuish:latest-24
FROM ${HEROKUISH} AS herokuish

FROM heroku/heroku:24
USER root
RUN apt-get update \
 && DEBIAN_FRONTEND=noninteractive apt-get install -y --no-install-recommends daemontools \
 && rm -rf /var/lib/apt/lists/* \
 && groupadd --gid 32767 herokuishuser \
 && useradd --uid 32767 --gid 32767 --home-dir /app --no-create-home --shell /bin/bash herokuishuser
COPY --from=herokuish /bin/herokuish /bin/herokuish
RUN ln -s /bin/herokuish /start && ln -s /bin/herokuish /exec
# USER names whom /start runs the app as; unset, it reads /app's owner.
ENV STACK=heroku-24 BASH_BIN=/usr/bin/bash USER=herokuishuser
CMD ["/start", "web"]
