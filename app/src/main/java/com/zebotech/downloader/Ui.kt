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
import kotlinx.coroutines.*
import kotlinx.coroutines.launch
import java.util.concurrent.TimeUnit


val Orange = Color(0xFFFF9D16); val Lime = Color(0xFFC8FF00); val Cyan = Color(0xFF00D9F5)
val Ink = Color(0xFF07080C); val Panel = Color(0xFF0E1118); val Edge = BorderStroke(1.dp, Color(0xFF222A36))
private val mono = FontFamily.Monospace
private fun mb(b: Long) = if (b > 0) "%.1f MB".format(b / 1048576.0) else "-"
private fun took(j: Job) = if (j.finished > 0) "${(j.finished - j.created) / 1000} s" else "-"
private val active = listOf("Waiting", "Downloading", "Processing")

@Composable
fun Box1(onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val m = Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }
    OutlinedCard(m, border = Edge) { Column(Modifier.padding(14.dp), content = content) }
}

@Composable
fun Screen(vm: MainViewModel) {
    val jobs by Engine.jobs.collectAsState()
    Scaffold(
        bottomBar = {
            NavigationBar {
                listOf("Transfers" to Icons.Filled.List, "Search" to Icons.Filled.Search,
                    "Browser" to Icons.Filled.Place, "Settings" to Icons.Filled.Settings).forEachIndexed { n, (name, icon) ->
                    NavigationBarItem(vm.tab == n, { vm.tab = n; vm.message = "" }, { Icon(icon, null) }, label = { Text(name) })
                }
            }
        },
        floatingActionButton = {
            if (vm.tab == 0) FloatingActionButton({ vm.url = ""; vm.info = null; vm.adding = true },
                containerColor = MaterialTheme.colorScheme.primary, contentColor = Color.Black) { Icon(Icons.Filled.Add, "New download") }
        }) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().padding(horizontal = 16.dp)) {
            when (vm.tab) { 0 -> Transfers(vm, jobs); 1 -> SearchPage(vm); 2 -> Browser(vm); else -> SettingsPage(vm) }
        }
    }
    if (vm.adding) Full({ vm.adding = false }) { NewDownload(vm) }
    jobs.find { it.id == vm.selected }?.let { j -> Full({ vm.selected = null }) { Details(vm, j) } }
    vm.update?.let { r ->
        AlertDialog({ vm.update = null }, { TextButton({ vm.update = null; vm.tab = 3; vm.install(r) }) { Text("Update") } },
            dismissButton = { TextButton({ vm.update = null }) { Text("Later") } },
            title = { Text("Update available") }, text = { Text("Version ${r.version / 10000}.${r.version / 100 % 100}.${r.version % 100}v is ready.") })
    }
}

@Composable
fun Full(close: () -> Unit, content: @Composable () -> Unit) {
    Dialog(close, DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.padding(16.dp)) {
                IconButton(close) { Icon(Icons.Filled.ArrowBack, "Back") }
                content()
            }
        }
    }
}

@Composable
fun Transfers(vm: MainViewModel, jobs: List<Job>) {
    var filter by remember { mutableStateOf("All") }
    var name by remember { mutableStateOf("") }
    var oldest by remember { mutableStateOf(false) }
    val clip = LocalClipboardManager.current
    fun match(j: Job, f: String) = when (f) {
        "All" -> true
        "Downloading" -> j.status == "Downloading" || j.status == "Processing"
        "Queued" -> j.status == "Waiting" || j.status == "Paused"
        else -> j.status == f
    }
    val shown = jobs.filter { match(it, filter) && it.title.contains(name, true) }
        .let { if (oldest) it.reversed() else it }
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Row {
                Text("ZEBO DOWNLOADER", Modifier.weight(1f).padding(top = 10.dp), MaterialTheme.colorScheme.primary, fontFamily = mono)
                TextButton({ oldest = !oldest }) { Text(if (oldest) "Oldest" else "Newest") }
            }
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), placeholder = { Text("Filter by name") }, trailingIcon = { Clear(name) { name = "" } }, singleLine = true)
        }
        item {
            Box1({ clip.getText()?.let { vm.open(it.text) } }) { Text("Download copied link", color = MaterialTheme.colorScheme.primary) }
        }
        item {
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("All", "Downloading", "Queued", "Completed", "Failed", "Cancelled").forEach { f ->
                    FilterChip(filter == f, { filter = f }, { Text("$f ${jobs.count { match(it, f) }}") })
                }
            }
        }
        if (shown.isEmpty()) item { Text("No downloads here. Tap + to add a link.") }
        items(shown, key = { it.id }) { j ->
            Box1({ vm.selected = j.id }) {
                Text(j.title, fontFamily = mono, maxLines = 2, overflow = TextOverflow.Ellipsis)
                LinearProgressIndicator({ j.percent / 100f }, Modifier.fillMaxWidth().padding(vertical = 8.dp),
                    color = if (j.status == "Completed") Lime else Cyan)
                Text(when (j.status) {
                    "Completed" -> "Done in ${took(j)}  ${mb(j.size)}"
                    "Failed" -> j.detail
                    else -> "${j.status} ${j.percent.toInt()}%  ${j.detail}"
                }, color = if (j.status == "Failed") Color(0xFFFF4D7A) else MaterialTheme.colorScheme.primary, fontFamily = mono,
                    maxLines = 2, style = MaterialTheme.typography.bodySmall)
                Actions(vm, j)
            }
        }
    }
}

@Composable
fun Actions(vm: MainViewModel, j: Job) {
    val context = LocalContext.current
    Row(Modifier.horizontalScroll(rememberScrollState())) {
        if (j.status in active) {
            TextButton({ vm.stop(j.id, "Paused") }) { Text("Pause") }
            TextButton({ vm.stop(j.id, "Cancelled") }) { Text("Cancel") }
        }
        if (j.status == "Paused") {
            TextButton({ vm.resume(j.id) }) { Text("Resume") }
            TextButton({ vm.stop(j.id, "Cancelled") }) { Text("Cancel") }
        }
        if (j.status == "Failed" || j.status == "Cancelled") TextButton({ vm.resume(j.id) }) { Text("Retry") }
        if (j.uri.isNotEmpty()) {
            TextButton({ openFile(context, j.uri, false) }) { Text("Open") }
            TextButton({ openFile(context, j.uri, true) }) { Text("Share") }
        }
        if (j.status !in active) TextButton({ vm.delete(j) }) { Text("Delete") }
    }
}

@Composable
fun Details(vm: MainViewModel, j: Job) {
    val clip = LocalClipboardManager.current
    val date = java.text.DateFormat.getDateTimeInstance()
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(j.title, fontFamily = mono, style = MaterialTheme.typography.titleLarge)
        Box1 {
            Text("${j.status}  ${j.percent.toInt()}%", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.headlineMedium)
            LinearProgressIndicator({ j.percent / 100f }, Modifier.fillMaxWidth(), color = Lime)
        }
        Actions(vm, j)
        val speed = if (j.finished > j.created) "${j.size / 1024 * 1000 / (j.finished - j.created)} KB/s" else "-"
        listOf("Size" to mb(j.size), "Took" to took(j), "Average speed" to speed, "Format" to j.format,
            "Started" to date.format(j.created), "Finished" to if (j.finished > 0) date.format(j.finished) else "-",
            "Details" to j.detail).forEach { (k, v) -> Box1 { Text(k, color = Color.Gray); Text(v, fontFamily = mono) } }
        Box1({ clip.setText(androidx.compose.ui.text.AnnotatedString(j.url)) }) { Text("Copy link", color = MaterialTheme.colorScheme.primary); Text(j.url) }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun NewDownload(vm: MainViewModel) {
    val clip = LocalClipboardManager.current
    LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            OutlinedTextField(vm.url, { vm.url = it }, Modifier.fillMaxWidth(), label = { Text("Video or audio link") },
                trailingIcon = { Clear(vm.url) { if (vm.busy) vm.stopAnalysis(); vm.url = ""; vm.info = null; vm.message = "" } })
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton({ clip.getText()?.let { vm.url = it.text } }) { Text("Paste") }
                Button({ vm.analyze() }, enabled = !vm.busy) { Text("Analyze") }
                TextButton({ vm.update() }, enabled = !vm.busy) { Text("Update extractor") }
            }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (vm.busy) OutlinedButton({ vm.stopAnalysis() }) { Text("Cancel") }
            if (vm.busy && vm.url.startsWith("http")) {
                Text("Don’t want to wait? Download now:")
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("best" to "Best", "720" to "Up to 720p", "360" to "Up to 360p", "mp3" to "MP3").forEach { (f, n) ->
                        Button({ vm.download(f) }) { Text(n) }
                    }
                }
            }
            Text(vm.message)
            if (!vm.busy && vm.info == null && vm.url.isNotBlank()) TextButton({ vm.analyze() }) { Text("Retry") }
        }
        vm.info?.let { v ->
            item {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        AsyncImage(v.thumb, null, Modifier.fillMaxWidth().heightIn(max = 200.dp))
                        Text(v.title, style = MaterialTheme.typography.titleMedium)
                        Text("%d:%02d".format(v.seconds / 60, v.seconds % 60))
                        Text("Video")
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            OutlinedButton({ vm.download("best") }) { Text("Best") }
                            v.extras.forEach { x -> OutlinedButton({ vm.download("id:$x") }) { Text(x.uppercase()) } }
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
    }
}

@Composable
fun SearchPage(vm: MainViewModel) {
    LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            Text("Search YouTube", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(vm.query, { vm.query = it }, Modifier.fillMaxWidth(), placeholder = { Text("Name, show, file") }, trailingIcon = { Clear(vm.query) { vm.query = ""; vm.results = emptyList() } }, singleLine = true)
            Button({ vm.search() }, enabled = !vm.busy) { Text("Search") }
            if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (vm.busy) OutlinedButton({ vm.stopAnalysis() }) { Text("Cancel") }
            Text(vm.message)
        }
        items(vm.results) { (title, link) -> Box1({ vm.open(link) }) { Text(title) } }
    }
}

@Composable
fun Browser(vm: MainViewModel) {
    var address by remember { mutableStateOf(vm.page) }
    var web by remember { mutableStateOf<android.webkit.WebView?>(null) }
    fun go() {
        val t = address.trim()
        web?.loadUrl(if (t.startsWith("http")) t else "https://www.google.com/search?q=" + android.net.Uri.encode(t))
    }
    androidx.activity.compose.BackHandler(web?.canGoBack() == true) { web?.goBack() }
    Column {
        OutlinedTextField(address, { address = it }, Modifier.fillMaxWidth(), singleLine = true,
            trailingIcon = { Clear(address) { address = "" } })
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            TextButton({ web?.goBack() }) { Text("Back") }
            TextButton({ web?.goForward() }) { Text("Forward") }
            TextButton({ web?.reload() }) { Text("Reload") }
            TextButton({ go() }) { Text("Go") }
            Button({ vm.open(web?.url ?: address) }) { Text("Download") }
        }
        AndroidView({ c ->
            android.webkit.WebView(c).apply {
                settings.javaScriptEnabled = true; settings.domStorageEnabled = true
                webViewClient = object : android.webkit.WebViewClient() {
                    override fun doUpdateVisitedHistory(v: android.webkit.WebView, u: String, reload: Boolean) { address = u; vm.page = u }
                }
                loadUrl(vm.page); web = this
            }
        }, Modifier.weight(1f).fillMaxWidth())
    }
}

@Composable
fun SettingsPage(vm: MainViewModel) {
    val context = LocalContext.current
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SETTINGS", fontFamily = mono, style = MaterialTheme.typography.headlineSmall)
        Text("Appearance")
        Choice("Theme", listOf("System", "Light", "Dark"), vm.mode) { vm.look("mode", it) }
        Choice("Color", listOf("Orange", "Lime", "Cyan", "Pink"), vm.accent) { vm.look("accent", it) }
        Choice("Font", listOf("Default", "Mono", "Serif"), vm.font) { vm.look("font", it) }
        Choice("App icon", listOf("Orange", "Lime", "Cyan"), vm.icon) { vm.look("icon", it) }
        EngineSettings()
        Box1({ vm.checkUpdate(true) }) { Text("Check for app update"); Text("Version ${BuildConfig.VERSION_NAME} by ZEBO TECH", color = Color.Gray) }
        Box1({ vm.update() }) { Text("Update downloader engine") }
        Box1({ context.startActivity(Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, "https://github.com/mideksaabdurkadir-cmd/zebo-downloader/releases/latest")
            .let { Intent.createChooser(it, null) }) }) { Text("Share ZEBO DOWNLOADER") }
        Box1 { Row { Text("Wi-Fi only for new downloads", Modifier.weight(1f)); Switch(vm.wifiOnly, { vm.setWifi(it) }) } }
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(vm.message)
    }
}

@Composable
fun EngineSettings() {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("zebo", 0) }
    var report by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    @Composable
    fun number(title: String, key: String, values: List<Int>, default: Int) {
        var v by remember { mutableStateOf(prefs.getInt(key, default)) }
        Choice(title, values.map { "$it" }, values.indexOf(v)) { v = values[it]; prefs.edit().putInt(key, v).apply() }
    }

    Text("Download engine")
    var mode by remember { mutableStateOf(prefs.getInt("engine", 0)) }
    Choice("Engine", listOf("Automatic", "yt-dlp Native", "aria2 Accelerated"), mode) {
        mode = it; prefs.edit().putInt("engine", it).apply()
    }
    number("Maximum connections", "split", listOf(1, 4, 8, 16), 8)
    number("Connections per server", "perServer", listOf(1, 4, 8, 16), 8)
    number("Download retries", "retries", listOf(3, 10, 30), 10)
    var resume by remember { mutableStateOf(prefs.getBoolean("resume", true)) }
    Box1 { Row {
        Text("Resume interrupted downloads", Modifier.weight(1f))
        Switch(resume, { resume = it; prefs.edit().putBoolean("resume", it).apply() })
    } }
    Box1({
        report = "Checking"
        scope.launch {
            report = withContext(Dispatchers.IO) {
                try {
                    Engine.init(context)
                    val version = com.yausername.youtubedl_android.YoutubeDL.getInstance().version(context)
                    "yt-dlp: ${version ?: "bundled"}\nFFmpeg: loaded\naria2: ${Engine.aria2Error.ifEmpty { "loaded" }}\n" +
                        "ABI: ${Build.SUPPORTED_ABIS.first()}"
                } catch (e: Exception) { "Engine failed: ${e.message}" }
            }
        }
    }) { Text("Engine diagnostics"); Text(report, fontFamily = mono) }
}

@Composable
fun Choice(title: String, names: List<String>, chosen: Int, pick: (Int) -> Unit) {
    Box1 {
        Text(title)
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            names.forEachIndexed { n, name -> FilterChip(chosen == n, { pick(n) }, { Text(name) }) }
        }
    }
}

@Composable
fun Clear(text: String, clear: () -> Unit) {
    if (text.isNotEmpty()) IconButton(clear) { Icon(Icons.Filled.Close, "Clear") }
}

fun openFile(c: android.content.Context, link: String, share: Boolean) {
    val uri = android.net.Uri.parse(link)
    val type = c.contentResolver.getType(uri) ?: "*/*"
    val i = if (share) Intent(Intent.ACTION_SEND).setType(type).putExtra(Intent.EXTRA_STREAM, uri)
        else Intent(Intent.ACTION_VIEW).setDataAndType(uri, type)
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    try { c.startActivity(Intent.createChooser(i, null)) }
    catch (e: Exception) { android.widget.Toast.makeText(c, "No app can open this", android.widget.Toast.LENGTH_SHORT).show() }
}
