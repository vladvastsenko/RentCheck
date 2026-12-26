#!/usr/bin/env python3
"""Independent byte-level checks for RENTPDF exchange. No Android dependency.

This is a conformance/test tool, not a production importer or identity verifier.
It checks transport, canonical bytes, content hashes, references and decision
unions; it does not render photos, validate full inspection semantics or sign.
"""
import hashlib
import io
import json
import re
import unittest
import uuid
import zipfile
from pathlib import Path

from cryptography.exceptions import InvalidTag
from cryptography.hazmat.primitives.ciphers.aead import AESGCM

FIXTURES = Path(__file__).resolve().parents[1] / "docs" / "fixtures"
ROOTS = {"manifest.json", "document.json", "participants.json", "signatures.json", "checksums.json"}
SHA = re.compile(r"[0-9a-f]{64}")
PATH = re.compile(r"(photos|annotations)/[0-9a-f]{64}\.img|attachments/[0-9a-f]{64}\.bin|reports/[0-9a-f]{64}\.pdf|signatures/[0-9a-f-]{36}\.png")
MAX_JSON, MAX_ASSET, MAX_TOTAL = 16 << 20, 100 << 20, 512 << 20


def require(condition, message):
    if not condition:
        raise ValueError(message)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def canonical(value, depth=0):
    def quoted(s):
        return '"' + ''.join('\\' + c if c in '"\\' else '\\u%04x' % ord(c)
                            if ord(c) < 32 else c for c in s) + '"'
    if value is None:
        return "null"
    if type(value) is bool:
        return "true" if value else "false"
    if type(value) is int:
        require(-(2**63) <= value < 2**63, "integer range")
        return str(value)
    if type(value) is str:
        return quoted(value)
    require(depth < 64, "nesting limit")
    if type(value) is list:
        return "[" + ",".join(canonical(v, depth+1) for v in value) + "]"
    require(type(value) is dict, "unsupported JSON value")
    require(all(re.fullmatch(r"[A-Za-z0-9_./-]+", k) for k in value), "invalid key")
    return "{" + ",".join(quoted(k)+":"+canonical(value[k], depth+1) for k in sorted(value)) + "}"


def encode(value):
    return canonical(value).encode("utf-8", errors="strict")


def parse(raw):
    require(2 <= len(raw) <= MAX_JSON, "JSON size limit")
    # The byte scan prevents excessively deep JSON reaching the parser.
    depth = 0
    quoted = escaped = False
    for b in raw:
        if quoted:
            if escaped:
                escaped = False
            elif b == 92:
                escaped = True
            elif b == 34:
                quoted = False
        elif b == 34:
            quoted = True
        elif b in (91, 123):
            depth += 1
            require(depth <= 64, "nesting limit")
        elif b in (93, 125):
            depth -= 1
            require(depth >= 0, "invalid JSON")
    require(depth == 0 and not quoted, "invalid JSON")
    value = json.loads(raw.decode("utf-8", errors="strict"))
    require(type(value) is dict and encode(value) == raw, "noncanonical JSON")
    return value


def canonical_uuid(value):
    require(str(uuid.UUID(value)) == value, "invalid UUID")
    return value


def decrypt_envelope(raw, password):
    require(raw.startswith(b"RENTPDFE1") and 53 <= len(raw) <= 37 + (64 << 20) + 16,
            "encrypted envelope size or magic")
    header, ciphertext = raw[:37], raw[37:]
    key = hashlib.pbkdf2_hmac("sha256", password.encode("utf-8"), header[9:25], 600000, 32)
    return AESGCM(key).decrypt(header[25:37], ciphertext, header)


def read_package(source):
    """Read plain ZIP fixtures with bounds and CRC checks, never extract to disk."""
    with zipfile.ZipFile(source) as archive:
        infos = archive.infolist()
        names = {i.filename for i in infos}
        require(len(infos) == len(names) <= 3000 and ROOTS <= names, "ZIP entries")
        require(sum(i.file_size for i in infos) <= MAX_TOTAL, "expanded size")
        hashes, json_bytes = {}, {}
        for i in infos:
            name = i.filename
            require(not i.is_dir() and (name in ROOTS or PATH.fullmatch(name)), "invalid path")
            require(0 <= i.file_size <= (MAX_JSON if name in ROOTS else MAX_ASSET), "entry size")
            # zipfile verifies the CRC at EOF. Assets are streamed instead of retained in memory.
            h = hashlib.sha256()
            total, chunks = 0, []
            with archive.open(i) as stream:
                while chunk := stream.read(65536):
                    total += len(chunk)
                    require(total <= i.file_size, "entry size mismatch")
                    h.update(chunk)
                    if name in ROOTS:
                        chunks.append(chunk)
            require(total == i.file_size, "entry size mismatch")
            hashes[name] = h.hexdigest()
            if name in ROOTS:
                json_bytes[name] = b"".join(chunks)
        values = {name: parse(raw) for name, raw in json_bytes.items()}
    manifest, document, parties, signatures, checksums = (values[name + ".json"] for name in
        ("manifest", "document", "participants", "signatures", "checksums"))
    require(checksums["files"] == {p: h for p, h in hashes.items() if p != "checksums.json"}, "checksum mismatch")
    version, revision = manifest["formatVersion"], manifest["revision"]
    require(type(version) is int and version in (1, 2, 3), "unsupported version")
    require(type(revision) is int and 1 <= revision < 1000000, "invalid revision")
    doc_id = canonical_uuid(manifest["documentId"])
    payload = dict(documentId=doc_id, revision=revision, document=document, participants=parties)
    content = digest(encode(payload))
    require(manifest["contentSha256"] == content, "content hash mismatch")
    people = [canonical_uuid(p["id"]) for p in parties["participants"]]
    require(len(people) == len(set(people)) <= 500, "duplicate participant")
    decisions = signatures["decisions"]
    require(type(manifest["ready"]) is bool and type(manifest["sent"]) is bool, "flags")
    require(not manifest["sent"] or manifest["ready"], "sent draft")
    require(not manifest["ready"] or people, "ready without participants")
    require(not decisions or manifest["ready"], "decisions on draft")
    require(manifest["lifecycle"] in ("ACTIVE", "ANNULLED", "ARCHIVED"), "lifecycle")
    require(manifest["title"] == document["inspection"]["propertyName"], "title mismatch")
    if version == 3:
        require(document.get("signingPolicy") == "ONE_DEVICE_PER_PARTICIPANT", "signing policy")
        require(manifest["documentType"] == ("LEASE" if "leaseAgreement" in document else "INSPECTION"), "document type")
        if "recipientId" in manifest:
            require(manifest["ready"] and manifest["recipientId"] in people, "recipient")
    else:
        require(not {"leaseAgreement", "signingPolicy"} & document.keys() and "recipientId" not in manifest, "version extension")
    refs = set()

    def asset(ref, folder, ext):
        h = ref["sha256"]
        require(SHA.fullmatch(h) and ref["path"] == f"{folder}/{h}.{ext}", "invalid asset reference")
        require(hashes.get(ref["path"]) == h, "missing or altered asset")
        refs.add(ref["path"])

    for inspection in [document["inspection"], document["baseline"]]:
        if inspection is None:
            continue
        for room in inspection["rooms"]:
            for item in room["items"]:
                for photo in item["photos"]:
                    asset(photo, "photos", "img")
        for record in inspection["records"]:
            require(version >= 2 or not ({"photos", "inventory"} & record.keys()), "unsupported inventory")
            for photo in record.get("photos", []):
                asset(photo, "photos", "img")
    for annotation in document["annotations"]:
        asset(annotation, "annotations", "img")
    for attachment in document["attachments"]:
        asset(attachment, "attachments", "bin")
    for d in decisions:
        canonical_uuid(d["id"])
        require(d["participantId"] in people and d["documentId"] == doc_id
                and type(d["revision"]) is int and d["revision"] == revision and d["contentSha256"] == content, "decision linkage")
        if d["decision"] == "SIGN":
            path = "signatures/" + d["id"] + ".png"
            require(d["acknowledged"] is True and d["reason"] == "" and d["path"] == path
                    and path in hashes and hashes[path] == d["sha256"], "signature asset")
            refs.add(path)
        else:
            require(d["decision"] == "REJECT" and d["acknowledged"] is False
                    and bool(d["reason"].strip()) and d["path"] is None and d["sha256"] is None, "invalid rejection")
    validate_union(decisions, version)
    for path in names - ROOTS:
        if path.startswith("reports/"):
            require(path == "reports/" + hashes[path] + ".pdf", "report hash")
        else:
            require(path in refs, "unreferenced asset")
    return manifest, decisions


def validate_union(decisions, version):
    for key in ("id", "participantId"):
        require(len({d[key] for d in decisions}) == len(decisions), "duplicate " + key)
    if version == 3:
        tags = [d["deviceTag"] for d in decisions]
        require(all(SHA.fullmatch(tag) for tag in tags) and len(set(tags)) == len(tags), "duplicate or invalid device tag")
    else:
        require(all("deviceTag" not in d for d in decisions), "unsupported device tag")


def union(left, right):
    lm, ld = left
    rm, rd = right
    for key in ("documentId", "revision", "contentSha256", "formatVersion", "lifecycle"):
        require(lm[key] == rm[key], "incompatible copies: " + key)
    merged = {d["participantId"]: d for d in ld}
    for incoming in rd:
        key = incoming["participantId"]
        require(key not in merged or encode(merged[key]) == encode(incoming), "participant conflict")
        merged[key] = incoming
    result = list(merged.values())
    validate_union(result, lm["formatVersion"])
    return result


class InteropTests(unittest.TestCase):
    def fixture(self, name):
        return read_package(FIXTURES / (name + ".rentpdf"))

    def test_hash_vectors(self):
        for path in FIXTURES.glob("*canonical-payload.json"):
            raw = path.read_bytes()
            self.assertEqual(encode(parse(raw)), raw)
            self.assertEqual(digest(raw), path.with_suffix(".sha256").read_text().strip())

    def test_all_plain_archives(self):
        for path in sorted(FIXTURES.glob("*.rentpdf")):
            if path.name != "v1-encrypted.rentpdf":
                with self.subTest(path=path.name):
                    read_package(path)

    def test_parallel_union_and_conflicts(self):
        old_a, old_b = self.fixture("v1-signed-a"), self.fixture("v1-signed-b")
        self.assertEqual(len(union(old_a, old_b)), 3)
        for name in ("v1-signed-conflict", "v1-different-revision"):
            with self.assertRaises(ValueError):
                union(old_a, self.fixture(name))
        a, b = self.fixture("v3-owner-signed"), self.fixture("v3-tenant-signed")
        self.assertEqual(len(union(a, b)), 2)
        self.assertEqual(len(union(a, a)), 1)
        with self.assertRaises(ValueError):
            union(a, self.fixture("v3-same-device-conflict"))
        self.assertEqual(len(a[1]), 1)
        invitation = self.fixture("v3-tenant-invitation")
        self.assertEqual(invitation[0]["recipientId"], b[1][0]["participantId"])
        self.assertEqual(invitation[0]["contentSha256"], a[0]["contentSha256"])
        lease = self.fixture("v3-lease-signed")
        self.assertEqual(lease[0]["documentType"], "LEASE")
        self.assertEqual(len(lease[1]), 2)

    def test_encrypted_envelope(self):
        raw = (FIXTURES / "v1-encrypted.rentpdf").read_bytes()
        password = "Test-ÄΩ-12345"
        self.assertEqual(read_package(io.BytesIO(decrypt_envelope(raw, password))), self.fixture("v1-ready"))
        with self.assertRaises(InvalidTag):
            decrypt_envelope(raw, "wrong-password")
        for index in (10, 26, 40, len(raw)-1):
            changed = bytearray(raw)
            changed[index] ^= 1
            with self.assertRaises(InvalidTag):
                decrypt_envelope(bytes(changed), password)

    def test_noncanonical(self):
        for raw in [b'{"a":1,"a":1}', b'{"a":1.0}', b'{"a":-0}', b'{"a": 1}',
                    b'{"a":"\\n"}', b'{"a":"\\ud800"}', b'{"a":"\xff"}',
                    b'{"a":9223372036854775808}', b'{"a":' + b'['*64+b'0'+b']'*64+b'}']:
            with self.subTest(raw=raw):
                with self.assertRaises(ValueError):
                    parse(raw)

    def test_corruption_and_path_traversal(self):
        with zipfile.ZipFile(FIXTURES/"v3-tenant-invitation.rentpdf") as z:
            files = {name: z.read(name) for name in z.namelist()}
        for corruption in ("altered", "traversal", "duplicate", "version", "content"):
            modified = files.copy()
            if corruption == "altered":
                modified["document.json"] += b" "
            elif corruption == "traversal":
                modified["../secret"] = b"x"
            elif corruption == "version":
                m = parse(modified["manifest.json"])
                m["formatVersion"] = 4
                modified["manifest.json"] = encode(m)
            elif corruption == "content":
                m = parse(modified["manifest.json"])
                m["contentSha256"] = "0"*64
                modified["manifest.json"] = encode(m)
            if corruption in ("version", "content"):
                modified["checksums.json"] = encode(dict(files={n: digest(v) for n,v in modified.items() if n != "checksums.json"}))
            output = io.BytesIO()
            with zipfile.ZipFile(output, "w") as archive:
                for name, value in modified.items():
                    archive.writestr(name, value)
                if corruption == "duplicate":
                    import warnings
                    with warnings.catch_warnings():
                        warnings.simplefilter("ignore", UserWarning)
                        archive.writestr("manifest.json", modified["manifest.json"])
            output.seek(0)
            with self.subTest(corruption=corruption):
                with self.assertRaises(ValueError):
                    read_package(output)


if __name__ == "__main__":
    unittest.main(verbosity=2)
