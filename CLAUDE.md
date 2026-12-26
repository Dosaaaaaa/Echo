# CLAUDE.md — working on Echo

Echo is an offline SMS client for Android. Vault is a companion encrypted address
book in the same repo. Both are Kotlin + Compose, both sideloaded, neither has
network access.

**Before doing anything, read `PLAN.md`.** It is the session-by-session execution
plan and the record of what is done. Work the first unchecked session; park
anything else you find in its Parking lot.

---

## The one rule

**Never add `INTERNET`.** Not for a library, not for a crash reporter, not
temporarily during debugging. The absence of that permission is the product.

Before adding *any* permission, check the ledger at the bottom of `PLAN.md`. The
question to ask is never "which permission do I need" — it is **"which system
component already holds it?"** That framing is why 33 of the 40 planned features
cost nothing:

| Instead of | Use |
| --- | --- |
| `WRITE_EXTERNAL_STORAGE` | Storage Access Framework (`ACTION_CREATE_DOCUMENT`) |
| `READ_MEDIA_IMAGES` / `CAMERA` | Photo Picker (`PickVisualMedia`) |
| `INTERNET` for MMS | `SmsManager.sendMultimediaMessage()` — the platform's MmsService does the HTTP in its own process |
| `CALL_PHONE` | `ACTION_DIAL` |
| `READ_PHONE_STATE` for the SIM | the subscription id already in the incoming broadcast |

---

## The data is real and unbackuppable

The phone this is developed against runs a **real Echo install holding real
messages that exist nowhere else**: `allowBackup=false`, cloud and device-transfer
excluded, nothing written to the system SMS provider, and (until S01/S02 ship) no
export path.

Consequences, non-negotiable:

- **Verify on the debug install, never the real one.** `applicationIdSuffix =
  ".debug"` means `com.veil.messages.debug` installs alongside the real app as
  *Echo (debug)*, with its own data directory.
- **Seed fake data first.** Settings ▸ Developer ▸ *Seed demo data* (debug builds
  only). Anything touching storage or crypto gets exercised there before it goes
  anywhere near the real install. A debug build also skips the one-time import of
  the phone's SMS history (`DebugTools.IMPORTS_PHONE_SMS`), so the rig stays
  fabricated — Settings ▸ *Import existing texts* still runs it by hand.
- **Do not make the debug build the default SMS app.** It would take the role from
  the real Echo, and incoming texts would land in the debug store instead.
- **Never drive the real install's UI by screen coordinates.**
- Anything that touches stored data ships with a unit test.
  `MessageStoreMergeTest` is the model — it exists precisely because a migration
  rewrites a real user's encrypted store on first launch.

---

## Layout

```
app/     Echo — the SMS client          (com.veil.messages)
vault/   Vault — encrypted contacts     (com.veil.vault)
```

`app/src/main/java/com/veil/messages/`

| Package | What lives there |
| --- | --- |
| `data/` | Stores and models. Every store is an `object` singleton. |
| `sms/` | Radio + notification receivers and the send pipeline. |
| `ui/` | Compose screens and shared components. |
| `lock/` | The locker — PIN hashing, auto-lock, attempt throttling. |
| `util/` | Contacts, notifications, clipboard, default-SMS role. |

### The package is `com.veil.messages`, the app is called Echo

Historical: the project was named Veil. `VeilApp`, `VeilTheme`, `veil_secure_store`
and the `com.veil.*` namespace all stay — renaming the applicationId would orphan
the installed app and its encrypted store. Don't "fix" this.

### Store pattern

Every store follows the same shape, and new ones should:

```kotlin
object SomeStore {
    private const val KEY = "some_key_v1"
    private val _state = MutableStateFlow(load())
    val state: StateFlow<...> = _state.asStateFlow()
    fun refresh() { _state.value = load() }   // called once from VeilApp.onCreate
    private fun persist(v: ...) { _state.value = v; SecureStore.putString(KEY, json.encodeToString(v)) }
}
```

- All persistence goes through `SecureStore` (encrypted, AES-256-GCM) — the key/value half
  for small things, `SecureStore.records` for the archive. See below.
- Mutations produce **fresh immutable objects** so Compose recomposes reliably.
- Writes are `synchronized(lock)` — receivers call these off the main thread.
- `VeilApp.onCreate` calls `refresh()` on every store. A new store must be added there.
- Broadcast receivers must call `SecureStore.init(context)` themselves — they can
  run in a cold process with no Activity.

### Where the archive lives

Two shapes of storage, and it matters which one a new store uses:

| | `SecureStore.getString` / `putString` | `SecureStore.records` |
| --- | --- | --- |
| Backed by | a directory of AES-256-GCM files, one per key | a directory of AES-256-GCM files, one per record |
| Key held by | the Android Keystore (`DeviceKey`) | the passcode (`ArchiveKey`) |
| Value type | `String` | `ByteArray` |
| Use for | the wrapped archive key, pins, drafts, quick replies, contacts, setup flags | conversations, and MMS parts in S14 |

Both halves are the *same* `RecordStore` class with different keys — S08 folded the key/value
half out of `androidx.security`'s `EncryptedSharedPreferences`, which never left alpha and is no
longer maintained, and into the store S06 had already written and tested. There is one
encrypted-storage format in this app; do not add a second.

The library is still a dependency, for exactly one thing: `LegacyPrefs` reads a store written
before that migration. It goes once the migration has been seen to run on the phone — that box
is in S08. Nothing new may use it.

**Every preferences write is durable** (write, `fsync`, rename), where `apply()` used to queue
one. `putStringNow` now differs from `putString` only in reporting the failure.

**Reads are not cached, on purpose.** `ArchiveKey.protect` writes the wrapped key and reads it
back to prove it opens before deleting the only other copy; served out of memory that check
proves nothing about the disk.

A third shape arrived with S07: `SecureStore.spool`, a directory of entries sealed to a public
key, holding what happened while the archive was locked. See below.

Everything used to be the left-hand column, the conversations included: one JSON string under
`conversations_v1`. That meant every arriving text, every delivery report and every read-flag
flip re-encrypted and rewrote **every message on the phone** — a megabyte of ciphertext, on
the main thread, to record twenty bytes. S06 moved the conversations out into `RecordStore`.

**One record per conversation, not per message.** A thread is the unit a change actually lands
in: a text arrives in one, a read flag flips in one, a delivery report moves one. Per-message
records would make an append O(1) instead of O(thread) but turn a launch into eight thousand
file opens, and every screen would have to reassemble a conversation before it could draw it.
Per-thread costs 20 KB a write against a 1 MB archive, and changes nothing above the store.

**The whole archive is still held in memory and still handed to the UI as one
`StateFlow<List<Conversation>>`.** Only what reaches the disk on a change is different. A
lazily-loaded store is a much larger change that would touch every screen, and the cost being
paid was the writing, not the holding.

Three things about `RecordStore` are worth knowing before using it:

- **Record files are named `SHA-256(per-install salt ‖ id)`.** A conversation id is a phone
  number, and file names are not encrypted by anything — naming records after their ids would
  print an address book into a directory listing, and an unsalted hash of ten digits is a
  space you can exhaust on a laptop.
- **Every record carries its own id inside the ciphertext**, which is what lets `readAll()`
  return a map when the names are one-way, and what catches a file copied into another
  record's slot.
- **A record that will not decrypt is skipped and left on disk**, never deleted. It stays out
  of the app's way without destroying bytes that might still be someone's messages.

The archive key is 32 random bytes that are themselves wrapped. Until S07 they were wrapped by
nothing but the Keystore master key, which the platform hands to anything running as Echo's
uid — so the passcode gated the *screen* and never the data. **S07 closed that**, and the
indirection is why it cost one write: the key is unwrapped and wrapped again, and no message
is re-encrypted, so a re-key cannot half-finish across an archive of thousands. See below.

### The passcode holds the archive key

`ArchiveKey` owns it. The shape, and the parts that are load-bearing:

- The passcode goes through one PBKDF2 derivation (210 000 rounds) into a master, and `Hkdf`
  expands that into the key-encryption key. The master is never stored.
- The KEK unwraps a blob holding **the data key and the record-name salt**. Both exist in
  memory only between an unlock and the next lock; `LockState.lock()` drops them and empties
  `MessageStore` in the same call.
- **The blob is the passcode verifier — there is no stored hash any more.** GCM authenticates,
  so a passcode either unwraps the archive or does not. A second hash beside it would be a
  second offline target for the same six digits (the argument `Backup` makes for never
  exporting the PIN hash) and would allow the one state this must not have: the passcode that
  opens the screen disagreeing with the passcode that opens the messages.
- The blob **carries its own KDF salt**, so opening the archive depends on the passcode and on
  nothing else in the store. The salt is in the GCM AAD; without that it would be the one part
  editable without the tag noticing, and an edited salt derives a different key in silence.
- Changing the passcode re-wraps 32 bytes. It never re-encrypts a message. `protect()` writes
  the new blob, reads it back, proves it opens, and only then deletes the old key — the same
  rule as the S06 migration.
- Biometrics wrap the *same* bytes a second time, under a Keystore RSA key with
  `setUserAuthenticationRequired(true)` (`lock/BiometricKey.kt`). The public half encrypts with
  no prompt, which is what lets an ordinary passcode unlock re-arm it silently. Every failure
  there is the same failure: the button stops being offered and the passcode still works.

What this buys: pulling the data directory off the phone yields nothing, since the blob is
inside the Keystore-backed preferences and the records' key is not in the directory in any
form. What it does not: root on the running phone can read the blob and then attack a six-digit
passcode offline against PBKDF2. Closing that wants a memory-hard KDF, which S08 looked at and
deliberately left alone — see the Parking lot for the three reasons and what has to happen
first.

**Not covered by the passcode:** the `SecureStore` preferences themselves — contacts, pins,
drafts, quick replies, appearance, scheduled texts (a locked Echo has to read one to send it). They are Keystore-only, as they always were. Say so rather than implying
the whole app is behind the PIN.

### A text that arrives while Echo is locked is spooled, not dropped

This was S07's real design question and the answer is written into `data/Spool.kt`. With the
archive locked there is no key to write a message with, and the two options were to queue the
arrival somewhere a locked app can still write, or to accept that arriving requires an unlock.
**The second is not available to this app**: Echo writes nothing to the system SMS provider, so
its copy is the only copy, and a text that is merely announced is a text a dismissed
notification destroys.

So the spool is a *write-only mailbox*. It has an EC keypair; the public half sits in the clear
and is all a locked Echo needs, and the private half is sealed under the archive data key.
Each entry gets a fresh ephemeral keypair, ECDH, HKDF, AES-256-GCM — and the ephemeral private
key is gone before the write returns. The process that wrote an entry cannot read it back, and
neither can anyone who takes the phone in that state.

Consequences to keep in mind when touching this area:

- `MessageStore` decides, not the callers. `addIncoming`, `addOutgoing`, `advanceStatus` and
  `markReadForAddress` each check whether the archive is open and queue a `PendingOp` if not.
  `SmsReceiver` and the notification receivers are unchanged.
- **An outgoing message's id is minted before it is stored**, because its delivery reports are
  addressed to it while the phone is still locked.
- The queue drains at the next unlock, in order, through the same duplicate check the importer
  uses — so an interrupted drain costs a repeat and nothing else.
- **The shade is the store while the archive is locked.** A thread's notification used to
  replay the unread messages out of `MessageStore`; locked, that answer is empty and a burst of
  texts would again show only the last — the S04 bug, one lock later. `Notifications` reads what
  is already on screen back out of `getActiveNotifications()` instead, and the group summary
  counts itself the same way. Never cancel the summary from a locked count of zero: cancelling
  a summary takes its children with it.
- **The SIM travels on the notification.** A shade reply cannot look up which line a thread
  came in on, so `SmsReceiver` puts the subscription id in the notification's reply intent.

### Echo backs itself up, locked or not

`AutoBackup` keeps one file in Documents/Echo, which outlives an uninstall. `SealedBackup` is the
format, and it exists because a locked Echo cannot read a message to export one: it copies the
record and spool files **still encrypted**, beside their keys wrapped under a passphrase when the
feature was turned on. Things to keep true when touching it:

- **The archive key is never stored for it outside that wrapping.** A copy the Keystore could open
  would undo S07. This is also why changing how the data key is held means wrapping it again here.
- **Write, read back, then delete the old one**, and only ever delete files this install wrote.
- An archive that is suddenly empty never replaces a backup that was not.
- `Backup.decode` reads both kinds of file. A new store that belongs in a backup goes in
  `Backup.settingsOnly`, and is then in both.
- **The first import waits for the answer to *Used Echo before?*.** The phone's own copies of a text
  have another time and no star, and imported first they are what a restore finds in its place.
  `Restore` copes with either order, and `RestoreAfterReinstallTest` holds the two to the same end.
- It runs from `JobScheduler`. WorkManager would merge `WAKE_LOCK` and `ACCESS_NETWORK_STATE` in.

### Migrations rewrite a real archive — verify before you delete

`MessageStore.load()` is the model. The single copy of someone's history is never deleted
until a second, readable copy has been *proved* to exist:

1. Write the new form. An interrupted attempt leaves a partial directory, but the marker is
   not set, so the next launch starts over from the old form — which is still there.
2. Read the new form back and check it against what went in.
3. Only then set the marker and delete the old.

If the check fails, Echo keeps writing the old form and tries again next launch. Migration
logic takes its store as a parameter (`migrate(legacyJson, records)`) so that the whole of it
— including an archive of five thousand messages — runs in a JVM unit test rather than being
discovered on the phone that matters. Settings ▸ Developer ▸ *Put the old store back* replays
it on the rig.

### Navigation is hand-rolled

`MainActivity` keeps a `mutableStateListOf<Screen>` back stack with `push` / `pop` /
`replaceTop`. `androidx.navigation:navigation-compose` was a declared dependency that nothing
imported; it has been dropped rather than half-adopted. Adding it back is a deliberate
migration of the whole back stack, not a convenience for one screen.

A screen with another on top of it leaves the composition, and comes back with only what it held
in `rememberSaveable`. Whatever has to survive opening a chat belongs there: the inbox's search,
its filter, how far down a list was. It is kept in memory, below the locker, and never reaches the
activity's saved state, which Android holds outside Echo. `Screen.Chat` and `Screen.NewMessage` are
not data classes on purpose: opening one again is a new visit to it.

A link or a notification is answered once. Android hands the last intent back whenever it restarts
Echo, so `onCreate` ignores the one that comes with a restored activity or from recent apps.

`MainActivity` is `singleTop`, so an Echo that is already open is told what was tapped, through
`onNewIntent`, and stays where it was otherwise. Whatever has to start again on the inbox, like the
tap on "3 new messages", must ask for the whole task to be cleared.

### Identity of a person

Threads, pins and blocklists all key on `PhoneNumbers.key(address)` — the last ten
digits, or the lowercased text for alphanumeric senders. Never key on raw address
text; that bug has already been fixed once (see `mergeByThreadKey`).

---

## House style

The existing comments are the standard to match: **prose that explains why, often
naming the bug that motivated the code.** From `MessageStore`:

> Threads used to be keyed on the raw address text, so one person could end up with
> a thread per spelling of their number.

Match that density and tone. Don't add comments that restate the code. Don't strip
the existing ones.

UI copy is written from the user's side of the screen — "Echo is receiving your text
messages", not "SMS role held". Keep it that way.

**Extract strings as you go.** `strings.xml` currently holds one entry and every
other literal is hardcoded in Compose. Any literal you touch moves to `strings.xml`
in the same commit — that is the only way S20 ends up possible.

---

## Commands

```bash
./gradlew :app:testDebugUnitTest      # unit tests — run before every commit
./gradlew :app:assembleDebug          # debug APK (installs as com.veil.messages.debug)
./gradlew :app:assembleRelease        # release APK
./gradlew :vault:assembleRelease      # Vault
```

Requires Android SDK platform 36 and JDK 17–21. Release signing is opt-in via
`keystore.properties`; without it the build falls back to debug signing so a fresh
clone still installs.

### The release build is minified, the debug one is not

R8 is on from S08 (12.8 MB → 2.5 MB). Two consequences for anything written after it:

- **Unit tests do not cover the shipped code.** They run against unminified classes; R8 is a
  whole-program rewrite that happens afterwards. Anything that could change the *stored* format
  has to be checked against a release build as well — the S08 device list says how.
- **Never reach for a class, method or field by name at runtime.** Every serializer in this app
  is named at the call site (`json.encodeToString(Conversation.serializer(), …)`), never the
  reflective `encodeToString(value)` form, and that is why R8 needs almost no keep rules. The
  one place a name still leaks into the data is `Channel` and `MsgStatus`, whose descriptors are
  built from `Enum.name`; `proguard-rules.pro` keeps those constants and says why.

## Releases

One version bump per release, not per session. `app/build.gradle.kts` carries
`versionCode` / `versionName` (`1.20-echo` / 19 at time of writing); `RELEASE_NOTES.md`
gets a section per release, written in the same voice as the existing entries —
what changed for the person using it, not what changed in the code.

## Branching

One branch per session: `feat/sNN-short-name`. Tick the session's boxes in
`PLAN.md` and add the release-notes line before merging.
