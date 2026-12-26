"""Bundle five offline OCR models pinned to the same revision as MyNest."""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile

REV = "65727574dfcd264acbb0c3e07860e4e9e9b22185"
LANGS = ("eng", "fin", "rus", "deu", "fra")
out = Path(sys.argv[1]).resolve()
target = out / "tessdata"
target.mkdir(parents=True, exist_ok=True)
lock = out / "ocr-models.json"
def valid():
    try:
        meta = json.loads(lock.read_text())
        return (meta["revision"] == REV and set(meta["sha256"]) == set(LANGS)
                and (out / "tessdata-LICENSE").is_file()
                and {p.stem for p in target.glob("*.traineddata")} == set(LANGS)
                and all(hashlib.sha256((target / (lang+".traineddata")).read_bytes()).hexdigest() == meta["sha256"][lang] for lang in LANGS))
    except (OSError, ValueError, KeyError):
        return False

if not valid():
    with tempfile.TemporaryDirectory() as temp:
        subprocess.run(["git","init","-q",temp],check=True)
        subprocess.run(["git","-C",temp,"remote","add","origin","https://github.com/tesseract-ocr/tessdata_fast.git"],check=True)
        subprocess.run(["git","-C",temp,"fetch","--depth=1","origin",REV],check=True)
        assert subprocess.check_output(["git","-C",temp,"rev-parse","FETCH_HEAD"],text=True).strip() == REV
        hashes = {}
        for old in target.glob("*.traineddata"):
            old.unlink()
        for lang in LANGS:
            name = lang+".traineddata"
            raw = subprocess.check_output(["git","-C",temp,"show",REV+":"+name])
            assert 10000 < len(raw) < 20*1024*1024
            (target/name).write_bytes(raw)
            hashes[lang] = hashlib.sha256(raw).hexdigest()
        (out/"tessdata-LICENSE").write_bytes(subprocess.check_output(["git","-C",temp,"show",REV+":LICENSE"]))
        lock.write_text(json.dumps({"revision":REV,"sha256":hashes},sort_keys=True))
assert valid()
