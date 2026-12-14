package dev.luma.gallery

import androidx.compose.foundation.*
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

import android.os.Environment
import android.os.StatFs

@Composable
fun AlbumName(album: Album, lib: Library, dismiss: ()->Unit, save: (Album)->Unit) {
    var name by remember { mutableStateOf(album.name) }
    val taken = lib.albums.any { it.id != album.id && it.name.equals(name.trim(),true) }
    AlertDialog(onDismissRequest = dismiss, title = { Text(if (album.id == 0L) "New album" else "Rename album") },
        text = { OutlinedTextField(name,{ name = it.take(80) },singleLine = true,isError = taken,
            label = { Text(if (taken) "Name already in use" else "Album name") }) },
        confirmButton = { TextButton(enabled = name.isNotBlank() && !taken,onClick = { save(album.copy(name=name.trim())) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}

@Composable
fun Albums(vm: GalleryModel, lib: Library, open: (String)->Unit) {
    var editing by remember { mutableStateOf<Album?>(null) }
    var deleting by remember { mutableStateOf<Album?>(null) }
    editing?.let { AlbumName(it,lib,{ editing = null }) { album -> vm.save(album,emptyList()); editing = null } }
    deleting?.let { album ->
        AlertDialog(onDismissRequest = { deleting = null },title = { Text("Delete ${album.name}?") },
            text = { Text("The album will disappear from Luma. All original files will stay on your device.") },
            confirmButton = { TextButton(onClick = { vm.remove(album); deleting = null }) { Text("Delete album") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } })
    }
    val folders = remember(lib) { lib.folders.entries.sortedBy { it.key.lowercase() }.partition {
        it.value.first().bucket.lowercase() in setOf("camera","screenshots","download","downloads")
    } }
    val videos = remember(lib) { lib.select("Videos","") }
    LazyVerticalGrid(GridCells.Adaptive(148.dp),contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),verticalArrangement = Arrangement.spacedBy(16.dp)) {
        item { Cover("Videos",videos,{ open("Videos") }) }
        items(folders.first) { folder -> Cover(folder.value.first().bucket,folder.value,{ open("folder/"+folder.key) }) }
        item(span = { GridItemSpan(maxLineSpan) }) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("My albums",Modifier.weight(1f),style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.Bold)
                FilledTonalButton(onClick = { editing = Album(name = "") }) { Text("+ New") }
            }
        }
        items(lib.albums,key = { it.id }) { album ->
            var expanded by remember { mutableStateOf(false) }
            Cover(album.name,lib.custom[album.id].orEmpty(),{ open("album/"+album.id) }) {
                Box {
                    IconAction(Icons.Rounded.MoreVert,"Album options") { expanded = true }
                    DropdownMenu(expanded,{ expanded = false }) {
                        DropdownMenuItem({ Text("Rename") },{ expanded = false; editing = album })
                        DropdownMenuItem({ Text("Delete album") },{ expanded = false; deleting = album })
                    }
                }
            }
        }
        if (folders.second.isNotEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text("Other albums",style = MaterialTheme.typography.titleLarge,fontWeight = FontWeight.Bold)
            }
            items(folders.second) { folder -> Cover(folder.value.first().bucket,folder.value,{ open("folder/"+folder.key) }) }
        }
    }
}

@Composable
private fun Cover(name: String, list: List<Media>, click: ()->Unit, menu: @Composable ()->Unit = {}) {
    Column(Modifier.clip(RoundedCornerShape(18.dp)).clickable(onClick = click)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1.14f).clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer),contentAlignment = Alignment.Center) {
            if (list.isEmpty()) Icon(Icons.Rounded.PhotoAlbum,null,Modifier.size(36.dp))
            else AsyncImage(list.first().uri,null,Modifier.fillMaxSize(),contentScale = ContentScale.Crop)
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(start = 4.dp,top = 8.dp)) {
                Text(name,maxLines = 1,overflow = TextOverflow.Ellipsis,fontWeight = FontWeight.SemiBold)
                Text("${list.size} items",color = MaterialTheme.colorScheme.onSurfaceVariant,style = MaterialTheme.typography.bodySmall)
            }
            menu()
        }
    }
}

@Composable
fun Tools(lib: Library, options: Options, open: (String)->Unit) {
    val context = LocalContext.current
    val disk = remember(lib) { StatFs(Environment.getDataDirectory().path) }
    val available = disk.availableBytes
    val total = disk.totalBytes
    val size = remember(lib) { lib.visible.sumOf { it.bytes } }
    fun bytes(n: Long) = Formatter.formatShortFileSize(context,n)
    val tools = listOf("Search" to Icons.Rounded.Search,"Favorites" to Icons.Rounded.Favorite,
        "Collage maker" to Icons.Rounded.Dashboard,"Image format converter" to Icons.Rounded.Transform,
        "Image compressor" to Icons.Rounded.Compress,"Image resizer" to Icons.Rounded.AspectRatio,
        "Color picker" to Icons.Rounded.Colorize,"Videos" to Icons.Rounded.Movie,
        "Trash" to Icons.Rounded.DeleteOutline,"Duplicates" to Icons.Rounded.ContentCopy,
        "Large files" to Icons.Rounded.DataUsage,"Private vault" to Icons.Rounded.Lock)
        .filter { it.first != "Private vault" || options.hidden }
    LazyVerticalGrid(GridCells.Adaptive(148.dp),contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().background(androidx.compose.ui.graphics.Brush.linearGradient(
                listOf(Color(0xFF173875),Color(0xFF285BB3),Color(0xFF326D9C))),RoundedCornerShape(26.dp)).padding(22.dp)) {
                Text("Device storage",color = Color.White.copy(.83f))
                Text("${bytes(available)} free",fontWeight = FontWeight.Bold,fontSize = 28.sp,color = Color.White)
                LinearProgressIndicator(progress = { 1f-available.toFloat()/total.coerceAtLeast(1) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp).height(8.dp),
                    color = Color(0xFF93E7E1), trackColor = Color.White.copy(.2f))
                Text("${bytes(total)} total  ·  ${bytes(size)} visible media",color = Color.White,fontSize = 13.sp)
            }
        }
        items(tools) { (name,icon) ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                .clickable { open(name) }.padding(16.dp)) {
                Icon(icon,null,Modifier.background(MaterialTheme.colorScheme.secondaryContainer,CircleShape).padding(11.dp),
                    tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
                Text(if (name == "Trash") "Recently deleted" else name,fontWeight = FontWeight.SemiBold)
                Text(when (name) {
                    "Trash" -> "${lib.trash.size} items"
                    "Large files" -> "50 MB and up"
                    "Duplicates" -> "Exact matches"
                    "Search" -> "Name, folder, date"
                    "Private vault" -> "PIN protected"
                    "Videos" -> "All clips"
                    "Color picker" -> "HEX & RGB from a photo"
                    "Collage maker" -> "Combine up to 9 photos"
                    "Image format converter" -> "JPEG, PNG & WebP"
                    "Image compressor" -> "Target size or quality"
                    "Image resizer" -> "Pixels, ratios & scale"
                    else -> "Saved in Luma"
                },style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun SettingsPanel(vm: GalleryModel,p: Options,open: (String)->Unit,settings: ()->Unit,allow: ()->Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 18.dp,vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        @Composable fun choices(title: String,key: String,current: Int,values: List<String>,ids: List<Int> = values.indices.toList()) {
            Text(title,fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                values.forEachIndexed { i,name ->
                    FilterChip(current == ids[i],{ vm.setting(key,ids[i]) },{ Text(name) })
                }
            }
        }
        @Composable fun toggle(label: String,key: String,on: Boolean) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(label,Modifier.weight(1f))
                Switch(on,{ vm.setting(key,if (it) 1 else 0) })
            }
        }
        choices("Appearance","theme",p.theme,listOf("System","Light","Dark"))
        choices("Grid columns","columns",p.columns,listOf("Auto","2","3","4","5","6"),listOf(0,2,3,4,5,6))
        choices("Thumbnail spacing","gap",p.gap,listOf("None","2 dp","4 dp","8 dp"),listOf(0,2,4,8))
        choices("Sort by date","sort",p.sort,listOf("Newest first","Oldest first"))
        HorizontalDivider()
        toggle("Autoplay video in viewer","auto",p.autoplay)
        toggle("Show Private vault in Tools","hidden",p.hidden)
        Text("Your encrypted vault stays on this device. Unhide files before uninstalling Luma or clearing data.",style = MaterialTheme.typography.bodySmall)
        TextButton(onClick = { open("Private vault") }) { Text("Open private vault") }
        TextButton(onClick = { open("Trash") }) { Text("Manage recently deleted") }
        HorizontalDivider()
        Text("Privacy & permissions",fontWeight = FontWeight.SemiBold)
        TextButton(onClick = allow) { Text("Choose media access") }
        TextButton(onClick = settings) { Text("Android app permissions") }
        Text("About Luma  ·  1.0",fontWeight = FontWeight.Bold)
        Text("An offline gallery. No account, analytics or network access. Custom albums and favorites are stored on this device.",
            Modifier.padding(bottom = 28.dp),style = MaterialTheme.typography.bodyMedium)
    }
}
