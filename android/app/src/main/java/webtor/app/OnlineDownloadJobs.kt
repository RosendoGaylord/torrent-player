package webtor.app

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID

/** Durable bytes, not a promise that a refreshed server URL can resume. */
internal data class OnlineDownloadSavedProgress(val bytes: Long, val total: Long?)

internal enum class DownloadJobState { QUEUED, RUNNING, PAUSED, FAILED, READY }
internal data class OnlineDownloadJob(val id: String, val page: String, val title: String,
    val choice: DownloadChoice, val state: DownloadJobState = DownloadJobState.QUEUED)

/** Single process owner, immutable job identity, atomic metadata. READY means private output only. */
internal class OnlineDownloadJobs(private val root: File) {
    private val metadata = File(root, "jobs")
    private val pending = File(root, "jobs.tmp")
    private val jobs: MutableList<OnlineDownloadJob>
    init {
        require(root.isDirectory || root.mkdirs())
        jobs = read().toMutableList()
        // A process death does not authorize unattended background restarts.
        val recovered = jobs.map { if (it.state == DownloadJobState.RUNNING) it.copy(state = DownloadJobState.PAUSED) else it }
        if (recovered != jobs) save(recovered)
    }
    @Synchronized fun list(): List<OnlineDownloadJob> = jobs.toList()
    @Synchronized fun add(page: String, title: String, choice: DownloadChoice): OnlineDownloadJob {
        require(OnlineService.fromPage(page) != null && page.length <= 4096)
        require(jobs.size < 200 && validChoice(choice))
        val job = OnlineDownloadJob(UUID.randomUUID().toString(), page, title.take(500), choice)
        save(jobs + job)
        return job
    }
    @Synchronized fun claim(capacity: Int = 1, draining: Set<String> = emptySet()): OnlineDownloadJob? {
        require(capacity in DownloadConcurrency.choices)
        if (jobs.count { it.state == DownloadJobState.RUNNING } >= capacity) return null
        val next = jobs.firstOrNull { it.state == DownloadJobState.QUEUED && it.id !in draining } ?: return null
        return transition(next.id, DownloadJobState.RUNNING)
    }
    @Synchronized fun change(id: String, state: DownloadJobState): OnlineDownloadJob? {
        // Only claim() can admit a new transfer after checking session capacity.
        if (state == DownloadJobState.RUNNING) return null
        return transition(id, state)
    }
    private fun transition(id: String, state: DownloadJobState): OnlineDownloadJob? {
        val old = jobs.firstOrNull { it.id == id } ?: return null
        val allowed = when (old.state) {
            DownloadJobState.QUEUED -> setOf(DownloadJobState.RUNNING, DownloadJobState.PAUSED)
            DownloadJobState.RUNNING -> setOf(DownloadJobState.PAUSED, DownloadJobState.FAILED, DownloadJobState.READY)
            DownloadJobState.PAUSED, DownloadJobState.FAILED -> setOf(DownloadJobState.QUEUED)
            DownloadJobState.READY -> emptySet()
        }
        if (state !in allowed || (state == DownloadJobState.RUNNING && jobs.count { it.state == state } >= DownloadConcurrency.MAX)) return null
        val updated = old.copy(state = state)
        save(jobs.map { if (it.id == id) updated else it })
        return updated
    }
    @Synchronized fun directory(id: String): File {
        require(jobs.any { it.id == id })
        return File(root, id).also { require(it.isDirectory || it.mkdirs()) }
    }
    @Synchronized fun savedProgress(id: String): OnlineDownloadSavedProgress? {
        val job = jobs.firstOrNull { it.id == id } ?: return null
        val dir = File(root, id)
        if (job.state == DownloadJobState.READY) {
            PublishedDownload.read(dir)?.takeIf { it.complete }?.let {
                return OnlineDownloadSavedProgress(it.bytes, it.bytes)
            }
            val output = File(dir, "media." + job.choice.primary.format.extension)
            val size = output.length()
            return if (output.isFile && size > 0) OnlineDownloadSavedProgress(size, size) else null
        }
        val count = if (job.choice.secondary == null) 1 else 2
        val checkpoints = (0 until count).map { index ->
            val trackDir = File(dir, "track-$index")
            if (trackDir.isDirectory) DownloadCheckpointStore(trackDir).read() else null
        }
        if (checkpoints.all { it == null }) return null
        val bytes = checkpoints.sumOf { it?.savedBytes ?: 0L }
        val total = if (checkpoints.all { it != null && it.total > 0 })
            checkpoints.sumOf { requireNotNull(it).total } else null
        return OnlineDownloadSavedProgress(bytes, total)
    }

    @Synchronized fun remove(id: String): Boolean {
        val job = jobs.firstOrNull { it.id == id } ?: return false
        if (job.state == DownloadJobState.RUNNING) return false
        // Commit removal before cleanup; a crash can leave an orphan, never a wrong job.
        save(jobs.filterNot { it.id == id })
        File(root, id).deleteRecursively()
        return true
    }
    private fun validChoice(choice: DownloadChoice): Boolean {
        val p = choice.primary
        val s = choice.secondary
        fun valid(k: DownloadTrackKey) = listOf(k.id, k.codec, k.audioId, k.language, k.audioType).all { it.length <= 512 } &&
            k.height >= 0 && k.fps >= 0 && k.bitrate >= 0
        if (!valid(p) || (s != null && !valid(s))) return false
        val videoFormat = p.format in setOf(DownloadFormat.MP4, DownloadFormat.WEBM)
        return when (p.kind) {
            DownloadTrackKind.MUXED -> videoFormat && s == null
            DownloadTrackKind.AUDIO -> !videoFormat && s == null
            DownloadTrackKind.VIDEO -> s?.kind == DownloadTrackKind.AUDIO &&
                ((p.format == DownloadFormat.MP4 && s.format == DownloadFormat.M4A) ||
                    (p.format == DownloadFormat.WEBM && s.format == DownloadFormat.WEBM_AUDIO))
        }
    }
    private fun DataOutputStream.key(k: DownloadTrackKey) {
        writeUTF(k.id); writeUTF(k.kind.name); writeUTF(k.format.name); writeUTF(k.codec)
        writeInt(k.height); writeInt(k.fps); writeInt(k.bitrate)
        writeUTF(k.audioId); writeUTF(k.language); writeUTF(k.audioType)
    }
    private fun DataInputStream.key() = DownloadTrackKey(readUTF(), DownloadTrackKind.valueOf(readUTF()),
        DownloadFormat.valueOf(readUTF()), readUTF(), readInt(), readInt(), readInt(), readUTF(), readUTF(), readUTF())
    private fun read(): List<OnlineDownloadJob> {
        if (!metadata.exists()) return emptyList()
        if (metadata.length() > 4_000_000) throw IOException("Download queue too large")
        return DataInputStream(FileInputStream(metadata)).use { input ->
            require(input.readInt() == 1)
            val count = input.readInt(); require(count in 0..200)
            val loaded = List(count) {
                val id = input.readUTF(); require(UUID.fromString(id).toString() == id)
                val page = input.readUTF(); val title = input.readUTF()
                require(OnlineService.fromPage(page) != null && page.length <= 4096 && title.length <= 500)
                val choice = DownloadChoice(input.key(), if (input.readBoolean()) input.key() else null)
                require(validChoice(choice))
                OnlineDownloadJob(id, page, title, choice, DownloadJobState.valueOf(input.readUTF()))
            }
            require(input.read() == -1 && loaded.map { it.id }.distinct().size == count)
            loaded
        }
    }
    private fun save(values: List<OnlineDownloadJob>) {
        FileOutputStream(pending).use { file ->
            val out = DataOutputStream(file)
            out.writeInt(1); out.writeInt(values.size)
            for (j in values) {
                out.writeUTF(j.id); out.writeUTF(j.page); out.writeUTF(j.title); out.key(j.choice.primary)
                out.writeBoolean(j.choice.secondary != null); j.choice.secondary?.let { out.key(it) }
                out.writeUTF(j.state.name)
            }
            out.flush(); file.fd.sync()
        }
        Files.move(pending.toPath(), metadata.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        jobs.clear(); jobs.addAll(values)
    }
}
