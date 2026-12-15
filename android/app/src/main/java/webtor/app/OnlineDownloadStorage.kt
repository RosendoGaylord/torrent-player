package webtor.app

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.OpenableColumns
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import kotlinx.coroutines.ensureActive
import kotlin.coroutines.coroutineContext

/** A receipt is stored before copying, and committed before private data is removed.
 * Only the exact URI created by this app is eligible for deletion. */
internal data class PublishedDownload(val uri: String, val name: String, val bytes: Long,
    val complete: Boolean, val mediaStore: Boolean) {
    companion object {
        fun read(dir: File): PublishedDownload? = try {
            DataInputStream(File(dir, "published").inputStream()).use { input ->
                require(input.readInt() == 1)
                val value = PublishedDownload(input.readUTF(), input.readUTF(), input.readLong(),
                    input.readBoolean(), input.readBoolean())
                require(value.uri.startsWith("content://") && value.bytes > 0 && input.read() == -1)
                value
            }
        } catch (_: Exception) { null }
    }
    fun write(dir: File) {
        val temp = File(dir, "published.tmp")
        FileOutputStream(temp).use { file ->
            val out = DataOutputStream(file)
            out.writeInt(1); out.writeUTF(uri); out.writeUTF(name); out.writeLong(bytes)
            out.writeBoolean(complete); out.writeBoolean(mediaStore); out.flush(); file.fd.sync()
        }
        Files.move(temp.toPath(), File(dir, "published").toPath(),
            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
    }
}

internal object OnlineDownloadStorage {
    private fun prefs(context: Context) = context.getSharedPreferences("online_download_location", Context.MODE_PRIVATE)
    fun folder(context: Context): Uri? = prefs(context).getString("tree", null)?.let(Uri::parse)
    fun location(context: Context): String = folder(context)?.let {
        runCatching { DocumentsContract.getTreeDocumentId(it).substringAfter(':') }.getOrDefault("Selected folder")
    } ?: if (Build.VERSION.SDK_INT >= 29) "Download/CineTor" else "Choose a folder"
    fun setFolder(context: Context, uri: Uri?) {
        if (uri != null) {
            require(uri.scheme == "content" && DocumentsContract.isTreeUri(uri))
            context.contentResolver.takePersistableUriPermission(uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        check(prefs(context).edit().putString("tree", uri?.toString()).commit())
    }
    fun fileName(title: String, extension: String, id: String): String {
        val base = title.map { if (it.isLetterOrDigit() || it in " -_.") it else '_' }
            .joinToString("").trim(' ', '.').take(100).ifBlank { "CineTor media" }
        return "$base-${id.take(8)}.$extension"
    }
    fun receipt(context: Context, job: OnlineDownloadJob): PublishedDownload? =
        PublishedDownload.read(OnlineDownloadRuntime.jobs(context).directory(job.id))?.takeIf { it.complete }
    private fun size(context: Context, uri: Uri): Long? =
        context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use {
            if (it.moveToFirst() && !it.isNull(0)) it.getLong(0) else null
        }
    private fun deleteExact(context: Context, receipt: PublishedDownload) {
        val uri = Uri.parse(receipt.uri)
        val resolver = context.contentResolver
        if (receipt.complete) {
            val currentSize = size(context, uri)
            if (currentSize != null && currentSize != receipt.bytes)
                throw IOException("Saved file has changed; refusing automatic deletion")
        }
        val deleted = if (receipt.mediaStore) resolver.delete(uri, null, null) > 0
            else DocumentsContract.deleteDocument(resolver, uri)
        if (!deleted) {
            // Do not interpret a revoked grant/provider error as permission to lose the record.
            val exists = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { it.moveToFirst() } ?: throw IOException("Cannot check saved file")
            if (exists) throw IOException("Could not delete saved file")
        }
    }

    /** Called under OnlineDownloadRuntime.storageLock, on IO. Existing READY files
     * from older builds are exported only on explicit Save, since old SAF copies
     * have no recorded URI and must not be silently duplicated. */
    suspend fun publish(context: Context, job: OnlineDownloadJob): PublishedDownload {
        val jobs = OnlineDownloadRuntime.jobs(context)
        require(jobs.list().any { it.id == job.id && it.state == DownloadJobState.READY })
        val dir = jobs.directory(job.id)
        val prior = PublishedDownload.read(dir)
        if (prior == null && File(dir, "published").exists()) throw IOException("Invalid publication receipt; private file retained")
        val source = File(dir, "media." + job.choice.primary.format.extension)
        if (prior?.complete == true) {
            // A crash may have occurred after committing the receipt but before cleanup.
            if (source.isFile) {
                if (!identical(context, Uri.parse(prior.uri), source))
                    throw IOException("Saved file changed; private original retained")
                cleanupPrivate(dir, source)
            }
            File(dir, "auto-save").delete()
            return prior
        }
        if (!source.isFile || source.length() <= 0) throw IOException("Completed file unavailable")
        val resolver = context.contentResolver
        val tree = folder(context)
        val name = fileName(job.title, job.choice.primary.format.extension, job.id)
        val record = prior ?: run {
            val media = tree == null && Build.VERSION.SDK_INT >= 29
            val uri = if (media) {
                val values = ContentValues().apply {
                    put(MediaStore.MediaColumns.DISPLAY_NAME, name)
                    put(MediaStore.MediaColumns.MIME_TYPE, job.choice.primary.mimeType())
                    put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/CineTor/")
                    put(MediaStore.MediaColumns.IS_PENDING, 1)
                }
                resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            } else {
                if (tree == null) throw IOException("Choose a download folder in settings")
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
                DocumentsContract.createDocument(resolver, parent, job.choice.primary.mimeType(), name)
            } ?: throw IOException("Could not create saved file")
            val created = PublishedDownload(uri.toString(), name, source.length(), false, media)
            try { created.write(dir) } catch (e: Exception) {
                runCatching { deleteExact(context, created) }; throw e
            }
            created
        }
        require(record.bytes == source.length())
        val uri = Uri.parse(record.uri)
        // A previous process may have completed the public copy before recording it.
        // Always compare the exact bytes before treating it as committed.
        try {
            val alreadyCopied = size(context, uri) == record.bytes && identical(context, uri, source)
            if (!alreadyCopied) {
                resolver.openOutputStream(uri, "wt")?.use { out ->
                    source.inputStream().use { input ->
                        val buffer = ByteArray(256 * 1024)
                        while (true) {
                            coroutineContext.ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            out.write(buffer, 0, n)
                        }
                        out.flush()
                    }
                } ?: throw IOException("Cannot write destination")
                if (!identical(context, uri, source)) throw IOException("Saved file verification failed")
            }
            if (record.mediaStore && Build.VERSION.SDK_INT >= 29) {
                if (resolver.update(uri, ContentValues().apply {
                    put(MediaStore.MediaColumns.IS_PENDING, 0)
                }, null, null) != 1) throw IOException("Could not publish file")
            }
            val complete = record.copy(complete = true)
            complete.write(dir)
            // Public copy is verified and the receipt is durable. Avoid duplicate storage.
            cleanupPrivate(dir, source)
            File(dir, "auto-save").delete()
            return complete
        } catch (e: Exception) {
            // Keep the private output and the receipt for an explicit retry.
            // No deletion of a possibly completed public copy on a metadata failure.
            throw e
        }
    }

    private fun cleanupPrivate(dir: File, source: File) {
        source.delete()
        dir.listFiles()?.filter { it.name.startsWith("track-") || it.name == "assembly.part" }
            ?.forEach { it.deleteRecursively() }
    }
    private suspend fun identical(context: Context, uri: Uri, source: File): Boolean {
        val input = context.contentResolver.openInputStream(uri) ?: return false
        return input.use { a -> source.inputStream().use { b ->
            val x = ByteArray(64 * 1024); val y = ByteArray(64 * 1024)
            var equal = true
            while (equal) {
                coroutineContext.ensureActive()
                val n = b.read(y)
                if (n < 0) { equal = a.read() == -1; break }
                var offset = 0
                while (offset < n) {
                    val read = a.read(x, offset, n - offset)
                    if (read <= 0) { equal = false; break }
                    offset += read
                }
                // Full blocks use the runtime's optimized array equality; a partial
                // final block still compares exactly the bytes read, never stale tails.
                if (equal) {
                    if (n == x.size) equal = x.contentEquals(y)
                    else for (i in 0 until n) if (x[i] != y[i]) { equal = false; break }
                }
            }
            equal
        } }
    }
    fun playbackUri(context: Context, job: OnlineDownloadJob): Uri =
        receipt(context, job)?.let { Uri.parse(it.uri) } ?: Uri.Builder().scheme("content")
            .authority(context.packageName + ".onlinefiles").appendPath(job.id).build()
    suspend fun remove(context: Context, job: OnlineDownloadJob, deleteFile: Boolean) {
        val jobs = OnlineDownloadRuntime.jobs(context)
        val actual = jobs.list().firstOrNull { it.id == job.id } ?: return
        require(actual.state != DownloadJobState.RUNNING)
        val dir = jobs.directory(job.id)
        if (actual.state == DownloadJobState.READY && !deleteFile) publish(context, actual)
        if (deleteFile) {
            val receipt = PublishedDownload.read(dir)
            if (receipt == null && File(dir, "published").exists()) throw IOException("Invalid publication receipt")
            receipt?.let { deleteExact(context, it) }
        }
        check(jobs.remove(job.id))
    }
    fun openLocation(context: Context, receipt: PublishedDownload) {
        val uri = Uri.parse(receipt.uri)
        if (!receipt.mediaStore && DocumentsContract.isTreeUri(uri)) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(uri, DocumentsContract.getTreeDocumentId(uri))
            if (runCatching { context.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(parent,
                    DocumentsContract.Document.MIME_TYPE_DIR).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) }.isSuccess) return
        }
        // Not every file manager accepts a folder URI. Use the system Downloads view.
        context.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS))
    }
    fun rename(context: Context, job: OnlineDownloadJob, title: String) {
        val dir = OnlineDownloadRuntime.jobs(context).directory(job.id)
        val old = PublishedDownload.read(dir)?.takeIf { it.complete } ?: throw IOException("Save file first")
        val name = fileName(title, job.choice.primary.format.extension, job.id)
        val uri = Uri.parse(old.uri)
        val resolver = context.contentResolver
        val renamed = if (old.mediaStore) {
            if (resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.DISPLAY_NAME, name) }, null, null) != 1)
                throw IOException("Rename failed")
            uri
        } else DocumentsContract.renameDocument(resolver, uri, name) ?: throw IOException("Rename failed")
        old.copy(uri = renamed.toString(), name = name).write(dir)
    }
}
