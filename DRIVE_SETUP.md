# Turning on Google Drive backup (one-time, ~5 minutes)

PocketScan backups into **your own** Google Drive. Google only lets an app touch a Drive
account when that app is registered in a Google Cloud project — and the registration is tied to
the app's package name and signing key. There is no way around this first setup, and it only
has to be done once.

**Values you will need** (copy-paste, they must match exactly):

| Field | Value |
|---|---|
| Package name | `com.pocketscan.app` |
| Signing certificate SHA-1 | `89:37:61:D9:9D:17:30:E7:DD:6C:8C:9D:4D:1C:40:23:25:F7:6E:0A` |
| API to enable | **Google Drive API** |
| Scope | `https://www.googleapis.com/auth/drive.appdata` |

> That SHA-1 is the **release** key — the APK you install from the GitHub releases page. If you
> also run the app from Android Studio (a debug build has a different key), add a second Android
> OAuth client with the debug SHA-1; Android Studio shows it under *Gradle → Tasks → android →
> signingReport*.

---

## Step 1 — Enable the Drive API

1. Open <https://console.cloud.google.com/apis/library/drive.googleapis.com>.
2. At the top, pick a project from the project selector, or click **New project** → name it
   `PocketScan` → **Create**, then select it.
3. Click **Enable**. Wait until the page shows *API enabled*.

## Step 2 — The consent screen

1. Open <https://console.cloud.google.com/apis/credentials/consent>.
2. Choose **External** → **Create** (this is about who can sign in, not about publishing).
3. Fill in the app name `PocketScan`, your e-mail as *User support email* and *Developer contact
   e-mail* → **Save and continue** through the rest (you can leave scopes empty here).
4. On the **Test users** step, click **Add users** and add the Google account you will sign in
   with on the phone. Without this, sign-in fails with "access blocked".
5. Finish, then open the **Data access** tab → **Add or remove scopes** → paste
   `https://www.googleapis.com/auth/drive.appdata` into the "manually add scopes" box → **Add to
   table** → **Update** → **Save**.

## Step 3 — The Android OAuth client

1. Open <https://console.cloud.google.com/apis/credentials>.
2. **Create credentials** → **OAuth client ID**.
3. Application type: **Android**.
4. Name: `PocketScan release`.
5. Package name: `com.pocketscan.app`.
6. SHA-1: paste the value from the table at the top of this file.
7. **Create**. There is no client secret to copy — Android clients are identified by package +
   signature, which is why this works without shipping any secret in the APK.

That's it. Open PocketScan → **⋮ → Google Drive backup → Connect Google Drive**, sign in, and
the first backup starts immediately.

---

## "Diagnose connection"

The backup screen has a **Diagnose connection** button. It runs the whole chain and prints a
copyable report: which scopes the token actually carries, which Google account it belongs to,
whether the Drive API answers, and whether the backup folder can be listed — each failure with
Google's own HTTP code and message. That report is what to paste into a bug report.

PocketScan **tries the hidden app folder first**. If an account (or a Workspace policy) refuses
it, the app falls back to a normal "PocketScan" folder in your Drive and says so on the backup
screen — a backup you can see beats no backup at all.

> **Verified end to end** — v1.5.1, 30 Dec 2026: documents backed up from one phone, then
> **Restore from Drive** pulled every one of them back with names, page order, crops and OCR text
> intact. When the status card reads *hidden app folder*, the backups deliberately **do not
> appear** in the Drive website or the Drive app — that is the privacy design, not a failed
> backup. PocketScan is the only place they show up.

## What the app does with the permission

- Scope is `drive.appdata`: PocketScan can only see files **it** created, inside Drive's hidden
  app-data folder. Your normal Drive files are invisible to it, and the backup folder is
  invisible in your Drive.
- Backup is incremental: one `pocketscan-index.json` records each scan's `updatedAt`, so only
  changed scans are re-uploaded.
- Each scan is stored as a zip containing a `manifest.json` (name, dates, page order, crop quad,
  filter, equaliser values, OCR text and word boxes) plus the page JPEGs exactly as they are on
  the phone — a restore is byte-identical, not a re-render.
- Restore only downloads scans this phone does not have, keeps the original document and page
  ids (so a restore followed by a backup moves no data), and is safe to run twice.
- Removing the app, or moving to a new phone, does not delete anything from Drive. Sign in on the
  new phone → **Restore from Drive**.

## Troubleshooting

| Symptom | Cause |
|---|---|
| "Access blocked: PocketScan has not completed the Google verification process" | Your account is not in **Test users** (Step 2.4). |
| "Google sign-in is unavailable on this device" | Google Play services missing or out of date. |
| Backup says "Couldn't reach Google Drive" | No network, or the Drive API is not enabled (Step 1). |
| Sign-in closes with no message | Package name / SHA-1 mismatch — the APK on the phone must be the release build; a debug build needs its own client (see the note above). |
| "Drive API: FAILED — HTTP 403 … has not been used in project N" | The Drive API is not enabled **in the project that owns the OAuth client**. Open the credentials page, note the project at the top, then enable the Drive API *in that same project*. The project number in the error and the first digits of the client id in the same report must match. |
| "Not signed in to Google Drive yet" from the check | The Google token is only kept in memory; after a restart the app now asks Google for a fresh one silently. If that silent step needs a tap, run **Connect Google Drive** once more and finish the Google screen. |
| Status card says *visible "PocketScan" folder* | The account refused the hidden app-data folder, so PocketScan fell back to a normal folder in your Drive (files appear in your Drive list). Everything else works the same. |
