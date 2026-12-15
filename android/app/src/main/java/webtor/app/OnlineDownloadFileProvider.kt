package webtor.app

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import java.io.FileNotFoundException

/** Only a single READY private online output can be read, with a URI grant.
 * No path supplied by the caller is ever interpreted as a filesystem path. */
class OnlineDownloadFileProvider : ContentProvider() {
    override fun onCreate() = true
    private fun target(uri: Uri): Pair<OnlineDownloadJob, java.io.File> {
        val app = context ?: throw FileNotFoundException()
        val id = uri.pathSegments.singleOrNull() ?: throw FileNotFoundException()
        val job = OnlineDownloadRuntime.jobs(app).list().firstOrNull { it.id == id && it.state == DownloadJobState.READY }
            ?: throw FileNotFoundException()
        val file = OnlineDownloadRuntime.readyFile(app, job) ?: throw FileNotFoundException()
        return job to file
    }
    override fun getType(uri: Uri) = target(uri).first.choice.primary.mimeType()
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor {
        val (job, file) = target(uri)
        val cols = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return MatrixCursor(cols).apply { addRow(cols.map {
            when (it) {
                OpenableColumns.DISPLAY_NAME -> OnlineDownloadStorage.fileName(job.title, job.choice.primary.format.extension, job.id)
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }) }
    }
    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw FileNotFoundException("Read only")
        return ParcelFileDescriptor.open(target(uri).second, ParcelFileDescriptor.MODE_READ_ONLY)
    }
    override fun insert(uri: Uri, values: ContentValues?): Uri = throw UnsupportedOperationException()
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
}
