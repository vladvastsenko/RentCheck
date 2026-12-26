"""Reconstruct the synthetic comparison PDF emitted by the instrumented QA test."""
import base64
import hashlib
import pathlib
import sys

lines = pathlib.Path(sys.argv[1]).read_text().splitlines()
parts = {}
count = 0
digest = None
ended = False
for line in lines:
    line=line.split("RentPDF-QA: ",1)[-1]
    if line.startswith("SAMPLE_BEGIN "):
        _, count_text, digest = line.split()
        count = int(count_text)
        parts = {}
        ended = False
    elif line.startswith("SAMPLE_PART ") and digest:
        _, index, encoded = line.split(maxsplit=2)
        parts[int(index)] = encoded
    elif line == "SAMPLE_END" and digest:
        ended = True
if not ended or not count or set(parts) != set(range(count)):
    raise SystemExit("Synthetic PDF sample is incomplete")
pdf = base64.b64decode("".join(parts[i] for i in range(count)), validate=True)
if not pdf.startswith(b"%PDF-") or hashlib.sha256(pdf).hexdigest() != digest:
    raise SystemExit("Synthetic PDF sample integrity failure")
pathlib.Path(sys.argv[2]).write_bytes(pdf)
print(f"Verified synthetic PDF sample: {len(pdf)} bytes")
