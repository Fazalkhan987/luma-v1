package dev.luma.gallery

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import android.text.format.Formatter

import androidx.activity.compose.BackHandler
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.compose.animation.core.animateDpAsState
import java.util.concurrent.TimeUnit

fun duration(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return if (seconds >= 3600) "%d:%02d:%02d".format(seconds/3600,seconds/60%60,seconds%60)
        else "%d:%02d".format(seconds/60,seconds%60)
}

@Composable
fun Grid(feed: Timeline, filter: String, vm: GalleryModel, requests: Requests,
         lib: Library, options: Options, show: (Media,Boolean)->Unit, hide: (List<Media>)->Unit) {
    val rows = feed.pages.collectAsLazyPagingItems()
    var selected by remember { mutableStateOf(setOf<String>()) }
    var moving by remember { mutableStateOf(false) }
    val chosen = remember(selected,feed) { feed.items.filter { it.key in selected } }
    val selecting = chosen.isNotEmpty()
    fun toggle(item: Media) {
        selected = if (item.key in selected) selected - item.key else selected + item.key
    }
    BackHandler(selecting) { selected = emptySet() }
    if (moving) MoveDialog(chosen,lib,vm,requests) { moving = false; selected = emptySet() }
    if (feed.items.isEmpty()) {
        val hint = when (filter) {
            "Trash" -> if (android.os.Build.VERSION.SDK_INT == 29) "System trash requires Android 11 or later."
                else "Only items Android makes available to Luma appear here."
            "Large files" -> "No accessible files of 50 MB or more."
            "Duplicates" -> "No exact matches among visible files."

            else -> if (filter.startsWith("album/")) "Select items in Photos and choose Move." else "No matching photos or videos."
        }
        Notice(Icons.Rounded.Collections,"Nothing here",hint)
        return
    }
    Column {
        if (selecting) Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.secondaryContainer),
            verticalAlignment = Alignment.CenterVertically) {
            IconAction(Icons.Rounded.Close,"Cancel selection") { selected = emptySet() }
            Text("${chosen.size}",Modifier.weight(1f),fontWeight = FontWeight.Bold)
            IconAction(Icons.Rounded.SelectAll,"Select all") { selected = feed.items.map { it.key }.toSet() }
            if (filter == "Trash") IconAction(Icons.Rounded.Restore,"Restore") {
                requests.ask(Operation.RESTORE,chosen)
            } else {
                IconAction(Icons.Rounded.Lock,"Move to private vault") {
                    hide(chosen)
                    selected = emptySet()
                }
                IconAction(Icons.AutoMirrored.Rounded.DriveFileMove,"Move") { moving = true }
            }
            IconAction(Icons.Rounded.DeleteOutline,"Delete selected") {
                requests.ask(if (filter == "Trash") Operation.ERASE else Operation.TRASH,chosen)
            }
        }

        val gap = Arrangement.spacedBy(options.gap.dp)
        LazyVerticalGrid(if (options.columns == 0) GridCells.Adaptive(92.dp) else GridCells.Fixed(options.columns),
            horizontalArrangement = gap,verticalArrangement = gap,
            contentPadding = PaddingValues(start = 4.dp,end = 4.dp,bottom = 24.dp)) {
            items(rows.itemCount, key = { i ->
                when (val row = rows.peek(i)) {
                    is RowItem.Tile -> row.media.key
                    is RowItem.Header -> row.label
                    null -> "loading$i"
                }
            }, span = { GridItemSpan(if (rows.peek(it) is RowItem.Header) maxLineSpan else 1) }) { index ->
                when (val row = rows[index]) {
                    is RowItem.Header -> Text(row.label,Modifier.padding(start = 12.dp,top = 20.dp,bottom = 10.dp),
                        style = MaterialTheme.typography.titleMedium,fontWeight = FontWeight.SemiBold)
                    is RowItem.Tile -> {
                        val item = row.media
                        val marked = item.key in selected
                        val inset by animateDpAsState(if (marked) 6.dp else 0.dp)
                        val trash = item.trashed
                        Box(Modifier.aspectRatio(1f).background(if (marked) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceVariant).padding(inset)
                            .clip(RoundedCornerShape(if (marked) 9.dp else 2.dp))
                            .combinedClickable(onLongClick = { toggle(item) }, onClick = {
                                if (selecting || trash) toggle(item) else show(item,false)
                            })) {
                            AsyncImage(item.uri,item.name,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
                            if (item.video && !selecting && !trash) IconButton(onClick = { show(item,true) },
                                modifier = Modifier.align(Alignment.Center)) {
                                Icon(Icons.Rounded.PlayCircle,"Play",Modifier.size(34.dp).background(Color.Black.copy(.35f),CircleShape),Color.White)
                            }
                            val caption = when {
                                trash && item.expires > 0 -> {
                                    val left = (item.expires-System.currentTimeMillis()).coerceAtLeast(0)
                                    "${TimeUnit.MILLISECONDS.toDays(left+86399999)}d left"
                                }
                                filter == "Large files" -> Formatter.formatShortFileSize(LocalContext.current,item.bytes)
                                item.video -> duration(item.duration)
                                else -> ""
                            }
                            if (caption.isNotEmpty()) Text(caption,Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                .background(Color.Black.copy(.68f),RoundedCornerShape(6.dp)).padding(4.dp,1.dp),
                                fontSize = 11.sp,color = Color.White,maxLines = 1)
                            if (selecting || lib.tags[item.key]?.favorite == true) Icon(
                                if (!selecting) Icons.Rounded.Favorite else if (marked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                null,Modifier.padding(5.dp).size(20.dp).background(Color.Black.copy(.4f),CircleShape),Color.White)
                        }
                    }
                    null -> Unit
                }
            }
        }
    }
}

@Composable
fun MoveDialog(items: List<Media>,lib: Library,vm: GalleryModel,requests: Requests,close: ()->Unit) {
    var creating by remember { mutableStateOf(false) }
    if (creating) AlbumName(Album(name=""),lib,close) { vm.save(it,items); close() }
    else AlertDialog(onDismissRequest = close,title = { Text("Move ${items.size} items") },text = {
        LazyColumn {
            item {
                Text("Custom albums change only in Luma")
                TextButton(onClick = { creating = true }) { Text("+ New album") }
                if (items.any { lib.tags[it.key]?.album != null })
                    TextButton(onClick = { vm.change(items,"move"); close() }) { Text("Remove from custom album") }
            }
            items(lib.albums) { album ->
                TextButton(onClick = { vm.change(items,"move",album.id); close() }) { Text(album.name) }
            }
            item { HorizontalDivider(); Text("Device folders",Modifier.padding(top = 14.dp)) }
            items(lib.folders.keys.filter { it.isNotBlank() }.sorted()) { path ->
                TextButton(onClick = { requests.ask(Operation.FOLDER,items,path); close() }) { Text(path) }
            }
        }
    },confirmButton = { TextButton(onClick = close) { Text("Cancel") } })
}
