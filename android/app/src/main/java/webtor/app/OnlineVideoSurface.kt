package webtor.app

import android.content.Context
import android.graphics.Color
import android.os.Build
import android.view.Gravity
import android.view.SurfaceView
import android.view.View
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.widget.FrameLayout
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.media3.ui.SubtitleView

/**
 * Minimal native video host. Media3 owns the SurfaceHolder callback and decoder attachment.
 * Compose owns controls only. No default PlayerView controller, artwork, subtitles or polling.
 * Keep the holder attached across portrait/landscape layout changes, and clear only our surface.
 */
@androidx.annotation.OptIn(UnstableApi::class)
internal class OnlineVideoSurface(context: Context) : FrameLayout(context) {
    // Android 14 alone has a documented Compose SurfaceView sync issue. Use Media3's
    // explicit workaround there; newer/older supported versions use the direct native host.
    private val compatibilityView = if (Build.VERSION.SDK_INT == 34) PlayerView(context).apply {
        useController = false
        setShutterBackgroundColor(Color.BLACK)
        keepScreenOn = true
        setEnableComposeSurfaceSyncWorkaround(true)
    } else null
    private val aspect = if (compatibilityView == null) AspectRatioFrameLayout(context) else null
    private val surface = if (compatibilityView == null) SurfaceView(context) else null
    private val shutter = if (compatibilityView == null) View(context) else null
    private val subtitles = if (compatibilityView == null) SubtitleView(context) else null
    private var bound: Player? = null
    private val listener = object : Player.Listener {
        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) updateAspect(videoSize)
        }
        override fun onRenderedFirstFrame() { shutter?.visibility = View.INVISIBLE }
        override fun onCues(cueGroup: CueGroup) { subtitles?.setCues(cueGroup.cues) }
        override fun onTracksChanged(tracks: Tracks) {
            if (!tracks.isTypeSelected(androidx.media3.common.C.TRACK_TYPE_VIDEO)) {
                shutter?.visibility = View.VISIBLE
            }
        }
        override fun onPlaybackStateChanged(state: Int) {
            if (state == Player.STATE_IDLE) shutter?.visibility = View.VISIBLE
        }
    }

    init {
        setBackgroundColor(Color.BLACK)
        clipChildren = true
        clipToPadding = true
        keepScreenOn = true
        if (compatibilityView != null) {
            addView(compatibilityView, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        } else {
            val nativeSurface = requireNotNull(surface)
            val frame = requireNotNull(aspect)
            if (Build.VERSION.SDK_INT >= 34) {
                nativeSurface.setSurfaceLifecycle(SurfaceView.SURFACE_LIFECYCLE_FOLLOWS_ATTACHMENT)
            }
            frame.addView(nativeSurface, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            requireNotNull(shutter).setBackgroundColor(Color.BLACK)
            frame.addView(shutter, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            requireNotNull(subtitles).apply {
                setUserDefaultStyle()
                setUserDefaultTextSize()
            }
            frame.addView(subtitles, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
            addView(frame, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT, Gravity.CENTER))
        }
    }

    private fun updateAspect(size: VideoSize) {
        val ratio = if (size.width > 0 && size.height > 0)
            size.width * size.pixelWidthHeightRatio / size.height else 0f
        aspect?.setAspectRatio(ratio)
    }

    fun bind(player: Player?, mode: Int) {
        compatibilityView?.let { view ->
            if (view.resizeMode != mode) view.resizeMode = mode
            if (view.player !== player) view.player = player
            return
        }
        if (aspect?.resizeMode != mode) aspect?.resizeMode = mode
        if (bound === player) return
        unbind()
        bound = player
        shutter?.visibility = View.VISIBLE
        updateAspect(player?.videoSize ?: VideoSize.UNKNOWN)
        if (player != null) {
            player.addListener(listener)
            if (player.isCommandAvailable(Player.COMMAND_GET_TEXT)) subtitles?.setCues(player.currentCues.cues)
            if (player.isCommandAvailable(Player.COMMAND_SET_VIDEO_SURFACE)) player.setVideoSurfaceView(surface)
        }
    }

    fun unbind() {
        compatibilityView?.let { it.player = null; return }
        val old = bound
        bound = null
        if (old != null) {
            old.removeListener(listener)
            if (old.isCommandAvailable(Player.COMMAND_SET_VIDEO_SURFACE)) old.clearVideoSurfaceView(surface)
        }
        shutter?.visibility = View.VISIBLE
        subtitles?.setCues(emptyList())
    }
}
