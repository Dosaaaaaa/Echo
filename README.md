# Echo — Private Messages

An Apple-Messages–style SMS client for Android, built around a simple rule:
**your messages never leave your phone.** Echo has **no `INTERNET` permission**,
no Google Play Services, no Firebase, no analytics and no accounts. Everything
is encrypted on the device and gated behind a **passcode + biometric locker**.

The repo also contains **Vault**, a companion encrypted address book that shares
Echo's visual language and security model but installs as a separate app.

## Privacy posture

- **Physically offline.** The app declares no `INTERNET` permission, so messages
  cannot be exfiltrated even in principle. SMS arrives over the cellular radio.
- **Encrypted at rest.** Contacts, pins, drafts and the wrapped archive key live one per
  file under a data key the Android Keystore holds; conversations live one per file in a
  directory of their own, each encrypted with AES-256-GCM under a key your passcode holds —
  so a text arriving rewrites one thread rather than the whole archive. Every key traces
  back to the hardware-backed Android Keystore. Nothing is stored in clear, and a
  conversation's file is named after a salted one-way hash of the number, so a directory
  listing is not a list of who you have texted.
- **The Locker.** A 6-digit passcode (salted PBKDF2-HMAC-SHA256, never stored in clear)
  plus optional fingerprint/face unlock. The app re-locks when it goes to the
  background, on a configurable auto-lock timeout, and applies escalating
  cooldowns after repeated wrong guesses.
- **No cloud backups.** Cloud and device-transfer backups are disabled for all app data. Echo's
  own backups are encrypted files that stay where you put them.
- **No tracking.** No analytics SDKs, no Play Services, no crash reporters.

## Features

- **iMessage-style UI** — conversation list, chat threads and blue/grey bubbles,
  built with Jetpack Compose and Material 3.
- **Full SMS client** — send, receive and read texts; qualifies as the Android
  **default SMS app** (MMS receiver and headless quick-reply service included).
- **Multi-recipient compose** — add several recipients as removable chips and
  send in one action; each person still keeps their own private thread.
- **Full-screen contact picker** — tick multiple contacts and confirm with Done.
  Reads from the private encrypted address book, fully offline.
- **Copy what matters** — double-tap a bubble to copy it, or double-tap an underlined
  code, link or number to copy just that. Long-press for the message sheet, or select
  several messages and copy them together. Clips are marked sensitive so Android 13+
  never previews them.
- **Encrypted backup and restore** — the one deliberate way data leaves the device. Export
  messages, contacts, pins, quick replies and drafts into a single file encrypted under a
  passphrase of your own (not the app passcode), written wherever you choose through
  Android's document picker — so **no storage permission is involved**. Restoring merges:
  nothing already on the phone is deleted, duplicates are skipped, and a half-typed draft is
  never overwritten. Your passcode is never put in the file.

- **Automatic backup** — off until you choose a passphrase, then every 12 hours, or anything from 30
  minutes to 7 days. One encrypted file in Documents/Echo, replaced each time, made even while Echo
  is locked, and left behind if Echo is uninstalled so that a reinstall can restore from it. Needs
  Android 10.
- **Per-conversation drafts** — an unsent reply waits in the thread it belongs to and
  shows as a "Draft:" preview in the inbox, stored encrypted like everything else.
- **Slide for timestamps** — drag the thread sideways to reveal every message's own
  time in the gutter.
- **Conversation-style notifications** — incoming texts use Android's
  `MessagingStyle` layout with inline and canned replies straight from the shade.
- **Contact-name resolution** — optionally resolves numbers against your address
  book (`READ_CONTACTS`), inside Echo, without handing off to another app.

See [`RELEASE_NOTES.md`](RELEASE_NOTES.md) for the full change history, and
[`vault/README.md`](vault/README.md) for the Vault companion app.

## Permissions, and why each is needed

| Permission | Why |
| --- | --- |
| `RECEIVE_SMS` / `READ_SMS` / `SEND_SMS` | Core SMS send and receive. |
| `RECEIVE_MMS` | Required to be eligible as the default SMS app. |
| `READ_CONTACTS` | Optional — resolve phone numbers to contact names. |
| `POST_NOTIFICATIONS` | Show incoming-message notifications (Android 13+). |
| `USE_BIOMETRIC` | Fingerprint / face unlock for the locker. |

There is deliberately **no `INTERNET` permission**.

Two further permissions appear in the built APK without being declared above, because the
libraries Echo uses declare them and Android merges them in:

| Merged in by | Permission | What it is |
| --- | --- | --- |
| `androidx.biometric` | `USE_FINGERPRINT` | The pre-Android-9 sibling of `USE_BIOMETRIC`, deprecated and auto-granted. |
| `androidx.core` | `…DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | A private, app-local guard so the receiver that reports SMS send results cannot be triggered by other apps. |

Neither reaches the network and neither prompts. They are listed here because the table above
is meant to be the complete picture of what the installed app holds.

Backup and restore add **no permission at all** — the Storage Access Framework hands Echo a
URI for the single file you picked, and nothing more. Automatic backup adds none either: since
Android 10 an app may put its own files in Documents, and cannot see anybody else's.

## Build

Requires the **Android SDK (platform 36)** and a **JDK 17–21**.

```bash
./gradlew :app:assembleRelease      # Echo
./gradlew :vault:assembleRelease    # Vault
```

Or open the folder in **Android Studio** and use **Build ▸ Build APK(s)**.
Output lands in `app/build/outputs/apk/release/`.

### Signing

Release signing is opt-in and no keystore is committed to this repo. Without one
the build still succeeds and falls back to standard debug signing.

To sign your own builds, generate a keystore and point Gradle at it:

```bash
keytool -genkeypair -v -keystore echo-release.jks -alias echo \
        -keyalg RSA -keysize 2048 -validity 10000

cp keystore.properties.example keystore.properties   # then fill it in
```

`keystore.properties` and `*.jks` are gitignored. Keep them out of version control.

## Install

1. Copy the APK to your device, or `adb install app-release.apk`.
2. Allow "install from unknown sources" if prompted.
3. On first launch, create your passcode — that's your locker.
4. Set Echo as your default SMS app when prompted, so it receives texts.

## Tech

Kotlin · Jetpack Compose · Material 3 · AndroidX Security-Crypto · AndroidX
Biometric · kotlinx.serialization. minSdk 26, targetSdk 36.
