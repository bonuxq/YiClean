package com.bonux.yihome.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.bonux.yihome.media.ClipRange
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun parseInterval(day: LocalDate, start: String, end: String, zone: ZoneId): ClipRange? =
    runCatching {
        fun clock(text: String): LocalTime {
            val t = text.trim()
            require(t.matches(Regex("[0-9]{2}:?[0-9]{2}(:?[0-9]{2})?")))
            val digits = t.replace(":", "")
            return LocalTime.of(digits.take(2).toInt(), digits.substring(2, 4).toInt(),
                digits.drop(4).toIntOrNull() ?: 0)
        }
        val a = clock(start)
        val b = clock(end)
        require(a != b)
        fun millis(date: LocalDate, time: LocalTime): Long {
            val local = date.atTime(time)
            require(zone.rules.getValidOffsets(local).size == 1)
            return local.atZone(zone).toInstant().toEpochMilli()
        }
        ClipRange(millis(day, a), millis(if (b < a) day.plusDays(1) else day, b))
    }.getOrNull()

internal fun durationLabel(ms: Long): String {
    val seconds = ms.coerceAtLeast(0) / 1000
    return "%02d:%02d:%02d".format(Locale.US, seconds / 3600, seconds / 60 % 60, seconds % 60)
}

@Composable
internal fun ExportDialog(dayOffset: Int, anchor: Long, hd: Boolean, onClose: () -> Unit, onStart: (ClipRange) -> Unit) {
    val zone = remember { ZoneId.systemDefault() }
    val day = remember { LocalDate.now(zone).minusDays(dayOffset.toLong()) }
    val fmt = remember { DateTimeFormatter.ofPattern("HH:mm:ss", Locale.US) }
    val initial = remember {
        val cursor = Instant.ofEpochMilli(anchor).atZone(zone)
        if (cursor.toLocalDate() == day) cursor.toLocalTime() else LocalTime.now(zone).minusMinutes(5)
    }
    var start by remember { mutableStateOf(initial.format(fmt)) }
    var end by remember { mutableStateOf(initial.plusMinutes(1).format(fmt)) }
    val range = parseInterval(day, start, end, zone)
    val error = when {
        range == null -> "Enter different times in HH:mm:ss or HHmmss."
        range.end > System.currentTimeMillis() -> "Choose an end time in the past."
        else -> null
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Download SD video") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("$day  ·  $zone  ·  ${if (hd) "HD" else "SD"}")
                OutlinedTextField(start, { start = it }, singleLine = true,
                    label = { Text("Start (HH:mm:ss)") }, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(end, { end = it }, singleLine = true,
                    label = { Text("End (HH:mm:ss)") }, modifier = Modifier.fillMaxWidth())
                if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
                else if (range != null) {
                    val overnight = if (range.end >= day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()) " · next day" else ""
                    Text(durationLabel(range.duration) + overnight, color = YiColors.Accent)
                }
                Text("Original video and camera AAC audio. No re-encoding. Starts on a keyframe. Keep this screen open during 1× playback. Saves to Movies/YiClean.", style = MaterialTheme.typography.bodyMedium)
            }
        },
        confirmButton = { Button(enabled = error == null, onClick = { range?.let(onStart) }) { Text("Download") } },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } }
    )
}
