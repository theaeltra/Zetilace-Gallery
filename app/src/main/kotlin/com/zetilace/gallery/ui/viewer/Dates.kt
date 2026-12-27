package com.zetilace.gallery.ui.viewer

import android.content.Context
import android.icu.text.DateFormat
import android.text.format.DateFormat.is24HourFormat
import java.util.Date

// `DateUtils` uses the language of the device, which may differ from that of the app before Android 13.

internal fun dateText(context: Context, timeMs: Long): String = format(context, "yMMMMd", timeMs)

internal fun timeText(context: Context, timeMs: Long): String =
    format(context, if (is24HourFormat(context)) "Hm" else "hm", timeMs)

private fun format(context: Context, skeleton: String, timeMs: Long): String =
    DateFormat.getInstanceForSkeleton(skeleton, context.resources.configuration.locales[0]).format(Date(timeMs))
