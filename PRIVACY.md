# Privacy policy

*Applies to the Android app "Firestrike Chat", an unofficial client for Open WebUI.*

## Summary

- **Your data goes only to your server.** The app sends your data only to the Open WebUI server you enter (see "What the app sends to your server"). The developers receive none of it: the app has no server of its own and sends nothing to them or to third parties. Google Play calls such data "collected" because it leaves the device, so the app's Data safety section lists it as collected (for app functionality, not shared).
- **No analytics, no crash reporting services, no advertising, no tracking.** The app contains no third-party SDKs for these purposes and no Google Play Services.
- **Your data only goes to the server you enter.** The app talks exclusively to the Open WebUI server whose address you type in (and, if that server is protected by a login proxy or single sign-on, to the login pages that server redirects you to).
- **The login window does not report to Google.** It uses the Android System WebView with Safe Browsing lookups and WebView usage/diagnostics reporting switched off.

## What the app sends to your server

- chat messages (always: the core function)
- your e-mail address, when you sign in with e-mail and password or LDAP (not with an API key or single sign-on)
- voice recordings, when you use dictation, voice mode or audio recordings
- photos, videos and files you attach
- search queries (chats, notes, knowledge, people to share with)
- other content you create: ratings of answers, folder settings, web addresses to attach, share links

All of it is used only for the app's functions and is stored and processed by your server. Not sent: location, contacts, device or advertising IDs, crash or usage data.

## What the app stores on your device

| Data | Where | Protection |
|---|---|---|
| Server address, last used model | App-private storage | Contains no secrets |
| API key or session tokens, together with your account name, e-mail address and role as reported by the server | App-private storage | Encrypted with AES-256-GCM using a key held in the Android Keystore; excluded from backups and device transfer |
| Cookies of the login window (proxy / single sign-on) | App-private WebView storage | Excluded from backups and device transfer |

Your chats are stored on your Open WebUI server, not by the app. Signing out deletes the stored credentials, cookies and the login window's web storage from the device.

## Voice

- **Dictation and voice mode** record your voice only while you use them (microphone button, voice mode). The recording is sent to **your** Open WebUI server for speech recognition and deleted from the device right after.
- **Reading aloud** sends the answer text to your server, which returns the audio. If your server has no voice, the app uses the text-to-speech engine installed on your device; whether that engine works offline depends on the engine.
- Without the wake word (the default) the app does not listen in the background.
- **Headset button:** while voice mode or dictation is on, the app registers an Android media session so that the play/pause button of a Bluetooth or wired headset works like a tap. The session carries no title, artwork or other content and is removed when voice mode or dictation ends; outside of that the app does not take the button, unless you switch on **Headset button starts voice mode** (off by default): then the session stays open while the wake word listens, and a press starts voice mode like the wake word. No permission is needed.
- **Voice commands** (stop, again, louder, faster, ...) are recognized in the app from the text your server returned for your recording; they are not sent on as a message.
- **Timer by voice** ("Timer 10 minutes") hands the length to your clock app through Android; the app sends nothing for it to any server.
- **Notes by voice** ("Note: ...") are saved as a private note on **your** Open WebUI server, only after the app read the text back and you said "yes".

## Answer notifications and Android Auto

- The "answer ready" notification shows your last question and the answer as a conversation on your phone. It has a **Reply** action and a hidden **Mark as read** action. A reply you type or speak there is sent to **your** Open WebUI server into the same chat (as a voice message, so the server answers short and speakable); the answer is added to the notification. The conversation text is kept in memory only, never stored by the app.
- If you use **Android Auto**, it can read these notifications aloud in the car and send your spoken reply through the same Reply action. Android Auto is an app by Google on your phone: what it does with notification content is governed by Google's terms, not by this app. The app itself contains no Android Auto or Google library and sends nothing to Google; without Android Auto nothing changes.

## Wake word (optional, off by default)

- When you switch on **Wake word** in the settings, the app listens with the microphone for the chosen phrase while a notification is shown (Android also shows the green microphone dot). Recognition runs **only on your device**: the audio stays in memory, goes only through the on-device recognizer and is neither stored nor sent anywhere.
- Only when the phrase is heard does the normal voice mode start; from then on the voice-mode rules above apply (your recording goes to **your** server). While voice mode or dictation runs, the wake word does not listen; it listens again afterwards.
- If the app is in the background when the phrase is heard, Android does not let it open itself; it shows a notification instead, and voice mode starts when you tap it. If you switch on **Open voice mode from the background** and give the Android permission "Display over other apps", the app opens voice mode itself instead. The app uses this permission only for that and draws nothing over other apps; you can take it back in the Android settings at any time.
- The **quick settings tile "Wake word"** switches listening on and off. Listening starts only when you tap it; if Android does not allow the microphone at that moment, the "Resume listening" notification appears instead.
- The **wake word test** in the settings counts detections and false accepts and reads the battery level from Android (no permission needed) to show the battery use per hour. Nothing is recorded or stored; the counters are deleted when you leave the test screen.
- Listening stops when you switch the wake word off or tap "Stop" in its notification; the microphone is released right away. After a restart of the phone or an app update, the app only shows a "Resume listening" notification; listening starts again when you tap it or open the app (Android does not allow starting the microphone in the background).
- Listening uses extra battery.

## Share links

When you share a chat, the app asks **your** server to create a share link, the same link the web interface creates. The link points to a copy of the chat as it is at that moment and is stored on your server. Who can open it is decided by your server: only you (and administrators, if the server allows them access to chats), all signed-in users of the server, or anyone with the link, as you choose in the share dialog and as your server permits. Older servers (before Open WebUI 0.14) let every signed-in user with the link open it. The app hands the link to the Android share sheet only when you tap "Share link"; the app itself sends it nowhere else. Deleting the link in the app deletes it on the server.

- **Sharing with people and groups:** you can also give named users or groups of your server access to a share link or to a folder. To find them, the app sends what you type in the people search to **your** server (the same user search the web interface uses) and shows the users and groups your server returns; the app keeps their names in memory only while it runs.
- **Share mode:** "Clone only" lets others continue in their own copy; "Allow replies" lets them write in the shared chat or in the chats of a shared folder. Folders are shared only by their owner.
- **Folder settings** (name, description, system prompt, knowledge) are stored on your server, like in the web interface. The folder's system prompt and knowledge are applied by your server to every chat in the folder.

## Export

Exporting a chat loads it from **your** server and either writes it into a file you pick with the system file dialog, or hands it to the app you pick in the Android share sheet. For the share sheet, short text exports are passed as text; other exports are written into a temporary file in the app's own cache and shared through a private file provider with that one app. Export files older than an hour are deleted at the next export. The app needs no storage permission and sends the export nowhere else.

## Server-managed chats (live connection)

- With **Server-managed chats** switched on (the default when your server offers it), the app keeps a live connection (WebSocket) to **your** Open WebUI server while a chat is open or an answer is being written, the same connection the web interface uses. It signs in with the same credential as every other request.
- Over it your server sends the progress of your own chats (answer text, status lines, sources, generated images, code interpreter results), also for chats you continue on another device, and asks for approval when a tool needs it. Your server writes and stores the answer itself, so it also finishes when you leave the app.
- The connection goes only to your server and is closed when no chat is on screen. Switch the setting off to use the direct mode instead, where the app receives the answer as a plain response and saves the chat itself.
- After a thumbs rating, the app asks **your** server to suggest a few tags for the rated answer (like the web interface does); they are stored with the rating on your server.

## Attachments

- **Photos and files** you pick (system photo picker, system file picker) or take with the camera are uploaded only to **your** Open WebUI server, which stores them like files attached in the web interface. The app sees only the files you choose; it needs no storage or photo permission.
- **Camera photos** are taken by your camera app. The app hands it a temporary file in its own cache (shared through a private file provider for that one photo) and needs no camera permission.
- Before the upload the app copies the file into its cache (photos are rotated and scaled down there) and deletes the copy right after the upload; leftovers from an interrupted upload are removed the next time you attach something. Small previews of images are kept in memory only.
- **Audio recordings** ("Record audio" in the "+" menu) use the microphone only while the recording bar is shown. The recording is saved in the app cache, uploaded to **your** server like a file (with your device language, so the server can transcribe it) and deleted from the device right after the upload; "cancel" deletes it without uploading.
- **Web pages**: the address you enter is sent to **your** server, which fetches the page itself (the phone does not open it) and keeps its text with the chat.
- **Notes and earlier chats** are listed from your server and attached by reference; the server reads their content when it answers. Nothing leaves your server for this.
- Removing an attachment before sending does not delete the file that was already uploaded to your server; you can delete it in the web interface.

## Permissions

| Permission | Why | When it is requested |
|---|---|---|
| `INTERNET` | Connect to your server | Granted at install |
| `RECORD_AUDIO` (microphone) | Dictation, voice mode, audio recordings as attachments and the optional wake word | The first time you tap the microphone, start voice mode, choose "Record audio" or switch on the wake word |
| `POST_NOTIFICATIONS` | "Answer ready" notification while the app is in the background (local, no push service) | Once, when you send the first message (Android 13 and newer); can be switched off in the app settings |
| `FOREGROUND_SERVICE` | Keeps the app alive for a few minutes so that an answer can finish after you leave the app; runs the wake word listener | Granted at install |
| `FOREGROUND_SERVICE_MICROPHONE` | Wake word: listening on the device while its notification is shown | Granted at install; used only when you switch the wake word on (the microphone permission is asked then) |
| `RECEIVE_BOOT_COMPLETED` | Wake word: after a restart or an app update, shows the "Resume listening" notification (it does not start the microphone) | Granted at install; does nothing while the wake word is off |
| `SYSTEM_ALERT_WINDOW` ("Display over other apps", optional) | Wake word: lets the app open voice mode when the phrase is heard while the app is in the background. Nothing is drawn over other apps | Only when you switch on "Open voice mode from the background"; the app explains it first, then you give it in Android's settings. Without it, the "tap to talk" notification is used |
| `WAKE_LOCK` | Wake word on a locked phone: keeps the processor awake while the app answers by voice (at most 15 minutes) | Granted at install; used only for that |
| `USE_BIOMETRIC` | Raising the lock screen level or changing its model needs your fingerprint, face or screen lock | Granted at install; the check runs only when you change those settings |
| `SET_ALARM` | "Timer 10 minutes" in voice mode: the clock app sets the timer | Granted at install; used only when you ask for a timer |

## Server operators

The Open WebUI server you connect to is operated by you or by someone you chose. What that server does with your data is governed by its operator, not by this app.

## Contact

Questions about this policy: support@firestrike.de. Source code: https://github.com/Celestial0579/firestrike-chat. The German version of this policy is published at https://firestrike.de/datenschutz/#firestrike-chat.
