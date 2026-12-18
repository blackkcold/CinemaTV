#!/usr/bin/env python3
"""Validate the single public versionCode ledger and release reservations."""
from __future__ import annotations

import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
DEFAULT_LEDGER = ROOT / "release" / "version-ledger.json"
STATES = ("published", "consumed")


def load(path: Path = DEFAULT_LEDGER) -> dict:
    data = json.loads(Path(path).read_text(encoding="utf-8"))
    validate(data)
    return data


def validate(data: dict) -> dict:
    if not isinstance(data, dict) or data.get("schema") != 1:
        raise ValueError("version ledger must be a schema-1 object")
    entries = data.get("entries")
    reservations = data.get("reservations", [])
    next_code = data.get("nextCode")
    if not isinstance(entries, list) or not isinstance(reservations, list):
        raise ValueError("version ledger entries/reservations must be lists")
    if not isinstance(next_code, int) or next_code <= 0:
        raise ValueError("version ledger nextCode must be a positive integer")

    used = {}
    for entry in entries:
        if not isinstance(entry, dict):
            raise ValueError("version ledger entry must be an object")
        code = entry.get("versionCode")
        state = entry.get("state")
        if not isinstance(code, int) or code <= 0 or state not in STATES:
            raise ValueError(f"invalid version ledger entry: {entry!r}")
        if code in used:
            raise ValueError(f"duplicate versionCode in ledger: {code}")
        if state == "published" and (not entry.get("versionName") or entry.get("channel") not in ("stable", "dev")):
            raise ValueError(f"published version ledger entry lacks identity: {code}")
        used[code] = entry

    if entries and next_code <= max(used):
        raise ValueError("version ledger nextCode must be greater than every recorded code")

    reserved = {}
    for reservation in reservations:
        if not isinstance(reservation, dict):
            raise ValueError("version ledger reservation must be an object")
        code = reservation.get("versionCode")
        if not isinstance(code, int) or code <= 0:
            raise ValueError(f"invalid reservation: {reservation!r}")
        if code in used:
            raise ValueError(f"reservation reuses used versionCode: {code}")
        if code in reserved:
            raise ValueError(f"duplicate reservation versionCode: {code}")
        if code < next_code:
            raise ValueError(f"reservation {code} is below nextCode {next_code}")
        channel = reservation.get("channel")
        if channel is not None and channel not in ("stable", "dev"):
            raise ValueError(f"invalid reservation channel: {channel!r}")
        reserved[code] = reservation
    return {"used": used, "reserved": reserved, "nextCode": next_code}


def validate_release(data: dict, code: int, name: str, channel: str) -> dict:
    parsed = validate(data)
    if code in parsed["used"]:
        entry = parsed["used"][code]
        raise ValueError(
            f"versionCode {code} is already {entry['state']} ({entry.get('versionName') or 'recorded'}); "
            "reserve a new code in release/version-ledger.json"
        )
    reservation = parsed["reserved"].get(code)
    if reservation is None:
        raise ValueError(
            f"versionCode {code} is not reserved in release/version-ledger.json; "
            "add an explicit reservation before preparing a manifest"
        )
    if code < parsed["nextCode"]:
        raise ValueError(f"versionCode {code} is below ledger nextCode {parsed['nextCode']}")
    if reservation.get("channel") not in (None, channel):
        raise ValueError(f"reservation channel mismatch for versionCode {code}")
    if reservation.get("versionName") not in (None, name):
        raise ValueError(f"reservation versionName mismatch for versionCode {code}")
    return parsed


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--ledger", type=Path, default=DEFAULT_LEDGER)
    sub = parser.add_subparsers(dest="command", required=True)
    sub.add_parser("validate")
    release = sub.add_parser("validate-release")
    release.add_argument("--version-code", type=int, required=True)
    release.add_argument("--version-name", required=True)
    release.add_argument("--channel", choices=("stable", "dev"), required=True)
    args = parser.parse_args()
    data = load(args.ledger)
    if args.command == "validate":
        result = validate(data)
        print(f"ledger OK: {len(result['used'])} recorded codes, nextCode={result['nextCode']}")
        return 0
    validate_release(data, args.version_code, args.version_name, args.channel)
    print(f"release reservation OK: {args.version_code} / {args.version_name} / {args.channel}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
