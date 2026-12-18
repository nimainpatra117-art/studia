package com.khawar.studia

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.khawar.studia.data.RunState
import com.khawar.studia.widgets.WidgetRenderer
import com.khawar.studia.data.DataFile
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Notifications for a running session, so it works with the app closed:
 * an ongoing one with a live countdown, and one when the time is up (posted by
 * an alarm, even if Android has stopped the app). The session itself is logged
 * the next time the app opens, from the saved start time.
 */
object SessionNotifier {
    private const val CHANNEL_RUNNING = "session_running"
    private const val CHANNEL_DONE = "session_done"
    private const val ID_RUNNING = 1
    private const val ID_DONE = 2
    private const val ACTION_MILESTONE = "com.khawar.studia.STUDY_MILESTONE"
    private const val MILESTONE_REQUEST = 1

    /** True while the app is on screen; the "time's up" notification is skipped then. */
    @Volatile var appVisible = false

    fun canPost(ctx: Context) =
        Build.VERSION.SDK_INT < 33 || ctx.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun channels(ctx: Context): NotificationManager {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CHANNEL_RUNNING, "Session in progress", NotificationManager.IMPORTANCE_LOW))
        nm.createNotificationChannel(NotificationChannel(CHANNEL_DONE, "Session finished", NotificationManager.IMPORTANCE_HIGH))
        return nm
    }

    private fun openApp(ctx: Context) = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun alarmIntent(ctx: Context, what: String = "", minutes: Int = 0, runStart: Long = 0L) = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, SessionAlarmReceiver::class.java).putExtra("what", what).putExtra("minutes", minutes).putExtra("runStart", runStart),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Keep a quiet ongoing timer visible and schedule the next hourly sound milestone. */
    fun start(ctx: Context, run: RunState, what: String, zone: ZoneId) {
        val nm = channels(ctx)
        if (canPost(ctx)) {
            val ends = if (run.stopwatch) "Stopwatch running" else "Ends at " + DateTimeFormatter.ofPattern("h:mm a", Locale.US).format(Instant.ofEpochMilli(run.endsAt).atZone(zone))
            val n = Notification.Builder(ctx, CHANNEL_RUNNING)
                .setSmallIcon(R.drawable.ic_stat_timer)
                .setContentTitle("Studying $what")
                .setContentText(ends)
                .setUsesChronometer(true)
                .setChronometerCountDown(!run.stopwatch)
                .setWhen(if (run.stopwatch) run.start else run.endsAt)
                .setShowWhen(true)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setCategory(Notification.CATEGORY_STOPWATCH)
                .setContentIntent(openApp(ctx))
                .build()
            nm.notify(ID_RUNNING, n)
        }
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (!run.stopwatch) {
            val pi = alarmIntent(ctx, what, run.minutes + run.extra, run.start)
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, run.endsAt, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, run.endsAt, pi)
        } else {
            am.cancel(alarmIntent(ctx))
        }
        scheduleMilestone(ctx, run)
    }

    private fun milestoneIntent(ctx: Context) = PendingIntent.getBroadcast(
        ctx, MILESTONE_REQUEST, Intent(ctx, SessionAlarmReceiver::class.java).setAction(ACTION_MILESTONE),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun scheduleMilestone(ctx: Context, run: RunState) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val elapsed = run.elapsedMillis(System.currentTimeMillis())
        val untilNextHour = 3_600_000L - (elapsed % 3_600_000L)
        val at = System.currentTimeMillis() + untilNextHour
        val pi = milestoneIntent(ctx)
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
    }

    /** The session ended or was finished early: remove the countdown and the alarm. */
    fun stop(ctx: Context) {
        ctx.getSystemService(NotificationManager::class.java).cancel(ID_RUNNING)
        val am = ctx.getSystemService(AlarmManager::class.java)
        am.cancel(alarmIntent(ctx))
        am.cancel(milestoneIntent(ctx))
    }

    /** Soft, synthesized two-note chime on the notification stream. */
    fun playMilestoneSound(ctx: Context, enabled: Boolean = soundEnabled(ctx)) = if (enabled) playChime(ctx, completion = false) else Unit

    /** A slightly longer three-note version marks the end of a session. */
    fun playCompletionSound(ctx: Context, runStart: Long, enabled: Boolean = soundEnabled(ctx)) {
        if (!enabled) return
        val prefs = ctx.getSharedPreferences("storage", Context.MODE_PRIVATE)
        if (prefs.getLong("completionSoundRunStart", 0L) == runStart) return
        prefs.edit().putLong("completionSoundRunStart", runStart).apply()
        playChime(ctx, completion = true)
    }

    private fun soundEnabled(ctx: Context): Boolean =
        ctx.getSharedPreferences("storage", Context.MODE_PRIVATE).getBoolean("soundEnabled", false)

    private fun currentRun(ctx: Context): RunState? = runCatching {
        val file = File(ctx.filesDir, "studia.json")
        if (!file.exists()) null else (DataFile.read(file.readText()) as? DataFile.Result.Ok)?.data?.run
    }.getOrNull()

    private fun playChime(ctx: Context, completion: Boolean) {
        val audio = ctx.getSystemService(AudioManager::class.java)
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return

        runCatching {
            val sampleRate = 44_100
            val notes = if (completion) {
                listOf(659.25, 830.61, 987.77)
            } else {
                listOf(739.99, 987.77)
            }
            val noteMs = if (completion) 260 else 300
            val gapMs = 35
            val totalMs = notes.size * noteMs + (notes.size - 1) * gapMs
            val samples = ShortArray(sampleRate * totalMs / 1000)

            notes.forEachIndexed { index, frequency ->
                val start = (index * (noteMs + gapMs) * sampleRate / 1000)
                val count = noteMs * sampleRate / 1000
                for (i in 0 until count) {
                    val t = i.toDouble() / sampleRate
                    val progress = i.toDouble() / count
                    val attack = (progress / 0.10).coerceIn(0.0, 1.0)
                    val release = ((1.0 - progress) / 0.38).coerceIn(0.0, 1.0)
                    val envelope = attack * release
                    val fundamental = kotlin.math.sin(2.0 * Math.PI * frequency * t)
                    val overtone = 0.18 * kotlin.math.sin(2.0 * Math.PI * frequency * 2.01 * t)
                    val value = (fundamental + overtone) * envelope * 0.105
                    val at = start + i
                    if (at < samples.size) {
                        samples[at] = (samples[at] + (value * Short.MAX_VALUE).toInt())
                            .coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    }
                }
            }

            @Suppress("DEPRECATION")
            val track = AudioTrack(
                AudioManager.STREAM_NOTIFICATION,
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                samples.size * 2,
                AudioTrack.MODE_STATIC,
            )
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track.write(samples, 0, samples.size)
                track.play()
                Handler(Looper.getMainLooper()).postDelayed(
                    { runCatching { track.stop(); track.release() } },
                    totalMs.toLong() + 250L,
                )
            } else {
                track.release()
            }
        }
    }

    fun milestone(ctx: Context) {
        val run = currentRun(ctx) ?: return
        if (run.pausedAt != null) return
        playMilestoneSound(ctx)
        // Recompute from accumulated active time so a delayed alarm does not shift
        // every subsequent hourly milestone.
        scheduleMilestone(ctx, run)
    }

    fun timeUp(ctx: Context, what: String, minutes: Int, runStart: Long) {
        val run = currentRun(ctx)
        if (run == null || run.start != runStart || run.pausedAt != null || run.stopwatch) return
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.cancel(ID_RUNNING)
        ctx.getSystemService(AlarmManager::class.java).cancel(milestoneIntent(ctx))

        // Keep widgets accurate even when the app was closed when the alarm fired.
        WidgetRenderer.refreshAll(ctx)

        if (!appVisible) {
            if (canPost(ctx)) {
                val done = Notification.Builder(ctx, CHANNEL_DONE)
                    .setSmallIcon(R.drawable.ic_stat_timer)
                    .setContentTitle("Session complete")
                    .setContentText("Your $minutes-minute session for $what has finished.")
                    .setCategory(Notification.CATEGORY_STATUS)
                    .setAutoCancel(true)
                    .setContentIntent(openApp(ctx))
                    .build()
                nm.notify(ID_DONE, done)
            }
            playCompletionSound(ctx, runStart)
        }
    }
}

class SessionAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // Alarm work includes file reads, widget updates and a short synthesized chime.
        // Keep the receiver alive until that work completes instead of risking a cut-off.
        val pending = goAsync()
        val appContext = context.applicationContext
        Thread({
            try {
                if (intent.action == "com.khawar.studia.STUDY_MILESTONE") {
                    SessionNotifier.milestone(appContext)
                } else {
                    SessionNotifier.timeUp(
                        appContext,
                        intent.getStringExtra("what") ?: "your subject",
                        intent.getIntExtra("minutes", 0),
                        intent.getLongExtra("runStart", 0L),
                    )
                }
            } finally {
                pending.finish()
            }
        }, "Studia-session-alarm").start()
    }
}
