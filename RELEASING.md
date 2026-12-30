# Releasing PocketScan + how users get updates

The flow you get out of the box:

```
you: git tag v1.2.0 && git push origin v1.2.0
        ↓
GitHub Actions builds a SIGNED APK and publishes a Release
        ↓
every installed app checks GitHub on launch and on resume (max once per 30 min)
        ↓
user sees "Update available — [Update now] [Later]"
```

* **Update now** → opens the APK download in the browser → Android installs it over the old version (data is kept).
* **Later** → dismissed, and that version is remembered, so the dialog stays quiet until something *newer* ships.

Everything below is set up once.

---

## Step 1 — create the signing key ✅ *already done for this repo*

> **Skip this section.** A release key was generated, the four secrets are already configured on
> the repository, and v1.0.0 + v1.0.1 are signed with it (cert SHA-256 starts `27b10c28…`).
> The key itself is in `keystore/release.jks` in your workspace with `keystore/CREDENTIALS.txt` —
> **download and back both up.** The rest of this section is kept for reference, and for the day
> you need to re-create the key on a new repo.

An Android APK is signed. **Every future version must be signed with the same key**, otherwise
phones refuse to update (error: "App not installed"). So this key is precious.

In Android Studio: **View → Tool Windows → Terminal** (the terminal starts in the project folder).

```bash
keytool -genkeypair -v \
  -keystore release.jks \
  -alias pocketscan \
  -keyalg RSA -keysize 2048 -validity 10950 \
  -storepass CHANGE_ME_123 -keypass CHANGE_ME_123 \
  -dname "CN=PocketScan, O=PocketScan, C=PK"
```

Replace `CHANGE_ME_123` with your own password (same for both, it's simpler).

> `keytool` ships with the JDK. If it says "command not found", use Android Studio's bundled one:
> * Windows: `"C:\Program Files\Android\Android Studio\jbr\bin\keytool.exe" -genkeypair ...`
> * Mac: `/Applications/Android Studio.app/Contents/jbr/Contents/Home/bin/keytool -genkeypair ...`

**Back up `release.jks` and the password in a password manager right now.** If you lose them you
can never update an installed app again — you'd have to publish under a new app id and everyone
reinstalls.

### Turn the key into a GitHub secret

```bash
# Linux
base64 -w0 release.jks > release.jks.b64

# macOS
base64 -i release.jks | tr -d '\n' > release.jks.b64

# Windows (PowerShell)
[Convert]::ToBase64String([IO.File]::ReadAllBytes("release.jks")) | Set-Content release.jks.b64
```

Open `release.jks.b64` in a text editor, copy **all** of it (it's one long line).

Then in GitHub: **repo → Settings → Secrets and variables → Actions → New repository secret**.
Add these four:

| Name | Value |
|---|---|
| `KEYSTORE_BASE64` | the whole contents of `release.jks.b64` |
| `KEYSTORE_PASSWORD` | your `CHANGE_ME_123` |
| `KEY_ALIAS` | `pocketscan` |
| `KEY_PASSWORD` | your `CHANGE_ME_123` |

Finally delete `release.jks.b64` from the project folder (`.gitignore` already blocks
`*.jks`, `*.keystore` and `release.jks.b64`, but delete it anyway).

---

## Step 2 — cut your first release

Two ways, both identical in the end. Pick one.

### A. From the terminal (fastest)

```bash
git tag v1.0.0
git push origin v1.0.0
```

### B. From the GitHub website

**Actions → Release → Run workflow → version `1.0.0` → Run workflow**.
It creates the `v1.0.0` tag for you.

Either way, watch the run (Actions tab, ~5 minutes). When it's green you get:

* a **Releases** entry named *PocketScan 1.0.0*
* `PocketScan-1.0.0.apk` attached — that's the file users install

**Version numbers come from the tag.** `v1.2.3` → versionName `1.2.3`. You never edit
`build.gradle.kts` by hand; the build number (`versionCode`) is filled in automatically from the
CI run number so it always increases.

---

## Step 3 — check that the update prompt works

1. Install `PocketScan-1.0.0.apk` on a phone (allow "install unknown apps" when asked).
2. Push a new tag, e.g. `git tag v1.2.0 && git push origin v1.2.0`, and wait for the Action to finish.

   **Write the changelog in the commit message body of the tagged commit.** The release
   workflow copies it into the release notes as "What's new", and the in-app
   "Update available" dialog shows those notes verbatim — so write them for a user, not a
   reviewer:

   ```
   git commit -m "Release v1.3.0" -m "- 8-handle crop editor with magnifier
   - seven filter presets with live swatches
   - in-app updater"
   git tag v1.3.0 && git push origin main v1.3.0
   ```
3. Open the app → within a second you get **"Update available — PocketScan 1.0.1 is ready. You're on 1.0.0."**
4. Tap **Update now** → browser downloads → install → your scans are still there.

If it doesn't appear right away, the 6-hour throttle is probably in play — open the app's
**⋮ menu → Check for updates** to force it.

---

## How detection works (so you can debug it)

* The app calls `https://api.github.com/repos/mwaqas3341-aeo/Pocket-Scanner/releases/latest`
  (`UpdateChecker.kt`). Compare that tag with the installed `versionName` (`VersionCompare.kt`).
* Newer + not skipped → `UpdateAvailableDialog` with **Update now / Later**.
* "Later" stores the skipped version in SharedPreferences; it won't ask again for *that* version.
* Nothing else about your data leaves the device — the request is a plain public GET, no account,
  no token.

---

## CI quirks specific to this repo (already handled)

* **The repo uses the SHA-256 object format.** `actions/checkout` creates a SHA-1 repo and fails
  with `couldn't find remote ref` / `mismatched algorithms`. Both workflows therefore do a plain
  `git clone` with the job token instead. If you ever re-create the repo as a normal SHA-1 repo,
  you can switch back to `actions/checkout@v4`.
* `android-actions/setup-android` fails on the current runner image (`sdkmanager` exits 1). The
  workflows use the preinstalled SDK and let Gradle auto-provision platform 35.

## Gotchas that will bite you once

| Symptom | Cause | Fix |
|---|---|---|
| **"App not installed"** when installing a new APK | The installed copy was signed with a different key — usually a debug build from Android Studio (`~/.android/debug.keystore`) | Uninstall the old app once, install the release APK. Future updates then work. |
| Action fails: *"Signing not configured"* | Secrets missing | Do Step 1 |
| Action fails: *"Failed to install the following SDK components"* | Fresh runner quirk | Re-run the job; the workflow already waits on `setup-android` |
| Update prompt never shows on a fresh install | You're on the newest release already | Push a newer tag |
| `keytool: command not found` | No JDK on PATH | Use Android Studio's `jbr` path (above) |
| Rate limited ("Couldn't reach GitHub") | 60 unauth. API calls/hour per IP | Wait an hour, or ask me to switch the checker to a plain `version.json` on `raw.githubusercontent.com` (no limits) |

---

## What users see vs. what they get

* The APK is not on the Play Store, so Android shows the "install unknown apps" warning the first
  time. That's normal for GitHub-distributed apps.
* Play Protect may ask to scan the APK — tap "Install anyway" / "Scan".
* Updates keep all scans (same package id + same signature = in-place update).

## When you're ready for Google Play

The same `release.jks` works for Play. You'd build an `.aab` (`./gradlew bundleRelease`) and we'd
switch the in-app updater off (Play handles updates itself). Say the word and I'll add that path.
