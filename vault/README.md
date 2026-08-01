# Vault — Private Contacts

A standalone, privacy-first address book for Android. Every contact is stored
**encrypted on the device**, the whole app sits behind a **passcode + biometric
locker**, and there is **no cloud, no account, and no network access** in the data
path. Vault shares Echo's visual language and security model but is a separate,
independently installable app.

## Privacy posture

- **Encrypted at rest** — contacts live in `EncryptedSharedPreferences` (AES-256-GCM,
  master key in the hardware-backed Android Keystore). Nothing is ever stored in clear.
- **No network** — the app declares **no `INTERNET` permission**, so the address book
  physically cannot leave the device.
- **No system-contacts access** — there is **no `READ_CONTACTS`/`WRITE_CONTACTS`
  permission**. This is a self-contained book that never reads from or writes to the
  phone's shared contact provider.
- **The Locker** — 6-digit passcode (salted PBKDF2-HMAC-SHA256, never stored in clear) plus optional
  fingerprint/face unlock. The app re-locks when it goes to the background, on a
  configurable auto-lock timeout, with escalating cooldowns after repeated wrong guesses.
- **Screenshot-blocked** — the window is marked `FLAG_SECURE`, so contents are hidden
  from screenshots and the recent-apps preview.
- **No backups** — cloud and device-transfer backups are disabled for all app data.
- **The only permission** requested is `USE_BIOMETRIC`, for the locker.

## Features

- Encrypted contacts with multiple phone numbers and emails, a private note, and a
  favorite flag.
- Search, a favorites section, and alphabetical grouping.
- One-tap **call / message / email / copy** — these hand off to the system dialer, SMS
  and mail apps via `ACTION_DIAL` / `ACTION_SENDTO` (no `CALL_PHONE` permission, and
  the dialer never auto-dials).
- "Delete all contacts" wipe that leaves your passcode intact.

## Build / Install

The release APK is produced at:

```
vault/build/outputs/apk/release/vault-release.apk
```

Rebuild from source (Android SDK platform 36, JDK 17–21):

```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
.\gradlew.bat :vault:assembleRelease
```

## Tech

Kotlin - Jetpack Compose - Material 3 - AndroidX Security-Crypto - AndroidX Biometric -
kotlinx.serialization. minSdk 26, targetSdk 36.

> The bundled keystore (reused from `app/veil-release.jks`) is for convenient
> sideloading. Generate your own keystore before publishing anywhere.
