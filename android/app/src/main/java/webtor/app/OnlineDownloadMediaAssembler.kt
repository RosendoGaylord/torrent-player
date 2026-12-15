package webtor.app

import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Build
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer

/** Native lossless assembly. Never decrypt or transcode. Output is private staging only. */
internal object OnlineDownloadMediaAssembler : OnlineDownloadAssembler {
    private const val MAX_SAMPLE_BYTES = 16 * 1024 * 1024
    private data class Track(val extractor: MediaExtractor, val index: Int, val format: MediaFormat)
    private fun activeOrThrow(active: () -> Boolean) { if (!active()) throw DownloadPaused() }
    private inline fun <T> timed(stage: String, block: () -> T): T {
        val start = System.nanoTime()
        try { return block() }
        finally { android.util.Log.i("CineTorDownload", "processing " + stage +
            " elapsedMs=" + (System.nanoTime() - start) / 1_000_000) }
    }
    private fun mime(format: MediaFormat) = format.getString(MediaFormat.KEY_MIME).orEmpty()
    private fun open(file: File): MediaExtractor = MediaExtractor().also { extractor ->
        try {
            extractor.setDataSource(file.absolutePath)
            if (extractor.psshInfo?.isNotEmpty() == true) throw IOException("Protected media is unsupported")
        } catch (e: Exception) {
            extractor.release()
            throw e
        }
    }
    private fun select(extractor: MediaExtractor, prefix: String): Track {
        val candidates = (0 until extractor.trackCount).filter { mime(extractor.getTrackFormat(it)).startsWith(prefix) }
        val index = candidates.singleOrNull() ?: throw IOException("Unexpected media tracks")
        return Track(extractor, index, extractor.getTrackFormat(index))
    }
    private fun sampleFlags(extractor: MediaExtractor): Int {
        val flags = extractor.sampleFlags
        if (flags and (MediaExtractor.SAMPLE_FLAG_ENCRYPTED or MediaExtractor.SAMPLE_FLAG_PARTIAL_FRAME) != 0)
            throw IOException("Unsupported protected or partial sample")
        return if (flags and MediaExtractor.SAMPLE_FLAG_SYNC != 0) MediaCodec.BUFFER_FLAG_KEY_FRAME else 0
    }
    /** Fast path: inspect container tracks and the first sample of each, not every sample.
     * Later corrupt or missing samples are not guaranteed to be detected by this check. */
    private fun validateTracks(file: File, kinds: List<String>, active: () -> Boolean) {
        activeOrThrow(active)
        val extractor = open(file)
        try {
            val tracks = kinds.map { select(extractor, it) }
            if (extractor.trackCount != tracks.size) throw IOException("Unexpected extra media tracks")
            for (track in tracks) {
                activeOrThrow(active)
                extractor.selectTrack(track.index)
                try {
                    if (extractor.sampleTrackIndex != track.index || extractor.sampleTime < 0)
                        throw IOException("Empty or invalid media track")
                    sampleFlags(extractor)
                    if (Build.VERSION.SDK_INT >= 28 && extractor.sampleSize <= 0)
                        throw IOException("Empty media sample")
                } finally {
                    extractor.unselectTrack(track.index)
                }
            }
        } finally { extractor.release() }
    }
    private fun requireContainer(file: File, format: DownloadFormat) {
        val head = ByteArray(12)
        FileInputStream(file).use { input ->
            var n = 0
            while (n < head.size) {
                val got = input.read(head, n, head.size - n)
                if (got <= 0) break
                n += got
            }
            if (n < 4) throw IOException("Incomplete media header")
        }
        val valid = when (format) {
            DownloadFormat.MP4, DownloadFormat.M4A -> String(head, 4, 4, Charsets.US_ASCII) == "ftyp"
            DownloadFormat.WEBM, DownloadFormat.WEBM_AUDIO -> head.take(4).map { it.toInt() and 255 } == listOf(0x1a, 0x45, 0xdf, 0xa3)
            DownloadFormat.OGG, DownloadFormat.OPUS -> String(head, 0, 4, Charsets.US_ASCII) == "OggS"
            DownloadFormat.MP3 -> String(head, 0, 3, Charsets.US_ASCII) == "ID3" ||
                ((head[0].toInt() and 255) == 255 && (head[1].toInt() and 0xe0) == 0xe0)
        }
        if (!valid) throw IOException("Unexpected media container")
    }
    override fun assemble(choice: DownloadChoice, inputs: List<File>, output: File, active: () -> Boolean) {
        require(inputs.size == if (choice.secondary == null) 1 else 2)
        activeOrThrow(active)
        val primary = choice.primary
        requireContainer(inputs[0], primary.format)
        val kinds = if (primary.kind == DownloadTrackKind.AUDIO) listOf("audio/") else listOf("video/", "audio/")
        if (choice.secondary != null) requireContainer(inputs[1], choice.secondary.format)
        timed("inputTracks") {
            if (choice.secondary != null) {
                validateTracks(inputs[0], listOf("video/"), active)
                validateTracks(inputs[1], listOf("audio/"), active)
            } else validateTracks(inputs[0], kinds, active)
        }
        if (choice.secondary == null && primary.format != DownloadFormat.M4A) {
            val expectedBytes = inputs[0].length()
            FileInputStream(inputs[0]).use { input ->
                FileOutputStream(output).use { out ->
                    val buffer = ByteArray(OnlineDownloadPolicy.BUFFER_BYTES)
                    while (true) {
                        activeOrThrow(active)
                        val n = input.read(buffer)
                        if (n < 0) break
                        if (n == 0) throw IOException("Empty media read")
                        out.write(buffer, 0, n)
                    }
                    out.fd.sync()
                }
            }
            if (output.length() != expectedBytes) throw IOException("Incomplete media copy")
        } else {
            // Exact sample size is available on API 28+. Never guess and truncate older devices' samples.
            if (Build.VERSION.SDK_INT < 28) throw IOException("This media combination requires Android 9 or newer")
            // Use the original NewPipe writers for separate streams and DASH M4A.
            // Preserve the existing platform muxer as a compatibility fallback.
            try {
                timed("newPipeMux") { NewPipeDownloadMuxer.assemble(choice, inputs, output, active) }
                requireContainer(output, primary.format)
                timed("outputTracks") { validateTracks(output, kinds, active) }
                return
            } catch (e: DownloadPaused) { throw e }
            catch (e: Exception) {
                activeOrThrow(active)
                if (output.exists() && !output.delete()) throw IOException("Could not clear invalid staging output")
                android.util.Log.i("CineTorDownload", "NewPipe mux fallback: " + e.javaClass.simpleName)
            }
            timed("platformMux") { mux(choice, inputs, output, active) }
        }
        requireContainer(output, primary.format)
        timed("outputTracks") { validateTracks(output, kinds, active) }
    }
    @androidx.annotation.RequiresApi(28)
    private fun mux(choice: DownloadChoice, inputs: List<File>, output: File, active: () -> Boolean) {
        val webm = choice.primary.format == DownloadFormat.WEBM
        val extractors = ArrayList<MediaExtractor>()
        var muxer: MediaMuxer? = null
        try {
            for (input in inputs) extractors.add(open(input))
            val tracks = if (inputs.size == 2) listOf(select(extractors[0], "video/"), select(extractors[1], "audio/"))
                else listOf(select(extractors[0], "audio/"))
            fun compatible(track: Track): Boolean = when (mime(track.format)) {
                "video/avc", "video/hevc", "video/mp4v-es", "audio/mp4a-latm" -> !webm
                "video/av01" -> !webm && Build.VERSION.SDK_INT >= 34
                "video/x-vnd.on2.vp8", "video/x-vnd.on2.vp9", "audio/vorbis" -> webm
                "audio/opus" -> webm && Build.VERSION.SDK_INT >= 29
                else -> false
            }
            if (!tracks.all(::compatible)) throw IOException("Unsupported native mux combination")
            val writer = MediaMuxer(output.absolutePath, if (webm) MediaMuxer.OutputFormat.MUXER_OUTPUT_WEBM else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            muxer = writer
            val indexes = tracks.map { writer.addTrack(it.format) }
            if (!webm) tracks.firstOrNull { mime(it.format).startsWith("video/") }?.format?.let {
                if (it.containsKey(MediaFormat.KEY_ROTATION)) {
                    val rotation = it.getInteger(MediaFormat.KEY_ROTATION)
                    if (rotation in setOf(0, 90, 180, 270)) writer.setOrientationHint(rotation)
                }
            }
            tracks.forEach { it.extractor.selectTrack(it.index) }
            writer.start()
            var buffer = ByteBuffer.allocateDirect(256 * 1024)
            val info = MediaCodec.BufferInfo()
            while (true) {
                activeOrThrow(active)
                val index = tracks.indices.filter { tracks[it].extractor.sampleTrackIndex >= 0 }
                    .minByOrNull { tracks[it].extractor.sampleTime } ?: break
                val extractor = tracks[index].extractor
                val size = extractor.sampleSize
                if (size !in 1L..MAX_SAMPLE_BYTES.toLong()) throw IOException("Encoded sample exceeds supported bound")
                if (size > buffer.capacity()) buffer = ByteBuffer.allocateDirect(size.toInt())
                buffer.clear()
                val flags = sampleFlags(extractor)
                val time = extractor.sampleTime
                val read = extractor.readSampleData(buffer, 0)
                if (read.toLong() != size || time < 0) throw IOException("Incomplete encoded sample")
                buffer.position(0); buffer.limit(read)
                info.set(0, read, time, flags)
                writer.writeSampleData(indexes[index], buffer, info)
                extractor.advance()
            }
            activeOrThrow(active)
            writer.stop()
        } finally {
            try { muxer?.release() } finally { extractors.forEach { it.release() } }
        }
    }
}
