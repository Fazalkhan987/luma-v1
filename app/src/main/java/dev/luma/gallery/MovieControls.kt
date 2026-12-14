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

import androidx.compose.ui.semantics.*
import kotlin.math.*

@Composable
private fun Chips(content: @Composable RowScope.()->Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        verticalAlignment = Alignment.CenterVertically,horizontalArrangement = Arrangement.spacedBy(7.dp),content = content)
}

@Composable
private fun Chip(text: String,selected: Boolean = false,click: ()->Unit) {
    FilterChip(selected,click,label = { Text(text) })
}

@Composable
private fun MovieSlider(name: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f,
                        unit: String = "%",pause: ()->Unit, set: (Float)->Unit) {
    var working by remember(value) { mutableStateOf<Float?>(null) }
    val current = working ?: value
    Row(Modifier.fillMaxWidth().height(44.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(name,fontSize = 13.sp)
        Slider(current.coerceIn(range),{ pause(); working = it },
            Modifier.weight(1f).padding(horizontal = 10.dp).semantics { contentDescription = name },
            valueRange = range,onValueChangeFinished = { working?.let(set); working = null })
        val display = when (unit) {
            "ms" -> movieTime(current.toLong())
            "×" -> "%.2f×".format(current)
            else -> "${(current*100).roundToInt()}%"
        }
        Text(display,fontSize = 12.sp,color = studioColors.primary)
    }
}

@Composable
internal fun MovieControls(s: VideoSession,p: VideoProject,music: ()->Unit,merge: ()->Unit) {
    val index = s.index
    val c = p.clips[index]
    val pause = { s.playing = false }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(if (s.tool == MovieTool.Transitions) "After clip ${index+1}" else "Clip ${index+1} / ${p.clips.size}",
            fontSize = 12.sp,color = studioColors.primary)
        Text(c.source.name,Modifier.weight(1f).padding(start = 10.dp),fontSize = 12.sp,maxLines = 1,overflow = TextOverflow.Ellipsis)
    }
    when (s.tool) {
        MovieTool.Trim -> {
            var range by remember(c) { mutableStateOf(c.from.toFloat()..c.to.toFloat()) }
            val minGap = min(200L,c.source.duration).toFloat()
            RangeSlider(range,{ next ->
                pause()
                range = if (next.start != range.start)
                    min(next.start,range.endInclusive-minGap).coerceAtLeast(0f)..range.endInclusive
                else range.start..max(next.endInclusive,range.start+minGap).coerceAtMost(c.source.duration.toFloat())
            },valueRange = 0f..c.source.duration.toFloat(),onValueChangeFinished = {
                val next = c.copy(from = range.start.roundToLong(),to = range.endInclusive.roundToLong())
                s.change(next,if (next.from != c.from) 0 else (next.length-140).coerceAtLeast(0))
            })
            Chips {
                Text("${movieTime(range.start.toLong())}  –  ${movieTime(range.endInclusive.toLong())}",fontSize = 12.sp)
                val point = (c.from+(s.position-p.starts[index])*c.speed.toDouble()).roundToLong()
                TextButton(enabled = point > c.from && c.to-point >= 200,onClick = { s.change(c.copy(from = point),0) }) { Text("Set in") }
                TextButton(enabled = point-c.from >= 200 && point < c.to,onClick = { s.change(c.copy(to = point)) }) { Text("Set out") }
                TextButton(onClick = { s.change(c.copy(from = 0,to = c.source.duration),0) }) { Text("Reset") }
            }
        }
        MovieTool.Order -> {
            Chips {
                if (index > 0) Chip("Earlier") { s.move(-1) }
                if (index < p.clips.lastIndex) Chip("Later") { s.move(1) }
                Chip("Duplicate") {
                    val next = p.copy(clips = p.clips.toMutableList().apply { add(index+1,c) })
                    s.commit(next,next.starts[index+1])
                }
                if (p.clips.size > 1) Chip("Remove") { s.remove() }
                Chip("Add videos",click = merge)
            }
        }
        MovieTool.Speed -> {
            Chips { listOf(.25f,.5f,.75f,1f,1.25f,1.5f,2f,3f,4f).forEach {
                Chip("$it×",c.speed == it) { s.change(c.copy(speed = it)) }
            } }
            MovieSlider("Speed",c.speed,.25f..4f,"×",pause) { s.change(c.copy(speed = (it*100).roundToInt()/100f)) }
        }
        MovieTool.Crop -> {
            val src = p.clips.first().source
            Chips {
                listOf("Source" to src.width.toFloat()/src.height,"9:16" to 9/16f,"1:1" to 1f,
                    "4:5" to .8f,"16:9" to 16/9f,"4:3" to 4/3f).forEach { (name,ratio) ->
                    Chip(name,p.aspect == ratio) { s.commit(p.copy(aspect = ratio)) }
                }
                Chip("Reset clip") { s.change(c.copy(zoom = 1f,x = 0f,y = 0f)) }
            }
            MovieSlider("Zoom",c.zoom,1f..4f,"×",pause) { s.change(c.copy(zoom = it)) }
            if (c.crop(p.aspect).width < .9999f)
                MovieSlider("Horizontal",c.x,-1f..1f,pause = pause) { s.change(c.copy(x = it)) }
            if (c.crop(p.aspect).height < .9999f)
                MovieSlider("Vertical",c.y,-1f..1f,pause = pause) { s.change(c.copy(y = it)) }
            Text("Ratio applies to the movie. Zoom and position apply to this clip.",style = MaterialTheme.typography.bodySmall)
        }
        MovieTool.Filters -> Chips {
            Look.entries.forEach { look -> Chip(look.name,c.filter == look) { s.change(c.copy(filter = look)) } }
        }
        MovieTool.Text -> {
            var dialog by rememberSaveable { mutableStateOf(false) }
            if (dialog) CaptionDialog(c.title,{ dialog = false }) { title -> s.change(c.copy(title = title)); dialog = false }
            Chips {
                Chip(if (c.title.text.isBlank()) "Add caption" else "Edit caption") { dialog = true }
                if (c.title.text.isNotBlank()) {
                    Chip("Remove") { s.change(c.copy(title = Caption())) }
                    Text(c.title.text.take(35),maxLines = 1)
                }
            }
            if (c.title.text.isNotBlank()) {
                MovieSlider("Position",c.title.y,-1f..1f,pause = pause) { s.change(c.copy(title = c.title.copy(y = it))) }
                MovieSlider("Size",c.title.size,.025f..0.15f,pause = pause) { s.change(c.copy(title = c.title.copy(size = it))) }
            }
        }
        MovieTool.Music -> {
            val track = p.music
            Chips {
                Chip(if (track == null) "Add music" else "Replace",click = music)
                if (track != null) {
                    Chip("Remove") { s.commit(p.copy(music = null)) }
                    Text(track.source.name.take(45),fontSize = 12.sp)
                }
            }
            if (c.source.hasAudio) MovieSlider("Clip volume",c.gain,pause = pause) { s.change(c.copy(gain = it)) }
            if (track != null) {
                MovieSlider("Music",track.gain,pause = pause) { s.commit(p.copy(music = track.copy(gain = it))) }
                if (track.source.duration > 500) MovieSlider("Start in song",track.start.toFloat(),
                    0f..(track.source.duration-500).toFloat(),"ms",pause) { s.commit(p.copy(music = track.copy(start = it.toLong()))) }
                Text("Music repeats to the end of the movie.",fontSize = 12.sp)
            }
        }
        MovieTool.Transitions -> {
            if (index == p.clips.lastIndex) {
                Chips {
                    if (index > 0) Chip("Previous join") { s.seek(p.starts[index-1]) }
                    Chip("Add videos",click = merge)
                }
                Text("Select a clip that has another clip after it.",fontSize = 12.sp)
            } else {
                Chips {
                    CutStyle.entries.forEach { style ->
                        Chip(style.name,c.transition == style) {
                            s.change(c.copy(transition = style),max(0,c.length-600))
                        }
                    }
                    Chip("Play join") {
                        s.seek(p.starts[index+1]-min(c.length,1200L))
                        s.playing = true
                    }
                }
                if (c.transition != CutStyle.Cut)
                    MovieSlider("Duration",c.fadeMs.toFloat(),200f..1600f,"ms",pause) { s.change(c.copy(fadeMs = it.toLong())) }
            }
        }
        MovieTool.Split, MovieTool.Merge -> Unit // Direct toolbar actions.
    }
}

@Composable
private fun CaptionDialog(initial: Caption,cancel: ()->Unit,apply: (Caption)->Unit) {
    var text by rememberSaveable { mutableStateOf(initial.text) }
    var tint by rememberSaveable { mutableIntStateOf(initial.color) }
    AlertDialog(onDismissRequest = cancel,title = { Text("Clip caption") },text = {
        Column {
            OutlinedTextField(text,{ text = it.take(150).lines().take(3).joinToString("\n") },
                placeholder = { Text("Enter text") },maxLines = 3)
            Chips {
                palette.forEach { color ->
                    Box(Modifier.size(40.dp).clip(CircleShape).clickable { tint = color }
                        .border(2.dp,if (color == tint) studioColors.primary else Color.Transparent,CircleShape)
                        .padding(6.dp).background(Color(color),CircleShape))
                }
            }
            Text("Visible for this clip. Split the clip to limit caption timing.",fontSize = 12.sp)
        }
    },confirmButton = { TextButton(enabled = text.isNotBlank(),onClick = { apply(initial.copy(text = text.trim(),color = tint)) }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = cancel) { Text("Cancel") } })
}
