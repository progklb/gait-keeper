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

## Code map
- `data/Config.kt` – region/finding arrays (the storage-key contract)
- `data/Model.kt`, `data/Store.kt` – Patient/Visit, JSON, local store, demo
- `logic/Reports.kt`, `logic/Trends.kt`, `logic/Pdf.kt` – report text, charts, PDF
- `ui/` – theme (ERL teal + copper), screens, body maps, celebration
