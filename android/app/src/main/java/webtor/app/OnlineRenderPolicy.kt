package webtor.app

/** Bounded compatibility choices. Media3 checks both selected renderers before enabling tunneling. */
internal object OnlineRenderPolicy {
    fun requestTunneling(allowed: Boolean, live: Boolean, audioOnly: Boolean, speed: Float): Boolean =
        allowed && !live && !audioOnly && speed == 1f

    fun useSeparateAudio(hidden: Boolean, backgroundRunning: Boolean, live: Boolean,
        audioOnly: Boolean, muxedProgressive: Boolean, singleAudioIdentity: Boolean,
        manuallySelected: Boolean, rejected: Boolean): Boolean =
        hidden && backgroundRunning && !live && !audioOnly && muxedProgressive &&
            singleAudioIdentity && !manuallySelected && !rejected

    fun outputFps(previousFrames: Int?, frames: Int?, elapsedMs: Long,
        playing: Boolean, previousPlaying: Boolean): Double? {
        if (!playing || !previousPlaying || previousFrames == null || frames == null ||
            elapsedMs !in 500L..4000L || frames < previousFrames) return null
        return (frames - previousFrames) * 1000.0 / elapsedMs
    }
}
