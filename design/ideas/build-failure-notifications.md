# Build-failure mail: the admin sends it from `mavi@vaadin.com`, through the Gmail API

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/build-failure-notifications.md`, where it was
written for a cron poll in front of Dokku. `v-herd-next.md` lists build-failure mail as something
v-herd-next must add. **Decided with the owner on 2026-12-03, and mostly built**: the recipients
are the ones v2's code already has, and the admin sends the mail. A spike on 2026-12-03 proved the
Gmail route works for `v-herd`.

**Built, 2026-12-03**: `gmail-consent`; the token's road to the box (`install-box`, `install`,
`uninstall`, `LocalFS.gmailTokenFile`); `GmailSender` and `Mail` in the admin's `backend` package,
the sender refreshing its token as the admin starts and daily after; `shepherd-cli test-mail`;
`shepherd-doctor`'s mail check, the last refresh as the admin reports it (`D_doctor`); and the mail
itself, sent by the admin's own builder as each build ends
(`D_own_builder`), *How the admin learns of a build* below. Run with the real token on the testbed,
a failed build's mail and a fixed one's landing (`design/testing.md`, *build-mail*).

## What v2 had

- **A `Mailer` publisher in every Jenkins job**, its recipients `Project.emailNotificationSendTo`:
  the owner plus `additionalAdmins`, never the commit's authors.
- **No transport.** The installer configured no SMTP server in Jenkins, so on v2 the publisher
  fired and nothing left the box. v-herd.eu's Jenkins mails through Gmail's SMTP with an app
  password; that ends when the box retires.
- **A link to send.** The web admin shows each build's log on the project's page
  (`ProjectOverviewRoute`), behind the same login as everything else.

## Recipients

**The owner and `additionalAdmins`; never the commit's author.** Decided with the returning admin
(shepherd2-dokku, 2026-11-18) and what v2's job XML did. The reasons, kept so nobody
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
only the `gmail.send` scope.** Colleagues trust that address,
Google's filters deliver its mail, and replies reach the owner.

- **Who sends.** The admin, as each build it runs ends; see *How the admin learns of a build*.
- **How it sends** (`GmailSender`, built). Two HTTPS POSTs from the JVM, with no library: the
  refresh token for an access token, cached until a minute before it expires, then the message to
  Gmail's `users.messages.send`. Each is cut at 30 seconds, since the mail leaves on the box's one
  build thread, which a call left hanging would stop for good. A 400 there is a `MailRejectedException`, never worth a retry; any
  other failure, a lapsed token's `invalid_grant` among them, is an `IOException` worth one.
- **The token.** `gmail-consent` (built) obtains it once on the dev box, through a consent in the
  Google Cloud project `v-herd`, and saves it as `~/.config/shepherd/gmail-token.json` beside the
  Cloudflare token. The file holds the client and the refresh token in Google's `authorized_user`
  format. Sign-in can't reuse that flow: `GoogleSignInButton` returns an ID token only, never an
  authorization code. So the consent is its own small flow, the one the spike below ran: a
  *Desktop app* OAuth client in `v-herd` and a loopback redirect. The browser lands on a dead
  `127.0.0.1` page whose address the user pastes back, so it works from a headless dev box too.
  `install-box` ships the file as it ships the Cloudflare token, and `install` keeps it as
  `/etc/shepherd/gmail-token.json`, root's and readable by the admin's group. The path is fixed in
  `LocalFS`. Mail is on exactly when the file is there, so the testbed, which gets none, mails
  nobody.
- **What kills the token.** Google drops a refresh token unused for six months, and one that holds a
  Gmail scope when the account's password changes ([Google's OAuth docs](https://developers.google.com/identity/protocols/oauth2),
  *Refresh token expiration*, read 2026-12-03). So `GmailSender.start()` refreshes it as the admin
  starts and daily after, and logs either outcome, which `shepherd-doctor` also reports. A password
  change ends mail with no word to anyone but the log and the doctor, since a failed send is only
  logged. Today a token is replaced by `gmail-consent`, then deleting the box's copy, which
  `install` never overwrites, then `install-box`; the recovery procedure is the owner's to settle.
- **The mail carries a link, not the log.** Build output leaks config, so it never enters a
  mailbox.

**Why the credential lives in the admin and can only send:**

- **Never where builds run.** A build runs other people's code; a mail credential it could reach,
  whatever its address, would let that code send mail as a vaadin.com address to anyone. The build's
  container holds nothing but its checkout and its cache (`D_build_sandbox`). That ruled out
  every Jenkins-side transport while Jenkins built.
- **Send-only.** The admin is the box's most exposed service. A stolen `gmail.send` token can send
  as the owner but cannot read the mailbox. An app password, and SMTP's OAuth scope
  `https://mail.google.com/` too, gives access to the whole work mailbox.

**Fallback, should Vaadin's Workspace ever block `gmail.send` for `v-herd` (today it doesn't; see
below): a dedicated account** (say
`shepherd@vaadin.com`), whose app password the admin uses over SMTP. Still the admin, never
the build. The whole-mailbox objection goes away, since that mailbox holds nothing but notifications.
It costs a Workspace licence, a request to IT, 2-step verification on a shared account (whose
phone?) and a `Reply-To:` the owner, since nobody reads its inbox. It doesn't narrow what a thief
can do: send mail as a vaadin.com address. A Google Group added as a "Send mail as" alias on the
owner's account gives a bot-looking From without a licence, but changes nothing about the
credential.

**Rejected:**

- **Jenkins' Mailer with the owner's app password, as v-herd.eu does**, while Jenkins built: a
  whole-mailbox credential in the container where other people's builds ran, and a failure mail
  carrying the console log's last 250 lines and a link no user could open.
- **The Workspace SMTP relay with the box's IP allowed.** No credential and no code, but with no
  credential every process on the box can send. Builds and hosted apps have outbound network (Maven
  needs it), and depending on the relay's allowed-senders setting they could send as any
  vaadin.com user **[unverified: the relay's settings]**. With SMTP authentication instead, it
  needs an account again: the fallback above.
- **A send-only provider on the box's own domain.** The narrowest key, but mail from an unknown
  domain reads as phishing to vaadin.com, and it adds a vendor.
- **Slack direct messages** need a Slack app approved in Vaadin's workspace. **ntfy** needs every
  recipient to install an app and subscribe to a topic, which nobody will. **Only a red build in
  the admin**: a dashboard nobody opens is not a notification.
- Outbound port 25 is moot: Hetzner blocks it on new accounts **[unverified]**, and the Gmail API
  is HTTPS anyway.

## How the admin learns of a build: it ran it

**The admin's builder mails as each build ends** (`BuildWorker`, `D_own_builder`), against the
project's build before it: a failed build, a "failed" mail; a passed one after a failed one, a
"fixed" mail, which the owner agreed to (2026-12-03): one comparison, and it tells the owner the fix
took without opening the admin, as v-herd.eu's Mailer did. The mail keeps no state of its own: the
build records are the memory. The subject is "[v-herd.app] `<id>`: build #12 failed" or "is fixed",
the body a link to the project's page, `https://admin.<hostDNS>/project/overview/<id>`, which lists
its builds with their logs.

- **A clone that fails is a failed build**, mailed like any: a new private project whose deploy key
  isn't on the forge yet fails exactly so, and `deploy-key-access-check.md` counts on this mail.
- **An aborted build is not mailed**: a restart of the admin aborts it, and the new admin builds
  the commit again, so its result is mailed then.
- **A failed send is logged and dropped**: the next build's result mails again, and a "fixed" mail
  compares only with the build before it.

This replaced a watcher that would have asked Jenkins once a minute for every job's last finished
build, decided with the owner and put on hold on 2026-12-03, until the builder went in-house.

## Checked

**Vaadin's Workspace allows `gmail.send` for `v-herd`** (the owner, 2026-12-03, with a throwaway
script on the dev box). The project needed two things: the Gmail API enabled and a *Desktop app*
client. Nothing had to be declared on the consent screen. The consent page asked only to send
mail, and one Accept granted exactly `https://www.googleapis.com/auth/gmail.send`, with a refresh
token. One
`users.messages.send` from `mavi@vaadin.com` to itself landed in the inbox, and revoking the token
afterwards worked. A mail to oneself doesn't test other colleagues' spam filters, but it leaves
through Gmail like any mail the owner writes.

**The built pieces send, with the real token** (2026-12-03, from the dev box). `gmail-consent` made
`~/.config/shepherd/gmail-token.json`; `GmailSender`, run from the admin's build output in
`jshell`, refreshed it and sent one mail shaped like a failure mail to `mavi@vaadin.com`. It landed
in the inbox, not spam, its subject's em dash intact. The same hour, on the testbed, the admin's
unit sent the real thing (`design/testing.md`, *build-mail*).

Settled (the owner, in the console, 2026-12-02): the sign-in clients sit in the owner's Google
Cloud project `v-herd`, in Vaadin's organisation, and its consent screen is *Internal*. So the
7-day refresh-token expiry, which Google's OAuth docs set for an *External* consent screen in
*Testing*, does not apply. The
project declares no scopes yet, because sign-in needs none.

## Still to build

- **The token's road through `install-box` and `install`**, which hand it to v-herd.app alone:
  on the https rehearsal (`TESTBED_DOMAIN=v-herd.app`), or at go-live, `shepherd-cli test-mail`
  then proving it.
- **Open, the owner's call: the recovery procedure for a dead token**, once the owner has run the
  doctor and read the logs. Until then no warning in the admin's UI (the owner, 2026-12-03), though
  the doctor tells only whoever runs it.
- **`docs/operate/`**: the consent step and `shepherd-cli test-mail`, held back until mail goes out,
  since the guide leaves out what isn't built.

## Where this graduates to

The transport, why its credential stays out of the build and sends only, the mail at the build's
end, and the rejected roads, the relay among them → a `D_` in `design/decisions.md`, the recipient
rule with it. The token file and the consent step → the installer's header (done) and
`docs/operate/install.md`. The token's path → `LocalFS`'s doc comment (done). "How do I check mail
still works", `shepherd-cli test-mail` → `docs/operate/shepherd-cli.md`. If the fallback is taken,
its account and why → the same `D_`.
