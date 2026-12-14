"""Read-only audit of the TEST world's worldmap_names.properties.

Scope rule (user directive 2026-12-13): hand edits/repairs are for the test
world only (.minecraft/worldmap_names.properties). This script never writes;
it reports structural problems another repair watcher could fix after the
game closes.
"""
import re
import sys
from collections import defaultdict
from pathlib import Path

PROPS = Path(r"C:\Users\adminstrators1\AppData\Roaming\.minecraft\worldmap_names.properties")
UUID_RE = r"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}"

EXPECTED_VILLAGES = {
    "0688ce6d-4203-413b-a596-adfed36484a4": "torta ville",
    "57a7c94e-1b24-40ae-8af4-083d1975ea56": "Village 3",
    "b1669737-c71d-4333-9d8d-750dd1f510f7": "Village 1",
}
PHANTOMS = {
    "94b681f9-f5e6-470f-aa25-69c822578ec7",
    "c9e45cda-255c-4c46-89dd-86243fb4f6ab",
}


def main():
    problems = []
    text = PROPS.read_text(encoding="utf-8")
    entries = {}
    for line in text.splitlines():
        line = line.strip()
        if not line or line.startswith("#"):
            continue
        if "=" not in line:
            problems.append(f"malformed line (no '='): {line!r}")
            continue
        k, v = line.split("=", 1)
        entries[k] = v

    villages = defaultdict(dict)
    regions = defaultdict(dict)
    int_names = {}
    for k, v in entries.items():
        m = re.fullmatch(rf"village\.({UUID_RE})\.(name|cx|cz|radius)", k)
        if m:
            villages[m.group(1)][m.group(2)] = v
            continue
        m = re.fullmatch(rf"region\.({UUID_RE})\.(name|cx|cz|radius)", k)
        if m:
            regions[m.group(1)][m.group(2)] = v
            continue
        m = re.fullmatch(rf"villager\.({UUID_RE})", k)
        if m:
            int_names[k] = v  # villager rename (legit key family)
            continue
        m = re.fullmatch(r"village\.(-?\d+)", k)
        if m:
            int_names[k] = v
            continue
        problems.append(f"unrecognized key: {k}")

    village_names = {}
    for uid, fields in sorted(villages.items()):
        missing = [f for f in ("name", "cx", "cz") if f not in fields]
        if missing:
            problems.append(f"village {uid} incomplete, missing {missing}: {fields}")
        if "radius" in fields:
            problems.append(f"village {uid} has persisted radius (must be computed, never saved): {fields['radius']}")
        if uid in PHANTOMS:
            problems.append(f"phantom village record present: {uid} = {fields.get('name')!r}")
        village_names[uid] = fields.get("name", "")
        for axis in ("cx", "cz"):
            if axis in fields:
                try:
                    float(fields[axis])
                except ValueError:
                    problems.append(f"village {uid} non-numeric {axis}: {fields[axis]!r}")

    seen = {}
    for uid, name in village_names.items():
        key = name.lower()
        if key in seen:
            problems.append(f"duplicate village name {name!r}: {seen[key]} and {uid}")
        seen[key] = uid
        if name.endswith(" (2)") or " · " in name:
            problems.append(f"suspicious village name (split residue?): {uid} = {name!r}")

    for uid, want in EXPECTED_VILLAGES.items():
        if uid not in villages:
            problems.append(f"EXPECTED village missing: {uid} ({want})")
        elif villages[uid].get("name") != want:
            problems.append(f"EXPECTED village name drift: {uid} = {villages[uid].get('name')!r}, want {want!r}")

    for uid, fields in sorted(regions.items()):
        missing = [f for f in ("name", "cx", "cz", "radius") if f not in fields]
        if missing:
            problems.append(f"region {uid} incomplete, missing {missing}: {fields}")

    print(f"test-world names db: {PROPS}")
    print(f"villages: {len(villages)}  regions: {len(regions)}  int renames: {len(int_names)}")
    for uid, name in sorted(village_names.items()):
        f = villages[uid]
        print(f"  village {uid[:8]} {name!r} @ {f.get('cx')},{f.get('cz')}")
    for k, v in sorted(int_names.items()):
        print(f"  int rename {k} = {v!r}")
    if problems:
        print("\nPROBLEMS:")
        for x in problems:
            print(f"  - {x}")
        sys.exit(1)
    print("\nOK: file structurally sound, no repair needed.")


if __name__ == "__main__":
    main()
