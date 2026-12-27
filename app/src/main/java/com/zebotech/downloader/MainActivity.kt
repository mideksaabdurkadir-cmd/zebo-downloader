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
            val colors = darkColorScheme(primary = Orange, onPrimary = Color.Black, background = Ink, surface = Ink,
                surfaceVariant = Panel, surfaceContainerHighest = Panel, surfaceContainer = Ink,
                secondaryContainer = Color(0xFF2E210E), onSecondaryContainer = Orange)
            MaterialTheme(colors) { Surface(Modifier.fillMaxSize()) { Screen(vm) } }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); shared(intent) }

    private fun shared(i: Intent) {
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.tab = 0; vm.open(it) }
    }
}
