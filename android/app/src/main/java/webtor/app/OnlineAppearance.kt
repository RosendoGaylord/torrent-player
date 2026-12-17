package webtor.app

import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.remember
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

internal data class OnlineAppearance(
    val darkTheme: Boolean, val appTheme: AppTheme, val reducedEffects: Boolean,
    val dynamicColors: Boolean, val glassRendering: GlassRendering,
    val glassRefraction: Float, val glassBlur: Float, val glassReflection: Float,
    val glassTransparency: Float,
)

private fun UiState.appearance() = OnlineAppearance(
    darkTheme, appTheme, reducedEffects, dynamicColors, glassRendering,
    glassRefraction, glassBlur, glassReflection, glassTransparency,
)

@Composable
internal fun rememberOnlineAppearance(session: LibrarySession) = remember(session) {
    session.ui.map { it.appearance() }.distinctUntilChanged()
}.collectAsState(remember(session) { session.ui.value.appearance() })
