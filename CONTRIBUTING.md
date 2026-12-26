# Contributing

Thanks for helping! This is an unofficial client for Open WebUI and is not affiliated with the Open WebUI project.

## License of contributions

- The project is licensed under the **Apache License 2.0** (see `LICENSE`).
- By submitting a contribution you agree that it is licensed under the Apache License 2.0 ("inbound = outbound", Apache-2.0 section 5).
- **No CLA** is required.
- Only add dependencies whose licenses are compatible with Apache-2.0 (no GPL/AGPL/LGPL), that come from Maven Central or Google Maven, and that do not need Google Play Services or other proprietary components (F-Droid compatibility). Add each new dependency with its license to the table in `README.md`.

## Source file header

Every Kotlin (`.kt`), Gradle Kotlin DSL (`.kts`) and shell (`.sh`) source file starts with:

```
// SPDX-License-Identifier: Apache-2.0
```

Shell scripts put `# SPDX-License-Identifier: Apache-2.0` on the line directly after the shebang. XML resources carry `<!-- SPDX-License-Identifier: Apache-2.0 -->`. Exception: the brand files copied from firestrike-branding (`res/values/firestrike.xml`, `res/drawable/fs_symbol_*.xml`, `res/mipmap-anydpi-v26/fs_symbol.xml`) stay byte-identical to the export and carry no header; never edit them by hand (see README, "Design and brand").

## Rules for code

- No hard-coded server addresses, host names, IP addresses, domains or user names anywhere (code, tests, docs). Use `example.com` or `openwebui.example` in tests and docs.
- Never log credentials (API keys, tokens, cookies) or message content.
- Every user-facing string goes into `app/src/main/res/values/strings.xml` **and** `values-de/strings.xml` (the unit test `StringResourceParityTest` enforces this).
- Keep scripts ASCII-only with LF line endings.

## Before opening a pull request

Run `gradle test lint` (or `tools/docker-build/build.sh`), see `README.md`.
