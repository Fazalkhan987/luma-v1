package dev.luma.gallery

import android.content.ClipData
import android.content.ClipboardManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.*
import java.util.Locale

@Composable
internal fun ColorPicker(back: () -> Unit) {
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    var requested by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { result ->
        if (result != null) uri = result else if (uri == null) back()
    }
    val choose = { picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }
    LaunchedEffect(Unit) {
        if (!requested) {
            requested = true
            choose()
        }
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(66.dp).padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.AutoMirrored.Rounded.ArrowBack,"Back",back)
            Text("Color picker",Modifier.weight(1f),fontSize = 23.sp,fontWeight = FontWeight.Bold,
                maxLines = 1,overflow = TextOverflow.Ellipsis)
            TextButton(onClick = choose) { Text(if (uri == null) "Choose image" else "Change image") }
        }
        uri?.let { key(it) { ColorPickerPhoto(it) } }
    }
}

@Composable
internal fun ColorPickerPhoto(uri: Uri) {
    val context = LocalContext.current
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(uri) {
        try {
            bitmap = withContext(Dispatchers.IO) { decodePhoto(context,uri,4096).bitmap }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            failed = true
        } catch (_: OutOfMemoryError) {
            failed = true
        }
    }
    val photo = bitmap
    when {
        failed -> Notice(Icons.Rounded.BrokenImage,"Couldn't open image","Use Change image to choose another photo.")
        photo == null -> Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        else -> ColorSampler(photo)
    }
}

@Composable
private fun ColorSampler(photo: Bitmap) {
    var x by rememberSaveable { mutableFloatStateOf(.5f) }
    var y by rememberSaveable { mutableFloatStateOf(.5f) }
    val pixel = photo.getPixel((x * photo.width).toInt().coerceAtMost(photo.width - 1),
        (y * photo.height).toInt().coerceAtMost(photo.height - 1))
    BoxWithConstraints(Modifier.fillMaxSize().padding(start = 16.dp,end = 16.dp,bottom = 16.dp)) {
        val image: @Composable (Modifier) -> Unit = { modifier ->
            SamplingCanvas(photo,x,y,modifier) { u,v -> x = u; y = v }
        }
        if (maxWidth > maxHeight) {
            val panelWidth = minOf(maxWidth * .48f,340.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                image(Modifier.weight(1f).fillMaxHeight())
                ColorReadout(pixel,Modifier.width(panelWidth))
            }
        } else {
            val panelHeight = maxHeight * .5f
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                image(Modifier.weight(1f).fillMaxWidth())
                ColorReadout(pixel,Modifier.fillMaxWidth().heightIn(max = panelHeight))
            }
        }
    }
}

@Composable
private fun SamplingCanvas(photo: Bitmap, x: Float, y: Float, modifier: Modifier, pick: (Float,Float) -> Unit) {
    val image = remember(photo) { photo.asImageBitmap() }
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainer,RoundedCornerShape(22.dp)),
        contentAlignment = Alignment.Center) {
        // Limit the touch target to the fitted image so the margins never yield a color.
        Canvas(Modifier.aspectRatio(photo.width.toFloat() / photo.height)
            .semantics { contentDescription = "Color picker image" }
            .pointerInput(photo) {
                awaitEachGesture {
                    var change = awaitFirstDown()
                    while (true) {
                        pick((change.position.x / size.width).coerceIn(0f,1f),
                            (change.position.y / size.height).coerceIn(0f,1f))
                        change.consume()
                        if (!change.pressed) break
                        change = awaitPointerEvent().changes.firstOrNull { it.id == change.id } ?: break
                    }
                }
            }) {
            drawImage(image,dstSize = IntSize(size.width.toInt(),size.height.toInt()))
            val point = Offset(x * size.width,y * size.height)
            drawCircle(Color.Black,12.dp.toPx(),point,style = Stroke(4.dp.toPx()))
            drawCircle(Color.White,12.dp.toPx(),point,style = Stroke(2.dp.toPx()))
            drawCircle(Color.Black,2.dp.toPx(),point)
            drawCircle(Color.White,1.dp.toPx(),point)
        }
    }
}

@Composable
private fun ColorReadout(pixel: Int, modifier: Modifier) {
    val rgb = pixel and 0xFFFFFF
    Column(modifier.verticalScroll(rememberScrollState()),horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Tap or drag on the image to pick a color",style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(10.dp))
        Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainer,RoundedCornerShape(22.dp))
            .padding(12.dp),verticalAlignment = Alignment.CenterVertically) {
            val shape = RoundedCornerShape(14.dp)
            Box(Modifier.size(64.dp,96.dp).background(Color(rgb or 0xFF000000.toInt()),shape)
                .border(1.dp,MaterialTheme.colorScheme.outlineVariant,shape))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                ColorCode("HEX",String.format(Locale.ROOT,"#%06X",rgb))
                HorizontalDivider()
                ColorCode("RGB","rgb(${rgb shr 16}, ${rgb shr 8 and 255}, ${rgb and 255})")
            }
        }
    }
}

@Composable
private fun ColorCode(label: String, value: String) {
    val context = LocalContext.current
    Row(Modifier.fillMaxWidth().clickable(onClickLabel = "Copy $label") {
        context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label,value))
        if (Build.VERSION.SDK_INT < 33) Toast.makeText(context,"$label copied",Toast.LENGTH_SHORT).show()
    }.heightIn(min = 56.dp),verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label,style = MaterialTheme.typography.labelSmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value,fontFamily = FontFamily.Monospace,fontWeight = FontWeight.SemiBold,fontSize = 15.sp)
        }
        Icon(Icons.Rounded.ContentCopy,"Copy $label",Modifier.padding(horizontal = 6.dp),
            tint = MaterialTheme.colorScheme.primary)
    }
}
