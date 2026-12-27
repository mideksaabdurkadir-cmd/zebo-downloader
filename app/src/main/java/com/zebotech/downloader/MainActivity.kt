package com.zebotech.downloader

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import androidx.compose.foundation.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.work.*
import java.util.concurrent.TimeUnit

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork("update", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(12, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
        if (state == null) shared(intent)
        setContent {
            val dark = vm.mode == 2 || (vm.mode == 0 && androidx.compose.foundation.isSystemInDarkTheme())
            val accents = if (dark) listOf(Orange, Lime, Cyan, Color(0xFFFF5C9A))
                else listOf(Color(0xFFB35F00), Color(0xFF526B00), Color(0xFF00697A), Color(0xFFB0004F))
            val a = accents[vm.accent]
            val soft = a.copy(alpha = 0.18f)
            val colors = if (dark) darkColorScheme(primary = a, onPrimary = Color.Black, background = Ink, surface = Ink,
                surfaceVariant = Panel, surfaceContainerHighest = Panel, surfaceContainer = Ink,
                secondaryContainer = soft, onSecondaryContainer = a)
                else lightColorScheme(primary = a, secondaryContainer = soft, onSecondaryContainer = a)
            val f = listOf(FontFamily.Default, FontFamily.Monospace, FontFamily.Serif)[vm.font]
            val t = Typography()
            val type = Typography(bodyLarge = t.bodyLarge.copy(fontFamily = f), bodyMedium = t.bodyMedium.copy(fontFamily = f),
                bodySmall = t.bodySmall.copy(fontFamily = f), titleMedium = t.titleMedium.copy(fontFamily = f),
                titleLarge = t.titleLarge.copy(fontFamily = f), headlineSmall = t.headlineSmall.copy(fontFamily = f),
                headlineMedium = t.headlineMedium.copy(fontFamily = f), labelLarge = t.labelLarge.copy(fontFamily = f),
                labelMedium = t.labelMedium.copy(fontFamily = f))
            MaterialTheme(colorScheme = colors, typography = type) { Surface(Modifier.fillMaxSize()) { Screen(vm) } }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); shared(intent) }

    private fun shared(i: Intent) {
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.tab = 0; vm.open(it) }
    }
}
