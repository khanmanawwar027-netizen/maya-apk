package com.maya.assistant

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

class MayaService : AccessibilityService() {
    companion object {
        var instance: MayaService? = null
    }

    private val handler = Handler(Looper.getMainLooper())
    private var auto = false
    private var intervalMs = 8000L
    private var endAt = 0L

    private val tick = object : Runnable {
        override fun run() {
            if (!auto) return
            if (SystemClock.elapsedRealtime() > endAt) {
                auto = false
                return
            }
            swipe(true)
            handler.postDelayed(this, intervalMs)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try {
            val on = getSharedPreferences("maya", MODE_PRIVATE).getBoolean("hey_on", true)
            if (on && !ListenService.running &&
                checkSelfPermission("android.permission.RECORD_AUDIO") == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                startForegroundService(Intent(this, ListenService::class.java))
            }
        } catch (e: Exception) {
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        stopAuto()
        instance = null
        return super.onUnbind(intent)
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (auto && event.keyCode == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (event.action == KeyEvent.ACTION_DOWN) stopAuto()
            return true
        }
        return false
    }

    fun swipe(next: Boolean) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val p = Path()
        if (next) {
            p.moveTo(w / 2, h * 0.75f)
            p.lineTo(w / 2, h * 0.25f)
        } else {
            p.moveTo(w / 2, h * 0.25f)
            p.lineTo(w / 2, h * 0.75f)
        }
        val g = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(p, 0, 250))
            .build()
        dispatchGesture(g, null, null)
    }

    fun clickByLabel(labels: List<String>): Boolean {
        val root = rootInActiveWindow ?: return false
        val n = findNode(root, labels) ?: return false
        var cur: AccessibilityNodeInfo? = n
        while (cur != null) {
            if (cur.isClickable) {
                return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            }
            cur = cur.parent
        }
        return false
    }

    private fun findNode(n: AccessibilityNodeInfo?, labels: List<String>): AccessibilityNodeInfo? {
        if (n == null) return null
        val d = n.contentDescription?.toString()?.lowercase() ?: ""
        val t = n.text?.toString()?.lowercase() ?: ""
        for (l in labels) {
            if (d == l || d.startsWith(l + ",") || d.startsWith(l + " ") || t == l) {
                if (d.startsWith("reels tray")) continue
                return n
            }
        }
        for (i in 0 until n.childCount) {
            val r = findNode(n.getChild(i), labels)
            if (r != null) return r
        }
        return null
    }

    fun clickInApp(pkg: String, labels: List<String>): Boolean {
        val root = rootInActiveWindow ?: return false
        if (root.packageName?.toString() != pkg) return false
        return clickByLabel(labels)
    }

    fun globalAct(code: Int) {
        performGlobalAction(code)
    }

    fun screenText(): String {
        val root = rootInActiveWindow ?: return "Screen padh nahi paayi."
        val sb = StringBuilder()
        collectText(root, sb, 0)
        val t = sb.toString().trim()
        return if (t.isEmpty()) "Screen par padhne layak text nahi mila." else t.take(1800)
    }

    private fun collectText(n: AccessibilityNodeInfo?, sb: StringBuilder, depth: Int) {
        if (n == null || depth > 25 || sb.length > 1800) return
        if (n.isVisibleToUser && !n.isPassword) {
            val t = n.text?.toString()
            val d = n.contentDescription?.toString()
            if (!t.isNullOrBlank()) {
                sb.append(t).append("\n")
            } else if (!d.isNullOrBlank()) {
                sb.append(d).append("\n")
            }
        }
        for (i in 0 until n.childCount) collectText(n.getChild(i), sb, depth + 1)
    }

    fun goBack() {
        performGlobalAction(GLOBAL_ACTION_BACK)
    }

    fun goHome() {
        performGlobalAction(GLOBAL_ACTION_HOME)
    }

    fun goRecents() {
        performGlobalAction(GLOBAL_ACTION_RECENTS)
    }

    fun startAuto(sec: Int) {
        intervalMs = sec * 1000L
        endAt = SystemClock.elapsedRealtime() + 15 * 60 * 1000L
        auto = true
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, intervalMs)
    }

    fun stopAuto() {
        auto = false
        handler.removeCallbacks(tick)
    }
}
