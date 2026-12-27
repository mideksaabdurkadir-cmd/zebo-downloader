package com.zebotech.downloader

import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage

class MainActivity : ComponentActivity() {
    private val vm: MainViewModel by viewModels()

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf("android.permission.POST_NOTIFICATIONS"), 1)
        if (state == null) shared(intent)
        setContent {
            val colors = if (isSystemInDarkTheme())
                darkColorScheme(primary = Color(0xFF4FE0C0), background = Color(0xFF0A1020))
            else lightColorScheme(primary = Color(0xFF00695C))
            MaterialTheme(colors) { Surface(Modifier.fillMaxSize()) { Screen(vm) } }
        }
    }

    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); shared(intent) }

    private fun shared(i: Intent) {
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.url = it; vm.analyze() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Screen(vm: MainViewModel) {
    val jobs by Engine.jobs.collectAsState()
    val clip = LocalClipboardManager.current
    LazyColumn(Modifier.safeDrawingPadding().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text("ZEBO DOWNLOADER", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(vm.url, { vm.url = it }, Modifier.fillMaxWidth(), label = { Text("Video or audio link") })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ clip.getText()?.let { vm.url = it.text } }) { Text("Paste") }
                Button({ vm.analyze() }, enabled = !vm.busy) { Text("Analyze") }
                TextButton({ vm.update() }, enabled = !vm.busy) { Text("Update extractor") }
            }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(vm.message)
        }
        vm.info?.let { v ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        AsyncImage(v.thumbnail, null, Modifier.fillMaxWidth().heightIn(max = 200.dp))
                        Text(v.title ?: "Untitled", style = MaterialTheme.typography.titleMedium)
                        Text("%d:%02d".format(v.duration / 60, v.duration % 60))
                        val heights = v.formats.orEmpty().filter { it.vcodec != "none" && it.height > 0 }
                            .map { it.height }.distinct().sortedDescending()
                        Text("Video")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton({ vm.download("best") }) { Text("Best") }
                            heights.forEach { h -> OutlinedButton({ vm.download("$h") }) { Text("${h}p") } }
                        }
                        Text("Audio")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("mp3", "m4a", "wav", "opus", "aac").forEach { f ->
                                OutlinedButton({ vm.download(f) }) { Text(f.uppercase()) }
                            }
                        }
                    }
                }
            }
        }
        items(jobs, key = { it.id }) { j ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    Text("${j.status} (${j.format}) ${j.percent.toInt()}%")
                    LinearProgressIndicator({ j.percent / 100f }, Modifier.fillMaxWidth())
                    Text(j.detail, style = MaterialTheme.typography.bodySmall)
                    if (j.status in listOf("Waiting", "Downloading", "Processing"))
                        TextButton({ vm.cancel(j.id) }) { Text("Cancel") }
                }
            }
        }
    }
}
