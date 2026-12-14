package dev.luma.gallery

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever as Metadata
import android.provider.MediaStore.MediaColumns as Columns
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.exifinterface.media.ExifInterface as Exif
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.DateFormat
import java.text.NumberFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

@Composable
internal fun FileDetailsDialog(media: Media, dismiss: () -> Unit) {
    val context = LocalContext.current
    val details by produceState<FileDetails?>(null, media) {
        value = withContext(Dispatchers.IO) { readDetails(context, media) }
    }
    Dialog(onDismissRequest = dismiss) {
        Surface(shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
                Text("File details", Modifier.padding(top = 20.dp, bottom = 12.dp),
                    style = MaterialTheme.typography.headlineSmall)
                val result = details
                if (result == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                } else {
                    SelectionContainer(Modifier.weight(1f, fill = false)) {
                        Column(Modifier.verticalScroll(rememberScrollState())) {
                            for ((heading, fields) in result.sections) {
                                Text(heading, Modifier.padding(vertical = 8.dp),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.primary)
                                for ((label, value) in fields) {
                                    Text(label, style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(value, Modifier.padding(bottom = 10.dp),
                                        style = MaterialTheme.typography.bodyLarge)
                                }
                                HorizontalDivider()
                            }
                            if (result.incomplete) Text("Some metadata could not be read.",
                                Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                TextButton(onClick = dismiss, modifier = Modifier.align(Alignment.End).padding(vertical = 6.dp)) {
                    Text("Done")
                }
            }
        }
    }
}

internal class FileDetails {
    val sections = linkedMapOf<String, MutableMap<String, String>>()
    var incomplete = false

    fun add(section: String, label: String, value: Any?) {
        val text = value?.toString()?.trim()?.takeIf { it.isNotEmpty() } ?: return
        sections.getOrPut(section) { linkedMapOf() }[label] = text
    }

    // Keep independent sources available if a provider or decoder rejects the file.
    fun readSource(block: () -> Unit) {
        try { block() } catch (_: Exception) { incomplete = true }
    }

    fun dimensions(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        var a = width
        var b = height
        while (b != 0) {
            val remainder = a % b
            a = b
            b = remainder
        }
        add("File", "Dimensions", "$width × $height px")
        add("File", "Aspect ratio", "${width / a}:${height / a}")
        add("File", "Resolution", "%.2f MP".format(width * height.toDouble() / 1_000_000))
    }

    fun duration(ms: Long) {
        if (ms > 0) add("File", "Duration", String.format(Locale.ROOT, "%d:%02d:%02d.%03d",
            ms / 3600000, ms / 60000 % 60, ms / 1000 % 60, ms % 1000))
    }
}

internal fun readDetails(context: Context, media: Media) = FileDetails().apply {
    val resolver = context.contentResolver
    add("File", "Name", media.name)
    add("File", "MIME type", media.mime)
    add("File", "Size", Formatter.formatFileSize(context, media.bytes) +
        " (${NumberFormat.getIntegerInstance().format(media.bytes)} bytes)")
    dimensions(media.width, media.height)
    if (media.video) duration(media.duration)
    add("Storage", "Folder", media.folder)
    add("Storage", "Content URI", media.key)
    val dates = DateFormat.getDateTimeInstance(DateFormat.LONG, DateFormat.LONG)
    fun date(label: String, ms: Long) {
        if (ms > 0) add("Dates", label, dates.format(Date(ms)))
    }
    readSource {
        val columns = arrayOf(Columns.DATE_TAKEN, Columns.DATE_ADDED, Columns.DATE_MODIFIED,
            Columns.VOLUME_NAME, Columns.DATA)
        resolver.query(media.uri, columns, null, null, null)?.use {
            if (it.moveToFirst()) {
                date("Taken", it.getLong(0))
                date("Added", it.getLong(1) * 1000)
                date("Last modified", it.getLong(2) * 1000)
                add("Storage", "Volume", it.getString(3))
                add("Storage", "File path", it.getString(4))
            }
        }
    }
    if ("Dates" !in sections) date("Gallery date", media.time)
    if (media.trashed) date("Trash expires", media.expires)
    if (media.video) {
        readSource { videoDetails(context, media) }
        readSource { tracks(context, media) }
    } else {
        readSource {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            resolver.openInputStream(media.uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
            dimensions(bounds.outWidth, bounds.outHeight)
            add("Image", "Color space", bounds.outColorSpace?.name)
        }
        readSource {
            checkNotNull(resolver.openInputStream(media.uri)).use { photoDetails(Exif(it)) }
        }
    }
}

private fun FileDetails.photoDetails(exif: Exif) {
    fun text(tag: String) = exif.getAttribute(tag)
    fun number(tag: String) = exif.getAttributeDouble(tag, Double.NaN).takeIf { it.isFinite() }
    add("Image", "Recorded date", text(Exif.TAG_DATETIME_ORIGINAL))
    add("Image", "UTC offset", text(Exif.TAG_OFFSET_TIME_ORIGINAL))
    if (exif.hasAttribute(Exif.TAG_ORIENTATION)) {
        add("Image", "Rotation", "${exif.rotationDegrees}°")
        if (exif.isFlipped) add("Image", "Mirrored", "Yes")
    }
    add("Image", "Bits per sample", text(Exif.TAG_BITS_PER_SAMPLE))
    add("Image", "Description", text(Exif.TAG_IMAGE_DESCRIPTION))
    add("Image", "Software", text(Exif.TAG_SOFTWARE))
    add("Image", "Artist", text(Exif.TAG_ARTIST))
    add("Image", "Copyright", text(Exif.TAG_COPYRIGHT))
    add("Camera", "Manufacturer", text(Exif.TAG_MAKE))
    add("Camera", "Model", text(Exif.TAG_MODEL))
    add("Camera", "Lens", text(Exif.TAG_LENS_MODEL))
    add("Camera", "ISO", text(Exif.TAG_PHOTOGRAPHIC_SENSITIVITY))
    number(Exif.TAG_F_NUMBER)?.let { add("Camera", "Aperture", "ƒ/$it") }
    number(Exif.TAG_EXPOSURE_TIME)?.takeIf { it > 0 }?.let {
        val denominator = (1 / it).roundToInt()
        add("Camera", "Exposure", if (denominator > 1 && kotlin.math.abs(it * denominator - 1) < 0.001)
            "1/$denominator s" else "$it s")
    }
    number(Exif.TAG_EXPOSURE_BIAS_VALUE)?.let { add("Camera", "Exposure bias", "$it EV") }
    number(Exif.TAG_FOCAL_LENGTH)?.let { add("Camera", "Focal length", "$it mm") }
    number(Exif.TAG_FOCAL_LENGTH_IN_35MM_FILM)?.takeIf { it > 0 }?.let {
        add("Camera", "35 mm equivalent", "$it mm")
    }
    number(Exif.TAG_FLASH)?.let { add("Camera", "Flash", if (it.toInt() and 1 == 1) "Fired" else "Did not fire") }
    number(Exif.TAG_WHITE_BALANCE)?.let { add("Camera", "White balance", if (it == 0.0) "Auto" else "Manual") }
    exif.latLong?.let { add("Location", "Latitude, longitude", "%.6f, %.6f".format(Locale.ROOT, it[0], it[1])) }
    exif.getAltitude(Double.NaN).takeIf { it.isFinite() }?.let { add("Location", "Altitude", "%.1f m".format(it)) }
}

private fun bitrate(bits: Long) = if (bits >= 1_000_000) "%.2f Mbps".format(bits / 1e6)
    else "%.1f kbps".format(bits / 1e3)

private fun FileDetails.videoDetails(context: Context, media: Media) {
    val probe = Metadata()
    try {
        probe.setDataSource(context, media.uri)
        fun field(key: Int) = probe.extractMetadata(key)
        fun value(key: Int) = field(key)?.toLongOrNull()?.takeIf { it > 0 }
        dimensions(value(Metadata.METADATA_KEY_VIDEO_WIDTH)?.toInt() ?: 0,
            value(Metadata.METADATA_KEY_VIDEO_HEIGHT)?.toInt() ?: 0)
        val ms = value(Metadata.METADATA_KEY_DURATION) ?: media.duration
        duration(ms)
        add("Video", "Title", field(Metadata.METADATA_KEY_TITLE))
        add("Video", "Artist", field(Metadata.METADATA_KEY_ARTIST))
        add("Video", "Container", field(Metadata.METADATA_KEY_MIMETYPE))
        field(Metadata.METADATA_KEY_VIDEO_ROTATION)?.let { add("Video", "Rotation", "$it°") }
        value(Metadata.METADATA_KEY_BITRATE)?.let { add("Video", "Overall bitrate", bitrate(it)) }
        value(Metadata.METADATA_KEY_VIDEO_FRAME_COUNT)?.let {
            add("Video", "Frame count", it)
            if (ms > 0) add("Video", "Average frame rate", "%.2f fps".format(it * 1000.0 / ms))
        }
        field(Metadata.METADATA_KEY_CAPTURE_FRAMERATE)?.let { add("Video", "Capture rate", "$it fps") }
        add("Video", "Audio", if (field(Metadata.METADATA_KEY_HAS_AUDIO) == "yes") "Yes" else "No")
        add("Video", "Tracks", value(Metadata.METADATA_KEY_NUM_TRACKS))
        add("Location", "Coordinates (ISO 6709)", field(Metadata.METADATA_KEY_LOCATION))
    } finally { probe.release() }
}

private fun FileDetails.tracks(context: Context, media: Media) {
    val extractor = MediaExtractor()
    try {
        extractor.setDataSource(context, media.uri, null)
        for (index in 0 until extractor.trackCount) {
            val format = extractor.getTrackFormat(index)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: continue
            val section = "Track ${index + 1} · ${mime.substringBefore('/').replaceFirstChar { it.uppercase() }}"
            fun number(key: String) = format.getNumber(key)?.takeIf { it.toDouble() > 0 }
            val codec = when (mime) {
                "video/avc" -> "H.264 (AVC)"
                "video/hevc" -> "H.265 (HEVC)"
                "video/x-vnd.on2.vp9" -> "VP9"
                "video/av01" -> "AV1"
                "audio/mp4a-latm" -> "AAC"
                else -> null
            }
            add(section, "Codec", codec?.let { "$it · $mime" } ?: mime)
            number(MediaFormat.KEY_BIT_RATE)?.let { add(section, "Bitrate", bitrate(it.toLong())) }
            number(MediaFormat.KEY_FRAME_RATE)?.let { add(section, "Frame rate", "$it fps") }
            number(MediaFormat.KEY_SAMPLE_RATE)?.let { add(section, "Sample rate", "$it Hz") }
            add(section, "Channels", number(MediaFormat.KEY_CHANNEL_COUNT))
            add(section, "Language", format.getString(MediaFormat.KEY_LANGUAGE)?.takeUnless { it == "und" })
            add(section, "Color standard", when (number(MediaFormat.KEY_COLOR_STANDARD)?.toInt()) {
                MediaFormat.COLOR_STANDARD_BT709 -> "BT.709"
                MediaFormat.COLOR_STANDARD_BT2020 -> "BT.2020"
                MediaFormat.COLOR_STANDARD_BT601_NTSC -> "BT.601 NTSC"
                MediaFormat.COLOR_STANDARD_BT601_PAL -> "BT.601 PAL"
                else -> null
            })
            add(section, "Transfer function", when (number(MediaFormat.KEY_COLOR_TRANSFER)?.toInt()) {
                MediaFormat.COLOR_TRANSFER_HLG -> "HLG"
                MediaFormat.COLOR_TRANSFER_ST2084 -> "PQ (ST 2084)"
                MediaFormat.COLOR_TRANSFER_SDR_VIDEO -> "SDR"
                else -> null
            })
        }
    } finally { extractor.release() }
}
