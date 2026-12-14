package dev.luma.gallery

import android.app.WallpaperManager
import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal enum class WallpaperTarget(val label: String, val flags: Int) {
    HOME("Home screen", WallpaperManager.FLAG_SYSTEM),
    LOCK("Lock screen", WallpaperManager.FLAG_LOCK),
    BOTH("Home screen & lock screen", WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK)
}

@Composable
internal fun SetAsDialog(media: Media, vm: GalleryModel, dismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var applying by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = { if (!applying) dismiss() },
        title = { Text("Set as") },
        text = {
            if (applying) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Setting wallpaper…")
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    for (target in WallpaperTarget.entries) {
                        DropdownMenuItem(
                            text = { Text(target.label) },
                            leadingIcon = {
                                Icon(when (target) {
                                    WallpaperTarget.HOME -> Icons.Rounded.Home
                                    WallpaperTarget.LOCK -> Icons.Rounded.Lock
                                    WallpaperTarget.BOTH -> Icons.Rounded.Wallpaper
                                }, null)
                            },
                            onClick = {
                                if (!applying) {
                                    applying = true
                                    scope.launch {
                                        val message = try {
                                            applyWallpaper(context, media, target)
                                        } catch (_: Exception) {
                                            ensureActive()
                                            "Could not set this image as wallpaper"
                                        }
                                        dismiss()
                                        vm.report(message)
                                    }
                                }
                            }
                        )
                    }
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Others") },
                        leadingIcon = { Icon(Icons.Rounded.MoreHoriz, null) },
                        onClick = {
                            dismiss()
                            ViewerAction.SET_AS.launch(context, media, vm)
                        }
                    )
                }
            }
        },
        confirmButton = {
            if (!applying) TextButton(onClick = dismiss) { Text("Cancel") }
        }
    )
}

private suspend fun applyWallpaper(context: Context, media: Media, target: WallpaperTarget) =
    withContext(Dispatchers.IO) {
        val manager = WallpaperManager.getInstance(context)
        if (!manager.isWallpaperSupported || !manager.isSetWallpaperAllowed) {
            return@withContext "This device does not allow wallpaper changes"
        }
        // Bound memory for large camera images and keep their EXIF orientation.
        val bitmap = decodePhoto(context, media.uri, edge = 3840).bitmap
        try {
            ensureActive()
            if (manager.setBitmap(bitmap, null, false, target.flags) != 0) {
                "Wallpaper set for ${target.label.lowercase()}"
            } else "Could not set wallpaper"
        } finally {
            bitmap.recycle()
        }
    }
