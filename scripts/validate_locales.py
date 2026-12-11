#!/usr/bin/env python3
"""Validate locale strings.xml files against the default (values/) resource.

Checks per values-* locale:
  1. Key set parity with values/strings.xml (same keys, no extras, none missing)
  2. Positional placeholder parity (%1$s, %1$d, ...) per key
  3. ASCII apostrophes are escaped (\\') — unescaped ' breaks aapt2

Run: python3 scripts/validate_locales.py
Exits non-zero on any problem.
"""
import re
import sys
import xml.etree.ElementTree as ET
from pathlib import Path

RES = Path(__file__).resolve().parent.parent / "app/src/main/res"
STRING_RE = re.compile(r'<string name="([^"]+)"[^>]*>(.*?)</string>', re.DOTALL)
PLACEHOLDER_RE = re.compile(r"%\d+\$[sd]")


def parse(path):
    text = path.read_text(encoding="utf-8")
    ET.parse(path)  # raises on malformed XML
    return {m.group(1): m.group(2) for m in STRING_RE.finditer(text)}


def main():
    base = parse(RES / "values/strings.xml")
    problems = []
    locales = sorted(p.parent.name for p in RES.glob("values-*/strings.xml"))
    for locale in locales:
        path = RES / locale / "strings.xml"
        try:
            strings = parse(path)
        except ET.ParseError as e:
            problems.append(f"{locale}: XML parse error: {e}")
            continue
        missing = set(base) - set(strings)
        extra = set(strings) - set(base)
        for key in sorted(missing):
            problems.append(f"{locale}: MISSING key {key}")
        for key in sorted(extra):
            problems.append(f"{locale}: EXTRA key {key}")
        for key in sorted(set(base) & set(strings)):
            want = PLACEHOLDER_RE.findall(base[key])
            got = PLACEHOLDER_RE.findall(strings[key])
            if want != got:
                problems.append(f"{locale}: {key} placeholders {got} != default {want}")
        # unescaped apostrophe scan (raw file level)
        for i, line in enumerate(path.read_text(encoding="utf-8").splitlines(), 1):
            if "<string" in line and "'" in re.sub(r"\\'", "", line.split(">", 1)[-1]):
                problems.append(f"{locale}:{i}: unescaped apostrophe")
    if problems:
        print("LOCALE VALIDATION FAILED:")
        for p in problems:
            print(" -", p)
        sys.exit(1)
    print(f"OK: {len(locales)} locales, {len(base)} keys, full parity")


if __name__ == "__main__":
    main()
