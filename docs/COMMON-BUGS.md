# Common bugs
- `#️⃣` starts with `#`: the emoji data uses `=` to mark groups, not `#`.
- `gradle/` is gitignored upstream (no wrapper jar): use a Gradle 9.6 install locally; CI uses setup-gradle.
