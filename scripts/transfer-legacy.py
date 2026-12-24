#!/usr/bin/env python3
"""Transfer the old debug application's private data without uninstalling it.
Run with ADB connected; the new debug app must be installed but NOT opened.
The archive is private, unencrypted, and must be kept secure.
"""
import argparse, io, pathlib, subprocess, tarfile, datetime
OLD = "fi.vladi.rentcheck.dev"
NEW = "fi.vladi.rentpdf.dev"
def adb(*args, input=None):
    return subprocess.run(["adb",*args],input=input,check=True,stdout=subprocess.PIPE).stdout
def backup(package, destination):
    adb("shell","am","force-stop",package)
    data = adb("exec-out","run-as",package,"tar","-cf","-","databases","files")
    with tarfile.open(fileobj=io.BytesIO(data),mode="r:") as archive:
        members = archive.getmembers()
        assert any(m.name=="databases/rentcheck.db" and m.isfile() for m in members), "Database missing"
        for m in members:
            p=pathlib.PurePosixPath(m.name)
            assert not p.is_absolute() and ".." not in p.parts and p.parts[0] in ("databases","files")
            assert m.isfile() or m.isdir(), "Unsupported archive item"
    with destination.open("xb") as out: out.write(data)
    return data
def main():
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--archive",type=pathlib.Path,default=pathlib.Path("rentpdf-legacy-"+datetime.datetime.now().strftime("%Y%m%d-%H%M%S")+".tar"))
    parser.add_argument("--backup-only",action="store_true")
    args=parser.parse_args()
    data=backup(OLD,args.archive)
    print("Old application untouched. Private backup:",args.archive)
    if args.backup_only: return
    adb("shell","am","force-stop",NEW)
    # Do not replace an existing database or files: user may already be using the new app.
    adb("shell","run-as",NEW,"sh","-c","'test ! -e databases/rentcheck.db && test ! -d files/photos && test ! -d files/datastore'")
    adb("exec-in","run-as",NEW,"tar","-xf","-",input=data)
    adb("shell","run-as",NEW,"ls","-l","databases/rentcheck.db")
    print("Transferred. Open RentPDF to migrate the database; verify data before removing old app.")
if __name__=="__main__": main()
