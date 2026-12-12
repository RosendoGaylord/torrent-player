package webtor.app

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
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
    Button(onClick = { feedback(); onClick() }, modifier = modifier.settingsPress(source),
        enabled = enabled, interactionSource = source, content = content)
}

@Composable
internal fun SettingsOutlinedButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(), contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    OutlinedButton(onClick = { feedback(); onClick() }, modifier = modifier.settingsPress(source),
        enabled = enabled, colors = colors, contentPadding = contentPadding, interactionSource = source, content = content)
}

@Composable
internal fun SettingsTextButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding, content: @Composable RowScope.() -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    TextButton(onClick = { feedback(); onClick() }, modifier = modifier.settingsPress(source),
        enabled = enabled, contentPadding = contentPadding, interactionSource = source, content = content)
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
    Switch(checked = checked, onCheckedChange = { feedback(); onCheckedChange(it) },
        modifier = Modifier.settingsPress(source), interactionSource = source)
}

@Composable
internal fun SettingsCheckbox(checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val source = remember { MutableInteractionSource() }
    val feedback = rememberSettingsFeedback()
    Checkbox(checked = checked, onCheckedChange = { feedback(); onCheckedChange(it) },
        modifier = Modifier.settingsPress(source), interactionSource = source)
}
