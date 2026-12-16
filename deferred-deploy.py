"""Deferred jar deploy: waits for javaw.exe to exit, then atomically swaps
the staged .tmp jar into .minecraft/mods and verifies md5 + zip integrity.
Exists because Windows locks the live jar (mv fails 'Device or resource busy')
and cp-over-live-jar once corrupted a launch (2026-12-15 deploy race).
"""
import hashlib
import shutil
import subprocess
import sys
import time
import zipfile
from pathlib import Path

MODS = Path(r"C:\Users\adminstrators1\AppData\Roaming\.minecraft\mods")
TMP = MODS / "bens-villagers-1.0.0.jar.tmp"
DEST = MODS / "bens-villagers-1.0.0.jar"
LOG = Path(__file__).with_name("deferred-deploy.log")


def log(msg):
    line = f"{time.strftime('%H:%M:%S')} {msg}"
    print(line, flush=True)
    with LOG.open("a", encoding="utf-8") as f:
        f.write(line + "\n")


def md5(p):
    h = hashlib.md5()
    with p.open("rb") as f:
        for chunk in iter(lambda: f.read(1 << 20), b""):
            h.update(chunk)
    return h.hexdigest()


def javaw_running():
    out = subprocess.run(["tasklist", "/FI", "IMAGENAME eq javaw.exe"],
                         capture_output=True, text=True).stdout
    return "javaw.exe" in out


def main():
    if not TMP.exists():
        log(f"ERROR staged jar missing: {TMP}")
        sys.exit(1)
    want = md5(TMP)
    log(f"deferred deploy armed for md5={want}; waiting for javaw exit...")
    while javaw_running():
        time.sleep(3)
    shutil.move(str(TMP), str(DEST))
    got = md5(DEST)
    bad = zipfile.ZipFile(DEST).testzip()
    log(f"deployed: md5 match={got == want} ({got}) zipTest={bad}")
    if got != want or bad is not None:
        log("ERROR deploy verification FAILED")
        sys.exit(1)
    log("deploy verified OK")


if __name__ == "__main__":
    main()
