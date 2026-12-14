package dev.luma.gallery

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp

@Composable
private fun NumberField(label: String, value: Int, maximum: Int, modifier: Modifier, change: (Int) -> Unit) {
    OutlinedTextField(if (value == 0) "" else value.toString(), { text ->
        if (text.length <= maximum.toString().length && text.all { it in '0'..'9' }) change(text.toIntOrNull() ?: 0)
    },modifier,label = { Text(label) },singleLine = true,isError = value !in 1..maximum,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
}

@Composable
private fun ToggleRow(label: String, enabled: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(enabled,role = Role.Switch,onValueChange = change)
        .heightIn(min = 48.dp),verticalAlignment = Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style = MaterialTheme.typography.bodyMedium)
        Switch(enabled,null)
    }
}

@Composable
internal fun CompressionControls(spec: CompressionSpec, output: ImageOutput,
                                 change: (CompressionSpec) -> Unit, quality: (Int) -> Unit) {
    val target = spec.target
    var lastLimit by remember { mutableLongStateOf(500_000L) }
    Strip {
        Choice("Target file size",target != null) { change(spec.copy(target = lastLimit)) }
        Choice("Manual quality",target == null) { change(spec.copy(target = null)) }
    }
    if (target != null) {
        fun setLimit(kb: Int) {
            lastLimit = kb * 1000L
            change(spec.copy(target = lastLimit))
        }
        NumberField("Maximum KB per image",(target / 1000).toInt(),100000,Modifier.fillMaxWidth(),::setLimit)
        Strip {
            listOf(50,100,200,500,1000,2000).forEach { kb ->
                Choice(if (kb < 1000) "$kb KB" else "${kb/1000} MB",target == kb*1000L) { setLimit(kb) }
            }
        }
        ToggleRow("Allow smaller dimensions to meet target",spec.allowResize) {
            change(spec.copy(allowResize = it))
        }
        Text(if (spec.allowResize) "Luma adjusts quality first, then reduces dimensions if needed."
            else "If the limit can’t be met at this resolution, the image is skipped.",
            style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
    } else {
        Strip {
            for ((label,q) in listOf("Small" to 45,"Balanced" to 75,"High quality" to 92)) {
                Choice(label,output.quality == q) { quality(q) }
            }
        }
    }
    ToggleRow("Only save smaller copies",spec.smallerOnly) { change(spec.copy(smallerOnly = it)) }
}

@Composable
internal fun ResizeControls(spec: ResizeSpec, plan: ResizePlan?, change: (ResizeSpec) -> Unit) {
    val mode = spec.mode
    Strip {
        ResizeMode.entries.forEach { option ->
            Choice(option.title,option == mode) { change(spec.copy(mode = option)) }
        }
    }
    Text(when (mode) {
        ResizeMode.Fit -> "Keep proportions within both limits."
        ResizeMode.Width -> "Set the width. Height follows each photo’s proportions."
        ResizeMode.Height -> "Set the height. Width follows each photo’s proportions."
        ResizeMode.Percent -> "Scale each original by 1–400%."
        ResizeMode.Crop -> "Fill the exact dimensions by cropping the excess."
        ResizeMode.Pad -> "Keep the full image and add a border to reach the exact dimensions."
        ResizeMode.Stretch -> "Set both sides independently. This can distort the image."
    },style = MaterialTheme.typography.bodySmall,color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (mode == ResizeMode.Percent) {
        NumberField("Scale (%)",spec.percent,400,Modifier.fillMaxWidth()) { change(spec.copy(percent = it)) }
        Strip { for (value in listOf(25,50,75,100,150,200)) {
            Choice("$value%",spec.percent == value) { change(spec.copy(percent = value)) }
        } }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (mode.needsWidth) NumberField("Width (px)",spec.width,8192,Modifier.weight(1f)) {
                change(spec.copy(width = it))
            }
            if (mode.needsHeight) NumberField("Height (px)",spec.height,8192,Modifier.weight(1f)) {
                change(spec.copy(height = it))
            }
        }
        Strip {
            if (mode.needsWidth && mode.needsHeight) {
                Choice("Swap sides") { change(spec.copy(width = spec.height,height = spec.width)) }
                for ((w,h) in listOf(1080 to 1080,1080 to 1350,1080 to 1920,1280 to 720,1920 to 1080,3840 to 2160)) {
                    Choice("$w × $h",spec.width == w && spec.height == h) { change(spec.copy(width = w,height = h)) }
                }
            } else for (side in listOf(480,800,1080,1280,1920,2048,3840)) {
                Choice("$side px",side == if (mode.needsWidth) spec.width else spec.height) {
                    change(if (mode.needsWidth) spec.copy(width = side) else spec.copy(height = side))
                }
            }
        }
        if (mode.canLimit) ToggleRow("Don’t enlarge smaller photos",spec.noEnlarge) {
            change(spec.copy(noEnlarge = it))
        }
        if (mode == ResizeMode.Crop || mode == ResizeMode.Pad) {
            Strip {
                listOf("Top / left","Center","Bottom / right").forEachIndexed { i,label ->
                    Choice(label,spec.anchor == i*.5f) { change(spec.copy(anchor = i*.5f)) }
                }
            }
            if (mode == ResizeMode.Pad) {
                Text("Padding color",style = MaterialTheme.typography.labelLarge)
                Swatches(spec.background,true) { change(spec.copy(background = it)) }
            }
        }
    }
    if (plan != null) Text("Selected output  ·  ${plan.width} × ${plan.height} px",
        style = MaterialTheme.typography.titleMedium,color = MaterialTheme.colorScheme.primary)
}
