package webtor.app

import org.schabi.newpipe.streams.Mp4DashReader
import org.schabi.newpipe.streams.Mp4FromDashWriter
import org.schabi.newpipe.streams.WebMReader
import org.schabi.newpipe.streams.WebMWriter
import org.schabi.newpipe.streams.io.SharpStream
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * CineTor adapter for TeamNewPipe/NewPipe v0.29.3 (GPLv3).
 * Upstream parsers and writers retain their original Java source and package.
 * Inputs remain read-only; output is private, bounded staging, never a public file.
 */
internal object NewPipeDownloadMuxer {
    fun assemble(choice: DownloadChoice, inputs: List<File>, output: File, active: () -> Boolean) {
        require(inputs.size == if (choice.secondary == null) 1 else 2)
        val inputSize = inputs.sumOf { it.length() }
        if (inputSize <= 0L || inputSize > 32L * 1024 * 1024 * 1024) throw IOException("Unsupported assembly size")
        val sources = ArrayList<SharpStream>()
        try {
            inputs.forEach { sources.add(PrivateSharpStream(it, false, it.length(), active)) }
            PrivateSharpStream(output, true, inputSize + 32L * 1024 * 1024, active).use { out ->
                out.setLength(0)
                when (choice.primary.format) {
                    DownloadFormat.MP4, DownloadFormat.M4A -> {
                        val writer = Mp4FromDashWriter(*sources.toTypedArray())
                        try {
                            if (choice.primary.format == DownloadFormat.M4A) writer.setMainBrand(0x4D344120)
                            writer.parseSources()
                            val indexes = IntArray(sources.size) { i ->
                                val kind = if (choice.primary.kind == DownloadTrackKind.AUDIO || i == 1)
                                    Mp4DashReader.TrackKind.Audio else Mp4DashReader.TrackKind.Video
                                writer.getTracksFromSource(i).indices.singleOrNull { index ->
                                    writer.getTracksFromSource(i)[index].kind == kind
                                } ?: throw IOException("Ambiguous MP4 track")
                            }
                            writer.selectTracks(*indexes)
                            writer.build(out)
                        } finally { writer.close() }
                    }
                    DownloadFormat.WEBM -> {
                        val writer = WebMWriter(*sources.toTypedArray())
                        try {
                            writer.parseSources()
                            val indexes = IntArray(sources.size) { i ->
                                val kind = if (i == 0) WebMReader.TrackKind.Video else WebMReader.TrackKind.Audio
                                writer.getTracksFromSource(i).indices.singleOrNull { index ->
                                    writer.getTracksFromSource(i)[index].kind == kind
                                } ?: throw IOException("Ambiguous WebM track")
                            }
                            writer.selectTracks(*indexes)
                            writer.build(out)
                        } finally { writer.close() }
                    }
                    else -> throw IOException("No NewPipe muxer for this format")
                }
                out.flush()
            }
            if (!active()) throw DownloadPaused()
        } finally { sources.forEach { it.close() } }
    }
}

/** Cancellation-aware bridge; no Android SAF grants or mutation of the source track. */
internal class PrivateSharpStream(file: File, private val writable: Boolean,
    private val limit: Long, private val active: () -> Boolean) : SharpStream() {
    private var handle: RandomAccessFile? = RandomAccessFile(file, if (writable) "rw" else "r")
    private fun open(): RandomAccessFile {
        if (!active()) throw DownloadPaused()
        return handle ?: throw IOException("Stream closed")
    }
    private fun ensureWrite(count: Long): RandomAccessFile {
        val f = open()
        if (!writable || count < 0L || count > limit - f.filePointer) throw IOException("Staging bound exceeded")
        return f
    }
    override fun read(): Int = open().read()
    override fun read(buffer: ByteArray): Int = open().read(buffer)
    override fun read(buffer: ByteArray, offset: Int, count: Int): Int = open().read(buffer, offset, count)
    override fun skip(amount: Long): Long {
        if (amount < 0) throw IOException("Negative skip")
        val f = open()
        val n = minOf(amount, (f.length() - f.filePointer).coerceAtLeast(0L))
        f.seek(f.filePointer + n)
        return n
    }
    override fun available(): Long = open().let { (it.length() - it.filePointer).coerceAtLeast(0L) }
    override fun rewind() = seek(0)
    override fun isClosed(): Boolean = handle == null
    override fun close() { val f = handle; handle = null; f?.close() }
    override fun canRewind() = true
    override fun canRead() = true
    override fun canWrite() = writable
    override fun canSetLength() = writable
    override fun canSeek() = true
    override fun write(value: Byte) { ensureWrite(1).write(value.toInt()) }
    override fun write(buffer: ByteArray) { ensureWrite(buffer.size.toLong()).write(buffer) }
    override fun write(buffer: ByteArray, offset: Int, count: Int) { ensureWrite(count.toLong()).write(buffer, offset, count) }
    override fun flush() { if (writable) open().fd.sync() }
    override fun setLength(length: Long) {
        if (!writable || length !in 0L..limit) throw IOException("Invalid staging length")
        open().setLength(length)
    }
    override fun seek(offset: Long) {
        val f = open()
        if (offset !in 0L..(if (writable) limit else f.length())) throw IOException("Invalid seek")
        f.seek(offset)
    }
    override fun length(): Long = open().length()
}
