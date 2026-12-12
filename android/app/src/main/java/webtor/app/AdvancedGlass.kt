package webtor.app

import android.graphics.RuntimeShader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

enum class GlassRendering {
    Classic, Advanced;
    companion object {
        fun supported(sdk: Int): Boolean = sdk >= 33
        fun parse(saved: String?, sdk: Int): GlassRendering =
            if (saved == Advanced.name && supported(sdk)) Advanced else Classic
    }
}

internal fun Float.safeGlassLevel(default: Float): Float = if (isFinite()) coerceIn(0f, 1f) else default
data class GlassLevels(val refraction: Float = 0.65f, val blur: Float = 0.35f,
    val reflection: Float = 0.60f, val transparency: Float = 0.50f) {
    fun sanitized() = GlassLevels(refraction.safeGlassLevel(0.65f), blur.safeGlassLevel(0.35f),
        reflection.safeGlassLevel(0.60f), transparency.safeGlassLevel(0.50f))
}
internal data class GlassConfig(val mode: GlassRendering = GlassRendering.Classic,
    val refraction: Float = 0.65f, val blur: Float = 0.35f,
    val reflection: Float = 0.60f, val transparency: Float = 0.50f)
internal val LocalGlassConfig = compositionLocalOf { GlassConfig() }
internal val LocalGlassScene = compositionLocalOf<GlassScene?> { null }

/** Shared procedural backdrop. Glass samples the exact same scene function as the
 * root, with a position-dependent lens displacement. No screen capture, bitmap
 * copies, video filters, frame timer, or dependency upgrade. Does not sample
 * arbitrary composited widgets, thumbnails or other overlapping content. */
internal class GlassScene(val dark: Boolean, initialConfig: GlassConfig) {
    var config by mutableStateOf(initialConfig)
    var root by mutableStateOf(Offset.Zero)
    var size by mutableStateOf(IntSize.Zero)
}
@Composable
internal fun rememberGlassScene(dark: Boolean): GlassScene? {
    val config = LocalGlassConfig.current
    val view = LocalView.current
    if (config.mode != GlassRendering.Advanced || LocalReducedEffects.current
        || !GlassRendering.supported(Build.VERSION.SDK_INT) || !view.isHardwareAccelerated) return null
    val scene = remember(dark) {
        if (Build.VERSION.SDK_INT >= 33 && GlassShader33.available()) GlassScene(dark, config) else null
    }
    SideEffect { scene?.config = config }
    return scene
}

@Composable
internal fun Modifier.glassSceneBackground(scene: GlassScene): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    val shaderModifier = GlassShader33.surface(scene, 0f, 0f, false, true)
    return this.then(shaderModifier)
}

@Composable
internal fun Modifier.advancedGlassSurface(radiusDp: Float, style: Float,
    interaction: MutableInteractionSource? = null): Modifier {
    val scene = LocalGlassScene.current ?: return this
    if (Build.VERSION.SDK_INT < 33) return this
    val pressed = if (interaction != null) {
        val value by interaction.collectIsPressedAsState()
        value
    } else false
    return then(GlassShader33.surface(scene, radiusDp, style, pressed, false))
}

// Android 13+ code isolated here: older devices never instantiate RuntimeShader.
@RequiresApi(33)
private object GlassShader33 {
    fun available(): Boolean = runCatching { RuntimeShader(SOURCE) }.isSuccess

    @Composable
    fun surface(scene: GlassScene, radiusDp: Float, style: Float, pressed: Boolean, root: Boolean): Modifier {
        val shader = remember { runCatching { RuntimeShader(SOURCE) }.getOrNull() } ?: return Modifier
        val brush = remember(shader) { ShaderBrush(shader) }
        var position by remember { mutableStateOf(Offset.Zero) }
        return Modifier.onGloballyPositioned { coords ->
            val p = coords.positionInRoot()
            if (root) {
                scene.root = p
                scene.size = coords.size
            } else position = p
        }.drawWithCache {
            val radius = radiusDp.dp.toPx()
            onDrawBehind {
                val viewport = if (root) size else androidx.compose.ui.geometry.Size(
                    scene.size.width.toFloat(), scene.size.height.toFloat())
                if (viewport.width <= 0f || viewport.height <= 0f || size.width <= 0f || size.height <= 0f) return@onDrawBehind
                val origin = if (root) Offset.Zero else position - scene.root
                // The ordinary gradient is drawn below this layer, so errors
                // leave a visible Classic surface instead of a blank control.
                runCatching {
                    shader.setFloatUniform("viewport", viewport.width, viewport.height)
                    shader.setFloatUniform("origin", origin.x, origin.y)
                    shader.setFloatUniform("extent", size.width, size.height)
                    shader.setFloatUniform("corner", radius.coerceAtMost(size.minDimension * 0.5f))
                    shader.setFloatUniform("strength", scene.config.refraction.safeGlassLevel(0.65f))
                    shader.setFloatUniform("softness", scene.config.blur.safeGlassLevel(0.35f))
                    shader.setFloatUniform("reflection", scene.config.reflection.safeGlassLevel(0.60f))
                    shader.setFloatUniform("transparency", scene.config.transparency.safeGlassLevel(0.50f))
                    shader.setFloatUniform("density", density)
                    shader.setFloatUniform("dark", if (scene.dark) 1f else 0f)
                    shader.setFloatUniform("style", style)
                    shader.setFloatUniform("pressed", if (pressed) 1f else 0f)
                    drawRect(brush)
                }
            }
        }
    }

    // All coordinates are pixels. Rounded-edge lens normals displace sample
    // coordinates. Five-tap softening is bounded; text is drawn afterward.
    private const val SOURCE = """
        uniform float2 viewport;
        uniform float2 origin;
        uniform float2 extent;
        uniform float corner;
        uniform float strength;
        uniform float softness;
        uniform float reflection;
        uniform float transparency;
        uniform float density;
        uniform float dark;
        uniform float style;
        uniform float pressed;

        float falloff(float2 p, float2 c, float r) {
            return 1.0 - smoothstep(0.0, r, length(p - c));
        }
        float3 scene(float2 pixel) {
            float2 uv = clamp(pixel / max(viewport, float2(1.0)), 0.0, 1.0);
            float2 p = uv * float2(1.0, viewport.y / max(viewport.x, 1.0));
            float h = viewport.y / max(viewport.x, 1.0);
            float3 c = mix(float3(0.949, 0.929, 1.0), float3(0.039, 0.031, 0.094), dark);
            float a = falloff(p, float2(0.12, h * 0.10), 0.90);
            float b = falloff(p, float2(0.92, h * 0.42), 0.76);
            float d = falloff(p, float2(0.22, h * 0.86), 0.86);
            c = mix(c, float3(0.61, 0.29, 0.97), a * mix(0.28, 0.48, dark));
            c = mix(c, float3(0.25, 0.66, 0.97), b * mix(0.23, 0.28, dark));
            c = mix(c, float3(0.82, 0.50, 0.98), d * mix(0.21, 0.29, dark));
            return c;
        }
        half4 main(float2 p) {
            if (style < 0.5) return half4(half3(scene(p)), 1.0);
            float2 halfSize = extent * 0.5;
            float2 delta = p - halfSize;
            float r = max(corner, 1.0);
            float2 q = abs(delta) - max(halfSize - float2(r), float2(0.0));
            float distance = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
            float edge = 1.0 - smoothstep(0.0, max(2.0, min(halfSize.y * 0.70, 24.0)), abs(distance));
            float2 direction = normalize(delta / max(halfSize, float2(1.0)) + float2(0.0001));
            float shift = strength * edge * min(halfSize.y * 0.85, 22.0 * density) * (1.0 + pressed * 0.30);
            float2 samplePos = origin + p - direction * shift;
            float blurPx = softness * 40.0 * density;
            float3 c = scene(samplePos) * 0.4;
            c += scene(samplePos + float2(blurPx, 0.0)) * 0.15;
            c += scene(samplePos - float2(blurPx, 0.0)) * 0.15;
            c += scene(samplePos + float2(0.0, blurPx)) * 0.15;
            c += scene(samplePos - float2(0.0, blurPx)) * 0.15;
            if (style > 1.5) {
                float3 tint = mix(float3(0.36, 0.10, 0.72), float3(0.57, 0.16, 0.82), clamp(p.x / max(extent.x, 1.0), 0.0, 1.0));
                c = mix(c, tint, mix(0.90, 0.40, transparency));
            } else {
                c = mix(c, mix(float3(1.0), float3(0.12, 0.09, 0.20), dark), mix(0.62, 0.44, dark) * (1.0 - transparency * 0.75));
            }
            float light = clamp(dot(direction, normalize(float2(-0.45, -1.0))), 0.0, 1.0);
            float glint = edge * light * reflection * (0.72 + pressed * 0.20);
            c = mix(c, float3(1.0), glint);
            c = mix(c, float3(0.60, 0.34, 0.95), edge * (1.0 - light) * 0.20 * reflection);
            return half4(half3(clamp(c, 0.0, 1.0)), 1.0);
        }
    """
}

@Composable
internal fun GlassRenderingSettings(state: UiState, select: (GlassRendering) -> Unit,
    change: (GlassLevels, Boolean) -> Unit) {
    val supported = GlassRendering.supported(Build.VERSION.SDK_INT)
    val view = LocalView.current
    SettingsGroup("Glass rendering") {
        ChoiceSetting(
            title = "Glass Rendering",
            supporting = when {
                !supported -> "Advanced requires Android 13 or higher."
                !view.isHardwareAccelerated -> "Advanced requires hardware-accelerated rendering."
                state.reducedEffects -> "Reduce motion is on. Classic rendering is used."
                state.glassRendering == GlassRendering.Advanced -> "Experimental GPU lens over the app backdrop. Text remains sharp."
                else -> "Lightweight Classic Liquid Glass."
            },
            options = GlassRendering.entries.map { it to it.name },
            selected = state.glassRendering,
            segmented = true,
            optionEnabled = { it == GlassRendering.Classic || (supported && view.isHardwareAccelerated) },
            onSelect = select,
        )
        if (supported && state.glassRendering == GlassRendering.Advanced) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                val current = GlassLevels(state.glassRefraction, state.glassBlur, state.glassReflection, state.glassTransparency)
                var draft by remember { mutableStateOf(current) }
                val latestChange by rememberUpdatedState(change)
                fun update(next: GlassLevels) { draft = next; latestChange(next, false) }
                fun finish() { latestChange(draft, true) }
                LiveGlassPreview()
                GlassLevelSlider("Refraction", draft.refraction, { update(draft.copy(refraction = it)) }, ::finish)
                GlassLevelSlider("Background blur", draft.blur, { update(draft.copy(blur = it)) }, ::finish)
                GlassLevelSlider("Edge reflection", draft.reflection, { update(draft.copy(reflection = it)) }, ::finish)
                GlassLevelSlider("Transparency", draft.transparency, { update(draft.copy(transparency = it)) }, ::finish)
                SettingsOutlinedButton(onClick = { draft = GlassLevels(); finish() }, modifier = Modifier.fillMaxWidth()) {
                    Text("Reset to defaults")
                }
                Text("The preview and bottom dock sample live drawn content. Other glass controls sample the app backdrop. Video and external surfaces are not filtered.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun GlassLevelSlider(label: String, value: Float, change: (Float) -> Unit, commit: () -> Unit) {
    val feedback = rememberSettingsFeedback()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label)
        Text("${(value * 100).roundToInt()}%")
    }
    GlassSlider(value = value, onValueChange = change,
        onValueChangeFinished = { feedback(); commit() })
}
