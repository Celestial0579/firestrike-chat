// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui.chat

import io.github.celestial0579.owuiclient.data.dto.ModelDto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

// ---------------------------------------------------------------------- model default tools

/** Tools the model preselects (`info.meta.toolIds`, set in the server's model editor). */
fun modelToolIds(model: ModelDto?): List<String> =
    model?.info?.meta?.toolIds.orEmpty().filter { it.isNotBlank() }.distinct()

/** Feature switches the model preselects, known ones only ([FEATURE_IDS]). */
fun modelFeatureIds(model: ModelDto?): List<String> =
    model?.info?.meta?.defaultFeatureIds.orEmpty().filter { it in FEATURE_IDS }.distinct()

val FEATURE_IDS = listOf("web_search", "image_generation", "code_interpreter")

/**
 * Tool selection after the model changed from one with [oldDefaults] to one with [newDefaults],
 * as the web UI does it (Chat.svelte setDefaults, preserveSelections): tools the user added stay,
 * defaults the user removed stay removed, defaults of the old model that the new one does not
 * have go, and new defaults are added. The first model of a chat has empty [oldDefaults].
 */
fun mergeToolDefaults(current: List<String>, oldDefaults: List<String>, newDefaults: List<String>): List<String> {
    val userAdded = current.filter { it !in oldDefaults }
    val keptDefaults = current.filter { it in oldDefaults && it in newDefaults }
    val added = newDefaults.filter { it !in oldDefaults }
    return (userAdded + keptDefaults + added).distinct()
}

// ---------------------------------------------------------------------- server config

/**
 * Web search can be offered: the server's switch is on or unknown, and the model allows it.
 * Unknown (null) is what an API key sees: Open WebUI's `/api/config` lists its feature switches
 * only for a signed-in session, so the app offers the switch and the server decides.
 */
fun webSearchAvailable(serverWebSearch: Boolean?, modelAllows: Boolean): Boolean = serverWebSearch != false && modelAllows

/** The server's web search switch from its config: null when the config carries no switches (API key). */
fun serverWebSearchSwitch(featuresKnown: Boolean, enableWebSearch: Boolean?): Boolean? =
    if (!featuresKnown) null else enableWebSearch == true

/**
 * Loads the composer's server config (web search switch, ...) for the signed-in account: at the
 * start, again whenever the account changes (sign-out and sign-in, another account), and after
 * a failed read with growing pauses ([retryDelaysMs]) or at once via [retryNow]. [load] returns
 * null when the read failed (fresh = skip caches); [reset] drops cached answers of the previous
 * account. An answer that is not [complete] (no feature switches) is applied, and [retryNow]
 * (the "+" menu) reads again.
 */
class ComposerConfigLoader<T : Any>(
    private val scope: CoroutineScope,
    private val accounts: Flow<String?>,
    private val load: suspend (fresh: Boolean) -> T?,
    private val reset: () -> Unit,
    private val apply: (T) -> Unit,
    private val complete: (T) -> Boolean = { true },
    private val retryDelaysMs: List<Long> = listOf(5_000L, 30_000L, 120_000L),
) {
    @Volatile
    var loaded: Boolean = false
        private set

    private var job: Job? = null

    fun start() {
        scope.launch {
            var first = true
            accounts.distinctUntilChanged().collect { account ->
                if (!first) reset()
                first = false
                if (account != null) reload(fresh = false) else job?.cancel()
            }
        }
    }

    /** Reads again now when the last read failed (e.g. the user opens the "+" menu). */
    fun retryNow() {
        if (!loaded) reload(fresh = true)
    }

    private fun reload(fresh: Boolean) {
        job?.cancel()
        loaded = false
        job = scope.launch {
            var attempt = 0
            while (true) {
                val result = try {
                    load(fresh || attempt > 0)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    null
                }
                if (result != null) {
                    loaded = complete(result)
                    apply(result)
                    return@launch
                }
                val pause = retryDelaysMs.getOrNull(attempt) ?: return@launch
                attempt++
                delay(pause)
            }
        }
    }
}
