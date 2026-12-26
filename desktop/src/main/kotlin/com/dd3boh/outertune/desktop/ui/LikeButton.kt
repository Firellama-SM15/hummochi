package com.dd3boh.outertune.desktop.ui

import com.dd3boh.outertune.desktop.local.isLocalId
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import com.dd3boh.outertune.desktop.account.Account
import com.dd3boh.outertune.desktop.account.Likes

/** The heart. Only there when signed in, since likes live on the account. */
@Composable
fun LikeButton(videoId: String, modifier: Modifier = Modifier) {
    val session by Account.session.collectAsState()
    if (session == null || videoId.isLocalId) return
    val liked by Likes.liked.collectAsState()
    IconButton(onClick = { Likes.toggle(videoId) }, modifier = modifier) {
        if (videoId in liked) Icon(Icons.Default.Favorite, "Remove like", tint = MaterialTheme.colorScheme.primary)
        else Icon(Icons.Default.FavoriteBorder, "Like")
    }
}
