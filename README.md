# SiproxyGo

SiproxyGo is an XMPP chat app for Android. It started as a fork of
[Conversations](https://conversations.im), and its XMPP layer runs on
[siproxygo-lib](https://github.com/confund0/siproxygo-lib), an XMPP
library in Go.

SiproxyGo is at an early stage. Expect bugs.

## Why SiproxyGo

XMPP is an open standard with many good apps, but many of its libraries
cover only part of today's extensions. We want one library that does the
modern parts well, and an app that is easy for everyone, with details
for those who want them.

- **One library for many apps.** siproxygo-lib is written in Go, so apps
  on desktop and mobile systems can use the same XMPP code.
- **Both OMEMO versions.** The app speaks both OMEMO versions in use
  today (0.3 and 0.8 and later), so encrypted chats work with
  Conversations and with Kaidan.
- **Control for those who want it.** Room settings and other XMPP details
  are shown in full, and each one can be changed on its own.
- **Simple for everyone else.** Things that belong together sit in one
  place, and the everyday paths stay short.

## Highlights

- A main menu that leads to every main area of the app
- Chats grouped by account, if you use more than one account (optional)
- Tabbed pages: an account or a room keeps all its settings in one window
- OMEMO with Conversations and Kaidan users

## Features

- Several accounts, and account creation on the server (XEP-0077)
- Contacts, presence and blocking
- One-to-one chats with delivery receipts, read markers and history from the server
- OMEMO encryption, versions 0.3 and 0.8 and later, with key trust
- File transfer: HTTP upload, SOCKS5 bytestreams and in-band bytestreams
- Group chats (MUC): members-only, password and moderated rooms, private messages,
  room settings
- Audio and video calls
- Avatars and nicknames
- A proxy per account, for example Orbot. Calls through a proxy need a relay over TCP
  at your XMPP provider; not every provider has one.

OpenPGP encryption is not supported yet; it will come in a later version.

## Build

You need git, Go, JDK 25 and the Android SDK with the NDK (`ANDROID_HOME`,
`ANDROID_NDK_HOME` set). The `Makefile` builds everything from source:

1. `make aar` builds `libs/bisat.aar` from siproxygo-lib at the tag `LIB_TAG` names
   (the release notes name it too).
2. `make apk` builds the release APK in `build/outputs/apk/release/`. It is signed when
   `SIPROXYGO_RELEASE_KEYSTORE` (the keystore file) and `SIPROXYGO_RELEASE_STORE_PASSWORD`
   are set, unsigned otherwise.

`make debug` builds a debug APK, `make test` runs the unit tests. The build makes an arm64
APK only. Each release APK is built this way from the tagged commit of this repository.

## License

SiproxyGo is free software under the GNU General Public License,
version 3 (see `LICENSE`). siproxygo-lib is under the GNU Affero General
Public License, version 3.

## Credits

- [Conversations](https://conversations.im) by Daniel Gultsch and its
  contributors: SiproxyGo is a fork of it.
- [Mellium](https://mellium.im): siproxygo-lib is built on its XMPP library.
