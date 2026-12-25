package com.hermes.agent.work

import android.content.Context
import androidx.work.Data
import androidx.work.ListenableWorker
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import timber.log.Timber
import java.time.Duration
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.util.UUID

/**
 * Keeps a periodic job on its clock time. Android repeats a periodic job one full period after the
 * last run STARTED, so one late run moves every later run: a daily 08:00 job that ran once at 14:00
 * then stayed at 14:00, and a weekly Monday job that ran once on Tuesday was then skipped by its
 * day-of-week gate every week. After each run the job asks for its next run at the real clock time.
 */
object NextRunAligner {

    /** The next [hour] strictly after [nowMillis], in [zone]. */
    fun nextDailyAt(
        hour: LocalTime,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long {
        val now = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowMillis), zone)
        var next = now.toLocalDate().atTime(hour).atZone(zone)
        if (!next.isAfter(now)) next = now.toLocalDate().plusDays(1).atTime(hour).atZone(zone)
        return next.toInstant().toEpochMilli()
    }

    /** The next time a cron expression fires, or null when it cannot be anchored. */
    fun nextCronAt(
        expr: String,
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault(),
    ): Long? {
        if (CronTiming.parse(expr) == null) return null
        return nowMillis + CronTiming.initialDelayMillis(expr, nowMillis, zone)
    }

    /** Asks WorkManager to run this job next at [nextAtMillis]. Best effort: a failure keeps the old timing. */
    inline fun <reified W : ListenableWorker> align(
        context: Context,
        id: UUID,
        input: Data,
        period: Duration,
        nextAtMillis: Long,
    ) {
        runCatching {
            val request = PeriodicWorkRequest.Builder(W::class.java, period)
                .setId(id)
                .setInputData(input)
                .setNextScheduleTimeOverride(nextAtMillis)
                .build()
            WorkManager.getInstance(context).updateWork(request)
        }.onFailure { Timber.tag("NextRun").w(it, "could not align the next run") }
    }
}
