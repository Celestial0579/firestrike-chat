# Roadmap

Stage 1 is the text chat client, stage 2 (voice and activation, version 0.2.0) is built on it. The architecture (`data/` with API, auth, repositories; `ui/` with one ViewModel per screen; manual DI in `AppContainer`) is prepared for the following stages. Items marked "Done" are implemented (0.4.0); the rest is open.

## Stage 1 - Basis (done)
- Onboarding with server check, API key / password (+ LDAP, MFA) / SSO login, forward-auth proxy support
- Model picker, chat list (paged, search, pin, archive, delete), streaming chat with Markdown, stop, copy, regenerate, edit
- Chats saved on the server so they show up in the web interface

## Message details (done)
- Sources/citations from the direct-mode stream (first SSE event `sources`) and from saved chats: chips, tappable `[n]` references, source sheet; saved as `message.sources`
- Alternatives of a message (`< 2/3 >`), the chosen branch is saved as `history.currentId`
- Rating (thumbs, reason, comment, 1-10) via `/api/v1/evaluations/feedback` plus `message.annotation` / `message.feedbackId`
- Continue response, model name and usage details per answer
- Reasoning, tool call and code interpreter blocks (0.14 `output` items and older `<details>` content), stored status lines, images in answers (authenticated loader with memory cache)
- Done: live status lines, image generation and code interpreter while answering (server-managed mode, see stage 2), automatic feedback tags after a thumbs rating (`/api/v1/system_model/tags/completions`, fallback `/api/v1/tasks/tags/completions`, like the web app), rating buttons hidden when the server's "Message rating" switch is off (`features.enable_message_rating`), full-screen image viewer (pinch zoom, pan, double tap)
- Open: the per-user permission `chat.rate_response` (not readable for the app), follow-up suggestions

## Stage 2 - Server-managed chats
- Done: optional "server-managed" mode (setting, default on when the server offers it: WebSocket transport enabled and Open WebUI 0.14 or newer). Own Engine.IO v4 / Socket.IO v5 client on the OkHttp WebSocket (`/ws/socket.io`, token in the connect packet, `user-join`, heartbeat, reconnect with backoff like the web app). Answers are started with `session_id`/`chat_id` like the web app's socket mode, the server stores them and streams `events` (completion, status, sources, files, code interpreter); tools use native function calling; stop cancels on the server (`/api/v1/chats/{id}/runs/cancel`); tool approvals and input questions of the server are shown as dialogs; open chats follow changes from other devices. Falls back to direct mode when the socket cannot connect within a few seconds
- Open: temporary chats in server-managed mode, the `execute` event (browser-side code), shared-chat rooms (`events:chat`)
- Done: chat history like the web sidebar (pinned, folders with subfolders, tags and tag filter, archive view, rename, server search over titles and messages, share links with audience)
- Done: new chat directly inside a folder (the completion carries `folder_id`, so the server applies the folder's system prompt and knowledge in direct mode too), long-press drag and drop of chats onto folders (plus "Move to folder"), folder settings (name, description, system prompt, knowledge) and folder sharing with named users and groups (read or write, owner only), share modes "Clone only" / "Allow replies" for chat links and folders, sharing chats with named users or groups, search snippets under search hits, chat clone (server copy, opens right away) and export (JSON like the web app, or Markdown; saved as a document or sent through the share sheet, no storage permission), mark as unread
- Open: marking a single chat as read on the server (the web app does this over socket.io; the app hides the unread marker locally after opening, and only chats marked as unread get the marker), unread counts on folders, folder settings the app does not edit yet (default models, machine and working directory), scrolling the drop panel while dragging (long folder lists: use "Move to folder")

## Stage 3 - Files and images (partly done)
- Done: "+" menu in the input bar: photos, camera, documents and knowledge bases; upload with processing status (polled), stored in `message.files` and sent like the web app (images as `image_url` parts with the file id, documents and knowledge bases as `files` for retrieval); thumbnails and name chips in sent messages
- Done: web search and tool selection when the server offers them (prompt-based function calling, since direct mode has no socket session)
- Done: display of generated images and code interpreter results from saved chats (see "Message details")
- Done: image generation and the code interpreter as switches in the "+" menu (server-managed mode, server switch and model capability), native function calling for tools in server-managed mode
- Done: attach notes (library picker, `type: "note"`), earlier chats (`type: "chat"`, the open chat left out) and web pages (one address per line; the server fetches them via `/api/v1/retrieval/process/url`, sent as `type: "text"` with the page text and `context: "full"`, or as file/image when the address points to one), all in the request's `files` like the web app
- Done: record audio as an attachment ("Record audio" in the "+" menu, same microphone permission as dictation; recording bar with length, level, cancel and stop; uploaded as `Recording-<date time>.m4a` with the device language as `metadata.language`, transcribed by the server unless the model takes audio)
- Done: "use entire document" switch on document, web page and knowledge attachments (tap the chip; sets `context: "full"`; shown as always on when the admin enabled full context)
- Open: cloud drives (Google Drive, OneDrive): they need OAuth client ids of the server's own Google/Microsoft apps and a picker sign-in, not available to the app
- Open: canvases and artifacts in the library picker (the web app lists them next to notes), paging in the note and chat pickers (first 60 results only), the "fits the full-text threshold" hint per file (needs `GET /api/v1/files/{id}`)

## Voice and activation (0.2.0, done unless marked open)
- Dictation via the server's speech-to-text (tap = dictate, hold = push-to-talk and send)
- Read answers aloud via the server's text-to-speech, sentence by sentence while the answer is written; device voice as fallback when the server has none
- Hands-free voice mode like the web app's call mode (listen, end of speech after 2 s of silence, answer, speak, listen again; tap to interrupt); sends `features.voice` so the server's voice prompt applies
- Start without opening the app: assistant gesture/button (choose the app as default assistant), quick settings tile, home screen widget, app shortcuts
- Local "answer ready" notification while the app is in the background, plus a short foreground service so the answer can finish
- Android Auto as a messaging app through notifications (no extra library): the "answer ready" notification is a conversation (`MessagingStyle`) with a reply action (text input, semantic action "reply") and an invisible "mark as read" action, declared in `res/xml/automotive_app_desc.xml`; a spoken reply from the car is sent into the chat in the background (as a voice message), saved like in the app, and its answer is posted to the same conversation
- Headset button: while voice mode or dictation is on, a platform media session takes the play/pause button of a Bluetooth or wired headset (voice mode: like a tap; dictation: stop and recognize); outside voice mode it does nothing

## Wake word (on-device, opt-in; done unless marked open)
- Settings switch (default off) and phrase list from `app/src/main/assets/wakeword/` (`<id>.json` + `.tflite`, microWakeWord v2); first phrase: the ready model of the ESPHome model collection
- Foreground service of type microphone (16 kHz mono, TensorFlow Lite microfrontend in C via JNI, LiteRT inference, sliding-window average against the model's cutoff); nothing leaves the phone before detection
- On detection: microphone released, voice mode starts (app visible) or a "tap to talk" notification (app in the background; Android blocks background activity starts); listening resumes after voice mode or dictation ends
- Started only from the visible app; after reboot or app update a "resume listening" notification (no microphone start from the background)
- Optional "display over other apps" permission (explained in the settings, asked only when "Open voice mode from the background" is switched on): detection then opens voice mode from the background; without it the "tap to talk" notification stays
- Quick settings tile "Wake word" (on/off; listening starts only from the tap, refused microphone falls back to the "resume listening" notification)
- On-device live test in the settings: detections, recognized/missed after "Say it now", false accepts per hour, battery drop in percent per hour (BatteryManager); no recording is stored
- Open: own phrase "Hey Firestrike" (train a microWakeWord model, separate download/training step); test against recorded sample sets (needs a sample collection)

## Design notes for later stages
- New services are created in `AppContainer` and injected into ViewModels; screens stay thin.
- Background work never opens a login window; it marks the session "login required" and posts a notification instead.
- Any new permission is requested at the moment it is needed and documented in `PRIVACY.md`.
