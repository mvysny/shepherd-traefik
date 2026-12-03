# Build-failure mail: the admin sends it from `mavi@vaadin.com`, through the Gmail API

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/build-failure-notifications.md`, where it was
written for a cron poll in front of Dokku. `v-herd-next.md` lists build-failure mail as something
v-herd-next must add. **Decided with the owner on 2026-12-03, and half built**: the recipients
are the ones v2's code already has, and the admin sends the mail, not Jenkins. A spike on
2026-12-03 proved the Gmail route works for `v-herd`.

**Built, 2026-12-03**: `gmail-consent`; the token's road to the box (`install-box`, `install`,
`uninstall`, `LocalFS.gmailTokenFile`); `GmailSender` and `Mail` in the admin's `backend` package;
`shepherd-cli test-mail`; the job's `Mailer` publisher and the `mailer` plugin gone. Nothing sends a
build's mail yet, and the doctor doesn't check the token.

**On hold (the owner, 2026-12-03): the watcher**, *How the admin learns of a build* below. The builder
may be taken in-house, Jenkins replaced by our own, and then the watcher would be rewritten: a
builder of our own knows when a build ends, so the question whether to push or to poll opens again,
reasons and all.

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
  The publisher has left `getJobXml`, and `mailer` `prod-box/jenkins/plugins.txt`.
- **How it sends** (`GmailSender`, built). Two HTTPS POSTs from the JVM, with no library: the
  refresh token for an access token, cached until a minute before it expires, then the message to
  Gmail's `users.messages.send`. A 400 there is a `MailRejectedException`, never worth a retry; any
  other failure, a lapsed token's `invalid_grant` among them, is an `IOException` worth one.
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

## How the admin learns of a build: it asks Jenkins once a minute (on hold)

Decided with the owner, 2026-12-03, and put on hold the same day: see the top. **A watcher in the
admin reads every job's last finished build once a minute**, one JSON request like the one
`getJobsOverview` makes, and compares it with what it remembers per project:

- **A new build that failed**: a "failed" mail. An aborted one too: Jenkins' 60-minute backstop or
  a Jenkins restart, and no app came of it either.
- **A new build that passed, after one that failed**: a "fixed" mail. The owner agreed to it: one
  comparison, and it tells the owner the fix took without opening the admin, as v-herd.eu's Mailer
  did.
- **Then** it remembers the build's number and result, a JSON file per project in
  `/var/opt/shepherd/admin` (`D_admin_state`), and forgets a deleted project's.

A restart catches up from what it remembered, so no mail is lost or sent twice, and a mail comes up
to a minute late. Jenkins doesn't know mail exists. Deploying stays a push, `shepherd-build`'s two
calls to the admin (`D_deploy_endpoint`), since only a push carries the slug.

What a draft of it on 2026-12-03 showed, worth keeping for whoever writes it:

- **Jenkins' `lastCompletedBuild`, not `lastBuild`**: a build that has started hides the one that
  just failed.
- **Only the very first poll is silent**, the one that finds no state folder, so the day mail
  starts it doesn't mail every project already red. A project seen for the first time later is new,
  and its first build's failure must be mailed: the deploy key not on the forge yet fails exactly
  so.
- **A failed send leaves the project's state alone**, so the next poll tries again; a
  `MailRejectedException` doesn't, since it would fail the same way every minute. One project's
  failure must not stop the others'.
- **Two builds that finish within one poll count as one**: the poll sees the later alone. A failure
  fixed within a minute mails nobody, which is fine.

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

## Still to build

- **The watcher, in `shepherd-web`**, started with the app, or whatever an in-house builder makes of
  it.
- **The mail**: to the owner and `additionalAdmins`, with a subject like "[v-herd.app] `<id>`: build
  #12 failed" or "passed again", and a link to the builds page, `https://admin.<hostDNS>/project/builds/<id>`.
- **A weekly `GmailSender.refresh()`**, run by whatever runs the watcher: Google drops a refresh
  token unused for six months, and a box whose builds stay green sends nothing for that long.
- **The doctor** could flag v-herd.app without `/etc/shepherd/gmail-token.json`, once a missing token
  costs a mail.
- **`docs/operate/`**: the consent step and `shepherd-cli test-mail`, held back until mail goes out,
  since the guide leaves out what isn't built.

## Where this graduates to

The transport, why its credential stays out of Jenkins and sends only, the watcher and why not a
push, and the rejected roads, the relay among them → a `D_` in `design/decisions.md`, the recipient
rule with it. The token file and the consent step → the installer's header (done) and
`docs/operate/install.md`. The token's path → `LocalFS`'s doc comment (done). "How do I check mail
still works", `shepherd-cli test-mail` → `docs/operate/shepherd-cli.md`. If the fallback is taken,
its account and why → the same `D_`.
