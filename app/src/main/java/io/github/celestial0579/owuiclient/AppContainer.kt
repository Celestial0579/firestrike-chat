// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import io.github.celestial0579.owuiclient.data.api.OwuiApi
import io.github.celestial0579.owuiclient.data.auth.ProxyGate
import io.github.celestial0579.owuiclient.data.auth.ProxyHandler
import io.github.celestial0579.owuiclient.data.auth.SessionManager
import io.github.celestial0579.owuiclient.data.auth.accountKey
import io.github.celestial0579.owuiclient.data.auth.resetOnAccountChange
import io.github.celestial0579.owuiclient.data.cookie.AndroidCookieBackend
import io.github.celestial0579.owuiclient.data.cookie.WebSessionCleaner
import io.github.celestial0579.owuiclient.data.cookie.WebViewCookieJar
import io.github.celestial0579.owuiclient.data.repository.AttachmentRepository
import io.github.celestial0579.owuiclient.data.repository.AttachmentSourceRepository
import io.github.celestial0579.owuiclient.data.repository.AuthRepository
import io.github.celestial0579.owuiclient.data.repository.ChatRepository
import io.github.celestial0579.owuiclient.data.repository.FolderRepository
import io.github.celestial0579.owuiclient.data.repository.LiveChatRepository
import io.github.celestial0579.owuiclient.data.repository.MessageRepository
import io.github.celestial0579.owuiclient.data.repository.SharingRepository
import io.github.celestial0579.owuiclient.data.secure.CredentialStore
import io.github.celestial0579.owuiclient.data.secure.KeystoreCipher
import io.github.celestial0579.owuiclient.data.settings.SettingsStore
import io.github.celestial0579.owuiclient.data.socket.OwuiSocket
import io.github.celestial0579.owuiclient.data.voice.AudioPlayer
import io.github.celestial0579.owuiclient.data.voice.DeviceTts
import io.github.celestial0579.owuiclient.data.voice.VoiceRecorder
import io.github.celestial0579.owuiclient.data.voice.VoiceRepository
import io.github.celestial0579.owuiclient.system.AppState
import io.github.celestial0579.owuiclient.system.BatteryMeter
import io.github.celestial0579.owuiclient.system.ChatUpdates
import io.github.celestial0579.owuiclient.system.HeadsetButton
import io.github.celestial0579.owuiclient.system.ExportFiles
import io.github.celestial0579.owuiclient.system.LaunchRequests
import io.github.celestial0579.owuiclient.system.NotificationReplies
import io.github.celestial0579.owuiclient.system.ReplyNotifier
import io.github.celestial0579.owuiclient.system.WakeWordController
import io.github.celestial0579.owuiclient.system.WakeWordNotifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.withContext

private val Context.settingsDataStore: DataStore<Preferences> by preferencesDataStore(name = "settings")

// File name is referenced by res/xml/data_extraction_rules.xml and backup_rules.xml.
private val Context.credentialsDataStore: DataStore<Preferences> by preferencesDataStore(name = "credentials")

/**
 * Manual dependency injection. Later stages (voice, notifications, files, assistant) add their
 * services here without touching the screens.
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    val settings = SettingsStore(appContext.settingsDataStore)
    val credentials = CredentialStore(appContext.credentialsDataStore, KeystoreCipher())

    private val cookieJar = WebViewCookieJar(AndroidCookieBackend()) { settings.current.server }

    private val sessionManager = SessionManager(
        store = credentials,
        refresher = { refreshToken, requestId -> api.refreshSessionBlocking(refreshToken, requestId) },
    )

    val api: OwuiApi by lazy {
        OwuiApi(
            settings = { settings.current },
            cookieJar = cookieJar,
            tokenProvider = sessionManager,
            userAgent = "FirestrikeChat-Android/" + BuildConfig.VERSION_NAME,
        )
    }

    val proxyGate = ProxyGate()
    val proxy = ProxyHandler(proxyGate) { api.probe() }

    val auth: AuthRepository by lazy { AuthRepository(api, credentials, deviceName()) }
    val chats: ChatRepository by lazy { ChatRepository(api, proxy) }
    val webSession = WebSessionCleaner(appContext)

    // Chat history: folders, tags, archive, server search, share links.
    val folders: FolderRepository by lazy { FolderRepository(api, proxy) }
    // Sharing chats and folders with named users and groups.
    val sharing: SharingRepository by lazy { SharingRepository(api, proxy) }
    // Chat export to a document or the share sheet (no storage permission).
    val exportFiles: ExportFiles by lazy { ExportFiles(appContext) }

    // Stage 2: voice, entry points and notifications.
    val voice: VoiceRepository by lazy { VoiceRepository(api, proxy, appContext.cacheDir) }
    val recorder: VoiceRecorder by lazy { VoiceRecorder(appContext) }
    val audioPlayer: AudioPlayer by lazy { AudioPlayer(appContext) { settings.current.voiceSpeed } }
    val deviceTts: DeviceTts by lazy { DeviceTts(appContext) { settings.current.voiceSpeed } }
    val appState = AppState()

    /** A text of the app in the phone's language (for spoken hints outside a screen). */
    fun text(id: Int, vararg args: Any): String = appContext.getString(id, *args)

    fun plural(id: Int, count: Int): String = appContext.resources.getQuantityString(id, count, count)

    /**
     * Sets a timer in the phone's clock app (voice mode, "Timer 10 Minuten"); false without a
     * clock app that takes it. Only while the app is on screen: Android blocks it from the
     * background.
     */
    fun setTimer(seconds: Int, label: String): Boolean {
        val intent = android.content.Intent(android.provider.AlarmClock.ACTION_SET_TIMER)
            .putExtra(android.provider.AlarmClock.EXTRA_LENGTH, seconds)
            .putExtra(android.provider.AlarmClock.EXTRA_MESSAGE, label)
            .putExtra(android.provider.AlarmClock.EXTRA_SKIP_UI, true)
            .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            appContext.startActivity(intent)
            true
        } catch (e: android.content.ActivityNotFoundException) {
            false
        } catch (e: SecurityException) {
            false
        }
    }

    /** Media volume one step up or down ("lauter" / "leiser" in voice mode); Android shows its slider. */
    fun adjustVolume(up: Boolean) {
        appContext.getSystemService(android.media.AudioManager::class.java)?.adjustStreamVolume(
            android.media.AudioManager.STREAM_MUSIC,
            if (up) android.media.AudioManager.ADJUST_RAISE else android.media.AudioManager.ADJUST_LOWER,
            android.media.AudioManager.FLAG_SHOW_UI,
        )
    }
    val launches = LaunchRequests()
    val notifier = ReplyNotifier(appContext)

    // Replies from the "answer ready" notification (also Android Auto) and the headset button.
    val chatUpdates = ChatUpdates()
    val notificationReplies: NotificationReplies by lazy { NotificationReplies(appContext, this) }
    val headset = HeadsetButton(appContext)

    // On-device wake word (off by default): listens only in WakeWordService, nothing is sent.
    val wakeWord = WakeWordController(appContext, settings)
    val wakeWordNotifier = WakeWordNotifier(appContext)
    val battery = BatteryMeter(appContext)

    // Composer: attachments (files, notes, chats, web pages), tools, knowledge.
    val attachments: AttachmentRepository by lazy {
        AttachmentRepository(api, proxy, appContext) { credentials.current.accountKey() }
    }
    val attachmentSources: AttachmentSourceRepository by lazy { AttachmentSourceRepository(api, proxy) }
    // Message details: ratings (evaluations API) and images inside answers.
    val messages: MessageRepository by lazy { MessageRepository(api, proxy) }

    /** Lives as long as the process: the live connection and its bookkeeping run here. */
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    // Server-managed chats: socket.io connection to the server while a chat screen is open.
    val live: LiveChatRepository by lazy {
        val socket = OwuiSocket(
            scope = appScope,
            transport = api.socketTransport(),
            token = { withContext(Dispatchers.IO) { sessionManager.token() } },
        )
        LiveChatRepository(api, proxy, settings, appScope, socket)
    }

    @Volatile
    private var initialized = false

    suspend fun init() {
        if (initialized) return
        settings.load()
        credentials.load()
        // Sign-in, sign-out or another account: answers cached for the previous sign-in go.
        resetOnAccountChange(
            appScope,
            credentials.state,
            listOf({ attachments.reset() }, { voice.reset() }, { sharing.reset() }),
        )
        initialized = true
    }

    private fun deviceName(): String = ("Android - " + Build.MODEL.orEmpty()).trim().take(100)
}
