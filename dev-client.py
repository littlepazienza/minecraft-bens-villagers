"""Separate dev Minecraft with live code swapping. Never touches the real .minecraft.

    python dev-client.py start   launch the dev client (own window, own copied world)
    python dev-client.py swap    compile, then push changed classes into the running client

The JVM only accepts changes inside existing methods. Adding or removing methods,
fields or lambdas on a loaded class is rejected; restart the dev client for those.
"""
import hashlib
import json
import os
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent
JDK = Path(r"C:\Program Files\Java\jdk-25.0.5.0.3")
CLASSES = ROOT / "build/classes/java/main"
STATE = ROOT / "run/hotswap-state.json"
WORLD = ROOT / "run/saves/UITest"
SOURCE_WORLD = Path(os.environ["APPDATA"]) / ".minecraft/saves/New World (1)"
OPTIONS = ("fullscreen:false\nguiScale:3\npauseOnLostFocus:false\nrenderDistance:20\n"
           "maxFps:30\nsoundCategory_master:0.0\nonboardAccessibility:false\n"
           "skipMultiplayerWarning:true\ntutorialStep:none\n")


def gradle(*args):
    env = dict(os.environ, JAVA_HOME=str(JDK))
    return subprocess.run([str(ROOT / "gradlew.bat"), *args, "--console=plain"],
                          cwd=ROOT, env=env).returncode


def hashes():
    return {p.relative_to(CLASSES).as_posix(): hashlib.sha256(p.read_bytes()).hexdigest()
            for p in CLASSES.rglob("*.class")}


def start():
    if not WORLD.exists():
        shutil.copytree(SOURCE_WORLD, WORLD, ignore=shutil.ignore_patterns("session.lock"))
        print("copied test world")
    options = ROOT / "run/options.txt"
    if not options.exists():
        options.write_text(OPTIONS, encoding="utf-8")
    if gradle("classes", *sys.argv[2:]):
        return 1
    STATE.write_text(json.dumps(hashes()), encoding="utf-8")
    return gradle("runClient", "-Photswap", *sys.argv[2:])


def swap():
    if gradle("classes", "-q"):
        print("SWAP FAILED: compile error")
        return 1
    old, new = json.loads(STATE.read_text(encoding="utf-8")), hashes()
    changed = [c for c in new if old.get(c) != new[c]]
    if not changed:
        print("nothing changed")
        return 0
    cmds = "".join(f"redefine {c[:-6].replace('/', '.')} {(CLASSES / c).as_posix()}\n" for c in changed)
    out = subprocess.run(
        [str(JDK / "bin/jdb.exe"), "-connect",
         "com.sun.jdi.SocketAttach:hostname=127.0.0.1,port=5005"],
        input=cmds + "quit\n", capture_output=True, text=True, timeout=60)
    text = out.stdout + out.stderr
    print(text.strip())
    if out.returncode or "Error" in text or "Exception" in text or "Unable to attach" in text:
        print("SWAP FAILED: restart the dev client to load this change")
        return 1
    STATE.write_text(json.dumps(new), encoding="utf-8")
    print("SWAPPED:", ", ".join(changed))
    return 0


if __name__ == "__main__":
    modes = {"start": start, "swap": swap}
    if len(sys.argv) < 2 or sys.argv[1] not in modes:
        sys.exit(__doc__)
    sys.exit(modes[sys.argv[1]]())
