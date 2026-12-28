#!/usr/bin/env python3
"""Stage one already available Google Play track locally. No network or upload."""
import argparse
from datetime import date
import json
from pathlib import Path
import re


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("channel", choices=("internal", "alpha", "production"))
    parser.add_argument("version", help="Play versionName, e.g. 26.12.27.95")
    parser.add_argument("code", type=int, help="versionCode confirmed by Play")
    parser.add_argument("--size-bytes", type=int, help="Optional Play download size")
    parser.add_argument("--out", type=Path, default=Path(__file__).resolve().parents[1] / "build/play-notices")
    args = parser.parse_args()
    if not re.fullmatch(r"[0-9]{2}\.[0-9]{1,2}\.[0-9]{1,2}\.[1-9][0-9]{0,9}", args.version):
        parser.error("invalid versionName")
    year, month, day, build = map(int, args.version.split("."))
    try:
        date(2000 + year, month, day)
    except ValueError:
        parser.error("invalid release date")
    if not 95 <= build <= 2_099_000_000 or args.code != 1_000_000 + build:
        parser.error("versionCode does not match scripts/stamp-version.sh")
    item = dict(versionName=args.version, versionCode=args.code, channel=args.channel)
    if args.size_bytes is not None:
        if not 0 < args.size_bytes < 2**63:
            parser.error("invalid size")
        item["sizeBytes"] = args.size_bytes
    args.out.mkdir(parents=True, exist_ok=True)
    path = args.out / ("version-internal.json" if args.channel == "internal" else "version.json")
    if path.exists() and json.loads(path.read_text())["versionCode"] > args.code:
        parser.error("refusing to regress the staged version")
    path.write_text(json.dumps(item, separators=(",", ":")) + "\n", encoding="utf-8")
    print(path)


if __name__ == "__main__":
    main()
