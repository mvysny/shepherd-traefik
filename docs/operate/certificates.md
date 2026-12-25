---
title: Certificates
parent: Run the box
nav_order: 2
---

# Certificates

## The wildcard

Every app and the admin are on https under one certificate for `*.v-herd.app` and `v-herd.app`, which
Traefik orders from Let's Encrypt over DNS-01 at Cloudflare, where the zone is, and renews by itself
(`D_wildcard_cert` in
[decisions.md](https://github.com/mvysny/shepherd-traefik/blob/main/design/decisions.md)). It needs
two things at Cloudflare: the zone set up as below, and [an API token](#the-cloudflare-token).

Until Traefik holds the certificate, every https request gets its own self-signed fallback; a failed
order shows in `docker logs int_traefik`.

## The DNS zone

The registrations and DNS records of v-herd's domains are looked after outside this repo: ask
mavi@vaadin.com for a change. What the box needs from the zone `v-herd.app`:

- **`@` and `*` A records pointing at the box, DNS only**, not proxied. A proxied record answers
  with Cloudflare's address instead of the box's: `dig +short A v-herd.app @aria.ns.cloudflare.com`,
  the server being one of those `dig +short NS v-herd.app` lists.
- **No CAA record that shuts out Let's Encrypt**, for the wildcard included. The zone has none.
- **The zone at Cloudflare**, since that is the DNS provider Traefik's resolver is set to.

One record is Traefik's own: it writes the TXT record `_acme-challenge.v-herd.app` for each order and
renewal, and removes it after. Leave that name alone.

## The Cloudflare token

Traefik proves to Let's Encrypt that the domain is ours by writing that TXT record, and the token is
what lets it. Nothing else uses the token.

**If it stops working, nothing breaks at first.** Traefik keeps serving the certificate it has. It
tries to renew once a day from 30 days before the certificate's end, and each failure is a line in
`docker logs int_traefik`; `shepherd-doctor` fails its certificate check once about 15 days are left.
When the certificate runs out, the admin and every app under v-herd.app are unreachable in a browser,
since `.app` allows no way past a bad certificate. A box installed afresh has no certificate to fall
back on, and needs a working token at once.

**What it is**, as Cloudflare reported it on 2026-12-25: a user token, which sees the zone
`v-herd.app` and no other, with **Zone: Read** and **DNS: Edit** there. It has **no expiry date**, so
there is no renewal to remember. Give one an expiry only together with a reminder to replace it.

**Where it is:**

| Place | What reads it |
|---|---|
| `~/.config/shepherd/cloudflare-token` on your own machine, mode 0600 | `./install-box`, which refuses to install v-herd.app without it and carries it in its push |
| `/etc/shepherd/traefik/cloudflare-token` on the box, root's alone | Traefik, which sees it as `/run/secrets/cloudflare-token`, the file `CF_DNS_API_TOKEN_FILE` and `CF_ZONE_API_TOKEN_FILE` name in `docker-compose.yaml` |

`install` copies it onto a box that has none, and never replaces one that is there.

### Create one

Sign in to [dash.cloudflare.com](https://dash.cloudflare.com). Up to the summary, these steps and
labels are what the dashboard showed on 2026-12-02:

1. In the sidebar, **Manage account** → **Settings**. It opens a dialog with a menu of its own. If a
   page there comes up empty, click around the menu or reload.
2. Under **User settings**, **API credentials** → **API tokens**. Not **Account API tokens**, under
   **Account settings**: that is the other kind, and the check below is for a user token.
3. Click **Edit zone DNS** in the list of templates. It adds an **Edit Zone policy** under
   **Policies**.
4. Right below the policy's name, choose **Include** / **Specific zone** and type `v-herd.app`.
5. In the permissions, open **DNS & Zones**. **DNS** → **Edit** is already checked; check **Zone** →
   **Read** as well.
6. Leave **Token Expiration** at **No expiration** and **Client IP Address filtering** empty.
7. Click **Continue to summary**. **Token Summary** must show the one zone, **DNS: Edit** and
   **Zone: Read**, and "All IP addresses allowed".

What follows is only from
[Cloudflare's docs](https://developers.cloudflare.com/fundamentals/api/get-started/create-token/),
read 2026-12-25, not checked in the dashboard:

- **Create token** on the summary makes the token, and its secret is shown only once. A user
  token's starts with `cfut_`, as ours does.
- The docs have you click **Create token** before the templates too, and give the token a name in the
  same form. Where the name is set wasn't noted on 2026-12-02.

The docs have lagged the dashboard before: where the two differ, trust the dashboard, and correct this
page.

### Check one

This works in bash and fish, on your own machine and, with the other path, as root on the box. The
token goes from the file to `curl` through a pipe, so it is never in the shell's history, in the
process list or on the screen. Don't add `-v` or `--trace` to `curl`, which print it.

```bash
$ sed 's/^/Authorization: Bearer /' ~/.config/shepherd/cloudflare-token \
    | curl -sS -H @- https://api.cloudflare.com/client/v4/user/tokens/verify \
    | jq '{success, errors, id: .result.id, status: .result.status, expires_on: .result.expires_on}'
```

A good token gives `"success": true` and `"status": "active"`; `"expires_on": null` means it never
expires. The `id` names the token and is no secret. This says nothing about what the token may do,
so ask for the zones it sees too:

```bash
$ sed 's/^/Authorization: Bearer /' ~/.config/shepherd/cloudflare-token \
    | curl -sS -H @- https://api.cloudflare.com/client/v4/zones \
    | jq '{errors, zones: [.result[]? | {name, permissions}]}'
```

It must list `v-herd.app` alone, with `#zone:read` and `#dns_records:edit` among its permissions.

### Replace it

Revoke the old token last, so that Traefik has a working one throughout. The exception is a token
that has leaked: revoke it first, as Traefik needs none until the next renewal. These steps haven't
been run on the live box yet.

1. **Create** the new token, and save it beside the old one. `tr` waits for you to paste the token;
   then press Enter and Ctrl-D.

   ```bash
   $ install -m 600 /dev/null ~/.config/shepherd/cloudflare-token.new
   $ tr -d '\n' > ~/.config/shepherd/cloudflare-token.new
   ```

2. **Check** `cloudflare-token.new` with both commands above, and note its `id`. Then put it in place:

   ```bash
   $ mv ~/.config/shepherd/cloudflare-token ~/.config/shepherd/cloudflare-token.old
   $ mv ~/.config/shepherd/cloudflare-token.new ~/.config/shepherd/cloudflare-token
   ```

3. **Prove that it gets a certificate**, on the testbed: Traefik on the live box won't use the token
   until the next renewal. This orders the same wildcard from Let's Encrypt's staging directory, over
   the real zone, and ends with `shepherd-doctor` on the VM, whose certificate line must be `ok`:

   ```bash
   $ testbed/testbed lease && testbed/testbed reset
   $ TESTBED_DOMAIN=v-herd.app testbed/testbed install
   $ testbed/testbed release --shutdown
   ```

4. **Install** it, from a checkout at the commit you want on the box, since `./install-box` also
   redeploys the admin and so ends the build under way. Restarting Traefik takes every app offline
   for about half a second.

   ```bash
   $ ssh root@v-herd.app rm /etc/shepherd/traefik/cloudflare-token
   $ ./install-box ssh root@v-herd.app
   $ ssh root@v-herd.app 'cd /opt/shepherd && docker compose restart traefik'
   ```

5. **Check the box's copy**: as root there, the first check on
   `/etc/shepherd/traefik/cloudflare-token` must give the new token's `id`. Then run
   `shepherd-doctor`.
6. **Revoke the old one**, on the **API tokens** page of [Create one](#create-one). How the page
   deletes a token isn't recorded here. Don't use **Roll**: by
   [Cloudflare's docs](https://developers.cloudflare.com/fundamentals/api/how-to/roll-token/) it
   gives the same token a new secret and invalidates the old one at once. The first check on
   `cloudflare-token.old` must now fail; then delete that file.

## Custom domains

A project's custom domains get a certificate each from Let's Encrypt over HTTP-01, through Traefik's
second resolver, `custom_domains` (`D_custom_https`), so the box's port 80 must be open to the
internet as well as 443. The project's owner points the domain at the box, with an A record or a
CNAME; until then Traefik logs `Unable to obtain ACME certificate for domains` for it at every deploy
on the box. After about ten days of that, Let's Encrypt pauses the name, and the log line then
carries a link to Let's Encrypt's portal: open it once the DNS is right.

A custom domain's certificate outlives the domain by up to a week. Traefik never drops a certificate
from `acme.json`, so the weekly `shepherd-clearcache` drops those of the custom domains no project
lists any more. Until then, Traefik still presents a dropped domain's certificate, and renews it if it
falls due. The run restarts Traefik when it drops one, which takes every app offline for that
restart, about half a second; a week with no domain dropped restarts nothing. To drop them sooner, run
`shepherd-clearcache` by hand, which also empties every project's build cache.
