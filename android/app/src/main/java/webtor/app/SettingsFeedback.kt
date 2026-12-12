package webtor.app

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalView

/** A single, platform-controlled haptic tick for accepted setting actions.
 * No vibration permission, no forced vibration, no feedback on scroll/cancel. */
@Composable
internal fun rememberSettingsFeedback(): () -> Unit {
    val view = LocalView.current
    return remember(view) {
        { view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK); Unit }
    }
}

@Composable
internal fun Modifier.settingsPress(source: MutableInteractionSource, pressedScale: Float = 0.96f): Modifier {
    val pressed by source.collectIsPressedAsState()
    val reduced = LocalReducedEffects.current
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reduced) pressedScale else 1f,
        animationSpec = if (reduced) snap() else tween(if (pressed) 85 else 150),
        label = "settings_press"
    )
    return if (reduced) this else graphicsLayer { scaleX = scale; scaleY = scale }
}

@Composable
internal fun SettingsButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    GlassAction(onClick = { feedback(); onClick() }, modifier = modifier, enabled = enabled,
        source = source, selected = true, padding = ButtonDefaults.ContentPadding,
        contentColor = Color.White, content = content)
}

@Composable
internal fun SettingsOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(), contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    GlassAction(onClick = { feedback(); onClick() }, modifier = modifier, enabled = enabled,
        source = source, selected = false, padding = contentPadding,
        contentColor = if (enabled) colors.contentColor else colors.disabledContentColor, content = content)
}

@Composable
internal fun SettingsTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    GlassAction(onClick = { feedback(); onClick() }, modifier = modifier, enabled = enabled,
        source = source, selected = false, padding = contentPadding,
        contentColor = MaterialTheme.colorScheme.primary, content = content)
}

@Composable
internal fun SettingsIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    IconButton(onClick = { feedback(); onClick() }, modifier = Modifier.settingsPress(source),
        interactionSource = source, content = content)
}

@Composable
internal fun SettingsSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    Box(Modifier.size(width = 58.dp, height = 48.dp)
        .settingsPress(source).toggleable(value = checked, interactionSource = source,
            indication = LocalIndication.current, role = Role.Switch,
            onValueChange = { feedback(); onCheckedChange(it) }), contentAlignment = Alignment.Center) {
        LiquidGlassSwitch(checked)
    }
}

@Composable
internal fun SettingsCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    Checkbox(checked = checked, onCheckedChange = { feedback(); onCheckedChange(it) },
        modifier = Modifier.settingsPress(source), interactionSource = source)
}

@Composable
private fun GlassAction(onClick: () -> Unit, modifier: Modifier, enabled: Boolean,
    source: MutableInteractionSource, selected: Boolean, padding: PaddingValues,
    contentColor: Color, content: @Composable RowScope.() -> Unit) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fill = if (selected) listOf(Color(0xFF7C3AED), Color(0xFFA855F7))
        else if (dark) listOf(Color.White.copy(alpha = 0.13f), Color.White.copy(alpha = 0.05f))
        else listOf(Color.White.copy(alpha = 0.90f), Color(0xFFF0E8FF).copy(alpha = 0.72f))
    Row(modifier = modifier.heightIn(min = 48.dp).settingsPress(source)
        .alpha(if (enabled) 1f else 0.45f).clip(CircleShape)
        .background(Brush.horizontalGradient(fill))
        .advancedGlassSurface(999f, if (selected) 2f else 1f, source)
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = 0.75f),
            Color(0xFF9333EA).copy(alpha = 0.25f))), CircleShape)
        .clickable(enabled = enabled, interactionSource = source, indication = LocalIndication.current,
            role = Role.Button, onClick = onClick).padding(padding),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            ProvideTextStyle(MaterialTheme.typography.labelLarge) { content() }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GlassSlider(value: Float, onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier, valueRange: ClosedFloatingPointRange<Float> = 0f..1f,
    steps: Int = 0, onValueChangeFinished: (() -> Unit)? = null) {
    val source = remember { MutableInteractionSource() }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val fraction = ((value - valueRange.start) / (valueRange.endInclusive - valueRange.start)).coerceIn(0f, 1f)
    Slider(value = value, onValueChange = onValueChange, modifier = modifier,
        valueRange = valueRange, steps = steps, onValueChangeFinished = onValueChangeFinished,
        interactionSource = source,
        thumb = {
            Box(Modifier.size(30.dp, 24.dp).settingsPress(source).clip(CircleShape)
                .background(Brush.verticalGradient(listOf(Color.White, Color(0xFFE0CEFF))))
                .border(1.dp, Color.White, CircleShape))
        },
        track = {
            Box(Modifier.fillMaxWidth().height(12.dp).clip(CircleShape)
                .background(if (dark) Color.White.copy(alpha = 0.13f) else Color(0xFFDBD0EC))
                .border(1.dp, Color.White.copy(alpha = 0.55f), CircleShape)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).clip(CircleShape)
                    .background(Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFC084FC)))))
            }
        })
}

@Composable
internal fun GlassProgress(fraction: Float, modifier: Modifier = Modifier) {
    Box(modifier.height(10.dp).clip(CircleShape)
        .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f))) {
        Box(Modifier.fillMaxHeight().fillMaxWidth(fraction.coerceIn(0f, 1f)).clip(CircleShape)
            .background(Brush.horizontalGradient(listOf(Color(0xFF7C3AED), Color(0xFFC084FC)))))
    }
}
