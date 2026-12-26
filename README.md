# Firestrike Chat

> **Unofficial client for Open WebUI.** This project is not affiliated with, endorsed by or sponsored by the Open WebUI project. It does not use the Open WebUI logo.

A native Android app (Kotlin, Jetpack Compose, Material 3) for self-hosted [Open WebUI](https://github.com/open-webui/open-webui) servers. Open source under the Apache License 2.0, no Google Play Services, no analytics.

## Features

- Onboarding: enter your server address, the app checks `/api/config` and shows the server name, version and available sign-in methods
- https by default; plain http only after an explicit warning (for servers in your own LAN); system **and user-installed CAs** are trusted (private CAs work)
- Sign-in: API key, e-mail/password (also LDAP and two-factor codes), single sign-on (OAuth/OIDC providers of your server)
- Works behind forward-auth login proxies (authentik, Authelia, oauth2-proxy, Pomerium, Cloudflare Access, ...)
- Model picker with avatars and descriptions, remembers the last model (hidden models are not shown)
- Chat list from the server: paged, pull to refresh, new chat, delete (with confirmation), pin, archive
- Chat history organised like the web sidebar: pinned section, folders (nested, shared folders of others shown read-only; create, rename, move, delete with or without their chats), move chats into or out of folders, tags (show, add, remove, filter the list by tag), archive view (unarchive, delete), rename chats
- Server search like the web app: titles and message text, combined with the tag filter (`tag:` syntax)
- Share links: create or refresh the web app's share link and send it through the Android share sheet, choose who can open it (only you, all users of the server, anyone with the link; as allowed by the server), delete the link
- Chat: streaming answers, Markdown with copyable code blocks, stop, copy, regenerate, edit the last message (creates a branch like the web UI), automatic scrolling, error banners in English and German
- Chats are saved on your server in the same structure the web interface uses, so they appear there identically
- Answers like in the web app: numbered sources (web search, knowledge, tools) as chips under the answer with tappable `[1]` references and a source sheet (snippet, link opens in the browser), switching between alternative answers and edited messages (`< 2/3 >`, the chosen branch is saved), thumbs up/down with reason, comment and 1-10 rating (stored as message annotation and evaluation feedback like the web app), "Continue" for the last answer, model name and usage details per answer
- Collapsible reasoning ("Thought for N seconds", from `reasoning_content` or `<think>` tags, saved in the web app's `output` format), tool calls and code interpreter runs (also from chats written by the web app), stored status lines, and images in answers (generated images and Markdown images, server files loaded with your credential)
- Voice (0.2.0): dictation through the server's speech-to-text (tap to dictate, hold to talk and send), answers read aloud through the server's text-to-speech (device voice as fallback), hands-free voice mode like the web app's call mode
- Start voice mode without opening the app: assistant gesture or button (choose the app as default assistant), quick settings tile, home screen widget, app shortcuts
- Attachments and composer menu ("+" in the input bar): photos (system photo picker), camera photos (through your camera app), documents (system file picker), audio recordings, knowledge bases, notes, earlier chats and web pages (fetched by your server), with a "use entire document" switch; upload and processing status with remove buttons; images go to vision models and documents to the server's retrieval exactly as the web app sends them, so the chat looks the same in the web interface. Web search and tool selection when your server offers them
- Local "answer ready" notification when an answer finishes in the background (no push service, no Google services)
- Optional on-device wake word (off by default): listens on the phone for a phrase and then starts voice mode; recognition runs only on the device (microWakeWord model with LiteRT), nothing is recorded or sent before the phrase. Uses extra battery; Android shows a notification and the green microphone dot while it listens
- Firestrike design (brand colors, square edges, system fonts; no dynamic color), dark mode following the device, edge-to-edge, English and German

See [docs/ROADMAP.md](docs/ROADMAP.md) for planned stages (server-managed chats, own wake word phrase).

## Sign-in modes

| Mode | How it works |
|---|---|
| **API key** | Paste an `sk-...` key (web UI: Settings, Account). It is sent as `Authorization: Bearer`. The server admin must enable API keys (`ENABLE_API_KEYS`) and, for non-admins, grant the `features.api_keys` permission. |
| **E-mail / password** | `POST /api/v1/auths/signin`. On Open WebUI 0.14+ the short sign-in token is immediately exchanged for a renewable native session (`POST /api/v1/auths/sessions`, refreshed via `/api/v1/auths/sessions/refresh`). Older servers issue a long-lived token directly. LDAP and MFA codes are supported. |
| **Single sign-on** | One button per OAuth provider from `/api/config`. Open WebUI 0.14+: PKCE device login (`/api/v1/auths/sessions/requests`, the sign-in page opens in a hardened in-app login window, the loopback redirect is intercepted, then `/api/v1/auths/sessions/exchange`). Older servers: the login window uses `/oauth/{provider}/login` and the resulting `token` cookie. Optionally the app creates a long-lived API key afterwards, if the server allows it for you. |

### Login proxies in front of the server

If a forward-auth proxy protects the server, the app detects it on any request (redirect to another host or to a known proxy path, a login page instead of JSON, a proxy-style 401/407) and shows **"Your server requires a login first"** with the proxy's login page in the in-app login window. After the login the proxy's cookies are shared with the app's HTTP client (only for your server's origin; Open WebUI's own browser cookies are never sent) and the request is retried once. When the proxy session expires, the same happens again. Single sign-on through Open WebUI behind such a proxy works in one pass of the login window.

Notes for proxy administrators:
- Keep the `Authorization` header untouched for Open WebUI (authentik: no "Send HTTP-Basic Authentication" and no `authorization` in Traefik `authResponseHeaders`; oauth2-proxy: `pass-authorization-header=false`, `set-authorization-header=false`, `bearer-token-login-fallback=true`).
- Identity providers that block embedded browsers (for example "Sign in with Google") cannot be used in the login window; use local credentials of your identity provider.

The login window: JavaScript only there, no file/content access, only http(s) navigation (plain http only to your own server, and only if you accepted http for it), no JavaScript bridges, no popups except Open WebUI's own identity confirmation (same server, `/oauth/<provider>/reauth`, opened by a tap, same restrictions), Safe Browsing and WebView diagnostics reporting off, third-party cookies off, TLS errors are never ignored, the current host (also of the popup) is always shown, and there is a cancel button. Signing out deletes credentials, cookies and the login window's storage.

### Endpoints needed with a restricted API key

If the admin enabled `ENABLE_API_KEYS_ENDPOINT_RESTRICTIONS`, add these prefixes to `API_KEYS_ALLOWED_ENDPOINTS` (a prefix also allows its sub-paths):

```
/api/models,/api/v1/models,/api/chat/completions,/api/v1/chats,/api/v1/folders,/api/v1/system_model,/api/v1/audio,/api/v1/files,/api/v1/knowledge,/api/v1/tools,/api/v1/evaluations,/api/v1/notes,/api/v1/retrieval/process/url
```

- `/api/models` - model list (also used to validate the key)
- `/api/v1/models` - model avatars (`/api/v1/models/model/profile/image`)
- `/api/chat/completions` - chatting
- `/api/v1/chats` - chat list, load/save/pin/archive/delete, search, tags, archive view, moving chats into folders, share links
- `/api/v1/folders` - folders (list, create, rename, move, delete, chats of a folder); optional, without it the folder view is hidden
- `/api/v1/system_model` - chat title generation (optional; older servers use `/api/v1/tasks`)
- `/api/v1/audio` - dictation (`/transcriptions`), reading aloud (`/speech`) and the voice list (`/voices`); optional
- `/api/v1/files` - attachments: upload (`/api/v1/files/`), processing status (`/{id}/process/status`), image previews and images in answers such as generated images (`/{id}/content`); optional
- `/api/v1/knowledge` - knowledge bases in the "+" menu (`/search`); optional
- `/api/v1/notes` - notes in the "+" menu (`/search`); optional, the server answers 403 when notes are switched off
- `/api/v1/retrieval/process/url` - attaching web pages (the server fetches them); optional
- `/api/v1/tools` - tool list in the "+" menu; optional
- `/api/v1/evaluations` - rating answers (`/feedback`, `/feedback/{id}`); optional

With an API key the server does not tell the app which voice engines it uses (that part of `/api/config` needs a session), so the app simply tries the server and falls back to the device voice when the server has none.

Folders and share links behave exactly as for the web interface: the admin can switch folders off (`folders.enable`, the `features.folders` permission; the app then hides the folder view), creating share links needs the `chat.share` permission, and the audiences "all users" and "anyone with the link" need the `sharing.public_chats` / `sharing.open_chats` permissions. All of these endpoints work with API keys as well as with sessions.

With an API key `/api/config` also leaves out the feature switches and file limits, so the "+" menu offers no web search (the server would need a session to say it is enabled) and the server checks file sizes only on upload.

`/api/config` is public and needs no key. Account details (`/api/v1/auths/`) are not available with API keys, so the settings screen shows "API key" instead of your name.

## How chats are saved

The app uses Open WebUI's direct, OpenAI-compatible streaming mode (`POST /api/chat/completions` without `chat_id`/`session_id`) and then saves the chat itself via `POST /api/v1/chats/new` / `POST /api/v1/chats/{id}` with the web UI's history structure (`history.messages` with `parentId`/`childrenIds`, `history.currentId`). Unknown fields of existing messages are preserved. Sources from the stream are stored as `message.sources`, usage as `message.usage`, reasoning as `message.output` items (`reasoning` + `message`, the format Open WebUI 0.14 writes), ratings as `message.annotation` + `message.feedbackId`. Server-side tools that require the socket.io mode are not used yet (see roadmap); in direct mode the server sends no status lines ("Searching the web") and runs no image generation or code interpreter, so those appear only for chats written by the web app.

### Attachments and composer switches

- Files are uploaded like the web app does it: `POST /api/v1/files/?process=false` for images (and audio/video a model takes natively), `?process=true` for documents, whose text extraction the app then follows with `GET /api/v1/files/{id}/process/status` (the web app waits for a socket event; the app has no socket and polls). Sending waits until every attachment is ready.
- Each attachment is stored in the user message's `files` with the web app's fields. Images are sent in the message content as `image_url` parts that carry the file id; the server loads the file and inlines it for the model. Documents and knowledge bases go into the request's `files` for retrieval and into the chat's `files`.
- Photos are rotated upright and scaled down to at most 2048 pixels (or the server's image compression size, if smaller) before upload, like the web app's "compress images" setting.
- Web search (`features.web_search`) is shown only if the server enables it and the model does not switch it off. Tools are listed from `/api/v1/tools/` and sent as `tool_ids`. Because the app uses the direct mode without a socket session, the server only runs web search and tools in its prompt-based mode, so the app also sends `params.function_calling: "legacy"` while either is on (the server removes it before calling the model). Native function calling, image generation and the code interpreter need the web app's socket mode and are not offered.
- Notes (`type: "note"`), earlier chats (`type: "chat"`, the chat list item) and knowledge bases are attached by reference; the server reads them when it answers. Web pages are fetched by the server (`POST /api/v1/retrieval/process/url`) and sent as `type: "text"` with the page text and `context: "full"`, or as an uploaded file or image when the address points to one.
- Audio recordings are uploaded as `Recording-<date time>.m4a` (`audio/mp4`) with `metadata: {"language": ...}` (the device language), so the server transcribes them unless the model takes audio itself.
- "Use entire document" (tap a document, web page or knowledge chip) sets `context: "full"` on the attachment, so the server sends the whole text instead of the best matching parts.
- Removing an attachment from the composer does not delete the uploaded file on the server (the web app does the same); it stays in your files in the web interface.

## Genuine sources

Firestrike Chat comes only from

- Google Play, developer **Celestial0579**, and
- the [releases of this repository](https://github.com/Celestial0579/firestrike-chat/releases) (github.com/Celestial0579/firestrike-chat), account **Celestial0579**.

Any other copy (other stores, download sites, APKs sent by mail or chat) is not from the developer, even with the same name or icon.

How to check a copy:

1. Every GitHub release has a file `SHA256SUMS` next to the APK: `sha256sum -c SHA256SUMS` (Windows PowerShell: `Get-FileHash <file>.apk`) must match.
2. The signing certificate must have the SHA-256 fingerprint of the table below: `apksigner verify --print-certs <file>.apk`, or on the phone under Settings > About > "Signature (SHA-256)".

| Source | Signing certificate SHA-256 |
|---|---|
| GitHub releases | added with the first signed release |
| Google Play | added when the app is listed on Google Play (Play Console > App integrity > App signing) |

Google Play signs the app with its own key, so the Google Play and the GitHub copies have different fingerprints and cannot update each other: to switch, uninstall the app first and sign in again.

**Deutsch:** Firestrike Chat gibt es nur bei Google Play (Entwickler Celestial0579) und in den [Releases dieses Repositorys](https://github.com/Celestial0579/firestrike-chat/releases); jede andere Kopie stammt nicht vom Entwickler. Prüfen: `SHA256SUMS` neben jeder APK und der SHA-256-Fingerabdruck der Signatur (Tabelle oben, in der App unter Einstellungen > Über > „Signatur (SHA-256)“). Google Play signiert mit einem eigenen Schlüssel: Die Kopien von Google Play und von GitHub haben verschiedene Fingerabdrücke und können sich nicht gegenseitig aktualisieren; zum Wechseln die App vorher deinstallieren.

Release steps: sign the release APK, `apksigner verify --print-certs` (fingerprint must match the table), `sha256sum firestrike-chat-<version>.apk > SHA256SUMS`, upload both. Never upload the app bundle (AAB) to a GitHub release.

## Build

Requirements: JDK 17, Android SDK with platform 36 and build-tools 36.0.0, Gradle 8.14.3.

### Gradle wrapper

The repository contains `gradle/wrapper/gradle-wrapper.properties` (pinned `distributionUrl` and `distributionSha256Sum`) but **no** `gradle-wrapper.jar` or `gradlew` scripts (no binaries in the repo). Generate them once with an installed Gradle:

```
gradle wrapper --gradle-version 8.14.3 --distribution-type bin
```

This keeps the pinned checksum. Afterwards use `./gradlew` as usual. The generated files are git-ignored.

### Local build

```
./gradlew test lint assembleDebug          # tests, lint, debug APK
./gradlew assembleRelease bundleRelease     # release APK + AAB (R8 minified, resources shrunk)
```

Outputs: `app/build/outputs/apk/` and `app/build/outputs/bundle/release/`.

### Docker build (small Linux host)

```
tools/docker-build/build.sh /path/to/out
tools/docker-build/build.sh --memory 3072 --cpus 2 /path/to/out
tools/docker-build/build.sh --clean
```

- Prints `free -m` and refuses to start (exit 3) unless available memory is at least the container limit (default 2560 MB) plus 1024 MB.
- Builds a throwaway image (Temurin JDK 17, Android command-line tools, platform 36, build-tools 36.0.0, Gradle from `gradle-wrapper.properties`; every download is checked against its sha256).
- Runs the build with `--memory`, `--cpus 3`, the source mounted read-only and copied inside, Gradle heap `-Xmx1536m -XX:MaxMetaspaceSize=512m`, two workers, Kotlin compiler in-process, `--no-daemon`.
- Gradle caches and the SDK live on a named volume (`--cache-volume`, default `owui-client-build-cache`), so reruns do not download again.
- Copies APKs, the AAB, lint and test reports to the output directory and prints the sha256 of every file.
- Store screenshots: `test` also renders the Google Play phone screenshots on the JVM (Paparazzi, `StoreScreenshotsTest`, no emulator; first run downloads about 170 MB of layoutlib from Google Maven) and the build copies them from `app/build/reports/paparazzi/debug/store/` to `OUT_DIR/screenshots/` as `<language>_<n>_<screen>.png`, ready for `fastlane/metadata/android/<language>/images/phoneScreenshots/<n>.png`.
- `--clean` removes the image and the cache volume.

## Design and brand

The look follows the Firestrike brand from [firestrike-branding](https://github.com/Celestial0579/firestrike-branding), pinned to commit `e795fe48e750c06b737309cca9bdf805bcc4eb89` in `tools/branding/PIN`:

- `app/src/main/res/values/firestrike.xml`: colors (light and dark), radius, sizes, spacing, line heights and system font names, copied unchanged from `exporte/android/values/`.
- `app/src/main/res/drawable/fs_symbol_*.xml` and `app/src/main/res/mipmap-anydpi-v26/fs_symbol.xml`: the launcher icon, copied unchanged from `exporte/android/symbol/`.
- `ui/theme/Theme.kt` maps the brand roles to Material 3. Code names roles (`stahl`, `glut`, `funke` ...), never hex values. Dynamic color (Material You) is off on purpose, because it would replace the brand colors.

`tools/branding/check.sh` fetches the pinned commit, runs `marke.py abgleichen app/src/main/res/values/firestrike.xml --streng` and checks that every copied file is byte-identical. The Docker build runs it before Gradle. To update the brand: copy the new export, set the new commit in `tools/branding/PIN`, run the check.

## App identity

`applicationId` and the display name are defined once in `gradle.properties` (`APP_ID=io.github.celestial0579.firestrikechat`, `APP_NAME=Firestrike Chat`). The applicationId must never change once the app is in a store. The Kotlin namespace `io.github.celestial0579.owuiclient` is internal and independent of it. Version: `VERSION_CODE` / `VERSION_NAME` in the same file. The source link under Settings > About comes from `SOURCE_URL` there as well (https://github.com/Celestial0579/firestrike-chat; an empty value hides it, anything but an `https://` URL fails the build). Debug builds get the suffix `.debug`.

## Release signing

No key is ever stored in the repository. Release builds are signed when either

- the environment variables `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD` are set, or
- an untracked `keystore.properties` exists in the repository root (copy `keystore.properties.example`; the file is git-ignored).

Without either, `assembleRelease`/`bundleRelease` produce unsigned outputs (for example for F-Droid, which signs itself). With the Docker build, use the environment variables; the keystore file is mounted read-only into the container.

## Google Play and F-Droid

- targetSdk/compileSdk 36, minSdk 26; release builds are AAB (`bundleRelease`) and APK, minified with R8 and resource shrinking.
- Store texts for both stores: `fastlane/metadata/android/{en-US,de-DE}/` (title, short and full description, changelogs).
- Privacy policy: [PRIVACY.md](PRIVACY.md); public page for Google Play and the in-app link under Settings > About: https://firestrike.de/datenschutz/#firestrike-chat (`PRIVACY_URL` in `gradle.properties`). Data safety (Play Console): data is declared as collected (it leaves the device), for app functionality only, not shared, not all encrypted in transit (plain http after a warning); it goes only to the user's own server, never to the developer. Per data type: messages (required); e-mail address, voice recordings, photos, videos, files and docs, in-app search history, other user-generated content (optional).
- No Google Play Services, Firebase, analytics or ads; all dependencies come from Maven Central or Google Maven. The dependency-metadata blob is disabled for APK and AAB (`dependenciesInfo`).
- Permissions of the release build (merged manifest, read from the v0.5.0 release APK, plus the permissions added in 0.5.6 and 0.6.0); details in [PRIVACY.md](PRIVACY.md#permissions):

  | Permission | Why | When |
  |---|---|---|
  | `INTERNET` | Connect to the user's own server | Granted at install |
  | `RECORD_AUDIO` | Dictation, voice mode, audio recordings, optional wake word | Asked the first time one of them is used |
  | `POST_NOTIFICATIONS` | "Answer ready" notification (local, no push service); wake word notice with "Stop" | Asked once (Android 13+); can be switched off |
  | `FOREGROUND_SERVICE` | Finish an answer after leaving the app (`shortService`); run the wake word listener | Granted at install |
  | `FOREGROUND_SERVICE_MICROPHONE` | Wake word: on-device listening while its notification is shown | Granted at install; used only when the wake word is switched on |
  | `RECEIVE_BOOT_COMPLETED` | Wake word: after a restart or app update, show "Resume listening" (does not start the microphone) | Granted at install; does nothing while the wake word is off |
  | `SYSTEM_ALERT_WINDOW` (optional) | Wake word: open voice mode from the background; nothing is drawn over other apps | Only after "Open voice mode from the background" is switched on, given in Android's settings |
  | `WAKE_LOCK` | Wake word on a locked phone: keep the processor awake while answering by voice (max 15 min) | Granted at install |
  | `USE_BIOMETRIC` | Device check before raising the lock screen level or changing its model | Granted at install |
  | `SET_ALARM` | Voice mode "Timer 10 minutes": the clock app sets the timer | Granted at install |
  | `<applicationId>.DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION` | Added by AndroidX Core: keeps the app's own runtime broadcast receivers private to the app | Internal, signature level, never shown to the user |

  No camera, storage, photo, contacts or location permission: photos and files come from the system pickers, camera photos from the camera app.

  **Deutsch:** Berechtigungen: Internet (eigener Server), Mikrofon (Diktat, Sprachmodus, Sprachaufnahmen, optionales Weckwort; erst bei der ersten Nutzung gefragt), Benachrichtigungen („Antwort fertig“, Hinweis des Weckworts), Vordergrunddienst (Antwort zu Ende schreiben; Weckwort), Vordergrunddienst Mikrofon (Weckwort, nur wenn eingeschaltet), Start nach Neustart (nur Hinweis „Weiter zuhören“, startet kein Mikrofon), „Über anderen Apps einblenden“ (optional, nur um nach dem Weckwort den Sprachmodus aus dem Hintergrund zu öffnen; blendet nichts ein). Dazu eine interne Berechtigung von AndroidX, die die eigenen Empfänger der App privat hält. Keine Kamera-, Speicher-, Foto-, Kontakt- oder Standortberechtigung.
- Backups exclude credentials and WebView data (`dataExtractionRules`, `fullBackupContent`).
- Wake word: foreground service of type `microphone` (`FOREGROUND_SERVICE_MICROPHONE`) and `RECEIVE_BOOT_COMPLETED` (only for a "resume listening" notification). Play Console needs the foreground service declaration with a short video of the user switching it on. Store texts and graphics never name the wake word phrase (third-party trademark).
- Native code: the wake word frontend (`app/src/main/cpp`) is built with the NDK for arm64-v8a, armeabi-v7a and x86_64; the build image installs NDK and CMake (`tools/docker-build`).
- The launcher icon is not under a free license (see "License" below). F-Droid lists such apps with the "NonFreeAssets" anti-feature.

## Third-party licenses

| Dependency | License |
|---|---|
| AndroidX Core KTX (also NotificationCompat), Activity Compose, Lifecycle (runtime/viewmodel compose), Navigation Compose, DataStore Preferences | Apache-2.0 |
| Jetpack Compose (UI, Material 3, Material Icons Core) | Apache-2.0 |
| Kotlin standard library, kotlinx.coroutines, kotlinx.serialization | Apache-2.0 |
| OkHttp, Okio | Apache-2.0 |
| multiplatform-markdown-renderer-m3 (com.mikepenz) | Apache-2.0 |
| JetBrains Markdown (transitive) | Apache-2.0 |
| LiteRT `com.google.ai.edge.litert:litert` 1.4.2 (with `litert-api`), wake word inference | Apache-2.0 |
| TensorFlow Lite microfrontend (C sources in `app/src/main/cpp/microfrontend`, TensorFlow v2.22.1) | Apache-2.0 |
| KISS FFT 131.1.0 (C sources in `app/src/main/cpp/microfrontend/kissfft`) | BSD-3-Clause |
| ESPHome micro_wake_word model collection (wake word model and manifest in `app/src/main/assets/wakeword`, Open Home Foundation) | Apache-2.0 (incl. model weights; no trademark rights) |
| Ava (brownard), adapted wake word code | Apache-2.0 |
| Test only: JUnit 4 | EPL-1.0 (test scope, not shipped) |
| Test only: kotlinx-coroutines-test, OkHttp MockWebServer, Paparazzi (with Android layoutlib) | Apache-2.0 (test scope, not shipped) |

Build tools (Android Gradle Plugin, Kotlin Gradle plugin, Gradle) are Apache-2.0 and not part of the app. The Android NDK and CMake are used only in the build. Sources, pinned commits and checksums of the wake word files: [third_party/WAKEWORD-SOURCES.md](third_party/WAKEWORD-SOURCES.md).

## Continuous integration

`.github/workflows/build.yml` runs on every push to `main`, on pull requests and by hand: the same Docker build as above (`tools/docker-build/build.sh`, container limit 6 GB on the GitHub runner), so brand check, unit tests, store screenshots and lint are the same as locally. It uses no secrets; the APKs (with `SHA256SUMS`), test and lint reports and the store screenshots are uploaded as artifacts.

## Security

See [SECURITY.md](SECURITY.md): report security problems to support@firestrike.de.

## Contributing

See [CONTRIBUTING.md](CONTRIBUTING.md). Every source file carries `SPDX-License-Identifier: Apache-2.0` (except the unchanged third-party C sources under `app/src/main/cpp/microfrontend`, which keep their own headers); contributions are accepted under Apache-2.0, no CLA.

## License

Copyright 2026 The Firestrike Chat contributors.

Licensed under the [Apache License, Version 2.0](LICENSE). See [NOTICE](NOTICE).

**Exception: the Firestrike brand files.** The launcher icon (`app/src/main/res/drawable/fs_symbol_*.xml`, `app/src/main/res/mipmap-anydpi-v26/fs_symbol.xml`) is © 2026 Celestial0579, all rights reserved; it is not covered by the Apache License. Its use is governed by [MARKE.md](https://github.com/Celestial0579/firestrike-branding/blob/main/MARKE.md) of the branding repository. If you publish a fork, replace the icon with your own. The brand values in `app/src/main/res/values/firestrike.xml` are generated by the MIT-licensed tooling of that repository.
