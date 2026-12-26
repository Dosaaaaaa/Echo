# Echo — Release Notes

## v1.21-echo — 26 December 2026

### Changed

- **Quick replies wait for you.** Tapping one in a chat puts it in the message box, to check or add
  to, instead of sending it there and then. On a notification a tap still sends it.

- **No message box where you can't reply.** Banks and shops often text under a name, like VM-ALERTS,
  with no number behind it. Their chats say so now, and their notifications no longer offer a reply.

- **Sentences start with a capital letter** as you type.

### Fixed

- **A notification opens its conversation.** It used to open your inbox and leave you to find the
  chat. If Echo is locked, your passcode comes first.

- **Going back finds your place.** Leave a chat and your inbox is where you left it, with your search
  still there. Settings and Contacts keep their place too. A new search, **Unread** and **Archived**
  start from the top of the list.

- **Texts are marked as read only once they are on screen.** If you had set Echo to lock after a
  while and left it with a chat open, that person's next text lost its notification and was marked as
  read before you had seen it.

- **Importing no longer doubles a text you sent from Echo.** Anything doubled by an earlier import
  stays until you delete it.

- **Settings knows when Echo is your SMS app.** On some phones it went on offering to make Echo the
  default when it already was, on a row that did nothing.

- **Large text has room.** At the Largest message size, the lines of a message were crowded together.

- **A finished link stays finished.** If another app had opened Echo to write to a number, New
  Message could come back by itself days later.

- **Echo opens once.** After a link like that, every tap on Echo's icon added another inbox, and going
  back went through all of them.

- **The same link works twice.** Tapping it again could show your inbox. Now it opens New Message, or
  takes you back to the one you had started, with your words still in it.

- **You can see a new quick reply as you type it.** The keyboard used to cover the box in Settings.

- **A restored backup brings everything back.** After reinstalling Echo, texts your phone had also
  kept could lose their star or appear twice, and archived chats went back to your inbox. Chats that
  were archived in the backup are archived again now, unless someone has written in them since. It
  works later on too, from Settings. Restoring the same backup again mends an earlier restore, except
  for texts that are already there twice.

- **A reply that wasn't sent says so.** When a reply from a notification couldn't go, the notification
  still looked as if it had. Now Echo tells you, and a tap opens the chat, where you can send it again.

## v1.20-echo — 25 December 2026

### Added

- **Automatic backup.** Echo can keep an encrypted copy of your messages, contacts, pins, blocked
  numbers and drafts in your phone's Documents folder. Choose a passphrase once and it is renewed
  every 12 hours, or as often as you like from 30 minutes to 7 days, even while Echo is locked. Each
  backup replaces the one before it, and only once it has been checked. Find it in Settings under
  **Backup**. It needs Android 10.

- **Uninstalling no longer loses everything.** The backup stays when Echo goes. Install Echo again
  and it asks whether you have used it before, opens the right folder, and carries on backing up once
  your messages are back.

### Good to know

- The passphrase is not your passcode, and nobody can recover it. Write it down.
- The file is on this phone. Copy it somewhere else now and then in case the phone is lost.
- Your theme, auto-lock time and scheduled texts are not in it.

## v1.19-echo — 25 December 2026

### Changed

- **The water fills the whole screen.** It used to stop below Unread and Archived. It now runs
  behind the title, the search box and the message box as well, and what you scroll fades out under
  the title instead of blurring. Before Android 13 the bars still blur.

## v1.18-echo — 25 December 2026

### Changed

- **Clearer glass, over water.** Soft ripples of light drift behind every screen, and the panes over
  them are whiter, rounder and thick at the rim. It is nearly white in the light theme. If your phone
  is set to remove animations the water is still, and before Android 13 the page keeps its slow
  drifting light instead.

## v1.17-echo — 25 December 2026

### Changed

- **Archived is one tap away.** It sits beside **Unread**, under the search box, and swaps your inbox
  for what you have archived and back again. It is no longer at the bottom of the list.

- **The top of the screen is part of the page.** It was a black block with a line under it; now it
  fades into what is below.

## v1.16-echo — 25 December 2026

### Changed

- **Echo is silver.** Clear glass over brushed steel, with a band of light drifting slowly across it,
  in place of the indigo. What you send is polished silver in the dark and gunmetal in the light, and
  contact pictures are silver with a trace of each person's colour. If your phone is set to remove
  animations, the light stays still.

## v1.15-echo — 25 December 2026

Some numbers you would rather not hear from. On most phones, blocking one makes its texts
vanish; in Echo they stop interrupting you and are kept, quietly, where you can find them.

### New

- **Block a number without losing what it sends.** Long-press a conversation, or open the menu
  inside one, and choose **Block**. Their texts still arrive and are kept, but they go to
  **Spam**, at the bottom of your inbox, without a notification. Nothing is deleted, and
  unblocking puts the conversation back exactly as it was, read and unread alike.

- **Numbers you have blocked in your phone's own settings count too.** A conversation with
  someone you blocked from the Phone app moves to Spam, and says so. Your phone stops their new
  texts before Echo ever sees them, so unblocking them happens there, not in Echo.

- **Deleting can be taken back.** Delete a message or a whole conversation and Echo offers
  **Undo** for ten seconds. After that it waits in **Recently deleted**, at the bottom of your
  inbox, for 30 days, and you can put it back exactly as it was, down to a reply you had
  half-typed. It is locked with your passcode like everything else.

- **Mute a conversation.** Its texts still arrive in your inbox, without a sound or a
  notification.

- **Archive a conversation.** It leaves your inbox for **Archived**, near the bottom of the
  list, and still turns up in search. A new text brings it back, unless you have muted it too.

- **Let old messages go on their own.** Settings has **Auto-delete old messages**: after 30
  days, after a year, or never, which is how it starts. A conversation can have its own setting,
  from the menu inside it. What goes waits in Recently deleted first. Pinned conversations,
  conversations with a draft or a scheduled message, and texts you haven't read are left alone. This setting is not part
  of a backup.

- **Send a text later.** Write it, tap the clock above the message box, and pick a time. It waits
  in the conversation, outlined, where you can change the time, edit it, send it straight away or
  call it off. It goes even while Echo is locked, and restarting your phone doesn't lose it. Expect
  it within about ten minutes of the time you picked, or up to an hour if your phone has been lying
  idle. If your phone was off and more than six hours have passed, Echo asks before sending. To be
  readable at that moment, a waiting text is protected by your phone's own encryption and not by
  your Echo passcode, like a draft. Scheduled texts are not part of a backup.

- **Search inside a conversation.** It's in the menu at the top, and the arrows step from one match
  to the next.

- **Conversations open where you left off.** If there are messages you haven't seen, Echo opens on
  the first of them. When you scroll up, a button takes you back to the newest, and a new text no
  longer pulls you away from what you are reading.

- **Forward messages, and see their details.** Hold a message to pass it on, or to see exactly when
  it was sent and delivered, how many texts it took and which SIM it used.

- **See only what you haven't read.** Tap **Unread** under the search box in your inbox.

- **React to a message.** Hold a message someone sent you and pick a reaction. A text message
  can't carry one, so they get a short text instead, such as *Liked "See you at 8"*, and it costs
  what one text costs. In Echo it shows as a badge on the message. Reactions that iPhones and
  Google Messages send you as texts show as badges too. If Echo can't tell which message one is
  about, you see the text as it arrived. If two messages say the same thing, the badge goes on the
  newer one.

- **Star a message** to find it again. Hold it and choose **Star**; all of them are under
  **Starred** in your inbox. Only you can see them, and auto-delete leaves them alone.

- **Swipe a conversation** left to archive it, or right to mark it read or unread.

- **Choose how Echo looks.** Settings has light, dark or the same as your phone, and four sizes for
  messages.

- **Save a conversation as text**, from the menu inside it. The file isn't encrypted, and Echo says
  so first.

- **Lock Echo from your quick settings.** Add the **Lock Echo** tile and it is one tap away.

- **Echo gives back a permission.** It needs to read the texts already on your phone once, to bring
  them in. After that, on Android 13 and later, it asks your phone to take that permission back.
  Some phones keep it for the default SMS app all the same. Importing again asks for it again.

- **Add someone to your contacts** from the menu inside their conversation.

- **Better with a screen reader.** Codes, links and numbers in a message can be copied by name, and
  the passcode screen says how many digits you have entered.

- **The newest message stays in view when the keyboard opens.** It used to slide behind it.

- **A new look, in glass.** Panes you can see through lie over a slow, soft light, in dark and
  in light. In a conversation the light takes the colour of the person you are talking to. If
  your phone is set to remove animations, it stays still. The glass needs Android 12; on older
  phones the panels are solid.

- **Pinned conversations are circles along the top of the inbox**, with a ring when there is
  something new. Everything else is under **Today** and **Earlier**.

- **Chats, Contacts and Vault are a tap apart**, in a bar at the bottom. Vault only appears there
  if you have it installed, and it still opens with its own passcode.

- **Conversations show the day**, and common emoji are one tap from the message box.

- **Your blocks are part of your backups**, and so is what you have muted and archived.
  Restoring one brings your blocked numbers back with everything else, so Spam does not spill
  into your inbox on a new phone.

### Changed

- **Everything is easier to read.** Quiet text, names on avatars and the edges of text boxes all
  have more contrast, and small buttons are easier to hit.

- **Unlocking no longer freezes the screen.** On a long history, checking the passcode and
  reading your messages can take a few seconds. Echo now says **Opening…** while it does, and
  keeps receiving texts meanwhile.

### Fixed

- **A text arriving while Echo was locked could lose its notification.** The text was kept and
  was there when you unlocked, but nothing told you it had come.

### Privacy (unchanged)

- No INTERNET permission, no Google services, no analytics, no cloud, no accounts.
- **No new permissions.** Your SMS app may read the phone's blocklist without asking, and Echo
  only reads it. It is never copied into Echo's storage.

### Worth being plain about

- **Deleted no longer means gone at once.** If you need something gone now, open **Recently
  deleted** and choose **Delete now** or **Empty**. What is waiting there is never written to a
  backup, and it goes for good the first time you open Echo after its 30 days are up.

- **Blocking in Echo does not add the number to your phone's own blocklist.** That list makes
  texts disappear before any app sees them, which is the opposite of keeping them. So a number
  blocked in Echo can still call you.
- **Picture messages from a blocked number still show a notice.** Echo cannot keep picture
  messages yet, and the notice is the only sign one arrived; hiding it would lose the message.

---

## v1.14-echo — unreleased

Your passcode used to decide whether the app opened. It did not touch the messages: those were
encrypted under a key the phone handed over to anything asking on Echo's behalf, whether or not
anyone had typed six digits. This release makes the passcode the key.

### New

- **Your messages are now locked with your passcode, not just hidden behind it.** Echo unwraps
  the key from your PIN when you unlock, and forgets it again the moment it locks. While Echo
  is locked, the conversations on your phone are unreadable — not by another app, not by
  someone who has taken the phone, not by Echo itself.

  This happens once, the first time you enter your passcode on this version. Nothing is
  re-encrypted and no message is rewritten — only the key is put behind your PIN, so the
  change takes an instant however many messages you have. The old key is deleted only after
  the new arrangement has been checked; if anything goes wrong, Echo carries on as it was.

- **Texts that arrive while Echo is locked are kept, not lost.** With the key put away, there
  is nothing to write a message with — so an arriving text is sealed into a queue that a
  locked Echo can add to and cannot read back, and is filed into your conversations the next
  time you unlock. Replies you send from the notification, "Mark as read", and delivery reports
  all wait in the same queue and land in the right order.

  The notification is unchanged from your side. Three texts arriving while your phone is in
  your pocket still make one notification holding all three.

- **Fingerprint unlock still opens your messages.** Your key is kept a second time under a
  fingerprint-protected key that the phone's secure hardware will not release without you. Add
  a new fingerprint and that copy is destroyed by the phone itself — Echo notices and asks for
  your passcode.

### Changed

- **Changing your passcode is instant and cannot lose anything.** It re-locks the key, not the
  messages. If the new passcode can't be put in place for any reason, Echo says so and your
  old one still works.

- **A damaged locker now says so.** If the record of your passcode were ever corrupted, older
  builds either crashed on the passcode screen or told you the right passcode was wrong,
  forever. That whole class of failure is gone — there is no separate record of your passcode
  any more, because your messages opening *is* the check.

- **Importing your existing texts no longer stops at 2 000.** Echo used to read the first
  2 000 messages out of the phone's own SMS log and quietly abandon the rest — on a phone with
  8 375 texts on it, that is six thousand messages that looked as though they had simply never
  existed. It now takes all of them. If you imported before, running Settings ▸ **Import
  existing texts** again picks up what was left behind; messages already here are skipped
  rather than duplicated.

- **Echo writes far less to your phone.** Every arriving text, every delivery report and every
  conversation you opened used to re-encrypt and rewrite *every message on the phone* — about
  a megabyte, to record twenty bytes. Each conversation is now stored on its own, so a text
  arriving costs the size of that one thread. You will notice it as an app that stays quick
  as the archive grows, and a phone whose storage is not rewritten wholesale every time
  somebody texts you.

  Your messages move to the new form once, the first time you open this version. Nothing is
  thrown away until the new copy has been read back and checked, so an interrupted upgrade —
  a flat battery halfway through — costs nothing but a second attempt on the next launch.

- **Nothing here is stored by somebody else's unfinished library any more.** Your contacts,
  pinned threads, drafts, quick replies and the key to your messages used to sit inside a
  Google storage library that never left alpha and is no longer maintained. They now use the
  same encryption Echo already wrote for your conversations — the one with the tests. Same
  strength, same hardware-backed key, one less thing that can stop being fixed.

  This is another one-time move on first launch, arranged the same way: the old copy is deleted
  only after the new one has been read back and checked, entry by entry. If anything fails,
  Echo carries on with the old one and tries again next time.

- **The app is a fifth of the size, and much less legible to anyone pulling it apart.** 12.8 MB
  down to 2.5 MB. Everything unused is stripped out and the rest is renamed, so an APK lifted
  off the phone no longer reads like a labelled diagram of how the locker and the archive work.
  That is not what keeps your messages safe — the encryption is — but there was no reason to
  hand it over.

- **Locking no longer throws away what you were typing.** If Echo locked while a message was
  half-written, the text was gone when you came back — and with auto-lock on *Immediately*,
  the default, stepping out to another app for a moment was enough. It now waits where you
  left it: in the conversation, or on the New Message screen with its recipients still filled
  in.

- **Dark mode looks right from the first frame.** The clock and battery at the top of the
  screen were drawn black on Echo's black background, so they all but disappeared, and opening
  Echo in dark mode flashed white before anything else appeared. Both now follow your phone's
  setting, including when you switch it with Echo open.

### Privacy (unchanged)

- No INTERNET permission, no Google services, no analytics, no cloud, no accounts.
- **No new permissions.** Everything above is a change to how Echo stores what it already had.
- Conversation files are named after a one-way hash of the number, salted per install, so a
  listing of Echo's storage is not a list of everyone you have texted. That salt is now kept
  with your key, so it is behind your passcode too.

### Worth being plain about

- **A six-digit passcode is a million guesses.** Echo makes each one slow, and the key can't be
  taken off the phone to be attacked on a faster machine. But if someone has full control of
  your unlocked phone's operating system, six digits is what stands between them and your
  messages. A longer passcode would be better and is not something Echo offers yet.
- Your contacts, pinned threads, quick replies and unsent drafts are still protected by the
  phone's own key store rather than by your passcode. They cannot be read off a copy of Echo's
  storage; they are just not behind the PIN the way your messages now are.

---

## v1.13-echo — unreleased

Until now, the messages in Echo had exactly one copy. Backups are off, nothing is written to
the phone's own SMS log, and there was no way to get anything out — so a lost phone meant a
lost history. This release opens the one door that was missing.

The other half of it is about sending being honest. *Sent* only ever meant a message left
your phone; now Echo can tell you it arrived, tell you plainly when it didn't, and let you
try again.

And texts stop going missing on the way to you. Three messages arriving together used to
leave one notification showing the last of them, and the first two were gone before you ever
saw them.

### New

- **Encrypted backup.** Settings ▸ Backup ▸ **Export encrypted backup** writes your messages,
  contacts, pinned threads, quick replies and unsent drafts into a single file, encrypted
  under a passphrase you choose. You pick where it goes — Echo asks for no storage permission
  and only ever gets to write the one file you point it at.

  - **The backup passphrase is not your Echo passcode.** A six-digit PIN is fine on a phone
    that slows down guesses; it is no protection at all on a file someone can copy and attack
    for as long as they like. So a backup gets its own longer secret — at least 8 characters.
  - **Nothing can open the file without it.** Not you, not Echo. Write it down somewhere safe.
  - **Your passcode is never put in the backup.** A phone you restore onto keeps its own
    locker; there is no reason for the old one to travel, and good reason for it not to.

- **Restore, without losing anything.** Settings ▸ Backup ▸ **Restore from backup** merges a
  file back into this phone. It is a merge, never a replacement:

  - **Nothing on the phone is deleted.** Messages you already have are skipped rather than
    duplicated, so restoring the same file twice changes nothing the second time.
  - **A half-written reply is left alone.** A draft waiting in a composer is newer than one
    in a file, so the file never overwrites it.
  - **You see what's in the file before anything is written** — when it was made, how many
    messages and contacts it holds, and which version of Echo wrote it. Echo checks the file
    is a readable backup *before* asking for the passphrase, so a wrong file costs you
    nothing but a tap.
  - Afterwards it tells you exactly what it did: what came back, and what was already here.

- **Your keyboard no longer learns from Echo.** Echo has no network access, but the keyboard
  drawing on top of it is a different app that does — and by default it studies everything you
  type, building a personal dictionary that Gboard and SwiftKey both sync to an account. Echo
  now tells the keyboard not to, everywhere in the app. Most keyboards show a small "incognito"
  mark while you type. (A keyboard is free to ignore the request; the major ones honour it.)

- **Tapping a phone number now opens Echo properly.** Choosing Echo for a number on a web page,
  or sharing text to it, opens a composer already filled in — with the recipient, the message,
  or both. Until now it simply opened the inbox and threw away what you'd tapped.

- **See what a long message will really cost.** As a message approaches the limit the composer
  shows how much room is left and how many texts it will actually be sent as. Worth watching
  for the reason it exists: **a single emoji cuts the limit from 160 characters to 70**, so a
  message that looks like one text can quietly become three.

- **You can see when a message actually arrived.** A text you send now says *Delivered*
  once the other phone has acknowledged it — not just *Sent*, which only ever meant it left
  your phone. This comes from the network's own delivery report, so it is the other handset
  saying so rather than Echo guessing. Not every carrier returns one; when yours doesn't, a
  message simply stays at *Sent* as before.

- **A message that didn't go says so, and can be sent again.** *Failed* is now *Not
  delivered*, and underneath it Echo offers **Tap to send again**. The same thing is in the
  long-press menu as **Send again**, and it appears only on a message that really didn't
  go — never on one that did. Sending it again reuses the same message rather than adding a
  second copy to the conversation, so a retry doesn't clutter the thread.

- **Replies go out on the SIM the conversation came in on.** On a phone with two SIMs,
  answering on the wrong one reaches the other person from a number they don't recognise and
  bills the wrong plan. Echo now notices which line a text arrived on and answers on it —
  including from the notification shade. It costs no new permission: asking Android which
  SIMs the phone has would need one, but the message Echo was just handed already says which
  line it came down, and that is all this needs.

- **Copied text clears itself.** A code or message you copy is removed from the clipboard after
  a minute, so it isn't left sitting there for the next app you open. Note the limit: Android
  only lets the app you're *currently in* touch the clipboard, so if you copy a code and switch
  straight to another app, Echo can't clear it until you come back.

- **Several texts in a row all show up.** A notification used to hold one message, so if
  someone sent you three, only the third was ever on screen — the first two arrived and
  vanished. Now they stack: one notification for that person, with everything you haven't
  read in it. Messages you *have* read are never put back on your screen.

- **One line for everything waiting.** When more than one conversation has something unread,
  the notifications gather under a single line — *"4 new messages · Across 2 conversations"* —
  that opens Echo when you tap it.

- **Copy a one-time code without unlocking.** When a text arrives with a code in it, the
  notification offers **Copy 483920** — the code itself, on the button. Tap it and the code is
  on the clipboard, with Echo still closed and the phone still locked, ready to paste into
  whatever asked for it. This is here to make up for something Echo takes away: because it
  keeps nothing in the phone's own SMS log, the keyboard's "paste your code" suggestion can no
  longer find one. The message stays unread — copying a code isn't reading the text.

  Echo offers this only when there is no doubt which number is meant. A message with two
  code-shaped numbers in it gets no button, and long numbers — phone numbers, reference
  numbers — are never mistaken for codes.

- **Picture messages say they arrived.** Echo can't open a picture message yet. Until now that
  meant it simply never happened: it was delivered to Echo, dropped, and you were never told.
  Now you get *"Picture message from …"* with the sender's name, so you know to ask them.
  Nothing is downloaded — the notice is built from the header the carrier already delivered.

### Privacy (unchanged)

- No INTERNET permission, no Google services, no analytics, no cloud, no accounts. The backup
  goes exactly where you put it and nowhere else.
- **No new permissions, for any of this.** The file is written through Android's own document
  picker, which hands Echo access to that single file and nothing more. Delivery reports come
  back from the radio. Answering on the right SIM uses the line named on the message that
  arrived — Echo still cannot ask the phone what SIMs it has, and does not want to. And the
  picture-message notice reads only the header the carrier has already handed over: nothing is
  fetched, because there is nothing Echo could fetch it with.

---

## v1.12-echo — 2026-08-15

Everything in this release is about getting text *out* of a thread — codes, links and whole
messages — plus never losing a half-written reply.

### New

- **Copy any message.** Long-press a bubble for a message sheet: **Copy message**, copy a code
  or link out of it, start a selection, or delete. **Double-tap a bubble** copies the whole
  message on the spot.

- **Codes, links and numbers are picked out for you.** Any unbroken run of **4+ digits** (one-time
  codes, order and account numbers, phone numbers — spaced or punctuated), any **link** and any
  **email address** is underlined inside the bubble. Dates are left alone: "15-08-26" carries six
  digits but no four-digit run, so it is never offered as a code. **Double-tap one to copy just that run**, not the
  whole message. Each one also gets its own row in the long-press sheet.

- **Select several messages at once.** Long-press → **Select messages** (or the ⋮ menu) puts the
  thread in selection mode: tap to add or remove bubbles, then **copy them all in one go** — or
  delete them together. Back or ✕ leaves the selection.

- **Drafts, per conversation.** Text typed but not sent is kept for that thread and is waiting in
  the composer when you come back. The inbox shows it as a blue **"Draft:"** preview on the row.
  Drafts are stored **encrypted like everything else** — a half-written message is as private as
  a sent one — and are dropped when the message is sent or the thread is deleted.

- **Slide the thread to see every timestamp.** Drag the conversation sideways — either direction —
  and each message's own time slides in from the gutter, Instagram-style, then settles back when
  you let go. No more counting bubbles up from the one stamp at the end of a run.

### Privacy

- Clipboard copies are flagged **sensitive**, so Android 13+ shows no preview of the copied text
  in its clipboard toast. Echo confirms the copy itself instead.
- No INTERNET permission, no Google services, no analytics, no cloud, no accounts.

---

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
