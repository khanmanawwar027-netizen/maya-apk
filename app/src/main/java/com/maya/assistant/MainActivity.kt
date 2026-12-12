package com.maya.assistant

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.Settings
import android.os.Handler
import android.os.Looper
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var out: TextView
    private lateinit var scroll: ScrollView
    private lateinit var key: EditText
    private lateinit var input: EditText
    private var tts: TextToSpeech? = null
    private var speakReply = false
    private var pendingCall: String? = null
    private var torchOn = false
    private val history = JSONArray()
    private val model = "gemini-3.5-flash-lite"
    private val apps = mapOf(
        "instagram" to "com.instagram.android",
        "whatsapp" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome",
        "gmail" to "com.google.android.gm",
        "maps" to "com.google.android.apps.maps",
        "telegram" to "org.telegram.messenger",
        "spotify" to "com.spotify.music"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        tts = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                tts?.language = Locale("hi", "IN")
            }
        }
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(32, 96, 32, 32)
        val title = TextView(this)
        title.text = "Maya"
        title.textSize = 28f
        key = EditText(this)
        key.hint = "Gemini API key"
        key.setText(prefs.getString("key", ""))
        key.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        key.setSingleLine()
        scroll = ScrollView(this)
        out = TextView(this)
        out.textSize = 16f
        scroll.addView(out)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        input = EditText(this)
        input.hint = "Likho ya Mic dabao"
        val mic = Button(this)
        mic.text = "Mic"
        val btn = Button(this)
        btn.text = "Send"
        row.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(mic)
        row.addView(btn)
        root.addView(title)
        val hey = Button(this)
        hey.text = if (ListenService.running) "Hey Maya: ON (band karne ko dabao)" else "Hey Maya: OFF (chalu karne ko dabao)"
        hey.setOnClickListener { toggleHey(hey) }
        root.addView(key)
        root.addView(hey)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(row)
        setContentView(root)
        say("Maya: Namaste! Upar API key daalo. Mic dabake bolo, jaise: riyaz ko call karo, 5 minute ka timer lagao, torch on karo, youtube kholo.")
        btn.setOnClickListener { send() }
        mic.setOnClickListener { listen() }
        val c0 = intent?.getStringExtra("cmd")
        if (c0 != null) {
            intent.removeExtra("cmd")
            runCmd(c0)
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        super.onDestroy()
    }

    private fun say(s: String) {
        out.append(s + "\n\n")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun reply(s: String) {
        say("Maya: " + s)
        if (speakReply) tts?.speak(s, TextToSpeech.QUEUE_FLUSH, null, "maya")
    }

    private fun send() {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        input.setText("")
        speakReply = false
        process(t)
    }

    private fun listen() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
        i.putExtra(RecognizerIntent.EXTRA_PROMPT, "Boliye...")
        try {
            startActivityForResult(i, 100)
        } catch (e: ActivityNotFoundException) {
            say("Maya: Is phone par voice input nahi mila.")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 100 && resultCode == Activity.RESULT_OK) {
            val t = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (t != null) {
                speakReply = true
                process(t)
            }
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val name = pendingCall
        pendingCall = null
        if (name != null) {
            if (checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED) {
                reply(callByName(name))
            } else {
                reply("Contacts ki permission nahi mili.")
            }
        }
    }

    private fun process(t: String) {
        val k = key.text.toString().trim()
        getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putString("key", k).apply()
        say("Tum: " + t)
        val r = quick(t)
        if (r != null) {
            reply(r)
            return
        }
        if (k.isEmpty()) {
            reply("Pehle upar API key daalo.")
            return
        }
        thread {
            val a = ask(t, k)
            runOnUiThread { reply(a) }
        }
    }

    private fun quick(text: String): String? {
        val low = text.lowercase()
        val wa = whatsapp(text, low)
        if (wa != null) return wa
        val ctl = control(low)
        if (ctl != null) return ctl
        if (low.contains("torch") || low.contains("flashlight") || low.contains("flash light")) return torch(low)
        if (low.contains("timer")) return timer(low)
        if (low.contains("alarm")) return alarm(low)
        if (low.contains("call") || low.contains("phone lagao") || low.contains("phone karo")) return call(low)
        return openApp(low)
    }

    private fun svc(): MayaService? = MayaService.instance

    private fun needSvc(): String {
        try {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        } catch (e: Exception) {
        }
        return "Accessibility settings mein Maya ko ON karo, phir wapas aakar dobara bolo."
    }

    private fun later(ms: Long, f: () -> Unit) {
        Handler(Looper.getMainLooper()).postDelayed({ f() }, ms)
    }

    private fun secsIn(low: String): Int {
        val m = Regex("[0-9]+").find(low)
        val n = m?.value?.toIntOrNull() ?: 8
        return n.coerceIn(3, 60)
    }

    private fun openReels(low: String): String {
        val useYt = !low.contains("insta") &&
            (low.contains("youtube") || low.contains("shorts") || low.contains("short "))
        val uri = if (useYt) "https://www.youtube.com/shorts" else "https://www.instagram.com/reels/"
        val pkg = if (useYt) "com.google.android.youtube" else "com.instagram.android"
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        i.setPackage(pkg)
        try {
            startActivity(i)
            return if (useYt) "YouTube Shorts khol diye." else "Instagram Reels khol diye."
        } catch (e: Exception) {
            return "Reels nahi khul paaye: " + e.message
        }
    }

    private fun control(low: String): String? {
        val isStop = low.contains("stop") || low.contains("ruko") || low.contains("band")
        if (low.contains("auto") && isStop) {
            val s = svc() ?: return needSvc()
            s.stopAuto()
            return "Auto scroll band kar diya."
        }
        val reelsOpen = (low.contains("reel") || low.contains("shorts") || low.contains("short ")) &&
            (low.contains("kholo") || low.contains("open") || low.contains("chalao") || low.contains("dekho"))
        val autoWanted = low.contains("auto") || low.contains("scroll")
        if (reelsOpen) {
            val msg = openReels(low)
            val s0 = svc()
            val insta = low.contains("insta") || !(low.contains("youtube") || low.contains("shorts") || low.contains("short "))
            if (s0 != null && insta) later(4500) { s0.clickByLabel(listOf("reels")) }
            if (!autoWanted) return msg
            val s = svc() ?: return msg + " " + needSvc()
            val sec = secsIn(low)
            later(8000) { s.startAuto(sec) }
            return msg + " Auto scroll " + sec + " second par shuru hoga. Band karne ke liye Volume Down dabao."
        }
        if (low.contains("auto") && low.contains("scroll")) {
            val s = svc() ?: return needSvc()
            val sec = secsIn(low)
            moveTaskToBack(true)
            later(1200) { s.startAuto(sec) }
            return "Auto scroll " + sec + " second par shuru. Band karne ke liye Volume Down dabao."
        }
        val prev = low.contains("pichla") || low.contains("pichli") || low.contains("previous reel") ||
            low.contains("previous short") ||
            (low.contains("scroll") && (low.contains("peeche") || low.contains("upar") || low.contains("back")))
        val next = low.contains("scroll") || low.contains("agla reel") || low.contains("agli reel") ||
            low.contains("next reel") || low.contains("next short") || low.contains("agla short")
        if (prev || next) {
            val s = svc() ?: return needSvc()
            moveTaskToBack(true)
            later(1000) { s.swipe(!prev) }
            return if (prev) "Pichla reel." else "Agla reel."
        }
        if (low.contains("home jao") || low.contains("home screen") || low == "home") {
            val s = svc() ?: return needSvc()
            s.goHome()
            return "Home par aa gayi."
        }
        if (low.contains("back jao") || low.contains("wapas jao") || low.contains("peeche jao") || low == "back") {
            val s = svc() ?: return needSvc()
            moveTaskToBack(true)
            later(900) { s.goBack() }
            return "Peeche gayi."
        }
        if (low.contains("recent apps") || low.contains("recents")) {
            val s = svc() ?: return needSvc()
            s.goRecents()
            return "Recent apps khol diye."
        }
        return null
    }

    private fun contactNumber(name: String): String? {
        val c = contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%" + name + "%"),
            null
        )
        var num: String? = null
        if (c != null) {
            c.use {
                if (it.moveToFirst()) num = it.getString(0)
            }
        }
        return num
    }

    private fun waDigits(raw: String): String {
        var d = raw.filter { it.isDigit() }
        if (d.length == 11 && d.startsWith("0")) d = d.substring(1)
        if (d.length == 10) d = "91" + d
        return d
    }

    private fun whatsapp(text: String, low: String): String? {
        if (low.contains("send karo") || low.contains("bhej do") || low == "send") {
            val s = svc() ?: return needSvc()
            moveTaskToBack(true)
            later(1200) { s.clickInApp("com.whatsapp", listOf("send")) }
            return "Send dabane ki koshish kar rahi hoon. WhatsApp chat khuli honi chahiye."
        }
        if (!low.contains("whatsapp")) return null
        val ko = low.indexOf(" ko ")
        if (ko < 1) return null
        val name = low.substring(0, ko).replace("maya", "").trim()
        if (name.isEmpty()) return null
        var msg = ""
        val ki = low.indexOf(" ki ", ko)
        if (ki >= 0) msg = text.substring(ki + 4).trim()
        if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 8)
            return "Contacts ki permission Allow karo, phir dobara bolo."
        }
        val raw = contactNumber(name) ?: return "Is naam ka contact nahi mila: " + name
        var uri = "https://wa.me/" + waDigits(raw)
        if (msg.isNotEmpty()) uri += "?text=" + Uri.encode(msg)
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(uri))
        i.setPackage("com.whatsapp")
        try {
            startActivity(i)
        } catch (e: Exception) {
            return "WhatsApp nahi khul paaya: " + e.message
        }
        if (msg.isEmpty()) return name + " ki chat khol di."
        return name + " ki chat khol di, message likha hua hai. Bhejne ke liye send karo bolo ya Send dabao."
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        setIntent(intent)
        val c = intent?.getStringExtra("cmd")
        if (c != null) {
            intent.removeExtra("cmd")
            runCmd(c)
        }
    }

    private fun runCmd(c: String) {
        speakReply = true
        process(c)
    }

    private fun toggleHey(b: Button) {
        if (ListenService.running) {
            startService(Intent(this, ListenService::class.java).setAction("STOP"))
            b.text = "Hey Maya: OFF (chalu karne ko dabao)"
            return
        }
        val need = ArrayList<String>()
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECORD_AUDIO)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isNotEmpty()) {
            requestPermissions(need.toTypedArray(), 9)
            say("Maya: Mic aur notification ki permission Allow karo, phir button dobara dabao.")
            return
        }
        startForegroundService(Intent(this, ListenService::class.java))
        b.text = "Hey Maya: ON (band karne ko dabao)"
        say("Maya: Ab 'maya youtube kholo' bolke command do.")
    }

    private fun torch(low: String): String {
        val on = when {
            low.contains(" off") || low.contains("band") || low.contains("bujha") -> false
            low.contains(" on") || low.contains("jala") || low.contains("chalu") || low.contains("start") -> true
            else -> !torchOn
        }
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            var id: String? = null
            for (c in cm.cameraIdList) {
                val ch = cm.getCameraCharacteristics(c)
                if (ch.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true) {
                    id = c
                    break
                }
            }
            if (id == null) return "Is phone mein torch nahi mila."
            cm.setTorchMode(id, on)
            torchOn = on
            return if (on) "Torch on kar di." else "Torch band kar di."
        } catch (e: Exception) {
            return "Torch error: " + e.message
        }
    }

    private fun timer(low: String): String {
        val m = Regex("(\\d+)\\s*(second|sec|minute|min|mint|ghanta|ghante|hour|hr)").find(low)
            ?: return "Kitne minute ka timer? Jaise: 5 minute ka timer lagao."
        val n = m.groupValues[1].toInt()
        val u = m.groupValues[2]
        val secs = when {
            u.startsWith("sec") -> n
            u.startsWith("min") -> n * 60
            else -> n * 3600
        }
        val i = Intent(AlarmClock.ACTION_SET_TIMER)
        i.putExtra(AlarmClock.EXTRA_LENGTH, secs)
        i.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        try {
            startActivity(i)
            return "" + n + " " + u + " ka timer laga diya."
        } catch (e: Exception) {
            return "Timer error: " + e.message
        }
    }

    private fun alarm(low: String): String {
        val m = Regex("(\\d{1,2})(?:[:.](\\d{2}))?").find(low)
            ?: return "Kitne baje ka alarm? Jaise: subah 6 baje ka alarm lagao."
        var h = m.groupValues[1].toInt()
        val min = if (m.groupValues[2].isEmpty()) 0 else m.groupValues[2].toInt()
        val pm = low.contains("shaam") || low.contains("raat") || low.contains("dopahar") ||
            low.contains(" pm") || low.contains("p.m")
        if (pm && h < 12) h += 12
        if (low.contains("raat") && h == 12) h = 0
        if (h > 23 || min > 59) return "Time samajh nahi aaya."
        val i = Intent(AlarmClock.ACTION_SET_ALARM)
        i.putExtra(AlarmClock.EXTRA_HOUR, h)
        i.putExtra(AlarmClock.EXTRA_MINUTES, min)
        i.putExtra(AlarmClock.EXTRA_MESSAGE, "Maya")
        i.putExtra(AlarmClock.EXTRA_SKIP_UI, true)
        try {
            startActivity(i)
            return "Alarm " + String.format("%02d:%02d", h, min) + " par laga diya."
        } catch (e: Exception) {
            return "Alarm error: " + e.message
        }
    }

    private fun call(low: String): String {
        val digits = low.filter { it.isDigit() || it == '+' }
        if (digits.length >= 10) return startCall(digits)
        val stop = setOf("maya", "ko", "call", "karo", "kro", "kar", "do", "dena", "lagao",
            "lagana", "phone", "please", "plz", "mujhe", "se")
        val name = low.split(" ").filter { it.isNotBlank() && it !in stop }.joinToString(" ").trim()
        if (name.isEmpty()) return "Kisko call karna hai? Jaise: riyaz ko call karo."
        val ok = checkSelfPermission(Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
        if (!ok) {
            pendingCall = name
            requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS, Manifest.permission.CALL_PHONE), 7)
            return "Contacts aur phone ki permission Allow karo."
        }
        return callByName(name)
    }

    private fun callByName(name: String): String {
        val c = contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME + " LIKE ?",
            arrayOf("%" + name + "%"),
            null
        )
        var num: String? = null
        var found = ""
        if (c != null) {
            c.use {
                if (it.moveToFirst()) {
                    found = it.getString(0)
                    num = it.getString(1)
                }
            }
        }
        val n = num ?: return "'" + name + "' naam ka contact nahi mila."
        val r = startCall(n)
        return if (r.startsWith("Call laga")) found + " ko call laga rahi hoon." else r
    }

    private fun startCall(num: String): String {
        val granted = checkSelfPermission(Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
        val action = if (granted) Intent.ACTION_CALL else Intent.ACTION_DIAL
        val i = Intent(action, Uri.fromParts("tel", num, null))
        try {
            startActivity(i)
            return "Call laga rahi hoon."
        } catch (e: Exception) {
            return "Call error: " + e.message
        }
    }

    private fun openApp(low: String): String? {
        if (!(low.contains("kholo") || low.contains("open") || low.contains("chalao"))) return null
        for ((name, pkg) in apps) {
            if (low.contains(name)) {
                val i = packageManager.getLaunchIntentForPackage(pkg)
                if (i == null) return name + " install nahi hai"
                startActivity(i)
                return name + " khol diya"
            }
        }
        return null
    }

    private fun ask(text: String, key: String): String {
        val n0 = history.length()
        history.put(JSONObject().put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", text))))
        try {
            val sys = "Tu Maya hai, Jarvis jaisa phone assistant. Hinglish me chhote, saaf jawab de. Markdown ya emoji mat use kar. Tu phone par khud koi kaam nahi karti jab tak app ka command na chale. Agar user message bhejne, call, app kholne ya koi aur phone ka kaam maange aur wo tujhse na ho paaye, to saaf bol ki ye nahi hua aur command dobara likhne ko bol. Kabhi mat bol ki message bhej diya ya kaam ho gaya."
            val body = JSONObject()
                .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
                .put("contents", history)
            val url = URL("https://generativelanguage.googleapis.com/v1beta/models/" + model + ":generateContent")
            val c = url.openConnection() as HttpURLConnection
            c.requestMethod = "POST"
            c.setRequestProperty("Content-Type", "application/json")
            c.setRequestProperty("x-goog-api-key", key)
            c.connectTimeout = 20000
            c.readTimeout = 60000
            c.doOutput = true
            c.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = c.responseCode
            val stream = if (code in 200..299) c.inputStream else c.errorStream
            val txt = stream.bufferedReader().use { it.readText() }
            if (code !in 200..299) {
                while (history.length() > n0) history.remove(history.length() - 1)
                return "API error " + code + ": " + txt.take(200)
            }
            val content = JSONObject(txt).getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
            history.put(content)
            val parts = content.optJSONArray("parts")
            val sb = StringBuilder()
            if (parts != null) {
                for (i in 0 until parts.length()) sb.append(parts.getJSONObject(i).optString("text", ""))
            }
            val r = sb.toString().trim()
            return if (r.isEmpty()) "Ho gaya." else r
        } catch (e: Exception) {
            while (history.length() > n0) history.remove(history.length() - 1)
            return "Error: " + e.message
        }
    }
}
