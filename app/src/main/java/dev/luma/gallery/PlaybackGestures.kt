package dev.luma.gallery

import androidx.compose.foundation.gestures.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import kotlin.math.abs

private enum class Motion { Seek, Volume, Light, Pinch }

internal fun Modifier.playbackGestures(model: PlaybackModel, screenLight: Float) = this
    .semantics { contentDescription = "Video gestures" }
    .pointerInput(model,model.locked) {
        fun toggle() {
            model.visible = !model.visible
            model.interact()
        }
        if (model.locked) awaitEachGesture {
            awaitFirstDown().consume()
            model.visible = true
            model.interact()
            do {
                val event = awaitPointerEvent()
                event.changes.forEach { it.consume() }
            } while (event.changes.any { it.pressed })
            model.interact()
        } else detectTapGestures(
            onTap = { toggle() },
            onDoubleTap = { point ->
                when {
                    point.x < size.width*.35f -> model.jump(-10_000L)
                    point.x > size.width*.65f -> model.jump(10_000L)
                    else -> {
                        model.togglePlay()
                        model.hint(if (model.requested) "Play" else "Pause")
                    }
                }
            }
        )
    }
    .pointerInput(model,model.locked,screenLight) {
        if (model.locked) return@pointerInput
        awaitEachGesture {
            val first = awaitFirstDown(requireUnconsumed = false)
            val origin = first.position
            val startTime = model.engine.currentPosition.coerceAtLeast(0)
            val gain = model.gain
            val light = model.brightness.takeIf { it >= 0 } ?: screenLight
            var motion: Motion? = null
            try {
                while (true) {
                    val event = awaitPointerEvent()
                    val active = event.changes.filter { it.pressed }
                    if (active.isEmpty()) break
                    if (active.size > 1) {
                        motion = Motion.Pinch
                        model.scrubbing = null
                    }
                    val delta = active.first().position-origin
                    if (motion == null && delta.getDistance() > viewConfiguration.touchSlop) {
                        motion = when {
                            abs(delta.x) > abs(delta.y) -> Motion.Seek
                            origin.x < size.width/2f -> Motion.Light
                            else -> Motion.Volume
                        }
                    }
                    if (motion == null) continue
                    model.dragging = true
                    event.changes.forEach { it.consume() }
                    val adjustment = -delta.y/(size.height*.72f)
                    when (motion) {
                        Motion.Seek -> {
                            val time = seekBySwipe(startTime,model.duration,delta.x/size.width)
                            model.scrubbing = time
                            val seconds = (time-startTime)/1000
                            val signed = if (seconds > 0) "+$seconds" else "$seconds"
                            model.hint("${playerTime(time)}   ($signed s)")
                        }
                        Motion.Light -> model.light(light+adjustment)
                        Motion.Volume -> model.volume(gain+adjustment)
                        Motion.Pinch -> if (active.size > 1) {
                            val center = event.calculateCentroid(useCurrent = false)
                            if (center != Offset.Unspecified)
                                model.pinch(event.calculateZoom(),event.calculatePan(),center,size.width,size.height)
                        }
                    }
                }
                if (motion == Motion.Seek) model.scrubbing?.let { model.seek(it) }
            } finally {
                model.dragging = false
                model.scrubbing = null
            }
        }
    }
