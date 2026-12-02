# `Q_build_notify` — who is told when a build fails, and how does the mail leave the box?

Ported 2026-12-01 from shepherd2-dokku's `design/ideas/build-failure-notifications.md`, where it was
written for a cron poll in front of Dokku. `v-herd-next.md` lists build-failure mail as something
v-herd-next must add. **The recipients are settled and v2's code already has them; the transport
is the open half**, and Jenkins changes its shape.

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

## Recipients: settled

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

## Transport: the open half

Decided for shepherd2-dokku on 2026-11-18, and `v-herd-next.md` carries the decisions over: **the
Gmail API with only the `gmail.send` scope, sending as `mavi@vaadin.com`.** Mail comes from an
address colleagues trust and Google's filters deliver, replies reach the owner, and a stolen
refresh token can send but cannot read the mailbox. The box holds the token in a root-only file,
obtained once through a consent in the Google Cloud project of the admin's sign-in client; sending
is one HTTPS POST from the JVM, with no library. **The mail carries a link, not the log**: build
output leaks config, so it never enters a mailbox.

Rejected then, and still: **SMTP with an app password**, as v-herd.eu does. An app password, and
SMTP's OAuth scope `https://mail.google.com/` too, grants the whole mailbox, on a box that runs
other people's code. **A send-only provider on the box's own domain**: the narrowest key, but mail
from an unknown domain reads as phishing to vaadin.com, and it adds a vendor. **Slack direct
messages**: need a Slack app approved in Vaadin's workspace. **Only a red build in the admin**: a
dashboard nobody opens is not a notification. And outbound port 25 is moot: Hetzner blocks it on
new accounts **[unverified]**, and the Gmail API is HTTPS anyway.

**What is new under Jenkins: the Mailer plugin speaks only SMTP**, and Google has no send-only
credential for SMTP. So the decision above cannot ride on the publisher v2 already has.
`Q_notify_sender`:

1. **The admin sends; the job's `Mailer` publisher goes.** The admin already reads every job's last
   build (`getJobsOverview`); a background task notices a newly finished failed build and sends one
   mail. It catches every failure, a clone that fails or a timeout as much as a failing build step,
   and keeps `mailer` out of Jenkins' `installer/jenkins/plugins.txt`. It needs to
   remember the last build it mailed per project, the first state of its own the admin keeps beside
   the descriptor; a restart must neither re-mail nor skip.
2. **The build step calls the admin on failure**: `shepherd-build`'s exit trap calls a `notify`
   endpoint under the admin's `/jenkins/`, as it deploys through one today (`D_deploy_endpoint`).
   Stateless, but blind to whatever fails before the step runs, the clone among them, and to a
   timeout kill unless the trap fires on Jenkins' signal **[unverified]**.
3. **Jenkins keeps its publisher, over a relay that needs no mailbox credential**: the Workspace
   SMTP relay with the box's IP allowed. The cleanest, and no code at all, but it depends on Vaadin
   IT; the natural upgrade if they agree.
4. **A Jenkins plugin that sends through an HTTP API** **[unverified that one exists for Gmail]**:
   one more plugin to keep current.

The lean is 1: the token and the Gmail code are the admin's anyway, and it is the only option that
sees every failure. `Q_notify_fixed`: under 1, a "fixed" mail on the first success after a failure
is the previous build's result, which Jenkins keeps; worth it, or failure only?

## To check before building it

One question could still block the Gmail route, and it is the owner's to look up: **whether
Vaadin's Workspace admins restrict Gmail API scopes** for third-party apps **[unverified]**.

The other question is settled (the owner, in the console, 2026-12-02). The sign-in clients sit in
the owner's Google Cloud project `v-herd`, in Vaadin's organisation, and its consent screen is
*Internal*. So the 7-day refresh-token expiry of an *External* app in *Testing* **[unverified]**
does not apply. The project declares no scopes yet, because sign-in needs none.

A refresh token unused for about six months may lapse **[unverified]**; a weekly refresh keeps it
alive. And there must be a `shepherd-cli notify --test`-shaped way to prove mail works at install,
rather than finding out from the one failure that mattered.

## Where this graduates to

The transport and its rejected roads → a `D_` in `design/decisions.md`, the recipient rule with it;
the token file and the consent step → the installer's header and `README.md`'s requirements; the
config key naming the token file → `Config`'s doc comment; "how do I check mail still works" →
`README.md`.
