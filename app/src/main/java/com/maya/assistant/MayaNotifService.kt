package com.maya.assistant

import android.app.Notification
import android.content.Context
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.speech.tts.TextToSpeech
import java.util.Locale

class MayaNotifService : NotificationListenerService() {
    companion object {
        val recent = ArrayList<String>()
        val apps = mapOf(
            "com.whatsapp" to "WhatsApp",
            "com.whatsapp.w4b" to "WhatsApp Business",
            "com.google.android.apps.messaging" to "Messages",
            "com.samsung.android.messaging" to "Messages",
            "com.android.mms" to "Messages",
            "org.telegram.messenger" to "Telegram"
        )
    }

    private var tts: TextToSpeech? = null
    private var ready = false

    override fun onCreate() {
        super.onCreate()
        tts = TextToSpeech(applicationContext) { st ->
            ready = st == TextToSpeech.SUCCESS
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val label = apps[sbn.packageName] ?: return
        val n = sbn.notification ?: return
        if ((n.flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((n.flags and Notification.FLAG_ONGOING_EVENT) != 0) return
        val ex = n.extras ?: return
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (title.isBlank() && text.isBlank()) return
        val line = label + " par " + title + ": " + text
        synchronized(recent) {
            if (recent.isNotEmpty() && recent[0] == line) return
            recent.add(0, line)
            while (recent.size > 10) recent.removeAt(recent.size - 1)
        }
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("msg_alerts", false) || !ready) return
        val en = prefs.getBoolean("jarvis", false) || prefs.getString("lang", "hinglish") == "en"
        tts?.language = if (en) Locale.UK else Locale("hi", "IN")
        tts?.setSpeechRate(prefs.getFloat("tts_rate", 1.0f))
        tts?.setPitch(prefs.getFloat("tts_pitch", 1.0f))
        tts?.speak(line.take(160), TextToSpeech.QUEUE_ADD, null, "maya_n")
    }
}
