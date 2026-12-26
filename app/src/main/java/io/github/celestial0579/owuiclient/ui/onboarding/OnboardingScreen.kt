// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.ui.common.appViewModel
import io.github.celestial0579.owuiclient.ui.components.ErrorBanner
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes

@Composable
fun OnboardingScreen(onContinue: () -> Unit) {
    val vm = appViewModel { OnboardingViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()
    val urlError = state.urlError

    Scaffold(topBar = { TopAppBar(title = { Text(stringResource(R.string.app_name)) }) }) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.onboarding_title), style = MaterialTheme.typography.headlineSmall)
            Text(stringResource(R.string.onboarding_intro), style = MaterialTheme.typography.bodyMedium)
            Text(
                stringResource(R.string.unofficial_notice),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = state.url,
                onValueChange = vm::onUrlChange,
                label = { Text(stringResource(R.string.onboarding_url_label)) },
                placeholder = { Text("https://openwebui.example") },
                singleLine = true,
                isError = state.urlError != null,
                supportingText = if (urlError != null) {
                    { Text(stringResource(urlError)) }
                } else {
                    null
                },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { vm.submit() }),
                modifier = Modifier.fillMaxWidth(),
                shape = BrandShapes.square,
            )
            Button(onClick = vm::submit, enabled = !state.checking, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                Text(stringResource(R.string.onboarding_check))
            }
            if (state.checking) CircularProgressIndicator()
            state.error?.let { ErrorBanner(it, onDismiss = vm::dismissError, onRetry = vm::submit) }
            state.config?.let { config ->
                Card(Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            state.serverLabel.ifBlank { stringResource(R.string.onboarding_server_found) },
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(stringResource(R.string.onboarding_login_modes), style = MaterialTheme.typography.labelLarge)
                        Text("- " + stringResource(R.string.login_mode_api_key))
                        if (config.passwordLoginEnabled) Text("- " + stringResource(R.string.login_mode_password))
                        if (config.ldapEnabled) Text("- " + stringResource(R.string.login_mode_ldap))
                        config.oauthProviders.forEach { (_, name) ->
                            Text("- " + stringResource(R.string.login_mode_sso, name))
                        }
                        Button(onClick = onContinue, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                            Text(stringResource(R.string.action_continue))
                        }
                    }
                }
            }
        }
    }

    state.confirmHttpFor?.let { url ->
        AlertDialog(
            onDismissRequest = vm::declineHttp,
            title = { Text(stringResource(R.string.http_warning_title)) },
            text = { Text(stringResource(R.string.http_warning_text, url)) },
            confirmButton = { TextButton(onClick = vm::acceptHttp, shape = BrandShapes.square) { Text(stringResource(R.string.http_warning_accept)) } },
            dismissButton = { TextButton(onClick = vm::declineHttp, shape = BrandShapes.square) { Text(stringResource(R.string.action_cancel)) } },
            shape = BrandShapes.square,
        )
    }
}
