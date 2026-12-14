package dev.luma.gallery

import android.graphics.BitmapFactory
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun LumaSplash(onFinished: () -> Unit) {
    val resources = LocalContext.current.resources
    // The source already has enough pixels for high-density displays.
    val mark = remember(resources) {
        BitmapFactory.decodeResource(resources,R.drawable.gallery_logo,BitmapFactory.Options().apply {
            inScaled = false
            inSampleSize = 2
        }).asImageBitmap()
    }
    val progress = remember { Animatable(0f) }
    val finish by rememberUpdatedState(onFinished)
    LaunchedEffect(Unit) {
        progress.animateTo(1f,tween(1050,easing = LinearEasing))
        finish()
    }
    fun phase(start: Float, end: Float) = FastOutSlowInEasing.transform(
        ((progress.value-start)/(end-start)).coerceIn(0f,1f)
    )

    BoxWithConstraints(Modifier.fillMaxSize().graphicsLayer { alpha = 1f-phase(.78f,1f) }
        .background(Color.Black).pointerInput(Unit) { detectTapGestures { finish() } },
        contentAlignment = Alignment.Center) {
        val side = minOf(146.dp,maxHeight * .4f,maxWidth * .54f)
        Canvas(Modifier.fillMaxSize()) {
            val reveal = phase(0f,.55f)
            val glow = center - Offset(0f,side.toPx() * .24f * reveal)
            drawRect(Brush.linearGradient(listOf(Color(0xff072921),Color(0xff031310),Color(0xff020908)),
                start = Offset.Zero,end = Offset(size.width,size.height)),alpha = reveal)
            drawRect(Brush.radialGradient(listOf(Color(0x7844e899),Color(0x3021ad79),Color.Transparent),
                center = glow,radius = side.toPx() * (1.1f + reveal * .55f)),alpha = reveal)
        }
        // Crop only the black margin baked into the square PNG.
        Image(mark,null,Modifier.size(side).graphicsLayer {
            val rise = phase(0f,.52f)
            translationY = -size.height * .24f * rise
            scaleX = 1f - .12f * rise
            scaleY = scaleX
        }.clip(RoundedCornerShape(28)).graphicsLayer {
            scaleX = 1.17f
            scaleY = scaleX
        })
        Text("Luma",Modifier.graphicsLayer {
            val reveal = phase(.12f,.52f)
            alpha = reveal
            translationY = side.toPx() * .2f + size.height/2 + 18.dp.toPx() + (1f-reveal)*14.dp.toPx()
        },maxLines = 1,style = TextStyle(
            brush = Brush.horizontalGradient(listOf(Color.White,Color(0xffb9ffda))),
            fontSize = 42.sp,fontWeight = FontWeight.SemiBold,letterSpacing = (-1.5).sp
        ))
    }
}
