# Keyboard

A fork of [Simple Keyboard](https://github.com/rkkr/simple-keyboard) that adds a few
Gboard-style features while staying offline and small. Everything new lives in
`app/src/main/java/rkr/simplekeyboard/inputmethod/extras/`; the upstream code is changed only at
a handful of hook points (see `docs/ARCHITECTURE.md`).

Added (all offline, still only the Vibrate permission, no internet access):
- Toolbar above the keys (can be turned off; hidden in password fields)
- Emoji panel with categories and recently used
- Emoji search in English and German (Unicode CLDR keywords, `util/gen_emoji_data.py`)
- Clipboard history, off by default, kept in memory only
- Stickers, off by default: import zip packs (own format, WhatsApp `.wastickers`, any zip of
  png/webp/gif). Packs can be signed; unsigned packs import with a warning.
  `util/make_sticker_pack.py` builds and signs packs, e.g. on a Raspberry Pi.

Install it next to upstream: its app id is set in `gradle.properties` (`keyboardAppId`).

---

Upstream README:

# Simple Keyboard

[![Crowdin](https://d322cqt584bo4o.cloudfront.net/simple-keyboard/localized.svg)](https://crowdin.com/project/simple-keyboard)

<img src="images/screenshot-0.png"
      alt="closeup"
      width="500"/>
      
## About

Features:
- Small size (<1MB)
- Adjustable keyboard height for more screen space
- Number row
- Swipe space to move pointer
- Delete swipe
- Custom theme colors
- Minimal permissions (only Vibrate)
- Ads-free

Feature it doesn't have and probably will never have:
- Emojis
- GIFs
- Spell checker
- Swipe typing

## Downloads

[<img src="https://f-droid.org/badge/get-it-on.png"
      alt="Get it on F-Droid"
      height="80">](https://f-droid.org/packages/rkr.simplekeyboard.inputmethod/)
[<img src="https://play.google.com/intl/en_us/badges/images/generic/en-play-badge.png"
      alt="Get it on Google Play"
      height="80">](https://play.google.com/store/apps/details?id=rkr.simplekeyboard.inputmethod)

## Credits

Licensed under Apache License Version 2

This keyboard is based on AOSP LatinIME keyboard. You can get the original source code in https://android.googlesource.com/platform/packages/inputmethods/LatinIME/
