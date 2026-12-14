@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class, androidx.media3.common.util.ExperimentalApi::class)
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

import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.AudioAttributes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.transformer.CompositionPlayer
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.*

@Composable
internal fun MoviePreview(session: VideoSession, project: VideoProject, modifier: Modifier) {
    val context = LocalContext.current
    var attempt by remember { mutableIntStateOf(0) }
    val player = remember(attempt) {
        CompositionPlayer.Builder(context.applicationContext)
            .setAudioAttributes(AudioAttributes.DEFAULT,true).build()
    }
    var configured by remember(player) { mutableStateOf<VideoProject?>(null) }
    var ready by remember(player) { mutableStateOf(false) }
    DisposableEffect(player) {
        val listener = object: Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                session.playing = false
                session.previewError = error.errorCodeName
            }
            override fun onPlaybackStateChanged(state: Int) {
                ready = state == Player.STATE_READY || state == Player.STATE_ENDED
                if (state == Player.STATE_ENDED) {
                    session.playing = false
                    configured?.let { session.clock(it.duration) }
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            player.release()
        }
    }
    LifecycleResumeEffect(player) {
        onPauseOrDispose {
            session.playing = false
            player.pause()
        }
    }
    LaunchedEffect(player,project) {
        session.previewError = null
        ready = false
        player.pause()
        try {
            val graph = withContext(Dispatchers.Default) { project.composition(preview = true) }
            withContext(Dispatchers.Main.immediate) {
                player.setComposition(graph,session.position)
                player.prepare()
                configured = project
            }
        } catch (error: Exception) {
            ensureActive()
            session.playing = false
            session.previewError = error.localizedMessage ?: "Cannot preview this format"
        }
    }
    LaunchedEffect(player,session.seekId) {
        if (configured == project && session.previewError == null) player.seekTo(session.position)
    }
    LaunchedEffect(player,session.playing,configured) {
        if (!session.playing || configured != project) {
            player.pause()
            return@LaunchedEffect
        }
        if (player.playbackState == Player.STATE_ENDED || session.position >= project.duration-1) {
            session.clock(0)
            player.seekTo(0)
        }
        player.play()
        while (isActive && session.playing) {
            if (player.isPlaying) session.clock(player.currentPosition)
            delay(50)
        }
    }
    Box(modifier.background(Color.Black),contentAlignment = Alignment.Center) {
        AndroidView(factory = { PlayerView(it).apply {
            useController = false
            setKeepContentOnPlayerReset(true)
        } },update = { it.player = player; it.keepScreenOn = session.playing },modifier = Modifier.fillMaxSize())
        val problem = session.previewError
        if (problem != null) {
            Column(Modifier.background(Color.Black.copy(.78f)).padding(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Preview unavailable",fontWeight = FontWeight.Bold)
                Text(problem,maxLines = 2,fontSize = 12.sp)
                TextButton(onClick = { attempt++ }) { Text("Retry preview") }
            }
        } else if (!ready) {
            LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.BottomCenter))
        }
    }
}
