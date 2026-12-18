# Requirements (draft, to review with the user)

- One app; no INTERNET permission; only upstream's VIBRATE permission.
- Emoji panel and emoji search, keywords in English and German, fully offline.
- Stickers: off by default. Imported from zip files (own signed format, WhatsApp .wastickers,
  plain zip of images). Signature optional; unsigned packs import with a visible warning.
- Telegram stickers reach the phone as pack zips built by a web API outside this repo.
- Release APK signed on GitHub with the existing keystore secrets.
- New code small, readable and auditable; upstream code touched only at hook points.
