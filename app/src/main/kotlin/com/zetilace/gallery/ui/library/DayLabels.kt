package com.zetilace.gallery.ui.library

import android.icu.text.DateFormat
import android.icu.util.TimeZone
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.zetilace.gallery.R
import java.time.LocalDate
import java.util.Date
import java.util.Locale

/** Names of days in the language of the app. Days count from 1970-01-01. */
class DayLabels(
    private val today: Long,
    private val todayName: String,
    private val yesterdayName: String,
    private val locale: Locale,
) {
    private val year = LocalDate.ofEpochDay(today).year
    private val formats = HashMap<String, DateFormat>()

    fun day(day: Long): String = when {
        day == today -> todayName
        day == today - 1 -> yesterdayName
        LocalDate.ofEpochDay(day).year == year -> format("EEEEdMMMM", day)
        else -> format("dMMMMyyyy", day)
    }

    fun month(day: Long): String = format("MMMMyyyy", day)

    private fun format(skeleton: String, day: Long): String = formats
        .getOrPut(skeleton) {
            DateFormat.getInstanceForSkeleton(skeleton, locale).apply { timeZone = TimeZone.GMT_ZONE }
        }
        .format(Date(day * MS_PER_DAY))

    private companion object {
        const val MS_PER_DAY = 86_400_000L
    }
}

@Composable
fun rememberDayLabels(): DayLabels {
    var today by remember { mutableLongStateOf(LocalDate.now().toEpochDay()) }
    LifecycleResumeEffect(Unit) {
        today = LocalDate.now().toEpochDay()
        onPauseOrDispose {}
    }
    val todayName = stringResource(R.string.today)
    val yesterdayName = stringResource(R.string.yesterday)
    val locale = LocalConfiguration.current.locales[0]
    return remember(today, todayName, yesterdayName, locale) {
        DayLabels(today, todayName, yesterdayName, locale)
    }
}
