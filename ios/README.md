# PocketScan for iPhone

The same app as the Android build — camera scanning, the seven scan looks, a document library
with labels and folders, on-device text recognition, **searchable PDFs**, password-locked PDFs and
PDF import — written in SwiftUI for iOS 17 and later.

```
ios/
├── project.yml                     XcodeGen spec (the .xcodeproj is generated, never committed)
├── PocketScan/
│   ├── PocketScanApp.swift         the app object: shared library + update check
│   ├── Model/        Models.swift   ScanDocument / ScanPage / ScanFolder / ScanFilter / Library
│   │                 TagCodec.swift  the label rules, same cases as the Android TagCodec
│   │                 Version.swift   version comparison for the update check
│   ├── Store/        FileStore.swift    documents/pages/thumbs/exports on disk
│   │                 LibraryStore.swift  the library: create, tag, file, search, OCR, bin
│   ├── Scan/         ScannerSheet.swift  VisionKit camera (auto edge detection + crop)
│   │                 PdfImporter.swift    PDF → pages, including **password-protected** PDFs
│   ├── Image/        ImagePipeline.swift the seven filters, in Core Image
│   ├── OCR/          TextRecognizer.swift Apple Vision, per word, with boxes
│   ├── Export/       PdfExporter.swift    searchable PDF, locked PDF, JPG + .txt
│   ├── Update/       UpdateChecker.swift the same release feed the APK comes from
│   └── UI/           HomeView, CaptureReviewView, DocumentView, SettingsView, Shared
└── PocketScanTests/             TagCodec, Version, PdfExporter, LibraryStore
```

## What it does

| Android | iPhone | Note |
|---|---|---|
| CameraX + manual edge crop | **VisionKit camera** | The system camera finds the sheet and corrects perspective itself — there is nothing to crop by hand |
| 7 scan filters | **7 filters**, same ids | Core Image instead of a colour matrix |
| ML Kit OCR (Latin, Devanagari, CJK, Korean) | **Vision OCR** | More scripts than the Android build: Arabic, Hebrew, Russian, Thai, Vietnamese, Turkish too |
| Searchable PDF (invisible text layer) | **Searchable PDF** | Every word drawn clear at its own position — ⌘F, Preview, Acrobat, Files, Drive all search it |
| Password PDF | **Password PDF** | PDFKit writes the encryption, text layer survives |
| Import a locked PDF (v1.25.0) | **Import a locked PDF** | `PDFDocument.isLocked` + `unlock(withPassword:)`, wrong password = retry |
| Library, labels, folders, bin, search | **the same** | Labels follow the same 12 × 24-character rules |
| Google Drive backup | *not yet* | Needs an OAuth client for iOS; local files are in the app container and included in an iPhone backup |
| Stamps, signatures, watermark, page numbers, merge/split, DOCX/XLSX export | *not yet* | The next port; the model and exporter are already shaped for them |

Search is deliberately identical to Android: a hit names the **page** it was found on
(“page 3 · … invoice 1284 …”), not just the document.

## Build it (simulator, no Apple account)

```bash
brew install xcodegen
cd ios && xcodegen generate
open PocketScan.xcodeproj        # or:
xcodebuild -project ios/PocketScan.xcodeproj -scheme PocketScan \
  -destination 'platform=iOS Simulator,name=iPhone 16' CODE_SIGNING_ALLOWED=NO build
```

CI does exactly this on every push (`.github/workflows/ios.yml`) and runs the unit tests.

## Put it on a real iPhone

An iPhone will not install an app that Apple has not signed — the platform has no equivalent of
"allow unknown sources". There are three honest routes, in order of how much they cost:

1. **Free, 7 days, needs a Mac.** Open the project in Xcode, sign in with any Apple ID
   (Settings → Accounts), pick your personal team, run on your phone. The app stops working after
   7 days and has to be re-deployed. Fine for trying it.
2. **Apple Developer Program, $99/year — TestFlight.** This is the one to use for real users: up to
   10,000 testers install a build from Apple's own TestFlight app, builds last 90 days, and an
   update arrives by itself. Upload from CI (see below) or with `xcrun altool --upload-app`.
3. **App Store.** Same $99 account, plus review. Once it is live, updates arrive through the App
   Store like any other app.

The `.ipa` attached to each GitHub release is **unsigned**: it exists so a Mac can sign it
(Xcode, or a signing service) without rebuilding. It is not installable as-is — no iOS build is.

## Updates: one tag, both phones

Both platforms are released from the **same tag**:

```bash
# bump both platforms at once, then release
printf '1.26.0\n41\n' > version.txt
git commit -am "1.26.0" && git push
git tag v1.26.0 && git push origin v1.26.0
```

That one tag starts `release.yml` (signed APK) **and** `ios.yml` (iOS archive). `ios.yml` refuses
to release if the tag and `version.txt` disagree, so an Android release can never leave the iPhone
side claiming a different version.

An iPhone then hears about it two ways:

* **TestFlight / App Store** — Apple pushes the update; the person taps *Update*. This is the
  normal path and needs no code from us.
* **In-app notice** — `UpdateChecker` reads the same GitHub release feed on launch and on
  foreground. If the tag is newer than the installed `CFBundleShortVersionString`, Settings shows
  *Get PocketScan 1.26.0* and links to whichever channel is configured in `Info.plist`
  (`PSUpdateChannel`: `testflight`, `appstore`, or `sideload`).

### Enabling the TestFlight upload from CI

Set these repository secrets and the `release` job starts uploading automatically:

| Secret | What it is |
|---|---|
| `APPSTORE_KEY_ID` | App Store Connect API key id |
| `APPSTORE_ISSUER_ID` | the issuer id from the same screen |
| `APPSTORE_PRIVATE_KEY` | the `.p8` file contents |
| `APPSTORE_TEAM_ID` | your 10-character team id |

Also set `PSTestFlightURL` in `ios/PocketScan/Info.plist` to the public TestFlight join link, so the
in-app update notice opens the right place. Until those secrets exist the release job still builds
and attaches the unsigned `.ipa`, and the app links to the GitHub release page.

## Tests

`PocketScanTests` (36 cases) covers the parts where a mistake is silent:

* **TagCodec** — the same 12 cases as the Android `TagCodecTest`: commas, case-insensitive
  duplicates, the 24-character cut, the twelve-label cap.
* **Version** — `1.9.0 < 1.10.0`, missing segments, `-beta` suffixes.
* **PdfExporter** — the searchable PDF's text really is extractable (`PDFDocument.string`), the
  plain PDF has no text layer, edited text is still findable, and a locked PDF is locked: the right
  password opens it, the wrong one does not.
* **LibraryStore** — labels de-duplicate, folders match by name, deleting a folder keeps the
  scans, the last page cannot be deleted, a corrected page stops having word boxes, search names
  the page it hit, and a relaunch re-reads everything from disk.

Run them with ⌘U in Xcode, or:

```bash
xcodebuild -project ios/PocketScan.xcodeproj -scheme PocketScan \
  -destination 'platform=iOS Simulator,name=iPhone 16' -only-testing:PocketScanTests test
```

## Notes on the port

* **No third-party dependencies.** VisionKit, Vision, Core Image and PDFKit ship with iOS. The
  Android app needs ML Kit and pdfbox; on iOS the platform already has both, which is why the iPhone
  bundle carries no OCR or PDF library at all and stays far below the 8.4 MB APK.
* **Nothing leaves the phone.** No account, no analytics, no network except the update check, which
  reads a public release feed and sends nothing.
* **The library is a JSON file plus JPEGs** in the app container: readable, repairable, and
  included in an iPhone backup. A `library.json` that goes missing is recovered from the page
  files rather than showing an empty library.
