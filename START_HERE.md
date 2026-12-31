# START HERE — opening PocketScan in Android Studio

Zero prior Android Studio knowledge assumed. Follow this top to bottom.
Total time: **20–40 minutes**, most of it waiting for downloads.

---

## First, a 30-second mental model

Android Studio is just a big editor with four things you need to care about:

| Where | What it is |
|---|---|
| **Top-right: ▶ green triangle** | Runs the app on a phone/emulator |
| **Bottom bar: "Build" / "Sync" tabs** | Where progress and errors appear. **This is where you look when something fails.** |
| **Left sidebar: project tree** | The files I wrote (`app/src/main/java/…`) |
| **A progress bar at the bottom-right** | Anytime it's spinning, the computer is working — **wait, don't click anything** |

Two words you'll see constantly:

* **Gradle** — the build system. It downloads the libraries the app needs and turns code into an installable app. The *first* run downloads ~1–2 GB. This is normal and slow.
* **Sync** — Gradle reading my `build.gradle.kts` files and setting everything up.

---

## Step 0 — Get the project folder on your computer

1. In this chat, download **`pocketscan.zip`** from the workspace file list.
2. Unzip it. You should end up with a folder named **`pocketscan`** that directly contains:
   `settings.gradle.kts`, `build.gradle.kts`, `gradle.properties`, and an `app` folder.
3. Put it somewhere simple, e.g.
   * Windows: `C:\Users\<you>\AndroidStudioProjects\pocketscan`
   * Mac: `/Users/<you>/AndroidStudioProjects/pocketscan`

⚠️ If you unzip and see `pocketscan/pocketscan/…`, go one level deeper — open the inner one.

---

## Step 1 — Open the project

You're on Android Studio's welcome screen (the one with "New Project", "Open", "Get from VCS").

1. Click **Open** — *not* "New Project". A file picker appears.
2. Navigate to and **select the `pocketscan` folder itself** (single click), then press **Open** / **OK**.
3. Android Studio asks **"Trust and Open Project?"** → click **Trust Project**.

> Why "Open" and not "New Project": "New Project" starts a blank app. I already made the project — you're opening an existing one.

The window will load and immediately start **"Gradle Sync"**.

---

## Step 2 — The first sync (the slow part)

Bottom of the screen shows something like *"Gradle: Downloading…"* or a progress bar.

**Wait. Do not click around.** On a home connection this takes **5–20 minutes**.

Things that may pop up — all normal, click as noted:

| Popup | What to do |
|---|---|
| "Android SDK is missing / Install missing components" | **Install** (or "Accept"). It downloads platform 35 + build tools. |
| A licence dialog with several "Accept" checkboxes | Tick all / **Accept** |
| "Gradle JDK is not configured" or "unsupported Java" | Settings → Build, Execution, Deployment → Build Tools → Gradle → **Gradle JDK = 17 or 21 (Embedded)** |
| "Plugin update available" | Ignore for now |
| "This project uses AGP 8.6.1 which requires a newer Android Studio" | You need Android Studio **Ladybug (2024.2) or newer** → **Help → Check for Updates**, update, reopen. Or tell me — I'll downgrade the versions to match yours. |

✅ **You're done with this step when** the bottom bar stops spinning and the left tree shows
`app → java → com.pocketscan.app → …` without any red text.

If there's red text, see **Troubleshooting** at the bottom.

---

## Step 3 — Get a phone to run it on

Do **one** of these.

### Option A — your real Android phone (recommended 👍)

Cameras, torch and auto-capture all work properly here.

1. On the phone: **Settings → About phone → tap "Build number" 7 times** → "You are now a developer".
2. **Settings → System → Developer options → enable "USB debugging"**.
3. Plug the phone into the computer with a **data** USB cable (some cables are charge-only).
4. On the phone tap **Allow USB debugging** → **Allow**.
5. Back in Android Studio, the device dropdown (top bar, left of ▶) should list your phone.

> PocketScan needs Android 7.0 (API 24) or newer and Google Play services (for ML Kit OCR). Basically any phone from the last ~6 years.

### Option B — emulator (no phone needed)

1. Right sidebar → **Device Manager** (or **More Actions → Virtual Device Manager** on the welcome screen).
2. **+ Create Virtual Device** → pick **Pixel 7** → Next.
3. Choose a system image with a download arrow next to it, e.g. **API 35 (Google Play)** → download → Next → Finish.
4. Start it from the ▶ in Device Manager.

⚠️ Emulator caveat: its camera shows a fake animated room. The **auto edge detection and auto-shutter will behave badly**. Import from gallery instead, or use a real phone.

---

> **You may not even need Android Studio to try the app:** the signed APK is published at
> **https://github.com/mwaqas3341-aeo/Pocket-Scanner/releases/latest** — download it on your
> phone and install. Use Android Studio when you want to change the code.

---

## Step 4 — Run it

1. Pick your device in the dropdown at the top (left of the ▶ button).
2. Click the **green ▶ Run 'app'**.

First build takes **3–8 minutes** (it compiles my ~40 Kotlin files). The app installs and opens by itself.

**What you should see:** a mostly empty screen titled **PocketScan**, "Scan · crop · OCR", a search icon top-right, and a blue **Scan** button bottom-right.

---

## Step 5 — Test it without a camera (2 minutes)

Fastest way to prove the whole pipeline works:

1. Tap **Scan → Gallery**.
2. Pick any photo of a document/paper/receipt (screenshot something if you need to).
3. It imports and opens the document screen with page 1.
4. Tap the page → the **Crop & Filter** screen:
   * **Crop** tab: drag the four white corner handles onto the page corners.
   * **Filter** tab: try **B&W** and **Magic**.
   * Tap **Save** (top-right). Save takes a second — it's re-rendering at full resolution.
5. Back on the document screen, tap **Text** (bottom-right) → the OCR screen runs and shows
   the extracted text. If it's blank, the photo had no readable text — try a real page.

Now the camera path: **Scan → Camera** → allow the camera → point at a page → tap the shutter
→ **Done**. On a real phone, tap the ✨ icon to turn on **auto-capture** and just hold steady
over each page.

---

## Step 6 — Prove the "searchable" part really works

**Searchable PDF:**
1. In a document, tap **PDF**. Pick where to send it (Gmail, Files, Drive…).
2. Open the PDF. It looks like an image — now press **Ctrl+F** (or the magnifier) and search a
   word you saw in the OCR text. It will be found and highlighted. That's the invisible text layer.

**Searchable JPG:**
1. Document → **⋮ menu → Images + text (JPG)**.
2. Save to Drive or Files. Each page arrives as `name_p01.jpg` with the text in its metadata,
   plus `name_p01.txt`.

**Search inside the app:**
1. Go back to the library, tap the 🔍 icon, type a word that appeared in any page.
2. You'll get a **"Pages containing 'word'"** section listing the exact page and document.

**Update without keeping the app open:**
1. When the "update available" popup appears, tap **Update now**. Allow notifications if Android
   asks — the download shows its progress there.
2. Close PocketScan, lock the phone, keep using other apps. The download continues.
3. When it finishes, a notification says **"PocketScan x.y.z is ready to install"** — tap it and
   confirm the install. If you'd rather do it later, open the app → **⋮ → Check for updates**:
   the popup now shows an **Install** button instead of downloading again.

**Save a scan into the phone's gallery:**
1. Open a scan → **⋮** → **Save pages to gallery (JPG)**.
2. Pick **Good / Best / Excellent** and confirm. The pages appear in Photos under
   **Pictures/PocketScan** (on Android 10+ no permission is asked; on 7–9 allow storage once).

**Share several scans at the same time:**
1. In the library, **press and hold** a scan — it becomes selected and a bar appears at the
   bottom. Tap other scans to add them (top bar has Select all).
2. Tap **Share**, choose the file size (**Good** = smallest, **Excellent** = sharpest), and the
   share sheet gets one PDF per scan. **Gallery** saves them as JPGs instead, **Delete** removes
   them.

**Add your signature (or a stamp) to a page:**
1. Open a scan → **⋮** → **Stamp or signature** → pick the page.
2. Tap **Add signature** (or **Add stamp**) → **From gallery** / **Take photo**. Photograph the
   signature on plain paper, in good light. The paper disappears and only the ink remains; the
   mark is saved under the strip at the bottom, so from now on it is one tap away on any page.
3. Drag it into place, pinch to resize/rotate (the small buttons do the same in steps), then tap
   the tick. The mark is baked into the page image; long-press a saved mark to delete it.

**Fix a word OCR got wrong (and prove the document really changed):**
1. Document screen → **Text** (the OCR button). Each page has its own text box.
2. Tap into the box, correct a word — e.g. change `1O,000` to `10,000`. Pause for a second;
   the subtitle under the title flips from *Unsaved changes* to *Text saved* on its own, and
   the tick in the toolbar does the same thing by hand.
3. Go back, then search the library for the **corrected** word — it is found. Search for the
   old misread spelling — it is gone. That is the edit reaching the document, not just the screen.
4. Export the PDF again and Ctrl+F the corrected word: still found (edited pages put their text
   into the PDF as invisible lines).

---

## Troubleshooting — the errors you're most likely to hit

Open the **Build** tab at the bottom and look at the **first** error line, not the last.

| What you see | What it means | Fix |
|---|---|---|
| `SDK location not found` | Android Studio doesn't know where the SDK is | It normally creates `local.properties` itself. File → Sync Project with Gradle Files again. |
| `Unsupported class file major version` / `requires Java 17` | Wrong JDK | Settings → Build Tools → Gradle → **Gradle JDK: 17 or 21** → Apply → Sync |
| `Could not find com.android.tools.build:gradle:8.6.1` | No internet / proxy at first sync | Connect and **File → Sync Project with Gradle Files** |
| `Failed to resolve: androidx.compose…` | Partial download | **File → Sync Project with Gradle Files**, or Build → Clean Project then Build → Rebuild |
| `error: unresolved reference: …` in a `.kt` file | A local edit broke something (CI is green, so the code as pushed does compile) | **Send me the error line + the file name.** Most of these are one-line fixes. |
| App installs but crashes on open | Runtime problem | Bottom panel → **Logcat** → filter by `pocketscan` → send me the red `FATAL EXCEPTION` block |
| Gradle sync stuck at 0% for 15+ min | Slow network or a blocked download | Check internet; File → Invalidate Caches → Restart |
| Emulator: "HAXM / hypervisor not installed" | Virtualisation off | BIOS → enable VT-x/SVM, or just use a real phone |
| **No "update available" popup in the installed app** | The app either couldn't reach GitHub or you're already current | Open the app → **library ⋮ → Check for updates**. From v1.2.1 it always answers in a dialog: read the `api.github.com` and `github.com` lines. `HTTP -1` = that host was unreachable from your network (try mobile data instead of Wi‑Fi, or the reverse); `HTTP 200 → tag vX` = it worked and the version it found is listed. Tap **Copy** to paste the result to me. |

---

## The three tabs (v1.6.0 and later)

The bottom of the screen has **Home · Tools · Profile**. Nothing is hidden behind a menu.

**Home** is where you scan:

1. Tap the big **Scan** card (or the round **Scan** button at the bottom right).
2. A sheet asks what you want:
   * **Camera · single page** — the camera takes **one** photo, then jumps straight to the crop screen with the page already bordered. Best for a receipt or one sheet.
   * **Camera · batch** — the camera stays open. Shoot as many pages as you like; the strip at the bottom shows them, tap the × to drop one, then **Done**. You then crop them one by one, and the editor walks you through them automatically.
   * **Gallery · one image** / **Gallery · several images** — same two choices for photos you already have.
   * **PDF file** — pull pages out of a PDF.
3. Under **Tools** on Home there is a strip of the tools you use most; the whole set is in the **Tools** tab.

**Tools** — every tile works, there are no placeholders:

| Tile | What it does |
|---|---|
| Signature / Stamp | Pick the page from a thumbnail grid, then place your saved mark |
| **Logo** | Keep your logo once, then put it in **any corner of every page** of a scan. Add it from your gallery, choose whether to cut the background out, pick the corner and the size, watch the preview, then apply |
| Add text | Pick the page, then **tap where the text goes**: choose from 14 fonts, 8 ink colours, size, bold, italic |
| Erase | Brush over what should disappear — it is filled with the paper colour, not white paint |
| Watermark | Tiled or single text, any colour, adjustable transparency |
| Remove watermark | The same brush with a bigger radius, for taking a mark off |
| Merge files | Tick scans in the order you want them joined, name the result, keep or replace the originals |
| Extract PDF pages | Pick a PDF, tick the pages, they become a new scan |
| Google Drive | Backup, restore, and **delete a scan from Drive** if the wrong one went up |

**Drive** is the new tab after Home: it lists **every file that has been uploaded**, newest first, with a **small picture of its first page**, its name, date and size. Each row has a pencil (rename) and a bin (delete from Drive). Deleting there never touches the scan on your phone. If nothing is connected yet, the tab offers you the backup settings instead.

**Tap a file to open it.** The pages download and appear full screen — swipe left and right through them. Nothing is decided blind: from that view you can **Rename**, **Restore** (put any scan this phone is missing back) or **Delete**, having seen what is inside. Close with the × at the top right.

## Deleting, folders and reading

**Nothing is deleted straight away any more.** Delete a scan and it goes to the **Trash** (Home → ⋮ → Trash), with an **Undo** button in the snackbar for a few seconds. Trash keeps everything for 30 days; from there you can **Restore** or **Delete for good**, and the bin icon in the top bar empties it. Backups already uploaded stay in Drive — the trash only affects this phone.

**Folders.** Under the scan list there is a strip of folders: **All**, then each folder, then **New folder**. Tap a folder to see only its scans. To file scans, long-press to select them and tap the folder-with-arrow icon in the top bar — or create a folder from that same dialog and put the selected scans straight into it. Deleting a folder never deletes the scans inside it; they simply become unfiled.

**Folders appear in Google Drive too.** The first time a folder is backed up, PocketScan creates a folder with the same name inside the visible **PocketScan** folder in your Drive, and every scan you file there is uploaded into it (or moved into it if you re-file it later). Unfiled scans keep using the hidden app-data area as before. The Drive tab lists both, so nothing disappears when you file it.

**Reading instead of editing.** Tap a page in a document and choose **View full screen**: swipe through the pages, pinch to zoom, double-tap to zoom back out. The pencil in the top bar takes you to the crop editor if you actually want to change something.

**Reordering.** Document → ⋮ → **Reorder pages**: hold a page and drag it; the list reorders live, and **Save order** makes it permanent. Nothing is written until you save, so Cancel is always safe.

**Numbering and splitting.** Tools → **Page numbers** writes "Page 1 of 7" (or "1 / 7", or with today's date) into the footer of every page of a scan — choose left, centre or right, the size, and bold; a small page preview shows exactly where it will sit. Tools → **Extract pages** does the opposite of importing: tick the pages you want in a 3-up grid and they become a new scan, with a switch for "move them out of the original" if you would rather not keep a copy.

**Page housekeeping.** Each page's ⋮ menu now has **Insert blank page after** (sized like its neighbours, so a double-sided form lines up) and **Duplicate page** (the same image and crop settings under a new id).

**Speed.** Saving a crop now works from a 2600-pixel decode of the original rather than the whole 12-megapixel frame, which is 3–5× less work for the same print quality at A4/300 dpi, and Drive row pictures download two at a time.

**Welcome card.** The first time the app opens, Home shows three lines explaining scanning, Tools and Drive. Press **Got it** and it never comes back.

**Leaving the app mid-export is fine now.** Building a PDF or saving pages to the gallery no longer depends on the screen staying open: switch to WhatsApp while it works and it keeps going. If the app is not on screen you get a quiet progress notification, and when it finishes the notification has a **Share** button that opens the share sheet for the finished file.

**Locking a PDF.** Open a scan → ⋮ → **Protect PDF with a password**. Type the password twice (Show lets you check it), press **Lock and share**, and the file that comes out asks for that password in Acrobat, Drive, Preview or any other reader. The scan inside is unchanged — same pages, same selectable text — and the file is a normal PDF for anyone who has the password. The first time this runs the app is a little heavier (a PDF library is bundled for the encryption); it is a one-off cost.

**Faster exports.** Every time you save a crop, the page's text is recognised in the background while you carry on cropping. By the time you share a searchable PDF, most pages are already done, so the export finishes almost instantly.

**The live border guide.** In the camera, tap the frame icon in the top bar: PocketScan looks for the sheet of paper in front of you and draws its outline on the screen, following the page as you move. It updates a few times a second on purpose — a smooth box would drain the battery, and you only need to know the corners are inside it. Turning it on pauses auto-shutter, because both need the same camera stream.

**ID cards.** Tools → **ID card**: scan the front and the back (as two pages), then pick the scan, tap the front, tap the back and press **Create the card page**. You get one A4 page with both sides centred, in true card proportions with a thin frame — ready to print or send.

**Open books.** Tools → **Split spread**: scan the spread (or several), then press Split. Each photo becomes **two pages**, one per half. If the inner edge of the text is being clipped, raise the **spine overlap** — each half then keeps a few millimetres of the other side. There is a switch to delete the original spreads once the split pages exist.

**Highlighting and marking up.** Tools → **Highlight & marks**, pick a page, then drag: a highlight is a fat translucent swipe, an **arrow** points, a **box** or a **circle** frames something. Choose the colour from the palette and the thickness from the slider; undo works as usual, and nothing is written until you save.

**Filling in a form.** The text tool has four one-tap inserts under the text box — **today's date**, ✓, ✗ and ✓ ✓. Tap where the field is, tap the date, drag the size until it matches the printed text, place it. Repeat for each field; a saved signature can go on top with the signature tool.

**In the camera.** Pinch with two fingers to zoom (a chip shows the zoom and tapping it resets to 1×), tap anywhere on the picture to focus there, and the shutter gives a short vibration so you know a page was taken. The torch is the lightning icon. Everything else — batch mode, auto-shutter, the strip of pages you have taken — works as before.

**Sizes you can see.** When a PDF is exported the message now includes its size ("PDF ready · 1.4 MB"). Good is the smallest, Best is the one to use, Excellent is for printing; the difference between them is real and now measurable.


The little pictures are built once and then cached, so the first visit to the Drive tab may fill in for a few seconds while later visits are instant.

**Profile** shows **which Gmail account** the backups go to (the address, exactly as Google reports it), when the last backup ran, how many scans and pages you have, the space they use, and two extras:

* **Drive files** — jumps to the Drive tab.
* **File naming** — what new scans are called. Choose *date and time* ("Scan 30 Dec 2026, 15:21"), *date only*, or a *numbered series* ("Invoice 001, Invoice 002, …"), type your own word in front, and pick one of three date formats. The card at the top shows the exact name the next scan will get.

Signatures and stamps are backed up with your scans, so a new phone gets them back when you tap **Restore**.

Undo and redo are in the top bar of the page editor (the curved arrows). The tick saves.

**Make the logo automatic:** on the Logo screen, after choosing your logo, corner and size, turn on **"Add it automatically to every new scan"**. From then on every page gets that logo in that corner the moment its crop is saved — capture, crop, and it is already there, so a batch of pages needs no extra taps. The switch says exactly what was saved ("Top right · 22% of the page width"), it stays set after you close the app or restart the phone, and it travels to Drive too, so a new phone picks it up when you restore. Turn the switch off to go back to adding logos by hand.

One thing to know: it is applied when the page is **finished** (the crop is saved), not when the shutter fires — cropping rewrites the page image, so a logo added earlier would be erased by it. Pages you never crop stay without one.

**About logos and backgrounds:** when you add a logo, the switch **"Remove the background when adding"** is on by default — the paper, desk or wall behind it is cut away, leaving just the artwork. The original picture is kept on the phone, so the card under your logos always offers **Remove background again** if the first cut was not quite right. That works after you have already used the logo; the pages you already stamped keep the old version, so apply it again to update them. Logos are backed up to Drive with your signatures and stamps, so a new phone gets them back when you tap **Restore**.

---

**Your text edits now stay.** Typing text on a page, or correcting the extracted text, used to
be fragile: leaving the page editor with the back arrow threw the marks away, and a re-crop,
stamp or logo could wipe a correction and let OCR fill the page in again. All of that is fixed —
the editor saves itself when you leave, corrections are marked as yours so nothing overwrites
them, and deleting a page's text keeps it deleted. **Read again** still replaces everything, but
now it asks first.

**Table to Sheets.** A photographed invoice, price list or timetable can become a spreadsheet:
Tools → **Table to Sheets** (or a scan's ⋮ menu). The app shows a preview of the first rows so
you can see whether it grouped the columns sensibly, then creates the sheet in the PocketScan
folder of your Drive. It uses the Drive permission you already granted, so there is no second
sign-in. If your account refuses the conversion the file goes up as `.csv` and opens straight
into Sheets with one tap.

**Theme.** Profile → **Theme** now has follow-the-phone, always light and always dark.

---

**The app got much smaller.** The download used to be 62.5 MB. Nearly all of that was not your
app: it was Google's text-recognition engine (37 MB), x86 libraries for emulators (21 MB), and
code that had never been shrunk (58 MB before shrinking). The engine now comes from Google Play
services, so the APK is a fraction of the size and every future update is too.

**Nothing asks you to download anything.** The text reader fetches itself once, in the
background, **on Wi-Fi only** — it will not touch your mobile data. New app versions do the same:
they download themselves on Wi-Fi, resume if interrupted, and you get one notification when the
update is ready to install. You can keep scanning (or close the app) while it happens.

**If text search says it is not ready yet,** that is the one-time model download still on its
way. Wait for Wi-Fi; no action needed.

---

**Updates are now your choice.** Profile → **Updates** has three switches: check for new versions,
download them in the background (Wi-Fi only), and use mobile data. The last one is off and asks
before it changes, because it can spend your data — the dialog tells you an update is about 8 MB.
Turn the check off and nothing is downloaded at all.

**Telling people about the app.** Profile → **Share app** brings up your share sheet with a
ready-written message and the releases link.

**Testing it properly.** The download now includes **`TESTING.md`** — every feature, one at a
time, with what should happen, plus a 🔥 list of 27 quick smoke tests. `TESTING-MANIFEST.json` is
the same list in a form a developer can tick off and hand back. Start with the 🔥 ones.

---

## How to ask me for help (so I can fix it in one shot)

Paste **three things**:

1. The **file name** the error mentions (e.g. `CropFilterScreen.kt`).
2. The **first error line and the 3–5 lines under it** from the Build tab.
3. Which step you were on (sync? build? run? crash?).

Screenshots of the Build/Logcat panel work too — the text is what matters.

---

## After it runs — what we can do next

1. Sign the app and build a real release `.aab` for the Play Store.
2. Native one-tap **Google Drive backup** (needs an OAuth client ID from your Google Cloud project — a 10-minute job I'll walk you through).
3. Urdu OCR via Google Cloud Vision or Tesseract (ML Kit's Latin model can't read Urdu script).
4. A learned page-detection model for messy backgrounds.

Say the word and we'll do them one at a time.
