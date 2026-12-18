# Decisions
- D-1 One app, stickers off by default; the import activity is disabled while they are off.
- D-2 Packs signed with ECDSA P-256 over pack.json; unsigned or unknown-key packs import with a warning.
- D-3 Clipboard history in memory only, off by default, skips sensitive clips.
- D-4 App id from `gradle.properties` (`keyboardAppId`) so the fork installs next to upstream.
- D-5 Release signing as in Valtuve: unsigned Gradle build, then zipalign + apksigner in CI.
