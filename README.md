# Gait Keeper

Native Android (Kotlin + Jetpack Compose) version of the equine physio assessment
prototype in `docs/equine-assessment-offline.html`, built to the developer handoff in `docs/`.

## What it does
- Patients: create, edit, open, two-tap delete, demo patient (Bella).
- Tabs: Gait, Conformation, Palpation (lateral / ventral / tendons), ROM (lateral / dorsal),
  Treatment, Trends, Report — same rules, keys and wording as the prototype.
- Carry-forward of scores into each new visit; Save visit stores it, clears the form and
  shows a random celebration.
- Clinical report + owner summary (editable, copy), native A4 PDFs (save or share) with the
  practice header and trend charts.
- Owner summary uses she / he / they from the patient's sex (new optional `sex` field).
- Fully offline, no INTERNET permission, no analytics; data in app-private storage, excluded
  from cloud/device backup.

## Installing
Download the latest **`gait-keeper-X.Y-android.apk`** from the
[releases page](https://github.com/progklb/gait-keeper/releases) on your Android phone or tablet
(Android 8.0 or newer) and open it.

- Android asks you to allow installs from the app you downloaded it with (your browser or Files).
  Allow it once, then tap **Install**. This shows up because the app comes from GitHub rather than
  the Play Store.
- Google Play Protect may say it doesn't recognise the app. Tap **More details → Install anyway**.
- Each new version installs over the old one and keeps all your patients. Export a backup first
  anyway (Patients → *Backup & move devices*).

## Moving data between devices
Patients → *Backup & move devices*: **Export backup** (save a file), **Send to device**
(share sheet: Quick Share, email, Drive…) and **Import backup**. The file is the prototype's
format `{app:'equine-physio', v:1, patients:[…]}`, so web backups import unchanged.
Import merges by patient id and the newer `upd` wins.

## Build
JDK 17 at `/opt/homebrew/opt/openjdk@17`:

    JAVA_HOME=/opt/homebrew/opt/openjdk@17 ./gradlew --offline assembleDebug testDebugUnitTest

`assembleRelease` is signed with the debug key for sideloading; use a real key before any
store upload.

## How to release
1. Write the notes in `docs/releases/vX.Y.md` and bump `versionCode` / `versionName` in
   `app/build.gradle.kts`.
2. Create an annotated tag `vX.Y` and push `main` with its tags (in Fork, tick **Push all tags**).
3. The *Release* GitHub Actions workflow publishes the release with those notes, runs the tests,
   builds the APK on GitHub's machines and attaches it as `gait-keeper-X.Y-android.apk`.

Signing: if the `ANDROID_SIGNING_KEYSTORE` secret (a base64 keystore) is set, releases are signed with
it. Without it, GitHub signs with a fresh debug key: the APK installs fine, but not over a copy signed
with a different key, so uninstall that copy first (export a backup before). The run shows a warning
when the key differs from earlier releases. Run the workflow by hand (*Actions → Release → Run workflow*) for a test build:
it uploads the APK as a run artifact and publishes nothing. Give it an existing release's tag (e.g.
`v0.8`) to build from the chosen branch and attach the APK to that release instead.

Screenshots in `docs/screenshots/` come from `scripts/screenshots.sh`, which uses a separate
trial copy of the app and only the invented demo patient.

## Code map
- `data/Config.kt` – region/finding arrays (the storage-key contract)
- `data/Model.kt`, `data/Store.kt` – Patient/Visit, JSON, local store, demo
- `logic/Reports.kt`, `logic/Trends.kt`, `logic/Pdf.kt` – report text, charts, PDF
- `ui/` – theme (ERL teal + copper), screens, body maps, celebration
