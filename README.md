# SiproxyGo

SiproxyGo is an XMPP chat app for Android. It is a fork of
[Conversations](https://conversations.im): it keeps the Conversations
user interface, and its XMPP layer runs on
[siproxygo-lib](https://github.com/confund0/siproxygo-lib), an XMPP
library in Go.

SiproxyGo is at an early stage. Expect bugs.

## Features

- Several accounts, and account creation on the server (XEP-0077)
- Contacts, presence and blocking
- One-to-one chats with delivery receipts, read markers and history from the server
- OMEMO encryption, versions 1 and 2, with key trust
- File transfer: HTTP upload, SOCKS5 bytestreams and in-band bytestreams
- Group chats (MUC): members-only, password and moderated rooms, private messages,
  room settings
- Audio and video calls
- Avatars and nicknames
- A proxy per account, for example Orbot

## Build

You need JDK 25, the Android SDK and the siproxygo-lib Android library.

1. Build `bisat.aar` from siproxygo-lib: its README, section "Android library (.aar)".
2. Copy it to `libs/bisat.aar` in this tree.
3. Run `./gradlew assembleDebug`.

The APK is in `build/outputs/apk/debug/`. The build makes an arm64 APK only.

Unit tests: `./gradlew testDebugUnitTest`.

## License

SiproxyGo is free software under the GNU General Public License,
version 3 (see `LICENSE`). siproxygo-lib is under the GNU Affero General
Public License, version 3.

## Credits

- [Conversations](https://conversations.im) by Daniel Gultsch and its
  contributors: SiproxyGo is a fork of it.
- [Mellium](https://mellium.im): siproxygo-lib is built on its XMPP library.
