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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.platform.LocalContext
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
        i.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.url = it; vm.tab = 0; vm.analyze() }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Screen(vm: MainViewModel) {
    Scaffold(bottomBar = {
        NavigationBar {
            listOf("Home" to Icons.Filled.Home, "Downloads" to Icons.Filled.KeyboardArrowDown, "Library" to Icons.Filled.PlayArrow)
                .forEachIndexed { n, (name, icon) ->
                    NavigationBarItem(vm.tab == n, { vm.tab = n }, { Icon(icon, null) }, label = { Text(name) })
                }
        }
    }) { pad -> Pages(vm, Modifier.padding(pad)) }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Pages(vm: MainViewModel, modifier: Modifier) {
    val jobs by Engine.jobs.collectAsState()
    val clip = LocalClipboardManager.current
    val context = LocalContext.current
    LazyColumn(modifier.fillMaxSize().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (vm.tab == 0) item {
            Text("ZEBO DOWNLOADER", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.primary)
            OutlinedTextField(vm.url, { vm.url = it }, Modifier.fillMaxWidth(), label = { Text("Video or audio link") })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ clip.getText()?.let { vm.url = it.text } }) { Text("Paste") }
                Button({ vm.analyze() }, enabled = !vm.busy) { Text("Analyze") }
                TextButton({ vm.update() }, enabled = !vm.busy) { Text("Update extractor") }
            }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (vm.busy) TextButton({ vm.stopAnalysis() }) { Text("Stop") }
            Text(vm.message)
            if (!vm.busy && vm.info == null && vm.url.isNotBlank()) TextButton({ vm.analyze() }) { Text("Retry") }
        }
        vm.info?.takeIf { vm.tab == 0 }?.let { v ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        AsyncImage(v.thumb, null, Modifier.fillMaxWidth().heightIn(max = 200.dp))
                        Text(v.title, style = MaterialTheme.typography.titleMedium)
                        Text("%d:%02d".format(v.seconds / 60, v.seconds % 60))
                        Text("Video")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton({ vm.download("best") }) { Text("Best") }
                            v.heights.forEach { h -> OutlinedButton({ vm.download("$h") }) { Text("${h}p") } }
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
        val shown = when (vm.tab) {
            0 -> jobs.take(3)
            1 -> jobs.filter { it.status != "Completed" }
            else -> jobs.filter { it.status == "Completed" }
        }
        if (shown.isEmpty() && vm.tab != 0) item { Text("Nothing here yet. Add a link on Home.") }
        items(shown, key = { it.id }) { j ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp)) {
                    AsyncImage(j.thumb, null, Modifier.fillMaxWidth().heightIn(max = 120.dp))
                    Text(j.title, style = MaterialTheme.typography.titleSmall)
                    Text("${android.net.Uri.parse(j.url).host} (${j.format}) ${j.status} ${j.percent.toInt()}%")
                    if (j.status != "Completed") LinearProgressIndicator({ j.percent / 100f }, Modifier.fillMaxWidth())
                    Text(j.detail, style = MaterialTheme.typography.bodySmall)
                    FlowRow {
                        val active = j.status in listOf("Waiting", "Downloading", "Processing")
                        if (active) {
                            TextButton({ vm.stop(j.id, "Paused") }) { Text("Pause") }
                            TextButton({ vm.stop(j.id, "Cancelled") }) { Text("Cancel") }
                        }
                        if (j.status == "Paused") TextButton({ vm.resume(j.id) }) { Text("Resume") }
                        if (j.status == "Failed" || j.status == "Cancelled") TextButton({ vm.resume(j.id) }) { Text("Retry") }
                        if (j.uri.isNotEmpty()) {
                            TextButton({ openFile(context, j.uri, false) }) { Text("Play") }
                            TextButton({ openFile(context, j.uri, true) }) { Text("Share") }
                        }
                        if (!active) TextButton({ vm.delete(j) }) { Text("Delete") }
                    }
                }
            }
        }
    }
}

private fun openFile(c: android.content.Context, link: String, share: Boolean) {
    val uri = android.net.Uri.parse(link)
    val type = c.contentResolver.getType(uri) ?: "*/*"
    val i = if (share) Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        else Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { c.startActivity(Intent.createChooser(i, null)) }
    catch (e: Exception) { android.widget.Toast.makeText(c, "No app can open this", android.widget.Toast.LENGTH_SHORT).show() }
}
