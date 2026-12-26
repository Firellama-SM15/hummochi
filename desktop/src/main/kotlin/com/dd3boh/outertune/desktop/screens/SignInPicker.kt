package com.dd3boh.outertune.desktop.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.unit.dp
import com.dd3boh.outertune.desktop.account.Account
import com.dd3boh.outertune.desktop.db.AppDb
import kotlinx.coroutines.Dispatchers

private const val SETTING_BROWSER = Account.BROWSER_KEY

/**
 * One line: sign in with the preferred browser, or open the list of the others.
 * The browser last picked becomes the main button.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SignInPicker(
    browsers: List<Account.Browser>,
    busy: Boolean,
    onSignIn: (Account.Browser) -> Unit,
    onManual: () -> Unit,
    initiallyOpen: Boolean = false,
) {
    var open by remember { mutableStateOf(initiallyOpen) }
    var chosenId by remember {
        mutableStateOf(runCatching { AppDb.init(); AppDb.getSetting(SETTING_BROWSER) }.getOrNull())
    }
    val main = browsers.firstOrNull { it.id == chosenId } ?: browsers.firstOrNull()
    val arrow by animateFloatAsState(if (open) 180f else 0f)

    fun pick(browser: Account.Browser) {
        chosenId = browser.id
        open = false
        runCatching { AppDb.putSetting(SETTING_BROWSER, browser.id) }
        onSignIn(browser)
    }

    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (main != null) {
                Button(onClick = { pick(main) }, enabled = !busy) { Text("Sign in with ${main.label}") }
                Spacer(Modifier.width(8.dp))
            }
            TextButton(onClick = { open = !open }) {
                Text(if (main != null) "Other options" else "Sign-in options")
                Icon(Icons.Default.KeyboardArrowDown, contentDescription = null, Modifier.size(20.dp).rotate(arrow))
            }
        }
        AnimatedVisibility(
            visible = open,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(top = 4.dp)
            ) {
                browsers.filter { it != main }.forEach { b ->
                    SuggestionChip(onClick = { pick(b) }, enabled = !busy, label = { Text(b.label) })
                }
                SuggestionChip(onClick = onManual, label = { Text("Paste cookie") })
            }
        }
    }
}
