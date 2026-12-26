// SPDX-License-Identifier: Apache-2.0
package io.github.celestial0579.owuiclient.ui

import android.net.Uri
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import io.github.celestial0579.owuiclient.system.LaunchRequest
import io.github.celestial0579.owuiclient.ui.chat.ChatScreen
import io.github.celestial0579.owuiclient.ui.chats.ChatListScreen
import io.github.celestial0579.owuiclient.ui.common.LocalAppContainer
import io.github.celestial0579.owuiclient.ui.login.LoginScreen
import io.github.celestial0579.owuiclient.ui.onboarding.OnboardingScreen
import io.github.celestial0579.owuiclient.ui.settings.SettingsScreen
import io.github.celestial0579.owuiclient.ui.settings.WakeWordTestScreen
import io.github.celestial0579.owuiclient.ui.weblogin.WebLoginMode
import io.github.celestial0579.owuiclient.ui.weblogin.WebLoginScreen

object Routes {
    const val ONBOARDING = "onboarding"
    const val LOGIN = "login"
    const val SSO = "sso/{provider}?apiKey={apiKey}"
    const val CHATS = "chats"
    const val CHAT = "chat?id={id}&call={call}&folder={folder}"
    const val SETTINGS = "settings"
    const val WAKE_WORD_TEST = "settings/wakeword-test"

    val AUTHENTICATED = setOf(CHATS, CHAT, SETTINGS, WAKE_WORD_TEST)

    fun sso(provider: String, createApiKey: Boolean) = "sso/" + Uri.encode(provider) + "?apiKey=" + createApiKey
    /** [folderId]: a new chat that starts inside this folder. */
    fun chat(id: String?, call: Boolean = false, folderId: String? = null): String {
        val params = listOfNotNull(
            id?.let { "id=" + Uri.encode(it) },
            if (call) "call=true" else null,
            folderId?.let { "folder=" + Uri.encode(it) },
        )
        return if (params.isEmpty()) "chat" else "chat?" + params.joinToString("&")
    }
}

@Composable
fun AppRoot() {
    val container = LocalAppContainer.current
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        container.init()
        ready = true
    }
    if (!ready) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    // Wake word: Android allows the microphone service only while the app is visible, so it is
    // (re)started whenever the app comes to the front with the switch on.
    LifecycleResumeEffect(Unit) {
        container.wakeWord.ensureRunning()
        onPauseOrDispose { }
    }

    val nav = rememberNavController()
    val start = remember {
        when {
            container.settings.current.server == null -> Routes.ONBOARDING
            container.credentials.current == null -> Routes.LOGIN
            else -> Routes.CHATS
        }
    }

    // Credentials gone (logout, session expired or revoked): back to the login screen.
    val credentials by container.credentials.state.collectAsStateWithLifecycle()
    val entry by nav.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    LaunchedEffect(credentials == null, route) {
        if (credentials == null && route != null && route in Routes.AUTHENTICATED) nav.resetTo(Routes.LOGIN)
    }

    // Server removed (settings: change server): back to onboarding.
    val settings by container.settings.state.collectAsStateWithLifecycle()
    LaunchedEffect(settings.server == null, route) {
        if (settings.server == null && route != null && route != Routes.ONBOARDING) nav.resetTo(Routes.ONBOARDING)
    }

    val proxyRequest by container.proxyGate.pending.collectAsStateWithLifecycle()

    // Assistant gesture, tile, widget, shortcut or notification: handled once signed in.
    val launch by container.launches.pending.collectAsStateWithLifecycle()
    LaunchedEffect(launch, credentials != null, route) {
        val request = launch ?: return@LaunchedEffect
        if (credentials == null || route == null || route !in Routes.AUTHENTICATED) return@LaunchedEffect
        container.launches.consume(request)
        when (request) {
            LaunchRequest.Voice -> nav.navigate(Routes.chat(null, call = true))
            LaunchRequest.NewChat -> nav.navigate(Routes.chat(null))
            is LaunchRequest.OpenChat -> nav.navigate(Routes.chat(request.id))
            is LaunchRequest.VoiceInChat -> nav.navigate(Routes.chat(request.id, call = true))
            LaunchRequest.Settings -> nav.navigate(Routes.SETTINGS) { launchSingleTop = true }
        }
    }

    Box(Modifier.fillMaxSize()) {
        NavHost(navController = nav, startDestination = start) {
            composable(Routes.ONBOARDING) {
                OnboardingScreen(onContinue = { nav.resetTo(Routes.LOGIN) })
            }
            composable(Routes.LOGIN) {
                LoginScreen(
                    onLoggedIn = { nav.resetTo(Routes.CHATS) },
                    onSso = { provider, createKey -> nav.navigate(Routes.sso(provider, createKey)) },
                    onChangeServer = { nav.resetTo(Routes.ONBOARDING) },
                )
            }
            composable(
                Routes.SSO,
                arguments = listOf(
                    navArgument("provider") { type = NavType.StringType },
                    navArgument("apiKey") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                ),
            ) { backStackEntry ->
                val provider = backStackEntry.arguments?.getString("provider").orEmpty()
                val createKey = backStackEntry.arguments?.getBoolean("apiKey") ?: false
                WebLoginScreen(
                    mode = WebLoginMode.Sso(provider, createKey),
                    onFinished = { success -> if (success) nav.resetTo(Routes.CHATS) else nav.popBackStack() },
                )
            }
            composable(Routes.CHATS) {
                ChatListScreen(
                    onOpenChat = { id -> nav.navigate(Routes.chat(id)) },
                    onNewChat = { folderId -> nav.navigate(Routes.chat(null, folderId = folderId)) },
                    onSettings = { nav.navigate(Routes.SETTINGS) },
                )
            }
            composable(
                Routes.CHAT,
                arguments = listOf(
                    navArgument("id") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                    navArgument("call") {
                        type = NavType.BoolType
                        defaultValue = false
                    },
                    navArgument("folder") {
                        type = NavType.StringType
                        nullable = true
                        defaultValue = null
                    },
                ),
            ) { backStackEntry ->
                ChatScreen(
                    chatId = backStackEntry.arguments?.getString("id"),
                    startCall = backStackEntry.arguments?.getBoolean("call") ?: false,
                    folderId = backStackEntry.arguments?.getString("folder"),
                    onBack = { nav.popBackStack() },
                )
            }
            composable(Routes.SETTINGS) {
                SettingsScreen(
                    onBack = { nav.popBackStack() },
                    onChangeServer = { nav.resetTo(Routes.ONBOARDING) },
                    onWakeWordTest = { nav.navigate(Routes.WAKE_WORD_TEST) },
                )
            }
            composable(Routes.WAKE_WORD_TEST) {
                WakeWordTestScreen(onBack = { nav.popBackStack() })
            }
        }

        // Forward-auth proxy login, shown above everything while any request waits for it.
        proxyRequest?.let { request ->
            WebLoginScreen(
                mode = WebLoginMode.Proxy(request.id),
                onFinished = { success -> container.proxyGate.complete(success) },
            )
        }
    }
}

private fun NavHostController.resetTo(route: String) {
    navigate(route) {
        popUpTo(graph.id) { inclusive = true }
        launchSingleTop = true
    }
}
