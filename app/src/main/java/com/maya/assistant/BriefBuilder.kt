package com.maya.assistant

import android.Manifest
import android.app.AlarmManager
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.provider.CalendarContract
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

object BriefBuilder {
    fun build(ctx: Context, spoken: Boolean): String {
        val sb = StringBuilder()
        if (spoken) {
            sb.append("Good morning. ")
        } else {
            val fmt = SimpleDateFormat("EEEE, dd MMMM yyyy, hh:mm a", Locale.getDefault())
            sb.append("Abhi: ").append(fmt.format(Date())).append(". ")
        }
        val bm = ctx.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val lvl = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        sb.append("Battery ").append(lvl).append(" percent")
        if (bm.isCharging) sb.append(", charge ho rahi hai")
        sb.append(". ")
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val nx = am.nextAlarmClock
        if (nx != null) {
            val af = SimpleDateFormat("EEEE hh:mm a", Locale.getDefault())
            sb.append("Agla alarm ").append(af.format(Date(nx.triggerTime))).append(". ")
        } else if (!spoken) {
            sb.append("Koi alarm set nahi hai. ")
        }
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            val cal = Calendar.getInstance()
            cal.set(Calendar.HOUR_OF_DAY, 0)
            cal.set(Calendar.MINUTE, 0)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            val start = cal.timeInMillis
            val end = start + 24L * 60L * 60L * 1000L
            val b = CalendarContract.Instances.CONTENT_URI.buildUpon()
            ContentUris.appendId(b, start)
            ContentUris.appendId(b, end)
            val c = ctx.contentResolver.query(
                b.build(),
                arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY),
                null, null,
                CalendarContract.Instances.BEGIN + " ASC"
            )
            var count = 0
            val tf = SimpleDateFormat("hh:mm a", Locale.getDefault())
            if (c != null) {
                c.use {
                    while (it.moveToNext() && count < 4) {
                        val title = it.getString(0) ?: "event"
                        val allDay = it.getInt(2) == 1
                        if (count == 0) sb.append("Aaj ke events: ")
                        sb.append(title)
                        if (!allDay) sb.append(" ").append(tf.format(Date(it.getLong(1))))
                        sb.append("; ")
                        count++
                    }
                }
            }
            if (count == 0 && !spoken) sb.append("Aaj calendar me koi event nahi hai.")
        } else if (!spoken) {
            sb.append("Calendar ki permission nahi hai.")
        }
        return sb.toString()
    }
}
