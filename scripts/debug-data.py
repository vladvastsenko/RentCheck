#!/usr/bin/env python3
"""Private ADB backup/restore for debug RentPDF across different signing keys.
Never uninstalls an app. Keep and verify a backup before manually replacing a debug APK.
Requires an authorized ADB connection, both installs debuggable, and local disk capacity.
Archives contain private data UNENCRYPTED; keep them secure and delete when no longer needed.
"""
import argparse, hashlib, os, pathlib, subprocess, tarfile
PKG = "fi.vladi.rentpdf.dev"
def run(*a, **kwargs):
    return subprocess.run(["adb",*a], check=True, **kwargs)
def digest(path):
    h=hashlib.sha256()
    with path.open("rb") as f:
        for chunk in iter(lambda:f.read(1024*1024),b""):h.update(chunk)
    return h.hexdigest()
def validate(path):
    with tarfile.open(path,"r:") as archive:
        seen=set();has_db=False
        for member in archive:
            p=pathlib.PurePosixPath(member.name)
            if p.is_absolute() or ".." in p.parts or not p.parts or p.parts[0] not in ("databases","files"):
                raise ValueError(f"Unexpected archive path: {member.name}")
            if member.name in seen or not (member.isfile() or member.isdir()):
                raise ValueError("Duplicate or unsupported archive entry")
            seen.add(member.name)
            has_db |= member.name=="databases/rentcheck.db" and member.isfile()
        if not has_db: raise ValueError("Existing inspection database is absent")
def backup(path):
    run("shell","am","force-stop",PKG)
    fd=os.open(path,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600)
    try:
        with os.fdopen(fd,"wb") as out:
            run("exec-out","run-as",PKG,"tar","-cf","-","databases","files",stdout=out)
        validate(path)
        result=digest(path)
        check=path.with_suffix(path.suffix+".sha256")
        with os.fdopen(os.open(check,os.O_WRONLY|os.O_CREAT|os.O_EXCL,0o600),"w") as out:
            out.write(result+"\n")
        print("Verified backup saved:",path,"SHA-256:",result)
        print("Do not remove the old app until you have a verified backup and the new APK.")
    except BaseException:
        print("Backup incomplete or verification failed. DO NOT uninstall RentPDF.")
        raise
def restore(path):
    validate(path)
    expected=path.with_suffix(path.suffix+".sha256").read_text().strip()
    if digest(path)!=expected: raise ValueError("Backup checksum mismatch")
    run("shell","am","force-stop",PKG)
    # Do not overwrite any existing inspection database or private user files.
    run("shell","run-as",PKG,"sh","-c","'test ! -e databases/rentcheck.db && test ! -d files/photos && test ! -d files/exchange && test ! -d files/datastore'")
    with path.open("rb") as src:
        run("exec-in","run-as",PKG,"tar","-xf","-",stdin=src)
    run("shell","run-as",PKG,"ls","-l","databases/rentcheck.db")
    print("Restored. Open RentPDF, verify inspections, signatures and documents. Keep the backup until verified.")
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("operation", choices=("backup","restore","verify"))
    parser.add_argument("archive", type=pathlib.Path)
    args=parser.parse_args()
    if args.operation=="backup":backup(args.archive)
    elif args.operation=="restore":restore(args.archive)
    else:
        validate(args.archive)
        if digest(args.archive)!=args.archive.with_suffix(args.archive.suffix+".sha256").read_text().strip():
            raise ValueError("Checksum mismatch")
        print("Archive structure and checksum verified.")
if __name__=="__main__":main()
