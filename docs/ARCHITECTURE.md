# Architecture

Upstream Simple Keyboard (AOSP LatinIME based) plus one package, `extras/`.

## Hook points in upstream code
| File | Change |
|---|---|
| `res/layout*/input_view.xml` | keyboard wrapped in `keyboard_frame`: `extras_bar` above, `extras_panel` over the keys |
| `KeyboardSwitcher` | visible view / visibility use `keyboard_frame` (so the toolbar is touchable); layout width from `Extras.keyboardWidth()` (one-handed) |
| `LatinIME` | creates `Extras`; forwards attach / start / finish input and selection updates; key input goes to emoji search or Ctrl/Alt shortcuts first; `commitExtraText()`, `reloadKeyboard()`; touch area follows the docked keyboard |
| `AndroidManifest.xml` | sticker import activity (disabled until stickers are on) and read-only provider |
| `prefs.xml`, `FragmentUtils` | settings screen entry |

## extras/
- `Extras`: toolbar and panels (emoji, search, edit, clipboard, stickers, quick settings),
  computer keys, emoji suggestions, one-handed mode, voice hand-over. Views built in code.
- `KeySender`: real key presses with Ctrl/Alt/Shift, and select all/copy/cut/paste.
- `EmojiData`: reads `assets/emoji.txt`, hides emoji the device font lacks, searches keywords,
  skin tone variants.
- Toolbar icons: `res/drawable/extras_*.xml`, Material icons (Apache 2.0).
- `ClipboardHistory`: in-memory list of the last 20 copied texts.
- `StickerPacks`: zip import with limits, signature and hash checks, storage, listing.
- `StickerProvider`: serves sticker files read-only for `InputConnection.commitContent`.
- `StickerImportActivity`: open-with / share / file-picker import with a confirm dialog.
- `ExtrasSettingsFragment`: the settings screen.

## Sticker pack format
Zip with images (png, webp, gif, jpg; max 200, 2 MB each, 50 MB total) and optionally:
- `pack.json`: `{"id","name","stickers":[{"file","sha256"}]}`
- `pack.sig`: ECDSA P-256 / SHA-256 signature (DER, `openssl dgst -sha256 -sign`) over `pack.json`
- `title.txt`: pack name (WhatsApp)

Signed = `pack.sig` verifies with a key in `assets/sticker_keys.txt`; then every listed file
must match its hash. Signed packs are stored as `s-<id>`, others as `u-<id>`, so an unsigned
pack can never replace a signed one. Zip entry names are never used as paths.

## Data flow for Telegram stickers
Telegram Bot API -> web API on own server (not in this repo) -> `make_sticker_pack.py`
(signs with the private key on that server) -> zip download on the phone -> "open with" the
keyboard -> import dialog.
