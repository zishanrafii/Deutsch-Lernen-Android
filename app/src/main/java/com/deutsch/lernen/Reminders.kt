package com.deutsch.lernen

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.Calendar
import java.util.concurrent.TimeUnit

/**
 * Local daily-reminder / streak-alert notifications (settings toggles `notifications.daily` / `notifications.streak`).
 * WorkManager keeps the schedule across restarts and reboots; no server push is involved.
 */
object Reminders {
    private const val CHANNEL = "learning_reminders"
    private const val DAILY = "reminder_daily"
    private const val STREAK = "reminder_streak"
    const val KIND = "kind"

    fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    /** Applies the user's toggles. Without notification permission everything is cancelled. */
    fun apply(context: Context, daily: Boolean, streak: Boolean) {
        val wm = WorkManager.getInstance(context.applicationContext)
        val allowed = hasPermission(context)
        schedule(wm, DAILY, "daily", daily && allowed, hour = 18)
        schedule(wm, STREAK, "streak", streak && allowed, hour = 21)
    }

    private fun schedule(wm: WorkManager, name: String, kind: String, enabled: Boolean, hour: Int) {
        if (!enabled) { wm.cancelUniqueWork(name); return }
        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (!after(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        val request = PeriodicWorkRequestBuilder<ReminderWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(next.timeInMillis - now.timeInMillis, TimeUnit.MILLISECONDS)
            .setInputData(workDataOf(KIND to kind))
            .build()
        // KEEP: don't reset the time of day every time the app opens
        wm.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.KEEP, request)
    }

    private fun prefs(context: Context) = context.applicationContext.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    private fun today(): String = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date())

    /** Call whenever the signed-in user's XP is known; an increase means "studied today" (used to skip the streak alert). */
    fun recordXp(context: Context, uid: String, xp: Long) {
        val p = prefs(context)
        val key = "xp_$uid"
        val previous = p.getLong(key, -1L)
        val e = p.edit().putLong(key, xp)
        if (previous in 0 until xp) e.putString("studied_$uid", today())
        e.apply()
    }

    fun studiedToday(context: Context): Boolean {
        val p = prefs(context)
        val t = today()
        return p.all.any { (k, v) -> k.startsWith("studied_") && v == t }
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            val nm = context.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "Lern-Erinnerungen", NotificationManager.IMPORTANCE_DEFAULT))
        }
    }

    fun show(context: Context, kind: String) {
        if (!hasPermission(context)) return
        ensureChannel(context)
        val (title, text) = if (kind == "streak")
            "🔥 Deine Serie wartet!" to "আজ একটু পড়লেই তোমার streak বজায় থাকবে।"
        else
            "📚 Zeit zum Lernen!" to "আজকের জার্মান practice শুরু করার সময় হয়েছে।"
        val open = PendingIntent.getActivity(
            context, 0, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true).build()
        try { NotificationManagerCompat.from(context).notify(if (kind == "streak") 2 else 1, n) } catch (_: SecurityException) { }
    }
}

class ReminderWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val kind = inputData.getString(Reminders.KIND) ?: "daily"
        // the streak alert is only useful if you have not studied yet today
        if (kind == "streak" && Reminders.studiedToday(applicationContext)) return Result.success()
        Reminders.show(applicationContext, kind)
        return Result.success()
    }
}
