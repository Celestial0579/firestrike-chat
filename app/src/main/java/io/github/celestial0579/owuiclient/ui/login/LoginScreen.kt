// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.login

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.ui.common.appViewModel
import io.github.celestial0579.owuiclient.ui.components.ErrorBanner
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes

@Composable
fun LoginScreen(
    onLoggedIn: () -> Unit,
    onSso: (provider: String, createApiKey: Boolean) -> Unit,
    onChangeServer: () -> Unit,
) {
    val vm = appViewModel { LoginViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.loggedIn) { if (state.loggedIn) onLoggedIn() }

    LoginContent(state = state, actions = vm, onSso = onSso, onChangeServer = onChangeServer)

    if (state.askCreateApiKey) {
        AlertDialog(
            onDismissRequest = vm::cancelCreateApiKey,
            title = { Text(stringResource(R.string.login_sso_create_key_confirm_title)) },
            text = { Text(stringResource(R.string.login_sso_create_key_confirm_text)) },
            confirmButton = {
                TextButton(onClick = vm::confirmCreateApiKey, shape = BrandShapes.square) {
                    Text(stringResource(R.string.login_sso_create_key_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = vm::cancelCreateApiKey, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) }
            },
        )
    }

    state.mfaChallenge?.let {
        AlertDialog(
            onDismissRequest = vm::cancelMfa,
            title = { Text(stringResource(R.string.mfa_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = state.mfaCode,
                        onValueChange = vm::onMfaCode,
                        label = { Text(stringResource(if (state.mfaRecovery) R.string.mfa_recovery_code else R.string.mfa_code)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = if (state.mfaRecovery) KeyboardType.Text else KeyboardType.NumberPassword,
                        ),
                        shape = BrandShapes.square,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = state.mfaRecovery, onCheckedChange = vm::onMfaRecovery)
                        Text(stringResource(R.string.mfa_use_recovery))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = vm::verifyMfa, enabled = !state.busy, shape = BrandShapes.square) { Text(stringResource(R.string.mfa_verify)) }
            },
            dismissButton = { TextButton(onClick = vm::cancelMfa, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
    }

    if (state.pendingApproval) {
        AlertDialog(
            onDismissRequest = vm::dismissPending,
            title = { Text(stringResource(R.string.pending_title)) },
            text = { Text(stringResource(R.string.pending_text)) },
            confirmButton = { TextButton(onClick = vm::dismissPending, shape = BrandShapes.square) { Text(stringResource(R.string.action_ok)) } },
            shape = BrandShapes.square,
        )
    }
}

/**
 * What the login screen asks of its ViewModel. Implemented by [LoginViewModel]; the screenshot
 * tests pass a fake, because [LoginContent] must render without the app container.
 */
interface LoginActions {
    fun loadConfig()
    fun onApiKey(v: String)
    fun onLogin(v: String)
    fun onPassword(v: String)
    fun onLdap(v: Boolean)
    fun onCreateApiKey(v: Boolean)
    fun dismissError()
    fun loginWithApiKey()
    fun loginWithPassword()
}

/** The login screen without its ViewModel. The MFA and approval dialogs stay in [LoginScreen]. */
@Composable
internal fun LoginContent(
    state: LoginState,
    actions: LoginActions,
    onSso: (provider: String, createApiKey: Boolean) -> Unit,
    onChangeServer: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.login_title)) })
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            val config = state.config
            Text(
                listOfNotNull(config?.name, config?.version?.let { "v$it" }).joinToString(" ").ifBlank { state.serverLabel },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(state.serverLabel, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (state.loadingConfig || state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { ErrorBanner(it, onDismiss = actions::dismissError, onRetry = if (config == null) actions::loadConfig else null) }

            // --- Username / password (or LDAP) --------------------------------------------
            if (config == null || config.passwordLoginEnabled || config.ldapEnabled) {
                Text(stringResource(R.string.login_mode_password), style = MaterialTheme.typography.titleSmall)
                OutlinedTextField(
                    value = state.login,
                    onValueChange = actions::onLogin,
                    label = {
                        Text(stringResource(if (state.useLdap) R.string.login_username else R.string.login_email))
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = if (state.useLdap) KeyboardType.Text else KeyboardType.Email),
                    modifier = Modifier.fillMaxWidth(),
                    shape = BrandShapes.square,
                )
                OutlinedTextField(
                    value = state.password,
                    onValueChange = actions::onPassword,
                    label = { Text(stringResource(R.string.login_password)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                    shape = BrandShapes.square,
                )
                if (config?.ldapEnabled == true) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Switch(checked = state.useLdap, onCheckedChange = actions::onLdap)
                        Text(stringResource(R.string.login_mode_ldap), modifier = Modifier.padding(start = 8.dp))
                    }
                }
                Button(onClick = actions::loginWithPassword, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                    Text(stringResource(R.string.login_sign_in))
                }
                HorizontalDivider()
            }

            // --- SSO ------------------------------------------------------------------------
            val providers = config?.oauthProviders.orEmpty()
            if (providers.isNotEmpty()) {
                Text(stringResource(R.string.login_sso_title), style = MaterialTheme.typography.titleSmall)
                providers.forEach { (key, name) ->
                    OutlinedButton(
                        onClick = { onSso(key, state.createApiKeyAfterSso) },
                        enabled = !state.busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = BrandShapes.square,
                    ) {
                        Text(stringResource(R.string.login_mode_sso, name))
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = state.createApiKeyAfterSso, onCheckedChange = actions::onCreateApiKey)
                    Text(stringResource(R.string.login_sso_create_key), style = MaterialTheme.typography.bodySmall)
                }
                Text(stringResource(R.string.login_sso_create_key_hint), style = MaterialTheme.typography.bodySmall)
                HorizontalDivider()
            }

            // --- API key --------------------------------------------------------------------
            Text(stringResource(R.string.login_mode_api_key), style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
                value = state.apiKey,
                onValueChange = actions::onApiKey,
                label = { Text(stringResource(R.string.login_api_key)) },
                placeholder = { Text("sk-...") },
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                modifier = Modifier.fillMaxWidth(),
                shape = BrandShapes.square,
            )
            Text(stringResource(R.string.login_api_key_hint), style = MaterialTheme.typography.bodySmall)
            Button(onClick = actions::loginWithApiKey, enabled = !state.busy, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                Text(stringResource(R.string.login_use_api_key))
            }
            HorizontalDivider()
            Text(stringResource(R.string.login_proxy_note), style = MaterialTheme.typography.bodySmall)
            TextButton(onClick = onChangeServer, shape = BrandShapes.square) { Text(stringResource(R.string.action_change_server)) }
        }
    }
}
