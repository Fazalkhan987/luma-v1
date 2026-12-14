package dev.luma.gallery

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*

internal enum class MovieTool(val label: String) {
    Trim("Trim"), Split("Split"), Merge("Merge"), Crop("Crop"), Speed("Speed"),
    Filters("Filters"), Text("Text"), Music("Music"), Transitions("Transitions"), Order("Clips")
}

internal class VideoSession(private val app: Context, input: Uri): ViewModel() {
    private lateinit var history: VideoHistory
    var project by mutableStateOf<VideoProject?>(null)
        private set
    var tool by mutableStateOf(MovieTool.Trim)
    var position by mutableLongStateOf(0L)
        private set
    var seekId by mutableIntStateOf(0)
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var playing by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    var previewError by mutableStateOf<String?>(null)
    var loading by mutableStateOf(true)
        private set
    var progress by mutableIntStateOf(-1)
        private set
    var saved by mutableStateOf<Uri?>(null)
        private set
    var exporting by mutableStateOf(false)
        private set
    private var exportJob: Job? = null
    val index get() = project?.indexAt(position) ?: 0

    init { append(listOf(input)) }

    private fun read(block: suspend ()->Unit) {
        playing = false
        loading = true
        viewModelScope.launch {
            try { block() }
            catch (e: Exception) {
                ensureActive()
                error = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Cannot open this file. Choose another local file."
            } finally { loading = false }
        }
    }

    fun append(files: List<Uri>) {
        if (files.isEmpty()) return
        read {
            val added = withContext(Dispatchers.IO) { files.map { Segment(readSource(app,it,true)) } }
            val old = project
            if (old == null) {
                val initial = VideoProject(added)
                history = VideoHistory(initial)
                project = initial
            } else {
                commit(old.copy(clips = old.clips+added),old.duration)
                tool = MovieTool.Order
            }
        }
    }

    fun soundtrack(uri: Uri) {
        read {
            val audio = withContext(Dispatchers.IO) { readSource(app,uri,false) }
            project?.let { commit(it.copy(music = MusicTrack(audio))) }
        }
    }

    fun seek(ms: Long) {
        val project = project ?: return
        playing = false
        position = ms.coerceIn(0,project.duration-1)
        seekId++
    }

    fun clock(ms: Long) {
        val project = project ?: return
        position = ms.coerceIn(0,project.duration-1)
    }

    fun commit(next: VideoProject, ms: Long = position) {
        if (exporting) return
        history.commit(next)
        apply(ms)
    }
    private fun apply(ms: Long) {
        canUndo = history.canUndo
        canRedo = history.canRedo
        project = history.value
        seek(ms)
    }
    fun step(redo: Boolean) {
        history.step(redo)
        apply(position)
    }
    fun change(segment: Segment, offset: Long? = null) {
        val p = project ?: return
        val i = index
        val old = p.clips[i]
        val absolute = old.from+(position-p.starts[i])*old.speed
        val local = offset ?: ((absolute-segment.from)/segment.speed).toLong()
        commit(p.update(i,segment),p.starts[i]+local.coerceIn(0,segment.length-1))
    }
    fun split() {
        val p = project ?: return
        val next = p.split(position)
        if (next == null) {
            error = "Move the playhead at least 0.2 seconds from both ends of the clip."
            return
        }
        commit(next,next.starts[index+1])
        tool = MovieTool.Order
    }
    fun move(delta: Int) {
        val p = project ?: return
        val destination = index+delta
        if (destination !in p.clips.indices) return
        val next = p.moved(index,destination)
        commit(next,next.starts[destination])
    }
    fun remove() {
        val p = project ?: return
        val next = p.removed(index)
        commit(next,next.starts[index.coerceAtMost(next.clips.lastIndex)])
    }
    fun save() {
        val snapshot = project ?: return
        if (loading || exporting) return
        playing = false
        progress = -1
        exporting = true
        exportJob = viewModelScope.launch {
            try {
                // Let the preview release its codecs before acquiring the export encoder.
                yield()
                saved = exportMovie(app,snapshot) { progress = it }
            } catch (e: Exception) {
                ensureActive()
                error = "Export failed. ${e.localizedMessage.orEmpty()} Try a smaller resolution or check free storage."
            } finally { exporting = false }
        }
    }
    fun cancelExport() { exportJob?.cancel() }
}
