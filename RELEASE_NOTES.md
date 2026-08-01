# Echo — Release Notes

## v1.11-echo — 2026-07-01

Polish pass on composing and on how the app presents itself — the compose flow, the inbox header, and incoming-message notifications all got a considered rework.

### New

- **Message several people at once.** The New Message screen now accepts more than one recipient:
  - Type a number and tap **+** (or the keyboard's Done key) to lock it in as a chip; add as many as you like.
  - Each recipient shows as a removable pill, resolved to its saved contact name where known.
  - The message is sent to everyone in a single action — **each person keeps their own private thread**, exactly as if you'd texted them individually.

- **Full-screen contact picker.** Choosing contacts no longer happens in a cramped little dialog:
  - Tapping the contacts button opens a **dedicated full-screen chooser**.
  - **Tick multiple contacts** with checkboxes and confirm with **Done** — the whole selection lands back on the composer at once.
  - A live "N selected" count sits in the header; still fully offline, straight from the encrypted address book.

### Changed

- **Reworked inbox header.** On the Messages screen the large title and the action icons (Contacts, New message, Settings) now **share a single row** instead of the icons floating in a strip above the title. This removes the odd gap and the top-heavy look; pushed screens keep their familiar back-button layout.

- **Nicer message notifications.** Incoming texts now use Android's **conversation (MessagingStyle)** layout — the sender, message and time are laid out like a real chat bubble, tinted with the app accent, and long messages expand cleanly. The post-reply confirmation matches the same style.

### Privacy (unchanged)

- No INTERNET permission, no Google services, no analytics, no cloud, no accounts.
- Messages, contacts, and passcode stay encrypted on-device (AES-256, hardware-backed).
- Contacts are read only from the private encrypted book — nothing syncs.

---

## v1.10-echo — 2026-06-30

Privacy-first messaging stays the rule: everything is encrypted on the device, nothing syncs, nothing leaves your phone.

### ✨ New

- **Read / unread messages.** Conversations now track what you've seen:
  - A new incoming text marks its thread **unread** — shown iMessage-style with a **blue dot**, a **bold name**, and a blue timestamp in the inbox.
  - Opening a chat clears it automatically (and re-clears if a new text arrives while you're reading).
  - **Long-press a conversation → "Mark as read" / "Mark as unread"** to flip it yourself — handy for flagging a thread to deal with later.

- **Delete messages and conversations.** You can finally clear things out:
  - **Long-press a chat** in the inbox → **Delete conversation**.
  - In a chat, tap the **⋮ menu → "Delete conversation"** to remove the whole thread.
  - **Long-press any message bubble** to delete just that one message.
  - All deletes confirm first and are permanent — wiped from the encrypted store, not hidden.

- **Bulk import contacts from your phone — with Select All.** The Contacts screen's **import button** now opens an **in-app, multi-select list** of your phone's contacts:
  - **"Select all"** toggle plus a checkbox on every contact (pick one, a few, or everyone).
  - Imports in a single batch; numbers you already have are skipped automatically.
  - Reads your address book **inside Echo** — it never hands off to Google Contacts, so it can pull many at once and never trips the locker.
  - Still a one-time **local copy only** — nothing syncs back, nothing is uploaded.

### 🎨 Changed

- **New app icon.** A clean, elegant **"ECHO" wordmark in white on a solid black background**. Themed/monochrome icon matches.

### 🐛 Fixed

- **Contact import was broken from the start.** Two root causes: (1) the importer was never wired to any button, and (2) opening Google's contact picker backgrounded the app, so the **locker re-prompted for the passcode every single time** and only one contact could be picked. Both fixed — import now stays in-app and supports bulk.
- **The locker no longer interrupts its own dialogs.** Launching the contacts permission prompt, the SMS-permission request, or the default-SMS chooser used to bounce you to the passcode screen. These intentional in-app excursions now suppress auto-lock (time-capped, so the lock can never be left off by accident).
- **No way to remove messages or chats.** Deletion was completely absent; it's now available throughout.

### 🔒 Privacy (unchanged)

- No INTERNET permission, no Google services, no analytics, no cloud, no accounts.
- Messages, contacts, and passcode stay encrypted on-device (AES-256, hardware-backed).
- Imported contacts are a local copy in the encrypted book — never synced.

---

> **Note:** `app/build.gradle.kts` is set to `versionName = "1.11-echo"` / `versionCode = 12` for this build.
> (This rolls up the earlier 1.10-echo work, which was never bumped in Gradle.)
