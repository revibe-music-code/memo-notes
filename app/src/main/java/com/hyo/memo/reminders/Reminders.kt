package com.hyo.memo.reminders

import android.Manifest
import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hyo.memo.MainActivity
import com.hyo.memo.R
import com.hyo.memo.data.MemoDb
import com.hyo.memo.data.Reminder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

object ReminderScheduler {
    private const val CH = "memo_reminders"

    fun ensureChannel(ctx: Context) {
        val nm = ctx.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CH, "Lembretes", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Avisos dos lembretes criados no Memo"
            }
        )
    }

    private fun pi(ctx: Context, id: Long, title: String, note: String, flags: Int): PendingIntent? {
        val i = Intent(ctx, ReminderReceiver::class.java)
            .putExtra("id", id).putExtra("title", title).putExtra("note", note)
        return PendingIntent.getBroadcast(ctx, id.toInt(), i, flags or PendingIntent.FLAG_IMMUTABLE)
    }

    fun schedule(ctx: Context, r: Reminder) {
        if (r.done || r.triggerAt <= System.currentTimeMillis()) return
        val am = ctx.getSystemService(AlarmManager::class.java)
        val p = pi(ctx, r.id, r.title, r.note, PendingIntent.FLAG_UPDATE_CURRENT)!!
        val exact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.triggerAt, p)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.triggerAt, p)
        } catch (e: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, r.triggerAt, p)
        }
    }

    fun cancel(ctx: Context, id: Long) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        pi(ctx, id, "", "", PendingIntent.FLAG_UPDATE_CURRENT)?.let { am.cancel(it); it.cancel() }
    }

    @SuppressLint("MissingPermission")
    fun notify(ctx: Context, id: Long, title: String, note: String?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, 0, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val publicNotification = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Memo")
            .setContentText("Você tem um lembrete.")
            .build()
        val n = NotificationCompat.Builder(ctx, CH)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle(title)
            .setContentText(if (note.isNullOrBlank()) "Lembrete do Memo" else note)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicNotification)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        NotificationManagerCompat.from(ctx).notify(id.toInt(), n)
    }
}

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        ReminderScheduler.notify(c, i.getLongExtra("id", 0), i.getStringExtra("title") ?: "Lembrete", i.getStringExtra("note"))
    }
}

/** Reagenda os lembretes pendentes depois que o aparelho reinicia. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(c: Context, i: Intent) {
        if (i.action != Intent.ACTION_BOOT_COMPLETED) return
        val pr = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                MemoDb.get(c).reminders().pending(System.currentTimeMillis()).forEach { ReminderScheduler.schedule(c, it) }
            } finally { pr.finish() }
        }
    }
}
