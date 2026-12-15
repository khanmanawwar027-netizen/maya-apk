package com.maya.assistant

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import java.util.Calendar
import java.util.Locale

class ReminderReceiver : BroadcastReceiver() {
    companion object {
        const val CH = "maya_reminder"

        fun schedule(ctx: Context, reqCode: Int, whenMs: Long, kind: String, text: String) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val i = Intent(ctx, ReminderReceiver::class.java)
            i.putExtra("kind", kind)
            i.putExtra("text", text)
            val pi = PendingIntent.getBroadcast(ctx, reqCode, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            try {
                if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
                } else {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
                }
            } catch (e: SecurityException) {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, whenMs, pi)
            }
        }

        fun cancel(ctx: Context, reqCode: Int) {
            val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
            val i = Intent(ctx, ReminderReceiver::class.java)
            val pi = PendingIntent.getBroadcast(ctx, reqCode, i, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_NO_CREATE)
            if (pi != null) am.cancel(pi)
        }

        fun nextBriefTime(h: Int, m: Int): Long {
            val c = Calendar.getInstance()
            c.set(Calendar.HOUR_OF_DAY, h)
            c.set(Calendar.MINUTE, m)
            c.set(Calendar.SECOND, 0)
            c.set(Calendar.MILLISECOND, 0)
            if (c.timeInMillis <= System.currentTimeMillis() + 1000) c.add(Calendar.DAY_OF_YEAR, 1)
            return c.timeInMillis
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        val prefs = context.getSharedPreferences("maya", Context.MODE_PRIVATE)
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            if (prefs.getBoolean("hey_on", true)) {
                bootNote(context)
            }
            if (prefs.getBoolean("brief_on", false)) {
                schedule(context, 7, nextBriefTime(prefs.getInt("brief_h", 7), prefs.getInt("brief_m", 0)), "brief", "")
            }
            return
        }
        val kind = intent.getStringExtra("kind") ?: "reminder"
        var shown = intent.getStringExtra("text") ?: ""
        var spoken = "Yaad dilana: " + shown
        var title = "Maya yaad dila rahi hai"
        if (kind == "brief") {
            title = "Maya: subah ka brief"
            shown = BriefBuilder.build(context, false)
            spoken = BriefBuilder.build(context, true)
            if (prefs.getBoolean("brief_on", false)) {
                schedule(context, 7, nextBriefTime(prefs.getInt("brief_h", 7), prefs.getInt("brief_m", 0)), "brief", "")
            }
        }
        showNote(context, title, shown)
        say(context, spoken)
    }

    private fun bootNote(ctx: Context) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Maya yaad dilana", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CH)
            .setContentTitle("Maya ko chalu karo")
            .setContentText("Sunna shuru karne ke liye yahan dabao.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify(4242, n)
    }

    private fun showNote(ctx: Context, title: String, text: String) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Maya yaad dilana", NotificationManager.IMPORTANCE_HIGH))
        val open = PendingIntent.getActivity(ctx, 0, Intent(ctx, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(ctx, CH)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(text))
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        nm.notify((System.currentTimeMillis() % 100000).toInt(), n)
    }

    private fun say(ctx: Context, text: String) {
        val pending = goAsync()
        val prefs = ctx.getSharedPreferences("maya", Context.MODE_PRIVATE)
        var t: TextToSpeech? = null
        t = TextToSpeech(ctx.applicationContext) { st ->
            if (st == TextToSpeech.SUCCESS) {
                val en = prefs.getBoolean("jarvis", false) || prefs.getString("lang", "hinglish") == "en"
                t?.language = if (en) Locale.UK else Locale("hi", "IN")
                t?.setSpeechRate(prefs.getFloat("tts_rate", 1.0f))
                t?.setPitch(prefs.getFloat("tts_pitch", 1.0f))
                t?.speak(text.take(220), TextToSpeech.QUEUE_FLUSH, null, "maya_r")
                Handler(Looper.getMainLooper()).postDelayed({
                    t?.shutdown()
                    pending.finish()
                }, 9500)
            } else {
                pending.finish()
            }
        }
    }
}
