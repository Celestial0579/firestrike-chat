// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.settings

import android.Manifest
import android.text.format.DateUtils
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.celestial0579.owuiclient.R
import io.github.celestial0579.owuiclient.system.WakeWordTestStats
import io.github.celestial0579.owuiclient.ui.common.appViewModel
import io.github.celestial0579.owuiclient.ui.components.ErrorBanner
import io.github.celestial0579.owuiclient.ui.theme.BrandShapes
import java.util.Locale

/** On-device wake word test: detections, false accepts and battery use per hour. */
@Composable
fun WakeWordTestScreen(onBack: () -> Unit) {
    val vm = appViewModel { WakeWordTestViewModel(it) }
    val state by vm.state.collectAsStateWithLifecycle()

    val micPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.onMicPermission(it) }
    LaunchedEffect(state.micPermissionNeeded) {
        if (state.micPermissionNeeded) micPermission.launch(Manifest.permission.RECORD_AUDIO)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.wakeword_test_title)) },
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
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            state.error?.let { ErrorBanner(it, onDismiss = vm::dismissError) }
            Text(
                if (state.phrase == null) {
                    stringResource(R.string.wakeword_test_intro_plain)
                } else {
                    stringResource(R.string.wakeword_test_intro, state.phrase.orEmpty())
                },
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            if (!state.available) {
                Text(
                    stringResource(R.string.settings_wakeword_unavailable),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state.running) {
                    Button(onClick = vm::said, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                        Text(stringResource(R.string.wakeword_test_said))
                    }
                    OutlinedButton(onClick = vm::stop, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                        Text(stringResource(R.string.wakeword_test_stop))
                    }
                } else {
                    Button(onClick = vm::start, enabled = state.available, modifier = Modifier.fillMaxWidth(), shape = BrandShapes.square) {
                        Text(stringResource(R.string.wakeword_test_start))
                    }
                }
            }
            state.snapshot?.let { Results(it) }
            Text(
                stringResource(R.string.wakeword_test_privacy),
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(16.dp),
            )
        }
    }
}

@Composable
private fun Results(s: WakeWordTestStats.Snapshot) {
    val notYet = stringResource(R.string.wakeword_test_not_yet)
    ResultRow(stringResource(R.string.wakeword_test_elapsed), DateUtils.formatElapsedTime(s.elapsedMs / 1_000))
    ResultRow(stringResource(R.string.wakeword_test_detections), s.detections.toString())
    ResultRow(
        stringResource(R.string.wakeword_test_hits),
        stringResource(R.string.wakeword_test_hits_value, s.hits, s.attempts) +
            if (s.waiting) " " + stringResource(R.string.wakeword_test_waiting) else "",
    )
    ResultRow(stringResource(R.string.wakeword_test_misses), s.misses.toString())
    ResultRow(stringResource(R.string.wakeword_test_false), s.falseAccepts.toString())
    ResultRow(stringResource(R.string.wakeword_test_false_rate), s.falseAcceptsPerHour?.let(::oneDecimal) ?: notYet)
    ResultRow(
        stringResource(R.string.wakeword_test_battery),
        when {
            s.charging -> stringResource(R.string.wakeword_test_battery_charging)
            s.batteryPerHour != null -> stringResource(R.string.wakeword_test_battery_value, oneDecimal(s.batteryPerHour))
            else -> notYet
        },
    )
}

@Composable
private fun ResultRow(label: String, value: String) {
    ListItem(
        headlineContent = { Text(label) },
        trailingContent = { Text(value, style = MaterialTheme.typography.bodyLarge) },
    )
}

private fun oneDecimal(value: Double): String = String.format(Locale.getDefault(), "%.1f", value)
