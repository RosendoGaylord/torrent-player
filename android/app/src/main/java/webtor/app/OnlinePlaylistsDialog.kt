package webtor.app

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun playOnlinePlaylist(context: Context, items: List<OnlineResult>, maxHeight: Int) {
    val first = items.firstOrNull() ?: return
    val session = OnlineQueueSessions.prepare(first, items.drop(1), playlist = true)
    context.startActivity(Intent(context, OnlinePlaybackActivity::class.java)
        .putExtra("page", first.page).putExtra("title", first.title)
        .putExtra("queueSession", session).putExtra("playlistPlayback", true)
        .putExtra("maxHeight", maxHeight))
}

/** Local lists and remote metadata preview; no playback or media downloads during import. */
@Composable
internal fun OnlinePlaylistsDialog(
    onDismiss: () -> Unit,
    saveItem: OnlineResult? = null,
    initialImport: String? = null,
    onPlay: (List<OnlineResult>) -> Unit = {},
) {
    val context = LocalContext.current
    val store = remember(context) { OnlinePlaylistStore.get(context) }
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf<List<SavedOnlinePlaylist>>(emptyList()) }
    var selected by remember { mutableStateOf<SavedOnlinePlaylist?>(null) }
    var entries by remember { mutableStateOf<List<SavedOnlineEntry>>(emptyList()) }
    var mode by remember { mutableStateOf(if (initialImport != null) "import" else "lists") }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf(initialImport.orEmpty()) }
    var preview by remember { mutableStateOf<OnlinePlaylistPage?>(null) }
    var loaded by remember { mutableStateOf<List<OnlineResult>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    suspend fun refresh() {
        lists = store.lists()
        selected?.let { prior ->
            selected = lists.firstOrNull { it.id == prior.id }
            entries = selected?.let { store.entries(it.id) }.orEmpty()
        }
    }
    fun task(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try { block() }
            catch (e: CancellationException) { throw e }
            catch (e: IllegalArgumentException) { error = e.message?.takeIf { it == "Playlist limit reached" || it == "Playlist is full" } ?: "Invalid playlist data." }
            catch (_: LinkageError) { error = "Extractor is incompatible. Check for an update." }
            catch (_: Exception) { error = "Could not complete the playlist action. Check the link, connection or local storage." }
            finally { busy = false }
        }
    }
    fun saved() {
        Toast.makeText(context, "Saved to playlist", Toast.LENGTH_SHORT).show()
        onDismiss()
    }
    fun closePreview() {
        val token = preview?.continuation
        preview = null; loaded = emptyList()
        if (token != null) scope.launch { NewPipeMediaProvider.closePlaylist(token) }
    }
    fun backToLists() {
        closePreview()
        selected = null; entries = emptyList(); error = null
        mode = "lists"
    }
    LaunchedEffect(store) {
        task { refresh() }
    }
    val height = (LocalConfiguration.current.screenHeightDp - 180).coerceIn(110, 540).dp
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(when (mode) {
            "create" -> "New playlist"
            "rename" -> "Rename playlist"
            "delete" -> "Delete playlist?"
            "detail" -> selected?.name ?: "Playlist"
            "import" -> "Import public playlist"
            else -> if (saveItem != null) "Save to playlist" else "Playlists"
        }, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = height).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                when (mode) {
                    "lists" -> {
                        if (saveItem != null) Text(saveItem.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = !busy, onClick = { name = ""; mode = "create" }) { Text("New") }
                            if (saveItem == null) OutlinedButton(enabled = !busy, onClick = { mode = "import" }) { Text("Import") }
                        }
                        LazyColumn(Modifier.heightIn(max = height)) {
                            items(lists, key = { it.id }) { list ->
                                ListItem(headlineContent = { Text(list.name, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text("${list.count} items") },
                                    modifier = Modifier.clickable(enabled = !busy) {
                                        task {
                                            if (saveItem != null) {
                                                store.add(list.id, NewPipeMediaProvider.canonicalPlaylistItem(saveItem)); saved()
                                            } else {
                                                entries = store.entries(list.id); selected = list; mode = "detail"
                                            }
                                        }
                                    })
                            }
                        }
                    }
                    "create", "rename" -> {
                        OutlinedTextField(value = name, onValueChange = { name = it.take(200) },
                            label = { Text("Playlist name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                        Button(enabled = !busy && name.isNotBlank(), onClick = {
                            task {
                                if (mode == "rename") {
                                    store.rename(requireNotNull(selected).id, name); refresh(); mode = "detail"
                                } else if (saveItem != null) {
                                    store.create(name, listOf(NewPipeMediaProvider.canonicalPlaylistItem(saveItem))); saved()
                                } else {
                                    store.create(name); refresh(); mode = "lists"
                                }
                            }
                        }) { Text("Save") }
                    }
                    "delete" -> {
                        Text("Remove this saved playlist? The original online media and active queue are not deleted.")
                        Button(enabled = !busy, onClick = { task {
                            store.delete(requireNotNull(selected).id); backToLists(); refresh()
                        } }) { Text("Delete") }
                    }
                    "detail" -> {
                        Text("${entries.size} saved items", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && entries.isNotEmpty(), onClick = { onPlay(entries.map { it.item }) }) { Text("Play all") }
                            OutlinedButton(enabled = !busy && entries.isNotEmpty(), onClick = { onPlay(entries.map { it.item }.shuffled()) }) { Text("Shuffle") }
                        }
                        if (selected?.id != OnlinePlaylistPolicy.FAVORITES) Row {
                            TextButton(enabled = !busy, onClick = { name = selected?.name.orEmpty(); mode = "rename" }) { Text("Rename") }
                            TextButton(enabled = !busy, onClick = { mode = "delete" }) { Text("Delete") }
                        }
                        if (entries.isEmpty()) Text("Save videos from search or the player to this playlist.")
                        LazyColumn(Modifier.heightIn(max = height)) {
                            itemsIndexed(entries, key = { _, e -> e.id }) { index, entry ->
                                var menu by remember { mutableStateOf(false) }
                                ListItem(headlineContent = { Text(entry.item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text(entry.item.uploader, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.clickable(enabled = !busy) { onPlay(entries.drop(index).map { it.item }) },
                                    trailingContent = {
                                        Box {
                                            TextButton(enabled = !busy, onClick = { menu = true }) { Text("⋮") }
                                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                                DropdownMenuItem(text = { Text("Move up") }, enabled = index > 0, onClick = {
                                                    menu = false; task { store.move(requireNotNull(selected).id,entry.id,-1); refresh() }
                                                })
                                                DropdownMenuItem(text = { Text("Move down") }, enabled = index < entries.lastIndex, onClick = {
                                                    menu = false; task { store.move(requireNotNull(selected).id,entry.id,1); refresh() }
                                                })
                                                DropdownMenuItem(text = { Text("Remove") }, onClick = {
                                                    menu = false; task { store.remove(requireNotNull(selected).id,entry.id); refresh() }
                                                })
                                            }
                                        }
                                    })
                            }
                        }
                    }
                    "import" -> {
                        Text("YouTube and SoundCloud public playlists or Bandcamp albums. Save up to 500 loaded items.", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = url, onValueChange = { next ->
                            if (next != url) { closePreview(); url = next.take(4096) }
                        },
                            label = { Text("Playlist URL") }, singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth())
                        Button(enabled = !busy && url.isNotBlank(), onClick = {
                            task {
                                preview?.continuation?.let { NewPipeMediaProvider.closePlaylist(it) }
                                preview = null; loaded = emptyList()
                                val result = NewPipeMediaProvider.loadPlaylist(url.trim())
                                preview = result; loaded = result.items; name = result.title
                            }
                        }) { Text("Load preview") }
                        preview?.let { page ->
                            Text("${loaded.size} loaded" + (page.total?.let { " / $it reported" } ?: ""), style = MaterialTheme.typography.labelMedium)
                            if (loaded.isEmpty()) Text("No supported playable items found.")
                            OutlinedTextField(value = name, onValueChange = { name = it.take(200) }, label = { Text("Save as") },
                                enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth())
                            LazyColumn(Modifier.heightIn(max = minOf(height, 150.dp))) {
                                itemsIndexed(loaded) { _, item ->
                                    Text(item.title, Modifier.fillMaxWidth().padding(vertical = 5.dp), maxLines = 2,
                                        overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                if (page.continuation != null) TextButton(enabled = !busy, onClick = { task {
                                    val next = NewPipeMediaProvider.morePlaylist(requireNotNull(page.continuation))
                                    loaded = (loaded + next.items).take(OnlinePlaylistPolicy.MAX_ENTRIES); preview = next
                                } }) { Text("Load more") }
                                Button(enabled = !busy && loaded.isNotEmpty() && name.isNotBlank(), onClick = { task {
                                    store.create(name, loaded); backToLists(); refresh()
                                } }) { Text("Save ${loaded.size}") }
                            }
                            if (page.continuation != null || (page.total ?: 0) > loaded.size || loaded.size >= OnlinePlaylistPolicy.MAX_ENTRIES)
                                Text("Only loaded items will be saved. Limit: 500 per playlist.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        dismissButton = if (mode != "lists") {
            { TextButton(enabled = !busy, onClick = {
                if (mode == "rename" || mode == "delete") mode = "detail" else backToLists()
            }) { Text("Back") } }
        } else null)
}
