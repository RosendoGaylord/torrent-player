package webtor.app

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.zip.ZipFile

class CineTorUpdateFileProvider : FileProvider()

internal object CineTorUpdater {
    private const val REPO = StableUpdate.REPO
    private const val BRANCH = "karmugilen/rust-engine"
    private const val API = "https://api.github.com/repos/$REPO"
    const val TOKEN_PAGE = "https://github.com/settings/personal-access-tokens/new"
    const val ACTIONS_PAGE = "https://github.com/$REPO/actions"
    private const val CERT = "0937e8cfe23db56d24e0133d710a53478d057eb4a41a38191a987f13cb8f3eb4"
    private const val MAX_APK = StableUpdate.MAX_BYTES
    const val DEVELOPER = "developer_channel"
    fun lastCheck(developer: Boolean) = if (developer) "last_check" else "last_stable_check"
    private val artifactName = Regex("android-signed-v([0-9]+)")

    data class Candidate(val version: Long, val artifactId: Long, val runId: Long,
        val bytes: Long, val digest: String, val commit: String, val stable: Boolean = false) {
        val browserUrl get() = if (stable) "https://github.com/$REPO/releases/tag/v$version" else "https://github.com/$REPO/actions/runs/$runId/artifacts/$artifactId"
    }
    data class Ready(val file: File, val version: Long)
    fun prefs(context: Context) = context.getSharedPreferences("cinetor_updates", Context.MODE_PRIVATE)
    fun installedVersion() = BuildConfig.VERSION_CODE.toLong()

    private fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun hash(bytes: ByteArray) = hex(MessageDigest.getInstance("SHA-256").digest(bytes))
    private fun hash(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return hex(md.digest())
    }

    @Suppress("DEPRECATION")
    private fun flags() = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES

    @Suppress("DEPRECATION")
    private fun certificate(info: PackageInfo): String? {
        val signatures = if (Build.VERSION.SDK_INT >= 28) info.signingInfo?.apkContentsSigners else info.signatures
        return signatures?.singleOrNull()?.let { hash(it.toByteArray()) }
    }

    @Suppress("DEPRECATION")
    fun supported(context: Context): Boolean = runCatching {
        context.packageName == "webtor.app" &&
            certificate(context.packageManager.getPackageInfo(context.packageName, flags())) == CERT
    }.getOrDefault(false)

    @Suppress("DEPRECATION")
    private fun validate(context: Context, apk: File, expectedVersion: Long? = null): Long {
        require(supported(context)) { "This installation does not use the CineTor release certificate." }
        val info = context.packageManager.getPackageArchiveInfo(apk.absolutePath, flags())
            ?: throw IOException("Invalid APK.")
        val version = if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else info.versionCode.toLong()
        require(info.packageName == context.packageName && certificate(info) == CERT) { "APK package or signing certificate does not match." }
        require(version > installedVersion()) { "This APK is not newer than the installed version." }
        require(expectedVersion == null || expectedVersion == version) { "APK version does not match the update." }
        return version
    }

    private fun connection(url: URL, token: String? = null): HttpURLConnection {
        require(url.protocol == "https" && url.userInfo == null) { "Invalid update URL." }
        return AppDns.open(url).apply {
            instanceFollowRedirects = false
            connectTimeout = 12000
            readTimeout = 20000
            setRequestProperty("User-Agent", "CineTor-UpdateManager")
            if (url.host == "api.github.com") {
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
                if (!token.isNullOrBlank()) setRequestProperty("Authorization", "Bearer $token")
            }
        }
    }

    private fun copyBounded(input: InputStream, output: OutputStream, max: Long, progress: (Long) -> Unit = {}) {
        var total = 0L
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            total += n
            require(total <= max) { "Update exceeds the permitted file size." }
            output.write(buf, 0, n)
            progress(total)
        }
    }
    private fun readBounded(input: InputStream, max: Long): String =
        ByteArrayOutputStream().use { out -> copyBounded(input, out, max); out.toString("UTF-8") }

    private fun stableRelease(): Candidate? {
        val conn = connection(URL("$API/releases/latest"))
        try {
            if (conn.responseCode != 200) throw IOException("GitHub release check failed (HTTP ${conn.responseCode}).")
            val release = JSONObject(conn.inputStream.use { readBounded(it, 1024L * 1024) })
            val version = StableUpdate.newer(release.getString("tag_name"), installedVersion(),
                release.getBoolean("draft"), release.getBoolean("prerelease")) ?: return null
            val assets = release.getJSONArray("assets")
            val apk = StableUpdate.select(version, (0 until assets.length()).map { i ->
                val item = assets.getJSONObject(i)
                StableUpdate.Asset(item.optString("name"), item.optLong("size"),
                    item.optString("digest"), item.optString("browser_download_url"))
            }) ?: throw IOException("GitHub release is missing a unique APK with a SHA-256 digest.")
            return Candidate(version, 0, 0, apk.bytes, apk.digest, "", stable = true)
        } finally { conn.disconnect() }
    }

    suspend fun latest(developer: Boolean): Candidate? = withContext(Dispatchers.IO) {
        if (!developer) return@withContext stableRelease()
        val conn = connection(URL("$API/actions/artifacts?per_page=100"))
        try {
            if (conn.responseCode != 200) throw IOException("GitHub update check failed (HTTP ${conn.responseCode}).")
            val data = JSONObject(conn.inputStream.use { readBounded(it, 2L * 1024 * 1024) })
            val artifacts = data.optJSONArray("artifacts") ?: throw IOException("Invalid update response.")
            val candidates = buildList {
                for (i in 0 until artifacts.length()) {
                    val obj = artifacts.getJSONObject(i)
                    val version = artifactName.matchEntire(obj.optString("name"))?.groupValues?.get(1)?.toLongOrNull() ?: continue
                    val run = obj.optJSONObject("workflow_run") ?: continue
                    val id = obj.optLong("id")
                    val runId = run.optLong("id")
                    val size = obj.optLong("size_in_bytes")
                    if (run.optString("head_branch") != BRANCH || obj.optBoolean("expired") ||
                        version <= installedVersion() || id <= 0 || runId <= 0 || size !in 1L..MAX_APK) continue
                    add(Candidate(version, id, runId, size, obj.optString("digest"), run.optString("head_sha")))
                }
            }
            candidates.sortedWith(compareByDescending<Candidate> { it.version }.thenByDescending { it.artifactId }).firstOrNull { candidate ->
                // Artifact publication is the last signing step; additionally require a completed successful workflow.
                val status = connection(URL("$API/actions/runs/${candidate.runId}"))
                try {
                    if (status.responseCode != 200) return@firstOrNull false
                    val run = JSONObject(status.inputStream.use { readBounded(it, 1024L * 1024) })
                    run.optString("status") == "completed" && run.optString("conclusion") == "success" &&
                        run.optString("head_branch") == BRANCH &&
                        run.optString("head_sha") == candidate.commit &&
                        run.optString("path").substringBefore('@') == ".github/workflows/android-release.yml"
                } finally { status.disconnect() }
            }
        } finally { conn.disconnect() }
    }

    private fun directory(context: Context) = File(context.cacheDir, "cinetor_updates").apply {
        require(isDirectory || mkdirs()) { "Could not create update cache." }
    }

    // The token is sent ONLY to the GitHub API. Signed storage redirects are fetched without Authorization.
    private fun downloadArchive(candidate: Candidate, token: String, file: File, progress: (Long, Long) -> Unit) {
        require(token.isNotBlank()) { "A read-only GitHub token is required for direct artifact downloads." }
        val api = connection(URL("$API/actions/artifacts/${candidate.artifactId}/zip"), token)
        var location: URL
        try {
            val code = api.responseCode
            if (code != 302) throw IOException("GitHub download failed (HTTP $code). Check token access or artifact expiration.")
            location = URL(api.getHeaderField("Location") ?: throw IOException("Missing download redirect."))
        } finally { api.disconnect() }
        copyDownload(location, file, progress)
    }

    private fun copyDownload(start: URL, file: File, progress: (Long, Long) -> Unit, stable: Boolean = false) {
        var location = start
        repeat(4) {
            if (stable) require(StableUpdate.allowed(location)) { "Unexpected release host." }
            val conn = connection(location)
            try {
                when (val code = conn.responseCode) {
                    200 -> {
                        require(conn.contentLengthLong <= MAX_APK) { "Update is too large." }
                        val total = conn.contentLengthLong
                        var last = 0L
                        progress(0, total)
                        conn.inputStream.use { input -> file.outputStream().use { output ->
                            copyBounded(input, output, MAX_APK) { bytes ->
                                if (bytes - last >= 256 * 1024 || bytes == total) {
                                    last = bytes; progress(bytes, total)
                                }
                            }
                        } }
                        progress(file.length(), total)
                        return
                    }
                    301, 302, 303, 307, 308 -> location = URL(location, conn.getHeaderField("Location") ?: throw IOException("Missing download redirect."))
                    else -> throw IOException("Artifact storage download failed (HTTP $code).")
                }
            } finally { conn.disconnect() }
        }
        throw IOException("Too many update redirects.")
    }

    private fun prepare(context: Context, archive: File, candidate: Candidate?): Ready {
        if (candidate?.stable == true) {
            require(archive.length() == candidate.bytes && "sha256:" + hash(archive) == candidate.digest) {
                "Release APK size or SHA-256 mismatch."
            }
        } else if (candidate != null && candidate.digest.startsWith("sha256:")) {
            require(hash(archive).equals(candidate.digest.removePrefix("sha256:"), true)) { "Artifact SHA-256 mismatch." }
        }
        val temp = File.createTempFile("apk-", ".apk", directory(context))
        try {
            ZipFile(archive).use { zip ->
                // A raw APK is already a ZIP. A GitHub artifact contains the APK and checksum.
                if (zip.getEntry("AndroidManifest.xml") != null) {
                    require(candidate == null || candidate.stable) { "Expected a GitHub artifact archive." }
                    archive.inputStream().use { input -> temp.outputStream().use { copyBounded(input, it, MAX_APK) } }
                } else {
                    require(candidate?.stable != true) { "Expected a release APK." }
                    val entries = zip.entries().asSequence().filter { !it.isDirectory && Regex("CineTor-v[0-9]+[.]apk").matches(it.name) }.toList()
                    require(entries.size == 1) { "Expected one CineTor APK in the artifact." }
                    val entry = entries.single()
                    require(entry.size in 1L..MAX_APK) { "Invalid APK size." }
                    val sum = zip.getEntry("SHA256SUMS") ?: throw IOException("Missing SHA256SUMS.")
                    val checksum = zip.getInputStream(sum).use { readBounded(it, 4096) }.trim()
                    val match = Regex("([a-fA-F0-9]{64}) +[*]?(CineTor-v[0-9]+[.]apk)").matchEntire(checksum)
                        ?: throw IOException("Invalid APK checksum file.")
                    require(match.groupValues[2] == entry.name) { "Checksum filename mismatch." }
                    zip.getInputStream(entry).use { input -> temp.outputStream().use { copyBounded(input, it, MAX_APK) } }
                    require(hash(temp).equals(match.groupValues[1], true)) { "APK SHA-256 mismatch." }
                }
            }
            val version = validate(context, temp, candidate?.version)
            val target = File(directory(context), "CineTor-v$version.apk")
            require(temp.renameTo(target)) { "Could not save verified APK." }
            return Ready(target, version)
        } finally { temp.delete() }
    }

    suspend fun download(context: Context, candidate: Candidate, token: String, progress: (Long, Long) -> Unit = { _, _ -> }): Ready = withContext(Dispatchers.IO) {
        val archive = File.createTempFile("download-", ".zip", directory(context))
        try {
            if (candidate.stable) {
                copyDownload(URL(StableUpdate.url(candidate.version)), archive, progress, stable = true)
            } else downloadArchive(candidate, token, archive, progress)
            prepare(context, archive, candidate)
        } finally { archive.delete() }
    }

    suspend fun importFile(context: Context, uri: Uri): Ready = withContext(Dispatchers.IO) {
        val archive = File.createTempFile("import-", ".zip", directory(context))
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Could not open update file.")
            input.use { source -> archive.outputStream().use { copyBounded(source, it, MAX_APK) } }
            prepare(context, archive, null)
        } finally { archive.delete() }
    }

    suspend fun verifyReady(context: Context, ready: Ready) = withContext(Dispatchers.IO) {
        validate(context, ready.file, ready.version)
    }

    fun install(context: Context, ready: Ready): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", ready.file)
        context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        return true
    }
}

@Composable
internal fun CineTorUpdatePanel(modifier: Modifier = Modifier, initial: CineTorUpdater.Candidate? = null) {
    val context = LocalContext.current
    val uri = LocalUriHandler.current
    val prefs = remember { CineTorUpdater.prefs(context) }
    val scope = rememberCoroutineScope()
    val supported = remember { CineTorUpdater.supported(context) }
    var auto by remember { mutableStateOf(prefs.getBoolean("auto_check", true)) }
    var developer by remember { mutableStateOf(prefs.getBoolean(CineTorUpdater.DEVELOPER, false)) }
    var candidate by remember(initial) { mutableStateOf(initial?.takeIf { it.stable != developer }) }
    var ready by remember { mutableStateOf<CineTorUpdater.Ready?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("Check for a newer signed build.") }
    var token by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var rememberToken by remember { mutableStateOf(false) }
    var savedToken by remember { mutableStateOf(UpdateTokenStore.exists(context)) }
    val progressFlow = remember { kotlinx.coroutines.flow.MutableStateFlow<Pair<Long, Long>?>(null) }
    val downloadProgress by progressFlow.collectAsState()

    fun runTask(task: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { task() }
            catch (e: CancellationException) { throw e }
            catch (e: IllegalArgumentException) { message = e.message ?: "Update verification failed." }
            catch (e: Exception) { message = if (e is IOException && e.message?.startsWith("GitHub") == true) e.message!! else "Update operation failed. Check connectivity, file, or access and try again." }
            finally { busy = false; progressFlow.value = null }
        }
    }

    suspend fun fetchUpdate(next: CineTorUpdater.Candidate, access: String, rememberAccess: Boolean) {
        message = "Downloading and verifying signed APK…"
        ready = CineTorUpdater.download(context, next, access) { got, total -> progressFlow.value = got to total }
        val stored = if (rememberAccess) withContext(Dispatchers.IO) {
            runCatching { UpdateTokenStore.save(context, access) }.isSuccess
        } else true
        savedToken = UpdateTokenStore.exists(context)
        message = if (stored) "Verified APK ready to install."
            else "Verified APK ready. Could not save the token securely."
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { picked ->
        if (picked != null) runTask {
            message = "Verifying imported update…"
            ready = CineTorUpdater.importFile(context, picked)
            message = "Verified APK ready to install."
        }
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("CineTor v${CineTorUpdater.installedVersion()}", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text(if (developer) "Developer · signed CI builds" else "Stable · public releases · no token needed", style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!supported) {
            Text("This build is not signed with the CineTor personal release key. In-app installation is disabled.", color = MaterialTheme.colorScheme.error)
            return@Column
        }
        SettingsOutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            developer = !developer
            prefs.edit().putBoolean(CineTorUpdater.DEVELOPER, developer).apply()
            candidate = null
            ready = null
            showToken = false
            token = ""
            message = "Check for updates on the selected channel."
        }) { Text(if (developer) "Switch to Stable" else "Switch to Developer") }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Automatic update check")
                Text("Once a day when the app opens", style = MaterialTheme.typography.labelSmall)
            }
            SettingsSwitch(checked = auto, onCheckedChange = { auto = it; prefs.edit().putBoolean("auto_check", it).apply() })
        }
        SettingsOutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            runTask {
                message = "Checking GitHub…"
                candidate = CineTorUpdater.latest(developer)
                prefs.edit().putLong(CineTorUpdater.lastCheck(developer), System.currentTimeMillis()).apply()
                message = if (candidate == null) "No newer build on this channel." else "New signed build available."
            }
        }) { Text("Check for updates") }
        if (savedToken) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Read-only token saved on this device", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                SettingsTextButton(enabled = !busy, onClick = {
                    runTask {
                        withContext(Dispatchers.IO) { UpdateTokenStore.clear(context) }
                        savedToken = false
                        message = "Saved token removed."
                    }
                }) { Text("Forget") }
            }
        }
        candidate?.let { next ->
            Text("CineTor v${next.version}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(String.format(java.util.Locale.US, "%.1f MiB", next.bytes / 1048576.0) +
                if (next.stable) " · Stable APK" else " · CI artifact · ${next.commit.take(7)}",
                style = MaterialTheme.typography.bodySmall)
            SettingsButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                runTask {
                    if (next.stable) {
                        fetchUpdate(next, "", false)
                        return@runTask
                    }
                    val access = withContext(Dispatchers.IO) { UpdateTokenStore.read(context) }
                    if (access.isNullOrBlank()) { rememberToken = false; showToken = true }
                    else fetchUpdate(next, access, false)
                }
            }) { Text("Download verified update") }
            SettingsTextButton(enabled = !busy, onClick = { uri.openUri(next.browserUrl) }) { Text(if (next.stable) "Open release on GitHub" else "Open artifact on GitHub instead") }
        }
        SettingsOutlinedButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
            picker.launch(arrayOf("application/zip", "application/vnd.android.package-archive", "application/octet-stream"))
        }) { Text("Import downloaded APK or ZIP") }
        ready?.let { update ->
            SettingsButton(enabled = !busy, modifier = Modifier.fillMaxWidth(), onClick = {
                runTask {
                    CineTorUpdater.verifyReady(context, update)
                    message = if (CineTorUpdater.install(context, update)) "Confirm the Android installation prompt."
                    else "Allow installs from CineTor, then return and tap Install again."
                }
            }) { Text("Install CineTor v${update.version}") }
        }
        if (busy) {
            val current = downloadProgress
            if (current != null && current.second > 0) {
                val fraction = (current.first.toDouble() / current.second).coerceIn(0.0, 1.0)
                GlassProgress(fraction.toFloat(), modifier = Modifier.fillMaxWidth())
                Text("${(fraction * 100).toInt()}% · ${String.format(java.util.Locale.US, "%.1f / %.1f MiB", current.first / 1048576.0, current.second / 1048576.0)}",
                    style = MaterialTheme.typography.bodySmall)
            } else {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                current?.let { Text(String.format(java.util.Locale.US, "%.1f MiB downloaded", it.first / 1048576.0)) }
            }
        }
        Text(message, style = MaterialTheme.typography.bodySmall)
        Text(if (developer) "CI artifacts expire after 14 days. Android asks you to approve installation."
            else "Android asks you to approve installation. Switching channels never downgrades the app.",
            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (showToken) {
            AlertDialog(onDismissRequest = { showToken = false; token = "" },
                title = { Text("GitHub read-only access") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Use a fine-grained token restricted to torrent-player with Actions: Read-only. Save it locally only if you choose. Never use your signing password or a write-access token.",
                            style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = token, onValueChange = { token = it },
                            label = { Text("Read-only GitHub token") }, singleLine = true,
                            visualTransformation = PasswordVisualTransformation())
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            SettingsCheckbox(checked = rememberToken, onCheckedChange = { rememberToken = it })
                            Text("Remember on this device (encrypted)", style = MaterialTheme.typography.bodySmall)
                        }
                        SettingsTextButton(onClick = { uri.openUri(CineTorUpdater.TOKEN_PAGE) }) { Text("Create a read-only token on GitHub") }
                    }
                },
                confirmButton = { SettingsTextButton(enabled = token.isNotBlank() && !busy, onClick = {
                    val access = token.trim()
                    val next = candidate
                    token = ""; showToken = false
                    val keep = rememberToken
                    if (next != null) runTask { fetchUpdate(next, access, keep) }
                }) { Text("Download") } },
                dismissButton = { SettingsTextButton(onClick = { token = ""; showToken = false }) { Text("Cancel") } })
        }
    }
}

@Composable
internal fun CineTorUpdateNotice(enabled: Boolean) {
    val context = LocalContext.current
    val prefs = remember { CineTorUpdater.prefs(context) }
    var candidate by remember { mutableStateOf<CineTorUpdater.Candidate?>(null) }
    var open by remember { mutableStateOf(false) }
    var developer by remember { mutableStateOf(prefs.getBoolean(CineTorUpdater.DEVELOPER, false)) }
    DisposableEffect(prefs) {
        val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { p, key ->
            if (key == CineTorUpdater.DEVELOPER) {
                candidate = null
                developer = p.getBoolean(CineTorUpdater.DEVELOPER, false)
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose { prefs.unregisterOnSharedPreferenceChangeListener(listener) }
    }
    LaunchedEffect(enabled, developer, open) {
        if (open) return@LaunchedEffect
        val developer = prefs.getBoolean(CineTorUpdater.DEVELOPER, false)
        if (!enabled || !prefs.getBoolean("auto_check", true) || !CineTorUpdater.supported(context)) return@LaunchedEffect
        val age = System.currentTimeMillis() - prefs.getLong(CineTorUpdater.lastCheck(developer), 0)
        if (age in 0 until 86_400_000L) return@LaunchedEffect
        try {
            candidate = CineTorUpdater.latest(developer)
            prefs.edit().putLong(CineTorUpdater.lastCheck(developer), System.currentTimeMillis()).apply()
        } catch (e: CancellationException) { throw e }
        catch (_: Exception) { /* Manual checks show failures; startup stays quiet. */ }
    }
    if (enabled && (open || candidate != null)) {
        if (!open) AlertDialog(
            onDismissRequest = { candidate = null },
            title = { Text("CineTor update available") },
            text = { Text("A newer signed build, v${candidate?.version}, is ready.") },
            confirmButton = { SettingsTextButton(onClick = { open = true }) { Text("View update") } },
            dismissButton = { SettingsTextButton(onClick = { candidate = null }) { Text("Later") } }
        ) else AlertDialog(
            onDismissRequest = { candidate = null; open = false },
            title = { Text("App updates") },
            text = { CineTorUpdatePanel(Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()), candidate) },
            confirmButton = { SettingsTextButton(onClick = { candidate = null; open = false }) { Text("Close") } }
        )
    }
}
