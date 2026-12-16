package webtor.app

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Implementations must reject incompatible, encrypted or invalid media. */
internal fun interface OnlineDownloadAssembler {
    fun assemble(choice: DownloadChoice, inputs: List<File>, output: File, active: () -> Boolean)
}

internal fun downloadLinkExpired(url: String, nowSeconds: Long = System.currentTimeMillis() / 1000): Boolean {
    val query = runCatching { java.net.URI(url).rawQuery }.getOrNull() ?: return false
    val expires = query.split('&').singleOrNull { it.startsWith("expire=") }
        ?.substringAfter('=')?.toLongOrNull() ?: return false
    return expires in 1..nowSeconds
}

// Extractor exceptions may wrap DNS/socket errors. Never retry an HTTP denial,
// TLS failure, cancellation or an unclassified extractor error.
internal fun recoverableCatalogConnection(error: Exception): Boolean {
    var current: Throwable? = error
    var network = false
    repeat(8) {
        val cause = current ?: return network
        when (cause) {
            is kotlinx.coroutines.CancellationException, is DownloadPaused,
            is javax.net.ssl.SSLException, is DownloadHttpFailure, is java.net.ProtocolException,
            is java.security.GeneralSecurityException -> return false
            is java.net.UnknownHostException, is java.net.SocketException,
            is java.net.SocketTimeoutException, is java.io.EOFException -> network = true
        }
        current = cause.cause
    }
    return current == null && network
}

/** One claim at a time. All outputs remain private until a separate publisher commits them. */
internal class OnlineDownloadRunner(private val jobs: OnlineDownloadJobs,
    private val transport: DownloadTransport, private val assembler: OnlineDownloadAssembler,
    private val parallel: Boolean = false, private val diagnostic: (String, String) -> Unit = { _, _ -> }) {
    var networkReady: () -> Boolean = { true }
    var estimate: (String, Long) -> Unit = { _, _ -> }
    private data class RecentCatalog(val catalog: OnlineDownloadCatalog, val fetchedAt: Long)
    companion object {
        // Pauses and transient network failures only. Process-local and short-lived.
        private val pausedCatalogs = LinkedHashMap<String, RecentCatalog>()
        private const val MAX_PAUSED_CATALOGS = 8
        private const val MAX_CATALOG_AGE_NS = 120_000_000_000L
    }
    private fun takePausedCatalog(job: OnlineDownloadJob): RecentCatalog? = synchronized(pausedCatalogs) {
        val saved = pausedCatalogs.remove(job.id)
        saved?.takeIf { System.nanoTime() - it.fetchedAt in 0..MAX_CATALOG_AGE_NS &&
            it.catalog.page == job.page && it.catalog.resolve(job.choice)?.none { track -> downloadLinkExpired(track.url) } == true }
    }
    private fun rememberPausedCatalog(job: OnlineDownloadJob, catalog: RecentCatalog?) {
        if (catalog == null || System.nanoTime() - catalog.fetchedAt !in 0..MAX_CATALOG_AGE_NS) return
        synchronized(pausedCatalogs) {
            pausedCatalogs[job.id] = catalog
            while (pausedCatalogs.size > MAX_PAUSED_CATALOGS) pausedCatalogs.remove(pausedCatalogs.keys.first())
        }
    }
    fun readyFile(job: OnlineDownloadJob): File? {
        if (jobs.list().none { it.id == job.id && it.state == DownloadJobState.READY }) return null
        return File(jobs.directory(job.id), "media." + job.choice.primary.format.extension).takeIf { it.isFile && it.length() > 0 }
    }
    suspend fun runNext(maxBytes: Long, resolve: suspend (String) -> OnlineDownloadCatalog,
        active: () -> Boolean, progress: (String, Long, Long) -> Unit = { _, _, _ -> }): OnlineDownloadJob? {
        require(maxBytes > 0)
        if (!active()) return null
        val job = jobs.claim() ?: return null
        return runClaimed(job, maxBytes, resolve, active, progress)
    }

    suspend fun runClaimed(job: OnlineDownloadJob, maxBytes: Long,
        resolve: suspend (String) -> OnlineDownloadCatalog, active: () -> Boolean,
        progress: (String, Long, Long) -> Unit): OnlineDownloadJob {
        var cleanup: File? = null
        var recent: RecentCatalog? = null
        var stage = "prepare"
        var started = System.nanoTime()
        fun enter(next: String) {
            diagnostic(stage, "elapsedMs=" + (System.nanoTime() - started) / 1_000_000)
            stage = next; started = System.nanoTime()
        }
        fun checkActive() { if (!active()) throw DownloadPaused() }
        try {
            val dir = jobs.directory(job.id)
            val output = File(dir, "media." + job.choice.primary.format.extension)
            val staged = File(dir, "assembly.part")
            cleanup = staged
            checkActive()
            enter("catalog")
            val cached = takePausedCatalog(job)
            val resuming = cached == null && (jobs.savedProgress(job.id)?.bytes ?: 0L) > 0L
            diagnostic("catalog", "coldResume=$resuming cached=${cached != null}")
            suspend fun reconnect() {
                // The user's Resume action may precede Android's network callback.
                // Bounded, cancellable and subject to the normal Wi-Fi policy.
                for (tick in 0 until 20) {
                    checkActive()
                    if (networkReady()) return
                    if (tick == 0) diagnostic("catalog", "waitingForNetwork=true")
                    kotlinx.coroutines.delay(200)
                }
                checkActive()
            }
            suspend fun initialCatalog(): OnlineDownloadCatalog {
                if (!resuming) return resolve(job.page)
                reconnect()
                return try {
                    resolve(job.page)
                } catch (e: Exception) {
                    if (!recoverableCatalogConnection(e)) throw e
                    checkActive()
                    diagnostic("catalog", "retry=1 category=" + e.javaClass.simpleName)
                    repeat(5) { kotlinx.coroutines.delay(150); checkActive() }
                    reconnect()
                    resolve(job.page)
                }
            }
            val resolved = cached ?: RecentCatalog(initialCatalog(), System.nanoTime())
            recent = resolved
            val catalog = resolved.catalog
            if (catalog.page != job.page) throw IOException("Media identity changed")
            var tracks = catalog.resolve(job.choice) ?: throw IOException("Selected representation unavailable")
            // Extractor length is display-only. Never use it as a checkpoint or HTTP validator.
            if (tracks.all { it.lengthHint != null }) {
                val hint = tracks.sumOf { it.lengthHint ?: 0L }
                if (hint in 1..maxBytes) estimate(job.id, hint)
            }
            enter("transfer")
            var completed = 0L
            val knownTotals = tracks.indices.map { index ->
                val trackDir = File(dir, "track-$index")
                if (trackDir.isDirectory) DownloadCheckpointStore(trackDir).read()?.total?.takeIf { it > 0 } else null
            }.toMutableList()
            var refreshed = false
            suspend fun refresh(index: Int) {
                checkActive()
                val fresh = resolve(job.page)
                checkActive()
                if (fresh.page != job.page) throw IOException("Refreshed media identity changed")
                val replacement = fresh.resolve(job.choice) ?: throw IOException("Selected track missing after refresh")
                if (replacement.map { it.key } != tracks.map { it.key } ||
                    replacement[index].url == tracks[index].url || downloadLinkExpired(replacement[index].url))
                    throw IOException("No fresh matching track")
                tracks = replacement
                recent = RecentCatalog(fresh, System.nanoTime())
                refreshed = true
                diagnostic("transfer", "catalog=renewed track=$index")
            }
            val files = tracks.indices.map { index ->
                val track = tracks[index]
                checkActive()
                diagnostic("transfer", "track=$index kind=${track.key.kind} format=${track.key.format} height=${track.key.height}")
                val store = DownloadCheckpointStore(File(dir, "track-$index"))
                val available = maxBytes - completed
                if (available <= 0) throw IOException("Job size limit reached")
                fun transfer(url: String) = OnlineDownloadTransfer(transport, parallel) { diagnostic("transfer", it) }
                    .run(url, store, available, active) { n, total ->
                        knownTotals[index] = total.takeIf { it > 0 }
                        val combined = if (knownTotals.all { it != null }) knownTotals.sumOf { it ?: 0L } else -1L
                        progress(job.id, completed + n, combined)
                    }
                val file = try {
                    transfer(track.url)
                } catch (failure: DownloadHttpFailure) {
                    diagnostic("transfer", "track=$index http=" + failure.status)
                    // Only a demonstrably expired link qualifies. Never retry throttling.
                    if (refreshed || failure.status != 403 || !downloadLinkExpired(track.url)) throw failure
                    refresh(index)
                    transfer(tracks[index].url)
                }
                completed += file.length()
                file
            }
            checkActive()
            Files.deleteIfExists(staged.toPath())
            enter("assembly")
            assembler.assemble(job.choice, files, staged, active)
            enter("publish")
            checkActive()
            if (!staged.isFile || staged.length() !in 1..maxBytes) throw IOException("Invalid assembled media")
            FileOutputStream(staged, true).use { it.fd.sync() }
            Files.move(staged.toPath(), output.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            // The marker allows the UI to recover a save interrupted by process death.
            // Older READY jobs have no marker, so prior manual exports are not duplicated.
            FileOutputStream(File(dir, "auto-save")).use { it.fd.sync() }
            enter("ready")
            return jobs.change(job.id, DownloadJobState.READY) ?: throw IOException("Job state changed")
        } catch (e: kotlinx.coroutines.CancellationException) {
            rememberPausedCatalog(job, recent)
            jobs.change(job.id, DownloadJobState.PAUSED)
            throw e
        } catch (e: Exception) {
            diagnostic(stage, if (e is DownloadHttpFailure) "HTTP " + e.status else e.javaClass.simpleName)
            val paused = e is DownloadPaused || !active()
            // Keep the original resource identity available for a quick manual retry.
            // A refusal or identity error must get a new catalog instead.
            val interrupted = stage == "transfer" && (e is java.net.SocketException ||
                e is java.net.SocketTimeoutException || e is java.net.UnknownHostException || e is java.io.EOFException)
            if ((paused || interrupted) && e !is DownloadHttpFailure) rememberPausedCatalog(job, recent)
            return jobs.change(job.id, if (paused) DownloadJobState.PAUSED else DownloadJobState.FAILED)
                ?: throw e
        } finally {
            // Do not delete verified track inputs on a failed mux or interrupted transfer.
            runCatching { cleanup?.let { Files.deleteIfExists(it.toPath()) } }
        }
    }
}
