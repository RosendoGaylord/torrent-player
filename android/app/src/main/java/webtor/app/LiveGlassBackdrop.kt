package webtor.app

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.roundToInt

/** Captures only an explicitly supplied sibling source. Never captures the whole
 * window, the lens itself, or a video surface. A GPU display list is reused;
 * no Bitmap readback, frame polling, or CPU pixel copying. */
internal class LiveGlassBackdrop(val layer: GraphicsLayer) {
    var origin by mutableStateOf(Offset.Zero)
    var bounds by mutableStateOf(IntSize.Zero)
}

@Composable
internal fun rememberLiveGlassBackdrop(): LiveGlassBackdrop? {
    if (Build.VERSION.SDK_INT < 33 || LocalGlassScene.current == null) return null
    val supported = remember { if (Build.VERSION.SDK_INT >= 33) LiveLens33.available() else false }
    if (!supported) return null
    val layer = rememberGraphicsLayer()
    return remember(layer) { LiveGlassBackdrop(layer) }
}

internal fun Modifier.captureGlassBackdrop(source: LiveGlassBackdrop): Modifier =
    onGloballyPositioned { source.origin = it.positionInRoot(); source.bounds = it.size }
        .drawWithContent {
            source.layer.record { this@drawWithContent.drawContent() }
            drawLayer(source.layer)
        }

@Composable
internal fun Modifier.liveGlassSurface(source: LiveGlassBackdrop, radiusDp: Float, selected: Boolean = false): Modifier {
    if (Build.VERSION.SDK_INT < 33) return this
    return then(LiveLens33.modifier(source, radiusDp, selected))
}

@RequiresApi(33)
private object LiveLens33 {
    fun available(): Boolean = runCatching { RuntimeShader(LENS) }.isSuccess

    @Composable
    fun modifier(source: LiveGlassBackdrop, radiusDp: Float, selected: Boolean): Modifier {
        val target = rememberGraphicsLayer()
        val config = LocalGlassConfig.current
        val background = MaterialTheme.colorScheme.background
        val dark = androidx.compose.ui.graphics.Color.White == MaterialTheme.colorScheme.onBackground ||
            background.red + background.green + background.blue < 1.5f
        var origin by remember { mutableStateOf(Offset.Zero) }
        return Modifier.onGloballyPositioned { origin = it.positionInRoot() }.drawWithCache {
            val blur = (config.blur.safeGlassLevel(0.35f) * 40f).dp.toPx()
            val refraction = (config.refraction.safeGlassLevel(0.65f) * 22f).dp.toPx()
            val pad = ceil(blur * 2 + refraction + 2f).toInt()
            val w = size.width.roundToInt()
            val h = size.height.roundToInt()
            val radius = radiusDp.dp.toPx().coerceAtMost(size.minDimension / 2f)
            val effect = if (w > 0 && h > 0) runCatching {
                val shader = RuntimeShader(LENS)
                shader.setFloatUniform("extent", size.width, size.height)
                shader.setFloatUniform("padding", pad.toFloat())
                shader.setFloatUniform("radius", radius)
                shader.setFloatUniform("refraction", refraction)
                shader.setFloatUniform("reflection", config.reflection.safeGlassLevel(0.60f))
                shader.setFloatUniform("transparency", config.transparency.safeGlassLevel(0.50f))
                shader.setFloatUniform("selected", if (selected) 1f else 0f)
                shader.setFloatUniform("dark", if (dark) 1f else 0f)
                val lens = RenderEffect.createRuntimeShaderEffect(shader, "backdrop")
                if (blur > 0.1f) {
                    val soften = RenderEffect.createBlurEffect(blur, blur, Shader.TileMode.CLAMP)
                    RenderEffect.createChainEffect(lens, soften).asComposeRenderEffect()
                } else lens.asComposeRenderEffect()
            }.getOrNull() else null
            onDrawBehind {
                if (effect == null || source.bounds.width <= 0 || source.bounds.height <= 0 || w <= 0 || h <= 0) {
                    drawRect(if (selected) Color(0xFF7C3AED) else background)
                } else {
                    val offset = origin - source.origin
                    // Source and target use physical pixel coordinates. Padding
                    // keeps displaced samples inside the offscreen texture.
                    target.record(size = IntSize(w + 2 * pad, h + 2 * pad)) {
                        drawRect(background)
                        translate(pad - offset.x, pad - offset.y) { drawLayer(source.layer) }
                    }
                    target.renderEffect = effect
                    translate(-pad.toFloat(), -pad.toFloat()) { drawLayer(target) }
                }
            }
        }
    }

    private const val LENS = """
        uniform shader backdrop;
        uniform float2 extent;
        uniform float padding;
        uniform float radius;
        uniform float refraction;
        uniform float reflection;
        uniform float transparency;
        uniform float selected;
        uniform float dark;
        half4 main(float2 pixel) {
            float2 p = pixel - float2(padding);
            float2 halfSize = extent * 0.5;
            float2 d = p - halfSize;
            float r = max(radius, 1.0);
            float2 q = abs(d) - max(halfSize - float2(r), float2(0.0));
            float sd = length(max(q, 0.0)) + min(max(q.x, q.y), 0.0) - r;
            float edge = 1.0 - smoothstep(0.0, max(3.0, halfSize.y * 0.75), abs(sd));
            float2 normal = normalize(d / max(halfSize, float2(1.0)) + float2(0.0001));
            float shift = min(refraction, halfSize.y * 0.85) * edge;
            half4 sampledColor = backdrop.eval(pixel - normal * shift);
            float3 c = float3(sampledColor.rgb);
            float3 tint = mix(float3(0.98, 0.96, 1.0), float3(0.08, 0.05, 0.16), dark);
            tint = mix(tint, float3(0.43, 0.14, 0.78), selected);
            float amount = mix(0.72, 0.12, transparency);
            if (selected > 0.5) amount = max(amount, 0.46);
            c = mix(c, tint, amount);
            float light = clamp(dot(normal, normalize(float2(-0.55, -1.0))), 0.0, 1.0);
            c = mix(c, float3(1.0), edge * light * reflection * 0.68);
            c = mix(c, float3(0.48, 0.20, 0.85), edge * (1.0-light) * reflection * 0.20);
            return half4(half3(clamp(c, 0.0, 1.0)), 1.0);
        }
    """
}

@Composable
internal fun LiveGlassPreview() {
    val source = rememberLiveGlassBackdrop()
    val shape = RoundedCornerShape(18.dp)
    Box(Modifier.fillMaxWidth().height(126.dp).clip(shape)) {
        // Explicit demo artwork; the text and bars are genuinely recorded
        // and sampled by the lens, not a static fake blur illustration.
        Row(Modifier.fillMaxSize().then(if (source != null) Modifier.captureGlassBackdrop(source) else Modifier)
            .background(Brush.linearGradient(listOf(Color(0xFF303F9F), Color(0xFFBE185D), Color(0xFF0891B2)))),
            horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            repeat(7) { i ->
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Aa", color = Color.White, style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(4.dp))
                    Box(Modifier.width(5.dp).height((34 + (i % 3) * 9).dp).background(Color.White.copy(alpha = 0.85f)))
                }
            }
        }
        Box(Modifier.align(Alignment.Center).fillMaxWidth(0.78f).height(66.dp).clip(CircleShape)
            .then(if (source != null) Modifier.liveGlassSurface(source, 999f) else Modifier.background(Color.White.copy(alpha = 0.30f)))
            .border(1.dp, Color.White.copy(alpha = 0.75f), CircleShape),
            contentAlignment = Alignment.Center) {
            Text(if (source != null) "Live glass preview" else "Classic preview", color = Color.White,
                style = MaterialTheme.typography.labelLarge)
        }
    }
}
