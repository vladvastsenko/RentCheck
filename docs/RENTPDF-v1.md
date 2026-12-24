# RENTPDF interoperable exchange format — version 1

Status: Android implementation and independent fixtures; Swift implementation is not yet available. No server, account, network synchronization or digital identity service is involved. A package is a portable snapshot independent of the source inspection and of Room. A source inspection can continue to be edited without changing an already-exported package. A new exchange document has its own UUID. The original source signatures from the older app are **not** carried forward as verified decisions.

## Transport

Extension: `.rentpdf`. MIME: `application/vnd.vladi.rentpdf+zip`. Plain form is a standard ZIP, containing only regular files; do not emit explicit directory entries. Paths use ASCII and forward slashes. Import must reject unsupported versions, absolute/relative traversal, duplicate or unrecognized paths, malformed/oversize JSON, incorrect CRC, missing assets and checksum mismatches. File order, ZIP timestamps and compression are not significant. Android accepts up to 3,000 entries, 100 MiB per binary asset, 16 MiB per JSON file, and 512 MiB total expanded data. Files are staged in a private directory; validated archives are persisted by atomic replacement. No files are extracted into external/shared storage.

Required files:
* `manifest.json`: formatVersion (integer 1), documentId (lowercase canonical UUID), revision (positive integer), contentSha256 (64 lowercase hex characters), createdAt (UTC ISO instant), title, ready (boolean), sent (boolean), lifecycle (ACTIVE/ANNULLED/ARCHIVED).
* `document.json`: inspection, baseline (inspection or null), attachments (array), annotations (array), history (array). Inspection fields and nested room/item/record/photo arrays are described by the reference fixture and encoder below. The source property UUID and stable room/item/record identifiers are preserved. User values and decimal readings are strings to avoid binary floating-point differences. Photo captureMetadata is optional raw camera metadata, not trusted timestamp. addedAt and createdAt are ISO UTC instants.
* `participants.json`: object with participants array, each containing id (UUID), name, role (OWNER/TENANT/REPRESENTATIVE/INSPECTOR/WITNESS/CUSTOM), customRole (nonempty for CUSTOM, empty otherwise). Participant order is meaningful and covered by the digest.
* `signatures.json`: object with decisions array. Each decision has id, participantId, documentId, revision, contentSha256, decision (SIGN/REJECT), acknowledged (boolean), at (UTC instant), reason (empty for SIGN, nonempty for REJECT), path and sha256 (null for REJECT). One decision per participant for a given revision. SIGN requires affirmative acknowledgment and a PNG at signatures/<decision UUID>.png. The image is a transparent background with handwritten strokes, not proof of identity. Date/time comes from the signing device clock.
* `checksums.json`: object with files object mapping **every** other ZIP path to SHA-256 of exact file bytes, excluding itself. This detects corruption, not malicious authorship; the digest list is not a trusted signature.
* `photos/<sha256>.img`: original image bytes (content-addressed); the associated photo object contains id, path, sha256, addedAt, captureMetadata. Repeated original bytes are deduplicated.
* `annotations/<sha256>.img`, `attachments/<sha256>.bin`: optional assets referenced in the corresponding immutable array by objects containing path and sha256; additional metadata is retained. Android supports adding attachments before signing, viewing through an installed app, listing their digests in the final PDF, and displaying annotated images. Creating annotations is planned. Attachment metadata may include id, name and mimeType.
* `reports/<sha256>.pdf`: optional derived PDFs after signing. The file hash and checksum protect exact bytes, not whether the PDF is a faithful rendering. Generate a fresh final PDF locally if needed. Reports do not affect the signed digest.

## Canonical bytes and signed content

Canonical JSON is intentionally smaller than general JSON/JCS to make an independent Swift implementation straightforward. All field/object keys are ASCII matching `[A-Za-z0-9_./-]+`. Sort keys in ASCII lexicographic order, arrays keep their order. No insignificant whitespace, BOM, trailing newline, duplicate keys, floating-point, NaN or exponent representation; integer values are decimal with no leading zeroes, no negative zero. Use only signed 64-bit integers, true, false, null, strings, arrays and objects. Strings retain exact Unicode scalar values (no normalization), encode as UTF-8, escape quote and backslash, and escape all U+0000–U+001F as lowercase `\u00xx` (including newline). Do not escape slash or other Unicode. Reject invalid UTF-8 and unpaired UTF-16 surrogates. Maximum nesting depth is 64. Every JSON entry must be canonical on disk, including the checksum manifest.

The digest is SHA-256 of canonical UTF-8 bytes of exactly:
```json
{"document":{...},"documentId":"...","participants":{"participants":[...]},"revision":1}
```
The document includes original asset digests, observations, baseline, parties via the participants object, and the draft history. Neither signature decisions nor manifest lifecycle/transport flags nor derived PDF bytes are part of this digest. A decision explicitly binds to documentId, revision and contentSha256; no cryptographic private key or qualified signature is claimed. UUIDs are canonical lowercase; UTC ISO timestamps use Java Instant spelling (Z, fractional seconds absent or 3/6/9 digits as needed). Swift should emit the same form.

## State machine and merging

Before preparing to sign, changes to observations, photos and participant list create a new revision and append a history event containing id, at, action and parentSha256. CREATE has null parent. The revision is immutable after ready; the first signature and every subsequent signature are bound to that same digest. Corrections require a new revision with no decisions, with the original copy retained. Status is derived: draft; ready; waiting (after sharing); partial; signed by all; rejected (any refusal); annulled/archived (lifecycle). For shared copies, only union decisions after checking all three identity fields. Identical participant decisions are idempotent. Nonidentical decisions for the same participant or divergent lifecycle/revision/content are conflicts; do not auto-pick a winner. Android retains the local copy and prompts to save the other copy separately or cancel. There is no automatic merge of concurrent edits and no synchronization. Imported derived reports are not authoritative. Local draft editing currently supports condition, note, original photograph, participant changes. Existing source inspections retain their own Room data.

## Optional encrypted wrapper

Plain ZIP remains the default. Encrypted `.rentpdf` starts with exactly 9 ASCII bytes `RENTPDFE1`, then 16 random salt bytes, 12 random nonce bytes, then ciphertext of the **entire ZIP**, with the 16-byte GCM authentication tag appended. No lengths or JSON header. The first 37 bytes (magic, salt, nonce) are authenticated additional data (AAD). Key: PBKDF2-HMAC-SHA256 with 600,000 iterations, salt above, 32-byte output, password encoded as exact UTF-8 (no normalization). AES-256-GCM, 96-bit nonce, 128-bit tag. Generate salt and nonce from secure random every time. Android requires eight characters for encryption, does not transmit or store the password, and limits plaintext ZIP to 64 MiB in encrypted mode. Import must authenticate all ciphertext before parsing or accepting any ZIP bytes; never save an unauthenticated package. Exchange password separately. This provides confidentiality and authenticated encryption, not signer identity or legal validation.

## Interop fixtures

`scripts/generate-exchange-fixtures.py` is an independent, reproducible Python reference encoder. Files in `docs/fixtures` use fictional participants and synthetic PNGs, not real signatures. 
* v1-ready.rentpdf: three participants, unsigned, Unicode/escaping test, one image.
* v1-signed-a.rentpdf: one signature.
* v1-signed-b.rentpdf: two different signatures, same digest; merging with A must yield three.
* v1-signed-conflict.rentpdf: distinct decision for A's participant; must not overwrite it.
* v1-different-revision.rentpdf: different revision and content; must not merge.
* v1-encrypted.rentpdf: independently generated AES-GCM envelope; test password Test-ÄΩ-12345. Never reuse the fixture salt/nonce in production.
* canonical-payload.json and canonical-payload.sha256: exact reference bytes and expected digest (no newline in JSON).
Android instrumentation reads fixtures directly and tests canonicalization, merging, duplicate import, rejection, revisions, transparent PNG and PDF rendering. Physical Android-to-Android, Android-to-iOS and iOS-to-iOS tests require actual devices and a future Swift implementation.
