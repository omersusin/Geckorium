#!/usr/bin/env python3
"""Pre-publish sanity check for the static Support Hub files."""

from __future__ import annotations

import json
import re
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
SITE = ROOT / "docs" / "support-hub"

EXPECTED_ADDRESSES = {
    "btc": "bc1qnfn0x78v0nmsfxq2hz7zyy4v84khmsa525cjx0",
    "ltc": "ltc1q60wn39racmkuagfe6lmn0gsx3hat859lvlvzxp",
    "eth": "0xa4A6fa25ad919dD597c8660BAD4C67bCd92a8f92",
    "xmr": "4AWxrLJRLEzfj4xMw9LLm8ZpgRmR7NfxHEsppP15gbrKaJeqXL9cqKmhExGQBTRonLizpTFW9NgneKTD7ERNBxLePzQGX5v",
    "trx": "TTLUecNEirNsfqA2Ry2V9QBx75kvLYzUzH",
    "sol": "2e6viUEL58J2q4MewDwhqASYWZeFDcjeDD55PWZXDh9L",
}
FORBIDDEN = ("kreosus", "paypal", "ko-fi", "kofi", "iban")


def fail(message: str) -> None:
    print(f"support hub check failed: {message}", file=sys.stderr)
    raise SystemExit(1)


def main() -> None:
    required = [
        "index.html", "config.json", "LICENSE", "README.md", ".nojekyll",
        "assets/app.js", "assets/styles.css", "assets/qr.js",
        "assets/LICENSE-qr.txt",
    ]
    for name in required:
        if not (SITE / name).is_file():
            fail(f"missing {name}")

    config = json.loads((SITE / "config.json").read_text(encoding="utf-8"))
    crypto = config.get("crypto")
    if not isinstance(crypto, list) or len(crypto) != 6:
        fail("expected six crypto entries")
    got = {entry.get("id"): entry.get("address") for entry in crypto}
    if got != EXPECTED_ADDRESSES:
        fail("locked crypto addresses differ from the approved values")

    serialized = json.dumps(config, ensure_ascii=False).lower()
    for word in FORBIDDEN:
        if word in serialized:
            fail(f"forbidden payment term present: {word}")

    index = (SITE / "index.html").read_text(encoding="utf-8")
    if "Content-Security-Policy" not in index:
        fail("missing static CSP meta tag")
    if re.search(r"(?:src|href)=[\"']https?://", index, re.I):
        fail("index.html must not reference remote assets directly")

    app_js = (SITE / "assets/app.js").read_text(encoding="utf-8")
    if re.search(r"https?://", app_js):
        fail("app.js must get external URLs from config.json only")
    if "fetch('config.json'" not in app_js:
        fail("app.js should fetch only the local config.json")
    for word in FORBIDDEN:
        if word in app_js.lower():
            fail(f"forbidden payment term in app.js: {word}")

    styles = (SITE / "assets/styles.css").read_text(encoding="utf-8")
    if re.search(r"url\s*\(\s*[\"']?https?://|@import\s+[\"']?https?://", styles, re.I):
        fail("styles.css must not load remote assets")

    qr_js = (SITE / "assets/qr.js").read_text(encoding="utf-8")
    if "Kazuhiko Arase" not in qr_js:
        fail("vendored QR library attribution missing")

    print("support hub pre-publish check passed")


if __name__ == "__main__":
    main()
