# RENTBACK1 — logical payload version 3
The encrypted envelope and logical database fields remain unchanged from v2.
When presentation preferences are exported, both manifest.json and data.json use
version 3. Older clients must reject version 3, not silently discard settings.
Version 1 and version 2 remain accepted by the new reader.

data.json adds a presentation object with UTF-8 strings: name (120 characters),
theme (system/light/dark), language, pdfLanguage (system or supported ISO language
code), pdfSecondLanguage (empty or supported language code). Norwegian Bokmål is
nb. Nested profile: preparedBy (120), contact (200), header and footer (180 each,
normalized whitespace), logo (empty or UUID.png), logoAllPages (boolean), paper
(A4/A3), photosPerPage (2/4/6/9/12). The single referenced logo if nonempty must
be an authenticated PNG entry files/pdf-profile/UUID.png, maximum 16 MiB and
1200 × 1200 pixels. No other logo entries are allowed. The manifest includes its
size and SHA-256 integrity value exactly as for other files.

Restore validates the full archive and merges records/files without overwriting
conflicting data. Applying the optional presentation preferences is a separate
explicit user decision after record restoration. Existing security configuration,
device screen credential/biometrics, reminder permission, purchases, active
property, URI permissions, caches and internal database files are not included.
