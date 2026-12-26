// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.weblogin

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.ui.common.appViewModel
import io.github.celestial0579.owuiclient.ui.components.ErrorBanner
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes

@Composable
fun WebLoginScreen(mode: WebLoginMode, onFinished: (Boolean) -> Unit) {
    val key = when (mode) {
        is WebLoginMode.Proxy -> "weblogin-proxy-" + mode.requestId
        is WebLoginMode.Sso -> "weblogin-sso-" + mode.provider
    }
    val vm = appViewModel(key = key) { WebLoginViewModel(it, mode) }
    val state by vm.state.collectAsStateWithLifecycle()

    LaunchedEffect(state.finished) { state.finished?.let(onFinished) }
    BackHandler { if (state.popupHost != null) vm.closePopup() else vm.cancel() }

    val callbacks = remember(vm) {
        object : LoginWebCallbacks {
            override fun shouldOverride(url: String): Boolean = vm.shouldOverride(url)
            override fun onPageStarted(url: String) = vm.onPageStarted(url)
            override fun onPageFinished(url: String) = vm.onPageFinished(url)
            override fun onMainFrameError(url: String) = vm.onMainFrameError(url)
            override fun onSslError() = vm.onSslError()
            override fun onProgress(progress: Int) = vm.onProgress(progress)
            override fun allowPopup(url: String): Boolean = vm.allowPopup(url)
            override fun isServerOrigin(url: String): Boolean = vm.isServerOrigin(url)
            override fun onPopupHost(host: String?) = vm.onPopupHost(host)
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(onClick = vm::cancel) {
                        Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.action_cancel))
                    }
                },
                title = {
                    Column {
                        Text(
                            stringResource(
                                if (mode is WebLoginMode.Proxy) R.string.weblogin_title_proxy else R.string.weblogin_title_sso,
                            ),
                            style = MaterialTheme.typography.titleMedium,
                        )
                        // The current host is always visible so the user knows where credentials go.
                        Text(
                            state.popupHost ?: state.host,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                },
                actions = {
                    Icon(
                        Icons.Filled.Lock,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 12.dp),
                    )
                },
            )
        },
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (state.busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
            } else if (state.progress in 1..99) {
                LinearProgressIndicator(progress = { state.progress / 100f }, modifier = Modifier.fillMaxWidth())
            }
            if (mode is WebLoginMode.Proxy) {
                Text(
                    stringResource(R.string.weblogin_proxy_hint),
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            state.error?.let { ErrorBanner(it, onDismiss = vm::dismissError) }
            LoginWebView(
                loadUrl = state.loadUrl,
                loadSeq = state.loadSeq,
                closePopupSeq = state.closePopupSeq,
                callbacks = callbacks,
                modifier = Modifier.weight(1f).fillMaxWidth(),
            )
        }
    }

    if (state.apiKeyNotCreated) {
        AlertDialog(
            onDismissRequest = vm::acknowledgeApiKeyNotCreated,
            title = { Text(stringResource(R.string.apikey_not_created_title)) },
            text = { Text(stringResource(R.string.apikey_not_created_text)) },
            confirmButton = {
                TextButton(onClick = vm::acknowledgeApiKeyNotCreated, shape = BrandShapes.square) { Text(stringResource(R.string.action_ok)) }
            },
            shape = BrandShapes.square,
        )
    }
}
