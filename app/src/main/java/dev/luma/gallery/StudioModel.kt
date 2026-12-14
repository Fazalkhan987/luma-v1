package dev.luma.gallery

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.runtime.*
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

internal val palette = listOf(0xffffffff,0xff15171e,0xffff5965,0xffffa65c,0xffffdc59,
    0xff80e7af,0xff51dbe5,0xff679fff,0xffbd95ff,0xffff90c2).map { it.toInt() }

internal class StudioModel(private val app: Context, private val uri: Uri) : ViewModel() {
    var source by mutableStateOf<SourcePhoto?>(null)
        private set
    var preview by mutableStateOf<SourcePhoto?>(null)
        private set
    private lateinit var history: EditHistory
    var edit by mutableStateOf(PhotoEdit(CropBox(0f,0f,1f,1f)))
        private set
    var canUndo by mutableStateOf(false)
        private set
    var canRedo by mutableStateOf(false)
        private set
    var tool by mutableStateOf<Tool?>(null)
    var selected by mutableStateOf<Int?>(null)
    var ink by mutableIntStateOf(palette.first())
    var brushSize by mutableFloatStateOf(.025f)
    var mode by mutableStateOf(MaskMode.Wand)
    var stroke by mutableStateOf<List<Point>>(emptyList())
    var error by mutableStateOf<String?>(null)
    var saving by mutableStateOf(false)
        private set
    var saved by mutableStateOf<Uri?>(null)
        private set
    var loadingImage by mutableStateOf(false)
        private set
    var processing by mutableStateOf(false)
        private set
    private var nextId = 1
    val images = mutableStateMapOf<String,Bitmap>()
    val current get() = edit.layers.find { it.id == selected }
    val unit get() = minOf(edit.frame.width,edit.frame.height)
    private data class Effects(val masks: List<MaskStroke>, val tolerance: Float, val hdr: Float)
    private val effects = MutableStateFlow(Effects(emptyList(),36f,0f))

    init {
        viewModelScope.launch {
            val photo = attempt { withContext(Dispatchers.IO) { decodePhoto(app,uri,1440) } } ?: return@launch
            source = photo
            preview = photo
            edit = PhotoEdit(photo.bounds)
            history = EditHistory(edit)
            // StateFlow conflates slider updates while a frame is being rendered.
            // Complete each frame so continuous input still produces live previews.
            effects.collect { fx ->
                processing = true
                try {
                    if (fx.masks.isEmpty() && fx.hdr == 0f) preview = photo
                    else {
                        attempt {
                            withContext(Dispatchers.Default) {
                                val result = photo.bitmap.copy(Bitmap.Config.ARGB_8888,true)
                                cutout(result,photo.bounds,fx.masks,fx.tolerance)
                                toneMap(result,fx.hdr)
                                photo.copy(bitmap = result)
                            }
                        }?.let { preview = it }
                    }
                } finally { processing = false }
            }
        }
    }

    private suspend fun <T> attempt(block: suspend ()->T): T? {
        try { return block() }
        catch (e: CancellationException) { throw e }
        catch (_: OutOfMemoryError) { error = "Not enough memory. Try a smaller image or output size." }
        catch (e: Exception) { error = e.localizedMessage ?: "Could not process the photo." }
        return null
    }

    fun change(value: PhotoEdit, commit: Boolean = true) {
        if (saving || source == null) return
        edit = value
        effects.value = Effects(value.masks,value.tolerance,value.hdr)
        if (commit) finish()
    }

    fun finish() {
        if (source == null) return
        history.commit(edit)
        canUndo = history.canUndo
        canRedo = history.canRedo
        if (current == null) selected = null
    }

    fun undo(redo: Boolean = false) {
        if (saving || source == null) return
        finish()
        if (redo) history.redo() else history.undo()
        change(history.current)
    }

    fun setLayer(layer: Layer, commit: Boolean = true) {
        change(edit.copy(layers = edit.layers.map { if (it.id == layer.id) layer else it }),commit)
    }

    fun remove() {
        change(edit.copy(layers = edit.layers.filterNot { it.id == selected }))
    }

    fun shift(step: Int) {
        val list = edit.layers.toMutableList()
        val index = list.indexOfFirst { it.id == selected }
        if (index >= 0 && index+step in list.indices) {
            list.add(index+step,list.removeAt(index))
            change(edit.copy(layers = list))
        }
    }

    fun add(kind: Kind, content: String, color: Int = ink, bold: Boolean = true) {
        val size = when (kind) {
            Kind.Text -> minOf(unit*.11f,edit.frame.width*1.2f/content.lines().maxOf { it.length }.coerceAtLeast(1))
            Kind.Sticker -> unit*.24f
            else -> unit*.44f
        }
        val layer = Layer(nextId++,kind,edit.crop.center,size,content,color,
            angle = -90f*edit.quarterTurns + if (edit.flipY) 180f else 0f,
            flipped = edit.flipX != edit.flipY,bold = bold)
        change(edit.copy(layers = edit.layers+layer))
        selected = layer.id
        tool = Tool.Layers
    }

    fun importImage(uri: Uri) {
        if (loadingImage || saving) return
        loadingImage = true
        viewModelScope.launch {
            try {
                val key = uri.toString()
                val bitmap = images[key] ?: attempt { withContext(Dispatchers.IO) {
                    decodePhoto(app,uri,1024).bitmap
                } } ?: return@launch
                images[key] = bitmap
                add(Kind.Image,key)
            } finally { loadingImage = false }
        }
    }

    fun applyStroke() {
        val points = stroke
        stroke = emptyList()
        if (points.isEmpty()) return
        if (tool == Tool.Cutout) {
            val mask = MaskStroke(mode,if (mode == MaskMode.Wand) points.take(1) else points,brushSize*unit)
            change(edit.copy(masks = edit.masks+mask))
        } else if (tool == Tool.Doodle) {
            val center = Point((points.minOf { it.x }+points.maxOf { it.x })/2,
                (points.minOf { it.y }+points.maxOf { it.y })/2)
            val line = Layer(nextId++,Kind.Drawing,center,brushSize*unit,color = ink,points = points.map { it-center })
            change(edit.copy(layers = edit.layers+line))
            selected = line.id
        }
    }

    fun save() {
        if (saving || source == null || loadingImage) return
        val snapshot = edit
        saving = true
        viewModelScope.launch {
            try { saved = attempt { exportPhoto(app,uri,snapshot) } }
            finally { saving = false }
        }
    }
}
