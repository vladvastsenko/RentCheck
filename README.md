# RentPDF — Property Inspection & Handover
Native Android app by VLADI Mobile Tools & Vision — https://vladi.fi/rentpdf (planned)

## 0.5.0 development prototype
Kotlin, Jetpack Compose, Room, DataStore; Android API 26–36. No server, registration, analytics, ads or internet permission. Debug package `fi.vladi.rentpdf.dev`; public release build deliberately blocked until production requirements are implemented.

Implemented: native PDF export and preview (A4/A3, bilingual labels, comparison photo pairs, local sharing), SHA-256 integrity and available EXIF capture dates, report revisions, handwritten signatures, key/meter/inventory records, multiple properties, configurable room lists, direct start of an inspection even without preconfigured rooms (rooms added in a draft are stored as a property template), inspection snapshots, six inspection types, nine condition statuses, notes and repair metadata, localized calendar date selection for leases, repair deadlines, actual inspection dates and handover records, camera/gallery imports with separately stored originals and optimized previews, pinch zoom and non-destructive photo markup (arrows, ellipses, rectangles, freehand and text), locked completed reports, linked move-out checks with fresh ratings, comparison by stable room/item IDs. All 25 VLADI locales have complete string catalogs for the implemented interface and PDF labels, with independent PDF language selection (Norwegian uses nb). Translations require native-speaker review. Calendar, document import and encrypted local backups are implemented. Optional Android screen-lock protection and encrypted backup sharing to available cloud providers are implemented. Direct Drive API sync, live billing/UMP and full physical-device QA are pending. All core features work offline in free mode; only debug unlocks developer Premium. No real ads or payments.

## 0.4.7 PDF presentation

New PDF layout preferences in Settings include preparer, contact details, header, footer, private PNG logo (first or all pages), page size and photo density. Per-report presentation overrides do not change the default settings or the inspection. Report types include full handover, condition, inventory, keys, damage and custom title/notes with full inspection content; the latter is not a blank free-form editor. Extracts label existing signatures as belonging to the source inspection. Comparative PDFs render aligned, paginated before/after columns and retain all source observations. Numbered photo appendix groups photos across elements, with wrapped captions, room/item references and numbered photo references in the body (technical photo metadata is stored internally, not printed). The 9-photo comparison option uses 8 cells to maintain pairs. Every page includes a page number; missing evidence photos cause explicit export failure. Full-screen native PDF preview supports pinch/pan, double tap, zoom controls and bounded bitmap decoding. No Room schema changes. Signed exchange exports remain full, use the frozen baseline only and exclude local profile/custom text. At version 0.4.7 profile preferences/logo were local only; version 0.4.9 adds them to encrypted backups. Synthetic sample PDF is produced by instrumented QA and uploaded to CI for visual inspection.

## 0.4.6 Condition comparison

The home comparison screen now allows choosing any two distinct inspections of the same property, including independent checks and clearly labelled drafts. It guides users when fewer than two inspections exist, defaults to a linked move-in or the closest earlier observation, and allows reversing the direction. Each inspection remains unchanged. On-screen results are free, with status counts, filtering, comparison of notes and repair data, side-by-side photos and key/meter/inventory records. Matching prefers preserved identities, then exact unique type/name keys (meter number for independent meters); ambiguous duplicates remain separate. Advanced comparative PDF output uses the explicitly selected pair, with both dates, revisions, draft status and the matching explanation. Signed portable documents still use only their frozen baseline. No database migration or destructive update is required.

## 0.4.5 Calendar, documents and local backup

Calendar month grid combines lease dates, inspection dates, key handover dates and repair deadlines with editable user events; local opt-in inexact daily reminders around 09:00 (Android notification permission and battery restrictions apply). Imported documents are private copies up to 100 MiB, optionally linked to a property; PDF preview is native, other files use a system viewer/share chooser. New generated PDFs have a property metadata sidecar; unlinked older PDFs remain in the global archive.

Password-encrypted local backups use the portable [RENTBACK1 format](docs/RENTBACK-v1.md), including inspection rows, photos, signatures, exchange files, reports, events and imported documents. No internal Room database files or preferences/purchase credentials are exported. Restore is available even without Premium and merges exact matches without replacing existing data; any conflict cancels the transaction. Export requires Premium. SAF allows choosing a local file provider, including a cloud provider if installed; dedicated Google Drive integration is not implemented. Secrets cannot be recovered. Limits: 2 GiB archive, 512 MiB per archive entry, 100 MiB imported documents.

## 0.4.4 planned monetization and access

Free: one active property at a time (archive without deleting history, reactivate when the slot is free), unlimited checks and photos, offline basic PDFs, on-screen comparisons and signing. Personal (€4.99 one-time) is a grant for one specific property, adding extended comparative and bilingual PDF generation. Premium (€2.99/month or €24.99/year, planned 7-day trial) permits unlimited properties and all extended features. Custom templates and Google Drive are planned; encrypted local backup export is implemented for Premium, restore for all. Free signed-file import, signing, sharing and complete final PDF generation are never gated; optional bilingual output follows the plan. Historic PDFs, existing drafts, corrections and evidence are retained on downgrade. The active Free slot is stored separately from app settings, not as a purchase entitlement; legacy installs select one property deterministically. Repository checks restrict new properties and new checks, not completion of existing drafts.

The native plans screen is available from the top bar. All 25 locales include the planned pricing and feature labels. The prototype entitlement provider returns Free for production and Premium for debug via the compile-time BuildConfig flag. No local purchase toggle, Play Billing SDK, real trial, payment, ad SDK or UMP is enabled. Connecting verified purchases, persisting/restoring a Personal grant's property binding and validating offline entitlements are separate pre-release work. Release remains deliberately blocked.

## 0.4.3 usability and PDF names

Tap anywhere on a room element card, including its condition, to open the existing full editor. Completed checks remain read-only. PDF names use `RentPDF_<property address>_<inspection date>.pdf` (property name / creation date as fallback). Independent private directories preserve previous PDFs with identical display names; old report files are still listed. Exported PDFs omit technical photo/attachment checksum strings and algorithm names. The final signed PDF retains the document checksum under its localized label, while the portable container retains all byte-level integrity checks.

## Build
GitHub Actions uses JDK 17, Gradle 8.13 and SDK 36. Run locally with `./gradlew :app:testDebugUnitTest :app:assembleDebug` after installing the same tooling. CI also runs lint, compiles instrumentation tests, verifies APK signature and uploads debug APK. Instrumentation tests must be executed on a device/emulator separately. Trusted main-branch CI APKs use a permanent development key; pull request APKs have temporary signing. Older temporary-key builds may still require data transfer.

## Design baseline
Read-only reference repositories: Tarkastus Site (CI, Room, FileProvider capture, bounded image decoding), MyNest (Compose/Room/DataStore versions, separate debug/production approach), Tarkastus Cloud (PDF file naming and preview workflow), Tarkastus Pro (atomic PDF write). No changes made to these repositories.

## Data guarantees
Stable UUIDs independent of display language. Each inspection snapshots the property identity fields and room/element structure. Mutations of completed inspection items are rejected in the repository transaction. Linked move-out starts unchecked, without copying observations or photos. Comparison reports recorded differences only; no legal conclusions or automated attribution. No destructive migration fallback. The exported Room v1 schema is retained and migrations to v2, v3, v4 and v5 are non-destructive; v3 adds optional annotation metadata and v4 adds date-only fields; v5 adds calendar events and imported document metadata. Android automatic backup and device transfer are excluded; controlled encrypted backups are implemented. App bundles retain all packaged language resources.

## Rename and previous test data
The GitHub repository is now `vladvastsenko/RentPDF` (renamed in place). New production Android application ID and future iOS bundle ID: `fi.vladi.rentpdf`; debug package `fi.vladi.rentpdf.dev`. The legacy database filename `rentcheck.db` is intentionally retained for compatibility. Existing test installs are separate apps. Keep the old app installed. Before opening the new debug app, connect ADB and run `python3 scripts/transfer-legacy.py` from this repository. It saves a private unencrypted tar archive and copies the old private database/settings/photo files into the new debug sandbox only if empty. Keep the archive secure. Do not remove the old app until you have checked data in the new one. The script requires both debug packages installed and an authorized ADB connection; it does not bypass Android app sandboxing. If the new app already has data, use backup-only and do not overwrite it.

## Portable multi-party signing
Independent ZIP snapshots, system share/import, participant roles, transparent PNG signing and acknowledgment, revision freeze, parallel decision union, conflict preservation, rejection, archive/annul, optional password-protected AES-GCM envelope, and final signed PDF are implemented in the exchange module. New signing is available from the inspection screen; received files are opened from Signing and file exchange, without subscription. See [RENT﻿PDF v1](docs/RENTPDF-v1.md) and [fixture files](docs/fixtures). This is not a qualified electronic signature or identity-verification service. Swift implementation and physical cross-device tests are pending.

### Debug build updates with different signing certificates
Older CI builds and untrusted pull request builds use temporary Android debug certificates. Trusted main-branch CI APKs now use a dedicated development key. An existing `fi.vladi.rentpdf.dev` installed from a differently signed APK cannot be updated in place. Do not uninstall it without a verified backup. With authorized ADB, run `python3 scripts/debug-data.py backup rentpdf-data.tar`, then `python3 scripts/debug-data.py verify rentpdf-data.tar`. Only after validation and obtaining the new APK, you may manually replace the old debug install, **do not open the new app yet**, then run `python3 scripts/debug-data.py restore rentpdf-data.tar` and check all data. The helper never uninstalls anything or overwrites an existing database; the private archive is unencrypted, includes database and files, and must be kept secure. This transfer has not been exercised on the user's actual device. A dedicated development signing key is recommended for future test updates.

### 0.4.8 — inventory and handover
Expanded inventory editor (category, manufacturer, model, serial, code, estimated value / currency); record photos for inventory, meters and keys share the existing private photo store with SHA-256 and capture metadata. All additions work offline. Barcode/QR uses the MyNest ZXing pixel decoding approach; local OCR uses the MyNest Tesseract architecture with pinned English, Finnish, Russian, German and French models. OCR results are reviewed before saving; only empty clearly labelled model/serial fields are suggested. No automatic external lookup. User-added OCR text is copied to the comment only on confirmation.
Room schema 6 adds columns and a record photo table with a composite foreign key. Migration does not discard old inspections. Portable and backup format extensions documented in docs/RENTPDF-v2.md and docs/RENTBACK-v2.md; v1 imports preserved. Record photos appear in local, comparison and signed PDFs. Editing of existing records and addition of record photos in shared drafts advance their revision; room/photo annotations are unchanged. Record photos have view, integrity check and removal, not markup tools yet.

### 0.4.9 — protection and portable backup preferences
Optional access protection in Settings for every plan uses Android device
credentials (PIN, pattern or password) and strong biometrics, following MyNest.
Enabling and disabling require system authentication. Locks on startup, screen
off and after a minute in the background. Private content is not mounted before
the first unlock; a modal preserves working drafts during relock. Secure window
prevents screenshots/recents previews when protection is enabled. This is a UI
access gate, not separate database encryption; no PIN/biometric verifier is saved
by the application. Device credential recovery is handled by Android.

Premium encrypted backup export includes presentation preferences and referenced
PDF logo (logical payload [v3](docs/RENTBACK-v3.md), reads v1/v2). Restore is
available on all plans; optional display/PDF settings require explicit confirmation.
Android's file picker permits local or available cloud document providers.
An additional encrypted-file share action supports Google Drive and other
installed share targets; only encrypted bytes are shared, user selects the
destination. No Drive API/OAuth, automatic upload/sync or server. Real Google
Drive account/provider behavior and actual device biometric hardware require
physical device testing. No billing or ads enabled.

### 0.5.0 — reusable inspection templates
Premium users may create, edit, duplicate or delete reusable room/element
layouts, or save the structure of an existing inspection as a new template.
Select the property room list or a saved template when starting an independent
inspection. Applying a template snapshots its stable room and element
identifiers and default unchecked statuses without copying observations, photos,
inventory or signatures. The original property room list is not overwritten.
For move-out linked to a completed template-based move-in, the frozen move-in
layout takes precedence and remains usable without Premium, even after the
template is edited or deleted. New rooms added to a template-derived inspection
remain in that inspection; ordinary property-based inspections retain existing
room-list behavior. Editing a template never changes existing inspections.
Room schema 7 adds the template table and a nullable source marker. Encrypted
backup v4 ([specification](docs/RENTBACK-v4.md)) carries reusable templates and
source markers; old v1–v3 imports remain supported. Signed RENTPDF formats are
unchanged. All payment and advertising providers remain disabled.

## RentPDF visual identity

The original user-supplied PNGs are kept at the repository root. Android packages the identical icon and portrait welcome artwork in drawable-nodpi; the landscape promotional banner is for the website only and is not included in the APK. The application uses teal #086B73, deep ocean #073F46, warm sand #795E35 and paper ivory #F8F5EF, with accessible dark-theme counterparts and unchanged semantic condition colors. The PDF header uses the same teal accent.

## 0.6.0 — complete draft editing and signed PDF options

Inspection drafts can rename, duplicate and delete rooms without changing the property layout or earlier completed reports. Duplicating copies the checklist structure with new identities, not observations or photos. Portable drafts can add, rename, copy and remove rooms, add/remove items, edit all observation and repair fields, add/edit/delete inventory, key and meter records, capture/import/remove photos, and remove attachments. Every operation advances portable revision history; unreferenced assets are removed only from the private draft, while baseline and shared evidence is retained. Ready and signed documents remain frozen; corrections require a new revision. Signed PDF exports offer independent primary/secondary languages (bilingual entitlement), A4/A3 and photo counts; signed content and participant decisions are unchanged. Existing v1/v2 portable formats and Room schema v7 remain compatible. Ads and real payments remain disabled.

## 0.6.1 — property gallery and user-selected backup folders

Property cards link to a dedicated photo gallery. Capture and multi-image import preserve the original bytes, verify decodability, store the detected MIME type and SHA-256, retain capture/addition dates internally and support zoom, sharing and confirmed deletion. Images are property-linked document assets, so they are also accessible in Documents and existing encrypted backups; no Room schema or portable-format migration is required. Property photographs are not automatically inserted into signed inspection snapshots. Inspection photos remain independent.

Premium backup export can retain an explicitly selected Android Storage Access Framework tree URI and use that folder again, without an account or app-managed cloud credentials. The backup is encrypted and completed locally before copying to a new provider document. Providers that do not offer folder access (including some Google Drive installations) still work via the existing Android file picker/share flow. The URI and permission are specific to the device and are never exported in a backup. No automatic synchronization or direct Google Drive OAuth/API integration is enabled. Billing, ads and public release remain disabled by design.


## 0.6.2 — simpler photo presentation

Technical photo dates, SHA-256 strings and per-photo integrity controls are no longer displayed in room inspections, inventory/keys/meters, property galleries or portable document photo views. Gallery cards show the image and relevant actions instead of generated filenames. New PDFs keep numbered photo references, room/item or record names, before/after labels and annotation indicators, without photo capture/addition metadata. Original files, internal dates, hashes, integrity validation and existing signed documents/PDFs are unchanged. Whole-document integrity verification remains available with a clearer localized label.

Device protection now uses the branded welcome as the secure lock overlay. When the activity is resumed, Android authentication opens automatically once per lock. Cancelling leaves a retry button on the same welcome; unavailability still shows a recovery message. After initial authentication the app enters the home screen without a second splash. The original security gate, Android credentials, screen-off/timeout policy and preservation of in-progress drafts are retained.


## 0.7.0 — separate-device signatures and Premium lease constructor

New documents use portable format [RENTPDF v3](docs/RENTPDF-v3.md).
Each device can sign for one participant per document; local role
reservations persist across restarts/revisions. V3 decisions carry opaque,
document-scoped device tags and merges reject duplicate device tags.
Addressed invitation files and signed return copies use the property address,
localized participant role/name, status and revision instead of random
filenames. Signed legacy documents are preserved; to obtain new signatures,
create a v3 revision. A separate Premium lease agreement constructor uses
the selected property, dates, rents, deposit and user-authored terms, and
the shared portable signing/PDF pipeline. Import and signing remain free.
The format and fixtures are platform-neutral for later Swift/iOS or desktop
implementations. Device separation is a client-side offline restriction,
not physical-device attestation. No mandatory registration, ads or live payments.

## Cross-platform development

The existing Android 0.7.0 format is preserved. Native Apple development
starts in `ios/RentPDFCore` with a Swift canonical JSON/hash codec,
document-scoped device-tag derivation and the compatible encrypted envelope.
The independent Python suite verifies shared fixtures and malformed packages
on Windows, macOS and Linux. The cross-platform GitHub Actions workflow also
runs Swift unit tests and compiles the library for iOS Simulator.
See [cross-platform implementation and acceptance plan](docs/CROSS-PLATFORM.md).
The iOS application, full portable importer/signing UI and desktop apps are
not yet implemented; no physical inter-device compatibility claims are made.
