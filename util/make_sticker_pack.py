#!/usr/bin/env python3
"""Builds a sticker pack zip the keyboard can import, optionally signed.

Needs only Python 3 and, for signing, the openssl command line tool (fine on a Raspberry Pi).

  make_sticker_pack.py --name "Cats" --id cats --out cats.zip [--key signing.pem] FILE_OR_FOLDER...

Images: png, webp, gif, jpg; at most 200, each at most 2 MB. 512x512 webp works best.
Format: see StickerPacks.java. The zip holds the images, pack.json (id, name, file list with
SHA-256) and, with --key, pack.sig: an ECDSA P-256 SHA-256 signature over pack.json's bytes.

One-time key setup (keep the private key on the signing machine only, never in git):
  openssl ecparam -name prime256v1 -genkey -noout -out signing.pem
  openssl pkey -in signing.pem -pubout -outform DER | base64 -w0
Add the base64 line plus a label to app/src/main/assets/sticker_keys.txt and rebuild the app.
"""
import argparse
import hashlib
import json
import os
import subprocess
import sys
import tempfile
import zipfile

TYPES = {"png", "webp", "gif", "jpg", "jpeg"}
MAX_STICKERS = 200
MAX_BYTES = 2 << 20


def collect(paths):
    files = []
    for p in paths:
        if os.path.isdir(p):
            files += [os.path.join(p, n) for n in sorted(os.listdir(p))]
        else:
            files.append(p)
    return [f for f in files if f.rsplit(".", 1)[-1].lower() in TYPES]


def build(name, pack_id, images, out_path, key=None):
    """images: list of (file name in zip, bytes). Writes out_path, returns sticker count."""
    images = [(n, d) for n, d in images if len(d) <= MAX_BYTES][:MAX_STICKERS]
    if not images:
        raise ValueError("no usable images")
    manifest = json.dumps({
        "id": pack_id,
        "name": name,
        "stickers": [{"file": n, "sha256": hashlib.sha256(d).hexdigest()} for n, d in images],
    }, ensure_ascii=False, indent=1).encode("utf-8")
    with zipfile.ZipFile(out_path, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("pack.json", manifest)
        if key:
            z.writestr("pack.sig", sign(manifest, key))
        for n, d in images:
            z.writestr(n, d, compress_type=zipfile.ZIP_STORED)  # images are compressed already
    return len(images)


def sign(data, key):
    with tempfile.NamedTemporaryFile(delete=False) as f:
        f.write(data)
    try:
        return subprocess.run(["openssl", "dgst", "-sha256", "-sign", key, f.name],
                              check=True, capture_output=True).stdout
    finally:
        os.unlink(f.name)


def main():
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--name", required=True, help="pack name shown in the keyboard")
    ap.add_argument("--id", required=True, help="stable id; re-importing the same id replaces the pack")
    ap.add_argument("--out", required=True)
    ap.add_argument("--key", help="EC P-256 private key (PEM) to sign with")
    ap.add_argument("inputs", nargs="+")
    a = ap.parse_args()
    images = []
    for i, path in enumerate(collect(a.inputs)):
        with open(path, "rb") as f:
            images.append((f"{i:03d}.{path.rsplit('.', 1)[-1].lower()}", f.read()))
    n = build(a.name, a.id, images, a.out, a.key)
    print(f"{a.out}: {n} stickers, {'signed' if a.key else 'unsigned'}")


if __name__ == "__main__":
    sys.exit(main())
