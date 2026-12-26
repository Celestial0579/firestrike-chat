// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.unit.dp
import app.cash.paparazzi.DeviceConfig
import app.cash.paparazzi.Paparazzi
import com.android.resources.Density
import com.android.resources.Keyboard
import com.android.resources.KeyboardState
import com.android.resources.Navigation
import com.android.resources.NightMode
import com.android.resources.ScreenOrientation
import com.android.resources.ScreenRatio
import com.android.resources.ScreenSize
import com.android.resources.TouchScreen
import io.github.celestial0579.owuiclient.data.auth.AuthKind
import io.github.celestial0579.owuiclient.data.chat.BranchPosition
import io.github.celestial0579.owuiclient.data.chat.ChatMessage
import io.github.celestial0579.owuiclient.data.dto.ChatListItem
import io.github.celestial0579.owuiclient.data.dto.ConfigFeatures
import io.github.celestial0579.owuiclient.data.dto.FolderDto
import io.github.celestial0579.owuiclient.data.dto.ModelDto
import io.github.celestial0579.owuiclient.data.dto.OAuthConfig
import io.github.celestial0579.owuiclient.data.dto.ServerConfig
import io.github.celestial0579.owuiclient.data.dto.TagDto
import io.github.celestial0579.owuiclient.data.dto.ToolDto
import io.github.celestial0579.owuiclient.data.dto.VoiceDto
import io.github.celestial0579.owuiclient.ui.chat.CallPhase
import io.github.celestial0579.owuiclient.ui.chat.CallState
import io.github.celestial0579.owuiclient.ui.chat.ChatActions
import io.github.celestial0579.owuiclient.ui.chat.ChatContent
import io.github.celestial0579.owuiclient.ui.chat.ChatUiState
import io.github.celestial0579.owuiclient.ui.chat.ComposerActions
import io.github.celestial0579.owuiclient.ui.chat.ComposerMenu
import io.github.celestial0579.owuiclient.ui.chat.ComposerUiState
import io.github.celestial0579.owuiclient.ui.chats.ChatListActions
import io.github.celestial0579.owuiclient.ui.chats.ChatListContent
import io.github.celestial0579.owuiclient.ui.chats.ChatListState
import io.github.celestial0579.owuiclient.ui.chats.HistoryTab
import io.github.celestial0579.owuiclient.ui.login.LoginActions
import io.github.celestial0579.owuiclient.ui.login.LoginContent
import io.github.celestial0579.owuiclient.ui.login.LoginState
import io.github.celestial0579.owuiclient.ui.settings.SettingsActions
import io.github.celestial0579.owuiclient.ui.settings.SettingsContent
import io.github.celestial0579.owuiclient.ui.settings.SettingsState
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import io.github.celestial0579.owuiclient.ui.theme.OwuiTheme
import io.github.celestial0579.storeshots.StoreShots
import io.github.celestial0579.storeshots.isPaparazziVerifying
import io.github.celestial0579.storeshots.whiteboardPng
import java.util.Locale
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject
import org.junit.After
import org.junit.Assume
import org.junit.AssumptionViolatedException
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.RuleChain
import org.junit.rules.TestName
import org.junit.rules.TestRule
import org.junit.runner.Description
import org.junit.runner.RunWith
import org.junit.runners.Parameterized
import org.junit.runners.model.Statement

/**
 * Google Play screenshots, rendered on the JVM with Paparazzi (no emulator), English and German,
 * dark theme, 9:16 portrait:
 * - phone: six screens, 1080 x 1920 px -> build/reports/paparazzi/debug/store/<language>_<n>_<screen>.png
 *   (for example de-DE_1_chat.png) -> fastlane/metadata/android/<language>/images/phoneScreenshots/<n>.png
 * - 7" tablet (1080 x 1920 px, 720 dp wide) and 10" tablet (1440 x 2560 px, 960 dp wide): screens 1, 2, 4
 *   and 5 -> <language>-sevenInch_<n>_<screen>.png / <language>-tenInch_<n>_<screen>.png ->
 *   images/sevenInchScreenshots/ and images/tenInchScreenshots/ (numbered 1 to 4).
 *
 * All content is made up (example.org hosts, no real people). The screens are the stateless
 * `...Content` composables of the app with fake state and no-op actions.
 */
@RunWith(Parameterized::class)
class StoreScreenshotsTest(private val language: StoreLanguage, private val device: StoreDevice) {

    private val paparazzi = Paparazzi(
        deviceConfig = device.config.copy(locale = language.qualifier),
        snapshotHandler = StoreShots(
            language.tag + device.fileSuffix,
            device.config.screenWidth,
            device.config.screenHeight,
        ),
        useDeviceResolution = true,
    )

    @get:Rule
    val rules: RuleChain = RuleChain.outerRule(SkipOnRenderFailure()).around(paparazzi)

    @get:Rule
    val testName = TestName()

    @Before
    fun onlyScreensOfThisDevice() {
        val screen = testName.methodName.substringBefore('[')
        Assume.assumeTrue("not a ${device.name} store screen", device.screens == null || screen in device.screens)
    }

    private var previousLocale: Locale = Locale.getDefault()

    @Before
    fun useLanguage() {
        // Relative dates (DateUtils) and number formats follow the JVM default locale.
        previousLocale = Locale.getDefault()
        Locale.setDefault(language.locale)
    }

    @After
    fun restoreLanguage() {
        Locale.setDefault(previousLocale)
    }

    private fun t(english: String, german: String): String = if (language == StoreLanguage.DE_DE) german else english

    // ------------------------------------------------------------------ screens

    @Test
    fun s1_chat() {
        // One question and its answer only, both short enough to fit the list together with the
        // wrapped action rows: the list then starts at a message boundary, not inside a bubble.
        val question = message(
            "u1", null, "user",
            t("Cancel a call after 5 seconds?", "Aufruf nach 5 Sekunden abbrechen?"),
            minutesAgo = 2,
        )
        val answer = message(
            "a1", "u1", "assistant",
            lines(
                t("Wrap the call in **`withTimeout`** [1]:", "Nimm daf\u00fcr **`withTimeout`** [1]:"),
                "",
                "```kotlin",
                "val user = withTimeout(5_000) {",
                "    api.loadUser(id)",
                "}",
                "```",
            ),
            raw = buildJsonObject {
                putJsonArray("statusHistory") {
                    addJsonObject {
                        put("description", t("Searched 2 sources", "2 Quellen durchsucht"))
                        put("done", true)
                    }
                }
                putJsonArray("sources") {
                    addJsonObject {
                        putJsonObject("source") {
                            put("id", "web_search")
                            put("name", "Web")
                        }
                        putJsonArray("document") {
                            add(JsonPrimitive("withTimeout runs a block with a time limit."))
                            add(JsonPrimitive("withTimeoutOrNull returns null on timeout."))
                        }
                        putJsonArray("metadata") {
                            addJsonObject {
                                put("source", "https://docs.example.org/coroutines/timeouts")
                                put("name", t("Cancellation and timeouts", "Abbruch und Timeouts"))
                            }
                            addJsonObject {
                                put("source", "https://docs.example.org/api/with-timeout-or-null")
                                put("name", "withTimeoutOrNull")
                            }
                        }
                    }
                }
                putJsonObject("usage") { put("total_tokens", 412) }
            },
            minutesAgo = 2,
        )
        shot {
            ChatContent(
                state = chatState(
                    title = t("Kotlin: timeouts", "Kotlin: Timeouts"),
                    messages = listOf(question, answer),
                ),
                composer = ComposerUiState(),
                branches = mapOf("a1" to BranchPosition(2, 2)),
                webSearchOffered = true,
                actions = NoChatActions,
                composerActions = NoComposerActions,
                // Should the two messages ever be taller than the list, the oldest item (the
                // question; reverse layout) still starts at the top edge.
                listState = rememberLazyListState(initialFirstVisibleItemIndex = 1),
                onBack = {},
                onRated = {},
                onSources = { _, _ -> },
                onInfo = {},
            )
        }
    }

    @Test
    fun s2_chatList() {
        fun chat(id: String, title: String, minutesAgo: Long) =
            ChatListItem(id = id, title = title, updatedAt = (NOW - minutesAgo * 60).toDouble())
        val state = ChatListState(
            tab = HistoryTab.CHATS,
            pinned = listOf(
                chat("p1", t("Weekly team update (draft)", "Wochenbericht f\u00fcrs Team (Entwurf)"), 95),
                chat("p2", t("Lisbon trip: packing list", "Lissabon-Reise: Packliste"), 60 * 26),
            ),
            chats = listOf(
                chat("c1", t("Kotlin: timeouts", "Kotlin: Timeouts"), 2),
                chat("c2", t("Summarize the Q3 report", "Q3-Bericht zusammenfassen"), 40),
                chat("c3", t("TCP vs. UDP in two sentences", "TCP vs. UDP in zwei S\u00e4tzen"), 60 * 5),
                chat("c4", t("Quick chickpea curry", "Schnelles Kichererbsen-Curry"), 60 * 30),
                chat("c5", t("Regex for postal codes", "Regex f\u00fcr Postleitzahlen"), 60 * 50),
                chat("c6", t("Polite reminder email", "H\u00f6fliche Erinnerungsmail"), 60 * 24 * 3),
                chat("c7", t("Home network VLAN plan", "VLAN-Plan f\u00fcrs Heimnetz"), 60 * 24 * 6),
            ),
            tags = listOf(
                TagDto("work", t("work", "arbeit")),
                TagDto("kotlin", "kotlin"),
                TagDto("travel", t("travel", "reisen")),
                TagDto("recipes", t("recipes", "rezepte")),
            ),
            folders = listOf(FolderDto(id = "f1", name = t("Projects", "Projekte"))),
        )
        shot {
            ChatListContent(state = state, actions = NoChatListActions, onOpenChat = {}, onNewChat = {}, onSettings = {})
        }
    }

    @Test
    fun s3_composerMenu() {
        val files = buildJsonObject {
            putJsonArray("files") {
                addJsonObject {
                    put("type", "image")
                    put("name", "whiteboard.png")
                    put("url", "data:image/png;base64," + whiteboardPng())
                }
                addJsonObject {
                    put("type", "file")
                    put("id", "file-1")
                    put("name", t("Q3-report.pdf", "Q3-Bericht.pdf"))
                    put("content_type", "application/pdf")
                }
            }
        }
        val question = message(
            "u1", null, "user",
            t(
                "Summarize the report and compare it with the whiteboard photo.",
                "Fass den Bericht zusammen und vergleiche ihn mit dem Whiteboard-Foto.",
            ),
            raw = files,
            minutesAgo = 3,
        )
        val answer = message(
            "a1", "u1", "assistant",
            lines(
                t("**Key points of the report**", "**Kernpunkte des Berichts**"),
                "",
                t("- Revenue up 12 % on the previous quarter", "- Umsatz 12 % \u00fcber dem Vorquartal"),
                t("- Two of three milestones reached", "- Zwei von drei Meilensteinen erreicht"),
                t("- The whiteboard plan moves the launch to May", "- Laut Whiteboard verschiebt sich der Start in den Mai"),
                t("- Support tickets down by a fifth", "- Ein F\u00fcnftel weniger Support-Tickets"),
                t("- Hiring: two of four positions filled", "- Personal: zwei von vier Stellen besetzt"),
                "",
                t(
                    "**Report vs. whiteboard:** both name the same three goals. The report still plans the " +
                        "launch for April; the photo shows May, with \"beta feedback\" as the reason.",
                    "**Bericht vs. Whiteboard:** Beide nennen dieselben drei Ziele. Der Bericht plant den Start " +
                        "noch f\u00fcr April, das Foto zeigt Mai, Grund: \"Feedback aus der Beta\".",
                ),
                "",
                t(
                    "Open question: should the report be updated before the board meeting?",
                    "Offene Frage: Soll der Bericht vor der Vorstandssitzung angepasst werden?",
                ),
            ),
            minutesAgo = 3,
        )
        val composer = ComposerUiState(
            webSearch = true,
            tools = listOf(ToolDto("calculator", t("Calculator", "Rechner")), ToolDto("weather", t("Weather", "Wetter"))),
            toolIds = listOf("calculator"),
        )
        shot {
            Box(Modifier.fillMaxSize()) {
                ChatContent(
                    state = chatState(title = t("Q3 report", "Q3-Bericht"), messages = listOf(question, answer)),
                    composer = composer,
                    branches = emptyMap(),
                    webSearchOffered = true,
                    actions = NoChatActions,
                    composerActions = NoComposerActions,
                    // Scrolled to the top (reverse layout: the oldest item), so the attachments of the
                    // question stay visible above the menu.
                    listState = rememberLazyListState(initialFirstVisibleItemIndex = 1),
                    onBack = {},
                    onRated = {},
                    onSources = { _, _ -> },
                    onInfo = {},
                )
                // The "+" menu as the app shows it in its bottom sheet (a sheet is a separate window,
                // which layoutlib does not draw, so it is drawn here in place).
                Box(Modifier.fillMaxSize().background(BottomSheetDefaults.ScrimColor))
                Surface(
                    shape = BrandShapes.square,
                    color = BottomSheetDefaults.ContainerColor,
                    tonalElevation = BottomSheetDefaults.Elevation,
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
                ) {
                    Column(Modifier.fillMaxWidth()) {
                        BottomSheetDefaults.DragHandle(Modifier.align(Alignment.CenterHorizontally))
                        ComposerMenu(
                            state = composer,
                            webSearchOffered = true,
                            onPhotos = {},
                            onCamera = {},
                            onFiles = {},
                            onRecordAudio = {},
                            onKnowledge = {},
                            onNotes = {},
                            onChats = {},
                            onWebPage = {},
                            onWebSearch = {},
                            onTools = {},
                        )
                    }
                }
            }
        }
    }

    @Test
    fun s4_voiceMode() {
        val heard = t(
            "What can I cook in 20 minutes with chickpeas?",
            "Was kann ich in 20 Minuten mit Kichererbsen kochen?",
        )
        val answer = t(
            "Try a quick chickpea curry: fry an onion with garlic and curry paste, add chickpeas, " +
                "chopped tomatoes and coconut milk, and let it simmer for 15 minutes. Serve it with rice or flatbread.",
            "Wie w\u00e4re ein schnelles Kichererbsen-Curry: Zwiebel mit Knoblauch und Currypaste anbraten, " +
                "Kichererbsen, gehackte Tomaten und Kokosmilch dazu und 15 Minuten k\u00f6cheln lassen. Dazu passen Reis oder Fladenbrot.",
        )
        val state = chatState(
            title = t("Voice chat", "Sprachchat"),
            messages = listOf(
                message("u1", null, "user", heard, minutesAgo = 0),
                message("a1", "u1", "assistant", answer, minutesAgo = 0),
            ),
        ).copy(call = CallState(phase = CallPhase.SPEAKING, heard = heard))
        shot {
            ChatContent(
                state = state,
                composer = ComposerUiState(),
                branches = emptyMap(),
                webSearchOffered = false,
                actions = NoChatActions,
                composerActions = NoComposerActions,
                listState = rememberLazyListState(),
                onBack = {},
                onRated = {},
                onSources = { _, _ -> },
                onInfo = {},
            )
        }
    }

    @Test
    fun s5_settings() {
        val state = SettingsState(
            userName = "Alex Example",
            userEmail = "alex@example.org",
            userRole = "user",
            authKind = AuthKind.SESSION,
            serverUrl = "https://chat.example.org",
            serverName = "Example Chat",
            serverVersion = "0.14.3",
            voiceAutoSend = true,
            readAloud = false,
            notifyReplies = true,
            ttsVoice = "studio-2",
            voices = listOf(VoiceDto("studio-1", t("Studio voice 1", "Studiostimme 1")), VoiceDto("studio-2", t("Studio voice 2", "Studiostimme 2"))),
        )
        shot {
            // Scrolled to the voice and notifications section (account and server are above it).
            val offset = with(LocalDensity.current) { SETTINGS_SCROLL.roundToPx() }
            SettingsContent(state = state, actions = NoSettingsActions, onBack = {}, scrollState = rememberScrollState(offset))
        }
    }

    @Test
    fun s6_login() {
        val state = LoginState(
            serverLabel = "https://chat.example.org",
            config = ServerConfig(
                name = "Example Chat",
                version = "0.14.3",
                oauth = OAuthConfig(providers = mapOf("oidc" to JsonPrimitive(t("Company SSO", "Firmen-SSO")))),
                features = ConfigFeatures(enableLoginForm = true),
            ),
            loadingConfig = false,
            login = "alex@example.org",
            password = "example-password",
        )
        shot {
            LoginContent(state = state, actions = NoLoginActions, onSso = { _, _ -> }, onChangeServer = {})
        }
    }

    // ------------------------------------------------------------------ helpers

    private fun shot(content: @Composable () -> Unit) {
        paparazzi.snapshot {
            // Inspection mode: no app container (avatars show initials), Markdown parsed at once.
            // Paparazzi itself provides the lifecycle and back dispatcher owners (call overlay).
            CompositionLocalProvider(LocalInspectionMode provides true) {
                OwuiTheme {
                    Box(Modifier.fillMaxSize()) { content() }
                }
            }
        }
    }

    private fun chatState(title: String, messages: List<ChatMessage>) = ChatUiState(
        chatId = "chat-1",
        title = title,
        messages = messages,
        models = listOf(MODEL),
        selectedModel = MODEL,
    )

    private fun message(
        id: String,
        parentId: String?,
        role: String,
        content: String,
        raw: JsonObject = JsonObject(emptyMap()),
        minutesAgo: Long,
    ) = ChatMessage(
        id = id,
        parentId = parentId,
        childrenIds = emptyList(),
        role = role,
        content = content,
        model = MODEL.id,
        modelName = if (role == "assistant") MODEL.displayName else null,
        timestamp = NOW - minutesAgo * 60,
        done = true,
        raw = raw,
    )

    private fun lines(vararg parts: String): String = parts.joinToString("\n")

    companion object {
        @JvmStatic
        @Parameterized.Parameters(name = "{0}{1}")
        fun parameters(): List<Array<Any>> =
            StoreDevice.entries.flatMap { device ->
                StoreLanguage.entries.map { language -> arrayOf<Any>(language, device) }
            }

        private val NOW: Long = System.currentTimeMillis() / 1000

        private val MODEL = ModelDto(id = "team-assistant", name = "Team Assistant")

        /** Distance from the top of the settings list to the voice section. */
        private val SETTINGS_SCROLL = 340.dp
    }
}

/** Store language: fastlane folder name, Android resource qualifier, JVM locale. */
enum class StoreLanguage(val tag: String, val qualifier: String, val locale: Locale) {
    EN_US("en-US", "en", Locale.US),
    DE_DE("de-DE", "de", Locale.GERMANY),
    ;

    override fun toString(): String = tag
}

/** Store device: file name suffix, render config, screens shot on it (null = all). */
enum class StoreDevice(val fileSuffix: String, val config: DeviceConfig, val screens: Set<String>?) {
    PHONE("", PHONE_CONFIG, null),
    SEVEN_INCH("-sevenInch", TABLET_7_CONFIG, TABLET_SCREENS),
    TEN_INCH("-tenInch", TABLET_10_CONFIG, TABLET_SCREENS),
    ;

    override fun toString(): String = fileSuffix
}

private val TABLET_SCREENS = setOf("s1_chat", "s2_chatList", "s4_voiceMode", "s5_settings")

/** 1080 x 1920 px phone at xxhdpi (360 x 640 dp), portrait, dark theme. */
private val PHONE_CONFIG = DeviceConfig(
    screenHeight = 1920,
    screenWidth = 1080,
    xdpi = 480,
    ydpi = 480,
    orientation = ScreenOrientation.PORTRAIT,
    nightMode = NightMode.NIGHT,
    density = Density.XXHIGH,
    ratio = ScreenRatio.LONG,
    size = ScreenSize.NORMAL,
    keyboard = Keyboard.NOKEY,
    touchScreen = TouchScreen.FINGER,
    keyboardState = KeyboardState.SOFT,
    softButtons = true,
    navigation = Navigation.NONAV,
    released = "Store screenshots",
)

/** 7" tablet: 1080 x 1920 px at hdpi (720 x 1280 dp, 315 dpi), portrait. */
private val TABLET_7_CONFIG = PHONE_CONFIG.copy(
    xdpi = 315,
    ydpi = 315,
    density = Density.HIGH,
    size = ScreenSize.LARGE,
)

/** 10" tablet: 1440 x 2560 px at hdpi (960 x 1707 dp, 290 dpi), portrait. */
private val TABLET_10_CONFIG = PHONE_CONFIG.copy(
    screenHeight = 2560,
    screenWidth = 1440,
    xdpi = 290,
    ydpi = 290,
    density = Density.HIGH,
    size = ScreenSize.XLARGE,
)

/**
 * A screenshot that cannot be rendered is reported as a skipped test (stack trace on stderr)
 * instead of a failure, so that a layoutlib problem never stops the APK and bundle build. In
 * verify runs (verifyPaparazziDebug) failures stay failures.
 */
private class SkipOnRenderFailure : TestRule {
    override fun apply(base: Statement, description: Description): Statement = object : Statement() {
        override fun evaluate() {
            try {
                base.evaluate()
            } catch (e: AssumptionViolatedException) {
                throw e
            } catch (e: Throwable) {
                if (isPaparazziVerifying()) throw e
                System.err.println("Store screenshot " + description.displayName + " was not rendered:")
                e.printStackTrace()
                Assume.assumeNoException("store screenshot not rendered", e)
            }
        }
    }
}

private object NoChatActions : ChatActions {
    override fun load() = Unit
    override fun onInput(text: String) = Unit
    override fun dismissError() = Unit
    override fun showModelPicker(show: Boolean) = Unit
    override fun startEdit(messageId: String) = Unit
    override fun cancelEdit() = Unit
    override fun stop() = Unit
    override fun send() = Unit
    override fun regenerate() = Unit
    override fun showSibling(messageId: String, step: Int) = Unit
    override fun continueResponse() = Unit
    override fun rate(messageId: String, rating: Int) = Unit
    override fun toggleReadAloud(messageId: String) = Unit
    override fun startDictation(hold: Boolean) = Unit
    override fun finishDictation(send: Boolean) = Unit
    override fun cancelDictation() = Unit
    override fun stopAudioRecording() = Unit
    override fun cancelAudioRecording() = Unit
    override fun startCall() = Unit
    override fun endCall() = Unit
    override fun callTap() = Unit
}

private object NoComposerActions : ComposerActions {
    override fun openMenu() = Unit
    override fun openTools() = Unit
    override fun toggleWebSearch() = Unit
    override fun toggleImageGeneration() = Unit
    override fun toggleCodeInterpreter() = Unit
    override fun remove(itemId: String) = Unit
    override fun openDetails(itemId: String) = Unit
}

private object NoChatListActions : ChatListActions {
    override fun refresh() = Unit
    override fun loadMore() = Unit
    override fun selectTab(tab: HistoryTab) = Unit
    override fun onQuery(q: String) = Unit
    override fun setTagFilter(tag: TagDto?) = Unit
    override fun dismissError() = Unit
    override fun toggleFolder(folder: FolderDto) = Unit
    override fun loadMoreFolderChats(folderId: String) = Unit
    override fun askNewFolder(parent: FolderDto?) = Unit
    override fun askRenameFolder(folder: FolderDto) = Unit
    override fun askMoveFolder(folder: FolderDto) = Unit
    override fun askDeleteFolder(folder: FolderDto) = Unit
    override fun askDelete(item: ChatListItem) = Unit
    override fun askRename(item: ChatListItem) = Unit
    override fun askMoveChat(item: ChatListItem) = Unit
    override fun togglePin(item: ChatListItem) = Unit
    override fun toggleArchive(item: ChatListItem) = Unit
    override fun openTags(item: ChatListItem) = Unit
    override fun openShare(item: ChatListItem) = Unit
    override fun markUnread(item: ChatListItem) = Unit
    override fun cloneChat(item: ChatListItem, title: String) = Unit
    override fun openExport(item: ChatListItem) = Unit
    override fun dropChat(item: ChatListItem, folderId: String?) = Unit
    override fun openFolderSettings(folder: FolderDto) = Unit
    override fun openFolderShare(folder: FolderDto) = Unit
}

private object NoSettingsActions : SettingsActions {
    override fun dismissError() = Unit
    override fun askLogout(show: Boolean) = Unit
    override fun changeServer() = Unit
    override fun setVoiceAutoSend(value: Boolean) = Unit
    override fun setReadAloud(value: Boolean) = Unit
    override fun setVoiceSearchCue(value: Boolean) = Unit
    override fun setHeadsetStart(value: Boolean) = Unit
    override fun setNotifyReplies(value: Boolean) = Unit
    override fun setServerManaged(value: Boolean) = Unit
    override fun showVoicePicker(show: Boolean) = Unit
    override fun setWakeWord(enabled: Boolean) = Unit
    override fun showWakeWordPicker(show: Boolean) = Unit
    override fun setWakeWordOpenFromBackground(enabled: Boolean) = Unit
    override fun showLockLevelPicker(show: Boolean) = Unit
    override fun showLockModelPicker(show: Boolean) = Unit
    override fun showLicenses(show: Boolean) = Unit
}

private object NoLoginActions : LoginActions {
    override fun loadConfig() = Unit
    override fun onApiKey(v: String) = Unit
    override fun onLogin(v: String) = Unit
    override fun onPassword(v: String) = Unit
    override fun onLdap(v: Boolean) = Unit
    override fun onCreateApiKey(v: Boolean) = Unit
    override fun dismissError() = Unit
    override fun loginWithApiKey() = Unit
    override fun loginWithPassword() = Unit
}
