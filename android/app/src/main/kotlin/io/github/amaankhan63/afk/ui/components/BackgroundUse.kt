package io.github.amaankhan63.afk.ui.components

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect

/**
 * Whether Android limits AFK's battery use. While it does, Android may pause AFK in the
 * background, and the connection drops until the app is opened again.
 */
fun backgroundLimited(context: Context): Boolean {
    val power = context.getSystemService(PowerManager::class.java) ?: return false
    return !power.isIgnoringBatteryOptimizations(context.packageName)
}

/**
 * Opens Android's prompt to let AFK run in the background, else its list of apps whose battery
 * use is limited; false when the phone has neither.
 */
// AFK keeps a live connection for the owner's own agents, which a paused app cannot.
@SuppressLint("BatteryLife")
fun askBackgroundUse(context: Context): Boolean {
    val ask = Intent(
        Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
        Uri.parse("package:${context.packageName}")
    )
    val list = Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    for (intent in listOf(ask, list)) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            return true
        } catch (e: ActivityNotFoundException) {
            // The next one, or none.
        }
    }
    return false
}

/** [backgroundLimited], read again each time the screen comes back, as from Android's prompt. */
@Composable
fun rememberBackgroundLimited(): Boolean {
    val context = LocalContext.current
    var limited by remember { mutableStateOf(backgroundLimited(context)) }
    LifecycleResumeEffect(context) {
        limited = backgroundLimited(context)
        onPauseOrDispose {}
    }
    return limited
}
