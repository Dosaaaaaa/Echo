# Echo — Execution Plan

A session-by-session plan for the work identified in the permission ledger review
(2026-08-29). Each session below is one sitting: one branch, one coherent change,
one thing you can verify before you stop.

**Ground rule for every session:** before adding any Android permission, check
§ *The ledger* at the bottom of this file. Almost every feature here is buildable
by finding the system component that already holds the permission.

---

## How to run a session

1. Read `CLAUDE.md` and this file. Find the first unchecked session.
2. Branch: `git checkout -b feat/sNN-short-name`
3. Do the work. Keep to the session's scope — park anything else in § *Parking lot*.
4. `./gradlew :app:testDebugUnitTest :app:assembleDebug`
5. Install the **debug** build and verify (see § *Testing on a phone with real data*).
6. Tick the boxes here, add a line to `RELEASE_NOTES.md` under the release heading.
7. Commit, merge to `main`.

### Standing conventions

- **Never add `INTERNET`.** Not for a library, not for a crash reporter, not temporarily.
- **Extract strings as you touch a screen.** Every hardcoded literal you edit moves to
  `strings.xml` in the same commit. This is how S19 stays small instead of impossible.
- **Tests for anything that touches stored data.** `MessageStoreMergeTest` is the model:
  it exists because a migration rewrites a real user's encrypted store on first launch.
- **Bump `versionCode`/`versionName` once per release**, not per session.

### Testing on a phone with real data

The primary Echo install holds real messages that exist nowhere else. Until S02
ships there is no restore path, so:

- The debug build installs as `com.veil.messages.debug`, labelled **Echo (debug)**,
  with its own data directory — so it sits alongside the real app. Set up in S00:
  ```kotlin
  buildTypes {
      debug {
          applicationIdSuffix = ".debug"
          versionNameSuffix = "-debug"
      }
  }
  ```
  The label comes from `app/src/debug/res/values/strings.xml`, which overrides
  `app_name` for the debug source set. A `resValue` was rejected: it collides with
  the `strings.xml` entry and, being generated, could never be translated in S20.
- Seed fake data with **Settings ▸ Developer ▸ Seed demo data** (debug builds only).
- **A debug build does not import the phone's SMS history.** `DebugTools.IMPORTS_PHONE_SMS`
  is false there, so the one-time import in `MainActivity` is skipped and the debug install
  starts empty. Without it the rig would fill itself with 2 000 of the phone's 8 375 real
  texts the first time permissions were granted — in the very store that export, restore and
  the S07 re-key are tested against. Settings ▸ *Import existing texts* still runs it by hand
  if the importer itself is what you are testing.
- Verify every storage or crypto change on the debug install with seeded data first.
- **Do not make the debug build the default SMS app** — it would take the role from
  the real Echo and incoming texts would land in the debug store.
- Only promote to the real install after the debug build passes.
- Never drive the real install's UI by screen coordinates.

---

## Phase map

```
 S00  scaffolding
   │
   ▼
 PHASE 1 ── S01 export ──▶ S02 restore ──────────────┐   safety net
                                                      │   (blocks Phase 3)
 PHASE 2 ── S03 sending ─ S04 notifications ─ S05 intents & composer
            (no dependency on Phase 1 — reorder freely if you want momentum)
                                                      │
                                                      ▼
 PHASE 3 ── S06 store rewrite ──▶ S07 PIN-derived key ──▶ S08 crypto lib + R8
                    │                                          storage foundation
                    ├──────────────────────────┐
                    ▼                          ▼
 PHASE 4 ── S09 blocklist ─ S10 delete safety ─ S11 thread UX
 PHASE 5 ── S12 panic controls ─ S13 per-thread lock
 PHASE 6 ── S14 MMS receive ──▶ S15 MMS send ──▶ S16 group threads   (needs S06)
 PHASE 7 ── S17 shared contacts ─ S18 platform integration
 PHASE 8 ── S19 accessibility ─ S20 localization ─ S21 appearance
```

**Why export comes first:** the archive is unprotected *today*, independent of what
gets built next. S06 and S07 both rewrite every byte of stored data on a live device.
Doing either without a restore path is a bet with no hedge.

**Phase 2 has no dependency on Phase 1.** If you want two quick wins before the
plumbing, S03 and S05 are each an afternoon and immediately visible.

---

## Releases

| Release | Sessions | Theme |
| --- | --- | --- |
| `v1.13-echo` | S00–S05 | Your messages can leave the phone, and sending tells the truth |
| `v1.14-echo` | S06–S08 | The passcode protects the data |
| `v1.15-echo` | S09–S11 | Control over the inbox |
| `v1.16-echo` | S12–S13 | Under duress |
| `v1.17-echo` | S14–S16 | Picture and group messages |
| `v1.18-echo` | S17–S21 | Platform fit and polish |

---

# Phase 0 — Scaffolding

## S00 · Set up for multi-session work · `S` — **done**

- [x] Write `CLAUDE.md`: the no-`INTERNET` rule, the permission ledger pointer, the
      real-data testing constraint, the store shape, the string-extraction convention,
      release/versioning convention.
- [x] Add the `.debug` applicationId suffix (see above) and confirm both installs
      coexist on the phone.
- [x] Add a debug-only seed helper that fills the store with fabricated threads, so
      storage and crypto work is never first tested against real messages.
- [x] Confirm `./gradlew :app:testDebugUnitTest` is green from a clean checkout.

**Done when:** a debug Echo sits next to the real one on the phone, holding fake data.

### What shipped

- `CLAUDE.md` — invariants, the "which system component already holds it?" table,
  the store pattern, house style, the `com.veil.messages` / Echo naming history.
- `app/build.gradle.kts` — a `debug` build type with the applicationId suffix.
- `app/src/debug/res/values/strings.xml` — the *Echo (debug)* label.
- `app/src/debug/java/.../debug/DebugTools.kt` — the seed, plus a message wipe.
- `app/src/release/java/.../debug/DebugTools.kt` — a no-op twin with `ENABLED = false`,
  so `SettingsScreen` can call it unconditionally and the seed cannot ship.
- `DebugTools.IMPORTS_PHONE_SMS` — false in debug, true in release, gating the one-time
  system-SMS import. **Added later, on the first run of the rig against a real phone**: the
  debug install was about to swallow 2 000 of the 8 375 texts in the system provider, which
  is precisely the thing the rig exists to prevent. Same twin-object pattern as `ENABLED`.
- `ui/SettingsScreen.kt` — a Developer group behind `DebugTools.ENABLED`.

**Verified:** debug manifest is `com.veil.messages.debug` and release is
`com.veil.messages`; the debug label reads *Echo (debug)*; the seed data appears in
the debug APK's dex and is **absent** from the release APK (stub compiles to 1 091
bytes vs 7 096). Unit tests and both variants build clean.

### Decisions taken

- **Source-set override, not `resValue`,** for the debug app name — see above.
- **`DebugTools` is two source sets, not a `BuildConfig.DEBUG` guard.** `buildConfig`
  is not enabled in this project, and the twin-object pattern keeps the seed out of
  the release *compilation* rather than merely out of the code path.
- **No `RELEASE_NOTES.md` entry.** S00 changes nothing a user of a release build can
  see. The `v1.13-echo` section gets created by S01, the first user-visible change.

### The seed deliberately carries awkward cases

Not a uniform sample — it holds what the roadmap has to handle, so features meet them
on the first run instead of months later on a real message: a one-time code and a bank
alert with a code *and* a link (S04), an alphanumeric short-code sender with no digits
to normalise, the same person under two spellings of their number (the thread-key
merge), a message long enough to split into several SMS parts (S05), and a 120-message
thread so the store rewrite (S06) has something with weight.

---

# Phase 1 — Safety net

## S01 · Encrypted export · `M` — **done**

Ledger §I. The archive currently has one copy and no exit.

- [x] Define the backup format: a versioned envelope (format version, KDF params,
      salt, nonce) wrapping the JSON of messages, contacts, pins, quick replies
      and drafts. Write it down in a comment — S02 and every future migration read it.
- [x] Derive the file key from a **user-typed passphrase**, separate from the app
      passcode, so the file is safe sitting on a laptop. Reuse the PBKDF2 helper
      shape from `lock/LockState.kt`.
- [x] Write through `ACTION_CREATE_DOCUMENT` — no permission, the user picks the file.
- [x] Settings row under a new "Backup" group. Warn plainly that losing the
      passphrase means losing the file.
- [x] Unit test: encode → decode round-trips every store type without loss.
- [x] **On-device:** export from the debug install with seeded data, confirm the file
      lands where chosen and the locker does not re-prompt on return.

**Touches:** new `data/Backup.kt`, new `test/.../BackupTest.kt`, `ui/SettingsScreen.kt`,
`MainActivity.kt` (launcher).

**Done when:** a file lands in Downloads, and the unit test proves it decodes back.

**Risk:** none to existing data — this is read-only over the store.

### The format, in short

UTF-8 JSON envelope; header in the clear so a file can be identified without the
passphrase. PBKDF2-HMAC-SHA256 at 210 000 rounds (matching the locker), AES-256-GCM,
fresh 16-byte salt and 12-byte nonce per export, header bound to the ciphertext as
GCM AAD so the version cannot be edited to fool a future parser. Full spec in the
KDoc on `Backup`. **Bump `Backup.VERSION` and keep the old path readable** when
changing it; `decode` refuses anything newer than it understands rather than guessing.

### Decisions taken

- **`java.util.Base64`, not `android.util.Base64`.** The Android one is a stub under
  JVM unit tests and throws; the format has to stay testable off-device. Available
  from API 26, which is minSdk.
- **The passcode is never exported.** A restoring phone keeps its own locker, and
  carrying the hash would hand an attacker a second PBKDF2 target for the same six
  digits. There is a test asserting the key names never appear in a backup.
- **Format-level failure tests live in S01, not S02.** `decode` is written here, so
  wrong-passphrase, truncated, altered-ciphertext, not-a-backup and future-version
  are covered here. S02 keeps the *merge* tests — that is its own risk, not the
  format's.
- **`peek()` added beyond the plan's scope**, reading version-and-readability from the
  header without a passphrase. S02 needs to reject an unreadable file *before* asking
  someone to type a secret.

### Verified

34 unit tests pass (12 new), 0 skipped. Debug and release both build.
`AndroidManifest.xml` is byte-identical to `main` — **the export added no permission.**

**On device** (Moto edge 50 fusion, Android 16, `com.veil.messages.debug` beside the real
install, 133 seeded messages): the file lands in Downloads under the offered name
`echo-backup-2026-08-30.echobak`, 39 508 bytes, and **the locker does not re-prompt** on the
way back from the picker — `beginTrustedExcursion` holds across `ACTION_CREATE_DOCUMENT`.

The file was then **decrypted on a laptop with nothing but the documented format and the
passphrase** — PBKDF2-HMAC-SHA256 at 210 000 rounds over the header's salt, AES-256-GCM with
the header's nonce, `echo-backup:v1` as AAD — and it opened. That is the property the whole
session is for: the archive is recoverable without Echo, so a backup is not a bet on this app
still existing. Contents matched the store exactly (6 threads / 133 messages / 3 contacts /
5 quick replies / 1 draft), and two exports of identical data carried **different salt and
nonce**, as the format requires.

Grepping the raw file for `charger`, `771204`, `Anaya`, `hdfcbank`, `9900012345` and the draft
text returns nothing — the payload really is opaque — and so does grepping for `pin_hash`,
`pin_salt`, `passcode` and `veil_pin`, which is the on-device half of the "the passcode is
never exported" decision the unit test already pins.
(The merged manifest also lists `USE_FINGERPRINT` and
`DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`; both are injected by `androidx.biometric`
and `androidx.core` respectively and pre-date this work — see Parking lot.)

## S02 · Restore · `M` — **done**

- [x] Read through `ACTION_OPEN_DOCUMENT`; wrong passphrase fails with a clear message,
      not a crash.
- [x] Decide and implement the merge strategy: **merge, never clobber** — reuse the
      duplicate-detection already in `MessageStore.importBatch` (same body + timestamp
      + direction). Report "Restored N messages, skipped M duplicates".
- [x] Refuse a file whose format version is newer than the build understands.
- [x] Unit tests: merge into an empty store, merge into a populated store, wrong
      passphrase, truncated file, future format version.
- [x] **On-device:** on the debug install — seed, export, wipe messages, restore, and
      confirm the threads come back. Then restore the same file again and confirm it
      reports that nothing changed.

**Done when:** export from the debug install, wipe it, restore, and the threads
come back identical. Only then is Phase 3 unblocked.

**Risk:** high — this writes to the store. Test exclusively on the debug install.

### The merge rules

| Store | Rule |
| --- | --- |
| Messages | Added unless the same body + timestamp + direction is already in that thread. |
| Contacts | Added unless the number already matches a saved contact. |
| Pins | Set union — `Pins.merge`, not `toggle`. |
| Quick replies | Union, this phone's order first. |
| Drafts | Only for threads with nothing half-typed. A live draft always wins. |

The flow is **file → passphrase → summary → apply**, in that order on purpose: the
envelope header is readable without the passphrase, so a wrong or too-new file is
rejected before anyone types a long secret, and the summary is the last chance to
notice it's the wrong backup before the one write in Echo that has no undo.

### Decisions taken

- **`MessageStore.importBatch` was split**, with the merge extracted to a pure
  `mergeImports(current, items)` and the store write left as a thin wrapper. Same
  logic, now reachable from a JVM test — `SecureStore` needs an Android context, and
  this code writes to a store holding the only copy of a history. The existing eight
  `MessageStoreMergeTest` cases still pass unchanged, which is the evidence the
  refactor was behaviour-preserving.
- **`ImportItem` gained `status: MsgStatus?` and `read: Boolean`.** Without them a
  restore laundered a failed send into a sent one and marked every unread message
  read. `status` is *nullable* so `SmsImporter` — which passes neither — keeps its
  exact previous behaviour; there is a test pinning that.
- **`Pins.merge` added.** `toggle` was the only entry point and would have been
  actively wrong here: a thread pinned both in the backup and on the phone would have
  come back *un*pinned.
- **A confirmation step was added beyond the plan's list.** Restoring is the only
  write in the app with no undo, so it shows the file's date, counts and origin first.

### Verified

47 unit tests pass (13 new), 0 skipped. Debug and release both build.
`AndroidManifest.xml` still byte-identical to `main` — **restore added no permission.**

**On device:** seed → export → *Delete all messages* → restore. All six threads came back,
the draft with them. Then the same file was restored a second time.

The evidence that the restore was *exact* rather than merely plausible is an export taken
afterwards: decrypted on the laptop, its payload is **identical to the pre-wipe export** —
same 6 threads, same 133 messages, same 3 contacts, 5 quick replies and 1 draft, once
`exportedAt` and the regenerated message ids are set aside. So the round trip loses nothing,
and the second restore added nothing, which is the merge being idempotent rather than the
summary claiming it.

Three failure paths were walked on the device too, none of which crashed:

| Given | What happened |
| --- | --- |
| Wrong passphrase | *"Wrong passphrase, or the file has been altered."* inline, prompt stays open |
| Header edited to `"version": 2` | Refused **before** the passphrase was asked for — `peek()` doing its job |
| A text file renamed `.echobak` | Same: rejected at the picker, no prompt |

The store was re-checked after each and was untouched.

---

# Phase 2 — Free correctness wins

No storage risk. Each of these is small and immediately visible.

## S03 · Sending tells the truth · `S` — **done**

Ledger §III.

- [x] **Delivery reports.** Build a second `PendingIntent` array and pass it as the
      final argument to `sendMultipartTextMessage`. `MsgStatus.DELIVERED` and its
      "· Delivered" label already exist and are unreachable today.
- [x] **Retry a failed send.** Tap a failed bubble to resend; add "Resend" to the
      long-press sheet.
- [x] **Reply on the SIM the message arrived on.** Read the subscription id from the
      incoming broadcast extra, store it on `Message`, send with
      `SmsManager.createForSubscriptionId(subId)`. No permission — the id came from
      the message, not from enumerating SIMs. Stop there; a SIM *picker* would need
      `READ_PHONE_STATE`.
- [x] **On-device:** a real text to this phone's own number reaches *Delivered*, and the
      reply after it goes out on the subscription the incoming one arrived on.

**Touches:** `sms/SmsSender.kt`, `sms/SmsReceiver.kt`, `data/Models.kt`,
`ui/ChatScreen.kt`, plus new `sms/SmsStatusReceiver.kt` and `sms/DeliveryReport.kt`,
`data/MessageStore.kt`, `sms/NotificationReplyReceiver.kt`, `MainActivity.kt`,
`AndroidManifest.xml`, `res/values/strings.xml`.

**Done when:** a text to yourself reaches "Delivered", and on a dual-SIM phone a
reply goes out on the receiving line.

### Decisions taken

- **The reports come back to a manifest receiver, not a runtime one.** The old sender
  registered a `BroadcastReceiver` on the application context and unregistered it once
  every part had reported. That is fine for a send report, which lands in seconds while
  the user is still looking at the screen — and useless for a delivery report, which can
  take minutes and arrives after Android has reclaimed the process. A runtime receiver
  dies with that process and the report is simply lost, leaving the message on "Sent"
  for ever. `SmsStatusReceiver` is declared in the manifest, `exported="false"`, and the
  PendingIntents name it as an explicit component. This also removed the app's only
  `ContextCompat.registerReceiver` call — see the Parking lot, since the permission that
  was blamed on it is still there.
- **Delivery PendingIntents are mutable; send PendingIntents are not.** The platform
  returns the status report by *filling in* the PDU on the delivery intent, and
  `FLAG_IMMUTABLE` is precisely the instruction to ignore a fill-in — marked immutable, a
  delivery report arrives empty and unreadable. Safe here because the intent names a
  non-exported receiver in this app as an explicit component, so a fill-in cannot redirect
  it. A send report carries everything in its result code, so it stays immutable.
- **Each PendingIntent carries a unique data URI.** PendingIntents are matched on action,
  data and component and *never* on extras, so without it every part of every message in
  flight would collapse onto one PendingIntent and all but the last report would be
  addressed to the wrong message.
- **`MessageStore.nextStatus` replaced the old `updateStatus` assignment.** A two-part
  message reports four times and the network hands those over in any order, so assigning
  the newest lets part two's "sent" overwrite part one's "delivered". The rule: a failure
  anywhere wins and sticks, a retry (`SENDING`) always wins because a person asked for it,
  and otherwise the state only moves forward along the enum. Pinned over every permutation.
- **A retry keeps the message's id and timestamp.** It is the same sentence sent again,
  not a new one: moving it would tear it out of the exchange it belongs to and re-sort the
  inbox around a message typed hours ago. Only the state goes back to Sending.
- **`Failed` became "Not delivered"** in the bubble, which is the user's side of the screen
  and now pairs with the Delivered it sits beside.
- **The subscription id is never restored from a backup.** It names a SIM *slot* on the
  phone that wrote the file and the platform reassigns those — another handset, or the same
  one after the SIM was reseated, gives that number a different id. Carried across it would
  send replies down a line the user never chose. It is written into the file (it is what the
  store holds) and dropped on the way in; `Restore.toImportItems` says so and a test pins it.
- **The whole of `dispatch` is guarded, not just the send.** Naming a SIM that has since been
  removed throws out of `smsManager` before the radio is ever reached, and an uncaught throw
  there would take the app down from the send button. Anything that fails before the radio
  accepts the message means no report is coming, so it is marked failed on the spot — where
  the retry can reach it.
- **Two additions to the debug rig, beyond the plan's list.** The seeded "send that never
  landed" was in fact stored as *sent* — an `ImportItem` with no status is assumed sent,
  because that is what the system-SMS importer means by an outgoing message — so the rig had
  nothing to press Resend on; it now carries `MsgStatus.FAILED` explicitly. And Developer ▸
  *Replay send reports* walks the newest sent message through Sent and then Delivered using
  the same broadcasts the platform sends, to the same receiver, by the same route. Without it
  the only way to see a report on the rig is a real text, and on this phone a real text lands
  in the **real** Echo — the archive the rig exists to stay away from.

### Verified

118 unit tests pass (20 new), 0 failures, 0 skipped, no compiler warnings. Debug and release
both build. The manifest gained a `<receiver>` and **not one permission**: the `uses-permission`
set is byte-identical to `main`, in the source and in both merged manifests.

**On the rig** (`com.veil.messages.debug`, seeded, the real Echo left holding the SMS role
throughout): the failed seed message reads *"8:38 pm · Not delivered"* with *"Tap to send again"*
under it, and the long-press sheet offers **Send again** on that bubble and not on the sent one
above it. *Replay send reports* moved a bubble from *· Sent* to *· Delivered*, and
`dumpsys activity broadcasts` shows both actions dispatched to
`com.veil.messages.debug/com.veil.messages.sms.SmsStatusReceiver`.

**On the radio**, one text to this phone's own number and one reply, exported afterwards and
decrypted on the laptop from the documented format alone:

| | subscription id | status |
| --- | --- | --- |
| out — first message, thread had no incoming yet | `-1`, so the default line | **DELIVERED** |
| in — the same text arriving back | **`1`** | — |
| out — the reply | **`1`**, the line it arrived on | **DELIVERED** |

That table is the whole session. `DELIVERED` is a real carrier status report, parsed and
classified — the state was unreachable before this. The `1` on the incoming message was read
off the broadcast extra with **no `READ_PHONE_STATE`**, and matches the phone's only active
subscription (`dumpsys isub`: slot 0 → subId 1, slot 1 absent). The `1` on the reply is
`createForSubscriptionId(1)` having actually run, with nothing in the log. And the first
message going out on `-1` is correct rather than a miss: nothing had arrived in that thread
yet, so there was no line to answer on.

**Not verified here:** that a reply goes out on the *other* line, because this phone has one
SIM — slot 1 is empty, so there is no second subscription for the code to get wrong. The
mechanism is exercised end to end above and pinned in `MessageStatusTest`; the two-line case
waits for a phone with both slots filled. Nor is a report waking a *dead* process: a real one
never arrived late enough to try it, and a shell `am broadcast` is not a proxy — Android will
not start a stopped process for one without `FLAG_INCLUDE_STOPPED_PACKAGES`, which the platform
does not need. The manifest receiver is at worst equal to the runtime one it replaced, which
could not survive process death at all.

## S04 · Notifications stop losing messages · `M` — **done**

Ledger §III.

- [x] **Stack messages per thread.** `MessagingStyle` is rebuilt with one
      `addMessage` per arrival, so three texts in a row show only the third. Replay
      the last few messages of the thread into the style.
- [x] **Group summary** across threads.
- [x] **"Copy 483920" action.** Run the existing `Linkify.tokens()` in `SmsReceiver`;
      when a message holds exactly one 4+ digit run, replace the third action button
      with a copy-code button. This is the mitigation for Echo breaking SMS autofill
      phone-wide — highest value in this session.
- [x] **MMS arrival notice.** `MmsReceiver` is an empty body and Echo owns MMS
      delivery, so picture messages vanish with no trace. Post *"Picture message from
      X — Echo can't open this yet"* until S14 lands.
- [x] **On-device:** three texts in a row arrive as one notification holding all three,
      an OTP goes to the clipboard from the shade with the app closed, and a picture
      message announces itself by name.

**Touches:** `util/Notifications.kt`, `sms/SmsReceiver.kt`, `sms/MmsReceiver.kt`,
`sms/NotificationMarkReadReceiver.kt`, `sms/NotificationReplyReceiver.kt`,
`ui/Linkify.kt`, `MainActivity.kt`, `AndroidManifest.xml`, `res/values/strings.xml`,
plus new `sms/MmsPdu.kt` and `sms/NotificationCopyCodeReceiver.kt`, and two rows in
the debug rig.

**Done when:** three rapid texts show all three; an OTP is copyable from the shade
without unlocking; an MMS announces itself.

### Decisions taken

- **The shade replays what is still unread, not the tail of the thread.** The obvious
  repair for "three texts show only the third" is to replay the last few messages of the
  conversation, which is what most messaging apps do. This replays only the unread ones.
  Putting a message someone has already read and dismissed back on their screen is a thing
  an app with Echo's promises should not do, and a notification is about what you missed,
  not about the conversation. Six is the cap; a burst longer than that keeps the newest six.
- **That made clearing the notification mandatory, in four places.** A notification built
  from the unread set is wrong the moment the set changes, so opening the chat, *Mark as
  read* in the shade, *Mark as read* in the inbox and deleting a thread all take it down —
  the last two were not previously connected to the shade at all, because the old
  notification was a snapshot of one message and had nothing to go stale.
- **A code is offered only when the message contains exactly one thing that could be one,
  and it is read from the whole unread run.** Narrower than the plan's "4+ digit run":
  **4 to 8 digits**, which leaves out phone numbers, nine-digit references, amounts and
  dates, so an ordinary *"Your OTP is 483920. Call 18001234567 for help"* still offers the
  code instead of giving up. Two code-shaped runs means the message is genuinely ambiguous
  and nothing is offered. And the search runs newest-first over the messages the
  notification is showing, not just the one that arrived: banks routinely split a code and
  its "never share this" warning across two texts, and reading only the newest would put
  the button up and take it away again before it could be pressed. The known miss is a bank
  alert saying *"a/c ending 4417"*, which offers 4417 — one extra button, and every rule
  that excludes it also excludes real codes. `LinkifyTest` pins that trade-off.
- **A notification id is a person, not a spelling of their number.** `threadId` hashes
  `PhoneNumbers.key(address)`, the same identity threads, pins and the blocklist use. Keyed
  on the raw text, the id an arrival posts under and the id opening the conversation cancels
  are different whenever the carrier and the stored thread disagree about the country code —
  and the shade keeps offering messages that have been read. This is the bug `mergeByThreadKey`
  already fixed once, in the one place that had not been told.
- **The summary counts the store, not the shade.** It is the same number the inbox badges
  show, so the app and the shade never contradict each other; the cost is that it can
  outlive the notifications under it, since a reboot empties the shade but not the store.
  When that happens it stands alone as a plain "you have unread messages", which is why it
  carries a content intent that opens Echo rather than only expanding a group.
- **It is cancelled only when nothing at all is unread, and everything that is not a
  conversation stays outside the group.** Cancelling a group summary cancels its children —
  found on the device, where marking one of two threads read made the picture-message notice
  standing beside it disappear. The MMS notice and the "you replied" confirmation are now
  posted ungrouped, and the summary is left standing even when a single thread is unread and
  Android draws the group as a lone notification anyway.
- **The summary alerts through its children** (`GROUP_ALERT_CHILDREN`). It is posted
  immediately after the arrival that caused it, so without this one text buzzes the phone
  twice.
- **No conversation title on a one-to-one chat.** Setting one alongside the content title
  made the shade print the name twice — *"Anaya Rao: Anaya Rao"* — on the line Android draws
  for each thread when the group is collapsed, which is the line most often read. Only
  visible on the device, in the collapsed group, and only after two threads were unread at
  once. The reply confirmation keeps its conversation title, because its only speaker is
  "You" and nothing else there would say who was answered.
- **`MmsPdu` reads just enough of the push to name the sender, and gives up early.** The
  full WSP/MMS encoding is a large spec and S14 needs a real parser; this walks the header
  fields that come before `From` and returns null the moment it meets anything it does not
  recognise. Null is a normal outcome — the notice is posted either way, just without a
  name — and losing the name is a much smaller failure than losing the message. It is free
  of Android classes so it can be tested against a byte array, and `MmsPduTest` feeds it
  every prefix of a real notification plus 200 bytes of rubbish.
- **The rig was still eating real texts, and now it does not.** The parked item below said
  to decide this here. `SMS_RECEIVED` reaches every app holding `RECEIVE_SMS`, so the debug
  install had spent a week quietly filing a copy of every text the phone received — real
  bank alerts and a real person's messages were in it, with a duplicate notification for
  each. `DebugTools.RECEIVES_LIVE_SMS` is false in debug, and `SmsReceiver` returns before
  it touches the store. The parked note's worry — that this leaves the rig unable to test
  the receive path — is answered by Developer ▸ *Fake an incoming text*, which files and
  announces a fabricated text down the same code path, in a scripted order that reaches
  every case this session added. The guard never applies when Echo *is* the default app:
  then the broadcast is the only place the message exists.

### Verified

150 unit tests pass (32 new: 13 in `NotificationsTest`, 11 in `LinkifyTest`, 8 in
`MmsPduTest`), 0 failures, 0 skipped. Debug and release both build. The manifest gained one
`<receiver>` and **not one permission** — the `uses-permission` set is byte-identical to the
previous commit, and both merged manifests still hold the same eight entries.

**On the rig** (`com.veil.messages.debug`, wiped and re-seeded, the real Echo left holding
the SMS role throughout), driven by *Fake an incoming text* and read back out of
`dumpsys notification` and a `uiautomator` dump of the shade:

| after | the shade held |
| --- | --- |
| 1 text | summary *"1 new message · In 1 conversation"*, one child |
| 3 texts, same sender | **one** child with `number=3`, expanding to all three lines |
| + 1 text, second sender | two children, summary *"4 new messages · Across 2 conversations"* |
| + a picture message | a third notice, **ungrouped**, *"Picture message from Vikram Shet"* |
| *Mark as read* on one thread | that child gone, summary *"1 new message · In 1 conversation"*, and **both the other thread and the picture notice still standing** |

The three lines are the whole session: *"are you free later?"*, *"or tomorrow morning works
too"* and *"483920 is your one-time code."* in one notification, where before only the third
would have survived. The action row read **Reply · Mark as read · Copy 483920**; tapping the
third with Echo closed left the notification in place with *"Code copied"* under it and the
button replaced by a canned reply — the store still says the message is unread, because
copying a code is not reading the text it came in.

The picture-message name is real parsing, not a fixture: the rig builds an `M-Notification.ind`
with the header fields in the order carriers send them, and the sender came back through
`MmsPdu`, the `/TYPE=PLMN` suffix stripped, and resolved against the seeded address book.

**Not verified here:** that the clipboard really holds the code — `dumpsys clipboard` prints
nothing and there is no way to read a clip over adb. What is shown is that `Clip.copy`
returned: the confirmation is posted after it, from a broadcast receiver, with the app closed.
Nor that a code split across two texts keeps its button, which needs a fabricated pair the
rig's script does not have; that one is unit-tested instead.

## S05 · Intents and the composer · `S` — **done**

Ledger §II and §III.

- [x] **`IME_FLAG_NO_PERSONALIZED_LEARNING`** on every composer — chat, recipient
      field, contact editor, quick-reply editor. The keyboard is the one uncontrolled
      way out of an app with no `INTERNET`. The lock screen is already safe (in-app
      keypad, no IME).
- [x] **Handle the `sms:` intent.** The manifest accepts `SEND`/`SENDTO`/`sms:` but
      `MainActivity.onCreate` never reads the intent, so tapping a number in a browser
      drops you on the inbox. Parse the URI and `EXTRA_TEXT` into a pre-filled
      `Screen.NewMessage`. Handle `onNewIntent` too — the activity is usually alive.
- [x] **Segment counter** in the composer past ~120 characters. Show parts, and
      account for the encoding flip: one emoji switches to UCS-2 and cuts the segment
      to 67 characters.
- [x] **Clipboard auto-clear** 60s after a copy, if the clip is still Echo's.
- [x] **On-device:** `adb shell am start -a android.intent.action.SENDTO -d sms:5551234`
      opens a pre-filled composer; the same while Echo is already open (that is the
      `onNewIntent` path); and the keyboard shows its incognito indicator in a chat.

**Touches:** new `util/SmsLength.kt`, `util/ComposeIntent.kt`, `ui/NoKeyboardLearning.kt`,
plus `util/Clip.kt`, `ui/ChatScreen.kt`, `ui/NewMessageScreen.kt`, `MainActivity.kt`,
`VeilApp.kt`.

**Done when:** `adb shell am start -a android.intent.action.SENDTO -d sms:5551234`
opens a pre-filled composer.

### Decisions taken

- **The IME flag is applied once at the app root, not per field.** Compose offers no
  way to set `EditorInfo.imeOptions` through `KeyboardOptions` — `PlatformImeOptions`
  only reaches `privateImeOptions`, which is a vendor string, not this flag. The
  supported route is `InterceptPlatformTextInput` (experimental, Compose 1.7), which
  wraps the text-input session and lets the `EditorInfo` be amended. Wrapping the root
  means a text field added in a later session is covered without anyone remembering.
  **The flag is advisory** — a keyboard may ignore it, and a hostile one will; it is
  honoured by the major keyboards, which is the realistic threat.
- **`Screen.List` was renamed `Screen.Inbox`.** It shadowed `kotlin.collections.List`
  inside the sealed interface, so `List<String>` there resolved to the screen and
  would not compile. Renaming beats qualifying `kotlin.collections.List` at each use.
- **`SmsLength` is hand-rolled rather than `SmsManager.divideMessage`.** The API needs
  a device, which would put the rule deciding what the user is *charged* beyond reach
  of a test. Split points match GSM 03.38.
- **`ComposeIntent` decodes percent-escapes itself.** `URLDecoder` throws on a stray
  `%` — ordinary in a shared body — and always maps `+` to a space, which silently
  turns `+919900012345` into ` 919900012345`. Both have tests.
- **`NewMessageScreen` now takes `initialNumbers: List<String>`**, since an `sms:` URI
  may carry several recipients and the screen already supported chips.

### Known limit: clipboard auto-clear is best-effort

From Android 10 only the foreground app may read or write the clipboard. So copying a
code and switching straight to another app to paste it leaves the clip in place —
Echo cannot reach it. What is covered is the common case: the clear fires after a
minute while Echo is open, and `Clip.clearIfDue` runs on the way back to the
foreground for clips whose minute elapsed while away. Documented in `util/Clip.kt`.
**Nothing can clear a clip while another app is in front**, so this should not be
described to users as a guarantee.

### Two GSM facts the tests pin, because both were counter-intuitive

- `Ç` is in the 7-bit alphabet and `ç` is **not**, so one lowercase cedilla drags a
  whole message to UCS-2 and halves the allowance. My first draft of the test assumed
  otherwise and failed; the code was right.
- `€` and `{ } [ ] \ ~ | ^` are sendable in 7-bit but cost **two** units each, so they
  reach the limit at half the rate.

### Verified

72 unit tests pass (25 new), 0 skipped, no compiler warnings. Debug and release build.
`AndroidManifest.xml` still byte-identical to `main` — **S05 added no permission.**

**On device**, with the intent aimed at the debug package explicitly so it could not land on
the real install (`cmd package query-activities` confirms the debug manifest does resolve
`SENDTO sms:` on its own):

- **Cold start** — `am start -a android.intent.action.SENDTO -d sms:5551234` on a stopped
  process shows the passcode screen, and the composer opens pre-filled *after* unlocking. The
  target really does wait behind the locker rather than being dropped.
- **Warm start** — the same while the inbox is open goes straight to a pre-filled composer.
  That is `onNewIntent`, which is the path a tapped link actually takes.
- **Both `ComposeIntent` decisions held.** `sms:+919900012345?body=…` kept its **`+`** — it did
  not become a space, which is what `URLDecoder` would have done — and resolved to the seeded
  contact. The body `Meet%20at%207%20%E2%80%94%20100%25%20sure%20100%` came through as
  `Meet at 7 — 100% sure 100%`: escapes decoded, and **the stray trailing `%` did not throw.**
- **The IME flag is really on the wire.** `dumpsys input_method` reports `imeOptions=0x43000000`
  for the message composer and `0x3000006` for the phone field — both carry `0x01000000`,
  `IME_FLAG_NO_PERSONALIZED_LEARNING`. Two different field types confirm what the root wrap is
  supposed to guarantee: it is structural, not per-field.
- **The segment counter appears where the code says**, not where the plan said. It stays quiet
  until `parts > 1 || remaining <= 25`, so at 137 characters it reads *"23 left"* — correct for
  GSM 7-bit's 160. The plan's "past ~120 characters" was approximate; the real threshold is 135.

> **Ship `v1.13-echo` here.**

---

# Phase 3 — Storage foundation

Both sessions rewrite every byte of stored data on a live device. Neither starts
until S02 is verified.

## S06 · Split the store · `L` — **done**

Ledger §I. All conversations live as one JSON string under one prefs key, so every
inbound text, status change and read-flag flip re-encrypts the entire archive.

- [x] Move to one record per conversation, or a file-backed store. Decide which in
      this session and write the reasoning into `CLAUDE.md`.
- [x] Make the value type able to hold binary — S14 needs it for MMS parts.
- [x] Migration from `conversations_v1`, following the shape of the existing
      `mergeByThreadKey` migration: run once, write back once, never on every launch.
- [x] Raise or remove the 2 000-message import cap once writes are cheap.
- [x] Tests: migration from a v1 blob, idempotency on second launch, a store with
      one thread, a store with 5 000 messages.
- [x] **On-device:** the new build installed over the 1.12 debug install, so the store it
      migrated was one the old code wrote. Export before and after, both decrypted on the
      laptop: identical payloads. Second launch rewrites nothing; one arriving text rewrites
      one record; Developer ▸ *Put the old store back* replays the whole thing.

**Touches:** `data/MessageStore.kt`, `data/SecureStore.kt`, new `data/RecordStore.kt`,
`sms/SmsImporter.kt`, `ui/SettingsScreen.kt`, the debug rig, and two new test classes.

**Done when:** the debug install migrates a seeded v1 store with no message lost,
and a second launch is a no-op.

**Risk:** high. Export from the real install before installing this anywhere near it.

### What shipped

- `data/RecordStore.kt` — a directory of independently encrypted records, keyed by a string
  id, holding `ByteArray`. AES-256-GCM, fresh nonce per write, atomic write-then-rename with
  an `fsync` before the rename. The full file format is in the KDoc.
- `data/SecureStore.kt` — now offers two shapes: the existing `EncryptedSharedPreferences`
  key/value half, and `records`, the archive. The record key is 32 random bytes generated on
  first run and kept in the preferences, so it is wrapped by the Keystore master key.
- `data/MessageStore.kt` — every mutation writes the one conversation it changed. `load()`
  gained the one-time migration and a guard against being run twice.
- `sms/SmsImporter.kt` — the 2 000-message cap is gone.
- Settings ▸ Developer ▸ **Put the old store back**, which writes the archive back as a v1
  blob and clears the records so the migration runs again on the next launch.

### Decisions taken

- **One record per conversation, not per message.** A thread is the unit a change lands in.
  Per-message records make an append O(1) rather than O(thread), and turn a launch into eight
  thousand file opens on the phone this is developed against — while forcing every screen to
  reassemble a conversation before it can draw it. Per-thread costs 20 KB a write against a
  1 MB archive and changes nothing above the store.
- **The archive is still held in memory in full**, and still handed to the UI as one
  `StateFlow<List<Conversation>>`. Only what reaches the disk on a change is different. A
  lazily-loaded store would have rippled through every screen for no gain: the cost being paid
  was the writing, not the holding.
- **The key is a wrapped data key, not a Keystore key used directly** — and that is the whole
  point of the indirection. S07 was written down as "decrypt with the old key, re-encrypt with
  the new", which across thousands of records is a migration that can half-finish and leave an
  archive that is neither. With the records encrypted under a data key that is itself wrapped,
  S07 re-wraps 32 bytes and touches no message at all. The largest risk in the plan came out
  of it. `CLAUDE.md` says so where S07 will look.
- **Record files are named `SHA-256(per-install salt ‖ id)`.** A conversation id is a phone
  number and file names are encrypted by nothing, so naming records after ids would print an
  address book into a directory listing. The salt is there because ten digits is a space you
  can exhaust on a laptop, and it is deliberately *not* part of the GCM AAD: binding names
  into the ciphertext would have made a lost salt equal a lost archive, where today `readAll`
  reads every record and takes each id from inside it.
- **Every record carries its own id inside the ciphertext.** That is what lets the names be
  one-way and still allow `readAll()` to return a map — and it catches a file copied into
  another record's slot, which is otherwise a silent way to hand back the wrong thread.
- **A record that will not decrypt is skipped and left on disk, never deleted.** It is the one
  case where bytes that cannot be read might still be someone's messages.
- **The migration proves the copy before deleting the original**, which is the rule the whole
  session turns on: records are written, read back, and checked for thread count, ids and
  message count before the marker is set and `conversations_v1` is removed. A migration that
  cannot write — a full disk is the realistic way — leaves Echo writing the old blob and
  trying again next launch, rather than declaring success over one copy of a history.
- **An unreadable v1 blob is left where it is.** There is nothing to carry across, so records
  take over; but the bytes are not deleted, where before the first arriving text would simply
  have written over them.
- **`load()` only does anything once.** This closes the parked item from S03: every receiver
  called `SecureStore.init` + `MessageStore.load()`, and the second of those re-read the whole
  store from disk on every broadcast, overwriting the in-memory state the UI and the other
  receivers shared. Harmless while a load was one blob read; not something to keep now that it
  is a directory walk. The receivers' calls stay — they cost nothing and they are still what
  makes a cold-process broadcast correct if `VeilApp` ever stops loading.
- **Duplicate detection moved to a fingerprint set.** `mergeImports` compared every incoming
  item against every message already in its thread, which is quadratic and is the real reason
  the import cap existed. `timestamp|direction|body` in a `HashSet` per thread makes an import
  linear, and removing the cap affordable.
- **The import cap is gone rather than raised.** 2 000 of 8 375 messages, with nothing said
  about the other 6 375 — the missing years looked like they had never existed. There is no
  number that is honest here except all of them.
- **`mergeImports` now reports which threads it touched**, so an import writes those and
  leaves the rest of the archive alone. A thread whose address merely improves to a fuller
  spelling counts as touched, which is easy to miss: no message was added, but the record on
  disk is stale.
- **The Developer rows keep their hardcoded strings.** The string-extraction convention exists
  so S20 is possible; these are inside `if (DebugTools.ENABLED)`, which folds away in a release
  build, so extracting them would ship strings for a screen that does not exist and hand a
  translator four rows nobody can reach.

### Verified

182 unit tests pass (32 new: 16 in `RecordStoreTest`, 16 in `ArchiveMigrationTest`), 0
failures, 0 skipped, no compiler warnings. Debug and release both build.
`AndroidManifest.xml` is byte-identical to the previous commit and both merged manifests hold
the same eight entries — **the store rewrite added no permission.**

The measurement the session exists for, taken in `ArchiveMigrationTest` so it stays true: an
archive of 5 000 messages across 50 threads is **993 050 bytes** of ciphertext on disk, and
recording one arriving text now rewrites **20 034** of them — one file, 2%. Before, it was all
of it, on the main thread, for every text, every delivery report and every conversation opened.

The migration is tested where it is dangerous rather than where it is convenient: `migrate`
takes its `RecordStore` as a parameter, so a v1 blob of 5 000 messages, a second launch, a
half-written earlier attempt, a directory that cannot be written to, an unparseable blob and a
record that has been altered on disk all run in a JVM test.

**On the phone** (Moto edge 50 fusion, `com.veil.messages.debug` upgraded in place over the
1.12 build, so the store being migrated was one the *old* code wrote — the real Echo held the
SMS role throughout and was never launched, installed over or read from):

| | before | after |
| --- | --- | --- |
| `shared_prefs/veil_secure_store.xml` | 45 358 bytes | **3 310** — `conversations_v1` gone |
| `no_backup/archive/` | did not exist | **6 `.rec` files**, one per thread |
| record sizes | — | 367 · 409 · 608 · 1 190 · 1 470 · **28 033** (the 120-message thread) |
| the inbox | 6 threads | the same 6, same order, same previews, draft intact |

The evidence that it was *exact* rather than merely plausible is an encrypted export taken
before the upgrade and another after, both decrypted on the laptop from the documented format
alone: **the two payloads are identical** — 6 threads, 134 messages, 3 contacts, 5 quick
replies, 1 draft, and all 134 message ids, timestamps, directions, read flags and delivery
states matched field by field. Nothing was regenerated; the migration re-serialises the very
objects it read. The two files carry different salt and nonce, as the format requires.

Three more things the device answered that a unit test could not:

- **A second launch does not touch the archive.** All six records were md5'd, the app was
  force-stopped and reopened, and every hash was unchanged. The marker is doing its job; the
  blob does not come back.
- **One arriving text writes one thread.** Developer ▸ *Fake an incoming text*, with the six
  records fingerprinted either side: **exactly one changed**, 1 470 → 1 686 bytes, and the
  28 033-byte thread beside it was not rewritten. That is the whole session in one line — the
  same text used to rewrite all 31 693 bytes and the 45 KB preferences file with them.
- **The migration is repeatable, not a one-shot.** Developer ▸ *Put the old store back*
  emptied `no_backup/archive` and pushed the preferences back to 46 014 bytes; a force-stop
  and relaunch migrated again with no crash and the same six records. A third export decrypted
  on the laptop: **0 messages lost, 0 altered, 134 carried through unchanged**, plus exactly
  the one faked text that had arrived in between — still unread, which is what it should be.

**Not verified here:** an interrupted migration on real hardware. Killing the process between
writing the records and setting the marker is covered by a unit test and by the ordering, but
the device was never actually cut off mid-write; there is no way to schedule that from adb
that is not just a different code path. And the record store has only met 134 messages on a
phone — the 5 000-message case is JVM-only, and the real install's 8 375 have not been through
it. **That is the next thing to do before this goes near the real install**, and it wants a
verified export in hand first.

## S07 · The passcode protects the data · `L` — **code complete, on-device verification outstanding**

Ledger §II. `MasterKey` is built without `setUserAuthenticationRequired`, so the
Keystore hands the key to anything running as Echo's UID — the PIN never enters the
derivation, and its hash lives inside the store the key already opened.

- [x] PBKDF2 the passcode into a key-encryption key (the 210 000-round helper already
      exists in `LockState`), use it to unwrap a random data key, hold the data key in
      memory only while unlocked.
- [x] One-shot migration at the next successful PIN entry. **S06 turned this from a re-key
      into a re-wrap:** the records are already encrypted under a random data key that lives
      wrapped under `archive_key_v1`, so this unwraps those 32 bytes and wraps them again
      under the passcode-derived key. No message is re-encrypted, so the migration cannot
      half-finish across an archive of thousands. Follow the pattern already used to upgrade
      legacy single-round SHA-256 PIN hashes.
- [x] **Delete the Keystore-wrapped copy of the data key** once the passcode-wrapped one is
      written and read back. Leaving it is leaving the front door open behind the new lock.
- [x] Handle the change-passcode path — re-wrap the data key, never re-encrypt the data.
- [x] Decide what `SmsReceiver` does when a text arrives while locked. This is the
      real design question of the session: the data key is unavailable, so either
      queue the ciphertext under a separate write-only key, or accept that arrival
      requires an unlock. Write the choice into `CLAUDE.md`.
      → **Queued, under a write-only key.** `data/Spool.kt`; reasoning below and in `CLAUDE.md`.
- [x] Optionally wrap the whole thing in a Keystore key with
      `setUserAuthenticationRequired(true)` for hardware attestation on top.
      → Done, and it stopped being optional: biometric unlock would otherwise have opened an
      Echo with no messages in it.
- [x] **Give a corrupt stored hash one answer.** `LockState.fromHex` fails two ways and
      `verifyPin` guards against neither: invalid characters throw `NumberFormatException`
      straight out onto the passcode screen — a damaged store becomes a crash loop with no
      way back in — while an odd number of characters throws nothing and decodes the
      trailing nibble as a whole byte, so the user is simply told their passcode is wrong
      forever. Both are pinned in `LockStateTest`. _(found while writing those tests)_
      → `fromHex` returns null for both, and the failure was designed out of the protected
      path entirely: there is no stored hash left to corrupt.
- [ ] **On-device:** not done. The phone was unreachable over adb for the whole of this
      session — see § *Still to verify on the phone* below, which is the list to work through
      before any of this goes near `com.veil.messages`.
      → Begun on 19 December 2026, on the debug install: the byte-identical check passed. The
      list below says what else was seen and what is still open.

**Done when:** pulling the app's data directory off a rooted debug device yields
nothing readable without the PIN.

**Risk:** highest in the plan. A failed re-key is an unrecoverable archive. Debug
install only, with a verified export in hand.

**Touches:** new `data/ArchiveKey.kt`, `data/Spool.kt`, `data/Hkdf.kt`, `lock/BiometricKey.kt`;
`lock/LockState.kt`, `data/SecureStore.kt`, `data/RecordStore.kt`, `data/MessageStore.kt`,
`util/Notifications.kt`, `sms/SmsReceiver.kt`, `sms/NotificationReplyReceiver.kt`,
`MainActivity.kt`, `ui/LockScreen.kt`, the debug rig, and four new test classes.

### What shipped

- `data/ArchiveKey.kt` — the data key and the record-name salt, wrapped under a
  PBKDF2-derived key-encryption key. Version, KDF salt, GCM nonce, ciphertext; the salt is in
  the AAD. `protect()` writes, reads back, proves it opens, and only then deletes the
  Keystore-held copy.
- `data/Spool.kt` — the write-only mailbox, plus `PendingOp`, the four things that can happen
  to the store with the app closed.
- `data/Hkdf.kt` — HKDF-SHA256, so one PBKDF2 derivation yields independent secrets.
- `lock/BiometricKey.kt` — the same key bytes wrapped again under a Keystore RSA key with
  `setUserAuthenticationRequired(true)`, unwrapped through `BiometricPrompt.CryptoObject`.
- `lock/LockState.kt` — the passcode is now the key. `lock()` closes the archive and empties
  the store; `unlock()` opens it and drains the spool.
- `util/Notifications.kt` — reads the shade back through `getActiveNotifications()` while the
  archive is locked, so a burst of texts is still one notification.
- Settings ▸ Developer ▸ **Fake texts arriving while locked**, **What's waiting to be filed**,
  and **Take the passcode off the archive**.

### Decisions taken

- **The wrapped key is the passcode verifier; the stored hash is deleted.** GCM authenticates,
  so a passcode either unwraps the archive or does not. Keeping a hash would be keeping a
  second offline target for the same six digits — the argument `Backup` already makes for
  never exporting the PIN hash — and would allow the one state this design must not have: the
  passcode that opens the screen disagreeing with the one that opens the messages. It also
  designs out the corrupt-hash failure above rather than handling it.
- **The blob carries its own KDF salt, inside the AAD.** Self-contained, so opening the archive
  depends on the passcode and on nothing else in the store; authenticated, because otherwise
  the salt is the one part of the blob editable without the tag noticing, and an edited salt
  derives a different key in silence. `ArchiveKeyTest` flips every byte in turn — that test is
  what found the salt sitting outside the AAD in the first draft.
- **One PBKDF2 derivation, split by HKDF.** Two derivations would have doubled an unlock that
  already blocks on 210 000 rounds. Deriving the KEK straight from the master was rejected: on
  a pre-S07 install the master *is* the stored hash, so that would have put the archive key in
  the preferences in plain sight.
- **A text arriving while locked is queued, not dropped.** Echo writes nothing to the system
  SMS provider, so its copy is the only copy — "arrival requires an unlock" would mean a
  dismissed notification destroys a message. The queue is sealed to a public key whose private
  half is under the data key, so the locked process can append and cannot read back.
- **Per-entry ephemeral ECDH, not a shared symmetric key.** A symmetric spool key would have to
  sit in the clear to be usable while locked, which is the hole being closed, one directory
  along.
- **Entries are named by the clock at write time plus a sequence, not by the message's
  timestamp.** A message sent from the shade and its delivery report are written inside the
  same millisecond, and applying the report first drops it. A carrier's timestamp is also
  routinely minutes out and sometimes in the past — that is a fact about the text, not about
  when Echo heard of it.
- **`MessageStore` decides whether to write or queue, not its callers.** `SmsReceiver` and the
  notification receivers are unchanged; the four mutations that can run with the app closed
  each check whether the archive is open. An outgoing message's id is minted before storage,
  because its delivery reports are addressed to it while the phone is still locked.
- **Locking empties the in-memory store as well as dropping the key.** A phone showing the
  passcode screen with eight thousand readable messages in its heap would be doing the older,
  weaker thing under a new name.
- **The shade is the store while the archive is locked.** Rebuilding a thread's notification
  from `MessageStore` gives an empty answer when locked, and a burst would again show only the
  last text — the S04 bug, one lock later. `getActiveNotifications()` hands an app back its own
  notifications with no permission, which is the same "which system component already holds
  it?" move the rest of the plan turns on.
- **Biometrics stopped being optional.** With the passcode as the key, a fingerprint has
  nothing to offer, and unlocking with one would have opened an empty Echo. The second wrapping
  is asymmetric so the public half can re-arm silently at the end of an ordinary passcode
  unlock; `setInvalidatedByBiometricEnrollment(true)` means a fingerprint added to a phone
  someone has taken destroys the key rather than opening it. Every failure path there ends with
  the button not being offered and the passcode still working.
- **The preferences stay Keystore-only.** Contacts, pins, drafts and quick replies are not
  behind the passcode. Moving them means deciding what a locked Echo does when a receiver needs
  a contact name for a notification, which is a session of its own — parked below rather than
  half-done.

### Verified

227 unit tests pass (45 new: 12 in `ArchiveKeyTest`, 13 in `SpoolTest`, 10 in
`SpoolReplayTest`, 4 in `HkdfTest`, 3 more in `RecordStoreTest`, 2 more in `LockStateTest`,
1 rewritten), 0 failures, 0 skipped, no compiler warnings. Debug and release both build.
`AndroidManifest.xml` is byte-identical to the previous commit and both merged manifests hold
the same eight entries — **the passcode rewrite added no permission.**

Two bugs were found by the tests rather than by a phone: the KDF salt sitting outside the GCM
AAD, and a spooled delivery report able to sort ahead of the message it names. Two more were
found reading the diff back: a drain that deleted a queued entry after a *swallowed* write
failure — losing the only durable copy of a message on a full disk — and the deletions after a
successful re-wrap being queued rather than committed, so an interrupted migration could leave
the Keystore-held key and the passcode hash sitting beside the new arrangement with nothing
that would ever notice. Both are now checked at the next launch as well as at the time.

HKDF is checked against the RFC 5869 vector rather than against itself — thirty lines of HMAC
chaining is exactly the amount of code that looks obviously right and silently is not, and a
wrong key-encryption key on a live install is an archive nothing opens.

### Still to verify on the phone

**None of the below has been done.** The device dropped off the network at the start of the
session and never came back (`adb connect` timed out; the host could not ping it). Everything
here is what a unit test cannot answer, and it wants a verified export in hand first:

The items marked → were seen on 19 December 2026, on the debug install. It was still the S06
build, so this session's migration and S08's ran back to back on the same launch. Everything
unmarked is still open.

- Install over the S06 debug build, so the store being migrated is one the *old* code wrote.
  `md5sum` every `no_backup/archive/*.rec` before and after the first passcode entry: **they
  must be byte-identical.** That is the whole claim of the session — the key was re-wrapped
  and no message was touched — and it is a stronger check than comparing exports.
  → **Done.** All six records byte-identical after the first passcode entry, and still
  identical after half an hour of locking, unlocking and drafting on top.
- Confirm `archive_key_v1`, `archive_name_salt_v1`, `lock_pin_hash`, `lock_pin_salt` and
  `lock_pin_kdf` are gone from `shared_prefs/veil_secure_store.xml` afterwards, and
  `archive_key_wrapped_v1` is there.
  → Overtaken by S08: the whole file is gone, and the records under `no_backup/prefs` are named
  by hash, so no key can be looked for by name any more.
- Lock, and confirm `no_backup/archive` is unreadable: force-stop, relaunch, and check the
  inbox is empty until the passcode is entered.
  → Half: the first launch after the install — a fresh process — opened on the passcode
  screen. Not tried with a force-stop.
- Developer ▸ *Fake texts arriving while locked*: four `.spl` files appear, the shade holds all
  four as one notification per sender, and unlocking files them unread and in order with their
  own timestamps. Then check the spool directory is empty.
- **Specifically that the shade fallback works at all.** `Notifications.standingLines` filters
  the messages it reads back to the ones whose `Person` key matches the sender, so that a "you
  replied" confirmation posted under the same id is not echoed back as an unread text. That
  depends on the key surviving `extractMessagingStyleFromNotification`, which is untested. If
  it does not, a burst while locked degrades to showing the newest text only — no crash, but
  the S04 bug back for the locked case.
- A wrong passcode five times still throttles, and the cooldown still survives a force-stop.
- Change the passcode from Settings; the records' md5s must again be unchanged.
- Developer ▸ *Take the passcode off the archive*, set a passcode again, and confirm every
  message is still there — the migration is repeatable, as S06's is.
- Biometric unlock: the fingerprint button appears only after one passcode unlock has armed it,
  opens the archive, and stops being offered after a new fingerprint is enrolled.
  → The first two seen: no fingerprint button on the first passcode screen, one on every
  passcode screen after the first unlock, and a fingerprint opened the archive with the open
  thread and its draft intact. A new enrolment not tried.
- Time one passcode entry. It is one PBKDF2 derivation plus a directory walk, on the main
  thread, and it is now the slowest thing in the app.
  → The first entry, which also re-wraps the key, held the main thread for 2,025 ms on the edge
  50 fusion (`InputDispatcher` reports it). An ordinary entry not timed yet.

**Seen on 22 December 2026, on an Android 15 emulator, not the phone.** Everything on this list
that was still open, on the seeded debug build:

- After a force-stop, only the passcode screen until the passcode is entered.
- Four texts while locked: four `.spl` files, the archive's records untouched, one notification
  per sender holding all of theirs (so `standingLines` does work), and after the unlock all four
  filed unread with the spool empty.
- Five wrong passcodes start the cooldown and a force-stop does not clear it.
- Changing the passcode, and *Take the passcode off the archive* and back, left every record
  byte-identical.
- **A new fingerprint did not withdraw the button.** It stayed, did nothing when pressed, and a
  passcode unlock did not repair it: `isArmed` looked for the key's name, which outlives the key.
  The new finger could open nothing meanwhile. Fixed with `BiometricKey.stillWorks`, and seen
  working.

Still for the phone: how long an ordinary passcode entry takes on real hardware.

## S08 · Crypto library and build hardening · `M` — **code complete, on-device verification outstanding**

Ledger §II.

- [x] `androidx.security:security-crypto:1.1.0-alpha06` is an unmaintained alpha and
      the whole archive lives in it. Migrate to Tink directly, or fold encryption into
      the file store from S06.
      → **Folded into the file store.** The premise had already been half-retired: S06 moved
      the archive into `RecordStore` and S07 put it behind the passcode, so what was left in
      the library was the small key/value half — including `archive_key_wrapped_v1`, which is
      the 32 bytes the whole archive hangs off. The preferences are now one record per key
      under a Keystore-wrapped data key, and Tink is not in the picture.
- [x] Turn on `isMinifyEnabled` with a keep rule for the `kotlinx.serialization` models.
- [ ] **Remove the `androidx.security` dependency itself.** It stays for one release as the
      *reader* for stores written before this migration — the same "verify before you delete"
      rule the sessions above turn on, applied to a dependency. It comes out once the migration
      has been seen to run on the phone; nothing but `LegacyPrefs` and six `-dontwarn` lines
      references it. Blocked on the device list below.
      → The migration has now run on the debug install (19 December 2026). The real install
      has not taken it: it is still the 16 August build, from before S06, and it is the store
      the reader is kept for — see the Parking lot.
- [ ] Verify a signed release build installs over the previous one without data loss.
      → Not done; the phone was not available this session. See § *Still to verify on the phone*.

**Touches:** new `data/DeviceKey.kt`, `data/Prefs.kt`, new `test/.../PrefsMigrationTest.kt`;
`data/SecureStore.kt`, `data/RecordStore.kt`, `app/build.gradle.kts`, `app/proguard-rules.pro`,
`ui/SettingsScreen.kt`, the debug rig, `README.md`.

### What shipped

- `data/DeviceKey.kt` — 32 random bytes wrapped by an AES-256-GCM key in the Android Keystore,
  which is what `MasterKey` was doing and is where the preferences' encryption now starts.
- `data/Prefs.kt` — the `Prefs` interface with its two implementations (`RecordPrefs`,
  `LegacyPrefs`) and `PrefsMigration`, the one-shot copy.
- `data/SecureStore.kt` — `openPrefs` decides which store an install is on, migrates it if it
  is on the old one, and refuses to start on neither.
- `app/proguard-rules.pro` — R8 on, with the three things worth keeping and why.
- Settings ▸ Developer ▸ **Put the old preferences back**.

### Decisions taken

- **Folded in rather than migrated to Tink**, which was the other option written down. Using
  Tink directly would have kept a megabyte of library, plus protobuf, to encrypt about 15 small
  values — after S06 had already written and tested the exact thing needed. One encrypted-storage
  format in the app instead of two, and the one that stays is the one with the tests.
- **The preferences are a second `RecordStore`, not a second format.** Same directory-of-records
  shape, same envelope, different key. The differences that looked like they might force a
  separate class did not: the file-name salt is empty here on purpose (a conversation id is a
  phone number; these are constants out of Echo's own source, and hiding them buys nothing that
  the APK does not already give away), and every write is durable, which the archive's already
  was.
- **A wrapped data key, not the Keystore key used directly.** Partly because a Keystore AES key
  built the safe way refuses a caller-supplied IV, so using it per record would mean a second
  record format; mostly because every `Cipher.init` on a Keystore key is a round trip to the
  keystore daemon, and this way there is one at startup instead of one per read.
- **`DeviceKey.load` returns null rather than minting a fresh key** whenever records might exist
  under an older one. This is the sharpest edge in the session and it is not about the
  preferences: `archive_key_wrapped_v1` lives in them, and an *empty* preferences store reads to
  `ArchiveKey` as a phone that has never had a passcode — so the next thing Echo would do is mint
  a new archive key over eight thousand readable messages. Null means stop, and `SecureStore`
  throws rather than starting. A launch that fails is recoverable; that is not, and it is also
  exactly what happened before this session when `EncryptedSharedPreferences.create` threw.
- **Every entry is written every time, and a resumed attempt overwrites rather than skips.** The
  first draft skipped keys already present, to make a resumed migration cheap — and the test
  written for it failed, because the proof step then has nothing to compare against. What is
  proved before the old store is deleted has to be "the new one holds exactly what the old one
  did", not "there is something under every key". The store is a handful of small files; cheap
  was never worth buying.
- **The marker lives in the new store, not "the old file is gone".** Deleting an entry is normal
  here — `ArchiveKey` drops the Keystore-held key once the passcode holds it, the locker clears
  the throttle on a correct passcode — and an old file consulted a second time would put those
  back. A legacy key colliding with the marker's name refuses the migration outright rather than
  silently overwriting the value; no Echo build has ever written one.
- **`getAll()` failing is a safe failure and is left as one.** One damaged entry takes the whole
  read with it, and there is no way to go per-entry without reimplementing the library. An
  explicit list of every key name would rescue that case and would be a second copy of sixteen
  constants to keep in step — for a failure whose cost is that the migration does not happen and
  Echo runs on exactly what it ran on yesterday.
- **R8 came second on purpose.** Tink is the only thing in the build R8 has an opinion about
  (six compile-only annotations it cannot resolve), so the shrinker is easier to reason about
  once the library is one file away from leaving. Those six `-dontwarn` lines are the last thing
  it costs, and they are annotated as going with it.
- **The enum constants are kept explicitly.** `Channel` and `MsgStatus` are plain `@Serializable`
  enums, so their descriptor is built from `Enum.name` at runtime rather than from string
  literals — and `Enum.name` is the field name. R8 as it stands renames the field and rewrites
  the `<clinit>` string to match, so it happens to be right; every message on the phone carries a
  `"status":"DELIVERED"` written by an earlier build, and a release that started writing
  `"status":"i"` would make each of those conversations unreadable. Keeping the constants turns
  luck into a contract. **Everything else in the stored format was already safe**: field names
  and the `@SerialName` discriminators on `PendingOp` are compile-time literals, and every
  serializer in this app is named at the call site rather than looked up reflectively.
- **`isShrinkResources` left off.** Not asked for, and resource shrinking is the half of R8 whose
  failures are invisible until a screen is opened — which is a phone away.

### Verified

243 unit tests pass (16 new in `PrefsMigrationTest`), 0 failures, 0 skipped, no compiler
warnings. Debug and release both build. `AndroidManifest.xml` is unchanged from the previous
commit, and the merged permission set in the minified release APK is identical to the
unminified one — nine entries, the same nine as S07's.

What R8 bought, measured by building the same commit both ways:

| | unminified | minified |
| --- | --- | --- |
| `app-release.apk` | 12 810 887 bytes | **2 521 398** |
| dex | 44 226 828 bytes | **3 005 088** |

And what it kept: `MainActivity`, `VeilApp` and all six receivers keep their names, because the
manifest names them; everything else in `com.veil.*` is renamed. The stored format was checked
in the shipped dex rather than assumed — `conversationId`, `subscriptionId`, the four
`@SerialName` discriminators, `echo-backup:v1` and the enum names are all still there, and
`mapping.txt` shows `DELIVERED -> DELIVERED` after the keep rule that was added for it.

Two bugs were found by the tests rather than by a phone: the skip-what-is-present optimisation
that made the verification step vacuous, and — reading the diff back — `openLegacy` throwing
straight out of `SecureStore.init` on a Tink failure, which would have been an app that will not
start rather than an app that falls back.

### Still to verify on the phone

**None of the below has been done.** This session had no device, and every item is something a
unit test cannot answer. It wants a verified export in hand first, and it belongs on the debug
install before anything else:

The items marked → were seen on 19 December 2026, on the debug install; the unmarked ones are
still open.

- Install over the S07 debug build so the store being migrated is one the *old* code wrote.
  Afterwards `shared_prefs/veil_secure_store.xml` must be **gone**, `no_backup/prefs/` must hold
  `key.bin` plus one `.rec` per preference, and the passcode must still be the passcode — that
  last one is the whole session, because the passcode is verified by unwrapping
  `archive_key_wrapped_v1` and that blob has just moved house.
  → Seen on 19 December 2026, over the S06-era debug build rather than S07's, so both
  migrations ran on the same launch: the file gone, `key.bin` plus eleven records in its
  place, and the passcode still the passcode.
- `md5sum` every `no_backup/archive/*.rec` before and after. **They must be byte-identical**:
  nothing in this session re-encrypts a message.
  → **Done** — see S07's list.
- Contacts, pins, drafts and quick replies all still there, and a draft written afterwards
  survives a force-stop — that is the durable-write path, which used to be `apply()`.
  → Partly: the seeded draft and the quick replies came through, and so did the auto-lock
  setting and the flag that stops the default-SMS dialog coming back. Contacts and pins not
  looked at; no force-stop yet.
- Developer ▸ *Put the old preferences back*, then force-stop and reopen: the migration runs
  again and everything survives, as S06's does.
- The failure path, which is the one worth engineering a phone for: with the migration
  incomplete, Echo must be running on the *old* store and be indistinguishable from S07.
- **The minified release build is the riskiest untested thing here**, because unit tests run
  against unminified classes and R8 is a whole-program rewrite. Install a signed release over
  the previous release and check, in order: it launches; the passcode opens it; every
  conversation is there and its delivery states still read *Delivered* rather than blank (the
  enum keep rule); a text sends and arrives; a backup exported from the release build decodes
  on the laptop *and* in a debug build; a backup from a debug build restores into the release
  one. That pair is what proves R8 did not change the stored format.
- Time a cold launch. The preferences went from one file read to a directory of them, and the
  first launch after upgrading does the migration on top.
  → The first launch after upgrading, migration included: 1.3 s to the first frame
  (`Displayed +1s317ms`). An ordinary cold launch not timed yet.

**Seen on 22 December 2026, on an Android 15 emulator, not the phone:**

- Contacts, a pin and drafts survive *Put the old preferences back* and the migration after it.
  A draft survives a force-stop once typing has paused for the 400 ms it is saved on.
- The failure path: with a file sitting where the new store's directory goes, Echo opened on the
  old store with everything there. With the file gone, the next launch finished the migration,
  including a draft written in between.
- The minified release build installed over `1.12-echo` and opened with the old passcode. A text
  went out and read *Sent*, then *Delivered*; texts arrived through the emulated radio.
- Its backup opens on the laptop and restores into debug, and debug's restores into it: 8 461
  messages in 148 threads, identical down to states and read flags.
- Cold launches of the debug build took 2.0 to 3.1 s there, which says little about the phone.

Still for the phone: the same update on the real install, and an ordinary cold launch timed.

> **Ship `v1.14-echo` here.**

---

# Phase 4 — Control over the inbox

## S09 · Blocking and spam · `M` — **code complete, on-device verification outstanding**

Ledger §III.

- [x] Local blocklist keyed on `PhoneNumbers.key` — the same identity `Pins` uses.
      → `data/Blocklist.kt`, shaped like `Pins` and stored beside it as `blocked_v1`. It rides
      in backups as `blocked` (a defaulted field, so every older backup still reads), and a
      restore unions it the way it does pins.
- [x] Blocked messages go to a **Spam folder**, not to `/dev/null`. Nothing is lost
      silently; that is the whole thesis of §I.
      → A blocked number's texts are received and stored as before; only the notification is
      skipped. Spam is worked out, not stored: `Folders.of` splits the threads by the
      blocklists each time the inbox draws, so blocking moves no message and unblocking puts a
      thread back exactly as it was. It opens from a row at the foot of the inbox.
- [x] Read the system list through `BlockedNumberContract` — available to the default
      SMS app with no extra permission, so the phone keeps one blocklist.
      → `util/SystemBlocklist.kt`, read off the main thread whenever Echo comes forward and held
      in memory only. Threads from those numbers sit in Spam with a note that the block lives in
      the phone's settings. **Read, never written** — see below.
- [x] Block from the inbox long-press sheet and from a thread.
      → Unblock from the thread's menu, from the note under its header, and from the long-press
      sheet in Spam.

**Touches:** new `data/Blocklist.kt`, `data/Folders.kt`, `util/SystemBlocklist.kt`,
`ui/SpamScreen.kt`, `test/.../BlocklistTest.kt`; `VeilApp.kt`, `MainActivity.kt`,
`sms/SmsReceiver.kt`, `sms/MmsReceiver.kt`, `data/Backup.kt`, `data/Restore.kt`,
`ui/ConversationListScreen.kt`, `ui/ChatScreen.kt`, `ui/RestoreDialogs.kt`, `strings.xml`, the
debug build's fake incoming texts.

### Decisions taken

- **Echo never writes the phone's list.** The platform drops a text from a number on it before
  any app is handed one — the radio side checks `BlockedNumberContract` ahead of delivery. An
  Echo block written there would turn "goes to Spam" into "never seen", the one outcome §I
  rules out, and would block calls as a side effect. So "the phone keeps one blocklist" means
  Echo honours the phone's, and Echo's own blocks stay Echo's.
- **Spam is a view, not a place.** No message or thread carries a spam flag, so blocking changes
  nothing on disk but one key, there is no migration, and nothing can drift out of step with
  the list it should follow. A local note is never spam: it has no sender.
- **The receiver checks only Echo's list.** Texts from the phone's list never arrive.
- **Picture messages from an Echo-blocked number are still announced.** Nothing of an MMS is
  stored until S14, so a skipped notice would be a message that never happened. Parked for S14.
- **Built on `feat/glass-groundwork`**, not `main`: the two change the same lines of the inbox
  and the thread, and both wait on the same phone. Merge that one first.

### Still to verify on the phone

On the debug install, seeded:

- Block a seeded thread from the inbox sheet: it leaves the inbox, the Spam row appears at the
  foot with its count, and the thread opens from Spam with the note under its header.
- Settings ▸ Developer ▸ *Fake incoming text* from that sender: it is filed into Spam, counted
  unread on the Spam row, and posts no notification. Then the same from a sender not blocked.
- Unblock from the note, from the thread's menu and from Spam's sheet: the thread returns with
  its messages and read state untouched. Delete a thread from Spam.
- Export with a block in place, and check the restore confirmation lists *Blocked numbers*.

Only the real install can show these. The debug build can never hold the SMS role, so it can
neither read the phone's list nor be handed a real text:

- A real text from an Echo-blocked number lands in Spam, silently.
- A number blocked in the Phone app moves its old thread to Spam, labelled as blocked in the
  phone's settings, with no Unblock offered.

**Seen on 22 December 2026, on an Android 15 emulator, not the phone.** Both lists above, the
second on a release build holding the SMS role there. All as written, but for one bug: a blocked
number's texts were silent on arrival and then counted in the group summary at the next unlock,
"3 new messages" over an inbox that was all caught up. `Notifications.unreadInInbox` counts what
the inbox shows, and the same steps are quiet now.

## S10 · Delete stops being a cliff · `M`

Ledger §I and §II.

- [x] **Undo snackbar**, ~10s, on every delete.
      → One snackbar shared by the inbox, a thread and Spam, since deleting a thread from inside
      leaves the screen that would have offered it. It goes when Echo locks.
- [x] **Recently deleted** bucket, self-emptying after 30 days.
      → `data/Trash.kt`, a second `RecordStore` in `no_backup/trash` under the archive's key, one
      record per deletion. Copied there before the archive lets go, and back into the archive
      before the copy goes, so being killed between the two costs a duplicate that an undo folds
      together. It opens from a row at the foot of the inbox. Kept out of backups on purpose. It
      empties on the first unlock after the thirty days: a locked Echo cannot read the dates.
      → Seen on an Android 15 emulator on 22 December 2026: undo from inside a thread with its
      draft, undo of three messages picked out of one, putting back after a restart, kept on day 29 and gone on day 30, and *Empty*. Not
      seen on the phone.
- [x] **Retention policy** — auto-delete after 30 days / a year / never, global and
      per-thread, pinned threads exempt. The most effective privacy control is not
      holding the data.
      → `data/Retention.kt`, off by default. It deletes through `Trash`, so "30 days" is thirty
      in the thread and up to thirty more in Recently deleted. Unread texts are exempt because
      their date is the sender's network's, and so is a thread with a draft or one on screen.
      Putting something back sets that thread to *Never*, or the next unlock would take it
      again. Not in backups: a restore must not start deleting on a phone nobody asked.
      → It runs when Echo is unlocked or comes to the front, so an Echo that is never opened
      deletes nothing. No permission and no background job, on purpose.
      → Seen on an emulator on 24 December 2026, debug and minified: 8 303 messages, 7 360 moved
      in about a second and a half and 943 left, compared by id, none missing and none taken that
      was exempt. Not seen on the phone.
- [x] **Archive** (out of the inbox, still searchable) and **mute** (silent,
      still present). Deleting is currently the only way to quiet a thread — on an
      archive with no undo.
      → `data/KeySet.kt`. Two sets of keys in the preferences, not the archive, so they hold
      while Echo is locked. A new text brings an archived thread back unless its sender is muted;
      writing to someone always does. Both travel in backups, and a restore puts a thread away again
      unless something since would have taken it out. A muted sender's picture message is still
      announced, silently, because nothing keeps it until S14.
      → Seen on an emulator with the minified build on 24 December 2026, locked and unlocked, and
      the backup half on 26 December. Not seen on the phone.
      → Found on the way: a text to a locked Echo could lose its notification. With only the
      summary standing, the shade was counted before it held the new one, the count of nothing
      cancelled the summary, and that took the notification with it. Since S07. See
      `Notifications.countStanding`.

## S11 · Inside a thread · `M`

Ledger §III.

- [x] Date separators when the day changes between bubbles. `Format.stamp` has the
      shape of the logic already.
- [x] Search within a thread, with jump-to-match.
- [x] Forward a message (single and multi-select) into a pre-filled composer.
- [x] Message details: exact timestamp, segment count, SIM, delivery time.
      → The SIM is Android's subscription number, not its slot or carrier, which would take
      `READ_PHONE_STATE`. Delivery time is a new field on `Message`, 0 on everything older.
- [x] Jump to first unread on open; scroll-to-bottom button.
- [x] Unread filter chip under the inbox search field.
      → All of it seen on an emulator on 25 December 2026. Not seen on the phone. A new text no
      longer pulls the thread down while someone is reading further up.

> **Ship `v1.15-echo` here.**

---

# Phase 5 — Under duress

## S12 · Panic controls · `M`

Ledger §II. The locker resists guessing well and has no answer to coercion.

- [ ] Duress passcode that opens a plausible, empty Echo.
- [ ] Opt-in wipe after N failed attempts.
- [x] Quick-settings tile for "lock now".
      → `lock/LockTile.kt`. It only locks; it never opens Echo.

## S13 · Per-conversation lock · `M`

- [ ] Mark a thread private: hidden from the inbox and from search, revealed by its
      own unlock. Biometric prompt, PBKDF2 and normalised-number keying all exist.

> **Ship `v1.16-echo` here.**

---

# Phase 6 — Picture and group messages

Needs S06 (binary in the store). Ledger §IV.

## S14 · Receive MMS · `L`

- [ ] `SmsManager.downloadMultimediaMessage()` hands a content URI to the platform's
      MmsService, which performs the HTTP in its own process — **the app declares no
      `INTERNET` permission and gets none.**
- [ ] Parse the PDU, store parts as binary in the S06 store, render images and text
      in the thread.
- [ ] Save an attachment out through `MediaStore` — no permission from API 29.
- [ ] Be honest in the UI: SMS rides the signalling channel, MMS content transits the
      carrier's MMSC as a file. That is a different statement than "nothing leaves
      your phone" — make MMS an explicit opt-in in Settings, off by default.
- [x] **Check `intent.action` in `MmsReceiver.onReceive`.** It is exported and takes whatever
      it is handed. What makes that safe today is the `BROADCAST_WAP_PUSH` permission guard on
      the receiver, not the code — so the check is free hardening rather than a fix, and it
      belongs in the session that rewrites this receiver anyway. Found by lint in S08.

## S15 · Send MMS · `L`

- [ ] Attachments from the Photo Picker (`PickVisualMedia`) — no media permission on
      any API level.
- [ ] Build the PDU, expose it through a `FileProvider`, send with
      `SmsManager.sendMultimediaMessage()`.
- [ ] Size limits and downscaling before send.

## S16 · Group threads · `M`

- [ ] Multi-recipient compose currently gives each person a private thread — a
      defensible choice the copy already explains, but a group reply arrives as an
      orphan text from a stranger's number. Real group messaging is MMS underneath,
      so it lands here or not at all.

> **Ship `v1.17-echo` here.**

---

# Phase 7 — Platform fit

## S17 · One contact model · `M`

Ledger §IV. Echo's `Contact` is a name and one number; Vault's `PrivateContact` in
the same repo has labelled phone lists, emails, a note and a favourite flag.

- [ ] Lift Vault's model into a shared module.
- [ ] Echo gains multiple numbers per person — the thing that most often breaks name
      resolution today, since `ContactStore.nameFor` can only match one.
- [ ] Migration for both apps' stores.
- [ ] Consider an Echo ↔ Vault bridge: a content provider with
      `android:protectionLevel="signature"` so only the co-signed sibling can read.

## S18 · Platform integration · `M`

- [ ] **Conversation shortcuts** — `ShortcutManagerCompat` plus `setShortcutId` and
      `setLocusId`, unlocking Android's Conversations section, priority conversations
      and bubbles. Make it opt-in per thread: a shortcut puts a name and avatar on the
      launcher, which is a small privacy trade the user should make deliberately.
- [x] **Scheduled send.** `AlarmManager.set()` (inexact) needs no permission; "within
      a few minutes of 8am" is the right precision. Adds `RECEIVE_BOOT_COMPLETED` so a
      queued message survives a restart — install-time, no runtime prompt. **This is
      the only new permission the whole plan adds.** Exact alarms are not worth it.
      → `data/Scheduled.kt`, `sms/Scheduler.kt`, `ui/Schedule.kt`. Two inexact alarms rather than
      `set()`: `setWindow` is good to ten minutes but waits out deep sleep, and
      `setAndAllowWhileIdle` does not wait but may be an hour late. A text is marked on disk before
      the radio gets it, so a crash asks its owner instead of sending twice; one more than six
      hours late asks too. Waiting texts sit in the preferences, outside the passcode, because a
      locked Echo has to read them.
      → Seen on an emulator on 25 December 2026, and sent by the minified build too: sent while locked, kept through a
      restart and an update, held when late, announced on failure, cancelled and put back with its
      conversation. Not seen on the phone. The crash half is covered by unit tests only.
      → Left out: scheduling from the new-message screen, which has no thread to show it in, and
      scheduling to several people. Neither does the Recently deleted folder bring one back; only
      the Undo does.
- [x] **Hand `READ_SMS` back.** Echo needs it once, for the history import.
      `revokeSelfPermissionOnKill()` (API 33+) returns it permanently. Verify on device
      that delivery is unaffected — `SMS_DELIVER` is gated on the role and
      `RECEIVE_SMS`, not on provider access — and keep a re-request path for a manual
      re-import. No messaging app does this.
      → `SmsImporter.handBack`. Only after an import that worked: `importExisting` answers null
      when it could not read or could not keep the texts, and the "imported" flag is now set after
      the import rather than before, so a failed one is tried again. READ_SMS shares a permission
      group with receiving and sending, and Android 15 takes back only the one asked for, with Echo
      as the default SMS app and without (emulator, 25 December 2026). **Not when the role itself
      granted it** (`GRANTED_BY_ROLE`): Android marks it one-time and then keeps it. On the
      developer's phone it was granted by hand. The minified build with READ_SMS gone still
      receives, announces, files and replies, and a manual import gets it back. The hand-back
      itself has not been seen on the phone.

---

# Phase 8 — Polish

## S19 · Accessibility · `M`

Ledger §V.

- [x] Copying a code is bound to double-tap, which **is** TalkBack's activate gesture,
      so it never reaches the app — and the underlined tokens carry no semantics to
      announce. Expose each token as a custom accessibility action ("Copy code 483920").
- [x] Content descriptions on the avatar and unread badge.
      → The badge says how many. The avatar is silent on purpose: the name is always beside it.
- [x] 48dp minimum on the keypad and icon buttons.
- [x] Check the fixed 11sp timestamps at 200% font scale.
      → They are in sp and grow with the rest; nothing clips in the inbox or a chat.
- [ ] Go through it with TalkBack itself, on the phone. The labels and actions are in the tree;
      nobody has listened to them yet.

## S20 · Localization · `M`

- [ ] `strings.xml` holds exactly one entry. Sweep whatever the per-session extraction
      convention has not already caught, then add a second locale to prove it works.
      `supportsRtl` is already true and the layouts use `AutoMirrored` icons, so only
      the strings are stuck.
- [x] **`Format.kt` caches the locale in three static fields.** `Locale.getDefault()` is read
      once when the class loads, so changing the phone's language leaves every timestamp in
      Echo formatted in the old one until the process restarts — which is exactly the bug a
      second locale is being added to catch. Found by lint in S08.

## S21 · Appearance and small things · `M`

- [x] Light/dark/auto override; message text size.
- [ ] Per-thread accent (the avatar gradient palette is already deterministic).
- [x] Starred messages and a "Starred" view. SMS carries no channel for reactions, so
      say plainly that a star is private — a tapback pretending to be delivered is not
      honest.
- [x] Export one conversation as text through the same SAF picker. No PDF: a text file opens
      everywhere and can be searched.
- [x] Swipe a row to archive or mark read · "Add to contacts" from an unknown-number
      thread · empty state in Settings when contacts is empty · local stats view.
      → Hand-made drag rather than `SwipeToDismissBox`, whose `confirmValueChange` runs more than
      once a swipe: on the phone four swipes in six marked a row read and unread again.
      → Checked on the phone (Android 16, debug build, invented data) on 25 December 2026: swipes,
      stars, search, themes, the lock tile, arrivals while locked, and scheduling then cancelling.
      Nothing was sent, so a scheduled text going out has still only been seen on an emulator.

> **Ship `v1.18-echo` here.**

---

## The ledger

Check this before adding any permission.

| Permission | Status | Verdict |
| --- | --- | --- |
| `RECEIVE_SMS` | Held | Load-bearing. Keep. |
| `SEND_SMS` | Held | Load-bearing. Keep. |
| `RECEIVE_MMS` | Held | Required for the default-SMS role. S14 finally justifies it. |
| `READ_SMS` | Held | Needed once, for the import, then handed back (Android 13+). Asked for again by a manual import. |
| `READ_CONTACTS` | Held, optional | Convenience only now `ContactStore` exists. Dropping it entirely is a live option. |
| `POST_NOTIFICATIONS` | Held | Justified. Keep. |
| `USE_BIOMETRIC` | Held | Justified, and load-bearing since S07 — it now unwraps the archive key, not just the screen. Keep. |
| `RECEIVE_BOOT_COMPLETED` | Held, since S18 | The only addition in this plan. Install-time, no prompt. Scheduled texts survive a restart with it. |
| `INTERNET` | Never | The whole product. MMS does not need it — the platform's MmsService does the network. |
| `READ_PHONE_STATE` | Refuse | Only buys a SIM picker. The receive-side subscription id is free (S03). |
| `CAMERA` · `READ_MEDIA_IMAGES` | Refuse | The Photo Picker returns a URI with no permission at all. |
| `WRITE_EXTERNAL_STORAGE` | Refuse | Storage Access Framework, always. This is how export stays free. |
| `CALL_PHONE` | Refuse | `ACTION_DIAL` instead — Vault already does this correctly. |
| `WRITE_CONTACTS` | Refuse | Nothing here needs to write to the shared provider. |

Thirty-three of the forty proposals cost nothing. That is what the constraint bought:
refusing `INTERNET` early forced the architecture into a place where the platform does
the privileged work and Echo just asks. The rule going forward is not "add no
permissions" — it is *find the system component that already holds it.*

---

## Parking lot

- **Eight small fixes were built out of turn**, asked for on 26 December 2026 after a review of the
  app in use. No permission added. A notification opens its conversation and a covered screen keeps
  its place (`MainActivity`); quick replies fill the box, sentences get their capital, and a sender
  with no number gets no box (`ui/ChatScreen.kt`, `PhoneNumbers.isNumber`); Settings asks the SMS
  role whether Echo is the default (`DefaultSms`); an import allows for the phone's own times
  (`MessageStore.newToEcho`); a message's lines are spaced for the size it is written at. Two older
  faults stood in the way of the first and went with it. With auto-lock set to wait, a chat left
  open marked texts as read that nobody had seen. And an `sms:` link that had started Echo came back
  whenever Android restarted it, on top of the chat a notification had opened. Proved on an
  Android 15 emulator and then on the phone (Android 16), with invented data, in the debug build.
  The debug install cannot show the default-SMS row, so that one was settled by running the phone's
  own check on the real Echo: it fails there for RECEIVE_WAP_PUSH, so 1.20 has the fault.

  Two more came out of trying it on the phone, and were fixed and tried there the same day. Once a
  `sms:` link had started Echo, every tap on its icon stacked another Echo on top, and the same link
  tapped again showed the inbox. `MainActivity` is `singleTop` now; the tap on "3 new messages" clears
  the task to get its inbox, and a link tapped twice goes back to the message it opened
  (`NewMessageDraft.answers`). And the keyboard covered *Add a quick reply* in Settings, which makes
  room for it now and keeps a half-typed one while another screen is on top.

  All of it was then seen in the minified release build, on an Android 15 emulator. Installed over the
  very 1.20 the phone runs, it opened with the old passcode, rewrote none of the 45 stored files and
  showed the same chats, contacts, star, draft and settings. An import there added nothing Echo
  already had.

  It also showed two older faults, both in 1.20, and those were fixed the same day. What a restore
  lost after a reinstall is told below, under the automatic backup. The other was a reply from a
  notification that could not be sent, which went on saying *You: …* as if it had gone. It is taken
  down now and `Notifications.notifyNotSent` says so instead, in a title that starts with *Not
  sent*, since the end of the old one was cut off after a phone number. Still open:
  - A reply typed in the shade within seconds of the text popping up keeps its *You: …* there, with
    the notice under it, until the shade is closed. Android holds on to what has just popped up
    (`HeadsUpCoordinator`), whatever the app takes down.
  - An import brings back a chat deleted in Echo, if the phone still has it. *Put back* afterwards
    doubles nothing.
  - One way to a second Echo is left. If a link started it and it was left with a file picker open, a
    tap on the icon opens another on top of the picker, and Back goes through both. Nothing is lost.
    `singleTask` would end it by closing the picker, for everyone who leaves one open.
  - Messages an earlier import doubled stay doubled. Two that say the same thing can be two texts,
    so nothing removes them.
  - A text resent long after it failed keeps its first time here, so an import can still double it.
  - Found on the way, and left alone. The first text of a day lands out of sight when the inbox is
    open at its top: the new *Today* goes in above the row the list is holding on to. Back on
    *Change passcode* leaves Echo instead of returning to Settings. Scheduled bubbles and Starred
    stay at 16 sp whatever the message size. New Message opens without the keyboard. The notice for
    a picture message opens nothing when tapped, until S14 replaces it.

- **Automatic backup was built out of turn**, asked for on 25 December 2026. `data/AutoBackup.kt`,
  `data/SealedBackup.kt`, `util/BackupFolder.kt`, `util/BackupJob.kt`; no permission added, and
  `RECEIVE_BOOT_COMPLETED`, already in the ledger, is what lets the job outlive a restart. Proved on
  an emulator by uninstalling: 8 452 messages came back identical.

  Where the phone holds texts of its own, the restore lost things until 26 December 2026. Echo
  imported them while it was still asking *Used Echo before?*, so the backup found its threads
  already here. None was archived again, stars were lost, and what both apps had kept came in
  twice. The first import waits for the answer now. A restore from Settings after *Start fresh*
  ends the same way: a text is known by either app's time (`MessageStore.datedAsHere`), gets
  its star back, and a thread goes away again unless something since would have taken it out
  (`Restore.archivesToAdd`). Seen in the minified build on an Android 15 emulator, both ways round,
  beside a 1.20 that lost all three. Still open:
  - Restored after *Start fresh*, a text that took more than five minutes to arrive can still come in
    twice, and as the last in an archived chat it keeps that chat in the inbox. The backup has it
    under the network's time and the import under the phone's. Restored from the question, it is
    known by both.
  - After a reinstall the old file is no longer Echo's to delete, so it stays beside the new one.
  - Look, auto-lock, retention and scheduled texts are not carried. A scheduled text restored
    beside the phone that still holds it would be sent twice, so that one needs a decision.
  - A failure is only said in Settings. Several in a row deserve a notification.
  - S14's picture parts must be added to `SealedBackup.Files` when they get a store of their own.

Anything found mid-session that is out of that session's scope. Move it into a
session above, or delete it.

- **The shipped APK carries two permissions the README's table doesn't list.**
  `android.permission.USE_FINGERPRINT` is declared by `androidx.biometric:1.1.0`'s own
  manifest and merges in automatically; `com.veil.messages.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION`
  is injected by `androidx.core`. Neither was added by any session here and both are harmless — `USE_FINGERPRINT` is the deprecated
  pre-API-28 sibling of `USE_BIOMETRIC`, install-time and auto-granted. But the README
  presents its table as the complete set, and someone auditing the APK will find two
  entries that aren't in it. Either document both, or drop `USE_FINGERPRINT` with a
  `tools:node="remove"` since minSdk 26 devices fall back through `USE_BIOMETRIC`
  anyway — worth confirming on an API 26–27 device before removing. _(found in S01)_
  → **Documented in the README for now**; removing `USE_FINGERPRINT` still needs an
  API 26–27 device to confirm biometrics keep working, so it stays parked.
  → **The `DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` half of this was diagnosed wrongly.**
  S03 removed the app's last `ContextCompat.registerReceiver` call and the permission is
  still in both merged manifests, so it does not come from our use of the API — it is
  declared unconditionally in `androidx.core`'s own manifest. Nothing in this codebase can
  drop it short of `tools:node="remove"`. _(corrected in S03)_

- ~~**Every receiver opens the store with `SecureStore.init` + `MessageStore.load()`, and
  none of them needs to.**~~ — **fixed in S06.** `Application.onCreate` runs before any
  component in the process and already loads every store, so each of those calls was a re-read
  from disk that overwrote the in-memory state the UI and the other receivers shared —
  harmless while a load was one blob read on the main thread, and not something to keep now
  that it is a directory walk. `load()` now takes the writers' lock *and* returns immediately
  after the first call. The receivers' calls stay: they cost nothing and they are still what
  makes a cold-process broadcast correct. _(found in S03, closed in S06)_

- ~~**The debug rig captures real incoming texts.**~~ — **fixed in S04.** `SMS_RECEIVED`
  goes to every app holding `RECEIVE_SMS`, not only the default one, so a text arriving while
  the rig is installed was filed by both Echos. By the time S04 opened the rig it had a week
  of real bank alerts and a real person's messages in it, and had posted a duplicate
  notification for every one. `DebugTools.RECEIVES_LIVE_SMS` is now false in debug and
  `SmsReceiver` returns before it touches the store — but only when Echo is *not* the default
  app, since then the broadcast is the only place the message exists. The cost this note
  worried about, a rig that cannot test the receive path, is covered by Developer ▸ *Fake an
  incoming text*. _(found in S03, closed in S04)_

- ~~**`androidx.navigation:navigation-compose:2.8.5` is declared and never used**~~ —
  **dropped.** `MainActivity` hand-rolls its back stack and nothing imported the library,
  so the choice was between adopting it and removing it; removing it is the smaller,
  reversible one. _(found in S00, closed in `chore/pin-lock-behaviour`)_

- **The record store has met 134 messages on a phone, not 8 375.** The 5 000-message case is
  proved in a JVM test and the migration is byte-exact on the rig, but the real install's
  archive is sixty times the rig's and is the one that cannot be re-run. Before promoting any
  of this to `com.veil.messages`: take an export from it, keep it off the phone, and only then
  install. Worth timing the first launch too — the migration reads one blob and writes a few
  hundred records with an `fsync` each, which is the one operation in the app whose cost grows
  with the whole history. _(found in S06)_

- **The preferences are still Keystore-only.** S07 put the archive behind the passcode and
  deliberately stopped there: contacts, pins, drafts and quick replies are still protected by
  the Keystore master key alone, so root on the running phone reads them without a PIN. The
  archive is the larger loss and it is closed. Finishing the job means answering what a locked
  Echo does when `SmsReceiver` needs a contact name for a notification — the name is the one
  piece of the store a locked app genuinely has to read. Either the notification says a number
  until unlock, or a small name cache lives outside the passcode, which is most of what was
  just protected. **Worth a session; do not bolt it onto one.** _(found in S07)_

- **A six-digit passcode against PBKDF2 is not much against a GPU.** 210 000 rounds × 10⁶
  candidates is real work, but it is parallel work on hardware an attacker brings, and the
  wrapped key is readable by root on a running phone. Two answers, both out of S07's scope: a
  memory-hard KDF, which is a dependency and therefore **S08**; or letting the passcode be
  longer than six digits, which is a locker-UI change nobody has asked for yet. Say the limit
  out loud rather than implying the PIN is stronger than it is — `RELEASE_NOTES.md` does.
  _(found in S07)_
  → **S08 did not take it, deliberately.** Three reasons, in order of weight. It is a third
  irreversible data migration in one release, alongside the preferences move and R8, and two of
  those already have no device behind them. It wants the passcode screen off the main thread
  first — `verifyPin` is already the slowest interaction in the app and Argon2 or scrypt at any
  honest setting is several times a PBKDF2 derivation — which is the parked item directly below.
  And the only no-dependency route is hand-rolling scrypt, which the HKDF note in S07 is an
  argument against even with RFC vectors to check it. It should be its own session, after the
  busy state, and it should be the only migration in its release. _(deferred in S08)_

- **A Keystore alias with nothing behind it.** The S08 migration deletes
  `shared_prefs/veil_secure_store.xml` and leaves `_androidx_security_master_key_` in the
  Keystore, where it unwrapped the keysets that lived inside that file. It now opens nothing at
  all, so this is tidiness rather than exposure — but a device that has been through the
  migration keeps an entry no code in the app can name any more. Worth deleting in the session
  that removes the dependency, when there is a phone to confirm nothing else was using it.
  _(found in S08)_

- ~~**`verifyPin` still blocks the main thread, and now does more.**~~ — **fixed on
  `fix/unlock-off-main-thread`.** It was 210 000 PBKDF2 rounds
  called straight from a Compose callback; it is now that plus unwrapping the key, a directory
  walk over every conversation record, and a spool drain. All of it correct, none of it on a
  background thread, and it is the slowest interaction in the app. Wants a busy state on the
  passcode screen rather than a faster derivation. _(found in S07)_
  → **Seen to matter on 22 December 2026.** With 8 461 messages in it, the debug build drew
  "Echo isn't responding" on the first unlock after a boot, on an emulator held to two cores; the
  trace was in `MessageStore.readAll`. Settled, the same unlock took 3 s. The real archive is
  that size, on a faster phone and a minified build, so it may never show there, but this should
  come before anything else is added to an unlock.
  → The check and the reading run on a background thread, behind "Opening…". That put a gap
  between the key opening and the messages being there, with texts arriving in it on the main
  thread, so the store answers `MessageStore.isOpen` for itself and spools until it is ready.
  `LockState.lock` does not wait, and wins whichever finishes last. Seen on an emulator with
  8 375 messages: texts sent during the opening all filed, and a lock at five moments through it
  held each time. The one-time move to records still runs on the main thread at launch.

- **Vault is still entirely on `androidx.security`, and is not minified either.**
  `vault/src/main/java/com/veil/vault/data/SecureStore.kt` is the shape Echo's was before S08 —
  one `EncryptedSharedPreferences` holding the whole encrypted address book — and
  `vault/build.gradle.kts` has `isMinifyEnabled = false`. Everything S08 wrote is reusable
  there, but Vault has its own store, its own migration risk and its own real data, so it is a
  session and not a follow-on commit. S17 already plans to lift a shared contact model out of
  Vault; doing this at the same time means one migration of that store rather than two.
  _(found in S08)_

- ~~**Lint has never been run here.**~~ — **run in S08**, from a networked machine, which was
  the only thing it needed: `:app:lintDebug` resolves its androidTest classpath fine with a
  network and takes a minute. **8 errors, 18 warnings**, and the two that looked like security
  findings are both lint not being able to see the guard:

  | | count | what it is |
  | --- | --- | --- |
  | `MissingPermission` | 4 | **False positive.** Every one of those `notify()` calls is already inside a `runCatching`; lint does not recognise it as handling `SecurityException`. Do not "fix" these by adding a permission check. |
  | `UnsafeProtectedBroadcastReceiver` | 1 | **Effectively false.** `MmsReceiver` is exported, but behind `android:permission="android.permission.BROADCAST_WAP_PUSH"`, which is signature-or-privileged — a third-party app cannot reach it with an explicit intent either. An `intent.action` check is still free hardening; **S14 rewrites this receiver, so it goes in there.** |
  | `ConstantLocale` | 3 | **Real, and S20's.** `Format.kt` caches `Locale.getDefault()` in three static fields, so timestamps keep the old language if the phone's locale changes while Echo is running. Added to S20. |
  | `ObsoleteSdkInt` | 2 | Dead code: an `SDK_INT >= 26` check in `Notifications.kt:92`, and a `mipmap-anydpi-v26` folder that could be `mipmap-anydpi`. Both trivial, neither urgent. |
  | `GradleDependency` | 8 | Newer versions available. Worth a deliberate pass, not a drive-by. |
  | `PermissionImpliesUnsupportedChromeOsHardware` | 4 | Chrome OS only — it wants `<uses-feature android:name="android.hardware.telephony" android:required="false"/>`. Irrelevant to a sideloaded phone app; ignore or add the tag. |
  | `UseKtx`, `AutoboxingStateCreation` | 6 | Style and allocation nits. |

  `abortOnError = false` and `checkReleaseBuilds = false` are still set, so none of this fails a
  build. Turning them on means clearing the eight errors first — four of which are the false
  positives above and want a `lint.xml` rather than a code change. _(closed in S08)_

- **Untested pure logic**: `Format` still has no direct tests. `PhoneNumbers` and
  `LockState` now do — 26 cases pinning who counts as the same person, and the KDF,
  legacy hash, hex encoding, cooldown schedule and clock-tamper clamp, written
  **before S07 rewrote the locker** rather than after.
  _(closed for those two in `chore/pin-lock-behaviour`)_
  → **That order paid for itself.** The rewrite kept every one of those tests, and the single
  test that pinned a *bug* rather than a behaviour is now the test that pins its answer.
  _(confirmed in S07)_

- **`lock/BiometricKey.kt` has no automated coverage at all.** It is Android Keystore code —
  RSA-OAEP with the MGF1-SHA1 quirk, `setUserAuthenticationRequired`, `CryptoObject` — and none
  of it runs in a JVM test or on an emulator without enrolled biometrics. It is written so that
  every failure ends in the same place (the button is not offered, the passcode still works)
  and it never touches the passcode blob, so the blast radius is one convenience. But it is the
  one file in this session whose first real exercise is a phone. _(found in S07)_

- ~~**The New Message screen still loses its text when Echo locks.**~~ — **fixed in
  `fix/keep-draft-on-lock`.** The thread composer lost its text the same way: locking empties
  the store before it takes the chat off the screen, and the draft was asked whether its thread
  still existed at the one moment every thread looks deleted (`keepsDraft` now answers that).
  New Message had no draft at all — its recipients and body were plain `remember` state, so
  the lock gate threw them away with the screen, and the back stack, which survives the lock,
  reopened it empty. They now live in a `NewMessageDraft` held by the `Screen.NewMessage`
  entry. That is memory, not disk: a process the system kills in the background still loses
  it, along with the back stack, where a thread's draft is persisted. Persisting this one would
  first want somewhere in the inbox to show it. Both fixes were seen on the phone on
  19 December 2026: after a real lock, a thread's draft came back, and so did a New Message's
  chip, half-typed number and text. _(found in the December 2026 audit, closed in
  `fix/keep-draft-on-lock`)_

- **A call declined with a text never appears in Echo.** The audit first read the stub
  `HeadlessSmsSendService` as dropping those replies. It does not: Telecom has sent that reply
  itself, through `SmsManager`, since at least Android 9 (AOSP's `RespondViaSmsManager` at 9,
  10 and main), so the caller gets the text whatever the stub does. What goes missing is the
  record. A message sent by an app that is not the default lands in the system SMS provider,
  which Echo only reads when it imports, so the thread never shows the answer. Picking it up
  means watching the provider's sent box, which needs `READ_SMS` — the permission S18 plans to
  hand back — so decide which of those wins before either session starts. Filling in the stub
  is cheap, but nothing on a current phone is known to start it, and `adb` cannot (the caller
  needs `SEND_RESPOND_VIA_MESSAGE`), so it would ship untested.
  _(found in the December 2026 audit)_

- **A failed send says so only inside its thread.** `SmsStatusReceiver` marks the message
  *Not delivered* and posts nothing, so a text that fails after you have left the thread is
  found by opening it. It is worst from the shade: a reply typed into a notification is
  confirmed as "You: …" (`Notifications.showReplied`) before the radio has answered, and if it
  then fails, nothing says so. The usual answer is a "Message not sent" notification with a
  retry button, and S03's resend already gives that button something to call.
  _(found in the December 2026 audit)_
  → **The shade half is done, 26 December 2026.** A reply from there that fails takes its "You: …"
  down and says so, as a scheduled text does. The notice opens the chat, where a tap resends. A text
  sent from the chat that fails after you have left it is still found only by opening it.

- **The importer files your own unsent texts as received.** `SmsImporter` queries every message
  type and decides direction with `type != MESSAGE_TYPE_SENT`, so drafts, the outbox, and
  failed and queued messages — all of them things *you* wrote — arrive as texts from the other
  person. Failed ones should arrive as yours and *Not delivered*; drafts probably not at all.
  It touches stored data and wants a test in the shape of `MessageStoreMergeTest`.
  _(found in the December 2026 audit)_

- **Their texts are dated by the carrier's clock, yours by the phone's.** `SmsReceiver` stores
  the service centre's timestamp (`timestampMillis`) and `addOutgoing` stores
  `System.currentTimeMillis()`, so a carrier whose clock runs behind files a reply above the
  message it answers. The provider keeps both — `date` is when the phone received a text,
  `date_sent` is the network's — and arrival is the one to sort by. The same root causes a
  quieter loss: the network's timestamp has one-second resolution and `MessageStore.append`'s
  duplicate check is an exact match on body, time and direction, so "ok", "ok" inside one
  second is filed once. Changing which time is stored changes the archive, so it wants a test
  before it wants a phone; S11's message details is where the network's time would show.
  _(found in the December 2026 audit)_

- **Three small UI bugs, each with a session to go to.**
  - A new message scrolls the thread to the bottom even while you are reading history
    (`LaunchedEffect(messages.size)` in `ChatScreen`), and the thread is re-sorted on every
    keystroke because the sort is not `remember`ed. Goes with S11's scroll-to-bottom.
  - Times ignore the phone's 24-hour setting: `Format` hard-codes `"h:mm a"`. S20 already owns
    `Format`'s locale caching.
  - ~~In dark mode the status-bar icons are dark on black.~~ — **fixed in
    `feat/glass-groundwork`.** `themes.xml` had a light parent and `windowLightStatusBar` set
    to true, there was no `values-night`, and nothing in code set the bars' appearance while
    `VeilTheme` followed the system; a cold start in dark mode also flashed white. Now
    `values-night` has a dark window theme whose background is `DarkColors.background`
    (`colors.xml` in both, cross-referenced from `Theme.kt`), and `MainActivity` sets the bars
    with `enableEdgeToEdge` from the value `VeilTheme` is given, before the first frame and
    again whenever it changes — `uiMode` is in `configChanges`, so the theme is read once. That
    also puts older phones under their bars, as Android 15 already did. S21's override still
    has to reach the *window*, probably through `UiModeManager.setApplicationNightMode`
    (API 31+); otherwise a cold start follows the system and then flips.

  _(found in the December 2026 audit)_

- **The locker trusts whoever is holding an unlocked Echo.** S12 is already about what a wrong
  hand on the phone can do, so this is most likely its.
  - *Change passcode* opens the create flow without asking for the current one
    (`onChangePin = { rekeying = true }` in `MainActivity`), and *Export encrypted backup* and
    *Delete all messages* ask for nothing either. Half a minute with an open Echo is enough to
    take a full copy under someone else's passphrase, or to change the passcode on an archive
    with no recovery. Ask for the passcode, or biometrics, first.
  - Biometric unlock has no switch. `MainActivity` arms `BiometricKey` on every unlock wherever
    the phone can do biometrics, so every enrolled finger or face — a partner's included —
    opens the archive. Wants a toggle: off by default on new installs, left as it is on
    existing ones.
  - The cooldown runs on the wall clock (`System.currentTimeMillis()` in `verifyPin` and
    `countFailure`), and `clampLockout` only catches a clock moved *back*. Setting it forward
    ends a fifteen-minute cooldown at once. The platform's own keyguard counts with
    `SystemClock.elapsedRealtime()`; restart the full cooldown after a reboot.
  - An abandoned excursion leaves Echo unlocked. `onBackground` returns before recording
    `backgroundedAt` during a trusted excursion, and with a grace period set,
    `lockIfTimedOut` only locks when `backgroundedAt > 0`. So if a process's first trip to the
    background is into a picker or the permission dialog and nobody comes back through it, Echo
    reopens unlocked whenever it is next opened. Vault has the same code, and there the
    excursion is tapping Call, Text or Email — the commonest way to leave it. Record the time
    unconditionally, and let an excursion only lengthen the grace.

  _(found in the December 2026 audit)_

- **The shade shows message text whenever the phone is unlocked, Echo locked or not.** Up to
  `MAX_SHADE_MESSAGES` per thread, to anyone holding the phone and to every notification
  listener on it — a watch, a sync app. Wants a *Show previews* setting, as iOS has; with
  previews off, the locked shade's read-back (`standingLines`) simply counts.

  **The real install may show it on the lock screen too.** The channel was created in
  `34200e5` without `lockscreenVisibility`, which arrived the next day in `0bf1c7c`, and
  Android ignores everything but the name, description, group and a lowered importance when a
  channel already exists. What is left is each notification's own `VISIBILITY_PRIVATE`, which
  only redacts when the phone-wide "show sensitive content" setting is off — and it is on by
  default. Check by texting the locked phone from another one. If the body shows, the fix is a
  new channel id and deleting the old one, which costs that channel's custom sound.
  _(found in the December 2026 audit)_

- **Hardening that has no session yet.**
  - *The backup is the file built to leave the phone, and its key is the weakest here:* 210 000
    PBKDF2 rounds and an eight-character minimum. Generate the passphrase, as Signal does with
    thirty digits, or demand far more than eight; and raise the rounds to OWASP's 600 000.
    Nothing breaks — `Backup` already reads up to a million rounds from an export's header.
  - *A passcode change overwrites the only key blob before proving the new one.*
    `ArchiveKey.protect` writes `WRAPPED_KEY` in place and reads it back afterwards; if the
    read-back fails, the screen says the old passcode still works, and it no longer does. Its
    own comment's rule — write, prove, only then delete — wants the new blob staged under a
    second key and promoted after the check. Rare, and worth an `ArchiveKeyTest` case that
    fails the read-back.
  - *Accessibility and overlays.* `FLAG_SECURE` stops screenshots, not accessibility services
    reading the screen. On Android 14+, `setAccessibilityDataSensitive(YES)` on the root view
    keeps TalkBack working and shuts out services that are not accessibility tools, stalkerware
    included, for no permission at all. `setHideOverlayWindows(true)` stops another app drawing
    a fake keypad over the lock screen, but needs `HIDE_OVERLAY_WINDOWS` — install-time and
    harmless, and still a line in the ledger before it lands.
  - *Smaller.* The Copy-code clip is labelled with the code itself
    (`NotificationCopyCodeReceiver`). `RecordStore.write` fsyncs the file but not the directory
    after the rename, and the read-back checks only see the page cache, so they cannot catch a
    rename that never reached the disk.

  _(found in the December 2026 audit)_

- **Vault still has bugs Echo has fixed.** Its `LockState.fromHex` is the
  `chunked(2).map { it.toInt(16) }` S07 found in Echo: a corrupt stored hash is a crash loop on
  the passcode screen, and an odd-length one a passcode that is wrong forever. Its PIN guards
  the screen and not the data, as Echo's did before S07, and the excursion bypass above
  applies to it with Call as the trigger. Goes with the Vault store move above.
  _(found in the December 2026 audit)_

- **What real messengers do that no session plans yet**, roughly in order of value for effort:
  - No notification for the thread on screen. Today it posts — sound, heads-up — and the open
    chat's `LaunchedEffect` clears it a moment later. Skip the post and play a soft in-app tick.
  - Tappable links, behind a guard. Links are copy-only now. Open them with `ACTION_VIEW` — the
    browser holds `INTERNET`, Echo does not — after a sheet that shows the real host and warns
    on `xn--` punycode, raw IP addresses, `user@host` tricks, shorteners and plain `http`.
    Numbers go to `ACTION_DIAL`, addresses to `mailto:`.
  - _(Built on `feat/reactions`, 25 December 2026.)_ iPhone tapbacks shown as reactions: `Liked “…”`, `Loved “…”`, `Laughed at “…”`,
    `Emphasized “…”`, `Questioned “…”` and `Disliked “…”` become a badge on the quoted bubble.
    That fits S21's rule about reactions — it shows what arrived rather than faking what was
    sent.
  - One bank, one thread. Indian sender IDs arrive as `AX-HDFCBK-S` or `VM-HDFCBK-T`: an
    operator-and-circle prefix that changes with the route, and since May 2025 a category
    suffix (P, S, T or G). `PhoneNumbers.key` keeps the whole string, so one bank fans out
    across several threads. Key on the middle part and show the suffix as a Promotional,
    Service, Transactional or Government chip; `-P` is a free first cut for S09's spam folder.
    A migration through `mergeByThreadKey`, with a test.
  - Emoji-only messages drawn large, without a bubble.
  - A few seconds' undo on send, since an SMS cannot be recalled. S10's undo is for deletes.
  - Haptics: a tick per keypad digit, on send and on long-press, and a shake on a wrong
    passcode — the lock screen has none. `performHapticFeedback` needs no `VIBRATE`.
  - New Message: contact suggestions while typing in *To*, and the segment counter the thread
    composer already has (`SmsLength`).
  - *Mark all as read*; a large title that collapses as the list scrolls; and
    `PredictiveBackHandler`, so a thread slides out under the thumb — back already goes
    through `BackHandler`, so this adds rather than replaces.
  - _(Suggested in the review of 26 December 2026, and not decided.)_ Contact photos, which
    `READ_CONTACTS` already covers, and a person icon where every unsaved number now shows a "9".
    Plain rows in the inbox, as in Contacts, with the glass kept for search, the tabs and the
    message box. A sent message that rises out of the box, and water that lies still until a
    message ripples it. A code drawn large with a Copy button, and cleared after a day. A page
    behind a person's name: call, mute, starred texts and links.

  _(found in the December 2026 audit)_

- **A glass look, after Apple's.** The rule worth copying is Apple's own: glass is the
  navigation layer floating over the content, never the content. The bars, the composer,
  search, the compose button, menus and the lock keypad get it; bubbles and rows stay opaque;
  no glass on glass. It only reads as glass when colour moves underneath, and the gradient
  bubbles scrolling under the bars are exactly that.
  - The dark-mode bar fix above comes first, then lists that draw under their bars: the bars
    float on top and the list takes their height as `contentPadding`, where today the bars pad
    the content. → Both done on `feat/glass-groundwork`. Each bar sits on
    `Modifier.barBackdrop()` — the screen's own background for now, and the one place the glass
    goes — which also swallows touches, or a tap beside a title would open the row scrolled
    under it. Lists take `padding.clearOfBars()`; Settings pads inside its scroll to the same
    effect; New Message is a form, nothing scrolls under its header, and it was left alone.
  - Blur from [Haze](https://chrisbanes.github.io/haze/latest/) (`hazeSource` / `hazeEffect`):
    `RenderEffect` on Android 12+ and a tinted scrim below that, which covers minSdk 26.
    `haze-materials` ships presets named after Apple's. → The BOM went to `2026.06.01`
    (Compose 1.11.4, Material3 1.4.0) on `feat/glass-groundwork`, and that is as far as this
    toolchain goes: Compose 1.12 and later require AGP 9.1 and `compileSdk` 37. **Haze 1.6.10**
    is the newest release that fits — Kotlin 2.1, Compose 1.8 or later, nothing in its
    manifest. Haze 1.7.3 and all of 2.x are compiled with Kotlin 2.3–2.4 against Compose 1.12,
    so taking them means moving AGP, Gradle, Kotlin and the SDK first: a session of its own,
    with a release build checked on the rig, since R8 and the serialization plugin both move.
  - Optional refraction from Kyant's `io.github.kyant0:backdrop` (AGSL, Android 13+), for the
    send button and keypad only.
  - A 0.75 dp edge on a vertical gradient from 55 % to 8 % white does most of the work.
  - The `AlertDialog` action sheets become an in-window menu over a screen blurred with
    `Modifier.blur`, with the pressed bubble lifted beside it.
  - A *Reduce transparency* switch in S21's Appearance group. Text on glass at 4.5:1 or better —
    `SecondaryText` on the light background is about 3.2:1 today, and white on the top of the
    send gradient about 2.9:1. Blur only the bars and the composer.
  - No permission is involved, but diff the merged manifest after adding either library:
    `androidx.biometric` brought `USE_FINGERPRINT` in last time.

  → **Built on `ui-redesign` and `ui-glass`, 24 December 2026**, on a request that went further than
  the rule above: rows and incoming bubbles are glass too. They are panes without a blur, so only
  the bars, the tab bar and the composer's chips pay for one. The look is in `ui/Glass.kt`, every
  colour in `EchoColors`, and `PaletteTest` holds each pair drawn together to its contrast over
  the brightest thing that can pass behind it. Change a colour or an opacity and run that first.
  Still open from the list above: dialogs and menus are solid, and there is no *Reduce
  transparency* switch.

  _(found in the December 2026 audit)_

- **Asked for with the glass, and not built.** Voice notes, with the camera and mic buttons the
  composer gets once each of them works. Decided on 24 December 2026: voice notes may add
  `RECORD_AUDIO`. They and the camera wait for S14 and S15, since both travel as MMS. Scheduled
  send, asked for with them, is built: see S18.

- **Reactions go out as texts**, decided on 24 December 2026, which overrides S21's note that one
  should stay private. Built in `ui/Reactions.kt`. They are stored as the texts they are and read
  into badges when a thread is drawn, so nothing was migrated and nothing can be lost to a
  misreading: a text leaves the screen only when a badge has taken its place. Still open: the inbox
  preview, notifications and unread counts treat one as the text it is, and a quote is matched by
  its words, so of two identical messages the newer gets the badge.

- **Picture messages from a blocked number are still announced.** S09 files a blocked number's
  texts into Spam without a notification, but `MmsReceiver` stores nothing yet, so skipping its
  notice would lose the message outright. Once S14 stores picture messages, file a blocked
  sender's into Spam the same way and drop the notice. _(found in S09)_

- **The real install will take three migrations in one update.** On 19 December 2026 it was
  still `1.12-echo` as installed on 16 August at 00:02 — three minutes before `4688835` was
  committed, so that code or close to it, and from before S00. The first update it takes
  carries everything since, among it S06's split of the archive, S07's re-wrap under the
  passcode and S08's move off `EncryptedSharedPreferences`, back to back, on the only copy of
  its messages — and it has no export to fall back on until that same update gives it one.
  The debug install has now run S07 and S08 together; nothing has run all three. Rehearse them
  on a debug install that starts from that build — but a debug build of `4688835` installs as
  `com.veil.messages` itself, because the `.debug` suffix only arrived in `a813901` on
  29 August. Put the suffix on before building it, or the rehearsal lands on the real Echo.
  _(found while verifying S07 and S08 on the phone)_
  → **Rehearsed on 22 December 2026, on an Android 15 emulator.** 1.12 rebuilt from `4688835`
  with only its 2 000-message import limit lifted, 8 375 fabricated texts, a contact, a pin, a
  draft and four live texts, then the current release build installed over it. The first launch
  took 2.0 s and the passcode opened the inbox in under 3. A backup from it, decrypted on the
  laptop, held all 8 375 with nothing missing, changed or doubled. It also survived being killed
  at eleven points in the first launch, and at each of the first six file operations of the key
  re-wrap. 1.12 cannot export, so the real update still goes in without a backup behind it: make
  one the moment it opens, and keep it off the phone.
  → **That rehearsal missed a bug that would have hit the real phone.** It had auto-lock on one
  minute. On *Immediately*, the default, the first launch after the update locks before anyone
  has typed, which drops a key the passcode does not hold yet, and Echo then opened on "No
  messages yet" every time with the archive intact on disk. Reproduced on 24 December 2026 and
  fixed in `LockState.verifyStoredHash`; the same update now opens on everything. **Nothing
  built before that fix should go on the real phone.**
  → **Installed on the real phone on 25 December 2026**, `1.12-echo` to `1.15-echo` (14), after one
  more rehearsal from the phone's own 1.12 APK: 8 375 in, 8 375 out. The old install was a
  debuggable build, so its encrypted store could be copied off first with `run-as`; the copy opens
  only on that phone, and only while Echo stays installed. The first launch, which converts the
  store, had not been seen when this was written.
  → **1.16 (15), the silver look, went over it later the same day.** Drawing only: rehearsed on the
  emulator from 1.15 with every record byte for byte unchanged.
