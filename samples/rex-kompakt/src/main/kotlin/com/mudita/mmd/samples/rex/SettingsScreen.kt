package com.mudita.mmd.samples.rex

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.mudita.mmd.components.text.TextMMD
import com.mudita.mmd.components.text_field.TextFieldMMD
import kotlinx.coroutines.launch

/** Where the Rex Server is: its tailnet name. Test tries a session list without saving. */
@Composable
fun SettingsScreen(server: String, canGoBack: Boolean, onBack: () -> Unit, onSave: (String) -> Unit) {
    var value by remember { mutableStateOf(server) }
    var result by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    Column(Modifier.fillMaxSize()) {
        KompaktTopBar("Settings", onBack = if (canGoBack) onBack else null)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Kompakt.TextInset, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TextMMD("Rex Server", style = MaterialTheme.typography.titleSmall)
            TextMMD(
                "The server's tailnet name, such as my-mac-rex.example.ts.net. This phone must be on the " +
                    "same tailnet, signed in as the server's owner.",
                style = MaterialTheme.typography.bodyMedium,
            )
            TextFieldMMD(
                value = value,
                onValueChange = { value = it; result = "" },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
            )
            if (result.isNotBlank()) TextMMD(result, style = MaterialTheme.typography.bodyMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                KompaktButton("Test", filled = false, modifier = Modifier.weight(1f), enabled = value.isNotBlank()) {
                    result = "Testing…"
                    scope.launch {
                        val probe = RexConnection(value.trim(), scope)
                        result = try {
                            val n = probe.sessions().size
                            if (n == 1) "Connected. 1 session." else "Connected. $n sessions."
                        } catch (e: Exception) {
                            probe.describe(e)
                        } finally {
                            probe.close()
                        }
                    }
                }
                KompaktButton("Save", filled = true, modifier = Modifier.weight(1f), enabled = value.isNotBlank()) { onSave(value) }
            }
        }
    }
}
