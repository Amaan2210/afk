package io.github.amaankhan63.afk.ui.sessions

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.amaankhan63.afk.BuildConfig
import io.github.amaankhan63.afk.data.update.NewRelease
import io.github.amaankhan63.afk.ui.theme.LocalAfkPalette

/**
 * Says [release] is out. What's new opens its page, where its APK is; Later ([onLater]) puts the
 * notice off until a later version.
 */
@Composable
fun UpdateCard(release: NewRelease, onLater: () -> Unit, modifier: Modifier = Modifier) {
    val uri = LocalUriHandler.current
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = LocalAfkPalette.current.accentSoft)
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(
                "AFK ${release.version} is out",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                "You have ${BuildConfig.VERSION_NAME}. Update the laptop too.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.End)
            ) {
                TextButton(onClick = onLater) { Text("Later") }
                Button(onClick = { uri.openUri(release.url) }) { Text("What's new") }
            }
        }
    }
}
