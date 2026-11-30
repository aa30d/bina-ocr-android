package ir.bina.ocr.util

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 MB"
    val megabytes = bytes / (1024.0 * 1024.0)
    return when {
        megabytes >= 100.0 -> String.format(Locale.US, "%.0f MB", megabytes)
        megabytes >= 1.0 -> String.format(Locale.US, "%.1f MB", megabytes)
        else -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}

fun formatDuration(millis: Long): String {
    val totalSeconds = (millis / 1000L).coerceAtLeast(0L)
    val minutes = totalSeconds / 60L
    val seconds = totalSeconds % 60L
    return if (minutes > 0L) "${minutes}m ${seconds}s" else "${seconds}s"
}

fun formatCount(value: Int): String = String.format(Locale.US, "%,d", value)

fun formatPercent(value: Float): String = String.format(Locale.US, "%.0f%%", (value * 100f).coerceIn(0f, 100f))

fun formatTimestamp(millis: Long): String =
    SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(millis))

fun suggestedFileName(extension: String): String {
    val stamp = SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date())
    return "bina-ocr-$stamp.$extension"
}

fun wordCount(text: String): Int = text.split(Regex("\\s+")).count { it.isNotBlank() }
