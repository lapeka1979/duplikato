package de.duplikato.app

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatBytes(bytes: Long): String {
    val kb = 1024.0
    val mb = kb * 1024
    val gb = mb * 1024
    return when {
        bytes >= gb -> String.format(Locale.GERMANY, "%.2f GB", bytes / gb)
        bytes >= mb -> String.format(Locale.GERMANY, "%.1f MB", bytes / mb)
        bytes >= kb -> String.format(Locale.GERMANY, "%.0f KB", bytes / kb)
        else -> "$bytes B"
    }
}

private val dateFormat = SimpleDateFormat("dd.MM.yyyy HH:mm", Locale.GERMANY)

fun formatDate(millis: Long): String = synchronized(dateFormat) { dateFormat.format(Date(millis)) }

fun formatDuration(ms: Long): String {
    val s = ms / 1000
    return if (s < 60) "$s s" else "${s / 60} min ${s % 60} s"
}
