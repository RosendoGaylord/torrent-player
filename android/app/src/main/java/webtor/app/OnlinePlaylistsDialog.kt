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
    val playable = items.filter { OnlineService.fromPage(it.page) != null }
    val first = playable.firstOrNull() ?: return
    val session = OnlineQueueSessions.prepare(first, playable.drop(1), playlist = true)
    context.startActivity(Intent(context, OnlinePlaybackActivity::class.java)
        .putExtra("page", first.page).putExtra("title", first.title)
        .putExtra("queueSession", session).putExtra("playlistPlayback", true)
        .putExtra("maxHeight", maxHeight))
}

/** Local lists and favorites; no media downloads. */
@Composable
internal fun OnlinePlaylistsDialog(
    onDismiss: () -> Unit,
    saveItem: OnlineResult? = null,
    onPlay: (List<OnlineResult>) -> Unit = {},
) {
    val context = LocalContext.current
    val store = remember(context) { OnlinePlaylistStore.get(context) }
    val scope = rememberCoroutineScope()
    var lists by remember { mutableStateOf<List<SavedOnlinePlaylist>>(emptyList()) }
    var selected by remember { mutableStateOf<SavedOnlinePlaylist?>(null) }
    var entries by remember { mutableStateOf<List<SavedOnlineEntry>>(emptyList()) }
    var mode by remember { mutableStateOf("lists") }
    var name by remember { mutableStateOf("") }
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
    fun backToLists() {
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
                        val playable = entries.map { it.item }.filter { OnlineService.fromPage(it.page) != null }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(enabled = !busy && playable.isNotEmpty(), onClick = { onPlay(playable) }) { Text("Play all") }
                            OutlinedButton(enabled = !busy && playable.isNotEmpty(), onClick = { onPlay(playable.shuffled()) }) { Text("Shuffle") }
                        }
                        if (selected?.id != OnlinePlaylistPolicy.FAVORITES) Row {
                            TextButton(enabled = !busy, onClick = { name = selected?.name.orEmpty(); mode = "rename" }) { Text("Rename") }
                            TextButton(enabled = !busy, onClick = { mode = "delete" }) { Text("Delete") }
                        }
                        if (entries.isEmpty()) Text("Save videos from search or the player to this playlist.")
                        LazyColumn(Modifier.heightIn(max = height)) {
                            itemsIndexed(entries, key = { _, e -> e.id }) { index, entry ->
                                var menu by remember { mutableStateOf(false) }
                                val supported = OnlineService.fromPage(entry.item.page) != null
                                ListItem(headlineContent = { Text(entry.item.title, maxLines = 2, overflow = TextOverflow.Ellipsis) },
                                    supportingContent = { Text(if (supported) entry.item.uploader else "Provider no longer supported", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.clickable(enabled = !busy && supported) {
                                        onPlay(entries.drop(index).map { it.item }.filter { OnlineService.fromPage(it.page) != null })
                                    },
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
