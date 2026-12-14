@file:androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
package dev.luma.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.pager.*
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.viewinterop.AndroidView

import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.media3.common.*
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import java.text.SimpleDateFormat
import java.util.*

@Composable
fun Viewer(list: List<Media>, focus: String, select: (String)->Unit, lib: Library, vm: GalleryModel,
           requests: Requests, options: Options, back: ()->Unit, hide: (List<Media>)->Unit, navigate: (String)->Unit) {
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = list.indexOfFirst { it.key == focus }.coerceAtLeast(0)) { list.size }
    val current = list.getOrNull(pager.currentPage) ?: list.last()
    val tag = lib.tags[current.key]
    var bars by rememberSaveable { mutableStateOf(true) }
    var more by remember(current.key) { mutableStateOf(false) }
    var setAs by remember(current.key) { mutableStateOf(false) }
    var details by remember(current.key) { mutableStateOf(false) }
    var moving by remember(current.key) { mutableStateOf(false) }

    LaunchedEffect(current.key) { select(current.key) }
    val play = { select(current.key); navigate("Player") }
    if (moving) MoveDialog(listOf(current),lib,vm,requests) { moving = false }

    if (details) FileDetailsDialog(current) { details = false }
    if (setAs) SetAsDialog(current, vm) { setAs = false }
    BackHandler(!bars) { bars = true }
    val overlayColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f)
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        HorizontalPager(pager,Modifier.fillMaxSize(),key = { list[it].key }) { index ->
            val item = list[index]
            Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) {
                if (item.video && options.autoplay && index == pager.settledPage) {
                    VideoSurface(item,false)
                } else Zoom(item) { bars = !bars }
                if (item.video) {
                    IconButton(onClick = play,modifier = Modifier.size(74.dp).background(Color.Black.copy(.45f),
                        androidx.compose.foundation.shape.CircleShape)) {
                        Icon(if (options.autoplay) Icons.Rounded.Fullscreen else Icons.Rounded.PlayArrow,
                            "Open player",Modifier.size(48.dp),Color.White)
                    }
                }
            }
        }
        if (bars) Surface(Modifier.align(Alignment.TopCenter), color = overlayColor, contentColor = MaterialTheme.colorScheme.onSurface) {
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .height(66.dp),verticalAlignment = Alignment.CenterVertically) {
                IconAction(Icons.AutoMirrored.Rounded.ArrowBack,"Back",back)
                Column(Modifier.weight(1f)) {
                    Text(SimpleDateFormat("MMMM d, yyyy",Locale.getDefault()).format(Date(current.time)),fontWeight = FontWeight.Bold)
                    Text(SimpleDateFormat("HH:mm",Locale.getDefault()).format(Date(current.time)),
                        style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { vm.change(listOf(current),"favorite") }) {
                    if (tag?.favorite == true) Icon(Icons.Rounded.Favorite,"Remove favorite",tint = Color(0xFFFF627B))
                    else Icon(Icons.Rounded.FavoriteBorder,"Add favorite")
                }
            }
        }
        if (bars) Surface(Modifier.align(Alignment.BottomCenter), color = overlayColor, contentColor = MaterialTheme.colorScheme.onSurface) {
            Row(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .height(74.dp)) {
                @Composable fun RowScope.action(icon: ImageVector, text: String, click: ()->Unit) {
                    Column(Modifier.weight(1f).fillMaxHeight().clickable(onClick = click),
                        horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                        Icon(icon,null)
                        Text(text,Modifier.padding(top = 4.dp),fontSize = 12.sp,fontWeight = FontWeight.SemiBold)
                    }
                }
                action(Icons.Rounded.Lock,"Hide") { hide(listOf(current)) }
                action(Icons.Rounded.DeleteOutline,"Delete") { requests.ask(Operation.TRASH,listOf(current)) }
                action(if (current.video) Icons.Rounded.ContentCut else Icons.Rounded.Edit,
                    "Edit") { select(current.key); navigate("Editor") }
                action(Icons.Rounded.Share,"Share") { share(context,current,vm) }
                action(Icons.Rounded.MoreVert,"More") { more = true }
                Box {
                    DropdownMenu(more,{ more = false }) {
                        for (action in ViewerAction.entries) {
                            DropdownMenuItem({ Text(action.title) }, {
                                more = false
                                if (action == ViewerAction.SET_AS && !current.video) setAs = true
                                else action.launch(context, current, vm)
                            }, leadingIcon = {
                                Icon(when (action) {
                                    ViewerAction.SET_AS -> Icons.Rounded.Wallpaper
                                    ViewerAction.OPEN_WITH -> Icons.AutoMirrored.Rounded.OpenInNew
                                }, null)
                            })
                        }
                        DropdownMenuItem({ Text("Move to album or folder") },{ more = false; moving = true },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) })
                        DropdownMenuItem({ Text("File details") },{ more = false; details = true },
                            leadingIcon = { Icon(Icons.Rounded.Info, null) })
                    }
                }
            }
        }
    }
}

@Composable
private fun Zoom(item: Media,tap: ()->Unit) {
    var scale by remember { mutableFloatStateOf(1f) }
    var offset by remember { mutableStateOf(Offset.Zero) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth
        val h = constraints.maxHeight
        val transform = rememberTransformableState { zoom,pan,_ ->
            scale = (scale*zoom).coerceIn(1f,6f)
            val dx = w*(scale-1)/2
            val dy = h*(scale-1)/2
            offset = Offset((offset.x+pan.x).coerceIn(-dx,dx),(offset.y+pan.y).coerceIn(-dy,dy))
        }
        AsyncImage(item.uri,item.name,Modifier.fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(onTap = { tap() },onDoubleTap = {
                    scale = if (scale == 1f) 2.5f else 1f
                    offset = (Offset(w/2f,h/2f)-it)*(scale-1)
                })
            }.transformable(state = transform,canPan = { scale > 1f })
            .graphicsLayer { scaleX = scale; scaleY = scale; translationX = offset.x; translationY = offset.y },
            contentScale = ContentScale.Fit)
    }
}



@Composable
fun VideoSurface(media: Media,controls: Boolean, seek: Long = 0L, autoplay: Boolean = true) {
    val context = LocalContext.current
    var position by rememberSaveable(media.key) { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf(false) }
    val player = remember(media.key) {
        ExoPlayer.Builder(context).build().apply {
            setMediaItem(MediaItem.fromUri(media.uri))
            if (!controls) volume = 0f
            setAudioAttributes(AudioAttributes.DEFAULT,controls)
            addListener(object: androidx.media3.common.Player.Listener {
                override fun onPlayerError(e: PlaybackException) { error = true }
            })
            seekTo(position)
            prepare()
        }
    }
    LaunchedEffect(seek) { if (!autoplay) player.seekTo(seek) }
    LifecycleResumeEffect(player) {
        player.playWhenReady = autoplay
        onPauseOrDispose { position = player.currentPosition; player.pause() }
    }
    DisposableEffect(player) { onDispose { player.release() } }
    AndroidView(factory = { PlayerView(it).apply { useController = controls; this.player = player } },
        modifier = Modifier.fillMaxSize(),update = { it.player = player })
    if (error) Text("Unable to play this video",color = Color.White,modifier = Modifier.padding(48.dp))
}
