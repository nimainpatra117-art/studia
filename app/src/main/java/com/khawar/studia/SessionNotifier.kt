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
import android.media.AudioAttributes
import android.provider.Settings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import com.khawar.studia.data.RunState
import com.khawar.studia.data.AppData
import com.khawar.studia.data.Session
import com.khawar.studia.data.StudyInterval
import com.khawar.studia.data.newId
import com.khawar.studia.data.trimIntervalsToMinutes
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
    private const val CHANNEL_DONE = "session_done_sound_v2"
    private const val CHANNEL_DONE_SILENT = "session_done_silent_v2"
    const val ACTION_START = "com.khawar.studia.SESSION_START"
    const val ACTION_PAUSE = "com.khawar.studia.SESSION_PAUSE"
    const val ACTION_RESUME = "com.khawar.studia.SESSION_RESUME"
    const val ACTION_END = "com.khawar.studia.SESSION_END"
    const val ACTION_EXPIRE = "com.khawar.studia.SESSION_EXPIRE"
    private const val EXPIRE_REQUEST = 24
    private const val PAUSE_LIMIT = 24 * 60 * 60 * 1000L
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
        val soundChannel = NotificationChannel(CHANNEL_DONE, "Session alerts", NotificationManager.IMPORTANCE_HIGH)
        soundChannel.setSound(Settings.System.DEFAULT_NOTIFICATION_URI,
            AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build())
        nm.createNotificationChannel(soundChannel)
        val silentChannel = NotificationChannel(CHANNEL_DONE_SILENT, "Session alerts (silent)", NotificationManager.IMPORTANCE_HIGH)
        silentChannel.setSound(null, null)
        silentChannel.enableVibration(false)
        nm.createNotificationChannel(silentChannel)
        return nm
    }

    private fun openApp(ctx: Context) = PendingIntent.getActivity(
        ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun actionIntent(ctx: Context, action: String, runStart: Long) = PendingIntent.getBroadcast(
        ctx, action.hashCode(), Intent(ctx, SessionActionReceiver::class.java).setAction(action).putExtra("runStart", runStart),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun expiryIntent(ctx: Context, runStart: Long) = PendingIntent.getBroadcast(
        ctx, EXPIRE_REQUEST, Intent(ctx, SessionActionReceiver::class.java).setAction(ACTION_EXPIRE).putExtra("runStart", runStart),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun alarmIntent(ctx: Context, what: String = "", minutes: Int = 0, runStart: Long = 0L) = PendingIntent.getBroadcast(
        ctx, 0,
        Intent(ctx, SessionAlarmReceiver::class.java).putExtra("what", what).putExtra("minutes", minutes).putExtra("runStart", runStart),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    /** Keep an actionable session notification visible, including after the planned timer expires. */
    fun start(ctx: Context, run: RunState, what: String, zone: ZoneId) {
        val nm = channels(ctx)
        val now = System.currentTimeMillis()
        val elapsed = run.elapsedMillis(now)
        val planned = (run.minutes + run.extra) * 60_000L
        val overtime = !run.stopwatch && elapsed >= planned
        if (canPost(ctx)) nm.notify(ID_RUNNING, buildRunningNotification(ctx, run, what, zone))
        val am = ctx.getSystemService(AlarmManager::class.java)
        if (!run.stopwatch && !overtime && run.pausedAt == null) {
            val pi = alarmIntent(ctx, what, run.minutes + run.extra, run.start)
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, run.endsAt, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, run.endsAt, pi)
        } else am.cancel(alarmIntent(ctx))
        if (run.pausedAt != null) {
            am.cancel(milestoneIntent(ctx))
        am.cancel(expiryIntent(ctx, 0L))
            val expiry = expiryIntent(ctx, run.start)
            val at = run.pausedAt + PAUSE_LIMIT
            if (Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, expiry)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, expiry)
        } else {
            am.cancel(expiryIntent(ctx, run.start))
            scheduleMilestone(ctx, run)
        }
    }

    fun buildRunningNotification(ctx: Context, run: RunState, what: String, zone: ZoneId): Notification {
        val now = System.currentTimeMillis()
        val elapsed = run.elapsedMillis(now)
        val planned = (run.minutes + run.extra) * 60_000L
        val overtime = !run.stopwatch && elapsed >= planned
        val text = when {
            run.pausedAt != null -> "Paused · resume when ready"
            run.stopwatch -> "Stopwatch running"
            overtime -> "Planned time elapsed · still recording"
            else -> "Ends at " + DateTimeFormatter.ofPattern("h:mm a", Locale.US).format(Instant.ofEpochMilli(run.endsAt).atZone(zone))
        }
        val base = when {
            run.stopwatch -> now - elapsed
            overtime -> now - (elapsed - planned)
            else -> now + run.remainingMillis(now)
        }
        val builder = Notification.Builder(ctx, CHANNEL_RUNNING)
            .setSmallIcon(R.drawable.ic_stat_timer)
            .setContentTitle("Studying $what")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_STOPWATCH)
            .setContentIntent(openApp(ctx))
        if (run.pausedAt == null) {
            builder.setUsesChronometer(true)
                .setChronometerCountDown(!run.stopwatch && !overtime)
                .setWhen(base).setShowWhen(true)
        }
        val action = if (run.pausedAt == null) ACTION_PAUSE else ACTION_RESUME
        builder.addAction(R.drawable.ic_stat_timer, if (run.pausedAt == null) "Pause" else "Resume", actionIntent(ctx, action, run.start))
            .addAction(R.drawable.ic_stat_timer, "End", actionIntent(ctx, ACTION_END, run.start))
        return builder.build()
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
        am.cancel(expiryIntent(ctx, 0L))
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

    fun runFromDisk(ctx: Context): RunState? = currentRun(ctx)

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

            val attributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .build()
            val track = AudioTrack.Builder()
                .setAudioAttributes(attributes)
                .setAudioFormat(format)
                .setBufferSizeInBytes(samples.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
            if (track.state == AudioTrack.STATE_INITIALIZED) {
                track.setVolume(0.9f)
                track.write(samples, 0, samples.size, AudioTrack.WRITE_BLOCKING)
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
        val nm = channels(ctx)
        // The planned timer has elapsed, but the study session deliberately remains active.
        start(ctx, run, what, ZoneId.systemDefault())
        WidgetRenderer.refreshAll(ctx)
        if (canPost(ctx)) {
            val channel = if (soundEnabled(ctx)) CHANNEL_DONE else CHANNEL_DONE_SILENT
            val alert = Notification.Builder(ctx, channel)
                .setSmallIcon(R.drawable.ic_stat_timer)
                .setContentTitle("Planned time elapsed")
                .setContentText("Your $minutes-minute timer for $what has elapsed. Studia is still recording.")
                .setCategory(Notification.CATEGORY_STATUS)
                .setAutoCancel(true)
                .setContentIntent(openApp(ctx))
                .build()
            nm.notify(ID_DONE, alert)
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


/** Handles notification and widget controls without launching the Compose activity. */
class SessionActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pending = goAsync()
        val app = context.applicationContext
        Thread({
            try {
                val file = File(app.filesDir, "studia.json")
                val data = if (file.exists()) (DataFile.read(file.readText()) as? DataFile.Result.Ok)?.data else null
                val now = System.currentTimeMillis()
                if (intent.action == SessionNotifier.ACTION_START) {
                    if (data == null || data.run != null) return@Thread
                    val subject = data.subject(data.focusSubjectId) ?: data.subjects.firstOrNull() ?: return@Thread
                    val topic = subject.topics.firstOrNull { it.id == data.focusTopicId && it.status != com.khawar.studia.data.Status.DONE }
                    val started = RunState(now, data.focusLength, 0, subject.id, topic?.id)
                    val next = data.copy(run = started, savedAt = now)
                    save(file, next)
                    SessionNotifier.start(app, started, listOfNotNull(subject.name, topic?.title).joinToString(" · "), java.time.ZoneId.systemDefault())
                    if (Build.VERSION.SDK_INT >= 34) {
                        app.startForegroundService(Intent(app, SessionTaskService::class.java))
                    }
                    WidgetRenderer.refreshAll(app, next)
                    return@Thread
                }
                val run = data?.run ?: return@Thread
                if (intent.getLongExtra("runStart", run.start) != run.start) return@Thread
                when (intent.action) {
                    SessionNotifier.ACTION_PAUSE -> {
                        if (run.pausedAt == null) {
                            val intervals = if (now > run.activeStart) run.intervals + StudyInterval(run.activeStart, now) else run.intervals
                            save(file, data.copy(run = run.copy(pausedAt = now, intervals = intervals), savedAt = now))
                        }
                    }
                    SessionNotifier.ACTION_RESUME -> {
                        val pausedAt = run.pausedAt ?: return@Thread
                        save(file, data.copy(run = run.copy(
                            pausedAt = null,
                            pausedMillis = run.pausedMillis + (now - pausedAt).coerceAtLeast(0L),
                            activeStart = now,
                        ), savedAt = now))
                    }
                    SessionNotifier.ACTION_END, SessionNotifier.ACTION_EXPIRE -> {
                        if (intent.action == SessionNotifier.ACTION_EXPIRE &&
                            (run.pausedAt == null || now - run.pausedAt < 24L * 60L * 60L * 1000L)
                        ) return@Thread
                        val activeMillis = run.elapsedMillis(now)
                        val minutes = (activeMillis / 60_000L).coerceAtMost(DataFile.MAX_SESSION_MINUTES.toLong()).toInt()
                        val intervals = if (run.pausedAt != null) run.intervals else
                            run.intervals + StudyInterval(run.activeStart, now.coerceAtLeast(run.activeStart))
                        val session = if (minutes > 0 && data.subject(run.subjectId) != null) {
                            Session(newId(), run.subjectId, run.topicId, run.start, minutes, trimIntervalsToMinutes(intervals, minutes))
                        } else null
                        val next = data.copy(
                            run = null,
                            sessions = if (session == null) data.sessions else data.sessions + session,
                            savedAt = now,
                        )
                        save(file, next)
                        SessionNotifier.stop(app)
                        app.stopService(Intent(app, SessionTaskService::class.java))
                        if (session != null) SessionNotifier.playCompletionSound(app, run.start)
                        WidgetRenderer.refreshAll(app, next)
                        return@Thread
                    }
                    else -> return@Thread
                }
                val updated = (DataFile.read(file.readText()) as? DataFile.Result.Ok)?.data ?: return@Thread
                val active = updated.run ?: return@Thread
                val subject = updated.subject(active.subjectId)?.name ?: "your subject"
                val topic = updated.topic(active.topicId)?.second?.title
                SessionNotifier.start(app, active, listOfNotNull(subject, topic).joinToString(" · "), java.time.ZoneId.systemDefault())
                // Start the service once with the session. Re-starting it from a
                // background notification receiver can be rejected by Android.
                WidgetRenderer.refreshAll(app, updated)
            } catch (error: Throwable) {
                android.util.Log.e("StudiaSessionAction", "Could not process notification action " + intent.action, error)
            } finally {
                pending.finish()
            }
        }, "Studia-session-action").start()
    }

    private fun save(file: File, data: AppData) {
        file.writeText(DataFile.json.encodeToString(AppData.serializer(), data))
    }
}

/** Best-effort task-removal hook. Android may still kill or force-stop apps without callbacks. */
class SessionTaskService : android.app.Service() {
    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val run = SessionNotifier.runFromDisk(this)
        if (run == null) {
            stopSelf(startId)
            return android.app.Service.START_NOT_STICKY
        }
        val file = File(filesDir, "studia.json")
        val data = if (file.exists()) (DataFile.read(file.readText()) as? DataFile.Result.Ok)?.data else null
        val what = listOfNotNull(data?.subject(run.subjectId)?.name, data?.topic(run.topicId)?.second?.title)
            .joinToString(" · ").ifEmpty { "your subject" }
        val notification = SessionNotifier.buildRunningNotification(this, run, what, ZoneId.systemDefault())
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        return android.app.Service.START_STICKY
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val app = applicationContext
        // The save is small and must complete before Android reclaims this service.
        runCatching {
            val file = File(app.filesDir, "studia.json")
            val data = if (file.exists()) (DataFile.read(file.readText()) as? DataFile.Result.Ok)?.data else null
            val run = data?.run ?: return@runCatching
            val now = System.currentTimeMillis()
            val elapsed = run.elapsedMillis(now)
            val minutes = (elapsed / 60_000L).coerceAtMost(DataFile.MAX_SESSION_MINUTES.toLong()).toInt()
            val intervals = if (run.pausedAt != null) run.intervals else
                run.intervals + StudyInterval(run.activeStart, now.coerceAtLeast(run.activeStart))
            val session = if (minutes > 0 && data.subject(run.subjectId) != null)
                Session(newId(), run.subjectId, run.topicId, run.start, minutes, trimIntervalsToMinutes(intervals, minutes))
            else null
            val next = data.copy(run = null, sessions = if (session == null) data.sessions else data.sessions + session, savedAt = now)
            file.writeText(DataFile.json.encodeToString(AppData.serializer(), next))
            SessionNotifier.stop(app)
            WidgetRenderer.refreshAll(app, next)
        }
        stopSelf()
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }
}


class SessionBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return
        val app = context.applicationContext
        val run = SessionNotifier.runFromDisk(app) ?: return
        if (run.pausedAt != null && System.currentTimeMillis() - run.pausedAt >= 24L * 60L * 60L * 1000L) {
            app.sendBroadcast(Intent(app, SessionActionReceiver::class.java)
                .setAction(SessionNotifier.ACTION_EXPIRE).putExtra("runStart", run.start))
        } else {
            val file = File(app.filesDir, "studia.json")
            val data = if (file.exists()) (DataFile.read(file.readText()) as? DataFile.Result.Ok)?.data else null
            val subject = data?.subject(run.subjectId)?.name ?: "your subject"
            val topic = data?.topic(run.topicId)?.second?.title
            SessionNotifier.start(app, run, listOfNotNull(subject, topic).joinToString(" · "), ZoneId.systemDefault())
        }
    }
}
