package dev.luma.gallery

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts.PickVisualMedia
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*

private data class Collage(val tiles: List<CollageTile> = emptyList(), val style: CollageStyle = CollageStyle(),
                           val selected: Int = 0) {
    fun update(tile: CollageTile) = copy(tiles = tiles.toMutableList().apply { set(selected,tile) })
    fun move(to: Int) = copy(tiles = tiles.toMutableList().apply { add(to,removeAt(selected)) },selected = to)
}

private enum class Panel { Layout, Photo, Style, Export }

@Composable
internal fun CollageMaker(gallery: GalleryModel, back: () -> Unit) {
    val context = LocalContext.current
    var project by remember { mutableStateOf(Collage()) }
    var panel by remember { mutableStateOf(Panel.Layout) }
    var edge by remember { mutableIntStateOf(2160) }
    var output by remember { mutableStateOf(ImageOutput(format = ImageFormat.PNG)) }
    val undo = remember { mutableStateListOf<Collage>() }
    val redo = remember { mutableStateListOf<Collage>() }
    var baseline by remember { mutableStateOf(project) }
    fun edit(next: Collage, commit: Boolean = true) {
        project = next
        if (commit && baseline != next) {
            if (baseline.tiles.isNotEmpty()) undo.add(baseline)
            if (undo.size > 40) undo.removeAt(0)
            redo.clear()
            baseline = next
        }
    }
    fun select(index: Int) {
        project = project.copy(selected = index)
        baseline = project
        panel = Panel.Photo
    }
    val replace = rememberLauncherForActivityResult(PickVisualMedia()) { uri ->
        if (uri != null) edit(project.update(CollageTile(uri)))
    }
    val tiles = project.tiles
    val style = project.style
    val selected = project.selected
    ImageToolScreen(gallery,back,"Collage maker",Icons.Rounded.Dashboard,
        "Choose 2–9 photos. Arrange them, adjust each crop and save a new image.",
        tiles.size,9,{ photos -> edit(project.copy(tiles = tiles + photos.map { CollageTile(it) })) },
        if (tiles.size >= 2) 1 else 0,"Save",
        { ImageCopy(exportCollage(context,tiles,style,edge,output)) }) {
        val tile = tiles[selected]
        val frame = tile.frame
        fun reframe(next: Framing, commit: Boolean = true) = edit(project.update(tile.copy(frame = next)),commit)
        fun restyle(next: CollageStyle, commit: Boolean = true) = edit(project.copy(style = next),commit)
        val preview: @Composable (Modifier) -> Unit = { modifier ->
            CollagePreview(project,modifier,::select) { next,commit -> edit(next,commit) }
        }
        val controls: @Composable (Modifier) -> Unit = { modifier ->
            Column(modifier) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(enabled = undo.isNotEmpty(),onClick = {
                        redo.add(project)
                        project = undo.removeAt(undo.lastIndex)
                        baseline = project
                    }) { Icon(Icons.AutoMirrored.Rounded.Undo,"Undo") }
                    IconButton(enabled = redo.isNotEmpty(),onClick = {
                        undo.add(project)
                        project = redo.removeAt(redo.lastIndex)
                        baseline = project
                    }) { Icon(Icons.AutoMirrored.Rounded.Redo,"Redo") }
                    Text(if (tiles.size == 1) "Add one more photo" else "Tap, drag or pinch a photo",
                        style = MaterialTheme.typography.bodySmall)
                }
                Strip { Panel.entries.forEach { Choice(it.name,panel == it) { panel = it } } }
                key(panel) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                        when (panel) {
                            Panel.Layout -> {
                                Strip { CollageLayout.entries.forEach { layout ->
                                    Choice(layout.title,style.layout == layout) { restyle(style.copy(layout = layout)) }
                                } }
                                Strip { for ((name,ratio) in listOf("1:1" to 1f,"4:5" to .8f,"3:4" to .75f,
                                    "3:2" to 1.5f,"16:9" to 16/9f,"9:16" to 9/16f)) {
                                    Choice(name,style.aspect == ratio) { restyle(style.copy(aspect = ratio)) }
                                } }
                            }
                            Panel.Photo -> {
                                Strip {
                                    Text("Photo ${selected+1}")
                                    IconButton(enabled = selected > 0,onClick = { edit(project.move(selected-1)) }) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowBack,"Move earlier")
                                    }
                                    IconButton(enabled = selected < tiles.lastIndex,onClick = { edit(project.move(selected+1)) }) {
                                        Icon(Icons.AutoMirrored.Rounded.ArrowForward,"Move later")
                                    }
                                    TextButton(onClick = { replace.launch(PickVisualMediaRequest(PickVisualMedia.ImageOnly)) }) {
                                        Text("Replace")
                                    }
                                    TextButton(enabled = tiles.size > 1,onClick = {
                                        edit(project.copy(tiles = tiles.filterIndexed { i,_ -> i != selected },
                                            selected = selected.coerceAtMost(tiles.lastIndex-1)))
                                    }) { Text("Remove") }
                                }
                                Strip {
                                    Choice("Fit",frame.fit) { reframe(frame.copy(fit = !frame.fit,zoom = 1f,x = 0f,y = 0f)) }
                                    Choice("Rotate 90°") { reframe(frame.copy(turns = (frame.turns+1)%4,x = 0f,y = 0f)) }
                                    Choice("Flip",frame.mirrored) { reframe(frame.copy(mirrored = !frame.mirrored)) }
                                    Choice("Reset") { reframe(Framing()) }
                                }
                                Dial("Zoom",frame.zoom,1f..5f,finish = { edit(project) }) { reframe(frame.copy(zoom = it),false) }
                            }
                            Panel.Style -> {
                                Dial("Spacing",style.gap,0f..0.05f,finish = { edit(project) },multiplier = 1000f) {
                                    restyle(style.copy(gap = it),false)
                                }
                                Dial("Corners",style.rounding,0f..0.5f,finish = { edit(project) }) {
                                    restyle(style.copy(rounding = it),false)
                                }
                                Swatches(style.background,transparent = true) { restyle(style.copy(background = it)) }
                            }
                            Panel.Export -> {
                                val (w,h) = outputSize(edge,style.aspect)
                                Text("$w × $h px",style = MaterialTheme.typography.labelLarge)
                                Strip { for (size in listOf(1080,1440,2160,3000,4096)) {
                                    Choice("$size px",size == edge) { edge = size }
                                } }
                                OutputControls(output,style.background == 0) { output = it }
                            }
                        }
                    }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 12.dp,vertical = 6.dp)) {
            if (maxWidth > maxHeight) Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                preview(Modifier.weight(1f).fillMaxHeight())
                controls(Modifier.weight(1f).fillMaxHeight())
            } else {
                val height = minOf(maxHeight * .48f,285.dp)
                Column {
                    preview(Modifier.weight(1f).fillMaxWidth())
                    controls(Modifier.height(height))
                }
            }
        }
    }
}

@Composable
private fun CollagePreview(project: Collage, modifier: Modifier, select: (Int) -> Unit,
                           change: (Collage,Boolean) -> Unit) {
    val context = LocalContext.current
    val previews = project.tiles.map { it.uri }.distinct().associateWith { uri ->
        key(uri) {
            val photo by produceState<Result<Bitmap>?>(null,uri) {
                value = withContext(Dispatchers.IO) {
                    try { Result.success(decodePhoto(context,uri,800).bitmap) }
                    catch (e: CancellationException) { throw e }
                    catch (e: Exception) { Result.failure(e) }
                    catch (e: OutOfMemoryError) { Result.failure(e) }
                }
            }
            photo
        }
    }
    val current by rememberUpdatedState(project)
    val photos by rememberUpdatedState(previews)
    val style = project.style
    Box(modifier.background(MaterialTheme.colorScheme.surfaceContainer,RoundedCornerShape(16.dp)),
        contentAlignment = Alignment.Center) {
        Canvas(Modifier.aspectRatio(style.aspect).semantics { contentDescription = "Collage preview" }
            .pointerInput(style,project.tiles.size) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val cells = style.cells(current.tiles.size,size.width.toFloat(),size.height.toFloat())
                    val index = cells.indexOfFirst { it.contains(down.position.x,down.position.y) }
                    if (index < 0) return@awaitEachGesture
                    down.consume()
                    select(index)
                    var working = current.copy(selected = index)
                    val tile = working.tiles[index]
                    val source = photos[tile.uri]?.getOrNull() ?: return@awaitEachGesture
                    var frame = tile.frame
                    while (true) {
                        val event = awaitPointerEvent()
                        if (event.changes.none { it.pressed }) break
                        val pan = event.calculatePan()
                        frame = frame.gesture(cells[index],source.width,source.height,event.calculateZoom(),pan.x,pan.y)
                        working = working.update(tile.copy(frame = frame))
                        change(working,false)
                        event.changes.forEach { it.consume() }
                    }
                    change(working,true)
                }
            }) {
            drawRect(if (style.background == 0) Color.LightGray else Color(style.background))
            val cells = style.cells(project.tiles.size,size.width,size.height)
            project.tiles.forEachIndexed { i,tile ->
                val cell = cells[i]
                val photo = previews[tile.uri]?.getOrNull()
                if (photo != null) drawIntoCanvas { it.nativeCanvas.drawTile(photo,tile.frame,cell,style.rounding) }
                else drawRect(Color.Gray,Offset(cell.x,cell.y),Size(cell.w,cell.h))
            }
            val active = cells[project.selected]
            drawRect(Color(0xff488aff),Offset(active.x,active.y),Size(active.w,active.h),style = Stroke(2.dp.toPx()))
        }
        if (previews.values.any { it == null }) CircularProgressIndicator()
        else if (previews.values.any { it?.isFailure == true }) {
            Surface(shape = RoundedCornerShape(16.dp)) { Text("Replace the unreadable photo",Modifier.padding(8.dp)) }
        }
    }
}
