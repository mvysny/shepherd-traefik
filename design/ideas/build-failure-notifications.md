# Build-failure mail: the admin sends it from `mavi@vaadin.com`, through the Gmail API

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/build-failure-notifications.md`, where it was
written for a cron poll in front of Dokku. `v-herd-next.md` lists build-failure mail as something
v-herd-next must add. **Decided with the owner on 2026-12-03, and being built**: the recipients
are the ones v2's code already has, and the admin sends the mail, not Jenkins, from what it reads
in Jenkins once a minute. A spike on 2026-12-03 proved the Gmail route works for `v-herd`. Nothing
is open.

## What v2 already has

- **A `Mailer` publisher in every Jenkins job** (`SimpleJenkinsClient.getJobXml`), its recipients
  `Project.emailNotificationSendTo`: the owner plus `additionalAdmins`. `sendToIndividuals` is
  false, so Jenkins never mails the commit's authors. The Mailer plugin mails on a failed build and
  on the first success after one **[unverified on this Jenkins]**.
- **No transport.** The installer configures no SMTP server in Jenkins, so on v2 the publisher
  fires and nothing leaves the box. v-herd.eu's Jenkins mails through Gmail's SMTP with an app
  password; that ends when the box retires.
- **A link to send.** The web admin shows each build's console log (`ProjectBuildsRoute`), behind the
  same login as everything else.
- **No debounce needed.** Jenkins' git trigger builds only on a new commit, so a broken repo fails
  once per commit, not once per poll; nothing to rate-limit.

## Recipients

**The owner and `additionalAdmins`; never the commit's author.** Decided with the returning admin
(shepherd2-dokku, 2026-11-18) and already what the job XML does. The reasons, kept so nobody
re-argues them:

1. **A commit's author email is attacker-controlled.** `user.email` is whatever the committer
   typed. Mailing it makes the box send mail to arbitrary addresses on the strength of a string in
   a git object. Every system that does mail the author first checks the address against an
   account: Travis CI mails committer and author "only if they have access to the repository"; the
   Jenkins `email-ext` `culprits` provider synthesises the address from the committer id and checks
   it against Jenkins' own user registry; GitLab mails the pipeline's creator.
2. **GitHub's own rule for a poll-shaped trigger points at the owner.** A scheduled workflow has no
   actor, so GitHub notifies "the user who initially created the workflow"
   ([docs](https://docs.github.com/en/actions/concepts/workflows-and-actions/notifications-for-workflow-runs)).
3. **The owner is who can act**: raise the build memory, change a build setting, read the log, all
   in the admin.
4. **Bot addresses**: `…@users.noreply.github.com`, dependabot, CI committers. Many real commits
   carry an address nobody reads.
5. **The form holds both to the sign-in domain**, so the box never mails an address nobody vouched
   for.

The counter-argument worth keeping: in a team project the owner is not who broke the build. That is
what `additionalAdmins` is for.

## Transport

**E-mail, sent by the admin, from `mavi@vaadin.com`, through the Gmail API with a refresh token for
only the `gmail.send` scope. The job's `Mailer` publisher goes.** Colleagues trust that address,
Google's filters deliver its mail, and replies reach the owner.

- **Who sends.** The admin, from what it reads in Jenkins; see *How the admin learns of a build*.
  The publisher leaves `getJobXml`, and `mailer` leaves `prod-box/jenkins/plugins.txt`.
- **How it sends.** Two HTTPS POSTs from the JVM, with no library: the refresh token for an access
  token, then the message to Gmail's `users.messages.send`.
- **The token.** `gmail-consent` (built) obtains it once on the dev box, through a consent in the
  Google Cloud project `v-herd`, and saves it as `~/.config/shepherd/gmail-token.json` beside the
  Cloudflare token. The file holds the client and the refresh token in Google's `authorized_user`
  format. Sign-in can't reuse that flow: `GoogleSignInButton` returns an ID token only, never an
  authorization code. So the consent is its own small flow, the one the spike below ran: a
  *Desktop app* OAuth client in `v-herd` and a loopback redirect. The browser lands on a dead
  `127.0.0.1` page whose address the user pastes back, so it works from a headless dev box too.
  `install-box` ships the file as it ships the Cloudflare token, and `install` keeps it as
  `/etc/shepherd/gmail-token.json`, root-only. The admin mounts all of `/etc/shepherd` read-only
  already, and Jenkins mounts only `/etc/shepherd/jenkins`, so no compose change is needed. The
  path is fixed in `LocalFS`, beside the deploy token's. Mail is on exactly when the file is
  there, so the testbed, which gets none, mails nobody.
- **The mail carries a link, not the log.** Build output leaks config, so it never enters a
  mailbox.

**Why the credential lives in the admin and can only send:**

- **Not in Jenkins.** `int_jenkins` is where other people's builds run. A build that escapes its
  podman container runs as Jenkins' own uid 1000 (`D_rootless_build`), which can read Jenkins'
  credential store. Any mail credential there, whatever its address, lets other people's code send
  mail as a vaadin.com address to anyone. That rules out every Jenkins-side transport, not only the
  Mailer plugin, which speaks only SMTP and so can't use a send-only credential anyway.
- **Send-only.** The admin is the box's most exposed service. A stolen `gmail.send` token can send
  as the owner but cannot read the mailbox. An app password, and SMTP's OAuth scope
  `https://mail.google.com/` too, gives access to the whole work mailbox.

**Fallback, should Vaadin's Workspace ever block `gmail.send` for `v-herd` (today it doesn't; see
below): a dedicated account** (say
`shepherd@vaadin.com`), whose app password the admin uses over SMTP. Still the admin, never
Jenkins. The whole-mailbox objection goes away, since that mailbox holds nothing but notifications.
It costs a Workspace licence, a request to IT, 2-step verification on a shared account (whose
phone?) and a `Reply-To:` the owner, since nobody reads its inbox. It doesn't narrow what a thief
can do: send mail as a vaadin.com address. A Google Group added as a "Send mail as" alias on the
owner's account gives a bot-looking From without a licence, but changes nothing about the
credential.

**Rejected:**

- **Jenkins' Mailer with the owner's app password, as v-herd.eu does.** The simplest, with no code
  at all, but it puts a whole-mailbox credential in the container where other people's builds run.
  Its mail is wrong for this box anyway. A failure mail's body carries the console log's last 250
  lines (`MailSender.MAX_LOG_LINES`, read in the plugin's source, 2026-12-03). It links Jenkins'
  build page under its location URL, `http://jenkins:8080/` (`casc.yaml`), which no user can open:
  Traefik never routes Jenkins. Its "back to normal" mail, the one part worth keeping, is a single
  comparison with the previous result, which the admin's task remembers anyway.
- **The Workspace SMTP relay with the box's IP allowed.** No credential and no code, but with no
  credential every process on the box can send. Builds and hosted apps have outbound network (Maven
  needs it), and depending on the relay's allowed-senders setting they could send as any
  vaadin.com user **[unverified: the relay's settings]**. With SMTP authentication instead, it
  needs an account again: the fallback above.
- **A Jenkins plugin that sends through an HTTP API** **[unverified that one exists for Gmail]**.
  Its credential would still sit in Jenkins, and it's one more plugin to keep current.
- **A send-only provider on the box's own domain.** The narrowest key, but mail from an unknown
  domain reads as phishing to vaadin.com, and it adds a vendor.
- **Slack direct messages** need a Slack app approved in Vaadin's workspace. **ntfy** needs every
  recipient to install an app and subscribe to a topic, which nobody will. **Only a red build in
  the admin**: a dashboard nobody opens is not a notification.
- Outbound port 25 is moot: Hetzner blocks it on new accounts **[unverified]**, and the Gmail API
  is HTTPS anyway.

## How the admin learns of a build: it asks Jenkins once a minute

Decided with the owner, 2026-12-03. **A watcher in the admin reads every job's last finished build
once a minute**, one JSON request like the one `getJobsOverview` makes, and compares it with what
it remembers per project:

- **A new build that failed**: a "failed" mail.
- **A new build that passed, after one that failed**: a "fixed" mail. The owner agreed to it: one
  comparison, and it tells the owner the fix took without opening the admin, as v-herd.eu's Mailer
  did.
- **Then** it remembers the build's number and result, a JSON file per project in
  `/var/opt/shepherd/admin` (`D_admin_state`). A project it has never seen is only remembered, so
  the day mail ships it doesn't mail every project already red.

A restart catches up from what it remembered, so no mail is lost or sent twice, and a mail comes up
to a minute late. Jenkins doesn't know mail exists. Deploying stays a push, `shepherd-build`'s two
calls to the admin (`D_deploy_endpoint`), since only a push carries the slug.

**Why not a third call from the build step, "build over"**, the owner's first thought, or the exit
trap's `notify`:

1. **The commonest failure never reaches the build step.** A new private project whose deploy key
   isn't on the forge yet fails in Jenkins' clone, before `shepherd-build` runs, and
   `deploy-key-access-check.md` counts on this very mail.
2. **A lost call is a mail nobody misses.** A call that meets the admin restarting, as every
   `install-box` restarts it, is gone. A failed deploy at least fails the job where the owner
   sees it.
3. **Jenkins' 60-minute backstop may kill the step without its exit trap** **[unverified]**.

A Jenkins plugin that calls a URL after every build (Notification, PostBuildScript) mends 1 and 3,
not 2, and is one more plugin.

## Checked

**Vaadin's Workspace allows `gmail.send` for `v-herd`** (the owner, 2026-12-03, with a throwaway
script on the dev box). The project needed two things: the Gmail API enabled and a *Desktop app*
client. Nothing had to be declared on the consent screen. The consent page asked only to send
mail, and one Accept granted exactly `https://www.googleapis.com/auth/gmail.send`, with a refresh
token. One
`users.messages.send` from `mavi@vaadin.com` to itself landed in the inbox, and revoking the token
afterwards worked. A mail to oneself doesn't test other colleagues' spam filters, but it leaves
through Gmail like any mail the owner writes.

Settled (the owner, in the console, 2026-12-02): the sign-in clients sit in the owner's Google
Cloud project `v-herd`, in Vaadin's organisation, and its consent screen is *Internal*. So the
7-day refresh-token expiry of an *External* app in *Testing* **[unverified]** does not apply. The
project declares no scopes yet, because sign-in needs none.

## When building it

- **The Gmail sender, in `shepherd-java-api`**, so `shepherd-cli` shares it: it reads the token
  file, trades the refresh token for an access token, cached until it expires (about an hour), and
  POSTs the message, with `java.net.http` and no library.
- **The watcher, in `shepherd-web`**, started with the app.
- **The mail**: to the owner and `additionalAdmins`, with a subject like "`<id>`: build #12 failed"
  or "fixed", and a link to the build's log in the admin, `https://admin.<hostDNS>/…`.
- **`uninstall` removes the token**, symmetric with `install`.
- **A refresh token unused for about six months may lapse** **[unverified]**. A box whose builds
  stay green sends nothing for months, so a weekly refresh keeps the token alive.
- **`shepherd-cli notify --test`** proves mail works at install, rather than finding out from the
  one failure that mattered.

## Where this graduates to

The transport, why its credential stays out of Jenkins and sends only, the watcher and why not a
push, and the rejected roads, the relay among them → a `D_` in `design/decisions.md`, the recipient
rule with it. The token file and the consent step → the installer's header and `README.md`'s
requirements. The token's path → `LocalFS`'s doc comment. "How do I check mail still works" →
`README.md` and `docs/operate/`. If the fallback is taken, its account and why → the same `D_`.
