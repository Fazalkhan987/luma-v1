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
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.ui.semantics.*

@Composable
internal fun ConfirmRestore(count: Int,cancel: ()->Unit,restore: ()->Unit) {
    AlertDialog(onDismissRequest = cancel,title = { Text("Unhide $count selected?") },
        text = { Text("These files will be visible to other gallery apps again. Luma checks each public copy before removing it from the vault.") },
        confirmButton = { TextButton(onClick = restore) { Text("Unhide") } },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}

@Composable
private fun ConfirmMove(count: Int,cancel: ()->Unit,move: ()->Unit) {
    AlertDialog(onDismissRequest = cancel,title = { Text("Move to private vault?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("$count selected. Luma will encrypt and verify each file, then permanently remove the public original from this device. This bypasses trash.")
                Text("Approve Android’s removal prompt if asked. Until removal succeeds other galleries can still see the originals.")
                Text("Android may omit location metadata. Other copies and cloud backups stay visible. Unhide files before uninstalling Luma or clearing its data.",
                    color = Color(0xffffcd91))
            }
        },
        confirmButton = { TextButton(onClick = move) { Text("Move and remove originals") } },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}

@Composable
internal fun VaultGrid(store: VaultStore,v: VaultSession,preview: (PrivateItem)->Unit) {
    var chosen by remember { mutableStateOf(setOf<String>()) }
    var restore by remember { mutableStateOf(false) }
    var retry by remember { mutableStateOf<PrivateItem?>(null) }
    var legacy by remember { mutableStateOf(false) }
    val selected = v.entries.filter { it.id in chosen }
    fun toggle(item: PrivateItem) {
        chosen = if (item.id in chosen) chosen-item.id else chosen+item.id
    }
    BackHandler(selected.isNotEmpty()) { chosen = emptySet() }
    if (v.selected.isNotEmpty() && v.progress == null && !v.waiting) {
        ConfirmMove(v.selected.size,v::skipSelection,v::hide)
    }
    retry?.let { item ->
        ConfirmMove(1,{ retry = null }) { retry = null; v.retry(item) }
    }
    if (restore) ConfirmRestore(selected.size,{ restore = false }) {
        restore = false
        chosen = emptySet()
        v.unhide(selected)
    }
    if (legacy) AlertDialog(onDismissRequest = { legacy = false },
        title = { Text("Show older hidden items?") },
        text = { Text("Remove the old Luma visibility filter from ${v.legacy.size} files. The files stay in their public folders.") },
        confirmButton = { TextButton(onClick = { legacy = false; v.revealLegacy() }) { Text("Show in Photos") } },
        dismissButton = { TextButton(onClick = { legacy = false }) { Text("Cancel") } })

    if (selected.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically) {
        IconAction(Icons.Rounded.Close,"Cancel selection") { chosen = emptySet() }
        Text("${selected.size} selected",Modifier.weight(1f))
        IconAction(Icons.Rounded.SelectAll,"Select all") { chosen = v.entries.map { it.id }.toSet() }
        TextButton(onClick = { restore = true }) { Text("Unhide") }
    }
    LazyVerticalGrid(GridCells.Adaptive(112.dp),contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (v.legacy.isNotEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().background(studioColors.surfaceContainer,RoundedCornerShape(20.dp)).padding(16.dp)) {
                Text("Older hidden files  ·  ${v.legacy.size}",fontWeight = FontWeight.SemiBold)
                Text("These files are still public. Move them into the vault to protect them.",Modifier.padding(vertical = 8.dp))
                Row {
                    FilledTonalButton(onClick = v::migrate) { Text("Move all") }
                    TextButton(onClick = { legacy = true }) { Text("Show in Photos") }
                }
            }
        }
        if (v.entries.any { it.pending }) item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Pending files may still be public. Tap Retry to finish moving one, or unhide it to keep a public copy.",
                Modifier.padding(10.dp),color = Color(0xffffcd91))
        }
        if (v.entries.isEmpty()) item(span = { GridItemSpan(maxLineSpan) }) {
            Column(Modifier.fillMaxWidth().padding(24.dp,48.dp),horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Icon(Icons.Rounded.Lock,null,Modifier.size(58.dp),tint = studioColors.primary)
                Text("Your vault is empty",fontSize = 22.sp,fontWeight = FontWeight.Bold)
                Text("Open a photo or video and choose Hide. Long-press in Photos to move multiple files.",
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        } else item(span = { GridItemSpan(maxLineSpan) }) {
            Text("Long-press to select files to unhide",Modifier.padding(6.dp),style = MaterialTheme.typography.bodySmall)
        }
        items(v.entries,key = { it.id }) { item ->
            Column {
                Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))
                    .background(studioColors.surfaceContainer)
                    .combinedClickable(onLongClick = { toggle(item) },onClick = {
                        if (chosen.isNotEmpty()) toggle(item) else preview(item)
                    }),contentAlignment = Alignment.Center) {
                    VaultPicture(store,item,true)
                    if (item.video) Icon(Icons.Rounded.PlayCircle,"Video",Modifier.size(34.dp)
                        .background(Color.Black.copy(.5f),CircleShape),Color.White)
                    if (item.id in chosen) Icon(Icons.Rounded.CheckCircle,"Selected",Modifier.align(Alignment.TopEnd)
                        .padding(6.dp).background(Color.Black,CircleShape),tint = studioColors.primary)
                }
                if (item.pending) TextButton(onClick = { retry = item }) { Text("Retry",color = Color(0xffffcd91)) }
            }
        }
    }
}
