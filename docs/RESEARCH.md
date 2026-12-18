# Research
- Emoji data: Unicode `emoji-test.txt` (order, groups) and CLDR annotations + derived annotations (en, de).
- Images to apps: `InputConnection.commitContent` (API 25+), apps list accepted types in `EditorInfo.contentMimeTypes`.
- Telegram: Bot API `getStickerSet` / `getFile`; static stickers are 512px webp, video stickers webm, animated tgs (Lottie).
- WhatsApp `.wastickers`: zip of webp stickers plus tray icon, `title.txt`, `author.txt`.
- Gboard features reviewed (2026-12): toolbar, emoji/search/suggestions/skin tones, GIFs, stickers, Emoji Kitchen, clipboard, text editing, one-handed, floating, voice, translate, incognito, glide typing, suggestions/autocorrect, text shortcuts, themes, number row. Offline-lean ones are built; see DECISIONS D-9 and TODO.
- ECDSA P-256 chosen over Ed25519: Ed25519 is only in Android's crypto from API 33; P-256 works from API 24 and with plain openssl.
