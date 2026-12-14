package dev.luma.gallery

import android.app.Activity
import android.app.RecoverableSecurityException
import android.content.*
import android.os.Build
import android.provider.MediaStore
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.*

enum class Operation { TRASH, RESTORE, ERASE, FOLDER }
data class Request(val action: Operation, val items: List<Media>, val path: String = "")

class Requests : ViewModel() {
    var pending by mutableStateOf<Request?>(null)
    var active by mutableStateOf<Request?>(null)
    var waiting by mutableStateOf(false)
    var authorized by mutableStateOf(false)
    fun ask(action: Operation, items: List<Media>, path: String = "") {
        if (active != null || items.isEmpty()) return
        pending = Request(if (Build.VERSION.SDK_INT == 29 && action == Operation.TRASH)
            Operation.ERASE else action,items,path)
    }
    fun advance(count: Int) {
        val request = active ?: return
        authorized = false
        active = request.items.drop(count).takeIf { it.isNotEmpty() }?.let { request.copy(items = it) }
    }
}

@Composable
fun SystemActions(vm: GalleryModel, requests: Requests = viewModel()) {
    val context = LocalContext.current
    val resolver = context.contentResolver
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        requests.waiting = false
        if (it.resultCode != Activity.RESULT_OK) {
            requests.active = null
            vm.report("Request canceled")
        } else if (Build.VERSION.SDK_INT == 29 || requests.active?.action == Operation.FOLDER) {
            requests.authorized = true
        } else requests.advance(500)
        vm.refresh()
    }
    requests.pending?.let { r ->
        val count = r.items.size
        val (title,message) = when (r.action) {
            Operation.TRASH -> "Move to trash?" to "Android will keep these items until their expiration date."
            Operation.ERASE -> "Delete permanently?" to "This removes the files from your device. This cannot be undone."
            Operation.RESTORE -> "Restore items?" to "Return the selected files to your library."
            Operation.FOLDER -> "Move files?" to "Change the device folder to ${r.path}. This affects other apps."
        }
        AlertDialog(onDismissRequest = { requests.pending = null },
            title = { Text(title) }, text = { Text("$count selected. $message") },
            confirmButton = {
                TextButton(onClick = {
                    requests.pending = null
                    requests.authorized = false
                    requests.active = r
                }) { Text(if (r.action == Operation.ERASE) "Delete forever" else "Continue",
                    color = if (r.action == Operation.ERASE) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary) }
            }, dismissButton = { TextButton(onClick = { requests.pending = null }) { Text("Cancel") } })
    }
    val request = requests.active
    LaunchedEffect(request, requests.waiting, requests.authorized) {
        if (request == null || requests.waiting) return@LaunchedEffect
        val batch = request.items.take(if (Build.VERSION.SDK_INT == 29) 1 else 500)
        val uris = batch.map { it.uri }
        try {
            if (Build.VERSION.SDK_INT >= 30 && !requests.authorized) {
                val prompt = withContext(Dispatchers.IO) {
                    when (request.action) {
                        Operation.ERASE -> MediaStore.createDeleteRequest(resolver,uris)
                        Operation.FOLDER -> MediaStore.createWriteRequest(resolver,uris)
                        else -> MediaStore.createTrashRequest(resolver,uris,request.action == Operation.TRASH)
                    }
                }
                requests.waiting = true
                launcher.launch(IntentSenderRequest.Builder(prompt).build())
            } else {
                try {
                    withContext(Dispatchers.IO) {
                        uris.forEach { uri ->
                            val changed = if (request.action == Operation.FOLDER)
                                resolver.update(uri, ContentValues().apply {
                                    put(MediaStore.MediaColumns.RELATIVE_PATH,request.path)
                                },null,null)
                            else {
                                check(request.action == Operation.ERASE && Build.VERSION.SDK_INT == 29)
                                resolver.delete(uri,null,null)
                            }
                            check(changed > 0) { "File no longer available" }
                        }
                    }
                    requests.advance(batch.size)
                    vm.refresh()
                } catch (e: RecoverableSecurityException) {
                    if (requests.authorized) throw e
                    requests.waiting = true
                    launcher.launch(IntentSenderRequest.Builder(e.userAction.actionIntent).build())
                }
            }
        } catch (e: Exception) {
            ensureActive()
            requests.active = null
            requests.waiting = false
            vm.refresh()
            vm.report(e.localizedMessage ?: "Android could not complete the request")
        }
    }
}

internal enum class ViewerAction(val title: String, val action: String) {
    SET_AS("Set as", Intent.ACTION_ATTACH_DATA),
    OPEN_WITH("Open with", Intent.ACTION_VIEW)
}

internal fun ViewerAction.intentFor(media: Media) = Intent(action).apply {
    setDataAndType(media.uri, media.mime)
    if (action == Intent.ACTION_ATTACH_DATA) putExtra("mimeType", media.mime)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
}

internal fun ViewerAction.launch(context: Context, media: Media, vm: GalleryModel) {
    try {
        context.startActivity(Intent.createChooser(intentFor(media), title))
    } catch (_: ActivityNotFoundException) {
        vm.report("No compatible app found")
    } catch (_: SecurityException) {
        vm.report("Android could not grant access to this file")
    }
}

fun share(context: Context, media: Media, vm: GalleryModel) {
    try {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = media.mime
            putExtra(Intent.EXTRA_STREAM,media.uri)
            clipData = ClipData.newUri(context.contentResolver,media.name,media.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(Intent.createChooser(send,"Share"))
    } catch (e: Exception) { vm.report("Unable to share this file") }
}
