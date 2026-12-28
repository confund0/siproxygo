# Changelog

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
