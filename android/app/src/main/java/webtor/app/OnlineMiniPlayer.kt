package webtor.app

import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** UI-only attachment to the single application-owned Media3 session. */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@Composable
internal fun OnlineMiniPlayer(session: OnlinePlaybackSession, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val feedback = rememberSettingsFeedback()
    val dark = MaterialTheme.colorScheme.background.luminance() < .5f
    val shape = RoundedCornerShape(20.dp)
    val poster = cachedOnlineDownloadThumbnail(session.page)
    val fraction by produceState(0f, session, session.player, session.title) {
        while (true) {
            val player = session.player
            val duration = player?.duration ?: 0L
            value = if (duration > 0) (session.currentPosition.toDouble() / duration).toFloat().coerceIn(0f, 1f) else 0f
            delay(700)
        }
    }
    fun open() {
        if (OnlinePlaybackOwner.active !== session) return
        context.startActivity(Intent(context, OnlinePlaybackActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            .putExtra("queueSession", session.sessionId)
            .putExtra("resumeQueue", true))
    }
    Column(modifier.clip(shape)
        .background(Brush.verticalGradient(if (dark) listOf(Color(0xFF382751), Color(0xFF201631))
            else listOf(Color(0xFFFDF9FF), Color(0xFFE6D8FF))))
        .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = .55f), Color(0xFF8B5CF6).copy(alpha = .45f))), shape)
        .padding(horizontal = 8.dp, vertical = 5.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(10.dp)).clickable { feedback(); open() },
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.size(42.dp).clip(RoundedCornerShape(10.dp))
                    .background(Color(0xFF8B5CF6)), contentAlignment = Alignment.Center) {
                    if (poster != null) Image(poster.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Default.MusicNote, null, tint = Color.White)
                }
                Column(Modifier.weight(1f)) {
                    Text(session.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                    Text(if (session.error != null) "Open player to retry" else if (session.loading) "Buffering" else if (session.wantsPlayback) "Now playing" else "Paused",
                        maxLines = 1, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = { feedback(); session.miniPrevious() }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.SkipPrevious, "Previous")
            }
            IconButton(onClick = { feedback(); session.miniToggle() }, modifier = Modifier.size(42.dp)) {
                Icon(if (session.wantsPlayback) Icons.Default.Pause else Icons.Default.PlayArrow,
                    if (session.wantsPlayback) "Pause" else "Play", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = { feedback(); session.miniNext() }, modifier = Modifier.size(38.dp)) {
                Icon(Icons.Default.SkipNext, "Next")
            }
            IconButton(onClick = { feedback(); OnlinePlaybackOwner.close(session) }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Default.Close, "Stop and close player", modifier = Modifier.size(19.dp))
            }
        }
        Spacer(Modifier.height(4.dp))
        LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth().height(3.dp)
            .clip(RoundedCornerShape(4.dp)))
    }
}
