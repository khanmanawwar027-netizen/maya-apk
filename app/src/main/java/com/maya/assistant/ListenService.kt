package com.maya.assistant

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.PowerManager
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

class ListenService : Service() {
    companion object {
        var running = false
        const val CH = "maya_listen"
    }

    private var rec: SpeechRecognizer? = null
    private val h = Handler(Looper.getMainLooper())
    private var armed = false
    private var coolUntil = 0L
    private var cpuLock: PowerManager.WakeLock? = null
    private val wake = listOf("maya", "maia", "maiya", "mayaa", "mya", "maaya", "माया")
    private val again = Runnable { startListening() }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "STOP") {
            getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putBoolean("hey_on", false).apply()
            stopSelf()
            return START_NOT_STICKY
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(NotificationChannel(CH, "Maya sun rahi hai", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stopI = PendingIntent.getService(this, 1,
            Intent(this, ListenService::class.java).setAction("STOP"), PendingIntent.FLAG_IMMUTABLE)
        val n = Notification.Builder(this, CH)
            .setContentTitle("Maya sun rahi hai")
            .setContentText("Maya bolke command do. Band karne ke liye niche dabao.")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentIntent(open)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Band karo", stopI)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(1, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(1, n)
        }
        running = true
        nm.cancel(4242)
        val pm0 = getSystemService(Context.POWER_SERVICE) as PowerManager
        if (cpuLock == null) {
            cpuLock = pm0.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "maya:listen")
            cpuLock?.setReferenceCounted(false)
        }
        cpuLock?.acquire(12 * 60 * 60 * 1000L)
        restart(500)
        return START_STICKY
    }

    override fun onDestroy() {
        running = false
        h.removeCallbacksAndMessages(null)
        if (cpuLock?.isHeld == true) cpuLock?.release()
        rec?.destroy()
        rec = null
        super.onDestroy()
    }

    private fun restart(ms: Long) {
        h.removeCallbacks(again)
        h.postDelayed(again, ms)
    }

    private fun startListening() {
        if (!running) return
        if (rec == null) {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) {
                stopSelf()
                return
            }
            rec = SpeechRecognizer.createSpeechRecognizer(this)
            rec?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {}
                override fun onBeginningOfSpeech() {}
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() {}
                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
                override fun onError(error: Int) {
                    if (error == SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS) {
                        stopSelf()
                        return
                    }
                    if (error == SpeechRecognizer.ERROR_RECOGNIZER_BUSY) {
                        rec?.destroy()
                        rec = null
                        restart(2500)
                    } else {
                        restart(700)
                    }
                }
                override fun onResults(results: Bundle?) {
                    val l = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    if (l != null && l.isNotEmpty()) handle(l[0])
                    restart(400)
                }
            })
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
        i.putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        try {
            rec?.startListening(i)
        } catch (e: Exception) {
            restart(2000)
        }
    }

    private fun handle(raw: String) {
        val words = raw.trim().split(" ").filter { it.isNotBlank() }
        val extra = getSharedPreferences("maya", Context.MODE_PRIVATE).getString("wake_name", "") ?: ""
        val idx = words.indexOfFirst { w ->
            val x = w.lowercase().trim('.', ',', '!', '?')
            wake.contains(x) || (extra.isNotEmpty() && x == extra)
        }
        if (idx < 0) {
            if (armed) {
                armed = false
                fire(raw.trim())
                return
            }
            val direct = getSharedPreferences("maya", Context.MODE_PRIVATE).getBoolean("direct_mode", false)
            if (direct && words.size >= 2 && words.size <= 20 && System.currentTimeMillis() > coolUntil) {
                fire("[seedha] " + raw.trim())
            }
            return
        }
        var rest = (words.subList(0, idx) + words.subList(idx + 1, words.size)).joinToString(" ").trim()
        if (rest.lowercase() in listOf("hey", "hi", "ok", "hello", "o", "are", "arre")) rest = ""
        if (rest.isEmpty()) {
            armed = true
            buzz()
            h.postDelayed({ armed = false }, 8000)
            return
        }
        armed = false
        fire(rest)
    }

    private fun buzz() {
        try {
            val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_MUSIC, 70)
            tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP, 150)
            Handler(Looper.getMainLooper()).postDelayed({ tg.release() }, 400)
        } catch (e: Exception) {
        }
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(150, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (e: Exception) {
        }
    }

    private fun fire(cmd: String) {
        coolUntil = System.currentTimeMillis() + 8000L
        try {
            val pm1 = getSystemService(Context.POWER_SERVICE) as PowerManager
            val sw = pm1.newWakeLock(PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP, "maya:screen")
            sw.acquire(10000L)
        } catch (e: Exception) {
        }
        val i = Intent(this, MainActivity::class.java)
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)
        i.putExtra("cmd", cmd)
        try {
            val a = MayaService.instance
            if (a != null) a.startActivity(i) else startActivity(i)
        } catch (e: Exception) {
        }
    }
}
