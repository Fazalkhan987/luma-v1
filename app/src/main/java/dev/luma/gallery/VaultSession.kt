package dev.luma.gallery

import android.app.Application
import android.app.RecoverableSecurityException
import android.content.IntentSender
import android.os.Build
import android.provider.MediaStore
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.google.crypto.tink.StreamingAead
import kotlinx.coroutines.*
import java.io.File

internal data class VaultInput(val selected: List<Media> = emptyList(),val legacy: List<Media> = emptyList())
internal data class Approval(val sender: IntentSender,val batch: List<PrivateItem>)

internal class VaultSession(
    private val app: Application,private val catalog: Catalog,input: VaultInput,
    private val root: File = File(app.noBackupFilesDir,"vault-v1"),alias: String = "luma.vault.access.v1"
) : ViewModel() {
    private val credentials = VaultCredentials(root,alias)
    private val resolver = app.contentResolver
    var questions by mutableStateOf<List<Int>?>(null)
        private set
    var initialized by mutableStateOf(false)
        private set
    var files by mutableStateOf<VaultStore?>(null)
        private set
    var entries by mutableStateOf(emptyList<PrivateItem>())
        private set
    var selected by mutableStateOf(input.selected)
        private set
    var legacy by mutableStateOf(input.legacy)
        private set
    var message by mutableStateOf<String?>(null)
    var progress by mutableStateOf<String?>(null)
        private set
    var approval by mutableStateOf<Approval?>(null)
        private set
    var waiting by mutableStateOf(false)
        private set
    var epoch by mutableIntStateOf(0)
        private set
    private var task: Job? = null
    private var invalidated = false

    init { initialize() }

    private fun initialize() = runTask("Checking vault…") {
        questions = withContext(Dispatchers.IO) { credentials.questions() }
        initialized = true
    }

    private fun runTask(label: String, action: suspend ()->Unit) {
        if (progress != null || waiting) return
        progress = label
        message = null
        val ticket = epoch
        task = viewModelScope.launch {
            try {
                action()
            } catch (e: Exception) {
                ensureActive()
                message = when (e) {
                    is VaultMessage -> e.message
                    is SecurityException -> "Media access was denied. Grant access or try again."
                    else -> if (files == null) "Could not open the vault. Check device storage and try again."
                        else "Transfer interrupted. Check storage and permissions. Pending items may still be public."
                }
            } finally {
                if (epoch == ticket) {
                    try {
                        if (files != null) refresh()
                    } catch (_: Exception) {
                        if (epoch == ticket) message = "Could not refresh vault files."
                    }
                    if (epoch == ticket) progress = null
                }
            }
        }
    }

    private suspend fun refresh() {
        val store = files ?: return
        val (items,damaged) = withContext(Dispatchers.IO) { store.list() }
        entries = items
        if (damaged > 0) message = "$damaged encrypted records could not be read. Their files have been kept."
    }

    fun authorize(pin: String,ids: List<Int>,answers: List<String>?,newPin: String? = null) {
        runTask("Checking credentials…") {
            val pair = withContext(Dispatchers.IO) {
                val cipher: StreamingAead = if (questions == null) credentials.create(pin,ids,checkNotNull(answers))
                    else credentials.unlock(pin,answers,newPin)
                cipher to credentials.questions()
            }
            questions = pair.second
            files = VaultStore(app,root,pair.first)
            if (newPin != null) message = "PIN updated."
        }
    }

    fun lock() {
        epoch++
        task?.cancel()
        files = null
        entries = emptyList()
        message = null
        progress = null
        invalidated = true
        if (!waiting) approval = null
    }

    fun resume() {
        if (invalidated && !waiting) {
            invalidated = false
            initialize()
        }
    }

    fun skipSelection() { selected = emptyList() }
    fun migrate() { selected = legacy }

    fun revealLegacy() = runTask("Updating library…") {
        checkNotNull(files)
        catalog.change(legacy.map { it.key },"show",null)
        legacy = emptyList()
    }

    fun hide() {
        val store = files ?: return
        val items = selected
        if (items.isEmpty()) return
        runTask("Encrypting…") {
            val staged = mutableListOf<PrivateItem>()
            val existing = entries.filter { it.pending }.associateBy { it.original }
            for ((n,item) in items.withIndex()) {
                progress = "Encrypting ${n+1} of ${items.size}…"
                val record = withContext(Dispatchers.IO) {
                    existing[item.key]?.also { store.verify(it) } ?: store.stage(item)
                }
                staged += record
            }
            selected = emptyList()
            requestRemoval(staged)
        }
    }

    fun retry(item: PrivateItem) {
        val store = files ?: return
        if (!item.pending) return
        runTask("Verifying both copies…") {
            withContext(Dispatchers.IO) { store.verify(item) }
            requestRemoval(listOf(item))
        }
    }

    private suspend fun requestRemoval(staged: List<PrivateItem>) {
        if (Build.VERSION.SDK_INT >= 30) {
            val batch = staged.take(500)
            val sender = withContext(Dispatchers.IO) {
                MediaStore.createDeleteRequest(resolver,batch.map { it.uri }).intentSender
            }
            approval = Approval(sender,staged)
        } else {
            for ((index,item) in staged.withIndex()) {
                try {
                    withContext(Dispatchers.IO) {
                        check(resolver.delete(item.uri,null,null) == 1)
                        VaultStore.confirm(root,item.id)
                    }
                    completed(listOf(item))
                } catch (e: RecoverableSecurityException) {
                    approval = Approval(e.userAction.actionIntent.intentSender,staged.drop(index))
                    return
                }
            }
        }
    }

    private fun completed(items: List<PrivateItem>) {
        val removed = items.map { it.original }.toSet()
        legacy = legacy.filterNot { it.key in removed }
        message = "Moved to the private vault."
    }

    fun launched() { waiting = true }

    fun result(accepted: Boolean) {
        val batch = approval?.batch.orEmpty()
        approval = null
        waiting = false
        if (batch.isEmpty()) return
        if (!accepted) {
            message = "Removal canceled. The original may still be visible. Retry or unhide the pending copy."
            resume()
            return
        }
        runTask("Finishing transfer…") {
            if (Build.VERSION.SDK_INT >= 30) {
                val done = batch.take(500)
                withContext(Dispatchers.IO) { done.forEach { VaultStore.confirm(root,it.id) } }
                completed(done)
                if (files != null && batch.size > 500) requestRemoval(batch.drop(500))
            } else if (files != null) {
                withContext(Dispatchers.IO) { files?.verify(batch.first()) }
                requestRemoval(batch)
            }
        }
    }

    fun unhide(items: List<PrivateItem>) {
        val store = files ?: return
        runTask("Restoring…") {
            for ((index,item) in items.withIndex()) {
                progress = "Restoring ${index+1} of ${items.size}…"
                val uri = withContext(Dispatchers.IO) { store.restore(item) }
                catalog.restored(item.original,uri.toString())
                withContext(Dispatchers.IO) { store.finishRestore(item) }
                legacy = legacy.filterNot { it.key == item.original }
            }
            message = "Restored to the public gallery."
        }
    }
}
