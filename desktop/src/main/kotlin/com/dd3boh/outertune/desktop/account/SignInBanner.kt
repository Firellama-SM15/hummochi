package com.dd3boh.outertune.desktop.account

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Across the top when YouTube has signed the app out, so it isn't a silent surprise. */
@Composable
fun SignInBanner(onSignIn: () -> Unit) {
    val expired by Account.expired.collectAsState()
    var dismissed by remember(expired) { mutableStateOf(false) }
    if (!expired || dismissed) return
    val colors = MaterialTheme.colorScheme
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().background(colors.errorContainer).padding(start = 16.dp, end = 4.dp)
    ) {
        Text(
            "YouTube signed you out. Your likes and mixes are unavailable until you sign in again.",
            style = MaterialTheme.typography.bodyMedium,
            color = colors.onErrorContainer,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onSignIn) { Text("Sign in", color = colors.onErrorContainer) }
        IconButton(onClick = { dismissed = true }) {
            Icon(Icons.Default.Close, contentDescription = "Dismiss", tint = colors.onErrorContainer)
        }
    }
}
