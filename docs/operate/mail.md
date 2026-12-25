---
title: Mail
parent: Run the box
nav_order: 3
---

# Mail

## What the box sends

When a build fails, the admin mails the project's owner and its co-admins, and mails them once more
when the next build passes: `[v-herd.app] my-app: build #12 failed`, then `… is fixed`. The mail
links to the project's page in the admin and never carries the build's log, which can leak a
project's settings. A build cut short by a restart of the admin is not mailed: the admin builds that
commit again and mails its result.

The mail comes from `mavi@vaadin.com`, through the Gmail API, with a token that can send mail and
nothing else: it cannot read the mailbox. Builds never see it.

## The token

`./gmail-consent`, at the repo's root, makes it once on your own machine and saves it as
`~/.config/shepherd/gmail-token.json`, mode 0600. It takes the JSON of the *Desktop app* OAuth
client in the Google Cloud project `v-herd`, as the Cloud console downloads it, and prints a link
to open in a browser signed in as `mavi@vaadin.com`. After you accept, the browser fails to load a
`127.0.0.1` page; that is expected, and you paste the page's address back into the script, so the
browser may run on any machine. The script's comment header has the details.

`./install-box` carries the file in its push, as it does the Cloudflare token
([Certificates](certificates.md#the-cloudflare-token)), and `install` keeps it on the box as
`/etc/shepherd/gmail-token.json`, readable by root and the admin alone, and never replaces it. A box
installed without one mails nobody: `install` says so at its end, and `shepherd-doctor` fails its
mail check. The admin looks for the file only as it starts.

## Checking that mail leaves

On the box:

```bash
$ shepherd-cli test-mail                          # to mavi@vaadin.com
$ shepherd-cli test-mail --to someone@vaadin.com
```

The admin also uses the token as it starts and once a day after, and `shepherd-doctor` reports how
the last use went: `ok    mail on, the Gmail token refreshed 3 min ago`, or a `FAIL` quoting
Google's answer. A mail that fails to send is only logged (`sudo journalctl -u shepherd-admin`), and
the next build's result is mailed as usual.

## A new token

Google drops the token when `mavi@vaadin.com`'s password changes, when the app is removed at
[myaccount.google.com/permissions](https://myaccount.google.com/permissions), and when it goes
unused for six months, which the admin's daily use prevents. The doctor's mail check then fails with
`invalid_grant`. To replace it:

1. On your own machine: `./gmail-consent ~/Downloads/client_secret_….json`, which overwrites
   `~/.config/shepherd/gmail-token.json`.
2. On the box: `sudo rm /etc/shepherd/gmail-token.json`.
3. On your own machine: `./install-box ssh root@v-herd.app`, which carries the new token and
   restarts the admin, ending the build under way, which the admin then builds again.
4. On the box: `shepherd-cli test-mail`.
