package webtor.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Online search is separate from torrent search, history and library. */
class OnlineMediaActivity : ComponentActivity() {
    @OptIn(ExperimentalMaterial3Api::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val state by (application as WebtorApp).session.ui.collectAsState()
            GaleTheme(dark = state.darkTheme, theme = state.appTheme,
                reducedEffects = state.reducedEffects, dynamicColors = state.dynamicColors,
                glassRendering = state.glassRendering, glassRefraction = state.glassRefraction,
                glassBlur = state.glassBlur, glassReflection = state.glassReflection,
                glassTransparency = state.glassTransparency) {
                ThemedScreenContainer {
                    val scope = rememberCoroutineScope()
                    var query by rememberSaveable { mutableStateOf("") }
                    var service by rememberSaveable { mutableStateOf(OnlineService.YouTube.name) }
                    var maxHeight by rememberSaveable { mutableIntStateOf(1080) }
                    var results by remember { mutableStateOf<List<OnlineResult>>(emptyList()) }
                    var error by remember { mutableStateOf<String?>(null) }
                    var busy by remember { mutableStateOf(false) }
                    var job by remember { mutableStateOf<Job?>(null) }
                    var generation by remember { mutableIntStateOf(0) }
                    fun play(page: String) {
                        startActivity(Intent(this@OnlineMediaActivity, OnlinePlaybackActivity::class.java)
                            .putExtra("page", page).putExtra("maxHeight", maxHeight))
                    }
                    fun submit() {
                        val term = query.trim()
                        if (term.isBlank()) return
                        generation++
                        val token = generation
                        job?.cancel()
                        error = null
                        busy = false
                        if (term.contains("://")) {
                            if (OnlineService.fromPage(term) != null) play(term)
                            else error = "Paste a supported HTTPS video or audio page."
                            return
                        }
                        results = emptyList()
                        busy = true
                        job = scope.launch {
                            try {
                                val found = NewPipeMediaProvider.search(OnlineService.valueOf(service), term)
                                if (generation == token) {
                                    results = found
                                    if (found.isEmpty()) error = "No playable results on this page."
                                }
                            } catch (e: CancellationException) { throw e }
                            catch (e: Exception) { if (generation == token) error = onlineError(e) }
                            catch (_: LinkageError) { if (generation == token) error = "Extractor is incompatible. Check for an update." }
                            finally { if (generation == token) busy = false }
                        }
                    }
                    Scaffold(containerColor = androidx.compose.ui.graphics.Color.Transparent,
                        topBar = { TopAppBar(title = { Text("Online media") },
                            navigationIcon = { TextButton(onClick = { finish() }) { Text("Back") } }) }) { padding ->
                        Column(Modifier.fillMaxSize().padding(padding).padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedTextField(value = query, onValueChange = { query = it },
                                label = { Text("Search or paste video URL") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                keyboardActions = KeyboardActions(onSearch = { submit() }))
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                var menu by remember { mutableStateOf(false) }
                                Box {
                                    OutlinedButton(onClick = { menu = true }) { Text(OnlineService.valueOf(service).label) }
                                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                        OnlineService.entries.forEach { item ->
                                            DropdownMenuItem(text = { Text(item.label) }, onClick = {
                                                menu = false; service = item.name; generation++; job?.cancel(); busy = false; results = emptyList(); error = null
                                            })
                                        }
                                    }
                                }
                                var qualityMenu by remember { mutableStateOf(false) }
                                Box {
                                    OutlinedButton(onClick = { qualityMenu = true }) { Text("${maxHeight}p max") }
                                    DropdownMenu(expanded = qualityMenu, onDismissRequest = { qualityMenu = false }) {
                                        listOf(360,720,1080,2160).forEach { height ->
                                            DropdownMenuItem(text = { Text("${height}p") }, onClick = { maxHeight = height; qualityMenu = false })
                                        }
                                    }
                                }
                            }
                            Button(onClick = { submit() }, enabled = query.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Search / Open") }
                            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            Text("NewPipeExtractor ${NewPipeMediaProvider.version} · Online media only",
                                style = MaterialTheme.typography.labelSmall)
                            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(results, key = { it.page }) { item ->
                                    Card(onClick = { play(item.page) }, modifier = Modifier.fillMaxWidth()) {
                                        Column(Modifier.padding(14.dp)) {
                                            Text(item.title, style = MaterialTheme.typography.titleMedium)
                                            Text(item.uploader + if (item.duration > 0) " · ${playbackTime(item.duration * 1000)}" else "",
                                                style = MaterialTheme.typography.bodySmall)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
