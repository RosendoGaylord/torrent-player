package webtor.app

import androidx.compose.foundation.BorderStroke

import androidx.compose.ui.text.AnnotatedString

import androidx.compose.material.icons.filled.Link

import androidx.compose.material.icons.filled.Edit

import androidx.compose.material.icons.filled.ContentCopy

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import webtor.app.R

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddSheet(
    magnet: String, engineReady: Boolean, error: String?, status: String? = null,
    connecting: Boolean = false, onMagnet: (String) -> Unit, onAdd: () -> Unit,
    onOpenFile: () -> Unit, onDismiss: () -> Unit, draft: PrepareDraft? = null,
    freeBytes: Long = 0, onToggle: ((Int) -> Unit)? = null,
    onSelectAll: (() -> Unit)? = null, onSelectNone: (() -> Unit)? = null,
    onSelectVideos: (() -> Unit)? = null,
    onDownload: (() -> Unit)? = null,
    onDirectPlay: (() -> Unit)? = null, directPlayDefault: Boolean = false,
    destination: String = "Downloads/Webtor",
    existingEntry: DownloadEntry? = null, onOpenExisting: (() -> Unit)? = null,
    sourceFileName: String? = null,
) {
    val busy = draft?.busy == true
    BackHandler(enabled = !busy, onBack = onDismiss)
    val torrent = draft?.torrent
    val ready = torrent?.ready == true
    val files = torrent?.files.orEmpty()
    val selection = draft?.selected.orEmpty()
    val selectedBytes = files.filter { it.index in selection }.sumOf { it.length }
    var query by rememberSaveable(draft?.engineId) { mutableStateOf("") }
    var videosOnly by rememberSaveable(draft?.engineId) { mutableStateOf(false) }
    val visibleFiles = remember(files, query, videosOnly) {
        files.filter { (!videosOnly || it.name.isVideoName()) && (query.isBlank() || it.path.contains(query.trim(), ignoreCase = true) || it.name.contains(query.trim(), ignoreCase = true)) }
    }
    val hasVideo = files.any { it.name.isVideoName() }
    val hiddenByVideosOnly = if (videosOnly) files.count { !it.name.isVideoName() } else 0
    val storageKnown = freeBytes >= 0
    val insufficientSpace = storageKnown && freeBytes < selectedBytes
    // Only a magnet can be saved before its file list arrives.
    val canAddPending = !ready && draft != null && isMagnetLink(draft.source.trim()) && !busy && existingEntry == null && onDownload != null && engineReady
    val canDownload = !busy && (ready && selection.isNotEmpty() && !insufficientSpace || canAddPending) && existingEntry == null && onDownload != null
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accentPurple = Color(0xFF8B5CF6)
    val glassBg = if (isDark) {
        Brush.verticalGradient(listOf(Color(0xFF251E3B).copy(alpha = 0.64f), Color(0xFF151024).copy(alpha = 0.56f)))
    } else {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.88f), Color(0xFFF4F0FF).copy(alpha = 0.78f)))
    }
    val glassBorder = if (isDark) {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.05f)))
    } else {
        Brush.linearGradient(listOf(Color.White.copy(alpha = 0.95f), accentPurple.copy(alpha = 0.20f)))
    }

    Scaffold(
        modifier = Modifier.imePadding(),
        containerColor = Color.Transparent,
        topBar = {
            TopAppBar(
                title = { Text("Add download", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) },
                actions = {
                    IconButton(onClick = onDismiss, enabled = !busy) {
                        Icon(Icons.Default.Close, contentDescription = "Close")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = Color.Transparent,
                    titleContentColor = MaterialTheme.colorScheme.onBackground,
                    actionIconContentColor = MaterialTheme.colorScheme.onBackground,
                ),
            )
        },
        bottomBar = {
            if (ready || existingEntry != null || canAddPending) {
                val barShape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(barShape)
                        .background(glassBg)
                        .border(1.dp, glassBorder, barShape),
                ) {
                    Column(
                        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("$destination · ${if (storageKnown) "${formatBytes(freeBytes)} free" else "Free space unavailable"}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        when {
                            existingEntry != null -> Text("This torrent is already in your library.", style = MaterialTheme.typography.bodyMedium)
                            insufficientSpace -> Text("Not enough storage to download ${formatBytes(selectedBytes)}.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                            selection.isEmpty() && ready -> Text("Select at least one file to continue.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            canAddPending -> Text("No peers yet. Save this magnet and keep trying in the background.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        if (existingEntry != null) {
                            AddSheetGlassButton(
                                text = "Open existing torrent",
                                enabled = !busy && onOpenExisting != null,
                                primaryGlow = true,
                                onClick = { onOpenExisting?.invoke() },
                            )
                        } else {
                            AddSheetGlassButton(
                                text = if (canAddPending) "Save and wait for peers" else "Save for offline (Download)",
                                enabled = canDownload,
                                primaryGlow = !ready,
                                onClick = { onDownload?.invoke() },
                            )
                        }
                    }
                }
            }
        },
    ) { insets ->
        LazyColumn(
            Modifier.fillMaxSize().padding(insets),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            if (!ready) {
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(glassBg)
                            .border(1.dp, glassBorder, RoundedCornerShape(20.dp))
                            .padding(14.dp),
                    ) {
                        SourceInput(magnet, engineReady, connecting && existingEntry == null, ready, busy, status, onMagnet, onAdd, onOpenFile, existingEntry != null, sourceFileName)
                    }
                }
            }
            (error ?: draft?.error)?.let { message -> item {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer), shape = RoundedCornerShape(16.dp)) {
                    Text(message, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onErrorContainer, style = MaterialTheme.typography.bodyMedium)
                }
            } }
            if (ready) {
                // 1. Poster banner / preview
                item { draft?.let { DraftVideoPreview(it) } }

                // 2. Torrent name + 3. Watch now (Direct Play) + 4. Filter pills + 5. Selected files summary
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            torrent?.name ?: "Choose files",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )

                        if (existingEntry == null) {
                            AddSheetGlassButton(
                                text = "Watch now (Direct Play)",
                                enabled = !busy && selection.isNotEmpty() && onDirectPlay != null,
                                primaryGlow = true,
                                showPlayIcon = true,
                                onClick = { onDirectPlay?.invoke() },
                            )
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            AddSheetGlassPill(
                                label = "Select all",
                                selected = false,
                                enabled = !busy,
                                onClick = { onSelectAll?.invoke() },
                            )
                            AddSheetGlassPill(
                                label = "Select none",
                                selected = false,
                                enabled = !busy,
                                onClick = { onSelectNone?.invoke() },
                            )
                            AddSheetGlassPill(
                                label = "Videos",
                                selected = false,
                                enabled = !busy && hasVideo,
                                onClick = { onSelectVideos?.invoke() },
                            )
                            AddSheetGlassPill(
                                label = "Videos only",
                                selected = videosOnly,
                                enabled = !busy,
                                onClick = { videosOnly = !videosOnly },
                            )
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                "${selection.size} of ${files.size} files selected · ${formatBytes(selectedBytes)}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Videos and matching subtitles start selected.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            if (hiddenByVideosOnly > 0) Text(
                                if (hiddenByVideosOnly == 1) "Videos only hides 1 file." else "Videos only hides $hiddenByVideosOnly files.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }

                // 6. Magnet link / torrent URL
                item {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(glassBg)
                            .border(1.dp, glassBorder, RoundedCornerShape(20.dp))
                            .padding(14.dp),
                    ) {
                        SourceInput(magnet, engineReady, connecting && existingEntry == null, ready, busy, status, onMagnet, onAdd, onOpenFile, existingEntry != null, sourceFileName)
                    }
                }

                // 7. Search files
                if (files.size >= 8 || query.isNotEmpty()) {
                    item {
                        val searchShape = RoundedCornerShape(50)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(searchShape)
                                .background(glassBg)
                                .border(1.dp, glassBorder, searchShape),
                        ) {
                            OutlinedTextField(
                                value = query,
                                onValueChange = { query = it },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("Search files") },
                                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Color.Transparent,
                                    unfocusedBorderColor = Color.Transparent,
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    cursorColor = accentPurple,
                                ),
                                trailingIcon = if (query.isNotEmpty()) ({
                                    IconButton(onClick = { query = "" }) {
                                        Icon(Icons.Default.Clear, contentDescription = "Clear search")
                                    }
                                }) else null,
                            )
                        }
                    }
                }

                // 8. File list
                if (visibleFiles.isEmpty()) item { Text("No files match your search or filter.", style = MaterialTheme.typography.bodyMedium) }
                items(visibleFiles, key = { it.index }) { file ->
                    val selected = file.index in selection
                    val rowShape = RoundedCornerShape(16.dp)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(rowShape)
                            .background(glassBg)
                            .border(
                                1.dp,
                                if (selected) Brush.linearGradient(
                                    listOf(
                                        accentPurple.copy(alpha = 0.65f),
                                        accentPurple.copy(alpha = 0.20f),
                                    ),
                                ) else glassBorder,
                                rowShape,
                            ),
                    ) {
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .toggleable(value = selected, enabled = !busy && onToggle != null, role = Role.Checkbox) { onToggle?.invoke(file.index) }
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = selected,
                                onCheckedChange = null,
                                enabled = !busy,
                                colors = CheckboxDefaults.colors(
                                    checkedColor = Color(0xFF8B5CF6),
                                    checkmarkColor = Color.White,
                                    uncheckedColor = Color(0xFF8B5CF6).copy(alpha = 0.65f),
                                ),
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(file.path.ifBlank { file.name }, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    "${fileKindLabel(file.name, file.path)} · ${formatBytes(file.length)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceInput(
    magnet: String, engineReady: Boolean, connecting: Boolean, ready: Boolean, busy: Boolean, status: String?,
    onMagnet: (String) -> Unit, onAdd: () -> Unit, onOpenFile: () -> Unit, alreadyAdded: Boolean = false,
    sourceFileName: String? = null,
) {
    val clipboard = LocalClipboardManager.current
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    var pastedSourceToHide by remember { mutableStateOf<String?>(null) }
    var pasteHint by remember { mutableStateOf<String?>(null) }
    fun hideInput() {
        keyboard?.hide()
        focusManager.clearFocus()
    }
    fun pasteFromClipboard() {
        val clipText = clipboard.getText()?.text?.trim().orEmpty()
        val link = extractTorrentLink(clipText)
        pasteHint = when {
            clipText.isEmpty() -> "The clipboard is empty. Copy a magnet link or a .torrent link first."
            link == null -> "The clipboard has no magnet link or .torrent link."
            else -> null
        }
        if (link != null) {
            hideInput()
            onMagnet(link)
        }
    }
    LaunchedEffect(pastedSourceToHide) {
        val pasted = pastedSourceToHide ?: return@LaunchedEffect
        // Let the IME finish its paste transaction before changing focus. Doing
        // this synchronously can close the keyboard before Paste is committed.
        delay(250)
        if (magnet == pasted) hideInput()
        pastedSourceToHide = null
    }
    val fromFile = sourceFileName != null && magnet.isEmpty()
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val purple = Color(0xFF8B5CF6)
    val accent = if (isDark) Color(0xFFC4B5FD)
        else Color(0xFF6D28D9)

    var editingLink by rememberSaveable { mutableStateOf(false) }
    var copied by remember(magnet) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(1800)
            copied = false
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!ready && !alreadyAdded && !fromFile) Text("Paste a magnet link or a link to a .torrent file, or open a .torrent file from your device.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (fromFile) {
            // A torrent opened from a file has no link to show; name the file instead.
            OutlinedCard(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.medium) {
                Row(
                    Modifier.fillMaxWidth().padding(start = 16.dp, top = 6.dp, bottom = 6.dp, end = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Torrent file", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(sourceFileName.orEmpty(), style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = { onMagnet("") }, enabled = !busy) {
                        Icon(Icons.Default.Clear, contentDescription = "Remove this torrent file")
                    }
                }
            }
        } else if (ready && magnet.isNotBlank() && !editingLink) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Default.Link,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(20.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Magnet link or torrent URL",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(
                        onClick = {
                            clipboard.setText(AnnotatedString(magnet))
                            copied = true
                        },
                        modifier = Modifier.size(40.dp),
                    ) {
                        Icon(
                            Icons.Default.ContentCopy,
                            contentDescription = "Copy complete torrent link",
                            tint = accent,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(purple.copy(alpha = 0.09f))
                        .border(
                            1.dp,
                            purple.copy(alpha = 0.18f),
                            RoundedCornerShape(12.dp),
                        )
                        .padding(12.dp),
                ) {
                    Text(
                        magnet,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isDark) Color(0xFFD8CFF0)
                            else Color(0xFF59476F),
                    )
                }

                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (copied) "Link copied" else "Torrent source",
                        style = MaterialTheme.typography.labelSmall,
                        color = accent,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = { editingLink = true },
                        enabled = !busy,
                    ) {
                        Icon(
                            Icons.Default.Edit,
                            contentDescription = null,
                            tint = accent,
                            modifier = Modifier.size(15.dp),
                        )
                        Spacer(Modifier.width(5.dp))
                        Text("Edit link", color = accent)
                    }
                }
            }
        } else OutlinedTextField(
            value = magnet,
            onValueChange = { value ->
                val fullLinkWasPasted = shouldHideKeyboardAfterPaste(magnet, value)
                pasteHint = null
                onMagnet(value)
                if (fullLinkWasPasted) pastedSourceToHide = value
            },
            enabled = !busy, modifier = Modifier.fillMaxWidth(),
            label = { Text("Magnet link or torrent URL") }, placeholder = { Text("magnet:?xt=urn:btih:… or btmh:…") },
            trailingIcon = {
                if (magnet.isNotEmpty()) {
                    IconButton(onClick = { onMagnet("") }, enabled = !busy) {
                        Icon(Icons.Default.Clear, contentDescription = "Clear link")
                    }
                } else {
                    IconButton(onClick = ::pasteFromClipboard, enabled = !busy) {
                        Icon(
                            painter = painterResource(R.drawable.ic_content_paste),
                            contentDescription = "Paste from clipboard",
                        )
                    }
                }
            },
            shape = RoundedCornerShape(16.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = purple,
                unfocusedBorderColor = purple.copy(alpha = 0.28f),
                focusedContainerColor = purple.copy(alpha = 0.05f),
                unfocusedContainerColor = purple.copy(alpha = 0.04f),
                cursorColor = purple,
            ),
            minLines = if (ready) 1 else 2,
            maxLines = 3,
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Done,
                autoCorrectEnabled = false,
            ),
            keyboardActions = KeyboardActions(onDone = {
                hideInput()
                if (engineReady && looksLikeTorrentSource(magnet) && !connecting && !busy) onAdd()
            }),
        )
        if (ready && editingLink && !fromFile) {
            TextButton(
                onClick = {
                    editingLink = false
                    hideInput()
                },
                modifier = Modifier.align(Alignment.End),
            ) {
                Text("Done", color = accent)
            }
        }
        pasteHint?.takeIf { magnet.isEmpty() }?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        if (!engineReady) Text("Starting download engine…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!alreadyAdded && (connecting || status != null && !ready)) Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (connecting) LinearProgressIndicator(
                modifier = Modifier.fillMaxWidth()
                    .height(5.dp)
                    .clip(RoundedCornerShape(50)),
                color = purple,
                trackColor = purple.copy(alpha = 0.15f),
            )
            Text(status ?: "Finding torrent metadata…", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        when {
            alreadyAdded || ready || fromFile -> Unit
            // Nothing entered yet: offer the two ways to bring a torrent in.
            magnet.isBlank() -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = ::pasteFromClipboard, enabled = !busy,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF7C3AED),
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) {
                    Icon(painterResource(R.drawable.ic_content_paste), contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Paste link", maxLines = 1)
                }
                OutlinedButton(
                    onClick = onOpenFile, enabled = engineReady && !busy,
                    shape = RoundedCornerShape(50),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = purple.copy(alpha = 0.09f),
                        contentColor = accent,
                    ),
                    border = BorderStroke(1.dp, purple.copy(alpha = 0.25f)),
                    modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                ) { Text("Open file", maxLines = 1) }
            }
            else -> {
                if (magnet.isNotBlank() && !looksLikeTorrentSource(magnet)) Text(
                    "This is not a magnet link or a link to a .torrent file.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error,
                )
                AddSheetGlassButton(
                    text = if (connecting) "Reading torrent…" else "Find files",
                    enabled = engineReady && looksLikeTorrentSource(magnet) && !connecting && !busy,
                    primaryGlow = true,
                    onClick = onAdd,
                )
                TextButton(onClick = onOpenFile, enabled = engineReady && !busy, modifier = Modifier.fillMaxWidth()) {
                    Text("Open a torrent file instead")
                }
            }
        }
    }
}

private fun fileKindLabel(name: String, path: String): String = when {
    name.isVideoName() || path.isVideoName() -> "Video"
    name.isSubtitleName() || path.isSubtitleName() -> "Subtitle"
    name.isAudioName() || path.isAudioName() -> "Audio"
    else -> "Other"
}


@Composable
private fun AddSheetGlassButton(
    text: String,
    enabled: Boolean,
    primaryGlow: Boolean,
    showPlayIcon: Boolean = false,
    onClick: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accentPurple = Color(0xFF8B5CF6)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.96f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "addSheetBtnScale",
    )
    val shape = RoundedCornerShape(50)
    val bgBrush = when {
        !enabled -> Brush.verticalGradient(
            listOf(
                Color(0xFF8B5CF6).copy(alpha = 0.13f),
                Color(0xFF8B5CF6).copy(alpha = 0.05f),
            ),
        )
        primaryGlow -> Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7)))
        isDark -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.07f)))
        else -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.94f), Color(0xFFF1EBFF).copy(alpha = 0.85f)))
    }
    val borderBrush = when {
        !enabled -> Brush.linearGradient(listOf(Color.Gray.copy(alpha = 0.2f), Color.Gray.copy(alpha = 0.1f)))
        primaryGlow -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.45f), Color(0xFFD8B4FE).copy(alpha = 0.35f)))
        isDark -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0.08f)))
        else -> Brush.linearGradient(listOf(Color.White, accentPurple.copy(alpha = 0.28f)))
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f)
        primaryGlow -> Color.White
        isDark -> Color(0xFFEDE9FE)
        else -> Color(0xFF2D2246)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 50.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (primaryGlow && enabled) {
                    Modifier.shadow(elevation = 14.dp, shape = shape, ambientColor = accentPurple, spotColor = accentPurple)
                } else Modifier
            )
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, borderBrush, shape)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 12.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (showPlayIcon) {
            Icon(Icons.Default.PlayArrow, contentDescription = null, tint = contentColor, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AddSheetGlassPill(
    label: String,
    selected: Boolean,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    val isDark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val accentPurple = Color(0xFF8B5CF6)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && enabled) 0.94f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "addSheetPillScale",
    )
    val shape = RoundedCornerShape(50)
    val bgBrush = when {
        selected -> Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFA855F7)))
        isDark -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.11f), Color.White.copy(alpha = 0.05f)))
        else -> Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.90f), Color(0xFFF3EEFF).copy(alpha = 0.76f)))
    }
    val borderBrush = when {
        selected -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.45f), Color(0xFFD8B4FE).copy(alpha = 0.35f)))
        isDark -> Brush.linearGradient(listOf(Color.White.copy(alpha = 0.20f), Color.White.copy(alpha = 0.06f)))
        else -> Brush.linearGradient(listOf(Color.White, accentPurple.copy(alpha = 0.24f)))
    }
    val contentColor = when {
        !enabled -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        selected -> Color.White
        isDark -> Color(0xFFE5DEFF)
        else -> Color(0xFF2D2246)
    }

    Box(
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(
                if (selected) {
                    Modifier.shadow(elevation = 10.dp, shape = shape, ambientColor = accentPurple, spotColor = accentPurple)
                } else Modifier
            )
            .clip(shape)
            .background(bgBrush)
            .border(1.dp, borderBrush, shape)
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = contentColor,
        )
    }
}
