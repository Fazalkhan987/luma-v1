package dev.luma.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import android.text.format.Formatter
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.Dp
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun PlayerButton(
    icon: ImageVector, label: String, size: Dp = 26.dp, enabled: Boolean = true,
    tint: Color = Color.White, click: ()->Unit
) {
    IconButton(onClick = click,enabled = enabled) {
        Icon(icon,label,Modifier.size(size),tint = if (enabled) tint else tint.copy(.37f))
    }
}

private fun rate(value: Float) = (if ((value*100).roundToInt()%10 == 0)
    "%.1f".format(Locale.ROOT,value) else "%.2f".format(Locale.ROOT,value))+"×"

@Composable
internal fun PlaybackControls(m: PlaybackModel, back: ()->Unit) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val compact = maxHeight < 310.dp
        val edge = if (maxWidth >= 540.dp) 9.dp else 3.dp
        val bottom = if (compact) 104.dp else 130.dp
        Row(Modifier.fillMaxWidth().align(Alignment.TopCenter).padding(horizontal = edge,
            vertical = if (compact) 2.dp else 10.dp),verticalAlignment = Alignment.CenterVertically) {
            PlayerButton(Icons.AutoMirrored.Rounded.ArrowBack,"Back",click = back)
            Text(m.media.name.substringBeforeLast('.').ifBlank { m.media.name },Modifier.weight(1f).padding(horizontal = 6.dp),
                fontWeight = FontWeight.SemiBold,fontSize = 18.sp,overflow = TextOverflow.Ellipsis,maxLines = 1)
            PlayerButton(Icons.Rounded.LockOpen,"Lock controls",click = m::toggleLock)
            Box {
                PlayerButton(Icons.Rounded.MoreVert,"More options") { m.menu = true }
                DropdownMenu(expanded = m.menu,onDismissRequest = { m.menu = false }) {
                    DropdownMenuItem({ Text("Rotate video 90°") },{ m.menu = false; m.rotatePicture() },
                        leadingIcon = { Icon(Icons.AutoMirrored.Rounded.RotateRight,null) })
                    DropdownMenuItem({ Text("Reset zoom") },{ m.menu = false; m.resetZoom(); m.hint("Zoom  100%") },
                        leadingIcon = { Icon(Icons.Rounded.ZoomOutMap,null) })
                    DropdownMenuItem({ Text("Gesture guide") },{ m.menu = false; m.panel = PlayerPanel.Help },
                        leadingIcon = { Icon(Icons.Rounded.TouchApp,null) })
                    DropdownMenuItem({ Text("Video details") },{ m.menu = false; m.panel = PlayerPanel.Info },
                        leadingIcon = { Icon(Icons.Rounded.Info,null) })
                }
            }
        }
        val mid = if (compact) (maxHeight-bottom+50.dp)/2 else minOf(maxHeight*.5f,maxHeight-bottom-48.dp)
        val small = maxWidth < 370.dp
        val rail = Modifier.displayCutoutPadding().padding(bottom = (maxHeight-mid*2).coerceAtLeast(0.dp))
            .padding(horizontal = edge)
        Column(Modifier.align(Alignment.CenterStart).then(rail)) {
            PlayerButton(Icons.Rounded.ScreenRotation,"Rotate screen") {
                m.landscape = !m.landscape
                m.interact()
            }
            PlayerButton(Icons.Rounded.BrightnessMedium,"Brightness") { m.panel = PlayerPanel.Brightness }
        }
        Column(Modifier.align(Alignment.CenterEnd).then(rail)) {
            PlayerButton(if (m.gain == 0f) Icons.AutoMirrored.Rounded.VolumeOff else Icons.AutoMirrored.Rounded.VolumeUp,
                "Volume") { m.panel = PlayerPanel.Volume }
            PlayerButton(Icons.Rounded.AspectRatio,"Change aspect ratio",click = m::nextFit)
        }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(horizontal = edge)
            .padding(bottom = if (compact) 1.dp else 10.dp)) {
            SeekControls(m)
            Row(Modifier.fillMaxWidth().height(if (compact) 48.dp else 62.dp),
                verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.SpaceBetween) {
                val normal = if (small) 22.dp else 27.dp
                @Composable fun RowScope.control(icon: ImageVector,label: String,enabled: Boolean = true,
                    color: Color = Color.White,size: Dp = normal,align: Alignment = Alignment.Center,action: ()->Unit) {
                    Box(Modifier.weight(1f),contentAlignment = if (small) Alignment.Center else align) {
                        PlayerButton(icon,label,size,enabled,color,action)
                    }
                }
                control(if (m.repeat == RepeatPolicy.One) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                    "Repeat mode",color = if (m.repeat == RepeatPolicy.Off) Color.White else PlayerBlue,
                    align = Alignment.CenterStart) {
                    m.repeat = RepeatPolicy.entries[(m.repeat.ordinal+1)%RepeatPolicy.entries.size]
                    m.hint(m.repeat.label)
                }
                control(Icons.Rounded.Replay10,"Back 10 seconds",m.duration > 0) { m.jump(-10_000) }
                control(Icons.Rounded.SkipPrevious,"Previous video",m.count > 1) { m.skip(-1) }
                control(when { m.ended -> Icons.Rounded.Replay; m.requested -> Icons.Rounded.Pause; else -> Icons.Rounded.PlayArrow },
                    if (m.requested) "Pause" else "Play",enabled = m.failure == null,
                    size = if (small) 34.dp else 42.dp,action = m::togglePlay)
                control(Icons.Rounded.SkipNext,"Next video",m.count > 1) { m.skip(1) }
                control(Icons.Rounded.Forward10,"Forward 10 seconds",m.duration > 0) { m.jump(10_000) }
                control(if (m.fullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                    if (m.fullscreen) "Exit fullscreen" else "Enter fullscreen",size = normal+4.dp,
                    align = Alignment.CenterEnd) {
                    m.fullscreen = !m.fullscreen
                    m.interact()
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekControls(m: PlaybackModel) {
    val shown = m.scrubbing ?: m.position
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().height(42.dp),verticalAlignment = Alignment.CenterVertically) {
            Slider(value = shown.toFloat(),valueRange = 0f..maxOf(1f,m.duration.toFloat()),enabled = m.duration > 0,
                onValueChange = { m.scrubbing = it.toLong() },
                onValueChangeFinished = { m.scrubbing?.let(m::seek) },
                modifier = Modifier.weight(1f).padding(start = 9.dp,end = 8.dp).semantics {
                    contentDescription = "Seek video"
                    stateDescription = "${playerTime(shown)} of ${playerTime(m.duration)}"
                },
                thumb = { Box(Modifier.size(if (m.scrubbing == null) 17.dp else 21.dp).background(PlayerBlue,CircleShape)) },
                track = {
                    val fraction = (shown.toFloat()/m.duration.coerceAtLeast(1)).coerceIn(0f,1f)
                    Canvas(Modifier.fillMaxWidth().height(4.dp)) {
                        val end = Offset(size.width,size.height/2)
                        val start = Offset(0f,size.height/2)
                        drawLine(Color.White.copy(.23f),start,end,size.height)
                        drawLine(PlayerBlue,start,end.copy(x = size.width*fraction),size.height)
                    }
                })
            Box(Modifier.height(44.dp).width(60.dp).semantics { contentDescription = "Playback speed" }
                .clickable { m.panel = PlayerPanel.Speed },contentAlignment = Alignment.Center) {
                Text(rate(m.speed),Modifier.border(1.4.dp,Color.White,CircleShape).padding(horizontal = 7.dp,vertical = 1.dp),
                    fontSize = 13.sp,fontWeight = FontWeight.Medium,maxLines = 1)
            }
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp,end = 68.dp),
            horizontalArrangement = Arrangement.SpaceBetween) {
            Text(playerTime(shown),fontSize = 13.sp)
            Text(playerTime(m.duration),fontSize = 13.sp)
        }
    }
}

@Composable
internal fun PlayerDialog(m: PlaybackModel, panel: PlayerPanel, light: Float) {
    val context = LocalContext.current
    val close = { m.panel = null; m.interact() }
    AlertDialog(onDismissRequest = close,
        title = { Text(when (panel) {
            PlayerPanel.Speed -> "Playback speed"
            PlayerPanel.Brightness -> "Brightness"
            PlayerPanel.Volume -> "Player volume"
            PlayerPanel.Help -> "Gestures"
            PlayerPanel.Info -> "Video details"
        }) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                when (panel) {
                    PlayerPanel.Speed -> {
                        Text(rate(m.speed),fontSize = 18.sp,color = PlayerBlue)
                        Slider(m.speed,{ m.setRate((it*20).roundToInt()/20f) },valueRange = .25f..3f)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(.25f,.5f,.75f,1f,1.25f,1.5f,1.75f,2f,2.5f,3f).forEach { speed ->
                                FilterChip(m.speed == speed,{ m.setRate(speed); close() },{ Text(rate(speed)) })
                            }
                        }
                    }
                    PlayerPanel.Volume,PlayerPanel.Brightness -> {
                        val volume = panel == PlayerPanel.Volume
                        val level = if (volume) m.gain else m.brightness.takeIf { it > 0 } ?: light
                        Text("${(level*100).roundToInt()}%",fontSize = 18.sp)
                        Slider(level,{ if (volume) m.volume(it) else m.light(it) })
                        Text(if (volume) "Use the phone’s volume keys for system volume."
                            else "The original brightness returns when you leave the player.")
                    }
                    PlayerPanel.Info -> Text(listOf(m.media.name,m.media.folder,
                        "${m.media.width} × ${m.media.height}  ·  ${playerTime(m.duration)}",
                        Formatter.formatFileSize(context,m.media.bytes),m.media.mime,"Video ${m.index+1} of ${m.count}")
                        .filter { it.isNotBlank() }.joinToString("\n\n"))
                    PlayerPanel.Help -> Text("Swipe up or down on the left for brightness and on the right for volume.\n\n"+
                        "Swipe sideways to seek. Double-tap either side to jump 10 seconds, or the center to play or pause.\n\n"+
                        "Pinch to zoom. Use two fingers to pan. Tap once to show or hide controls.\n\n"+
                        "Tap the lock to prevent accidental gestures. Tap the screen to reveal the unlock button.")
                }
            }
        },confirmButton = { TextButton(onClick = close) { Text("Done") } })
}
