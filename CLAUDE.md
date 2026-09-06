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
| Backed by | `EncryptedSharedPreferences` | a directory of AES-256-GCM files, one per record |
| Value type | `String` | `ByteArray` |
| A write costs | the whole value, re-encrypted | that one record |
| Use for | the passcode hash, pins, drafts, quick replies, contacts, setup flags | conversations, and MMS parts in S14 |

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

The archive key is 32 random bytes under `archive_key_v1` in the encrypted preferences — so
today it is protected by the Keystore master key, exactly as the messages were before they
moved. **That is the hole S07 closes**, and the reason for the indirection: when the key
becomes one derived from the passcode, S07 unwraps those 32 bytes and wraps them again. The
records themselves are never touched, so a re-key cannot half-finish across an archive of
thousands of messages.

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

## Releases

One version bump per release, not per session. `app/build.gradle.kts` carries
`versionCode` / `versionName` (`1.12-echo` / 13 at time of writing); `RELEASE_NOTES.md`
gets a section per release, written in the same voice as the existing entries —
what changed for the person using it, not what changed in the code.

## Branching

One branch per session: `feat/sNN-short-name`. Tick the session's boxes in
`PLAN.md` and add the release-notes line before merging.
