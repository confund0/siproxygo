# Verifying a release

Each SiproxyGo release has the APK, a `SHA256SUMS` file and its
[minisign](https://jedisct1.github.io/minisign/) signature
`SHA256SUMS.minisig`. Put the three files in one directory.

1. The APK matches the list:

   ```
   sha256sum -c SHA256SUMS
   ```

   The line for the APK must say `OK`.

2. The list comes from the maintainer:

   ```
   minisign -Vm SHA256SUMS -P RWRE64YohpQHAjUC6l0H9mPEF8gQZrhuHsT+veU6IAgMi1WOz4+ht+4T
   ```

   The output must say `Signature and comment signature verified`.

If a check fails, do not install the APK.

## Public key (minisign)

```
untrusted comment: minisign public key 020794862886EB44
RWRE64YohpQHAjUC6l0H9mPEF8gQZrhuHsT+veU6IAgMi1WOz4+ht+4T
```

## Android signing certificate

Android checks the APK signature on install, and installs an update
only when it has the same signing key as the installed app. The
certificate's SHA-256 fingerprint:

```
01:5E:8F:E0:8A:32:B4:6F:52:4F:79:38:F0:DE:16:C8:B4:3F:39:7A:28:A0:AF:44:4A:2D:F4:55:B4:CE:18:98
```

Compare it with the output of `apksigner verify --print-certs <apk>`
(`apksigner` comes with the Android SDK build-tools).
