package com.dd3boh.outertune.desktop.screens

import com.dd3boh.outertune.desktop.ui.SHORTCUT_HELP
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.FilterChip
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.dd3boh.outertune.desktop.download.DownloadManager
import com.dd3boh.outertune.desktop.ui.Appearance
import java.io.File
import com.dd3boh.outertune.desktop.ui.SectionHeading
import com.dd3boh.outertune.desktop.ui.typingField
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.account.Account
import com.dd3boh.outertune.desktop.account.HistorySync
import com.dd3boh.outertune.desktop.db.AppDb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings — account login (cookie), and the home of future appearance options.
 */
@Composable
fun SettingsScreen() {
    val session by Account.session.collectAsState()
    val busy by Account.busy.collectAsState()
    val error by Account.error.collectAsState()
    var cookieInput by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 16.dp)
    ) {
        Text(
            "Settings",
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
        )
        Spacer(Modifier.height(24.dp))

        // ---- Account ----
        SectionHeading("Account")
        Spacer(Modifier.height(8.dp))

        val current = session
        if (current != null) {
            Text(
                "Signed in as ${current.name}" +
                    (current.channelHandle?.let { " ($it)" } ?: ""),
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Personalized home, your library and mixes are active.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Text("Add what I play here to my YouTube history", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Switch(checked = HistorySync.choice == true, onCheckedChange = { HistorySync.choose(it) })
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = { Account.logout() }) { Text("Sign out") }
        } else {
            Text(
                "Sign in for your personal home feed, mixes, and library.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(12.dp))

            val waitingFor by Account.waitingFor.collectAsState()
            var showAdvanced by remember { mutableStateOf(false) }
            SignInPicker(
                browsers = Account.browsers,
                busy = busy,
                onSignIn = { Account.signInWith(it) },
                onManual = { showAdvanced = !showAdvanced }
            )
            waitingFor?.let { name ->
                Spacer(Modifier.height(8.dp))
                Text(
                    "Sign in to YouTube Music in $name. Hummochi will come back by itself.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = { Account.cancelSignIn() }) { Text("Cancel") }
            }

            if (busy) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.padding(6.dp))
                    Text("Signing in…", style = MaterialTheme.typography.bodySmall)
                }
            }
            if (error != null) {
                Spacer(Modifier.height(8.dp))
                Text(error ?: "", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Your login stays on this Mac (the app's own database) and is sent only to YouTube. " +
                    "For Chrome, Brave or Edge, macOS asks permission first: click Allow.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
            Spacer(Modifier.height(8.dp))

            // advanced fallback: manual cookie paste (opened from the picker)
            if (showAdvanced) {
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    value = cookieInput,
                    onValueChange = { cookieInput = it },
                    modifier = Modifier.typingField().fillMaxWidth(),
                    label = { Text("Cookie string") },
                    placeholder = { Text("SAPISID=...; HSID=...; SSID=...") },
                    visualTransformation = PasswordVisualTransformation(),
                    minLines = 2,
                    maxLines = 4
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = { Account.login(cookieInput) },
                    enabled = !busy && cookieInput.isNotBlank()
                ) { Text("Sign in with cookie") }
            }
        }

        Spacer(Modifier.height(24.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        Spacer(Modifier.height(16.dp))

        // ---- Library: hidden \u2260 deleted ----
        SectionHeading("Library")
        Spacer(Modifier.height(4.dp))
        Text(
            "Hide or restore the two permanent albums. Hiding only removes them " +
                "from the Library list \u2014 nothing is deleted.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        LibraryToggleRow("Show \u201CLiked Songs\u201D in Library", SETTING_HIDE_LIKED)
        LibraryToggleRow("Show \u201CDownloaded Songs\u201D in Library", SETTING_HIDE_DOWNLOADED)

        Spacer(Modifier.height(24.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        Spacer(Modifier.height(16.dp))

        SectionHeading("Appearance")
        Spacer(Modifier.height(8.dp))
        AppearanceSettings()

        Spacer(Modifier.height(24.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
        Spacer(Modifier.height(16.dp))

        SectionHeading("Downloads")
        Spacer(Modifier.height(4.dp))
        DownloadSettings()

        Spacer(Modifier.height(24.dp))
        SectionHeading("Keyboard shortcuts")
        Spacer(Modifier.height(8.dp))
        SHORTCUT_HELP.forEach { (keys, what) ->
            Row(Modifier.padding(vertical = 3.dp)) {
                Text(keys, style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold), modifier = Modifier.width(170.dp))
                Text(what, style = MaterialTheme.typography.bodyMedium)
            }
        }

        Spacer(Modifier.height(32.dp))
        Text(
            "Hummochi — an unofficial desktop app based on OuterTune. GPL-3.0.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(24.dp))
    }
}

/** Settings switch for one permanent playlist's Library visibility (hide ≠ delete). */
@Composable
private fun LibraryToggleRow(label: String, hideKey: String) {
    var checked by remember { mutableStateOf(true) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(hideKey) {
        withContext(Dispatchers.IO) {
            runCatching { AppDb.init() }
            checked = runCatching { AppDb.getSetting(hideKey) }.getOrNull() != "true"
        }
    }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
    ) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(
            checked = checked,
            onCheckedChange = { v ->
                checked = v
                scope.launch(Dispatchers.IO) {
                    runCatching { AppDb.init() }
                    runCatching { AppDb.putSetting(hideKey, if (v) "false" else "true") }
                }
            }
        )
    }
}

private val THEME_COLOURS = listOf(
    "Red" to 0xFFED5564, "Orange" to 0xFFF28C28, "Green" to 0xFF4CAF50,
    "Teal" to 0xFF009688, "Blue" to 0xFF2196F3, "Purple" to 0xFF9C6ADE,
)

@Composable
private fun AppearanceSettings() {
    Text("Theme colour", style = MaterialTheme.typography.bodyMedium)
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        FilterChip(
            selected = Appearance.colour == null,
            onClick = { Appearance.chooseColour(null) },
            label = { Text("Match the album cover") }
        )
        THEME_COLOURS.forEach { (name, value) ->
            val argb = value.toInt()
            val selected = Appearance.colour == argb
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(Color(argb))
                    .border(3.dp, if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent, CircleShape)
                    .clickable(onClickLabel = name) { Appearance.chooseColour(argb) }
                    .semantics { contentDescription = name }
            )
        }
    }
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        Text("Pure black background", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Switch(checked = Appearance.pureBlack, onCheckedChange = { Appearance.choosePureBlack(it) })
    }
}

@Composable
private fun DownloadSettings() {
    var summary by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        summary = withContext(Dispatchers.IO) {
            val files = runCatching {
                AppDb.init()
                AppDb.allDownloads().map { File(it.filePath) }.filter { it.isFile }
            }.getOrDefault(emptyList())
            "${files.size} " + (if (files.size == 1) "song" else "songs") +
                ", ${files.sumOf { it.length() } / (1024 * 1024)} MB"
        }
    }
    Text(
        "$summary. Saved in ${DownloadManager.musicDir.path.replace(System.getProperty("user.home"), "~")}",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    Spacer(Modifier.height(8.dp))
    OutlinedButton(onClick = {
        runCatching {
            DownloadManager.musicDir.mkdirs()
            java.awt.Desktop.getDesktop().open(DownloadManager.musicDir)
        }
    }) { Text("Show in Finder") }
}
