# PocketScan — document scanner + OCR for Android **and iPhone**

[![CI](https://github.com/mwaqas3341-aeo/Pocket-Scanner/actions/workflows/ci.yml/badge.svg)](https://github.com/mwaqas3341-aeo/Pocket-Scanner/actions/workflows/ci.yml)
[![Release](https://img.shields.io/github/v/release/mwaqas3341-aeo/Pocket-Scanner?label=latest%20APK)](https://github.com/mwaqas3341-aeo/Pocket-Scanner/releases/latest)
[![iOS](https://github.com/mwaqas3341-aeo/Pocket-Scanner/actions/workflows/ios.yml/badge.svg)](https://github.com/mwaqas3341-aeo/Pocket-Scanner/actions/workflows/ios.yml)

> **Build status:** the Android build compiles cleanly on CI (unit tests + debug APK) and so does
> the iPhone build (simulator build + unit tests) — see the badges above.
>
> **iPhone:** the SwiftUI app lives in [`ios/`](ios/README.md). One repository, one tag, one
> version: `version.txt` feeds both builds, and `v*` releases attach the APK and the iOS build
> to the same GitHub release.

A complete, buildable Android app of its own: capture pages with the
camera (or import from the gallery), auto-detect and correct the page edges, apply scan
filters, keep a multi-page document library, and export **searchable** PDFs and JPGs with
on-device ML Kit OCR.

**Stack (Android):** Kotlin · Jetpack Compose · Material 3 · CameraX · Room · ML Kit Text Recognition (offline)

**Stack (iOS):** Swift · SwiftUI (iOS 17) · VisionKit · Vision · Core Image · PDFKit · PDFKit encryption

---

## Everything is searchable — all three levels

| Level | What you get |
|---|---|
| **1. In-app** | Every page is OCR'd individually and its text is stored with the page. Search the library and you get **page-level hits**: "Invoice_March · page 3" with the matching snippet, tapping it opens that document. No more "this document contains your word somewhere". |
| **2. Searchable PDF** | "PDF" export builds an A4 PDF that looks like the scan but carries an **invisible text layer** — every word sits on the image at its exact OCR position. Ctrl/⌘+F works, text is selectable and copyable in Acrobat, Chrome, Preview, Google Drive preview, iOS Files. |
| **3. Searchable JPG** | "Images + text" writes one JPG per page with the page's OCR text embedded in **EXIF `ImageDescription` + `UserComment`**, plus a `.txt` sidecar per page and one for the whole document. Those JPGs stay searchable after they leave the app — phone gallery, Spotlight, Windows Search, DAM tools, Google Drive. |

OCR results are cached per page against the exact image file, so re-cropping a page
automatically invalidates and refreshes its text instead of showing stale results.

## Correcting the text actually corrects the document

OCR makes mistakes — a `0` read as `O`, a total read as `1,234` instead of `1.284` — so the
extracted text is **editable**, one text field per page. An edit is not a scratchpad:

| What changes | How |
|---|---|
| The page's stored text | `DocumentRepository.updatePageText` writes the corrected string onto the page row |
| The document's searchable text | `refreshDocumentText` rebuilds it immediately — library search and the document screen use the new wording |
| The searchable PDF | the page is marked *edited* (text kept, word boxes dropped, see `PageEntity.isTextEdited`); the text layer for that page is laid out as invisible wrapped lines instead of per-word boxes |
| The `.txt` / `.txt` share / Copy / Share | all read the edited text |

Saving is **debounced while you type** (700 ms) and flushed again on Back, on Copy/.txt/Share
and on the toolbar save button, so nothing typed is ever lost. Re-running OCR is the only
action that deliberately throws edits away, and it asks nothing — it is the "start over"
button.

<img src="docs/ocr-editable-text.png" width="330" alt="Editable extracted text screen">

## Stamps and signatures without the paper

A photographed signature arrives with its sheet of paper attached. **Add signature** (or
**Add stamp**) runs it through `StampPreparer`, which works the background out instead of
assuming it:

1. the outer ring of the photo is sampled to learn "what the paper looks like here" (white
   sheet, beige envelope and grey desk all work);
2. each pixel is compared with that colour — close ⇒ fully transparent, far ⇒ fully opaque,
   in-between ⇒ faded, which keeps letter edges smooth;
3. signatures *also* keep anything markedly darker than the paper, and stamps *also* keep
   anything markedly more colourful (a faded red seal is closer to white than to a dark line);
4. the empty margin is trimmed away, so the mark sits exactly where it is dropped.

What is stored is a PNG with real transparency (`filesDir/stamps/…` plus a small index file —
no database schema change, so upgrading can't wipe it), reusable on any page of any scan.

Placement is resolution-independent: the mark's position, size and rotation are fractions of
the page (`StampPlacement`), and the preview on screen is drawn with *the same matrix* used to
flatten it into the full-resolution page — so the preview cannot drift from the result. Adding
a mark replaces the page's processed image, keeps the original capture (re-crop still possible)
and clears that page's cached OCR, because the picture changed.

*Why edits drop the word boxes:* the boxes describe where the recogniser saw each word in the
image; a corrected sentence has different words in a different order, so keeping the old boxes
would put the **old** text in the PDF's text layer. Untouched pages keep their precise layer —
only edited pages fall back to line layout.

---

## What's already implemented

| Area | Details |
|---|---|
| **Flow** | Camera/import → **straight into the editor** for the first new page (no stop on the thumbnail grid); saving a batch walks through the remaining pages one by one, then lands on the document. Re-editing from the grid returns to the grid |
| **Capture** | CameraX preview, high-quality JPEG capture, torch toggle, multi-shot session with thumbnail strip and per-shot delete |
| **Batch / auto-shutter** | Hands-free mode: frame-stability detection on the luma plane fires the shutter when you hold steady over a page, then re-arms when you move to the next one |
| **Import** | Android Photo Picker (no storage permission needed), multi-select up to 30 images, EXIF rotation honoured |
| **Auto edge detection** | Sobel-gradient corner finder that scores every threshold's candidate by border brightness-step + area (so it locks onto the *paper*, not the text block), plus convexity and area sanity checks; falls back to the full frame |
| **Crop / perspective correction** | 4-point homography (`Matrix.setPolyToPoly`) — turns a keystoned photo into a flat rectangle |
| **One editor screen** | Crop and filter are **not** separate steps: the border handles and the filter strip are on screen together, so a preset is judged against the crop you are still dragging. Most scanner apps split them into "crop" then "enhance"; here the handles, the loupe, the presets and the equaliser are judged in one pass) |
| **Manual crop UI** | **Eight handles**: the four corners move independently, and a dot on the middle of each side slides that whole edge so you can shorten or widen the selection without touching corners. Plus a 3× magnifier loupe while dragging, dimmed outside area and rule-of-thirds guides |
| **Manual adjustments** | The equaliser: **brightness, contrast and detail** (unsharp mask) sliders per page, applied on top of the filter and saved with the page (DB v3 — existing scans are migrated, not wiped) |
| **Filters** | Seven presets — Original, Auto, **Lighten**, **Magic Color**, Gray, B&W, **B&W 2** — presented as a strip of **live swatches of your own page with the preset name written on each card**
         (new pages start on **Magic Color**). Filters run *after* the perspective crop, so only pixels inside the four corners are ever processed or saved |
| **Rotation** | 90° rotate baked into the stored original |
| **Documents** | Multi-page documents, reorder, delete pages, rename, delete document, thumbnails, per-page "text ✓" badge |
| **Searchable PDF** | Image + invisible text layer, built from per-word OCR boxes (`PdfPage` in `PdfExporter`); pages whose text was hand-edited fall back to invisible line layout so they stay searchable |
| **Searchable JPG** | Per-page export with text in EXIF + `.txt` sidecars, shared straight into Drive/Files/email |
| **OCR** | ML Kit on-device (offline, no key, no per-scan cost), per-page cache, progress UI, re-run |
| **Editable OCR text** | One text field per page; edits save themselves (debounced) into the page and the document, so search, the PDF text layer and exports all use the corrected wording |
| **Save to gallery** | "Save pages to gallery (JPG)" writes every page into **Pictures/PocketScan**, visible in Google Photos and any file manager — with the OCR text in the EXIF, so gallery copies stay searchable. Android 10+ needs no permission; 7–9 asks once |
| **Multi-select** | Long-press any scan in the library to start selecting; tap to add more; then Share / Gallery / Delete from the bottom bar, with Select-all in the top bar |
| **File size choice** | Every share and gallery save asks **Good / Best / Excellent** first: 1200 px JPEG 60, 1800 px JPEG 80, or 2800 px JPEG 94. The same three steps apply to PDFs (the embedded page bitmap is what shrinks) and to JPGs |
| **Google Drive backup** | Connect your own Google account; every scan is backed up into Drive's **hidden app-data folder** (incremental — only changed scans are uploaded). Sign in on a new phone and **Restore** pulls them back. Scope is `drive.appdata`: PocketScan can only see files it created. One-time setup in your Google Cloud project — see [`DRIVE_SETUP.md`](DRIVE_SETUP.md) |
| **Stamps & signatures** | Keep a library of marks made from your own photos: **Add stamp** / **Add signature** → gallery or camera → the paper background is removed automatically → saved in the app → drag and pinch it onto any page. Long-press a mark to delete it |
| **Library** | Search across document names, aggregate text **and individual pages** |
| **Home / Tools / Profile** | Three tabs. Home is the scan button, a tools strip and your recent scans. **Tools** is the full toolbox, two tiles per row, each one a working feature. **Profile** shows the connected Google account, the last backup, how many scans/pages you have, the space they take and the version |
| **Scan and Import are two buttons, not one list** | **Scan** asks the only question the camera needs — **Single page** or **Batch** — and then opens the camera, where the same two options sit as a switch at the top of the viewfinder, so the mode can change without losing the page you are standing over. **Import** is separate and asks only what actually exists on a phone: **Photos** (multi-select, one or thirty) or **PDF file**. The old five-row sheet that mixed shooting and importing is gone |
| **Border guide on by default** | The viewfinder opens with a corner-bracket aiming frame; as soon as the detector finds paper, a blue outline snaps to its real edges and follows it (`ui/capture/LiveEdgeAnalyzer`). Auto-capture and torch are one tap away, and the background guide can be switched off with the crop-frame icon |
| **Better auto-crop** | The edge finder now runs **two candidate families** — the strong-edge cloud *and* the largest bright blob (Otsu) — scores them by paper-versus-background contrast, area and centring, then pulls each corner onto the strongest nearby gradient. White page on a white desk is the case this fixes |
| **Add text** | Type on the page: **14 font families**, eight ink colours, size, bold and italic. Tap the page where the text should go. Undo/redo |
| **Erase** | Brush over a stain, a hand or a smudge. Every dab is filled with the **average colour of the paper around the brush**, so the hole looks like paper instead of a white blob |
| **Watermark / remove watermark** | Tiled or single, any ink colour, adjustable transparency and a fat forgiving brush for taking an existing watermark off |
| **Logo** | Tools → **Logo**: keep a library of logos and drop one into **any corner of every page** of a scan (top/bottom × left/right, or centred), with a size slider and a schematic preview of where it lands. The logo is flattened into each page exactly like a stamp, so it scales with the page and rides along in the PDF, the gallery JPGs and the share sheet |
| **Logo → Drive** | A logo is stored as a mark with kind `LOGO`, so it syncs through the same path as signatures and stamps: `mark-<id>.png` plus the marks index in the hidden app folder, restored on any new phone |
| **Background removal, again** | The untouched picture a logo (or stamp) was cut from is kept next to the cut-out, so **Remove background again** stays available after the logo has been used — a logo shot on a wooden desk can be re-cut without re-importing |
| **Automatic logo** | A switch on the Logo screen — **"Add it automatically to every new scan"** — remembers *which* logo, *in which corner*, at *what size*, and puts it on every page the moment its crop is saved, with no trip to the Tools tab. `LogoPreferences` (`pocketscan_logo`) holds it across restarts; the same setting is mirrored into the Drive marks index (`autoLogo`) so a new phone inherits it on Restore. Applied from `CropFilterViewModel.save()` via `AutoLogo.applyToPage()`, deliberately after the page image is rewritten, and wrapped so a failure can never stop scanning |
| **Merge, extract PDF** | Merge several scans into one document in the order you pick them (originals kept or replaced). Extract pages out of any PDF at scan resolution with `PdfRenderer` — pick the whole file or just the pages you want |
| **Delete from Drive** | The backup screen lists **what is actually in Drive** with a delete button per scan, for the "wrong file went up" case. Deleting there never touches the copy on the phone |
| **Drive tab (snapshot)** | A fourth tab next to Home: **every file that has been uploaded**, with its name, date and size. Rename or delete any of them from there — deleting never touches the copy on the phone |
| **Password-protected PDF** | Document → ⋮ → **Protect PDF with a password**: the searchable PDF is built at "Best", then re-saved encrypted (128-bit AES) by `scan/PdfProtector` using **pdfbox-android** — Android's own `PdfDocument` cannot encrypt. The dialogue asks twice (with Show/Hide), the text layer and page images survive intact, and failures are reported as a message, never a crash |
| **Exports survive leaving the app** | PDF and gallery exports now run in `container.appScope` instead of the screen's `viewModelScope`, and `ExportCentre` posts a quiet progress notification when the app is not visible (foreground state tracked by `ActivityLifecycleCallbacks`, no extra dependency) plus a **finished notification whose Share action opens the share sheet** for the produced file |
| **Background OCR** | Saving a crop kicks off recognition for that page in an app-wide scope (`container.appScope` → `DocumentRepository.prefetchOcr`), so the text of a finished page is already cached when a searchable PDF is exported — the export stops being the slow step |
| **First-run card** | Home shows a three-line introduction once (stored in `pocketscan_onboarding`), dismissed for good with "Got it" |
| **Live border guide** | A toggle in the viewfinder (the crop-frame icon) runs `QuadDetector` on the analysis stream about four times a second (`LiveEdgeAnalyzer`, throttled to 240 ms) and draws the sheet's outline over the preview, **mapped into the same space the user sees** — the quad is rotated into display orientation and the overlay applies the `FILL_CENTER` centre-crop maths, so the box sits on the paper rather than near it |
| **Trash and Drive agree** | Deleting a scan for good — or emptying the trash — now removes its Drive archive too (`deleteRemote` first, then the phone copy), so an orphaned backup cannot outlive the scan it belonged to |
| **ID card** | Tools → **ID card**: tick the front and the back of a card from any scan and get **one A4 page** with both sides centre-cropped to the real 85.6 × 54 mm proportions, framed and stacked (`IdCardViewModel.composeCardSheet`) — the shape every form and copy shop wants |
| **Split spread** | Tools → **Split spread**: a photo of an open book becomes **two pages**, split down the middle with a spine-overlap slider so the inner words survive, and an option to delete the originals |
| **Word export (.docx)** | ⋮ → **Word document (.docx)** writes the recognised text into a real Word file — editable in Word, Google Docs, Pages, LibreOffice — with a heading per page and page breaks where the pages were. `scan/WordExporter.kt` builds the OOXML by hand (three small XML parts in a ZIP) instead of pulling in a document engine: a library would have added megabytes to an 8 MB app. Text is the stored text, so hand corrections go in |
| **Multi-script text recognition** | Profile → **Text recognition** chooses which script the reader reads: **Latin** (English, French, German, Spanish, Italian, Portuguese, Dutch, Polish, Turkish, Indonesian, Vietnamese and the rest of the Latin family), **Devanagari** (Hindi, Marathi, Nepali, Sanskrit, Konkani), **Chinese**, **Japanese** and **Korean**. Each script is its own Play services module, fetched silently on Wi-Fi the first time it is used (`ocr/OcrScript.kt`, `ocr/OcrModel.kt`) — so the APK stays ~8 MB. Arabic, Urdu, Persian, Hebrew, Thai, Tamil, Bengali, Greek and Cyrillic have **no on-device model at any size**, and the picker says so plainly instead of producing rubbish |
| **Mobile data really works** | "Use mobile data" now governs the job that is **already queued**, not just the next one. A download created while the switch was off waits for Wi-Fi with that constraint baked in, so flipping the switch replaces the job instead of sitting behind it (`update/UpdateQueue.kt`, `UpdateDownloads.requeue`). The same consent also applies to the OCR model download, and a queued download now says **waiting for Wi-Fi** in the update dialog with a one-tap "Use mobile data (about 8 MB)" — the state used to be silent, which is why it looked broken |
| **The iPhone app** | `ios/` is the same scanner in SwiftUI — VisionKit camera, seven filters, labels and folders, searchable PDFs, locked PDFs, locked-PDF import. Released from the **same tag** as the APK, so an iPhone is never left on an older version; the in-app check reads the same release feed |
| **Locked PDFs can be imported** | Import → **PDF file** on a password-protected PDF now asks for the password instead of calling the file damaged. Android's `PdfRenderer` cannot be given a password, so `scan/PdfUnlocker.kt` uses the pdfbox that is already in the APK (for "Protect PDF with a password") to save a decrypted copy in the cache, renders that, and deletes it when you leave the screen. A wrong password is a message and a retry, not a dead end |
| **Tags and folders travel to Drive** | The backup archive's manifest (format v2) carries the scan's labels and the **name** of its folder, so a restore on a new phone — or after clearing the app — brings the scans back labelled and filed. Folders are matched by name and created if missing. A v1 archive from an older build still restores; it simply has no labels to restore |
| **Tags on a scan** | Labels you invent — "tax", "March", "client: Ahmed" — added from a scan's ⋮ → **Tags**, from a row's menu, or onto a whole multi-selection at once. They show under the scan, they filter the library with one tap (**Any tag** clears it), and search finds them, so a scan is findable by a word that is on no page. Stored as one column on the document row (`data/TagCodec.kt` keeps the rules: no commas, no duplicates that differ only by case, 12 tags of 24 characters), which is a single `ALTER TABLE` and no join. **Tagging does not reorder the library** — filing a scan is not editing it |
| **One long image** | ⋮ → **One long image (JPG)** stitches every page into a single tall JPEG for chats, forms and notes where page breaks are in the way. The width is chosen so the result fits a ~12 MP budget (RGB_565, so no OutOfMemoryError on an older phone), and the text is embedded in the JPEG metadata, so the long image stays searchable |
| **Updates you control** | Profile → **Updates** holds three separate permissions: *check for new versions*, *download them in the background* (Wi-Fi only), and *use mobile data*. The third is off by default and asks first, with the ~8 MB cost spelled out — `UpdatePreferences` stores each as a `StateFlow`, and `UpdateDownloads` switches its WorkManager constraint between `UNMETERED` and `CONNECTED` according to that one answer. Turning off the check also cancels the download |
| **Test plan in the repo** | `TESTING.md` is a feature-by-feature list of 106 tests — steps, expected result, and a 🔥 smoke subset of 34 — plus `TESTING-MANIFEST.json`, the same list as machine-readable rows with per-test status, device and notes. Both are attached to every release, so a tester needs nothing but the APK and the file |
| **"Share PocketScan"** | Profile → **Share app** opens the share sheet with `util/Promo.kt`'s wording and the always-current `releases/latest` link |
| **Much smaller download** | The 62.5 MB APK was 37 MB of ML Kit native code, 21 MB of x86 libraries nobody needs, ~7 MB of BouncyCastle test data, and 58 MB of unminified bytecode. The recogniser now comes from **Google Play services** (`play-services-mlkit-text-recognition`, ~260 KB per ABI instead of ~4 MB plus a model), x86/x86_64 are dropped via `abiFilters`, BouncyCastle's `.properties` are excluded from packaging, and **R8 + resource shrinking are on** with keep rules for ML Kit, PDFBox and BouncyCastle. Every future update is a fraction of what it was |
| **Silent, Wi-Fi-only model download** | The text model is fetched once by a WorkManager job with a `NetworkType.UNMETERED` constraint (`ocr/OcrModel.kt`) — never on mobile data, never with a dialog, queued with `ExistingWorkPolicy.KEEP` so opening the app a hundred times still means one download. Until it lands, scans save and export normally; the Extract-text screen explains the wait instead of showing an empty result |
| **Updates download themselves** | A newer release is now downloaded **automatically, once, on Wi-Fi** (`UpdateViewModel.autoDownload` + `NetworkType.UNMETERED` in `UpdateDownloads`), resuming a partial file and surviving a reboot. The user is told once when it is ready to install — no repeated "update now?" prompts. No delta patching: archive-patcher, the only real option for byte-level APK deltas, is GPL-2.0 (it would relicense the whole app) and its applier is known to produce corrupt output on Android 12+. The size work above is the honest equivalent — 62.5 MB → ~15 MB |
| **Table → Google Sheets** | Tools → **Table to Sheets** (or Document → ⋮ → **Table → Google Sheets**): the word boxes of every page are grouped into rows and columns by `scan/TableDetector` — lines by vertical centre, cells by gaps much wider than the letters, columns by clustering the cell centres — then uploaded from `DriveApi.createSpreadsheet`. Drive converts the CSV into a real Google Sheet with the `drive.file` permission the app already holds, so **no new Google sign-in and no Sheets permission**; if the account refuses the conversion the same bytes go up as `.csv` and one tap in the Sheets app imports it. A preview of the first rows is shown before anything is uploaded |
| **Edits that survive** | Three bugs made hand-typed text vanish. (1) The page editor only wrote on **Save** — the back arrow silently threw every mark away: it now auto-saves on back, on the app scope so popping the screen cannot cancel the write. (2) `OcrViewModel`'s debounced autosave ran on `viewModelScope`, which dies as you leave — it writes on `container.appScope` now. (3) Every image rewrite (crop, stamp, logo, footer) reset `ocrText`, and an edit that was only a **deletion** was indistinguishable from "never read", so OCR refilled it. Edits are now marked with an `edited:` prefix on `ocrSourcePath`, survive re-crops and re-saves, and a cleared page stays cleared. "Read again" warns before replacing hand edits |
| **Theme control** | Profile → **Theme**: follow the phone, always light, or always dark. `AppearancePreferences` holds it as a `StateFlow`, so switching repaints immediately; the dark palette and dynamic colour were already in place, and the remaining hard-coded colours are camera/crop overlays that must stay dark over a photo |
| **Highlight & marks** | Tools → **Highlight & marks**: drag on the page to draw a **highlighter swipe, an arrow, a box or a circle**, in any of the eight palette colours, with a thickness slider and the full undo/redo stack of the page editor. New `AnnotationOp.Shape` / `ShapeKind` render through `PageAnnotator` |
| **Form filling** | The text tool now offers one-tap inserts — **today's date**, a tick, a cross, a tick pair — so signing and filling a form is a tap, a snippet and a drag of the size slider |
| **Page numbers** | Tools → **Page numbers**: "Page 1 of 7", "1 / 7", "1" or with the date, in the left/centre/right of the footer of **every page**, with a size slider, bold and a page-shaped preview. Drawn as `AnnotationOp.Footer` through `PageAnnotator`, so it is burned into the page (PDF, JPG, share, print all show it) |
| **Extract pages** | Tools → **Extract pages**: tick pages in a 3-up grid and they are copied into a **new scan** (`extractPagesToNewDocument`); an optional switch also removes them from the original. The reverse of the PDF importer |
| **Blank / duplicate page** | Page menu → **Insert blank page after** (matches the size of the pages next to it) and **Duplicate page** (image, crop and filter settings copied, new id) |
| **Camera gestures** | **Pinch to zoom** (clamped to the camera's own zoom range, with a "1.6× · tap to reset" chip), **tap to focus** with a focus ring that fades after 900 ms (`FocusMeteringAction` on a `SurfaceOrientedMeteringPointFactory`), a **haptic** on every shutter press, plus the existing torch and auto-shutter |
| **Export sizes** | The message after a PDF export now says what you got ("PDF ready · 1.4 MB"), which is what makes the Good / Best / Excellent choice mean something |
| **Recent tools** | The Tools tab starts with the last three tools actually opened (`RecentTools`, stored in `pocketscan_recent_tools`), because most people use a handful and hunt for them |
| **Faster crops** | Saving a crop decodes the original at 2600 px on the long edge instead of the full 12 MP frame (`CROP_SOURCE_DIM`): still 300 dpi on A4, a fraction of the warp cost. Drive thumbnails now download two at a time instead of one |
| **Trash + Undo** | Deleting never destroys anything: `documents.deletedAt` hides the scan from the library, search, Tools and the backup set, and the snackbar offers **Undo**. Home → ⋮ → **Trash** lists everything deleted in the last 30 days with Restore / Delete for ever / Empty trash. Files stay on the phone until the trash is emptied or 30 days pass |
| **Folders** | The folder strip on Home (All · your folders · New folder) filters the list, and multi-select has **Move to folder**. Folders are rows in a `folders` table (`id, name, sortOrder, driveFolderId`); deleting a folder unfiles its scans instead of deleting them |
| **Folders in Drive** | Every phone folder is **created as a real folder inside the visible `PocketScan` folder in Drive** (`DriveApi.createVisibleFolder` → `ensureSubFolder`), the id is cached in `folders.driveFolderId`, and a scan that lives in a folder is uploaded into that Drive folder (`uploadNewInto`) or moved into it when it changes folder (`moveTo`). The Drive tab lists the mirror too, so filing a scan never makes it vanish |
| **Reorder pages** | Document → ⋮ → **Reorder pages** opens a drag sheet: hold a row, drag, the pages swap under your finger, and "Save order" writes the new positions (`reorderPages`) in one go. Cancel changes nothing |
| **Page reader** | Tap a page → **View full screen**: swipe through pages, pinch to zoom (1–6×), double-tap to fit. A "3 / 12" chip sits at the bottom, and the top bar jumps into the crop editor |
| **Open a Drive file** | Tapping any file in the Drive tab **opens it**: every page, swipeable, decoded from the backup itself — so a file is seen *before* it is renamed or deleted. Each row also carries a **thumbnail of page one** (downloaded once, cached on disk by the scan's `updatedAt`, and read straight out of the zip without unpacking the whole archive) |
| **Account shown** | Profile names the Google account the backups belong to (`you@gmail.com`, display name and the backup location), read once from Google's `about` endpoint and then remembered |
| **Marks in Drive** | Saved **signatures and stamps sync both ways** with the scans: new marks upload as `mark-<id>.png` with a `pocketscan-marks.json` index the moment they are made, and a new phone downloads the ones it is missing during **Restore** |
| **File naming** | Profile → **File naming**: date-and-time, date-only or a numbered series, with your own prefix ("Invoice 001"), three date formats and a live preview. Applies to every new scan, PDF import and merge |
| **Rename** | Long-press a scan on Home → **Rename** in the bottom bar (or the Drive tab for the online copy — both are kept in step through the Drive index) |
| **Background update download** | "Update now" queues a **WorkManager** job, so the APK keeps downloading when you leave the app or close it, survives a phone restart, resumes a partial file with an HTTP `Range` request and retries when the network returns. Progress lives in a notification with **Cancel**; when it finishes you get a "ready to install" notification (tap → installer) and the app itself shows an **Install** button |
| **Update check wording** | One voice: "Checking for updates from the developer…", then a plain result ("You're up to date", "An update is available: version X"), with the raw endpoint lines kept below under *Connection details* for troubleshooting |
| **Tests** | 29 JVM unit tests: quad codec, OCR word-box codec, adjustments, version compare, update checker, share-quality ladder (`app/src/test`) |
| **Updates** | App checks GitHub Releases on launch **and on every return to the foreground**, offers **Update now / Later**, downloads the APK in-app and opens the installer (browser fallback); "Later" remembers that version |
| **CI/CD** | GitHub Actions: every push builds + tests, every `v*` tag publishes a signed APK release |
| **Storage** | App-private (`filesDir/documents/<docId>/`); the only network call is the update check |


### The crop & filter screen

![Crop and filter screen](docs/crop-filter-ui.png)

*One screen, both jobs: eight handles on the page (four corners + four side dots), a 3× loupe pinned
to the opposite corner while you drag, rotate / full-page / reset above the strip, and every preset
shown applied to your own cropped page with its name on the card. The big preview is the filter
applied to the whole photo so you can still see outside the corners; the saved page is warped first,
so the desk never survives. (Rendered from the same synthetic capture and the same detector maths
the app runs — see `tools/`.)*

### Auto-crop accuracy

Measured against synthetic scenes with known true corners (`tools/detector_test.py`,
mean corner error over the four corners; frame is 900 px wide):

| Scene | previous detector | current detector |
|---|---|---|
| Dark wood background | 1.4 px | 1.5 px |
| **White page on light desk** | **115.9 px** (grabbed the text block) | **2.0 px** |
| **White page on white desk, tilted** | **92.4 px** | **1.5 px** |
| Busy background + shadow | 1.6 px | 2.0 px |
| Page fills the frame | 1.8 px | 1.5 px |
| Heavy tilt / steep angle | 2.1 px | 2.1 px |

A mean error under ~5 px is visually indistinguishable after perspective correction; 90–116 px is a
wrong subject entirely. This is a hill-climbing benchmark, not a real-photo benchmark — physical
shots under uneven lighting will be worse than these numbers, and the manual corner handles remain
the reliable path when auto-detect misses.


Not included: cloud sync API, handwriting/Urdu script, watermarks, folders.

---

## Distribution & in-app updates

The APK ships through **GitHub Releases**, and the app updates itself:

```
git tag v1.2.0 && git push origin v1.2.0
        ↓  GitHub Actions builds a signed APK and publishes the release
        ↓  installed apps poll api.github.com on launch and on every return to the
           foreground (at most once per 30 min), so the popup appears the next time
           the app is opened after a release
        ↓  "Update available — [Update now] [Later]"
```

* The check tries **two independent endpoints** — `api.github.com/repos/.../releases/latest`
  first, then the plain `github.com/.../releases/latest` page (which redirects to the tag).
  On networks where the API host is blocked but github.com works, the update is still found.
* **Check for updates always answers**, in a dialog with the endpoints it tried and their HTTP
  codes, a **Copy** button for bug reports, and no more silent failures. A manual check also
  ignores a previous "Later".
* **Update now** → the APK is downloaded *inside the app* (`DownloadManager`, progress bar in
  the dialog) and handed straight to the Android installer, so the update installs in place and
  the scans are kept. If the device refuses (no installer, or "install unknown apps" not allowed)
  the app falls back to opening the release page in the browser — there is also an explicit
  **Open on GitHub** link in the dialog.
* **Later** → that version is remembered; the dialog only returns for a *newer* release.
* Manual check: **library ⋮ → Check for updates** — always shows a result dialog (new version,
  "you're up to date", or the exact endpoint/HTTP-code trail when GitHub is unreachable).
* The prompt shows the release notes straight from the GitHub release body.

Setup (signing key + 4 GitHub secrets) is a one-time, 5-minute job:
see **[RELEASING.md](RELEASING.md)**.

> Signing note: every release must use the same keystore or phones reject the update
> ("App not installed"). If you installed a *debug* build from Android Studio, uninstall it once
> before installing a release APK.

---

## Getting it running

### Option A — Android Studio (recommended)

1. **File → Open** and select the `pocketscan` folder.
2. Let Gradle sync. Android Studio will generate the Gradle wrapper JAR for you
   (`gradle/wrapper/gradle-wrapper.properties` already points at Gradle 8.7).
3. Press **Run** on a device or emulator with API 24+ and Google Play services.

### Option B — command line

```bash
cd pocketscan
gradle test assembleDebug        # unit tests + debug APK
adb install app/build/outputs/apk/debug/app-debug.apk
```

### Requirements

* `compileSdk` / `targetSdk` 35, `minSdk` 24
* AGP 8.6.1, Kotlin 2.0.21, Gradle 8.7
* A physical device is strongly recommended — emulator cameras produce poor input for the edge detector and the stability detector.

> **Status:** compiles cleanly on GitHub Actions (unit tests + APK build on every push) and
> **v1.2.0 is published** as a signed APK — the crop editor (8 handles + loupe), the seven
> filter presets with live swatches, the brightness/contrast/detail equaliser and the in-app
> updater are all in it. The remaining unknown is real-device behaviour — camera, edge
> detection, OCR quality and the in-app installer have not been exercised on physical
> hardware yet. Installing over an older release works because every build uses the same
> signing key.

---

## Project layout

```
app/src/main/java/com/pocketscan/app/
├── PocketScanApp.kt            Application, owns AppContainer
├── AppContainer.kt             tiny manual DI (db, repo, processor, OCR engine…)
├── MainActivity.kt             single activity, edge-to-edge, hosts the NavHost
├── data/
│   ├── DocumentRepository.kt   documents, pages, OCR cache, PDF + JPG exports
│   └── db/                     Room entities, DAO, PageMatch, database + v1→v2 migration
├── scan/
│   ├── DocumentProcessor.kt    homography warp + all 5 filters
│   ├── QuadDetector.kt         Sobel edge-based auto crop
│   ├── NormQuad.kt             normalised 4-corner geometry + string codec
│   ├── ScanFilter.kt           filter enum
│   ├── ImageStore.kt           storage + searchable-JPEG writer (EXIF text)
│   └── PdfExporter.kt          PDF writer with the invisible text layer
├── ocr/
│   ├── OcrEngine.kt            interface + word-box result model  ← swap providers here
│   ├── MlKitOcrEngine.kt       ML Kit implementation (word-level boxes)
│   └── OcrWordCodec.kt         compact word-box serialisation for the DB
├── ui/
│   ├── nav/                    routes + NavHost
│   ├── library/                home list, search, page hits
│   ├── capture/                CameraX screen + AutoShutterAnalyzer
│   ├── crop/                   crop overlay + filter editor
│   ├── document/               page grid, reorder, exports
│   ├── ocr/                    extracted-text screen
│   ├── components/             shared image view, "add pages" sheet
│   └── theme/                  Material 3 theme
└── util/                       EXIF-safe image loading, sharing, date formatting
app/src/test/java/…             JVM unit tests for the codecs and version compare
.github/workflows/              ci.yml (build+test) and release.yml (signed APK release)
```

## Pipeline

```
camera / gallery
      │  ImageUtils  (EXIF rotate + downsample)
      ▼
  original.jpg  ──────────────►  stored untouched
      │
      │  QuadDetector  → NormQuad (4 normalised corners)
      ▼
  DocumentProcessor.warp()      Matrix.setPolyToPoly(src quad → rectangle), ≤2600 px
      │
      ▼
  DocumentProcessor.applyFilter()   pixel LUT / Otsu / saturation
      ▼
  processed.jpg
      ├──► ML Kit OCR ──► per-page text + word boxes ──► Room (cached by image path)
      │                         │
      │                         ├──► searchable PDF   (invisible text layer)
      │                         ├──► searchable JPGs  (EXIF text + .txt sidecars)
      │                         └──► library search    (document *and* page hits)
      └──► A4 PDF image page
```

Nothing is destructive: the untouched capture is always kept so crop/filter can be
re-applied any number of times. Changing a page clears its cached OCR, so the text you
export always matches the image you exported.

---

## Extending it

### Another OCR script (Chinese, Devanagari, Japanese, Korean)

ML Kit ships separate recognisers. In `app/build.gradle.kts`:

```kotlin
implementation("com.google.android.gms:play-services-mlkit-text-recognition-devanagari:19.0.1")
```

Then in `MlKitOcrEngine.kt` swap the options:

```kotlin
TextRecognition.getClient(DevanagariTextRecognizerOptions.Builder().build())
```

Everything else — word boxes, the PDF text layer, the JPG metadata, page search — keeps
working because it all flows through the `OcrEngine` interface.

> **Urdu / Arabic note:** ML Kit's Latin model does not read Urdu script. For Urdu you
> need Google Cloud Vision (strong Urdu support, paid per request) or Tesseract with the
> `urd` traineddata. Both fit behind `OcrEngine` — see below.

### Swap in a cloud OCR engine

```kotlin
class CloudOcrEngine(private val apiKey: String) : OcrEngine {
    override val displayName = "Cloud OCR"
    override suspend fun recognize(bitmap: Bitmap): OcrResult {
        // upload, parse, return text + word boxes
    }
}
```

Then change one line in `AppContainer.kt`. No UI, repository or export code changes —
as long as the engine returns `OcrWord` boxes you also get the searchable PDF layer.

### "Backup to Drive"

Today: **Images + text** export → share sheet → Google Drive. The JPGs arrive with their
text embedded, so Drive preview, Drive search and any downstream indexing stay useful.

For a real one-tap Drive backup you need a Google Cloud project with the Drive API enabled
and an OAuth client ID for the Android app. That's a credentials step only you can do;
once you have the client ID I can add a `DriveBackupService` (sign-in → create a
`PocketScan/` folder → multipart upload of the PDF + JPGs) behind a single `BackupTarget`
interface, with local ZIP export as the offline fallback.

### Next improvements

1. **Learned page detection** — swap `QuadDetector` for a TFLite HED/U²-Net model for busy backgrounds.
2. **Better text-layer fidelity** — use line-level boxes + a fitted font metric instead of word boxes for pixel-perfect selection highlighting, and keep highlighting accurate on hand-edited pages (today they get line layout rather than per-word boxes).
3. **Writing the PDF with PdfBox/iText** — enables real PDF metadata (title, author) and embedded fonts.
4. **i18n** — UI strings are inline Kotlin for now; move them to `strings.xml` before shipping.
5. **More tests** — repository reordering, Otsu threshold, EXIF write/read round-trip.

---

## Permissions & privacy

* `CAMERA` for scanning; `INTERNET` **only** for the update check against `api.github.com`.
* Gallery import uses the Photo Picker, which requires no permission.
* Every image, PDF and OCR string stays in app-private storage. Nothing is uploaded anywhere —
  the update check is a public, unauthenticated GET that sends no account or personal data.
* Backup rules exclude captured documents from cloud backup by default.

## Release checklist

```bash
keytool -genkey -v -keystore pocketscan.jks -keyalg RSA -keysize 2048 \
        -validity 10000 -alias pocketscan

# app/build.gradle.kts → signingConfigs { release { … } }
# buildTypes { release { isMinifyEnabled = true; isShrinkResources = true; … } }

gradle test bundleRelease
```

Set a proper `applicationId` (currently `com.pocketscan.app`), add a privacy policy URL,
and upload the `.aab`.
