package dev.luma.gallery

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.ui.graphics.vector.ImageVector
import android.text.format.Formatter
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import kotlinx.coroutines.*

internal enum class BatchTool(val title: String, val action: String, val icon: ImageVector, val description: String) {
    Converter("Image format converter","Convert",Icons.Rounded.Transform,
        "Convert up to 30 photos at once. Preview the result, choose a size and save separate copies."),
    Compressor("Image compressor","Compress",Icons.Rounded.Compress,
        "Set a file size limit or choose the quality for up to 30 photos. Preview the savings before saving."),
    Resizer("Image resizer","Resize",Icons.Rounded.AspectRatio,
        "Resize up to 30 photos by pixels or percentage. Keep proportions, crop to fill, add padding or stretch.")
}

@Composable
private fun PhotoPreviewDialog(uri: Uri, info: PhotoInfo, task: PhotoTask, close: () -> Unit) {
    val context = LocalContext.current
    var original by remember { mutableStateOf(false) }
    var preview by remember { mutableStateOf<Pair<Bitmap,EncodedPhoto>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(uri,task) {
        try {
            preview = withContext(Dispatchers.IO) {
                withEncodedPhoto(context,uri,info,task) { file,result ->
                    decodePhoto(context,Uri.fromFile(file),1200).bitmap to result
                }
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { error = e.localizedMessage ?: "Could not create preview." }
        catch (_: OutOfMemoryError) { error = "Not enough memory. Choose a smaller size." }
    }
    AlertDialog(onDismissRequest = close,title = { Text("${task.output.format.title} preview") },
        text = {
            val result = preview
            when {
                error != null -> Text(error.orEmpty())
                result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                else -> Column(Modifier.verticalScroll(rememberScrollState())) {
                    Strip {
                        Choice("Original",original) { original = true }
                        Choice("Result",!original) { original = false }
                    }
                    val frame = Modifier.fillMaxWidth().height(265.dp)
                    if (original) AsyncImage(uri,"Original image",frame)
                    else Image(result.first.asImageBitmap(),"Output preview",frame)
                    Text(if (original) info.label(context) else result.second.summary(context,info))
                    if (task.compression?.smallerOnly == true &&
                        (info.bytes == null || result.second.bytes >= info.bytes)) {
                        Text("This image will be skipped by Only save smaller copies.",color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },confirmButton = { TextButton(onClick = close) { Text("Close") } })
}

private fun PhotoInfo.label(context: Context) =
    "$type  ·  $width × $height px" + (bytes?.let { "  ·  " + Formatter.formatFileSize(context,it) } ?: "")

@Composable
internal fun BatchImageScreen(tool: BatchTool, gallery: GalleryModel, back: () -> Unit) {
    val context = LocalContext.current
    var photos by remember { mutableStateOf(emptyList<Uri>()) }
    var selected by remember { mutableIntStateOf(0) }
    var output by remember { mutableStateOf(when (tool) {
        BatchTool.Compressor -> ImageOutput(quality = 75)
        BatchTool.Resizer -> ImageOutput(format = ImageFormat.PNG)
        BatchTool.Converter -> ImageOutput()
    }) }
    var resize by remember { mutableStateOf(ResizeSpec()) }
    var compression by remember { mutableStateOf(CompressionSpec(target = 500_000L)) }
    var edge by remember { mutableStateOf<Int?>(null) }
    var preview by remember { mutableStateOf(false) }
    val inputs = photos
    val settings = output
    val size = edge
    val task = when (tool) {
        BatchTool.Converter -> PhotoTask(settings,size)
        BatchTool.Resizer -> PhotoTask(settings,resize = resize)
        BatchTool.Compressor -> PhotoTask(settings,size,compression = compression)
    }
    val current = inputs.getOrNull(selected)
    val metadata by key(current) {
        produceState<Result<PhotoInfo>?>(null,current) {
            if (current != null) value = withContext(Dispatchers.IO) {
                try { Result.success(photoInfo(context,current)) }
                catch (e: CancellationException) { throw e }
                catch (e: Exception) { Result.failure(e) }
                catch (e: OutOfMemoryError) { Result.failure(e) }
            }
        }
    }
    val info = metadata?.getOrNull()
    var error: String? = null
    val plan = try {
        task.resize?.plan(info?.width ?: 1,info?.height ?: 1)
    } catch (e: IllegalArgumentException) {
        error = e.message
        null
    }
    if (task.compression?.target?.let { it !in 1000L..100_000_000L } == true) {
        error = "Enter a file size from 1 to 100000 KB."
    }
    ImageToolScreen(gallery,back,tool.title,tool.icon,tool.description,
        inputs.size,30,{ photos = (photos + it).distinct() },if (error == null) inputs.size else 0,tool.action,
        { index -> processPhoto(context,inputs[index],task) }) {
        val uri = inputs[selected]
        if (preview && info != null) PhotoPreviewDialog(uri,info,task) { preview = false }
        Column(Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${inputs.size} of 30 selected",fontWeight = FontWeight.SemiBold)
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(inputs,key = { _,item -> item.toString() }) { i, item ->
                    val shape = RoundedCornerShape(14.dp)
                    AsyncImage(item,"Photo ${i+1}",Modifier.size(76.dp).clip(shape).clickable { selected = i }
                        .then(if (selected == i) Modifier.border(3.dp,MaterialTheme.colorScheme.primary,shape) else Modifier),
                        contentScale = ContentScale.Crop)
                }
            }
            Surface(color = MaterialTheme.colorScheme.surfaceContainer,shape = RoundedCornerShape(20.dp)) {
                Column(Modifier.padding(12.dp)) {
                    AsyncImage(uri,"Original image",Modifier.fillMaxWidth().height(165.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(info?.name ?: "Photo ${selected+1}",maxLines = 1,overflow = TextOverflow.Ellipsis,
                                fontWeight = FontWeight.SemiBold)
                            Text(info?.label(context) ?: if (metadata == null) "Reading photo…" else "Cannot open photo",
                                style = MaterialTheme.typography.bodySmall)
                        }
                        IconAction(Icons.Rounded.RemoveCircleOutline,"Remove photo") {
                            photos = inputs.filterIndexed { i,_ -> i != selected }
                            selected = selected.coerceAtMost(photos.lastIndex).coerceAtLeast(0)
                        }
                    }
                }
            }
            when (tool) {
                BatchTool.Compressor -> CompressionControls(compression,settings,{ compression = it }) {
                    output = output.copy(quality = it)
                }
                BatchTool.Resizer -> ResizeControls(resize,if (info != null) plan else null) { resize = it }
                BatchTool.Converter -> Unit
            }
            error?.let { Text(it,color = MaterialTheme.colorScheme.error) }
            Text("Output format",fontWeight = FontWeight.SemiBold)
            OutputControls(settings,true,lossyOnly = tool == BatchTool.Compressor,
                autoQuality = task.compression?.target != null) { output = it }
            if (tool != BatchTool.Resizer) {
                Text("Longest side",fontWeight = FontWeight.SemiBold)
                Strip {
                    Choice("Original",size == null) { edge = null }
                    listOf(4096,2560,1920,1280,800,480).forEach { px ->
                        Choice("$px px",size == px) { edge = px }
                    }
                }
            }
            Text("Settings apply to all selected photos. Copies use sRGB and omit metadata. Animated images save as a single frame.",
                style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { preview = true },enabled = error == null && info != null,
                modifier = Modifier.fillMaxWidth()) { Text("Preview image & file size") }
            Spacer(Modifier.height(12.dp))
        }
    }
}
