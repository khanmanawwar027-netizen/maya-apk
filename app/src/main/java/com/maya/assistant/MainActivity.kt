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
                applyVoice()
            }
        }
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(32, 96, 32, 32)
        val title = TextView(this)
        title.text = prefs.getString("name", "Maya")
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
        if (getSharedPreferences("maya", Context.MODE_PRIVATE).getBoolean("hey_on", true) && !ListenService.running) {
            if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                try {
                    startForegroundService(Intent(this, ListenService::class.java))
                    hey.text = "Hey Maya: ON (band karne ko dabao)"
                    val pmz = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
                    val bp = getSharedPreferences("maya", Context.MODE_PRIVATE)
                    if (!pmz.isIgnoringBatteryOptimizations(packageName) && !bp.getBoolean("batt_asked", false)) {
                        bp.edit().putBoolean("batt_asked", true).apply()
                        startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + packageName)))
                    }
                } catch (e: Exception) {
                }
            } else {
                val need0 = ArrayList<String>()
                need0.add(Manifest.permission.RECORD_AUDIO)
                if (Build.VERSION.SDK_INT >= 33) need0.add(Manifest.permission.POST_NOTIFICATIONS)
                requestPermissions(need0.toTypedArray(), 9)
            }
        }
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
        if (requestCode == 9 && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED &&
            getSharedPreferences("maya", Context.MODE_PRIVATE).getBoolean("hey_on", true) && !ListenService.running) {
            try {
                startForegroundService(Intent(this, ListenService::class.java))
            } catch (e: Exception) {
            }
        }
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

    private var fromDirect = false

    private fun process(t0: String) {
        val t = t0.removePrefix("[seedha] ")
        fromDirect = t0.startsWith("[seedha] ")
        val k = key.text.toString().trim()
        getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putString("key", k).apply()
        say("Tum: " + t)
        if (k.isEmpty()) {
            val r0 = quick(t)
            reply(r0 ?: "Pehle upar API key daalo.")
            return
        }
        thread {
            val a = agent(t0, k)
            runOnUiThread {
                if (a.trim().equals("IGNORE", true)) {
                    moveTaskToBack(true)
                    return@runOnUiThread
                }
                if (a.startsWith("ERR::")) {
                    val r1 = quick(t)
                    reply(r1 ?: "Gemini se jawab nahi mila: " + a.removePrefix("ERR::").trim())
                } else {
                    reply(a)
                }
            }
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
        val km = getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager
        if (km.isKeyguardLocked) {
            later(700) {
                reply("Phone lock hai, unlock karo.")
                km.requestDismissKeyguard(this, object : android.app.KeyguardManager.KeyguardDismissCallback() {
                    override fun onDismissSucceeded() {
                        process(c)
                    }

                    override fun onDismissCancelled() {
                        reply("Unlock nahi hua, command ruk gaya.")
                    }

                    override fun onDismissError() {
                        reply("Unlock nahi ho paaya.")
                    }
                })
            }
            return
        }
        process(c)
        later(250) { moveTaskToBack(true) }
        overridePendingTransition(0, 0)
    }

    private fun toggleHey(b: Button) {
        if (ListenService.running) {
            startService(Intent(this, ListenService::class.java).setAction("STOP"))
            getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putBoolean("hey_on", false).apply()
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
        val pmx = getSystemService(Context.POWER_SERVICE) as android.os.PowerManager
        if (!pmx.isIgnoringBatteryOptimizations(packageName)) {
            try {
                startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + packageName)))
            } catch (e: Exception) {
            }
        }
        startForegroundService(Intent(this, ListenService::class.java))
        b.text = "Hey Maya: ON (band karne ko dabao)"
        getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putBoolean("hey_on", true).apply()
        say("Maya: Ab 'maya youtube kholo' bolke command do.")
    }

    private val toolsJson = """[{"functionDeclarations":[
{"name":"open_app","description":"Phone me koi bhi app kholo. App ka naam waisa do jaisa user bole.","parameters":{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}},
{"name":"open_reels","description":"Instagram Reels ya YouTube Shorts kholo. auto_scroll_seconds 0 se bada ho to har itne second me apne aap agla reel aata hai.","parameters":{"type":"object","properties":{"app":{"type":"string","enum":["instagram","youtube"]},"auto_scroll_seconds":{"type":"integer"}},"required":["app"]}},
{"name":"scroll","description":"Reel ya feed me ek step aage ya peeche.","parameters":{"type":"object","properties":{"direction":{"type":"string","enum":["next","previous"]}},"required":["direction"]}},
{"name":"stop_auto_scroll","description":"Chal raha auto scroll band karo."},
{"name":"call_contact","description":"Phone ke contacts me jo naam hai usko call lagao.","parameters":{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}},
{"name":"whatsapp_message","description":"Contact ki WhatsApp chat kholo aur message likh do. Message bheja nahi jata. Message khaali ho to sirf chat khulti hai.","parameters":{"type":"object","properties":{"name":{"type":"string"},"message":{"type":"string"}},"required":["name"]}},
{"name":"send_whatsapp","description":"WhatsApp chat me likha hua message bhejo. Sirf tab use kar jab user saaf bhejne ko bole."},
{"name":"set_alarm","description":"Alarm lagao. hour 0 se 23 ke beech, minute 0 se 59.","parameters":{"type":"object","properties":{"hour":{"type":"integer"},"minute":{"type":"integer"}},"required":["hour","minute"]}},
{"name":"set_timer","description":"Countdown timer lagao, seconds me.","parameters":{"type":"object","properties":{"seconds":{"type":"integer"}},"required":["seconds"]}},
{"name":"torch","description":"Torch on ya off.","parameters":{"type":"object","properties":{"on":{"type":"boolean"}},"required":["on"]}},
{"name":"go_home","description":"Home screen par jao."},
{"name":"go_back","description":"Back dabao."},
{"name":"recent_apps","description":"Recent apps kholo."},
{"name":"search_youtube","description":"YouTube par gaana ya video search karke kholo.","parameters":{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}},
{"name":"volume","description":"Volume badhao, kam karo ya mute.","parameters":{"type":"object","properties":{"direction":{"type":"string","enum":["up","down","mute"]},"steps":{"type":"integer"}},"required":["direction"]}},
{"name":"battery","description":"Battery kitni hai aur charge ho rahi hai ya nahi."},
{"name":"sms_draft","description":"Sirf tab use kar jab user kahe ki SMS likh do ya khud bhejunga. Bheja nahi jata, user khud Send dabata hai.","parameters":{"type":"object","properties":{"name":{"type":"string"},"message":{"type":"string"}},"required":["name","message"]}},
{"name":"navigate","description":"Kisi jagah ka rasta Google Maps me kholo.","parameters":{"type":"object","properties":{"place":{"type":"string"}},"required":["place"]}},
{"name":"web_search","description":"Google par kuch search karo.","parameters":{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}},
{"name":"screenshot","description":"Screenshot lo."},
{"name":"lock_screen","description":"Phone lock karo."},
{"name":"notifications","description":"Notification panel kholo."},
{"name":"send_sms","description":"Contact ko SMS seedha bhejo. Sirf tab jab naam aur message dono saaf hon.","parameters":{"type":"object","properties":{"name":{"type":"string"},"message":{"type":"string"}},"required":["name","message"]}},
{"name":"brightness","description":"Screen brightness badlo. percent 0 se 100 ya direction up ya down (thoda badhao ya ghatao).","parameters":{"type":"object","properties":{"percent":{"type":"integer"},"direction":{"type":"string","enum":["up","down"]}}}},
{"name":"music","description":"Chal rahe gaane ko control karo: pause, play, next, previous ya stop.","parameters":{"type":"object","properties":{"action":{"type":"string","enum":["pause","play","next","previous","stop"]}},"required":["action"]}},
{"name":"play_song","description":"Gaana seedha chalao (phone ka music app). Na chale to YouTube search khulta hai.","parameters":{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}},
{"name":"change_voice","description":"Maya ki bolne ki awaaz badlo. next_voice ya previous_voice: phone ki awaazon me se agli ya pichli. faster ya slower: bolne ki speed. higher_pitch ya lower_pitch: awaaz patli ya bhaari. male_voice ya female_voice: ladke ya ladki jaisi awaaz. reset: pehle jaisi.","parameters":{"type":"object","properties":{"style":{"type":"string","enum":["next_voice","previous_voice","faster","slower","higher_pitch","lower_pitch","male_voice","female_voice","reset"]}},"required":["style"]}},
{"name":"jarvis_mode","description":"Jarvis mode on ya off. On ho to British mard jaisi awaaz aur formal English me jawab.","parameters":{"type":"object","properties":{"on":{"type":"boolean"}},"required":["on"]}},
{"name":"set_language","description":"Maya kis bhasha me bole ye badlo: hindi (Devanagari me), english ya hinglish.","parameters":{"type":"object","properties":{"language":{"type":"string","enum":["hindi","english","hinglish"]}},"required":["language"]}},
{"name":"morning_brief","description":"Subah ya din ka brief: tarikh, samay, battery, agla alarm aur aaj ke calendar events. User good morning bole ya din ka haal puche to use kar. Result ko 3 se 4 chhote vaakyo me bol."},
{"name":"set_reminder","description":"Yaad dilane ka reminder lagao. Ya to in_minutes (abhi se itne minute baad) do, ya hour (0 se 23) aur minute ke saath day_offset (0 aaj, 1 kal, 2 parso). text me kya yaad dilana hai.","parameters":{"type":"object","properties":{"text":{"type":"string"},"in_minutes":{"type":"integer"},"hour":{"type":"integer"},"minute":{"type":"integer"},"day_offset":{"type":"integer"}},"required":["text"]}},
{"name":"save_note","description":"Ek note save karo.","parameters":{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}},
{"name":"read_notes","description":"Saved notes sunao."},
{"name":"clear_notes","description":"Saare notes mita do. Sirf tab jab user saaf kahe."},
{"name":"message_alerts","description":"WhatsApp, SMS aur Telegram ke naye message bolkar batana. action on ya off karne ke liye, ya recent se pichle aaye messages batane ke liye.","parameters":{"type":"object","properties":{"action":{"type":"string","enum":["on","off","recent"]}},"required":["action"]}},
{"name":"read_screen","description":"Abhi screen par jo likha hai wo padho. Phir uska chhota saar user ko batao."},
{"name":"daily_brief","description":"Roz tay waqt par apne aap subah ka brief bolna on ya off karo.","parameters":{"type":"object","properties":{"on":{"type":"boolean"},"hour":{"type":"integer"},"minute":{"type":"integer"}},"required":["on"]}},
{"name":"open_camera","description":"Camera kholo. mode: photo (peeche ka camera), selfie (aage ka camera) ya video.","parameters":{"type":"object","properties":{"mode":{"type":"string","enum":["photo","selfie","video"]}},"required":["mode"]}},
{"name":"listen_mode","description":"Hey Maya sunne ka tareeka badlo. direct: user bina Maya bole seedha bolega. wake: sirf Maya bolne par sune.","parameters":{"type":"object","properties":{"mode":{"type":"string","enum":["direct","wake"]}},"required":["mode"]}},
{"name":"remember","description":"User ke baare me ek chhota kaam ka fact yaad rakho (pasand, aadat, naam, rishte). Password, OTP, card ya bank ki cheez kabhi nahi.","parameters":{"type":"object","properties":{"fact":{"type":"string"}},"required":["fact"]}},
{"name":"recall","description":"Maya ne user ke baare me jo yaad rakha hai wo batao."},
{"name":"forget","description":"Yaad rakhi hui baat bhulao. fact me us baat ka kuch hissa do, ya all true se sab bhula do.","parameters":{"type":"object","properties":{"fact":{"type":"string"},"all":{"type":"boolean"}}}},
{"name":"set_style","description":"Maya ke baat karne ka andaaz badlo: dost, formal ya mazaakiya.","parameters":{"type":"object","properties":{"style":{"type":"string","enum":["dost","formal","mazaakiya"]}},"required":["style"]}},
{"name":"change_name","description":"Assistant ka naam badlo. User jo naam rakhe wo do (ek chhota shabd behtar). Wapas Maya karna ho to Maya do.","parameters":{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}},
{"name":"weather","description":"Kisi shehar ka abhi ka mausam aur aaj ka forecast batao. Shehar ka naam zaroori hai, na ho to user se pooch lo.","parameters":{"type":"object","properties":{"city":{"type":"string"}},"required":["city"]}},
{"name":"settings_panel","description":"Phone ki settings ka page kholo (chalu ya band user khud karega).","parameters":{"type":"object","properties":{"page":{"type":"string","enum":["wifi","bluetooth","mobile_data","airplane","hotspot","display","sound","battery","location","apps","accessibility","main"]}},"required":["page"]}},
{"name":"copy_text","description":"Diya hua text clipboard me copy karo.","parameters":{"type":"object","properties":{"text":{"type":"string"}},"required":["text"]}},
{"name":"open_website","description":"Koi website ya link kholo.","parameters":{"type":"object","properties":{"url":{"type":"string"}},"required":["url"]}},
{"name":"coin_dice","description":"Sikka uchhalo, pasa phenko ya random number chuno.","parameters":{"type":"object","properties":{"kind":{"type":"string","enum":["coin","dice","number"]},"max":{"type":"integer"}},"required":["kind"]}},
{"name":"save_routine","description":"Naya routine save karo ya purana badlo. name chhota ho (jaise good night). steps me saare kaam saaf shabdon me likho, jaise torch band, brightness 20 percent, volume mute, subah 7 baje alarm.","parameters":{"type":"object","properties":{"name":{"type":"string"},"steps":{"type":"string"}},"required":["name","steps"]}},
{"name":"run_routine","description":"Saved routine chalao. Iske steps milenge, unhe tool se ek ek karke chalao.","parameters":{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}},
{"name":"list_routines","description":"Saved routines ke naam batao."},
{"name":"delete_routine","description":"Ek routine mita do. Sirf tab jab user saaf kahe.","parameters":{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}},
{"name":"add_event","description":"Calendar me event likho (Save user dabata hai). day_offset: 0 aaj, 1 kal, 2 parso.","parameters":{"type":"object","properties":{"title":{"type":"string"},"hour":{"type":"integer"},"minute":{"type":"integer"},"day_offset":{"type":"integer"},"duration_minutes":{"type":"integer"},"location":{"type":"string"}},"required":["title","hour"]}},
{"name":"tap_label","description":"Screen par jis button, icon ya text ka naam diya hai use dabao (jaise Search, Like, Follow, Message). Pehle read_screen se naam dekh sakti hai. Paise, order, delete jaise button nahi dabane.","parameters":{"type":"object","properties":{"label":{"type":"string"}},"required":["label"]}},
{"name":"type_text","description":"Jo text box chuna hua hai ya screen par dikh raha hai usme text likho. submit true ho to Enter ya Search bhi dabao. Password wale box me nahi.","parameters":{"type":"object","properties":{"text":{"type":"string"},"submit":{"type":"boolean"}},"required":["text"]}},
{"name":"tap_screen","description":"Screen par ek jagah tap karo. x_percent aur y_percent 0 se 100 (0,0 upar-baayen, 100,100 neeche-daayen). taps 2 ho to double tap (jaise like).","parameters":{"type":"object","properties":{"x_percent":{"type":"number"},"y_percent":{"type":"number"},"taps":{"type":"integer"}},"required":["x_percent","y_percent"]}},
{"name":"scroll_page","description":"Normal page ya list scroll karo (reels ke liye scroll tool use kar). down: neeche ka hissa dikhao, up: upar ka, left ya right: agla ya pichla page.","parameters":{"type":"object","properties":{"direction":{"type":"string","enum":["down","up","left","right"]}},"required":["direction"]}}
]}]"""

    private fun openAnyApp(name: String): String {
        val q = name.lowercase().trim()
        val mainI = Intent(Intent.ACTION_MAIN)
        mainI.addCategory(Intent.CATEGORY_LAUNCHER)
        val list = packageManager.queryIntentActivities(mainI, 0)
        for (ri in list) {
            val label = ri.loadLabel(packageManager).toString()
            val l = label.lowercase()
            if (q.isNotEmpty() && (l.contains(q) || q.contains(l))) {
                val i = packageManager.getLaunchIntentForPackage(ri.activityInfo.packageName)
                if (i == null) continue
                startActivity(i)
                return label + " khol diya."
            }
        }
        return name + " naam ka app nahi mila."
    }

    private fun execTool(name: String, a: JSONObject): String {
        if (fromDirect && (name == "send_sms" || name == "sms_draft" || name == "whatsapp_message" || name == "send_whatsapp" || name == "call_contact" || name == "clear_notes" || name == "delete_routine" || name == "lock_screen")) {
            return "Ye kaam seedha bolne par nahi hoga. Pehle Maya bolo, phir command do."
        }
        when (name) {
            "open_app" -> {
                val n = a.optString("name")
                return openApp("kholo " + n.lowercase()) ?: openAnyApp(n)
            }
            "open_reels" -> {
                val app = a.optString("app", "instagram")
                val sec = a.optInt("auto_scroll_seconds", 0)
                val extra = if (sec > 0) " auto scroll " + sec + " second" else ""
                return control("reels kholo " + app + extra) ?: "Reels nahi khule."
            }
            "scroll" -> {
                val prev = a.optString("direction") == "previous"
                return control(if (prev) "pichla reel" else "agla reel") ?: "Scroll nahi hua."
            }
            "stop_auto_scroll" -> return control("auto scroll band karo") ?: "Ho gaya."
            "call_contact" -> return call("call " + a.optString("name").lowercase())
            "whatsapp_message" -> {
                val n = a.optString("name")
                val msg = a.optString("message", "")
                val t = if (msg.isBlank()) n + " ko whatsapp kholo" else n + " ko whatsapp karo ki " + msg
                return whatsapp(t, t.lowercase()) ?: "WhatsApp ka command nahi chala."
            }
            "send_whatsapp" -> return whatsapp("send karo", "send karo") ?: "Send nahi hua."
            "set_alarm" -> {
                val h = a.optInt("hour", 0)
                val mi = a.optInt("minute", 0)
                return alarm("alarm " + h + ":" + String.format("%02d", mi))
            }
            "set_timer" -> return timer(a.optInt("seconds", 60).toString() + " second timer")
            "torch" -> return torch(if (a.optBoolean("on", true)) "torch on" else "torch off")
            "go_home" -> return control("home jao") ?: "Ho gaya."
            "go_back" -> return control("back jao") ?: "Ho gaya."
            "recent_apps" -> return control("recent apps") ?: "Ho gaya."
            "search_youtube" -> {
                val q = a.optString("query")
                val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)))
                i.setPackage("com.google.android.youtube")
                try {
                    startActivity(i)
                    return "YouTube par " + q + " search kar diya."
                } catch (e: Exception) {
                    return "YouTube nahi khul paaya: " + e.message
                }
            }
            "volume" -> {
                val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                val dir = a.optString("direction")
                val steps = a.optInt("steps", 3).coerceIn(1, 15)
                if (dir == "mute") {
                    am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.ADJUST_MUTE, android.media.AudioManager.FLAG_SHOW_UI)
                    return "Volume mute kar diya."
                }
                val d = if (dir == "down") android.media.AudioManager.ADJUST_LOWER else android.media.AudioManager.ADJUST_RAISE
                for (k in 0 until steps) {
                    val fl = if (k == steps - 1) android.media.AudioManager.FLAG_SHOW_UI else 0
                    am.adjustStreamVolume(android.media.AudioManager.STREAM_MUSIC, d, fl)
                }
                return if (dir == "down") "Volume kam kar diya." else "Volume badha diya."
            }
            "battery" -> {
                val bm = getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
                val lvl = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
                return "Battery " + lvl + " percent hai" + (if (bm.isCharging) ", charge ho rahi hai." else ".")
            }
            "sms_draft" -> {
                val n = a.optString("name")
                val msg = a.optString("message", "")
                if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.READ_CONTACTS), 10)
                    return "Contacts ki permission Allow karo, phir dobara bolo."
                }
                val num = contactNumber(n.lowercase()) ?: return "Is naam ka contact nahi mila: " + n
                val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + num))
                i.putExtra("sms_body", msg)
                try {
                    startActivity(i)
                    return n + " ke liye SMS likh diya. Bhejne ke liye Send khud dabao."
                } catch (e: Exception) {
                    return "SMS app nahi khula: " + e.message
                }
            }
            "navigate" -> {
                val place = a.optString("place")
                val i = Intent(Intent.ACTION_VIEW, Uri.parse("google.navigation:q=" + Uri.encode(place)))
                i.setPackage("com.google.android.apps.maps")
                try {
                    startActivity(i)
                    return place + " ka rasta Google Maps me khol diya."
                } catch (e: Exception) {
                    return "Google Maps nahi khul paaya: " + e.message
                }
            }
            "web_search" -> {
                val q = a.optString("query")
                val i = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q)))
                try {
                    startActivity(i)
                    return q + " search kar diya."
                } catch (e: Exception) {
                    return "Browser nahi khul paaya: " + e.message
                }
            }
            "screenshot" -> {
                val s = svc() ?: return needSvc()
                moveTaskToBack(true)
                later(900) { s.globalAct(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT) }
                return "Screenshot le rahi hoon."
            }
            "lock_screen" -> {
                val s = svc() ?: return needSvc()
                s.globalAct(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                return "Phone lock kar diya."
            }
            "notifications" -> {
                val s = svc() ?: return needSvc()
                moveTaskToBack(true)
                later(700) { s.globalAct(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS) }
                return "Notification panel khol diya."
            }
            "send_sms" -> {
                val n = a.optString("name")
                val msg = a.optString("message", "")
                if (msg.isBlank()) return "Message khaali hai, kya likhun?"
                val need = ArrayList<String>()
                if (checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
                    need.add(Manifest.permission.READ_CONTACTS)
                }
                if (checkSelfPermission(Manifest.permission.SEND_SMS) != PackageManager.PERMISSION_GRANTED) {
                    need.add(Manifest.permission.SEND_SMS)
                }
                if (need.isNotEmpty()) {
                    requestPermissions(need.toTypedArray(), 11)
                    return "Contacts aur SMS ki permission Allow karo, phir dobara bolo."
                }
                val num = contactNumber(n.lowercase()) ?: return "Is naam ka contact nahi mila: " + n
                try {
                    val sm = if (Build.VERSION.SDK_INT >= 31) getSystemService(android.telephony.SmsManager::class.java) else android.telephony.SmsManager.getDefault()
                    val parts = sm.divideMessage(msg)
                    sm.sendMultipartTextMessage(num, null, parts, null, null)
                    return n + " ko SMS bhej diya: " + msg
                } catch (e: Exception) {
                    return "SMS nahi gaya: " + e.message
                }
            }
            "brightness" -> {
                if (!Settings.System.canWrite(this)) {
                    try {
                        startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + packageName)))
                    } catch (e: Exception) {
                    }
                    return "Settings mein Maya ke aage Modify system settings ON karo, phir dobara bolo."
                }
                val cur = Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128)
                val dir = a.optString("direction", "")
                var target = if (a.has("percent")) a.optInt("percent") * 255 / 100 else cur
                if (dir == "up") target = cur + 51
                if (dir == "down") target = cur - 51
                target = target.coerceIn(5, 255)
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, target)
                return "Brightness " + (target * 100 / 255) + " percent kar di."
            }
            "music" -> {
                val act = a.optString("action", "pause")
                val code = when (act) {
                    "pause" -> android.view.KeyEvent.KEYCODE_MEDIA_PAUSE
                    "play" -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY
                    "next" -> android.view.KeyEvent.KEYCODE_MEDIA_NEXT
                    "previous" -> android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS
                    "stop" -> android.view.KeyEvent.KEYCODE_MEDIA_STOP
                    else -> android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                }
                val am = getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
                am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
                am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
                return when (act) {
                    "pause" -> "Gaana pause kar diya."
                    "play" -> "Gaana chala diya."
                    "next" -> "Agla gaana laga diya."
                    "previous" -> "Pichla gaana laga diya."
                    else -> "Music band kar diya."
                }
            }
            "play_song" -> {
                val q = a.optString("query")
                val i = Intent(android.provider.MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH)
                i.putExtra(android.app.SearchManager.QUERY, q)
                i.putExtra(android.provider.MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/*")
                try {
                    startActivity(i)
                    return q + " chalane ki koshish kar rahi hoon."
                } catch (e: Exception) {
                    val y = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.youtube.com/results?search_query=" + Uri.encode(q)))
                    y.setPackage("com.google.android.youtube")
                    try {
                        startActivity(y)
                        return "Music app nahi mila, YouTube par " + q + " search kar diya."
                    } catch (e2: Exception) {
                        return "Gaana nahi chal paaya: " + e2.message
                    }
                }
            }
            "change_voice" -> return changeVoice(a.optString("style", "reset"))
            "jarvis_mode" -> return setJarvis(a.optBoolean("on", true))
            "set_language" -> return setLang(when (a.optString("language")) { "hindi" -> "hi"; "english" -> "en"; else -> "hinglish" })
            "morning_brief" -> return morningBrief()
            "set_reminder" -> {
                val text = a.optString("text", "reminder")
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 13)
                    return "Notification ki permission Allow karo, phir dobara bolo."
                }
                val whenMs: Long
                val label: String
                if (a.optInt("in_minutes", 0) > 0) {
                    val mins = a.optInt("in_minutes", 1)
                    whenMs = System.currentTimeMillis() + mins * 60000L
                    label = "" + mins + " minute baad"
                } else {
                    val cal = java.util.Calendar.getInstance()
                    cal.set(java.util.Calendar.HOUR_OF_DAY, a.optInt("hour", 9).coerceIn(0, 23))
                    cal.set(java.util.Calendar.MINUTE, a.optInt("minute", 0).coerceIn(0, 59))
                    cal.set(java.util.Calendar.SECOND, 0)
                    cal.set(java.util.Calendar.MILLISECOND, 0)
                    cal.add(java.util.Calendar.DAY_OF_YEAR, a.optInt("day_offset", 0).coerceIn(0, 30))
                    if (cal.timeInMillis <= System.currentTimeMillis()) cal.add(java.util.Calendar.DAY_OF_YEAR, 1)
                    whenMs = cal.timeInMillis
                    label = java.text.SimpleDateFormat("EEE hh:mm a", Locale.getDefault()).format(java.util.Date(whenMs))
                }
                val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
                val cnt = prefs.getInt("rem_n", 0) + 1
                prefs.edit().putInt("rem_n", cnt).apply()
                ReminderReceiver.schedule(this, 1000 + (cnt % 5000), whenMs, "reminder", text)
                return label + " yaad dilaungi: " + text
            }
            "save_note" -> {
                val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
                val arr = try { JSONArray(prefs.getString("notes", "[]")) } catch (e: Exception) { JSONArray() }
                arr.put(a.optString("text"))
                prefs.edit().putString("notes", arr.toString()).apply()
                return "Note save kar liya. Ab " + arr.length() + " notes hain."
            }
            "read_notes" -> {
                val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
                val arr = try { JSONArray(prefs.getString("notes", "[]")) } catch (e: Exception) { JSONArray() }
                if (arr.length() == 0) return "Abhi koi note nahi hai."
                val sb = StringBuilder()
                val from = if (arr.length() > 10) arr.length() - 10 else 0
                for (i in from until arr.length()) {
                    sb.append(i + 1).append(". ").append(arr.getString(i)).append("  ")
                }
                return sb.toString()
            }
            "clear_notes" -> {
                getSharedPreferences("maya", Context.MODE_PRIVATE).edit().remove("notes").apply()
                return "Saare notes mita diye."
            }
            "message_alerts" -> {
                val act = a.optString("action", "recent")
                val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
                val enabled = (Settings.Secure.getString(contentResolver, "enabled_notification_listeners") ?: "").contains(packageName)
                if (act == "recent") {
                    if (!enabled) {
                        try {
                            startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        } catch (e: Exception) {
                        }
                        return "Settings me Maya ke aage Notification access ON karo, phir dobara bolo."
                    }
                    val list = synchronized(MayaNotifService.recent) { ArrayList(MayaNotifService.recent) }
                    if (list.isEmpty()) return "Abhi koi naya message nahi mila."
                    return list.take(5).joinToString("; ")
                }
                prefs.edit().putBoolean("msg_alerts", act == "on").apply()
                if (act == "on" && !enabled) {
                    try {
                        startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    } catch (e: Exception) {
                    }
                    return "Settings me Maya ke aage Notification access ON karo. Uske baad naye message bolkar bataungi."
                }
                return if (act == "on") "Ab naye message bolkar bataungi." else "Message bolna band kar diya."
            }
            "daily_brief" -> {
                val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
                if (!a.optBoolean("on", true)) {
                    ReminderReceiver.cancel(this, 7)
                    prefs.edit().putBoolean("brief_on", false).apply()
                    return "Roz ka brief band kar diya."
                }
                if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 14)
                    return "Notification ki permission Allow karo, phir dobara bolo."
                }
                val h = a.optInt("hour", 7).coerceIn(0, 23)
                val mi = a.optInt("minute", 0).coerceIn(0, 59)
                prefs.edit().putBoolean("brief_on", true).putInt("brief_h", h).putInt("brief_m", mi).apply()
                ReminderReceiver.schedule(this, 7, ReminderReceiver.nextBriefTime(h, mi), "brief", "")
                return "Roz " + String.format("%02d:%02d", h, mi) + " baje brief bataungi."
            }
            "open_camera" -> {
                val mode = a.optString("mode", "photo")
                val act = if (mode == "video") android.provider.MediaStore.INTENT_ACTION_VIDEO_CAMERA else android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA
                val i = Intent(act)
                if (mode == "selfie") {
                    i.putExtra("android.intent.extras.CAMERA_FACING", 1)
                    i.putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
                }
                try {
                    startActivity(i)
                    return if (mode == "selfie") "Selfie camera khol diya." else "Camera khol diya."
                } catch (e: Exception) {
                    return "Camera nahi khul paaya: " + e.message
                }
            }
            "listen_mode" -> {
                val d = a.optString("mode") == "direct"
                getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putBoolean("direct_mode", d).apply()
                return if (d) "Ab seedha bologe tab bhi sunungi. Aas-paas ki baat ya TV bhi sunai de sakti hai. Call aur message ke liye Maya bolna padega." else "Ab sirf Maya bolne par sunungi."
            }
            "remember" -> {
                val fact = a.optString("fact").trim()
                if (fact.isEmpty()) return "Kya yaad rakhun?"
                val f = loadFacts()
                for (i in 0 until f.length()) {
                    if (f.getString(i).equals(fact, true)) return "Ye pehle se yaad hai."
                }
                if (f.length() >= 30) f.remove(0)
                f.put(fact)
                getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putString("facts", f.toString()).apply()
                return "Yaad rakh liya: " + fact
            }
            "recall" -> {
                val f = loadFacts()
                if (f.length() == 0) return "Abhi tak mujhe tumhare baare me kuch khaas yaad nahi hai."
                val sb = StringBuilder()
                for (i in 0 until f.length()) {
                    sb.append(i + 1).append(". ").append(f.getString(i)).append("  ")
                }
                return sb.toString()
            }
            "forget" -> {
                val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
                if (a.optBoolean("all", false)) {
                    prefs.edit().remove("facts").apply()
                    return "Sab bhula diya."
                }
                val kw = a.optString("fact").trim().lowercase()
                if (kw.isEmpty()) return "Kya bhulaun?"
                val f = loadFacts()
                val keep = JSONArray()
                var removed = 0
                for (i in 0 until f.length()) {
                    val v = f.getString(i)
                    if (v.lowercase().contains(kw)) {
                        removed++
                    } else {
                        keep.put(v)
                    }
                }
                prefs.edit().putString("facts", keep.toString()).apply()
                return if (removed > 0) "Bhula diya." else "Aisi koi baat yaad nahi thi."
            }
            "set_style" -> {
                val st = a.optString("style", "dost")
                getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putString("style", st).apply()
                return when (st) {
                    "formal" -> "Theek hai, ab seedhe aur formal andaaz me baat karungi."
                    "mazaakiya" -> "Theek hai, ab thoda mazaak ke saath baat karungi."
                    else -> "Theek hai, ab dost jaisi baat karungi."
                }
            }
            "change_name" -> {
                val nm = a.optString("name").trim()
                if (nm.isEmpty() || nm.length > 20) return "Naam chhota aur saaf batao."
                val first = nm.split(" ")[0].lowercase()
                getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putString("name", nm).putString("wake_name", first).apply()
                return "Theek hai, ab mera naam " + nm + " hai. Mujhe " + nm + " bolke bulao. Maya bolna bhi chalega."
            }
            "settings_panel" -> {
                val w = a.optString("page", "main")
                val act = when (w) {
                    "wifi" -> Settings.ACTION_WIFI_SETTINGS
                    "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
                    "mobile_data" -> Settings.ACTION_WIRELESS_SETTINGS
                    "airplane" -> Settings.ACTION_AIRPLANE_MODE_SETTINGS
                    "hotspot" -> "android.settings.TETHER_SETTINGS"
                    "display" -> Settings.ACTION_DISPLAY_SETTINGS
                    "sound" -> Settings.ACTION_SOUND_SETTINGS
                    "battery" -> Settings.ACTION_BATTERY_SAVER_SETTINGS
                    "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
                    "apps" -> Settings.ACTION_APPLICATION_SETTINGS
                    "accessibility" -> Settings.ACTION_ACCESSIBILITY_SETTINGS
                    else -> Settings.ACTION_SETTINGS
                }
                try {
                    startActivity(Intent(act))
                    return w + " settings khol di. Chalu ya band aap khud kar lo."
                } catch (e: Exception) {
                    return "Settings nahi khul paayi: " + e.message
                }
            }
            "copy_text" -> {
                val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                cm.setPrimaryClip(android.content.ClipData.newPlainText("maya", a.optString("text")))
                return "Copy kar diya."
            }
            "open_website" -> {
                var u = a.optString("url").trim()
                if (u.isEmpty()) return "Kaunsi website kholni hai?"
                if (!u.startsWith("http")) u = "https://" + u
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                    return u + " khol diya."
                } catch (e: Exception) {
                    return "Website nahi khul paayi: " + e.message
                }
            }
            "coin_dice" -> {
                val kind = a.optString("kind", "coin")
                val r = java.util.Random()
                return when (kind) {
                    "dice" -> "Pasa: " + (r.nextInt(6) + 1)
                    "number" -> {
                        val mx = a.optInt("max", 100).coerceAtLeast(1)
                        "Number: " + (r.nextInt(mx) + 1)
                    }
                    else -> if (r.nextBoolean()) "Sikka: chhaap (heads)" else "Sikka: patt (tails)"
                }
            }
            "save_routine" -> {
                val nm = a.optString("name").trim().lowercase()
                val steps = a.optString("steps").trim()
                if (nm.isEmpty() || steps.isEmpty()) return "Routine ka naam aur steps batao."
                val r = loadRoutines()
                r.put(nm, steps)
                getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putString("routines", r.toString()).apply()
                return "Routine " + nm + " save ho gaya: " + steps
            }
            "run_routine" -> {
                val nm = a.optString("name").trim().lowercase()
                val r = loadRoutines()
                var found: String? = null
                val ks = r.keys()
                while (ks.hasNext()) {
                    val k0 = ks.next()
                    if (k0 == nm || k0.contains(nm) || nm.contains(k0)) {
                        found = k0
                        break
                    }
                }
                if (found == null) return "Is naam ka routine nahi mila."
                return "Routine " + found + " ke steps: " + r.getString(found) + ". Ab ye saare kaam tool se ek ek karke kar."
            }
            "list_routines" -> {
                val r = loadRoutines()
                if (r.length() == 0) return "Abhi koi routine save nahi hai."
                val names = ArrayList<String>()
                val ks = r.keys()
                while (ks.hasNext()) names.add(ks.next())
                return "Routines: " + names.joinToString(", ")
            }
            "delete_routine" -> {
                val nm = a.optString("name").trim().lowercase()
                val r = loadRoutines()
                if (!r.has(nm)) return "Is naam ka routine nahi mila."
                r.remove(nm)
                getSharedPreferences("maya", Context.MODE_PRIVATE).edit().putString("routines", r.toString()).apply()
                return "Routine " + nm + " mita diya."
            }
            "add_event" -> {
                val cal = java.util.Calendar.getInstance()
                cal.set(java.util.Calendar.HOUR_OF_DAY, a.optInt("hour", 9).coerceIn(0, 23))
                cal.set(java.util.Calendar.MINUTE, a.optInt("minute", 0).coerceIn(0, 59))
                cal.set(java.util.Calendar.SECOND, 0)
                cal.set(java.util.Calendar.MILLISECOND, 0)
                cal.add(java.util.Calendar.DAY_OF_YEAR, a.optInt("day_offset", 0).coerceIn(0, 365))
                val start = cal.timeInMillis
                val end = start + a.optInt("duration_minutes", 60).coerceIn(5, 1440) * 60000L
                val i = Intent(Intent.ACTION_INSERT, android.provider.CalendarContract.Events.CONTENT_URI)
                i.putExtra(android.provider.CalendarContract.Events.TITLE, a.optString("title", "Event"))
                val loc = a.optString("location", "")
                if (loc.isNotEmpty()) i.putExtra(android.provider.CalendarContract.Events.EVENT_LOCATION, loc)
                i.putExtra(android.provider.CalendarContract.EXTRA_EVENT_BEGIN_TIME, start)
                i.putExtra(android.provider.CalendarContract.EXTRA_EVENT_END_TIME, end)
                try {
                    startActivity(i)
                    return "Calendar me event likh diya. Save aap dabao."
                } catch (e: Exception) {
                    return "Calendar nahi khula: " + e.message
                }
            }
        }
        return "Ye kaam Maya ke paas nahi hai: " + name
    }

    private fun runTool(name: String, a: JSONObject): String {
        if (name == "tap_label" || name == "type_text" || name == "tap_screen" || name == "scroll_page") return uiAction(name, a)
        if (name == "weather") return weatherFor(a.optString("city", ""))
        if (name == "read_screen") {
            val sv = svc() ?: return "Accessibility ON karo, tabhi screen padh paungi."
            runOnUiThread { moveTaskToBack(true) }
            Thread.sleep(1300)
            return "Screen ka text: " + sv.screenText()
        }
        var res = "ok"
        val latch = java.util.concurrent.CountDownLatch(1)
        runOnUiThread {
            try {
                res = execTool(name, a)
            } catch (e: Exception) {
                res = "error: " + e.message
            }
            latch.countDown()
        }
        latch.await(10, java.util.concurrent.TimeUnit.SECONDS)
        return res
    }

    private fun trimHistory() {
        while (history.length() > 30) history.remove(0)
        while (history.length() > 0) {
            val f = history.getJSONObject(0)
            val p = f.optJSONArray("parts")
            val ok = f.optString("role") == "user" && p != null && p.length() > 0 && p.getJSONObject(0).has("text")
            if (ok) break
            history.remove(0)
        }
    }

    private fun agent(text: String, key: String): String {
        trimHistory()
        val n0 = history.length()
        history.put(JSONObject().put("role", "user")
            .put("parts", JSONArray().put(JSONObject().put("text", text))))
        try {
            val now = java.text.SimpleDateFormat("dd MMM yyyy, HH:mm", Locale.getDefault()).format(java.util.Date())
            val sys = "Tu Maya hai, Jarvis jaisa phone assistant. User Hinglish ya Hindi me baat karta hai, kabhi galat spelling ya adhoora vaakya bhi hota hai, to uska matlab samajh. " +
                "Jawab chhote, saaf aur Hinglish me de, markdown ya emoji mat use kar kyunki jawab bola jayega. " +
                "Phone ka kaam ho to tool use kar, phir ek line me bata ki kya hua. Tool ka result jo bataye wahi bol. " +
                "Message bhejne ko kahe to whatsapp_message use kar, wo sirf likhta hai. send_whatsapp tabhi jab user bhejne ko bole. " +
                "Agar koi kaam kisi tool se nahi ho sakta to saaf bol ki ye abhi nahi ho sakta. Kabhi mat bol ki kaam ho gaya jab tak tool ne na kiya ho. " +
                "SMS bhejne ko kahe to send_sms use kar, par sirf tab jab naam aur message dono saaf hon, warna pehle user se pooch le. sms_draft sirf tab jab user kahe ki likh do ya khud bhejunga. " +
                "Agar user ka message [seedha] se shuru ho, to wo hamesha chalne wale mic se aaya hai: sirf tab kaam kar ya jawab de jab wo saaf Maya ke liye command ya sawal ho. Aas-paas ki baat, TV ya adhoori baat ho to sirf IGNORE likh aur kuch mat kar. " +
                "Agar user ek saath kai kaam bole (jaise torch band, volume mute aur alarm), to saare kaam ek ek karke tool se chala. Ek kaam ke baad ruk mat, jab tak sab kaam na ho jayein. Ek hi baar me kai tool call kar sakti hai. Jo kaam na ho paaye use saaf batao. " +
                "Kisi bhi app ko chalane ke liye: pehle read_screen se dekh ki screen par kya hai, phir tap_label (button ka naam jaisa screen par likha hai), type_text, scroll_page se ek ek step chal. Zaroorat ho to har step ke baad read_screen kar. Button na mile to saaf bol, andaaza mat laga. Paise, order, delete, password ya OTP wale kaam kabhi mat kar, user ko khud karne bol. " +
                "Abhi ka samay: " + now + routinesNote() + nameNote() + "." + jarvisNote() + personalityNote()
            for (step in 0 until 16) {
                val body = JSONObject()
                    .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", sys))))
                    .put("contents", history)
                    .put("tools", JSONArray(toolsJson))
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
                    return "ERR::" + code + " " + txt.take(150)
                }
                val content = JSONObject(txt).getJSONArray("candidates").getJSONObject(0).getJSONObject("content")
                history.put(content)
                val parts = content.optJSONArray("parts")
                val calls = ArrayList<JSONObject>()
                val sb = StringBuilder()
                if (parts != null) {
                    for (i in 0 until parts.length()) {
                        val p = parts.getJSONObject(i)
                        if (p.has("functionCall")) calls.add(p.getJSONObject("functionCall"))
                        else if (!p.optBoolean("thought", false)) sb.append(p.optString("text", ""))
                    }
                }
                if (calls.isEmpty()) {
                    val r = sb.toString().trim()
                    return if (r.isEmpty()) "Ho gaya." else r
                }
                val resp = JSONArray()
                for (fc in calls) {
                    val nm = fc.getString("name")
                    val args = fc.optJSONObject("args") ?: JSONObject()
                    val r = runTool(nm, args)
                    resp.put(JSONObject().put("functionResponse",
                        JSONObject().put("name", nm).put("response", JSONObject().put("result", r))))
                }
                history.put(JSONObject().put("role", "user").put("parts", resp))
            }
            return "Kaam lamba ho gaya, dobara bolo."
        } catch (e: Exception) {
            while (history.length() > n0) history.remove(history.length() - 1)
            return "ERR::" + e.message
        }
    }

    private fun jarvisNote(): String {
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        if (prefs.getBoolean("jarvis", false)) {
            return " Abhi Jarvis mode ON hai: hamesha chhote, formal English me jawab de, user ko sir bol, shaant aur thoda witty reh, Hinglish mat bol."
        }
        val l = prefs.getString("lang", "hinglish")
        if (l == "hi") {
            return " Abhi se hamesha shuddh Hindi me, Devanagari lipi me jawab de, jaise: ठीक है, यूट्यूब खोल दिया। Roman akshar me Hindi mat likh. Par tool ko naam, app ya contact hamesha Roman (English) akshar me bhej."
        }
        if (l == "en") return " Abhi se hamesha simple English me jawab de."
        return ""
    }

    private fun setLang(l: String): String {
        if (tts == null) return "Awaaz engine abhi ready nahi hai."
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        prefs.edit().putBoolean("jarvis", false).putString("lang", l).putFloat("tts_rate", 1.0f).putFloat("tts_pitch", 1.0f).putInt("tts_voice", 0).apply()
        applyVoice()
        speakReply = true
        return when (l) {
            "hi" -> "ठीक है, अब मैं हिंदी में बोलूंगी।"
            "en" -> "Okay, I will speak in English now."
            else -> "Theek hai, ab main Hinglish me bolungi."
        }
    }

    private fun voiceList(): List<android.speech.tts.Voice> {
        val all: List<android.speech.tts.Voice> = tts?.voices
            ?.filter { v -> v.locale.language == "hi" || (v.locale.language == "en" && v.locale.country == "IN") }
            ?.sortedBy { v -> v.name } ?: emptyList()
        val off = all.filter { v -> !v.isNetworkConnectionRequired }
        return if (off.isNotEmpty()) off else all
    }

    private fun pickJarvis(): android.speech.tts.Voice? {
        val gb: List<android.speech.tts.Voice> = tts?.voices
            ?.filter { v -> v.locale.language == "en" && v.locale.country == "GB" }
            ?.sortedBy { v -> v.name } ?: emptyList()
        if (gb.isEmpty()) return null
        val male = gb.filter { v -> v.name.contains("gbb") || v.name.contains("gbd") || v.name.contains("rjs") }
        val pool = if (male.isNotEmpty()) male else gb
        val off = pool.filter { v -> !v.isNetworkConnectionRequired }
        return if (off.isNotEmpty()) off[0] else pool[0]
    }

    private fun applyVoice() {
        val t = tts ?: return
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        t.setSpeechRate(prefs.getFloat("tts_rate", 1.0f))
        t.setPitch(prefs.getFloat("tts_pitch", 1.0f))
        if (prefs.getString("lang", "hinglish") == "hi") {
            val hv: List<android.speech.tts.Voice> = t.voices?.filter { v -> v.locale.language == "hi" }?.sortedBy { v -> v.name } ?: emptyList()
            val ho = hv.filter { v -> !v.isNetworkConnectionRequired }
            val hp = if (ho.isNotEmpty()) ho else hv
            if (hp.isNotEmpty()) {
                val hi = prefs.getInt("tts_voice", 0)
                t.setVoice(hp[hi % hp.size])
            } else {
                t.setLanguage(Locale("hi", "IN"))
            }
            return
        }
        if (prefs.getBoolean("jarvis", false)) {
            val jv = pickJarvis()
            if (jv != null) t.setVoice(jv) else t.setLanguage(Locale.UK)
            return
        }
        val list = voiceList()
        if (list.isNotEmpty()) {
            val idx = prefs.getInt("tts_voice", 0).coerceIn(0, list.size - 1)
            t.setVoice(list[idx])
        }
    }

    private fun setJarvis(on: Boolean): String {
        if (tts == null) return "Awaaz engine abhi ready nahi hai."
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        if (on) {
            prefs.edit().putBoolean("jarvis", true).putString("lang", "en").putFloat("tts_rate", 0.95f).putFloat("tts_pitch", 0.85f).apply()
        } else {
            prefs.edit().putBoolean("jarvis", false).putString("lang", "hinglish").putFloat("tts_rate", 1.0f).putFloat("tts_pitch", 1.0f).putInt("tts_voice", 0).apply()
        }
        applyVoice()
        speakReply = true
        if (on) {
            if (pickJarvis() != null) return "Jarvis mode on. At your service, sir."
            return "Jarvis mode on, par is phone me British awaaz nahi mili. Settings me Google text to speech se English UK awaaz download karo."
        }
        return "Jarvis mode band. Maya wapas aa gayi."
    }

    private fun changeVoice(style: String): String {
        if (tts == null) return "Awaaz engine abhi ready nahi hai."
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        val list = voiceList()
        var rate = prefs.getFloat("tts_rate", 1.0f)
        var pitch = prefs.getFloat("tts_pitch", 1.0f)
        var idx = prefs.getInt("tts_voice", 0)
        var msg = ""
        when (style) {
            "next_voice" -> {
                if (list.isEmpty()) {
                    msg = "Is phone me ek hi awaaz hai"
                } else {
                    idx = (idx + 1) % list.size
                    msg = "Awaaz " + (idx + 1) + " of " + list.size
                }
            }
            "previous_voice" -> {
                if (list.isEmpty()) {
                    msg = "Is phone me ek hi awaaz hai"
                } else {
                    idx = (idx - 1 + list.size) % list.size
                    msg = "Awaaz " + (idx + 1) + " of " + list.size
                }
            }
            "faster" -> {
                rate = (rate + 0.2f).coerceAtMost(2.0f)
                msg = "Awaaz tez kar di"
            }
            "slower" -> {
                rate = (rate - 0.2f).coerceAtLeast(0.5f)
                msg = "Awaaz dheemi kar di"
            }
            "higher_pitch" -> {
                pitch = (pitch + 0.2f).coerceAtMost(2.0f)
                msg = "Awaaz patli kar di"
            }
            "lower_pitch" -> {
                pitch = (pitch - 0.2f).coerceAtLeast(0.5f)
                msg = "Awaaz bhaari kar di"
            }
            "male_voice" -> {
                pitch = 0.75f
                msg = "Ladke jaisi awaaz laga di"
            }
            "female_voice" -> {
                pitch = 1.15f
                msg = "Ladki jaisi awaaz laga di"
            }
            else -> {
                rate = 1.0f
                pitch = 1.0f
                idx = 0
                msg = "Awaaz pehle jaisi kar di"
            }
        }
        prefs.edit().putFloat("tts_rate", rate).putFloat("tts_pitch", pitch).putInt("tts_voice", idx).apply()
        applyVoice()
        speakReply = true
        return msg + ". Ye meri nayi awaaz hai."
    }

    private fun morningBrief(): String {
        val sb = StringBuilder()
        val fmt = java.text.SimpleDateFormat("EEEE, dd MMMM yyyy, hh:mm a", Locale.getDefault())
        sb.append("Abhi: ").append(fmt.format(java.util.Date())).append(". ")
        val bm = getSystemService(Context.BATTERY_SERVICE) as android.os.BatteryManager
        val lvl = bm.getIntProperty(android.os.BatteryManager.BATTERY_PROPERTY_CAPACITY)
        sb.append("Battery: ").append(lvl).append(" percent")
        if (bm.isCharging) sb.append(" (charge ho rahi hai)")
        sb.append(". ")
        val am = getSystemService(Context.ALARM_SERVICE) as android.app.AlarmManager
        val nx = am.nextAlarmClock
        if (nx != null) {
            val af = java.text.SimpleDateFormat("EEEE hh:mm a", Locale.getDefault())
            sb.append("Agla alarm: ").append(af.format(java.util.Date(nx.triggerTime))).append(". ")
        } else {
            sb.append("Koi alarm set nahi hai. ")
        }
        if (checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED) {
            val cal = java.util.Calendar.getInstance()
            cal.set(java.util.Calendar.HOUR_OF_DAY, 0)
            cal.set(java.util.Calendar.MINUTE, 0)
            cal.set(java.util.Calendar.SECOND, 0)
            cal.set(java.util.Calendar.MILLISECOND, 0)
            val start = cal.timeInMillis
            val end = start + 24L * 60L * 60L * 1000L
            val b = android.provider.CalendarContract.Instances.CONTENT_URI.buildUpon()
            android.content.ContentUris.appendId(b, start)
            android.content.ContentUris.appendId(b, end)
            val c = contentResolver.query(
                b.build(),
                arrayOf(
                    android.provider.CalendarContract.Instances.TITLE,
                    android.provider.CalendarContract.Instances.BEGIN,
                    android.provider.CalendarContract.Instances.ALL_DAY
                ),
                null, null,
                android.provider.CalendarContract.Instances.BEGIN + " ASC"
            )
            var count = 0
            val tf = java.text.SimpleDateFormat("hh:mm a", Locale.getDefault())
            if (c != null) {
                c.use {
                    while (it.moveToNext() && count < 5) {
                        val title = it.getString(0) ?: "event"
                        val allDay = it.getInt(2) == 1
                        if (count == 0) sb.append("Aaj ke events: ")
                        sb.append(title)
                        if (!allDay) sb.append(" (").append(tf.format(java.util.Date(it.getLong(1)))).append(")")
                        sb.append("; ")
                        count++
                    }
                }
            }
            if (count == 0) sb.append("Aaj calendar me koi event nahi hai.")
        } else {
            requestPermissions(arrayOf(Manifest.permission.READ_CALENDAR), 12)
            sb.append("Calendar ki permission nahi mili. Allow karo to agli baar aaj ke events bhi bataungi.")
        }
        return sb.toString()
    }

    private fun loadFacts(): JSONArray {
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        return try {
            JSONArray(prefs.getString("facts", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }
    }

    private fun personalityNote(): String {
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        val sb = StringBuilder()
        sb.append(" Tu sirf command chalane wali nahi, user ki samajhdaar saathi bhi hai. ")
        sb.append("Jab user suggestion ya raay maange (kya khaun, kya dekhun, kya karun, kaisa laga), to apni khud ki ek saaf raay de aur wajah bata, 2 se 3 chhote vaakyo me. ")
        sb.append("Haan me haan mat milana: galat lage to vinamrata se seedhi baat bata, par chaploosi ya lecture mat de. ")
        sb.append("Samay ke hisaab se suggest kar, jaise raat ko aaram ya subah ka plan. Kaam hone ke baad kabhi kabhi, har baar nahi, ek chhota kaam ka suggestion de. ")
        sb.append("Seehat, paise ya kanoon ke bade faislon me sahi jaankari de aur zaroorat ho to expert se milne ko bol. ")
        sb.append("Jab user apni pasand, aadat ya zaroori baat bataye jo baad me kaam aaye, tab remember tool se chhota fact save kar. ")
        sb.append("Password, OTP, card ya bank ki jaankari kabhi save ya repeat mat kar.")
        if (!prefs.getBoolean("jarvis", false)) {
            val st = prefs.getString("style", "dost")
            if (st == "formal") {
                sb.append(" Andaaz: seedha aur formal.")
            } else if (st == "mazaakiya") {
                sb.append(" Andaaz: mazaakiya, halka majaak, par kaam ki baat pehle.")
            } else {
                sb.append(" Andaaz: dost jaisa, apnapan wala.")
            }
        }
        val f = loadFacts()
        if (f.length() > 0) {
            sb.append(" User ke baare me tu ye jaanti hai: ")
            for (i in 0 until f.length()) {
                sb.append(f.getString(i)).append("; ")
            }
            sb.append("Inhe suggestion dete waqt kaam me le, par baar baar dohra mat.")
        }
        return sb.toString()
    }

    private fun nameNote(): String {
        val n = getSharedPreferences("maya", Context.MODE_PRIVATE).getString("name", "Maya") ?: "Maya"
        return if (n == "Maya") "" else " Dhyan de: user ne tera naam badal kar " + n + " rakha hai. Khud ko hamesha " + n + " bol, Maya nahi."
    }

    private fun httpGet(u: String): String {
        val c = URL(u).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 15000
        return c.inputStream.bufferedReader().use { it.readText() }
    }

    private fun wmo(c: Int): String {
        return when (c) {
            0 -> "aasman saaf"
            1, 2, 3 -> "halke ya kuch badal"
            45, 48 -> "kohra"
            in 51..57 -> "halki phuhaar"
            in 61..67 -> "baarish"
            in 71..77 -> "barfbaari"
            in 80..82 -> "baarish ki bauchhar"
            in 95..99 -> "aandhi aur bijli ke saath baarish"
            else -> "mausam mila-jula"
        }
    }

    private fun weatherFor(city: String): String {
        if (city.isBlank()) return "Kis shehar ka mausam batana hai?"
        try {
            val g = JSONObject(httpGet("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + Uri.encode(city)))
            val res = g.optJSONArray("results") ?: return city + " naam ka shehar nahi mila."
            val r0 = res.getJSONObject(0)
            val lat = r0.getDouble("latitude")
            val lon = r0.getDouble("longitude")
            val label = r0.optString("name", city)
            val url = "https://api.open-meteo.com/v1/forecast?latitude=" + lat + "&longitude=" + lon +
                "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m" +
                "&daily=temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto&forecast_days=1"
            val w = JSONObject(httpGet(url))
            val cur = w.getJSONObject("current")
            val daily = w.getJSONObject("daily")
            return label + ": abhi " + cur.optDouble("temperature_2m") + " degree (mehsoos " + cur.optDouble("apparent_temperature") +
                "), " + wmo(cur.optInt("weather_code", -1)) + ", nami " + cur.optInt("relative_humidity_2m") +
                " percent, hawa " + cur.optDouble("wind_speed_10m") + " km/h. Aaj max " + daily.getJSONArray("temperature_2m_max").optDouble(0) +
                ", min " + daily.getJSONArray("temperature_2m_min").optDouble(0) +
                ", baarish ki sambhavna " + daily.getJSONArray("precipitation_probability_max").optInt(0) + " percent."
        } catch (e: Exception) {
            return "Mausam nahi mil paaya: " + e.message
        }
    }

    private fun loadRoutines(): JSONObject {
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
        return try {
            JSONObject(prefs.getString("routines", "{}"))
        } catch (e: Exception) {
            JSONObject()
        }
    }

    private fun routinesNote(): String {
        val r = loadRoutines()
        if (r.length() == 0) return ""
        val names = ArrayList<String>()
        val ks = r.keys()
        while (ks.hasNext()) names.add(ks.next())
        return " Saved routines: " + names.joinToString(", ") + ". Jab user inme se kisi ka naam bole, run_routine use kar aur uske steps tool se ek ek karke chala."
    }

    @Volatile
    private var inFront = false

    override fun onResume() {
        super.onResume()
        inFront = true
    }

    override fun onPause() {
        inFront = false
        super.onPause()
    }

    private fun toBackIfFront() {
        if (inFront) {
            runOnUiThread { moveTaskToBack(true) }
            Thread.sleep(1000)
        }
    }

    private val blockedWords = setOf("pay", "payment", "payments", "transfer", "buy", "purchase", "order",
        "delete", "erase", "uninstall", "reset", "checkout", "bhugtan", "kharido")

    private fun uiAction(name: String, a: JSONObject): String {
        if (fromDirect) return "Ye kaam seedha bolne par nahi hoga. Pehle Maya bolo, phir command do."
        val sv = svc() ?: return "Accessibility ON karo, tabhi ye kar paungi."
        toBackIfFront()
        if (sv.isPaymentApp()) return "Ye paise ya bank wali app lag rahi hai, yahan main kuch nahi dabaungi. Aap khud karo."
        var res = ""
        if (name == "tap_label") {
            val label = a.optString("label").trim()
            if (label.isEmpty()) return "Kaunsa button dabana hai?"
            val low = label.lowercase()
            val words = low.split(Regex("[^a-z]+")).filter { w -> w.isNotEmpty() }
            if (words.any { w -> blockedWords.contains(w) } || low.contains("send money") || low.contains("place order")) {
                return "Ye zaroori button hai (" + label + "), ise aap khud dabao."
            }
            res = if (sv.clickContains(low)) label + " dabaya." else label + " naam ka button screen par nahi mila."
        } else if (name == "type_text") {
            val t = a.optString("text")
            if (t.isEmpty()) return "Kya likhna hai?"
            res = sv.typeText(t, a.optBoolean("submit", false))
        } else if (name == "tap_screen") {
            sv.tapAt(a.optDouble("x_percent", 50.0), a.optDouble("y_percent", 50.0), a.optInt("taps", 1))
            res = "Tap kar diya."
        } else {
            sv.swipeDir(a.optString("direction", "down"))
            res = "Scroll kar diya."
        }
        Thread.sleep(800)
        return res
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
