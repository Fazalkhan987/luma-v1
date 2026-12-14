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

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.KeyboardType
import kotlin.math.*

@Composable
internal fun Strip(content: @Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),verticalAlignment = Alignment.CenterVertically,content = content)
}

@Composable
internal fun Choice(label: String, chosen: Boolean = false, onClick: ()->Unit) {
    FilterChip(chosen,onClick,label = { Text(label) })
}

@Composable
internal fun Swatches(color: Int, transparent: Boolean = false, choose: (Int)->Unit) {
    Strip {
        if (transparent) Choice("Clear",color == 0) { choose(0) }
        palette.forEachIndexed { index,tint ->
            Box(Modifier.size(38.dp).clip(CircleShape)
                .semantics { contentDescription = "Color ${index+1}" }
                .clickable { choose(tint) }.border(if (color == tint) 2.dp else 0.dp,
                    if (color == tint) MaterialTheme.colorScheme.primary else Color.Transparent,CircleShape)
                .padding(5.dp).background(Color(tint),CircleShape))
        }
    }
}

@Composable
internal fun Dial(name: String,value: Float,range: ClosedFloatingPointRange<Float> = 0f..1f,
                 finish: ()->Unit = {}, multiplier: Float = 100f, change: (Float)->Unit) {
    Row(Modifier.fillMaxWidth(),verticalAlignment = Alignment.CenterVertically) {
        Text(name,fontSize = 13.sp)
        Slider(value.coerceIn(range),change,Modifier.weight(1f).padding(horizontal = 12.dp)
            .semantics { contentDescription = name },valueRange = range,onValueChangeFinished = finish)
        Text((value*multiplier).roundToInt().toString(),fontSize = 12.sp,color = MaterialTheme.colorScheme.primary)
    }
}

@Composable
internal fun StudioControls(m: StudioModel, tool: Tool, editText: ()->Unit) {
    val e = m.edit
    val full = m.source?.bounds ?: return
    val ratios = listOf("Original" to 0f,"1:1" to 1f,"4:5" to .8f,"3:2" to 1.5f,"16:9" to 16/9f,"9:16" to 9/16f)
    when (tool) {
        Tool.Crop -> {
            Strip {
                ratios.forEach { (name,ratio) ->
                    Choice(name,e.crop == full.aspect(ratio)) { m.change(e.copy(crop = full.aspect(ratio))) }
                }
            }
            Strip {
                Choice("Rotate left") { m.change(e.copy(quarterTurns = (e.quarterTurns+3)%4)); m.tool = Tool.Mirror }
                Choice("Rotate right") { m.change(e.copy(quarterTurns = (e.quarterTurns+1)%4)); m.tool = Tool.Mirror }
                Choice("Reset crop") { m.change(e.copy(crop = full)) }
            }
        }
        Tool.Mirror -> Strip {
            Choice("Horizontal",e.flipX) { m.change(e.copy(flipX = !e.flipX)) }
            Choice("Vertical",e.flipY) { m.change(e.copy(flipY = !e.flipY)) }
            Choice("Rotate 90°") { m.change(e.copy(quarterTurns = (e.quarterTurns+1)%4)) }
            Choice("Reset") { m.change(e.copy(flipX = false,flipY = false,quarterTurns = 0)) }
        }
        Tool.Fit -> {
            Strip { ratios.forEach { (name,value) -> Choice(name,e.aspect == value) { m.change(e.copy(aspect = value)) } } }
            Dial("Padding",e.margin,0f..0.5f,m::finish) { m.change(e.copy(margin = it),false) }
            Swatches(e.background,true) { m.change(e.copy(background = it)) }
        }
        Tool.Resize -> ResizePanel(m)
        Tool.Filters -> {
            Strip {
                Look.entries.forEach { look ->
                    val tone = e.tone.copy(look = look,strength = 1f)
                    Column(Modifier.width(70.dp).clickable { m.change(e.copy(tone = tone)) },
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        val shape = RoundedCornerShape(12.dp)
                        Image(m.source!!.bitmap.asImageBitmap(),null,Modifier.size(62.dp).clip(shape)
                            .border(2.dp,if (e.tone.look == look) MaterialTheme.colorScheme.primary else Color.Transparent,shape),
                            contentScale = ContentScale.Crop,colorFilter = ColorFilter.colorMatrix(ColorMatrix(tone.matrix().array)))
                        Text(look.name,fontSize = 12.sp)
                    }
                }
            }
            if (e.tone.look != Look.Original) Dial("Intensity",e.tone.strength,finish = m::finish) {
                m.change(e.copy(tone = e.tone.copy(strength = it)),false)
            }
        }
        Tool.Adjust -> {
            var index by rememberSaveable { mutableIntStateOf(0) }
            val labels = listOf("Exposure","Contrast","Saturation","Warmth","Tint")
            val a = e.tone
            val values = listOf(a.exposure,a.contrast,a.saturation,a.warmth,a.tint)
            Strip {
                labels.forEachIndexed { i,name -> Choice(name,index == i) { index = i } }
                Choice("Reset") { m.change(e.copy(tone = Adjustments(look = a.look,strength = a.strength))) }
            }
            Dial(labels[index],values[index],-1f..1f,m::finish) { v ->
                val tone = when (index) {
                    0 -> a.copy(exposure = v)
                    1 -> a.copy(contrast = v)
                    2 -> a.copy(saturation = v)
                    3 -> a.copy(warmth = v)
                    else -> a.copy(tint = v)
                }
                m.change(e.copy(tone = tone),false)
            }
        }
        Tool.HDR -> {
            Strip {
                listOf("Off" to 0f,"Soft" to .33f,"Balanced" to .62f,"Bold" to 1f).forEach { (name,v) ->
                    Choice(name,e.hdr == v) { m.change(e.copy(hdr = v)) }
                }
            }
            Dial("Local contrast",e.hdr,finish = m::finish) { m.change(e.copy(hdr = it),false) }
        }
        Tool.Stickers -> {
            listOf("🌞 🌙 ⭐ 🌈 ⚡ 🌸 💐 🌿 🦋 🐱 🎉 🎈","❤️ 💜 💙 💯 🔥 ✨ 😎 😍 🤩 😂 🥳 ✌️").forEach { line ->
                Strip { line.split(' ').forEach { sticker ->
                    Text(sticker,Modifier.clickable { m.add(Kind.Sticker,sticker) }.padding(6.dp),fontSize = 30.sp)
                } }
            }
        }
        Tool.Doodle -> {
            Swatches(m.ink) { m.ink = it }
            Dial("Brush",m.brushSize,.002f..0.18f,multiplier = 1000f) { m.brushSize = it }
        }
        Tool.Cutout -> {
            Strip {
                MaskMode.entries.forEach { mode -> Choice(mode.name,m.mode == mode) { m.mode = mode } }
                Choice("Reset mask") { m.change(e.copy(masks = emptyList())) }
            }
            if (m.mode == MaskMode.Wand) Dial("Tolerance",e.tolerance,1f..150f,m::finish,1f) {
                m.change(e.copy(tolerance = it),false)
            } else Dial("Brush",m.brushSize,.002f..0.18f,multiplier = 1000f) { m.brushSize = it }
        }
        Tool.Layers -> LayersPanel(m,editText)
        Tool.Text,Tool.Add -> Unit // Launched directly from the toolbar.
    }
}

@Composable
private fun ResizePanel(model: StudioModel) {
    val edit = model.edit
    val frame = edit.frame
    var input by rememberSaveable(edit.longEdge) { mutableStateOf(max(frame.outW,frame.outH).toString()) }
    val target = input.toIntOrNull() ?: 0
    Row(verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(input,{ input = it.filter(Char::isDigit).take(5) },Modifier.weight(1f),
            label = { Text("Long edge in px") },singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        TextButton(onClick = { model.change(edit.copy(longEdge = target)) },enabled = target in 1..32768) { Text("Apply") }
    }
    Strip {
        Choice("Native",edit.longEdge == null) { input = frame.nativeEdge.toString(); model.change(edit.copy(longEdge = null)) }
        listOf(2160,1440,1080,720).forEach { edge ->
            Choice("$edge px",edit.longEdge == edge) { input = edge.toString(); model.change(edit.copy(longEdge = edge)) }
        }
    }
}

@Composable
private fun LayersPanel(m: StudioModel, editText: ()->Unit) {
    val layers = m.edit.layers
    if (layers.isEmpty()) Text("Add text, stickers, a drawing or another image to edit layers.")
    else Strip {
        layers.asReversed().forEach { layer ->
            Choice("${layer.id} · ${layer.label}",m.selected == layer.id) { m.selected = layer.id }
        }
    }
    val layer = m.current ?: return
    val index = layers.indexOf(layer)
    Strip {
        if (layer.kind == Kind.Text) Choice("Edit text",onClick = editText)
        if (index < layers.lastIndex) Choice("Forward") { m.shift(1) }
        if (index > 0) Choice("Backward") { m.shift(-1) }
        Choice(if (layer.visible) "Hide" else "Show") { m.setLayer(layer.copy(visible = !layer.visible)) }
        Choice("Center") { m.setLayer(layer.copy(center = m.edit.crop.center)) }
        Choice("Flip") { m.setLayer(layer.copy(flipped = !layer.flipped)) }
        Choice("Remove") { m.remove() }
    }
    var selected by rememberSaveable { mutableIntStateOf(0) }
    Strip { listOf("Size","Rotate","Opacity").forEachIndexed { i,name -> Choice(name,i == selected) { selected = i } } }
    when (selected) {
        0 -> Dial("Scale",layer.scale,.05f..6f,m::finish) { m.setLayer(layer.copy(scale = it),false) }
        1 -> Dial("Angle",layer.angle,-360f..360f,m::finish,1f) { m.setLayer(layer.copy(angle = it),false) }
        else -> Dial("Opacity",layer.opacity,finish = m::finish) { m.setLayer(layer.copy(opacity = it),false) }
    }
    if (layer.kind == Kind.Drawing || layer.kind == Kind.Text) Swatches(layer.color) { m.setLayer(layer.copy(color = it)) }
}

@Composable
internal fun TextLayerDialog(model: StudioModel, change: Boolean, close: ()->Unit) {
    val existing = model.current?.takeIf { change && it.kind == Kind.Text }
    var value by rememberSaveable { mutableStateOf(existing?.content.orEmpty()) }
    var color by rememberSaveable { mutableIntStateOf(existing?.color ?: model.ink) }
    var bold by rememberSaveable { mutableStateOf(existing?.bold ?: true) }
    AlertDialog(onDismissRequest = close,title = { Text(if (change) "Edit text" else "Add text") },
        text = {
            Column {
                OutlinedTextField(value,{ value = it.take(400) },placeholder = { Text("Your caption") },
                    maxLines = 4,textStyle = LocalTextStyle.current.copy(fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal))
                Choice("Bold",bold) { bold = !bold }
                Swatches(color) { color = it }
            }
        },confirmButton = {
            TextButton(enabled = value.isNotBlank(),onClick = {
                if (existing != null) model.setLayer(existing.copy(content = value,color = color,bold = bold))
                else model.add(Kind.Text,value,color,bold)
                close()
            }) { Text("Apply") }
        },dismissButton = { TextButton(onClick = close) { Text("Cancel") } })
}
