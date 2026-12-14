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

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.animation.*
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.lifecycle.viewmodel.compose.viewModel

internal val studioColors = darkColorScheme(
    background = Color(0xff101115), surface = Color(0xff202126), primary = Color(0xff99c6ff),
    onPrimary = Color(0xff052e57), secondaryContainer = Color(0xff25476c),
    onSecondaryContainer = Color(0xffd9eaff), surfaceContainer = Color(0xff292b32)
)

@Composable
fun PhotoStudio(item: Media, gallery: GalleryModel, back: ()->Unit) {
    val app = LocalContext.current.applicationContext
    val model = viewModel<StudioModel>(key = item.key) { StudioModel(app,item.uri) }
    LaunchedEffect(model.saved) {
        if (model.saved != null) {
            gallery.refresh()
            gallery.report("Copy saved in Pictures/Luma")
            back()
        }
    }
    StudioScreen(model,back)
}

@Composable
internal fun StudioScreen(model: StudioModel, back: ()->Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    var comparing by remember { mutableStateOf(false) }
    var textOpen by rememberSaveable { mutableStateOf(false) }
    var changeText by rememberSaveable { mutableStateOf(false) }
    val picker = rememberLauncherForActivityResult(PickVisualMedia()) { uri -> uri?.let { model.importImage(it) } }
    val tool = model.tool
    val close = {
        if (!model.saving) {
            model.finish()
            if (tool != null) model.tool = null
            else if (model.canUndo) confirm = true
            else back()
        }
    }
    BackHandler { close() }
    MaterialTheme(colorScheme = studioColors) {
        if (confirm) AlertDialog(onDismissRequest = { confirm = false },
            title = { Text("Discard edits?") },text = { Text("Your original photo will stay unchanged.") },
            confirmButton = { TextButton(onClick = back) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Keep editing") } })
        model.error?.let { reason ->
            val dismiss = { model.error = null; if (model.source == null) back() }
            AlertDialog(onDismissRequest = dismiss,title = { Text("Couldn’t complete this edit") },
                text = { Text(reason) },confirmButton = { TextButton(onClick = dismiss) { Text("OK") } })
        }
        if (textOpen) TextLayerDialog(model,changeText) { textOpen = false }
        Surface(color = MaterialTheme.colorScheme.background,modifier = Modifier.fillMaxSize()) {
            Column {
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = close,enabled = !model.saving) {
                        Icon(if (tool == null) Icons.Rounded.Close else Icons.AutoMirrored.Rounded.ArrowBack,"Back")
                    }
                    Spacer(Modifier.weight(1f))
                    IconButton(enabled = model.canUndo && !model.saving,onClick = { model.undo() }) {
                        Icon(Icons.AutoMirrored.Rounded.Undo,"Undo")
                    }
                    IconButton(enabled = model.canRedo && !model.saving,onClick = { model.undo(true) }) {
                        Icon(Icons.AutoMirrored.Rounded.Redo,"Redo")
                    }
                    Box(Modifier.size(48.dp).semantics {
                        contentDescription = "Hold for original"
                        onClick("Toggle comparison") { comparing = !comparing; true }
                    }.pointerInput(Unit) {
                        detectTapGestures(onPress = {
                            comparing = true
                            try { tryAwaitRelease() } finally { comparing = false }
                        })
                    },contentAlignment = Alignment.Center) { Icon(Icons.Rounded.Compare,null) }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = model::save,enabled = model.source != null && !model.saving && !model.loadingImage,
                        contentPadding = PaddingValues(horizontal = 14.dp)) {
                        Text(if (model.saving) "Saving…" else "Save copy",maxLines = 1)
                    }
                }
                if (model.source == null) {
                    Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                } else BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val wide = maxWidth > maxHeight*1.25f
                    val select: (Tool)->Unit = {
                        model.finish()
                        when (it) {
                            Tool.Add -> picker.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly))
                            Tool.Text -> { changeText = false; textOpen = true }
                            else -> {
                                model.tool = it
                                if (it == Tool.Layers && model.current == null) model.selected = model.edit.layers.lastOrNull()?.id
                            }
                        }
                    }
                    val panel: @Composable ()->Unit = {
                        Surface(color = MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(topStart = 22.dp,topEnd = 22.dp)) {
                            Column(Modifier.fillMaxWidth().animateContentSize()) {
                                if (tool != null) {
                                    Row(Modifier.fillMaxWidth().padding(start = 18.dp,end = 8.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text(tool.name,fontWeight = FontWeight.SemiBold,fontSize = 17.sp,modifier = Modifier.weight(1f))
                                        TextButton(onClick = close) { Text("Done") }
                                    }
                                    key(tool) {
                                        Column(Modifier.heightIn(max = if (wide) 182.dp else 200.dp)
                                            .verticalScroll(rememberScrollState()).padding(horizontal = 14.dp)) {
                                            StudioControls(model,tool) { changeText = true; textOpen = true }
                                            Spacer(Modifier.height(8.dp))
                                        }
                                    }
                                }
                                ToolStrip(model,select)
                            }
                        }
                    }
                    val stage: @Composable (Modifier)->Unit = { modifier ->
                        Box(modifier.background(Color(0xff101115)),contentAlignment = Alignment.Center) {
                            PhotoStage(model,comparing,Modifier.fillMaxSize().padding(12.dp,8.dp,12.dp,36.dp)
                                .semantics { contentDescription = "Photo canvas" })
                            val frame = model.edit.frame
                            val info = when {
                                comparing -> "Original"
                                tool == Tool.Crop -> "Drag corners to crop  ·  ${frame.outW} × ${frame.outH}"
                                tool == Tool.Layers && model.current != null -> "Drag to move  ·  Pinch to resize or rotate"
                                tool == Tool.Cutout && model.mode == MaskMode.Wand -> "Tap the background to remove a region"
                                else -> "${frame.outW} × ${frame.outH}  ·  PNG"
                            }
                            Text(info,Modifier.align(Alignment.BottomCenter).padding(bottom = 9.dp),
                                color = if (comparing) studioColors.primary else Color(0xffb8bdca),fontSize = 12.sp)
                            if (model.processing || model.loadingImage) LinearProgressIndicator(Modifier.fillMaxWidth().align(Alignment.TopCenter))
                        }
                    }
                    val sideWidth = minOf(360.dp,maxWidth*.48f)
                    if (wide) Row {
                        stage(Modifier.weight(1f).fillMaxHeight())
                        Column(Modifier.width(sideWidth).verticalScroll(rememberScrollState())) { panel() }
                    } else Column {
                        stage(Modifier.weight(1f).fillMaxWidth())
                        panel()
                    }
                }
            }
            if (model.saving) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = .68f))
                .clickable(enabled = true,onClick = {}),contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Text("Saving full-quality copy",Modifier.padding(16.dp))
                }
            }
        }
    }
}

private val tools = listOf(
    Tool.Crop to Icons.Rounded.Crop, Tool.Text to Icons.Rounded.Title, Tool.Filters to Icons.Rounded.FilterVintage,
    Tool.Adjust to Icons.Rounded.Tune, Tool.Fit to Icons.Rounded.AspectRatio,
    Tool.Stickers to Icons.Rounded.SentimentSatisfiedAlt, Tool.Cutout to Icons.Rounded.ContentCut,
    Tool.Doodle to Icons.Rounded.Brush, Tool.HDR to Icons.Rounded.HdrStrong, Tool.Mirror to Icons.Rounded.Flip,
    Tool.Add to Icons.Rounded.AddPhotoAlternate, Tool.Layers to Icons.Rounded.Layers, Tool.Resize to Icons.Rounded.PhotoSizeSelectLarge
)

@Composable
private fun ToolStrip(model: StudioModel, select: (Tool)->Unit) {
    val scroll = rememberScrollState()
    Row(Modifier.fillMaxWidth().horizontalScroll(scroll).padding(6.dp,7.dp)) {
        tools.forEach { (tool,icon) ->
            val chosen = tool == model.tool
            val tint by animateColorAsState(if (chosen) studioColors.primary else Color.White)
            Column(Modifier.width(if (tool == Tool.Add) 84.dp else 68.dp).height(70.dp).clip(RoundedCornerShape(16.dp))
                .background(if (chosen) Color(0xff2b3a50) else Color.Transparent).clickable { select(tool) },
                horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                Icon(icon,null,Modifier.size(27.dp),tint)
                Spacer(Modifier.height(6.dp))
                Text(if (tool == Tool.Add) "Add image" else tool.name,color = if (chosen) tint else Color(0xffcacbd3),
                    fontSize = 12.sp,maxLines = 1)
            }
        }
    }
}
