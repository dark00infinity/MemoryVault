package com.memoryvault.app.core.common.ui

import android.content.Context
import android.text.format.DateUtils
import android.text.format.Formatter
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.ui.graphics.vector.ImageVector
import com.memoryvault.app.core.domain.model.MemoryType

/** The icon for a kind of saved item. */
fun memoryTypeIcon(type: MemoryType): ImageVector = when (type) {
    MemoryType.IMAGE -> Icons.Filled.Image
    MemoryType.PDF -> Icons.Filled.PictureAsPdf
    MemoryType.TEXT -> Icons.Filled.Description
    MemoryType.OTHER -> Icons.Filled.InsertDriveFile
}

/**
 * Dates, times and sizes are formatted by the platform in the user's language and region, never
 * with a hand-written pattern, so "10 Oct 2026", "Oct 10, 2026" and "10 अक्तू॰ 2026" each come out
 * the way that user expects.
 */
object PlatformFormats {

    fun date(context: Context, millis: Long): String =
        DateUtils.formatDateTime(
            context, millis,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
        )

    fun dateTime(context: Context, millis: Long): String =
        DateUtils.formatDateTime(
            context, millis,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH or
                DateUtils.FORMAT_SHOW_TIME,
        )

    /** One day ("Oct 11, 2026") or a period ("Oct 5 – 11, 2026"), the way the user's region writes it. */
    fun period(context: Context, range: LongRange): String =
        DateUtils.formatDateRange(
            context, range.first, range.last,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or DateUtils.FORMAT_ABBREV_MONTH,
        )

    /** "5 minutes ago", "yesterday" and so on, in the user's language. */
    fun relative(millis: Long, nowMillis: Long = System.currentTimeMillis()): String =
        DateUtils.getRelativeTimeSpanString(millis, nowMillis, DateUtils.MINUTE_IN_MILLIS).toString()

    fun fileSize(context: Context, bytes: Long): String = Formatter.formatShortFileSize(context, bytes)

    /** Gigabytes with one decimal, in the user's number format. */
    fun gigabytes(bytes: Long): String = String.format(java.util.Locale.getDefault(), "%.1f", bytes / 1_000_000_000.0)
}
