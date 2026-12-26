// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.RadioButton
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.material3.Switch
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.celestial0579.owuiclient.BuildConfig
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.data.auth.AuthKind
import io.github.celestial0579.owuiclient.system.SigningCertificate
import io.github.celestial0579.owuiclient.ui.common.appViewModel
import io.github.celestial0579.owuiclient.ui.components.ErrorBanner
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import io.github.celestial0579.owuiclient.system.LockLevel
import io.github.celestial0579.owuiclient.system.LockedModel

/** Third-party components and their licenses (see README.md and NOTICE). */
private val LICENSES = listOf(
    "AndroidX (Core, Activity, Lifecycle, Navigation, DataStore, Compose, Material 3)" to "Apache-2.0",
    "Kotlin standard library, kotlinx.coroutines, kotlinx.serialization" to "Apache-2.0",
    "OkHttp, Okio (Square)" to "Apache-2.0",
    "multiplatform-markdown-renderer (Mike Penz)" to "Apache-2.0",
    "JetBrains Markdown" to "Apache-2.0",
    "LiteRT (Google)" to "Apache-2.0",
    "TensorFlow Lite microfrontend (The TensorFlow Authors)" to "Apache-2.0",
    "KISS FFT (Mark Borgerding)" to "BSD-3-Clause",
    "micro_wake_word models (Open Home Foundation)" to "Apache-2.0",
    "Ava (brownard), adapted wake word code" to "Apache-2.0",
)

@Composable
fun SettingsScreen(onBack: () -> Unit, onChangeServer: () -> Unit, onWakeWordTest: () -> Unit) {
    val vm = appViewModel { SettingsViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    // "Display over other apps" can be taken back in Android's settings at any time.
    LifecycleResumeEffect(Unit) {
        vm.refreshOverlay()
        onPauseOrDispose { }
    }
    val overlaySettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        vm.onOverlaySettingsClosed()
    }

    LaunchedEffect(state.changedServer) { if (state.changedServer) onChangeServer() }

    // Wake word: microphone (required) and, on Android 13+, notifications (listening notice with "Stop").
    val wakeWordPermissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        vm.onWakeWordPermission(result[Manifest.permission.RECORD_AUDIO] == true)
    }
    LaunchedEffect(state.wakeWordPermissionNeeded) {
        if (state.wakeWordPermissionNeeded) {
            val wanted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.POST_NOTIFICATIONS)
            } else {
                arrayOf(Manifest.permission.RECORD_AUDIO)
            }
            wakeWordPermissions.launch(wanted)
        }
    }

    val signingCertificate = remember(context) { SigningCertificate.sha256(context) }

    SettingsContent(
        state = state,
        actions = vm,
        onBack = onBack,
        onWakeWordTest = onWakeWordTest,
        signingCertificate = signingCertificate,
    )

    if (state.showOverlayExplain) {
        AlertDialog(
            onDismissRequest = { vm.showOverlayExplain(false) },
            title = { Text(stringResource(R.string.settings_wakeword_overlay_title)) },
            text = { Text(stringResource(R.string.settings_wakeword_overlay_explain)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        val intent = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, ("package:" + context.packageName).toUri())
                        try {
                            overlaySettings.launch(intent)
                        } catch (e: ActivityNotFoundException) {
                            // Some devices have no such screen: the switch stays off.
                            vm.onOverlaySettingsClosed()
                        }
                    },
                    shape = BrandShapes.square,
                ) { Text(stringResource(R.string.settings_wakeword_overlay_open)) }
            },
            dismissButton = {
                TextButton(onClick = { vm.showOverlayExplain(false) }, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) }
            },
            shape = BrandShapes.square,
        )
    }

    if (state.confirmLogout) {
        AlertDialog(
            onDismissRequest = { vm.askLogout(false) },
            title = { Text(stringResource(R.string.settings_logout)) },
            text = { Text(stringResource(R.string.settings_logout_confirm)) },
            confirmButton = { TextButton(onClick = vm::logout, shape = BrandShapes.square) { Text(stringResource(R.string.settings_logout)) } },
            dismissButton = { TextButton(onClick = { vm.askLogout(false) }, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
    }

    // Raising what voice mode may do on the locked phone, or changing its model, needs the
    // device check first.
    var afterCheck by remember { mutableStateOf<(() -> Unit)?>(null) }
    val deviceCheck = rememberDeviceCheck(stringResource(R.string.settings_lock_level_check)) { passed ->
        val action = afterCheck
        afterCheck = null
        if (passed && action != null) {
            action()
        } else {
            vm.showLockLevelPicker(false)
            vm.showLockModelPicker(false)
        }
    }
    if (state.showLockModelPicker) {
        AlertDialog(
            onDismissRequest = { vm.showLockModelPicker(false) },
            title = { Text(stringResource(R.string.settings_lock_model)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    val choose = { id: String? ->
                        if (LockedModel.needsCheck(state.lockScreenModelId, id)) {
                            afterCheck = { vm.setLockScreenModel(id) }
                            deviceCheck()
                        } else {
                            vm.showLockModelPicker(false)
                        }
                    }
                    VoiceOption(stringResource(R.string.settings_lock_model_last), state.lockScreenModelId == null) { choose(null) }
                    state.lockModels.forEach { m -> VoiceOption(m.displayName, state.lockScreenModelId == m.id) { choose(m.id) } }
                }
            },
            confirmButton = { TextButton(onClick = { vm.showLockModelPicker(false) }, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
    }
    if (state.showLockLevelPicker) {
        AlertDialog(
            onDismissRequest = { vm.showLockLevelPicker(false) },
            title = { Text(stringResource(R.string.settings_lock_level)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    LockLevel.entries.forEach { level ->
                        LockLevelOption(level, selected = state.lockScreenLevel == level) {
                            if (LockLevel.needsCheck(state.lockScreenLevel, level)) {
                                afterCheck = { vm.setLockScreenLevel(level) }
                                deviceCheck()
                            } else {
                                vm.setLockScreenLevel(level)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.showLockLevelPicker(false) }, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
    }

    if (state.showVoicePicker) {
        AlertDialog(
            onDismissRequest = { vm.showVoicePicker(false) },
            title = { Text(stringResource(R.string.settings_tts_voice)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    VoiceOption(stringResource(R.string.settings_tts_voice_default), state.ttsVoice == null) { vm.selectVoice(null) }
                    state.voices.forEach { v -> VoiceOption(v.displayName, state.ttsVoice == v.id) { vm.selectVoice(v.id) } }
                    if (state.voices.isEmpty()) {
                        Text(stringResource(R.string.settings_tts_no_voices), style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.showVoicePicker(false) }, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
    }

    if (state.showWakeWordPicker) {
        AlertDialog(
            onDismissRequest = { vm.showWakeWordPicker(false) },
            title = { Text(stringResource(R.string.settings_wakeword_phrase)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    state.wakeWords.forEach { w -> VoiceOption(w.phrase, state.wakeWordId == w.id) { vm.selectWakeWord(w.id) } }
                }
            },
            confirmButton = { TextButton(onClick = { vm.showWakeWordPicker(false) }, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
    }

    if (state.showLicenses) {
        AlertDialog(
            onDismissRequest = { vm.showLicenses(false) },
            title = { Text(stringResource(R.string.settings_licenses)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LICENSES.forEach { (name, license) ->
                        Text(name, style = MaterialTheme.typography.bodyMedium)
                        Text(license, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { vm.showLicenses(false) }, shape = BrandShapes.square) { Text(stringResource(R.string.action_ok)) } },
            shape = BrandShapes.square,
        )
    }
}

/**
 * What the settings screen asks of its ViewModel. Implemented by [SettingsViewModel]; the
 * screenshot tests pass a fake, because [SettingsContent] must render without the app container.
 */
interface SettingsActions {
    fun dismissError()
    fun askLogout(show: Boolean)
    fun changeServer()
    fun setVoiceAutoSend(value: Boolean)
    fun setReadAloud(value: Boolean)
    fun setVoiceSearchCue(value: Boolean)
    fun setHeadsetStart(value: Boolean)
    fun setNotifyReplies(value: Boolean)
    fun setServerManaged(value: Boolean)
    fun showVoicePicker(show: Boolean)
    fun setWakeWord(enabled: Boolean)
    fun showWakeWordPicker(show: Boolean)
    fun setWakeWordOpenFromBackground(enabled: Boolean)
    fun showLockLevelPicker(show: Boolean)
    fun showLockModelPicker(show: Boolean)
    fun showLicenses(show: Boolean)
}

/** The settings screen without its ViewModel. Dialogs stay in [SettingsScreen]. */
@Composable
internal fun SettingsContent(
    state: SettingsState,
    actions: SettingsActions,
    onBack: () -> Unit,
    scrollState: ScrollState = rememberScrollState(),
    onWakeWordTest: () -> Unit = {},
    signingCertificate: String? = null,
) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = stringResource(R.string.action_back))
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorBanner(it, onDismiss = actions::dismissError) }

            Header(stringResource(R.string.settings_account))
            ListItem(
                headlineContent = { Text(state.userName ?: stringResource(R.string.settings_unknown_user)) },
                supportingContent = {
                    val kind = when (state.authKind) {
                        AuthKind.API_KEY -> stringResource(R.string.login_mode_api_key)
                        AuthKind.SESSION -> stringResource(R.string.settings_auth_session)
                        AuthKind.JWT -> stringResource(R.string.settings_auth_jwt)
                        null -> ""
                    }
                    Text(listOfNotNull(state.userEmail, state.userRole, kind.ifBlank { null }).joinToString(" | "))
                },
            )

            Header(stringResource(R.string.settings_server))
            ListItem(
                headlineContent = { Text(state.serverUrl) },
                supportingContent = {
                    Text(
                        listOfNotNull(state.serverName, state.serverVersion?.let { "v$it" }).joinToString(" ") +
                            if (state.insecureHttp) "\n" + stringResource(R.string.settings_insecure_http) else "",
                    )
                },
            )
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { actions.askLogout(true) }, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                    Text(stringResource(R.string.settings_logout))
                }
                OutlinedButton(onClick = actions::changeServer, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                    Text(stringResource(R.string.action_change_server))
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header(stringResource(R.string.settings_chats))
            SwitchItem(
                title = stringResource(R.string.settings_server_managed),
                summary = stringResource(
                    if (state.serverManagedSupported == false) R.string.settings_server_managed_unsupported else R.string.settings_server_managed_hint,
                ),
                checked = state.serverManaged,
                onChange = actions::setServerManaged,
            )

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header(stringResource(R.string.settings_voice))
            SwitchItem(
                title = stringResource(R.string.settings_voice_auto_send),
                summary = stringResource(R.string.settings_voice_auto_send_hint),
                checked = state.voiceAutoSend,
                onChange = actions::setVoiceAutoSend,
            )
            SwitchItem(
                title = stringResource(R.string.settings_read_aloud),
                summary = stringResource(R.string.settings_read_aloud_hint),
                checked = state.readAloud,
                onChange = actions::setReadAloud,
            )
            SwitchItem(
                title = stringResource(R.string.settings_voice_search_cue),
                summary = stringResource(R.string.settings_voice_search_cue_hint),
                checked = state.voiceSearchCue,
                onChange = actions::setVoiceSearchCue,
            )
            ListItem(
                modifier = Modifier.clickable { actions.showVoicePicker(true) },
                headlineContent = { Text(stringResource(R.string.settings_tts_voice)) },
                supportingContent = {
                    val id = state.ttsVoice
                    Text(
                        if (id == null) {
                            stringResource(R.string.settings_tts_voice_default)
                        } else {
                            state.voices.find { it.id == id }?.displayName ?: id
                        },
                    )
                },
            )
            SwitchItem(
                title = stringResource(R.string.settings_notify_replies),
                summary = stringResource(R.string.settings_notify_replies_hint),
                checked = state.notifyReplies,
                onChange = actions::setNotifyReplies,
            )
            ListItem(
                modifier = Modifier.clickable { openAssistantSettings(context) },
                headlineContent = { Text(stringResource(R.string.settings_assistant)) },
                supportingContent = { Text(stringResource(R.string.settings_assistant_hint)) },
            )
            Text(
                stringResource(R.string.settings_voice_entry_points),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )

            if (state.wakeWords.isNotEmpty()) {
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Header(stringResource(R.string.settings_wakeword))
                SwitchItem(
                    title = stringResource(R.string.settings_wakeword_switch),
                    summary = stringResource(
                        if (state.wakeWordAvailable) R.string.settings_wakeword_hint else R.string.settings_wakeword_unavailable,
                    ),
                    checked = state.wakeWordEnabled && state.wakeWordAvailable,
                    onChange = actions::setWakeWord,
                    enabled = state.wakeWordAvailable,
                )
                ListItem(
                    modifier = Modifier.clickable(enabled = state.wakeWords.size > 1) { actions.showWakeWordPicker(true) },
                    headlineContent = { Text(stringResource(R.string.settings_wakeword_phrase)) },
                    supportingContent = {
                        Text(state.wakeWords.find { it.id == state.wakeWordId }?.phrase ?: state.wakeWords.first().phrase)
                    },
                )
                SwitchItem(
                    title = stringResource(R.string.settings_wakeword_overlay),
                    summary = stringResource(R.string.settings_wakeword_overlay_hint),
                    checked = state.wakeWordOpenFromBackground && state.wakeWordAvailable,
                    onChange = actions::setWakeWordOpenFromBackground,
                    enabled = state.wakeWordAvailable,
                )
                SwitchItem(
                    title = stringResource(R.string.settings_headset_start),
                    summary = stringResource(R.string.settings_headset_start_hint),
                    checked = state.headsetStart && state.wakeWordAvailable,
                    onChange = actions::setHeadsetStart,
                    enabled = state.wakeWordAvailable,
                )
                ListItem(
                    modifier = Modifier.clickable(enabled = state.wakeWordAvailable) { actions.showLockLevelPicker(true) },
                    headlineContent = { Text(stringResource(R.string.settings_lock_level)) },
                    supportingContent = { Text(stringResource(lockLevelName(state.lockScreenLevel))) },
                )
                ListItem(
                    modifier = Modifier.clickable(enabled = state.wakeWordAvailable) { actions.showLockModelPicker(true) },
                    headlineContent = { Text(stringResource(R.string.settings_lock_model)) },
                    supportingContent = {
                        val id = state.lockScreenModelId
                        val name = if (id == null) stringResource(R.string.settings_lock_model_last) else state.lockModels.find { it.id == id }?.displayName ?: id
                        Text(name + "\n" + stringResource(R.string.settings_lock_model_hint))
                    },
                )
                ListItem(
                    modifier = Modifier.clickable(enabled = state.wakeWordAvailable, onClick = onWakeWordTest),
                    headlineContent = { Text(stringResource(R.string.settings_wakeword_test)) },
                    supportingContent = { Text(stringResource(R.string.settings_wakeword_test_hint)) },
                )
                Text(
                    stringResource(R.string.settings_wakeword_privacy),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Header(stringResource(R.string.settings_about))
            ListItem(
                headlineContent = { Text(stringResource(R.string.app_name)) },
                supportingContent = { Text(stringResource(R.string.settings_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)) },
            )
            Text(
                stringResource(R.string.unofficial_notice),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(horizontal = 16.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_license)) },
                supportingContent = { Text("Apache License 2.0") },
            )
            // SOURCE_URL in gradle.properties; an empty value hides the entry.
            if (BuildConfig.SOURCE_URL.isNotBlank()) {
                ListItem(
                    modifier = Modifier.clickable { uriHandler.openUri(BuildConfig.SOURCE_URL) },
                    headlineContent = { Text(stringResource(R.string.settings_source)) },
                    supportingContent = { Text(BuildConfig.SOURCE_URL) },
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_genuine_title)) },
                supportingContent = { Text(stringResource(R.string.settings_genuine_text)) },
            )
            // Null before Android 9: the fingerprint is then only shown by apksigner.
            if (signingCertificate != null) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_signature)) },
                    supportingContent = {
                        SelectionContainer {
                            Text(signingCertificate, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace)
                        }
                    },
                )
            }
            ListItem(
                modifier = Modifier.clickable { actions.showLicenses(true) },
                headlineContent = { Text(stringResource(R.string.settings_licenses)) },
            )
            ListItem(
                modifier = Modifier.clickable { uriHandler.openUri(BuildConfig.PRIVACY_URL) },
                headlineContent = { Text(stringResource(R.string.settings_privacy_policy)) },
                supportingContent = { Text(BuildConfig.PRIVACY_URL) },
            )
            Text(
                stringResource(R.string.settings_privacy),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun SwitchItem(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit, enabled: Boolean = true) {
    ListItem(
        modifier = Modifier.toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        headlineContent = { Text(title) },
        supportingContent = { Text(summary) },
        trailingContent = { Switch(checked = checked, onCheckedChange = null, enabled = enabled) },
    )
}

private fun lockLevelName(level: LockLevel): Int = when (level) {
    LockLevel.OFF -> R.string.settings_lock_level_0
    LockLevel.ANSWERS -> R.string.settings_lock_level_1
    LockLevel.TOOLS -> R.string.settings_lock_level_2
}

private fun lockLevelRisk(level: LockLevel): Int = when (level) {
    LockLevel.OFF -> R.string.settings_lock_level_0_hint
    LockLevel.ANSWERS -> R.string.settings_lock_level_1_hint
    LockLevel.TOOLS -> R.string.settings_lock_level_2_hint
}

@Composable
private fun LockLevelOption(level: LockLevel, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 12.dp)) {
            Text(stringResource(lockLevelName(level)))
            Text(stringResource(lockLevelRisk(level)), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun VoiceOption(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Text(label, modifier = Modifier.padding(start = 12.dp))
    }
}

/** Android's "default digital assistant" screen, where the app can be chosen. */
private fun openAssistantSettings(context: Context) {
    val intents = listOf(
        Intent(Settings.ACTION_VOICE_INPUT_SETTINGS),
        Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS),
        Intent(Settings.ACTION_SETTINGS),
    )
    for (intent in intents) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return
        } catch (e: ActivityNotFoundException) {
            // try the next one
        }
    }
}

@Composable
private fun Header(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
    )
}
