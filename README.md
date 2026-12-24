# RentPDF — Property Inspection & Handover
Native Android app by VLADI Mobile Tools & Vision — https://vladi.fi/rentpdf (planned)

## 0.2.0 development prototype
Kotlin, Jetpack Compose, Room, DataStore; Android API 26–36. No server, registration, analytics, ads or internet permission. Debug package `fi.vladi.rentpdf.dev`; public release build deliberately blocked until production requirements are implemented.

Implemented: multiple properties, configurable room lists, inspection snapshots, six inspection types, nine condition statuses, notes and repair metadata, camera/gallery imports with separately stored originals and optimized previews, locked completed reports, linked move-out checks with fresh ratings, comparison by stable room/item IDs. English, Finnish and Russian UI; language and theme settings. Calendar and documents are future modules. PDF generation, inventory, meters, keys, markup, signatures, backups, Drive, PIN/biometrics, billing/UMP, remaining translations and device QA are pending. PDF language preference is stored for the future export engine.

## Build
GitHub Actions uses JDK 17, Gradle 8.13 and SDK 36. Run locally with `./gradlew :app:testDebugUnitTest :app:assembleDebug` after installing the same tooling. CI also runs lint, compiles instrumentation tests, verifies APK signature and uploads debug APK. Instrumentation tests must be executed on a device/emulator separately. CI debug signing is temporary until a dedicated development key is configured; do not rely on updating across independently signed test APKs.

## Design baseline
Read-only reference repositories: Tarkastus Site (CI, Room, FileProvider capture, bounded image decoding), MyNest (Compose/Room/DataStore versions, separate debug/production approach), Tarkastus Cloud (PDF file naming and preview workflow), Tarkastus Pro (atomic PDF write). No changes made to these repositories.

## Data guarantees
Stable UUIDs independent of display language. Each inspection snapshots the property identity fields and room/element structure. Mutations of completed inspection items are rejected in the repository transaction. Linked move-out starts unchecked, without copying observations or photos. Comparison reports recorded differences only; no legal conclusions or automated attribution. No destructive migration fallback. The exported Room v1 schema is committed, for future migrations. Android automatic backup and device transfer are excluded; controlled encrypted backups are planned. App bundles retain all packaged language resources.

## Rename and previous test data
The GitHub repository remains `vladvastsenko/RentCheck`. New production Android application ID and future iOS bundle ID: `fi.vladi.rentpdf`; debug package `fi.vladi.rentpdf.dev`. The legacy database filename `rentcheck.db` is intentionally retained for compatibility. Existing test installs are separate apps. Keep the old app installed. Before opening the new debug app, connect ADB and run `python3 scripts/transfer-legacy.py` from this repository. It saves a private unencrypted tar archive and copies the old private database/settings/photo files into the new debug sandbox only if empty. Keep the archive secure. Do not remove the old app until you have checked data in the new one. The script requires both debug packages installed and an authorized ADB connection; it does not bypass Android app sandboxing. If the new app already has data, use backup-only and do not overwrite it.
