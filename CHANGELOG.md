# Changelog

## 0.0.7 (2027-01-02)

- Every menu shows an icon next to each item.
- Chats, grouped by account: a long tap on an account shows Contacts, Groups and
  Channels with their numbers. Each opens that list with only this account open.
- Contacts, Groups and Channels: tap an account to fold or unfold its list.
- A long tap on a contact's encryption key opens its menu (Copy, Scan).
- "Share with…" is now "Share…": it opens the Android share sheet.
- The account pages on Android 16 use the right status bar colors.
- Security and privacy fixes. Update recommended.
- XMPP runs on [siproxygo-lib](https://github.com/confund0/siproxygo-lib) v0.7.0.

## 0.0.6 (2027-01-01)

- Invites page: a new layout with From, To and Received lines. Check shows the group
  (name and participants) before you join it. Contact requests have Accept instead of
  Allow.
- The menu shows the number of open invites, in bold when a new one came in.
- A second call while one is ringing gets a busy answer and shows as a missed call.
- Security and privacy fixes. Update recommended.

## 0.0.5 (2027-01-01)

- Fixed a crash when sending a message to a contact with new encryption keys.
- The Invites page no longer runs under the status bar on Android 16.
- Settings, Privacy: a hint that typing notifications, read receipts, last seen and
  message correction are set per account on the account page.

## 0.0.4 (2027-01-01)

- Group invites no longer join by themselves. Each invite shows a notification and an
  entry in the new Invites page (menu), with Join, Reject and Block, and a history of
  your answers.
- Contact requests show the same way, with Allow, Deny and Block, instead of a chat
  with an "Add back" button.
- A group you join is saved to your account, so it comes back on your other devices
  and after you add the account again.
- A new or added-again account shows your recent chats from the server archive.
- Manage accounts: a "New account" button.
- Discover channels: your own server's search lists all its rooms. Each row shows the
  participant count with a person icon and a ticket icon for invite-only rooms. A
  filter keeps rooms within a participant range.
- Deleting an account also removes its encryption key from the server.
- Settings, Security: the TLS and certificate settings are removed for now; they come
  back in a later version.
- Fixes for calls (ringing, screen rotation, crashes at the end of a call), group
  participant lists, scrolling back in history and slow contact loading.
- Security and privacy fixes. Update recommended.
- XMPP runs on [siproxygo-lib](https://github.com/confund0/siproxygo-lib) v0.5.0.

## 0.0.3 (2026-12-30)

- Discover channels searches the public channel directory at search.jabber.network. It
  asks before the first search: the search terms and the address of one of your accounts
  go to that service. It shows up to 100 channels, most participants first, each with its
  participant count.
- Discover channels can filter by the script of the channel titles and by your servers.
- Account page, Security tab: a TLS client certificate, picked from the certificates
  installed in Android.
- OMEMO keys show when their device was last seen.
- A long tap on an account header in the lists offers "Details", which opens the
  account page.
- Settings, Advanced: "Protect log zip" puts a password on exported logs.
- A link from another app shows its address at once, also with two or more accounts.
- Fixes for duplicate messages, file and trust states after a reconnect, and crashes.
- Security and privacy fixes. Update recommended.
- XMPP runs on [siproxygo-lib](https://github.com/confund0/siproxygo-lib) v0.3.0.

## 0.0.2 (2026-12-28)

- Group chat details: tabs Info, Users, Media and Config. Users show their affiliation and
  role. A long tap on a user opens Access & Role, Kick & Ban, private message, chat and
  contact. Owners and admins see the banned users and can unban them. Owners can set or
  remove the group chat avatar.
- A kicked or banned user sees who did it and why.
- "Request voice" in the group chat menu, for visitors in moderated rooms.
- Contact details: tabs Info, OMEMO, PGP and Media.
- OMEMO keys show their device ID. One mark shows the trust state; a tap on a key sets it
  to Off, On or Verified. "Enter OMEMO link" verifies a key from a pasted link.
- The message box shows a padlock: green and closed for encrypted, red and open for
  plain.
- OpenPGP shows that it comes in a later version.
- The About page describes SiproxyGo. The "Hostname & Port" setting is gone; host and
  port are on the account page.
- The side menu no longer sits under the status bar on Android 15 and later.
- Security and privacy fixes. Update recommended.
- XMPP runs on [siproxygo-lib](https://github.com/confund0/siproxygo-lib) v0.1.0.

## 0.0.1 (2026-12-26)

First release of SiproxyGo, an XMPP chat app for Android based on Conversations.

- XMPP runs on [siproxygo-lib](https://github.com/confund0/siproxygo-lib) v0.1.0.
- One-to-one chats, group chats, OMEMO versions 1 and 2, file transfer, audio and
  video calls.
- An early release: expect bugs.
- To check the download, see `docs/HOWTO-VERIFY.md`.
