package com.khawar.studia

import android.Manifest
import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Handler
import android.os.Looper
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.khawar.studia.data.RunState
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

    private fun alarmIntent(ctx: Context, what: String = "", minutes: Int = 0) = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, SessionAlarmReceiver::class.java).putExtra("what", what).putExtra("minutes", minutes),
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
            val pi = alarmIntent(ctx, what, run.minutes + run.extra)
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

    /** A brief notification-stream tone; Android silent mode and DND remain in control. */
    fun playMilestoneSound(ctx: Context) = playTone(ctx, ToneGenerator.TONE_PROP_ACK, 170)

    fun playCompletionSound(ctx: Context) = playTone(ctx, ToneGenerator.TONE_PROP_BEEP2, 230)

    private fun playTone(ctx: Context, tone: Int, duration: Int) {
        val audio = ctx.getSystemService(AudioManager::class.java)
        if (audio.ringerMode != AudioManager.RINGER_MODE_NORMAL) return
        runCatching {
            val generator = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 35)
            generator.startTone(tone, duration)
            Handler(Looper.getMainLooper()).postDelayed({ generator.release() }, duration.toLong() + 100L)
        }
    }

    fun milestone(ctx: Context) {
        playMilestoneSound(ctx)
        val am = ctx.getSystemService(AlarmManager::class.java)
        val pi = milestoneIntent(ctx)
        val next = System.currentTimeMillis() + 3_600_000L
        if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, next, pi)
    }

    fun timeUp(ctx: Context, what: String, minutes: Int) {
        ctx.getSystemService(NotificationManager::class.java).cancel(ID_RUNNING)
        ctx.getSystemService(AlarmManager::class.java).cancel(milestoneIntent(ctx))
        if (!appVisible) playCompletionSound(ctx)
    }
}

class SessionAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == "com.khawar.studia.STUDY_MILESTONE") SessionNotifier.milestone(context)
        else SessionNotifier.timeUp(context, intent.getStringExtra("what") ?: "your subject", intent.getIntExtra("minutes", 0))
    }
}
