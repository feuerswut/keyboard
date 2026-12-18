#!/usr/bin/env python3
"""Builds app/src/main/assets/emoji.txt from Unicode data. Run by hand when a new Unicode
emoji version comes out; the output is committed, the app never downloads anything.

Inputs (download into one folder, then pass that folder):
  emoji-test.txt   https://unicode.org/Public/emoji/latest/emoji-test.txt
  ann-en.json      cldr-json: cldr-annotations-full/annotations/en/annotations.json
  der-en.json      cldr-json: cldr-annotations-derived-full/annotationsDerived/en/annotations.json
  ann-de.json, der-de.json   the same for de

Output format, UTF-8:
  "=<group name>"            starts a category
  "<emoji>\t<kw>|<kw>|...[\t<tone1> <tone2> ...]"
                             one emoji, its lowercase English and German search words and,
                             if it has them, its five skin tone variants (light to dark)

Usage: python -I util/gen_emoji_data.py <input folder> app/src/main/assets/emoji.txt
"""
import json
import os
import sys

LANGS = ["en", "de"]
SKIN_TONES = range(0x1F3FB, 0x1F400)


def load_keywords(folder):
    words = {}
    for lang in LANGS:
        for name in ("ann", "der"):
            with open(os.path.join(folder, f"{name}-{lang}.json"), encoding="utf-8") as f:
                data = json.load(f)
            root = data.get("annotations") or data["annotationsDerived"]
            for emoji, entry in root["annotations"].items():
                key = emoji.replace("\ufe0f", "")
                bucket = words.setdefault(key, [])
                for w in entry.get("tts", []) + entry.get("default", []):
                    w = w.strip().lower()
                    if w and w not in bucket:
                        bucket.append(w)
    return words


def tone_variants(test_lines):
    """base emoji (without FE0F) -> its variants that use one skin tone throughout."""
    variants = {}
    for line in test_lines:
        if "; fully-qualified" not in line:
            continue
        codes = [int(c, 16) for c in line.split(";")[0].split()]
        tones = {c for c in codes if c in SKIN_TONES}
        if len(tones) != 1:
            continue
        base = "".join(chr(c) for c in codes if c not in SKIN_TONES and c != 0xFE0F)
        variants.setdefault(base, []).append("".join(chr(c) for c in codes))
    return {k: v for k, v in variants.items() if len(v) == 5}


def main(folder, out_path):
    words = load_keywords(folder)
    lines, group, count = [], None, 0
    with open(os.path.join(folder, "emoji-test.txt"), encoding="utf-8") as f:
        test_lines = f.read().splitlines()
    tones = tone_variants(test_lines)
    for line in test_lines:
        if line.startswith("# group:"):
            group = line.split(":", 1)[1].strip()
            if group != "Component":
                lines.append("=" + group)
            continue
        if group == "Component" or "; fully-qualified" not in line:
            continue
        codes = [int(c, 16) for c in line.split(";")[0].split()]
        if any(c in SKIN_TONES for c in codes):
            continue
        emoji = "".join(chr(c) for c in codes)
        kws = words.get(emoji.replace("\ufe0f", ""), [])
        line = emoji + "\t" + "|".join(k.replace("|", " ").replace("\t", " ") for k in kws)
        variants = tones.get(emoji.replace("\ufe0f", ""))
        lines.append(line + ("\t" + " ".join(variants) if variants else ""))
        count += 1
    with open(out_path, "w", encoding="utf-8", newline="\n") as f:
        f.write("\n".join(lines) + "\n")
    print(f"{count} emoji written to {out_path}")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
