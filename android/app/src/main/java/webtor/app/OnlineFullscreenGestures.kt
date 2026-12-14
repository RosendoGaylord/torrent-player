package webtor.app

import kotlin.math.abs

internal enum class OnlineFullscreenGesture { NONE, SEEK, BRIGHTNESS, VOLUME, SCREEN }

/** The central third reserves vertical swipes for changing player layout.
 * Side gestures and horizontal seeking never change layout. */
internal object OnlineFullscreenGestures {
    fun classify(dx: Float, dy: Float, startX: Float, width: Float, slop: Float): OnlineFullscreenGesture {
        if (width <= 0f || slop <= 0f) return OnlineFullscreenGesture.NONE
        val ax = abs(dx)
        val ay = abs(dy)
        return when {
            ax >= slop && ax > ay * 1.4f -> OnlineFullscreenGesture.SEEK
            ay >= slop && ay > ax * 1.15f -> when {
                startX < width / 3f -> OnlineFullscreenGesture.BRIGHTNESS
                startX > width * 2f / 3f -> OnlineFullscreenGesture.VOLUME
                else -> OnlineFullscreenGesture.SCREEN
            }
            else -> OnlineFullscreenGesture.NONE
        }
    }

    fun shouldToggle(fullscreen: Boolean, dx: Float, dy: Float, threshold: Float): Boolean =
        threshold > 0f && abs(dy) >= threshold && abs(dy) > abs(dx) * 1.15f &&
            (if (fullscreen) dy > 0f else dy < 0f)

    fun nextFit(current: Int): Int = when (current) { 0 -> 1; 1 -> 2; else -> 0 }
}
