package com.mudita.mmd.samples.rex

import android.content.Context
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.runtime.DisposableEffect
import com.mudita.mmd.ThemeMMD

private const val PREFS = "rex"
private const val KEY_SERVER = "server"
private const val KEY_TEXT_SIZE = "textSize"

sealed interface Screen {
    data object Sessions : Screen
    data class Session(val session: RexSession) : Screen
    data object Settings : Screen
}

class MainActivity : ComponentActivity() {
    private var current: RexConnection? = null

    // Volume keys page the open pane's text (see VolumeKeys); elsewhere they change the volume.
    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        val direction = VolumeKeys.direction(keyCode) ?: return super.onKeyDown(keyCode, event)
        val handler = VolumeKeys.handler ?: return super.onKeyDown(keyCode, event)
        handler(direction)
        return true
    }

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean {
        if (VolumeKeys.direction(keyCode) != null && VolumeKeys.handler != null) return true
        return super.onKeyUp(keyCode, event)
    }

    override fun onStop() {
        super.onStop()
        current?.close()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        // Typing a long tailnet name on the phone is slow, so it can also be set over adb:
        // adb shell am start -n com.mudita.mmd.samples.rex/.MainActivity --es server my-mac-rex.example.ts.net
        intent?.getStringExtra(KEY_SERVER)?.takeIf { it.isNotBlank() }?.let {
            prefs.edit().putString(KEY_SERVER, it.trim()).apply()
        }

        setContent {
            ThemeMMD(typography = KompaktTypography) {
                Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
                    var server by remember { mutableStateOf(prefs.getString(KEY_SERVER, "") ?: "") }
                    var textSize by remember { mutableStateOf(prefs.getInt(KEY_TEXT_SIZE, ScreenText.DEFAULT_SIZE)) }
                    val scope = rememberCoroutineScope()
                    val rex = remember(server) { RexConnection(server, scope) }
                    var screen by remember { mutableStateOf<Screen>(if (server.isBlank()) Screen.Settings else Screen.Sessions) }

                    // Connect only while the app is in front: nothing runs or redraws in the background.
                    DisposableEffect(rex) {
                        current = rex
                        onDispose { rex.close(); if (current === rex) current = null }
                    }

                    when (val s = screen) {
                        Screen.Sessions -> SessionsScreen(
                            rex = rex,
                            onOpen = { screen = Screen.Session(it) },
                            onSettings = { screen = Screen.Settings },
                        )
                        is Screen.Session -> {
                            BackHandler { screen = Screen.Sessions }
                            SessionScreen(
                                rex = rex,
                                session = s.session,
                                textSize = textSize,
                                onTextSize = { textSize = it; prefs.edit().putInt(KEY_TEXT_SIZE, it).apply() },
                                onBack = { screen = Screen.Sessions },
                            )
                        }
                        Screen.Settings -> {
                            val back = { if (server.isNotBlank()) screen = Screen.Sessions }
                            BackHandler(enabled = server.isNotBlank(), onBack = back)
                            SettingsScreen(
                                server = server,
                                canGoBack = server.isNotBlank(),
                                onBack = back,
                                onSave = {
                                    server = it.trim()
                                    prefs.edit().putString(KEY_SERVER, server).apply()
                                    screen = Screen.Sessions
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** The screen that wants the volume keys sets [handler]: -1 for volume up (page up), +1 for down. */
object VolumeKeys {
    var handler: ((Int) -> Unit)? = null

    fun direction(keyCode: Int): Int? = when (keyCode) {
        KeyEvent.KEYCODE_VOLUME_UP -> -1
        KeyEvent.KEYCODE_VOLUME_DOWN -> 1
        else -> null
    }
}
