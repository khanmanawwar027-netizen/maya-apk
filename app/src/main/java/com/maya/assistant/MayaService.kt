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

    fun isPaymentApp(): Boolean {
        val pkg = rootInActiveWindow?.packageName?.toString() ?: return false
        val p = pkg.lowercase()
        return p.contains("paisa") || p.contains("phonepe") || p.contains("paytm") || p.contains("upi") ||
            p.contains("bank") || p.contains("wallet") || p.contains("bhim") || p.contains("paypal") || p.contains("razorpay")
    }

    private fun findBy(n: AccessibilityNodeInfo?, label: String, exact: Boolean, depth: Int): AccessibilityNodeInfo? {
        if (n == null || depth > 30) return null
        if (n.isVisibleToUser && !n.isPassword) {
            val t = n.text?.toString()?.lowercase() ?: ""
            val d = n.contentDescription?.toString()?.lowercase() ?: ""
            val hit = if (exact) (t == label || d == label) else ((t.isNotEmpty() && t.contains(label)) || (d.isNotEmpty() && d.contains(label)))
            if (hit) return n
        }
        for (i in 0 until n.childCount) {
            val r = findBy(n.getChild(i), label, exact, depth + 1)
            if (r != null) return r
        }
        return null
    }

    fun clickContains(label: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val n = findBy(root, label, true, 0) ?: findBy(root, label, false, 0) ?: return false
        var cur: AccessibilityNodeInfo? = n
        var hops = 0
        while (cur != null && hops < 6) {
            if (cur.isClickable) return cur.performAction(AccessibilityNodeInfo.ACTION_CLICK)
            cur = cur.parent
            hops++
        }
        val r = android.graphics.Rect()
        n.getBoundsInScreen(r)
        tapPx(r.exactCenterX(), r.exactCenterY(), 1)
        return true
    }

    private fun tapPx(x: Float, y: Float, taps: Int) {
        val p = Path()
        p.moveTo(x, y)
        val b = GestureDescription.Builder()
        b.addStroke(GestureDescription.StrokeDescription(p, 0, 60))
        if (taps >= 2) {
            val p2 = Path()
            p2.moveTo(x, y)
            b.addStroke(GestureDescription.StrokeDescription(p2, 150, 60))
        }
        val g = b.build()
        handler.post { dispatchGesture(g, null, null) }
    }

    fun tapAt(xPct: Double, yPct: Double, taps: Int) {
        val dm = resources.displayMetrics
        val x = (dm.widthPixels * xPct.coerceIn(0.0, 100.0) / 100.0).toFloat()
        val y = (dm.heightPixels * yPct.coerceIn(0.0, 100.0) / 100.0).toFloat()
        tapPx(x, y, taps)
    }

    fun swipeDir(dir: String) {
        val dm = resources.displayMetrics
        val w = dm.widthPixels.toFloat()
        val h = dm.heightPixels.toFloat()
        val p = Path()
        if (dir == "up") {
            p.moveTo(w / 2, h * 0.3f)
            p.lineTo(w / 2, h * 0.75f)
        } else if (dir == "left") {
            p.moveTo(w * 0.8f, h / 2)
            p.lineTo(w * 0.2f, h / 2)
        } else if (dir == "right") {
            p.moveTo(w * 0.2f, h / 2)
            p.lineTo(w * 0.8f, h / 2)
        } else {
            p.moveTo(w / 2, h * 0.75f)
            p.lineTo(w / 2, h * 0.3f)
        }
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p, 0, 300)).build()
        handler.post { dispatchGesture(g, null, null) }
    }

    private fun findEditable(n: AccessibilityNodeInfo?, depth: Int): AccessibilityNodeInfo? {
        if (n == null || depth > 30) return null
        if (n.isEditable && n.isVisibleToUser) return n
        for (i in 0 until n.childCount) {
            val r = findEditable(n.getChild(i), depth + 1)
            if (r != null) return r
        }
        return null
    }

    fun typeText(text: String, submit: Boolean): String {
        var root = rootInActiveWindow ?: return "Screen nahi mili."
        var node: AccessibilityNodeInfo? = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (node == null || !node.isEditable) node = findEditable(root, 0)
        if (node == null) {
            if (clickContains("search")) {
                Thread.sleep(900)
                root = rootInActiveWindow ?: return "Screen nahi mili."
                node = root.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
                if (node == null || !node.isEditable) node = findEditable(root, 0)
            }
        }
        if (node == null) return "Koi text box nahi mila. Pehle text box par tap karo."
        if (node.isPassword) return "Ye password wala box hai, yahan main nahi likhungi."
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        node.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        Thread.sleep(300)
        val args = android.os.Bundle()
        args.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        var ok = node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)
        if (!ok) {
            val cm = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
            cm.setPrimaryClip(android.content.ClipData.newPlainText("maya", text))
            node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        }
        if (!ok) return "Text likh nahi paayi."
        if (submit && android.os.Build.VERSION.SDK_INT >= 30) {
            node.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        }
        return "Likh diya: " + text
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
