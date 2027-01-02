# PocketScan — test plan

**Version under test:** 1.26.0 (versionCode 41)
**APK:** https://github.com/mwaqas3341-aeo/Pocket-Scanner/releases/latest
**Machine-readable index:** [`TESTING-MANIFEST.json`](TESTING-MANIFEST.json)
**Time needed:** about 45 minutes for the whole list, or 10 minutes for the "smoke" tests (marked 🔥).

## How to run this

1. Install the APK. Android will ask once to allow installing from your browser/Files app.
2. Work down the list. Every test is **steps → what should happen**. If what you see differs,
   that test **fails**.
3. Record the result in the manifest (or just tell the developer): test id, ✅/❌, phone model,
   Android version, and one sentence of what happened instead.
4. Do the 🔥 tests first. If any of them fail, stop and report — nothing else is worth testing yet.

**What to report when something fails**

```
Test:        C-04 (crop corners follow the page)
Phone:       Samsung A52, Android 13
Expected:    all four corners land on the paper edge
Actual:      bottom-left corner sits inside the page, ~2 cm short
Screenshot:  (optional) build/Logcat text if you have it
```

**Two behaviours that are on purpose, not bugs**

* Text you add **before** re-cropping a page disappears with the old crop. Add text after cropping.
* The first time text recognition is used, the model may still be downloading (Wi-Fi, once, in the
  background). The Extract-text screen says so. It is not a failure.

---

## A. Install, first run, updates

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| A-01 | 🔥 | Install | Install the APK on a real phone | App opens to Home with four bottom tabs: Home, Drive, Tools, Profile |
| A-02 | 🔥 | First-run card | Fresh install, open Home | An introduction card appears once; "Got it" dismisses it for good (relaunch to confirm it stays gone) |
| A-03 |  | Version | Profile → bottom of screen | "PocketScan v1.26.0" |
| A-04 | 🔥 | Update check (manual) | Profile → **Check now** | A message: either "you are on the latest version" or a newer version with a size |
| A-05 |  | Auto-check switch | Profile → Updates → turn **Check for new versions** off, relaunch | No automatic check happens; **Check now** still works |
| A-06 |  | Auto-download on Wi-Fi | With checking and downloading on, and on Wi-Fi, wait for a release | A download starts by itself; one "ready to install" notification appears — no repeated prompts |
| A-07 | 🔥 | Mobile-data consent | Profile → Updates → turn **Use mobile data** on | A dialog explains the ~8 MB cost first; cancelling leaves it off and it must stay off after relaunch |
| A-08 |  | Mobile data really off | Wi-Fi off, mobile data on, **Use mobile data** off, trigger an update | The dialog says it is **waiting for Wi-Fi**; nothing is downloaded and no mobile data is spent |
| A-10 | 🔥 | Mobile data actually starts it | With that download still waiting, tap **Use mobile data (about 8 MB)** in the dialog (or Profile → Updates → the switch) | The download **starts immediately on mobile data** — no Wi-Fi needed, no relaunch. This was the bug |
| A-11 |  | Consent sticks | After A-10, kill the app and reopen Profile → Updates | **Use mobile data** is still on |
| A-12 |  | Wi-Fi only again | Turn **Use mobile data** off, then trigger an update on mobile data | It waits for Wi-Fi again — the answer is respected in both directions |
| A-09 |  | Share the app | Profile → **Share app** | Share sheet opens with a message and the releases link |

## B. Capture and crop

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| B-01 | 🔥 | Scan asks one question | Home → **Scan** | A short sheet with exactly **two** options: **Single page** and **Batch**. No gallery, no PDF, no five-row list |
| B-02 | 🔥 | Single page | Choose **Single page**, shoot one photo | Straight to the crop editor; **no** second shot is requested |
| B-03 |  | Batch | Choose **Batch**, shoot 3 pages | Camera stays open; each shot is added; the crop editor then walks the pages one at a time |
| B-04 | 🔥 | Border guide, on by default | Just open the camera, point at a sheet on a desk | Before anything is found: a corner-bracket aiming frame. Once paper is visible: a blue outline sitting **on** the paper, not offset from it |
| B-11 |  | Switch mode inside the camera | In the viewfinder tap **Single page**, then **Batch** | The highlight moves and the shutter behaviour changes; you never leave the camera |
| B-12 |  | Import asks only two things | Home → **Import** | Exactly **Photos** (choose one or several) and **PDF file**. Choosing Photos opens a picker that allows more than one picture |
| B-05 | 🔥 | Auto-crop accuracy | Photograph a white page on a white desk at a slight angle | All four corners are on the page edge; the result looks rectangular |
| B-06 |  | Manual corners | Drag a corner in the crop editor | The quad follows the finger; the preview updates |
| B-07 |  | Filters | Try Original / Colour / Grey / B&W / Sharpen | Each visibly changes the page; B&W makes text crisper |
| B-08 |  | Manual adjustments | Move brightness / contrast / detail | The preview changes; the choice survives leaving and reopening the page |
| B-09 |  | Rotate | Rotate 90° twice | Page returns upright and is saved that way |
| B-10 |  | Reset | Rotate/filter, then "Reset" | Page returns to the untouched original |

## C. Document screen

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| C-01 | 🔥 | Pages appear | Finish a 3-page scan | Document screen lists 3 page thumbnails |
| C-02 |  | Add more | "Add" → camera | New pages append to the same document |
| C-03 |  | Reorder | ⋮ → Reorder pages → move page 3 to the top | Order changes and is kept after reopening |
| C-04 |  | Insert blank | Page ⋮ → Insert blank page after | A white page appears in that position |
| C-05 |  | Duplicate | Page ⋮ → Duplicate page | A copy appears next to it |
| C-06 |  | Delete page | Page ⋮ → Delete page | Page disappears; the count drops by one |
| C-07 |  | Rename | ⋮ → Rename → new name | New name shows on Home and in Drive files after the next backup |
| C-08 |  | Viewer | Page ⋮ → View full screen → swipe, pinch | Pages swipe, zoom works, no crash |

## D. Page tools — text, marks, erase, watermark

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| D-01 | 🔥 | Add text | Tools → Text → pick a page → tap the page → type → ✔ | Text appears where tapped; **the page keeps it after leaving** |
| D-02 | 🔥 | Text survives back button | Add text, then press the **back arrow instead of ✔** | The text is still there (this used to be a bug) |
| D-03 |  | Fonts | Open the font picker | 14 families, each visibly different |
| D-04 |  | Colours | Pick each of the 8 ink colours | Text renders in that colour |
| D-05 |  | Bold / italic / size | Toggle each | The text changes accordingly |
| D-06 |  | Undo / redo | Add three texts, undo twice, redo once | Exactly one text comes back |
| D-07 |  | Highlights and marks | Tools → Highlight & marks → drag a swipe, an arrow, a box, a circle | All four draw in the chosen colour and thickness |
| D-08 |  | Erase | Tools → Erase → brush over a smudge | The smudge goes and the patch looks like the surrounding paper, not a white blob |
| D-09 |  | Watermark | Tools → Watermark → type, set transparency, tiled on | Text repeats across the page at that opacity |
| D-10 |  | Remove watermark | Tools → Remove watermark → brush over it | It is painted out; surrounding paper is untouched |

## E. Stamps, signatures, logo

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| E-01 | 🔥 | Signature from camera | Tools → Signature → photograph a signature on white paper | Background is cut away; the saved mark sits on a transparent background |
| E-02 |  | Stamp on a page | Tools → Stamp → pick a page → place and size → apply | The stamp is flattened into the page and appears in the exported PDF |
| E-03 |  | Signature persists | Force-close the app, reopen Tools → Signature | The signature is still in the list |
| E-04 |  | Signature in Drive | With Drive connected, run a backup, then restore on a second phone (or after clearing the app) | The signature comes back |
| E-05 |  | Logo, any corner | Tools → Logo → pick a logo → bottom-right → apply to a scan | Logo appears in that corner of **every** page |
| E-06 |  | Logo background removal | Import a logo photographed on a wooden desk, keep "Remove the background" on | Only the artwork is placed; no wooden rectangle |
| E-07 |  | Remove background again | After using the logo, tap "Remove background again" | The cut-out is regenerated from the original photo |
| E-08 |  | Auto-logo | Logo screen → "Add it automatically to every new scan" on, then scan a new page | The logo is applied when the crop is saved, with no trip to Tools. Setting survives relaunch |

## F. Page numbers, extract, split, ID card, merge, PDF import

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| F-01 |  | Page numbers | Tools → Page numbers → "Page N of M", centre, apply | Footer on every page, correct count |
| F-02 |  | Extract pages | Tools → Extract pages → pick 2 of 4 pages | A new document with exactly those 2 pages; the original is unchanged |
| F-03 |  | Split spread | Tools → Split spread → pick a photo of an open book → split | Two pages; the spine-overlap slider keeps the inner words |
| F-04 |  | ID card | Tools → ID card → pick front and back | One A4 page with both sides at 85.6 × 54 mm proportions, framed and stacked |
| F-05 |  | Merge | Tools → Merge → pick two scans → merge | One document in the order chosen |
| F-06 |  | Import PDF | Home → Scan → PDF file → pick a PDF → import pages 1–2 | Two pages added at scan resolution and readable |
| F-07 | 🔥 | Import a locked PDF | **Import** → PDF file → pick a PDF that asks for a password | A dialog asks for the password; typing it correctly shows the pages. Wrong password says so and lets you try again — it must **not** say "damaged" |
| F-08 |  | Wrong password is not a dead end | On that dialog, type a wrong password twice, then cancel | The message names the password, the picker still works, and no half-imported scan is left behind |

## G. Text recognition and text editing (the one that used to lose edits)

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| G-01 | 🔥 | Model download state | Fresh install, immediately open a scan → ⋮ → Extract text | Either text appears, or a blue card says the reader is downloading over Wi-Fi. **No** silent blank page |
| G-02 | 🔥 | Model arrives | Stay on Wi-Fi a few minutes, reopen Extract text | Real text for the page |
| G-03 | 🔥 | Edit text | Tap the text, change a word, wait 2 seconds, go back, reopen | The change is still there |
| G-04 | 🔥 | Edit survives a fast exit | Change a word and immediately press back | The change is still there |
| G-05 | 🔥 | Delete text stays deleted | Clear a page's text entirely, go back, reopen | The page is still empty — OCR must not refill it |
| G-06 |  | Edit survives a re-crop | Correct the text, then crop & filter the same page | The correction is still there |
| G-07 |  | Edit survives a stamp | Correct the text, then add a stamp to that page | The correction is still there |
| G-08 |  | "Read again" warns | Tap the refresh icon in Extract text | A dialog warns it will replace hand edits, with "Keep my text" as the safe answer |
| G-09 |  | Search uses the correction | Correct a distinctive word, go Home, search that word | The scan is found; searching the *old* word finds nothing |
| G-10 | 🔥 | Change the script | Profile → **Text recognition** → pick **Devanagari** | The card shows "Reading Devanagari"; the other scripts stay listed and Arabic/Urdu are named as unavailable |
| G-11 |  | A new script's reader downloads itself | With Devanagari chosen, open a page → ⋮ → Extract text | Either Hindi text appears, or the card says the Devanagari reader is downloading on Wi-Fi. No prompt, no cost on mobile data |
| G-12 |  | Back to Latin | Profile → Text recognition → **Latin**, then re-read a page | English text again; pages already read keep their old text until you press "Read again" |

## H. Exports

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| H-01 | 🔥 | Searchable PDF | ⋮ → Searchable PDF → pick a size → save/share | A PDF opens; text can be selected, copied and found with search |
| H-02 |  | PDF quality options | Repeat with Good / Best / Excellent | File size and sharpness increase with quality |
| H-03 | 🔥 | Password PDF | ⋮ → Protect PDF with a password → type twice → Lock and share | The file asks for that password in a PDF reader, and the text is still selectable inside |
| H-04 |  | Password mismatch | Type two different passwords | The Lock button stays disabled |
| H-05 |  | JPG + text | ⋮ → Images + text (JPG) | One JPG per page plus a `.txt`; sharing them works |
| H-06 |  | Save to gallery | ⋮ → Save pages to gallery | The images appear in the phone's gallery |
| H-07 |  | Export survives leaving | Start a PDF export, immediately leave the app | A progress notification appears; the file still arrives |
| H-08 |  | Table → Google Sheets | Tools → Table to Sheets → pick an invoice photo | A preview of rows/columns; "Create the Google Sheet" makes a spreadsheet in the PocketScan Drive folder that opens in Sheets |
| H-09 |  | Prose is refused | Same, with a page of plain paragraphs | "No table found" — it must not upload a one-column sheet |
| H-10 | 🔥 | Word document | ⋮ → Word document (.docx) → open it in Word / Google Docs | The text is there, editable, one page per sheet, with a page heading |
| H-11 | 🔥 | One long image | ⋮ → One long image (JPG) → pick a size | One tall JPG containing every page, nothing cut off, pages in order |
| H-12 |  | Empty document | Word export on a scan with no recognised text | A message saying there is no text yet — not an empty file |

## I. Google Drive

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| I-01 | 🔥 | Connect | Profile → Drive backup → Connect | Google sign-in completes; the **account email** is shown |
| I-02 |  | Diagnose | Backup screen → Diagnose | Reports the granted scopes and flags a missing `drive.appdata` |
| I-03 | 🔥 | Backup + restore | Back up, then restore on a clean install | Scans, page text and marks come back |
| I-04 |  | Automatic backup | Turn automatic backup on, scan something, wait | It uploads by itself |
| I-05 |  | Drive files tab | Bottom tab **Drive** (second) | Every uploaded file, with name, date, size and a **thumbnail** |
| I-06 | 🔥 | Open before deleting | Tap a file in the Drive tab | It opens/previews before you can delete it |
| I-07 | 🔥 | Delete from Drive | Delete a file in the Drive tab | It disappears from Drive; the phone copy is untouched |
| I-08 |  | Rename in Drive | Rename a file in the Drive tab | Drive shows the new name |
| I-09 |  | Trash agrees with Drive | Delete a scan permanently, empty the trash | Its Drive archive is gone too |
| I-10 |  | Folders | Create a folder, scan into it, back up | The folder exists in Drive with the scan inside |
| I-11 | 🔥 | Tags and folders come back | Tag a scan, put it in a folder, back up, then **Settings → Apps → PocketScan → Storage → Clear data**, reopen and **Restore** | The scan returns **with its tags and inside its folder** — this is the case that used to lose both |
| I-12 |  | An old backup still restores | Restore a backup made by v1.24 or earlier | Every scan comes back (unlabelled and unfiled, which is all that backup ever knew) — nothing is skipped or corrupted |

## J. Home, naming, trash, appearance

| ID | 🔥 | Test | Steps | Expected |
|----|---|------|-------|----------|
| J-01 | 🔥 | Bottom tabs | Look at any main screen | Four tabs, always visible: Home, Drive, Tools, Profile |
| J-02 |  | Search | Search a word that is on a page | Matching scans appear |
| J-03 |  | Naming | Profile → File naming → numbered series, prefix "Invoice" | New scans are named Invoice 001, 002, … |
| J-04 |  | Trash | Delete a scan | It moves to Trash, not gone; restore brings it back |
| J-05 |  | 30-day rule | Trash screen text | Explains that items are kept 30 days |
| J-06 | 🔥 | Theme | Profile → Theme → Always dark, then Always light | The whole app repaints immediately, including after relaunch |
| J-07 |  | Font scale | Phone settings → font size largest, reopen the app | Nothing is clipped or overlapping |
| J-08 |  | Empty states | Open Home, Drive and Trash with no data | Sensible empty messages, no crashes |
| J-09 | 🔥 | Tag one scan | Open a scan → ⋮ → **Tags** → type "tax" → **+** → **Save** | A chip appears in the dialog; after saving, `#tax` shows under the scan in the list and in its title bar |
| J-10 |  | Tag several at once | Long-press two scans → tag icon in the top bar → add "March" → **Save** | Both scans end up with exactly that tag; the message says 2 scans |
| J-11 |  | Filter by tag | Tap a tag chip above the list | Only tagged scans are listed; **Any tag** brings everything back |
| J-12 |  | A tag is searchable | Search for the tag's word ("tax") | The tagged scans are found, even when that word is on no page |

---

## Version history of this plan

| App version | Change to the plan |
|-------------|--------------------|
| 1.26.0 | No Android behaviour changed; the release publishes the iPhone app from the same tag (see ios/README.md) |
| 1.25.0 | Added F-07, F-08 (password-protected PDF import) and I-11, I-12 (tags and folders survive a restore) |
| 1.24.0 | Fixed A-08 and added A-10 to A-12 (mobile data really starts a waiting update, and the answer sticks) |
| 1.23.0 | Rewrote B-01 to B-04 (Scan vs Import, border guide on by default) and added B-11, B-12 |
| 1.22.0 | Added G-10 to G-12 (choose a script, its silent download, back to Latin) |
| 1.21.0 | Added J-09 to J-12 (tags: one scan, several scans, filter, searchable) |
| 1.20.0 | Added H-10 to H-12 (Word export, one long image, empty document) |
| 1.19.0 | Added A-05 to A-08 (auto-check / auto-download / mobile-data consent) and A-09 (share) |
| 1.18.0 | Added G-01/G-02 (model download), A-07 style data consent, size check |
| 1.17.0 | Added D-02 (text survives back), G-03 to G-09 (edits survive), H-08/H-09 (Sheets), J-06 (theme) |
