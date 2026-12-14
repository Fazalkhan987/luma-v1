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

import android.content.pm.ActivityInfo
import android.graphics.Matrix
import android.provider.Settings
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay

internal val PlayerBlue = Color(0xff39a5ff)

@Composable
internal fun Player(media: Media, videos: List<Media>, back: ()->Unit) {
    val app = LocalContext.current.applicationContext
    val model = viewModel<PlaybackModel>(key = media.key) { PlaybackModel(app,media) }
    LaunchedEffect(model,videos) { model.playlist(videos) }
    PlayerScreen(model,back)
}

@Composable
private fun PlayerWindow(m: PlaybackModel) {
    val activity = checkNotNull(LocalActivity.current)
    val window = activity.window
    val controller = remember(activity) { WindowCompat.getInsetsController(window,window.decorView) }
    val original = rememberSaveable { activity.requestedOrientation }
    val brightness = remember(activity) { window.attributes.screenBrightness }
    val bars = WindowInsetsCompat.Type.systemBars()
    DisposableEffect(activity) {
        val behavior = controller.systemBarsBehavior
        val lightStatus = controller.isAppearanceLightStatusBars
        val lightNav = controller.isAppearanceLightNavigationBars
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose {
            controller.show(bars)
            controller.systemBarsBehavior = behavior
            controller.isAppearanceLightStatusBars = lightStatus
            controller.isAppearanceLightNavigationBars = lightNav
            window.attributes = window.attributes.apply { screenBrightness = brightness }
            if (!activity.isChangingConfigurations && !activity.isFinishing) activity.requestedOrientation = original
        }
    }
    LaunchedEffect(activity,m.landscape) {
        activity.requestedOrientation = if (m.landscape) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
    }
    LaunchedEffect(m.brightness,activity) {
        if (m.brightness >= 0) window.attributes = window.attributes.apply { screenBrightness = m.brightness }
    }
    LifecycleResumeEffect(m) {
        m.foreground(true)
        if (m.fullscreen) controller.hide(bars) else controller.show(bars)
        onPauseOrDispose { m.foreground(false) }
    }
    LaunchedEffect(m.fullscreen,activity) {
        controller.isAppearanceLightStatusBars = false
        controller.isAppearanceLightNavigationBars = false
        if (m.fullscreen) controller.hide(bars) else controller.show(bars)
    }
}

@Composable
internal fun PlayerScreen(m: PlaybackModel, back: ()->Unit) {
    PlayerWindow(m)
    val context = LocalContext.current
    val systemLight = remember(context) {
        runCatching { Settings.System.getInt(context.contentResolver,Settings.System.SCREEN_BRIGHTNESS,128)/255f }
            .getOrDefault(.5f).coerceIn(.01f,1f)
    }
    BackHandler {
        when {
            m.locked -> { m.visible = true; m.hint("Tap the lock to unlock") }
            m.panel != null -> m.panel = null
            else -> back()
        }
    }
    val idle = m.visible && (m.requested || m.locked) && !m.dragging &&
        m.panel == null && !m.menu && m.scrubbing == null && !m.buffering
    LaunchedEffect(idle,m.touchId) {
        if (idle) {
            delay(if (m.locked) 2200 else 4000)
            m.visible = false
        }
    }
    LaunchedEffect(m.feedback,m.dragging) {
        if (!m.dragging && m.feedback != null) {
            delay(1100)
            m.feedback = null
        }
    }
    MaterialTheme(colorScheme = studioColors) {
        CompositionLocalProvider(LocalContentColor provides Color.White) {
            Box(Modifier.fillMaxSize().background(Color.Black)) {
                Box(Modifier.fillMaxSize().then(if (m.fullscreen) Modifier else Modifier.systemBarsPadding()).clipToBounds()) {
                    VideoTexture(m)
                    Box(Modifier.fillMaxSize().playbackGestures(m,systemLight))
                    if (m.buffering && m.feedback == null)
                        CircularProgressIndicator(Modifier.align(Alignment.Center).size(42.dp),color = PlayerBlue,strokeWidth = 3.dp)
                    m.failure?.let { message ->
                        Column(Modifier.align(Alignment.Center),horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Unable to play video",fontWeight = FontWeight.SemiBold)
                            Text(message,fontSize = 12.sp)
                            TextButton(onClick = m::retry) { Text("Retry") }
                        }
                    }
                    AnimatedVisibility(m.visible && !m.locked,enter = fadeIn(tween(130)),
                        exit = if (m.locked) ExitTransition.None else fadeOut(tween(210))) {
                        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                            0f to Color.Black.copy(.72f),.32f to Color.Transparent,
                            .5f to Color.Transparent,1f to Color.Black.copy(.85f)
                        ))) {
                            PlaybackControls(m,back)
                        }
                    }
                    if (m.visible && m.locked) {
                        Box(Modifier.align(Alignment.TopEnd).displayCutoutPadding().padding(12.dp)
                            .background(Color.Black.copy(.65f),CircleShape)) {
                            PlayerButton(Icons.Rounded.Lock,"Unlock controls",click = m::toggleLock)
                        }
                    }
                    m.feedback?.takeIf { m.panel == null }?.let { cue ->
                        Column(Modifier.align(Alignment.Center).clip(RoundedCornerShape(18.dp))
                            .background(Color.Black.copy(.8f)).padding(horizontal = 20.dp,vertical = 13.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(cue.text,fontSize = 17.sp,fontWeight = FontWeight.SemiBold)
                            cue.level?.let { value ->
                                LinearProgressIndicator(progress = { value },color = PlayerBlue,trackColor = Color.DarkGray,
                                    modifier = Modifier.padding(top = 10.dp).width(155.dp))
                            }
                        }
                    }
                }
            }
            m.panel?.let { PlayerDialog(m,it,systemLight) }
        }
    }
}

@Composable
private fun VideoTexture(m: PlaybackModel) {
    AndroidView(factory = { context ->
        TextureView(context).apply {
            isOpaque = false
            m.engine.setVideoTextureView(this)
        }
    },modifier = Modifier.fillMaxSize(),onRelease = { m.engine.clearVideoTextureView(it) },
        update = { view ->
            view.keepScreenOn = m.requested && !m.ended && m.failure == null
            val ratio = m.ratio
            val rotation = m.rotation
            val fit = m.fit
            val zoom = m.zoom
            val offset = m.offset
            fun updateMatrix() {
                val w = view.width
                val h = view.height
                if (w <= 0 || h <= 0) return
                val bounds = videoBounds(w,h,ratio,rotation,fit,zoom)
                val swap = rotation%2 != 0
                val sx = (if (swap) bounds.height else bounds.width)/w
                val sy = (if (swap) bounds.width else bounds.height)/h
                view.setTransform(Matrix().apply {
                    setScale(sx,sy,w/2f,h/2f)
                    postRotate(rotation*90f,w/2f,h/2f)
                    postTranslate(offset.x.coerceIn(-bounds.extraX,bounds.extraX),
                        offset.y.coerceIn(-bounds.extraY,bounds.extraY))
                })
            }
            (view.tag as? android.view.View.OnLayoutChangeListener)?.let(view::removeOnLayoutChangeListener)
            val listener = android.view.View.OnLayoutChangeListener { _,_,_,_,_,_,_,_,_ -> updateMatrix() }
            view.tag = listener
            view.addOnLayoutChangeListener(listener)
            updateMatrix()
        })
}
