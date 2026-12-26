# RentPDF cross-platform implementation plan

**Single interchange contract:** the existing RENTPDF v1-v3 and RENTBACK
v1-v4 specifications. All clients read and write the same file format, not a
copy of an Android database. The extension remains `.rentpdf` and the MIME
type remains `application/vnd.vladi.rentpdf+zip`. A final PDF remains a
normal PDF viewable on any platform.

## Current implementation and boundaries

| Platform | Status |
| --- | --- |
| Android | Native app, complete current portable workflow; v1-v3 reader, v3 signing |
| iOS / iPadOS | Native Swift package started; canonical JSON, SHA-256, document-scoped tag derivation, AES-GCM password envelope. No app UI, archive importer, signing or PDF rendering yet |
| macOS | Same Swift package, independent fixture tests and future native client |
| Windows/Linux | Independent Python format conformance suite; no desktop app or file-opening integration yet |
| Browser | No implementation; optional later, not required for offline handoffs |

The Swift library is deliberately not exposed as a signing client yet. A
hash match is not sufficient to make a document safe to present for
signature. Implement archive parsing and complete semantic/asset validation,
then ensure every signed field is displayed to the recipient. Do not
silently ignore unsupported extensions or sign a partially rendered document.

## Implementation stages

1. **Foundation:** run shared byte/hash vectors and independent encrypted ZIP
   tests on Android, Windows, Linux and macOS; compile the Swift library for
   iOS Simulator. Do not change the v3 wire format or migrate Android data.
2. **Native Apple import and review:** register the file type using an exported
   UTType conforming to public.data, with the exact extension and MIME above.
   Accept Files/share/open-in and provider URLs by copying into private staging;
   enforce all ZIP path, CRC, size, schema, asset and canonical validation
   before persistence. Support encrypted and plain packages and v1-v3 reads.
   Test round trips against the existing Android fixtures.
3. **Free signing and exchange:** bind an installation UUID locally outside
   synchronized and portable backups, retain participant reservations across
   revisions, reject a duplicate document-scoped device tag and conflicting
   decisions, respect addressed invitations, and retain conflicting copies.
   Provide signature canvas/acknowledgment, refusal, status and named return
   files. Use a durable, atomic role reservation before accepting a decision.
   This is a client-side offline restriction, not proof of physical-device
   separation or identity. Do not invent a new cloud authentication scheme.
4. **PDF export:** native Apple PDF rendering with all immutable fields, original
   evidence and signatures. Keep language, paper size and photo density
   independent of content; signed hashes must match across clients, not the
   PDF layout bytes. Treat incoming derived PDFs as non-authoritative.
5. **Editor, local storage and Premium:** match Android feature/plan boundaries,
   user-authored lease terms, inspections, galleries and portable backup.
   Receiving/viewing/signing/returning signed files stays free. Platform billing
   is separate; don't package one OS's purchase credentials in documents.
6. **Optional other clients:** consider Windows/macOS desktop and browser
   recipient support using the same contract. No server, account, mandatory
   upload or web dependency for offline exchange. Decide delivery/network
   and privacy architecture separately before implementing any online service.

## Required acceptance matrix before advertising interoperability

- Android → iPhone/iPad and iPhone/iPad → Android: ready invitation, partially
  signed return, final signature, rejection and password-protected package.
- Same-platform handoffs and parallel decisions; reimport idempotence.
- Role restriction, duplicate tag conflict, incompatible revision, original
  content preserved, recipient on a different device from originator.
- Lease and move-in/out inspection; Unicode, line breaks, date-only fields,
  record photos, annotations, attachments and bilingual PDF.
- Interrupted import, unsafe paths, duplicate entries, wrong password,
  unsupported formats, oversized and corrupted files; existing data unchanged.
- Windows/macOS/Linux: validation against the same vectors and, when there is
  a desktop UI, equivalent signing and exchange cases. PDF opens without
  installing RentPDF.

Physical-device tests are mandatory; a successful CI run alone does not certify
interoperation of released applications.

## Developer checks

```sh
python -m pip install cryptography==50.0.0
python scripts/test-interop.py
# On macOS with Xcode:
swift test --package-path ios/RentPDFCore
```

The Python checks are independent of Android and do not render or fully validate
inspection semantics. The Swift library is a native foundation, not a complete
document importer. Fixture data is fictional. CI uses the same checked-in
fixtures and never requires real leases, signatures or accounts.
