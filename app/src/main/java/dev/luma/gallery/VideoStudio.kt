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
import androidx.activity.result.contract.ActivityResultContracts.*
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.lazy.*
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.viewmodel.compose.viewModel
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.video.videoFrameMillis

@Composable
internal fun VideoStudio(item: Media,gallery: GalleryModel,back: ()->Unit) {
    val app = LocalContext.current.applicationContext
    val session = viewModel<VideoSession>(key = item.key) { VideoSession(app,item.uri) }
    LaunchedEffect(session.saved) {
        if (session.saved != null) {
            gallery.refresh()
            gallery.report("Video saved in Movies/Luma")
            back()
        }
    }
    MovieScreen(session,back)
}

@Composable
internal fun MovieScreen(session: VideoSession,back: ()->Unit) {
    var discard by rememberSaveable { mutableStateOf(false) }
    var quality by rememberSaveable { mutableStateOf(false) }
    val project = session.project
    val videos = rememberLauncherForActivityResult(PickMultipleVisualMedia()) { session.append(it) }
    val audio = rememberLauncherForActivityResult(OpenDocument()) { it?.let(session::soundtrack) }
    val merge = { videos.launch(PickVisualMediaRequest(PickVisualMedia.VideoOnly)) }
    val chooseMusic = { audio.launch(arrayOf("audio/*")) }
    val exit = {
        session.playing = false
        if (session.canUndo) discard = true else back()
    }
    BackHandler { if (!session.exporting) exit() }
    MaterialTheme(colorScheme = studioColors) {
        if (discard) AlertDialog(onDismissRequest = { discard = false },title = { Text("Discard this edit?") },
            text = { Text("The timeline will be lost. Your source files will stay unchanged.") },
            confirmButton = { TextButton(onClick = back) { Text("Discard") } },
            dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } })
        session.error?.let { error ->
            val dismiss = { session.error = null; if (project == null) back() }
            AlertDialog(onDismissRequest = dismiss,title = { Text("Video editor") },text = { Text(error) },
                confirmButton = { TextButton(onClick = dismiss) { Text("OK") } })
        }
        if (quality && project != null) ExportOptions(session,project) { quality = false }
        Surface(Modifier.fillMaxSize(),color = studioColors.background) {
            Column {
                Row(Modifier.fillMaxWidth().height(54.dp).padding(horizontal = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = exit,enabled = !session.exporting) { Icon(Icons.Rounded.Close,"Close editor") }
                    Text("Video",Modifier.weight(1f),fontWeight = FontWeight.Bold,fontSize = 18.sp)
                    IconButton(onClick = { session.step(false) },enabled = session.canUndo && !session.exporting) {
                        Icon(Icons.AutoMirrored.Rounded.Undo,"Undo")
                    }
                    IconButton(onClick = { session.step(true) },enabled = session.canRedo && !session.exporting) {
                        Icon(Icons.AutoMirrored.Rounded.Redo,"Redo")
                    }
                    Button(onClick = { session.playing = false; quality = true },
                        enabled = !session.loading && project != null && !session.exporting,
                        contentPadding = PaddingValues(horizontal = 15.dp)) { Text("Export") }
                }
                when {
                    session.exporting || session.saved != null -> ExportProgress(session)
                    project == null -> Box(Modifier.fillMaxSize(),contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    else -> BoxWithConstraints(Modifier.fillMaxSize()) {
                        val landscape = maxWidth > maxHeight*1.25f
                        val controls: @Composable ()->Unit = {
                            TimelineStrip(session,project,merge)
                            Surface(color = studioColors.surface,shape = RoundedCornerShape(topStart = 20.dp,topEnd = 20.dp)) {
                                Column {
                                    key(session.tool,session.index) {
                                        Column(Modifier.fillMaxWidth().animateContentSize().heightIn(max = 172.dp)
                                            .verticalScroll(rememberScrollState()).padding(horizontal = 14.dp,vertical = 5.dp)) {
                                            MovieControls(session,project,chooseMusic,merge)
                                        }
                                    }
                                    HorizontalDivider(color = Color.White.copy(.08f))
                                    MovieToolbar(session,merge)
                                }
                            }
                        }
                        val side = minOf(maxWidth*.49f,460.dp)
                        if (landscape) Row(Modifier.fillMaxSize()) {
                            MoviePreview(session,project,Modifier.weight(1f).fillMaxHeight())
                            Column(Modifier.width(side).verticalScroll(rememberScrollState())) { controls() }
                        } else Column {
                            MoviePreview(session,project,Modifier.fillMaxWidth().weight(1f))
                            controls()
                        }
                    }
                }
            }
            if (session.loading && project != null) Box(Modifier.fillMaxSize().background(Color.Black.copy(.6f))
                .clickable {},contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}

@Composable
private fun TimelineStrip(s: VideoSession,p: VideoProject,merge: ()->Unit) {
    val index = s.index
    val context = LocalContext.current
    val scroll = rememberLazyListState()
    LaunchedEffect(index,p.clips.size) {
        if (scroll.layoutInfo.visibleItemsInfo.none { it.index == index && it.offset >= 0 &&
                it.offset+it.size <= scroll.layoutInfo.viewportEndOffset }) scroll.animateScrollToItem(index)
    }
    var seek by remember(p) { mutableStateOf<Float?>(null) }
    Row(Modifier.height(48.dp).padding(end = 12.dp),verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = { s.playing = !s.playing },enabled = s.previewError == null) {
            Icon(if (s.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,if (s.playing) "Pause" else "Play")
        }
        Text(movieTime(seek?.toLong() ?: s.position),fontSize = 11.sp,color = studioColors.primary)
        Slider(seek ?: s.position.toFloat(),{ s.playing = false; seek = it },Modifier.weight(1f).padding(horizontal = 9.dp)
            .semantics { contentDescription = "Playhead" },valueRange = 0f..p.duration.toFloat(),
            onValueChangeFinished = { seek?.let { s.seek(it.toLong()) }; seek = null })
        Text(movieTime(p.duration),fontSize = 11.sp)
    }
    Row(Modifier.padding(bottom = 8.dp),verticalAlignment = Alignment.CenterVertically) {
        LazyRow(Modifier.weight(1f),state = scroll,horizontalArrangement = Arrangement.spacedBy(6.dp),
            contentPadding = PaddingValues(horizontal = 10.dp)) {
            itemsIndexed(p.clips) { i,clip ->
                val shape = RoundedCornerShape(10.dp)
                val request = remember(clip.source,clip.from) {
                    ImageRequest.Builder(context).data(clip.source.uri).videoFrameMillis(clip.from).size(256).build()
                }
                Box(Modifier.width(112.dp).height(58.dp).clip(shape).background(Color(0xff252936))
                    .border(if (i == index) 2.dp else 0.dp,if (i == index) studioColors.primary else Color.Transparent,shape)
                    .clickable { s.seek(p.starts[i]) }.semantics { contentDescription = "Clip ${i+1}" }) {
                    AsyncImage(request,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
                    Column(Modifier.fillMaxSize().background(Color.Black.copy(.46f)).padding(7.dp),
                        verticalArrangement = Arrangement.SpaceBetween) {
                        Text("${i+1}   ${clip.speed}×",fontSize = 11.sp,fontWeight = FontWeight.Bold)
                        Text(movieTime(clip.length),fontSize = 12.sp)
                    }
                    if (i == index) {
                        val fraction = ((s.position-p.starts[i]).toFloat()/clip.length).coerceIn(0f,1f)
                        Box(Modifier.offset(x = (109*fraction).dp).width(2.dp).fillMaxHeight().background(Color.White))
                    }
                }
            }
        }
        IconButton(onClick = merge) { Icon(Icons.Rounded.AddCircle,"Add videos",tint = studioColors.primary) }
    }
}

@Composable
private fun MovieToolbar(session: VideoSession,merge: ()->Unit) {
    val icons = listOf(Icons.Rounded.ContentCut,Icons.AutoMirrored.Rounded.CallSplit,Icons.Rounded.VideoLibrary,
        Icons.Rounded.Crop,Icons.Rounded.Speed,Icons.Rounded.FilterVintage,Icons.Rounded.Title,
        Icons.Rounded.MusicNote,Icons.Rounded.Animation,Icons.Rounded.ViewCarousel)
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(6.dp)) {
        MovieTool.entries.forEachIndexed { i,tool ->
            val selected = tool == session.tool
            Column(Modifier.width(if (tool == MovieTool.Transitions) 92.dp else 68.dp).height(64.dp)
                .clip(RoundedCornerShape(14.dp)).background(if (selected) studioColors.secondaryContainer else Color.Transparent)
                .clickable {
                    session.playing = false
                    when (tool) {
                        MovieTool.Merge -> merge()
                        MovieTool.Split -> session.split()
                        else -> session.tool = tool
                    }
                },horizontalAlignment = Alignment.CenterHorizontally,verticalArrangement = Arrangement.Center) {
                Icon(icons[i],null,tint = if (selected) studioColors.primary else Color.White)
                Text(tool.label,fontSize = 12.sp,color = if (selected) studioColors.primary else Color(0xffcbced6))
            }
        }
    }
}

@Composable
private fun ExportProgress(s: VideoSession) {
    val view = LocalView.current
    DisposableEffect(view) {
        val previous = view.keepScreenOn
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = previous }
    }
    Column(Modifier.fillMaxSize().padding(32.dp),horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        Text(if (s.progress == 100) "Saving copy…" else "Exporting video",style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(20.dp))
        if (s.progress < 0 || s.progress == 100) LinearProgressIndicator(Modifier.fillMaxWidth())
        else {
            LinearProgressIndicator(progress = { s.progress/100f },modifier = Modifier.fillMaxWidth())
            Text("${s.progress}%",Modifier.padding(8.dp))
        }
        Text("Keep the editor open until saving finishes.",Modifier.padding(vertical = 16.dp),fontSize = 13.sp)
        if (s.progress < 100) TextButton(onClick = s::cancelExport) { Text("Cancel export") }
    }
}

@Composable
private fun ExportOptions(s: VideoSession,project: VideoProject,close: ()->Unit) {
    var edge by rememberSaveable { mutableIntStateOf(project.maxShortEdge) }
    var quality by rememberSaveable { mutableStateOf(project.highQuality) }
    val output = project.copy(maxShortEdge = edge,highQuality = quality)
    val (w,h) = output.canvas
    AlertDialog(onDismissRequest = close,title = { Text("Export a copy") },text = {
        Column(Modifier.verticalScroll(rememberScrollState())) {
            Text("$w × $h  ·  ${movieTime(project.duration)}",fontWeight = FontWeight.Bold)
            Text("MP4  ·  H.264  ·  SDR  ·  ${"%.1f".format(output.targetBitrate/1e6)} Mbps",fontSize = 12.sp)
            Text("Resolution limit",Modifier.padding(top = 14.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0,1080,720).forEach { n ->
                    FilterChip(edge == n,{ edge = n },{ Text(if (n == 0) "Source" else "${n}p") })
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(quality,{ quality = true },{ Text("High") })
                FilterChip(!quality,{ quality = false },{ Text("Compact") })
            }
            Text("Saved to Movies/Luma. Your videos stay unchanged. The device encoder may adjust the resolution or bitrate.",
                style = MaterialTheme.typography.bodySmall)
        }
    },confirmButton = {
        Button(onClick = { close(); s.commit(output); s.save() }) { Text("Save copy") }
    },dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}
