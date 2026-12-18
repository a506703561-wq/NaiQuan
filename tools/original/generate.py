"""Recreate the standalone pack next to this script, outside the Android project."""
from pathlib import Path
import hashlib
import subprocess
import sys

ROOT = Path(__file__).resolve().parent
STEPS = (
    "arena", "rush_cues", "combat_cues", "trail_gear", "strike_echoes",
    "station_goods", "station_sets", "station_counter", "mood_signs",
    "guard_trails", "sound", "power_sounds", "charge_swell", "arena_layers",
)


def main():
    for name in STEPS:
        subprocess.run([sys.executable, "-B", str(ROOT / "generators" / (name + ".py"))],
                       cwd=ROOT, check=True)
    manifest = (ROOT / "files.sha256").read_text(encoding="utf-8").splitlines()
    matched = 0
    for line in manifest:
        expected, path = line.split("  ", 1)
        file = ROOT / path
        if file.is_file() and hashlib.sha256(file.read_bytes()).hexdigest() == expected:
            matched += 1
        else:
            print("Different or missing:", path)
    print(f"Matched {matched}/{len(manifest)} assets. Output: {ROOT / 'app'}")


if __name__ == "__main__":
    main()
