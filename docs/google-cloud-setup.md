# Google Cloud setup for PocketScan — every scope, exactly

Written for the project behind **`com.pocketscan.app`**. Do these in order; the whole thing is
about 10 minutes.

---

## 0. The short answer

| What | Needed? | Why |
|------|---------|-----|
| **Google Drive API** | ✅ **Enable it** | Sign-in, backup, restore, the Drive tab, deleting from Drive, the OCR text index |
| Scope `https://www.googleapis.com/auth/drive.file` | ✅ **Add it** | Read/write the files *PocketScan itself* creates — including the PocketScan folder and the sheets it makes |
| Scope `https://www.googleapis.com/auth/drive.appdata` | ✅ **Add it** | The hidden app folder that holds `pocketscan-index.json`, signatures, stamps, logos |
| **Google Sheets API** | ❌ **Not needed** | Table → Sheets uses Drive's own CSV→Sheet conversion, which is a Drive call |
| Scope `https://www.googleapis.com/auth/spreadsheets` | ❌ **Not needed** | Same reason. Adding it would make Google show a scarier consent screen for nothing |
| Scope `.../auth/drive` (full Drive) | ❌ **Do not add** | It grants access to a user's *entire* Drive. `drive.file` is strictly safer and enough |
| Scope `.../auth/userinfo.email` / `openid` | ❌ Not needed | The account email on the Profile tab comes from Drive's `about` endpoint |
| **Any ML Kit / OCR API** | ❌ Not needed | Recognition is on-device and the model comes from Google Play services, not from your Cloud project |

**So: one API to enable (Drive) and two scopes to add (`drive.file`, `drive.appdata`).**
That is the complete list. Nothing else in the app touches a Google API.

> The other services the app uses need **no** Cloud project at all: OCR (Play services), the
> update check (a public GET to GitHub), and everything else (Room, files, camera).

---

## 1. Enable the Drive API

1. <https://console.cloud.google.com/> → pick (or create) the project that owns PocketScan.
2. Left menu → **APIs & Services → Library**.
3. Search **Google Drive API** → **Enable**.
4. Do **not** enable the Sheets API. If it is already enabled, that is harmless — the app just
   never calls it.

## 2. Configure the consent screen

**APIs & Services → OAuth consent screen**

- If it is in **Testing**: add your own Google account under **Test users**, or switch the app to
  **In production**. In Testing mode only test users can sign in, and refresh tokens expire
  after 7 days — that is the usual reason "Drive stopped working after a week".
- **Scopes** → **Add or remove scopes** → add exactly these two, by pasting the URL into the
  "Manually add scopes" box if they are not in the list:

```
https://www.googleapis.com/auth/drive.file
https://www.googleapis.com/auth/drive.appdata
```

`drive.appdata` is classed as **sensitive** and `drive.file` as **non-sensitive**. For a
personal app used by you and a few people, publishing it as **External / Testing** with yourself
as a test user is fine. Publishing it publicly would require Google's verification for the
sensitive scope — not needed for private use.

## 3. Create the OAuth client (this is the part that is usually missing)

**APIs & Services → Credentials → Create credentials → OAuth client ID → Android**

- **Package name:** `com.pocketscan.app`
- **SHA-1 certificate fingerprint:** this app's release key is

```
89:37:61:D9:9D:17:30:E7:DD:6C:8C:9D:4D:1C:40:23:25:F7:6E:0A
```

If you ever sign with a different key (a new keystore, Play App Signing), add that fingerprint as
a **second** Android client — Google allows several clients for one package, and the app then
works with either signature.

There is **no client secret and no client ID to paste into the app.** Android OAuth clients are
matched by package name + signing certificate, so the app simply asks Google for a token and
Google checks those two things. That is also why a wrong SHA-1 shows up as a sign-in that fails
without a useful message.

## 4. If sign-in fails, read this

| Symptom | Cause |
|---------|-------|
| `Error 10` / `DEVELOPER_ERROR` | The SHA-1 does not match the key the APK was signed with. Re-check step 3 against the installed APK (Play Store re-signs, CI-signed APKs use the key above) |
| `Error 12501` | The user cancelled the consent dialog |
| `Error 12500` | The OAuth client is of the wrong type (it must be **Android**, not Web) |
| Sign-in works, Drive calls return **403** | Drive API not enabled (step 1), or `drive.appdata` not in the granted scopes (step 2) |
| Works for a week, then 401 | Consent screen still in **Testing** (step 2) |
| Sheets conversion refused | The account is on a Workspace domain whose admin blocks Drive conversions — the app then uploads a `.csv` instead, which opens in Sheets with one tap |

The app tells you which of these happened: **Profile → Drive backup → Diagnose** prints the token
scopes Google actually granted and flags a missing `drive.appdata`.
