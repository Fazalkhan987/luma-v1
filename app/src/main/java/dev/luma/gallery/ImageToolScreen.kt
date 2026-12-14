package dev.luma.gallery

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickMultipleVisualMedia
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private fun shareImages(context: Context, saved: List<Uri>) {
    val send = Intent(if (saved.size == 1) Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply {
        type = context.contentResolver.getType(saved.first()) ?: "image/*"
        if (saved.size == 1) putExtra(Intent.EXTRA_STREAM,saved.first())
        else putParcelableArrayListExtra(Intent.EXTRA_STREAM,ArrayList(saved))
        clipData = ClipData.newUri(context.contentResolver,"Luma",saved.first()).apply {
            saved.drop(1).forEach { addItem(ClipData.Item(it)) }
        }
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send,"Share images"))
}

internal data class ImageCopy(val uri: Uri, val summary: String? = null)
private data class ExportResult(val saved: List<Uri>, val details: List<String>)

@Composable
internal fun ImageToolScreen(
    gallery: GalleryModel, back: () -> Unit, title: String, icon: ImageVector, description: String,
    count: Int, limit: Int, add: (List<Uri>) -> Unit,
    copies: Int, saveLabel: String, saveOne: suspend (Int) -> ImageCopy,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableIntStateOf(0) }
    var stop by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<ExportResult?>(null) }
    var confirm by remember { mutableStateOf(false) }
    val remaining = limit - count
    val contract = remember(remaining) { PickMultipleVisualMedia(remaining.coerceAtLeast(2)) }
    val multiple = rememberLauncherForActivityResult(contract) { picked ->
        if (picked.size > remaining) gallery.report("Choose up to $remaining more photos.")
        else if (picked.isNotEmpty()) add(picked)
    }
    val single = rememberLauncherForActivityResult(remember { PickVisualMedia() }) { it?.let { uri -> add(listOf(uri)) } }
    val choose = {
        val request = PickVisualMediaRequest(PickVisualMedia.ImageOnly)
        if (remaining == 1) single.launch(request) else multiple.launch(request)
    }
    val close = { if (count > 0) confirm = true else back() }
    BackHandler { close() }
    if (confirm) AlertDialog(onDismissRequest = { confirm = false },
        title = { Text("Leave $title?") },text = { Text("Unsaved changes will be lost. Your photos will stay unchanged.") },
        confirmButton = { TextButton(onClick = back) { Text("Leave") } },
        dismissButton = { TextButton(onClick = { confirm = false }) { Text("Stay") } })
    if (progress > 0) AlertDialog(onDismissRequest = {},
        title = { Text(if (stop) "Finishing current image…" else "Saving $progress of $copies") },
        text = { LinearProgressIndicator(Modifier.fillMaxWidth()) },
        confirmButton = {
            if (progress < copies) TextButton(onClick = { stop = true },enabled = !stop) { Text("Stop after this image") }
        })
    result?.let { report ->
        AlertDialog(onDismissRequest = { result = null },title = {
            Text(if (report.saved.isEmpty()) "No copies saved" else "${report.saved.size} of $copies saved")
        },text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (report.saved.isNotEmpty()) Text("Saved in Pictures/Luma")
                if (report.saved.isNotEmpty()) OutlinedButton(onClick = {
                    try { shareImages(context,report.saved) }
                    catch (_: Exception) { gallery.report("Could not share these copies.") }
                }) { Text("Share saved copies") }
                report.details.forEach { Text(it,style = MaterialTheme.typography.bodyMedium) }
            }
        },confirmButton = { TextButton(onClick = { result = null }) { Text("Keep editing") } },
            dismissButton = { TextButton(onClick = back) { Text("Done") } })
    }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(end = 12.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.AutoMirrored.Rounded.ArrowBack,"Back",close)
            Text(title,Modifier.weight(1f),style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.Bold)
            if (count > 0 && remaining > 0) IconAction(Icons.Rounded.AddPhotoAlternate,"Add photos",choose)
            if (count > 0) Button(enabled = copies > 0 && progress == 0,onClick = {
                stop = false
                progress = 1
                scope.launch {
                    val saved = mutableListOf<Uri>()
                    val details = mutableListOf<String>()
                    try {
                        for (i in 0 until copies) {
                            if (stop) {
                                details += "Stopped with ${copies-i} remaining."
                                break
                            }
                            progress = i+1
                            try {
                                val copy = withContext(Dispatchers.IO) { saveOne(i) }
                                saved += copy.uri
                                copy.summary?.let { details += "Image ${i+1}  ·  $it" }
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: OutOfMemoryError) {
                                details += "Image ${i+1} needs more memory. Choose a smaller size."
                            } catch (e: Exception) {
                                details += "Image ${i+1} failed. ${e.localizedMessage ?: "Check the photo and available space."}"
                            }
                        }
                        if (saved.isNotEmpty()) gallery.refresh()
                        result = ExportResult(saved,details)
                    } finally { progress = 0 }
                }
            },contentPadding = PaddingValues(horizontal = 14.dp)) { Text(saveLabel) }
        }
        if (count == 0) Notice(icon,title,description) {
            Button(onClick = choose) { Text("Choose photos") }
        } else content()
    }
}
