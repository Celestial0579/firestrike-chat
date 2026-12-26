// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.system

import android.app.Activity
import android.app.Application
import android.os.Bundle
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Is the app visible, and are answers still being written? Used to decide whether a finished
 * answer gets a notification and whether the process needs a short foreground service.
 */
class AppState : Application.ActivityLifecycleCallbacks {
    private var started = 0
    private val replies = AtomicInteger(0)
    private val _activeReplies = MutableStateFlow(0)

    /** Number of answers currently being generated. */
    val activeReplies: StateFlow<Int> = _activeReplies.asStateFlow()

    /** Called when an activity pauses while answers are still running. */
    var onPausedWhileBusy: (() -> Unit)? = null

    val isForeground: Boolean get() = started > 0

    fun replyStarted() {
        _activeReplies.value = replies.incrementAndGet()
    }

    fun replyFinished() {
        _activeReplies.value = replies.updateAndGet { if (it > 0) it - 1 else 0 }
    }

    override fun onActivityStarted(activity: Activity) {
        started++
    }

    override fun onActivityStopped(activity: Activity) {
        if (started > 0) started--
    }

    override fun onActivityPaused(activity: Activity) {
        if (replies.get() > 0) onPausedWhileBusy?.invoke()
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit

    override fun onActivityResumed(activity: Activity) = Unit

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

    override fun onActivityDestroyed(activity: Activity) = Unit
}
