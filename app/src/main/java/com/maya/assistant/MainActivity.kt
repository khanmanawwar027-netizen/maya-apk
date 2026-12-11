package com.maya.assistant

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Bundle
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
import kotlin.concurrent.thread

class MainActivity : Activity() {
    private lateinit var out: TextView
    private lateinit var scroll: ScrollView
    private lateinit var key: EditText
    private lateinit var input: EditText
    private val history = JSONArray()
    private val model = "gemini-3.5-flash-lite"
    private val apps = mapOf(
        "instagram" to "com.instagram.android",
        "whatsapp" to "com.whatsapp",
        "youtube" to "com.google.android.youtube",
        "chrome" to "com.android.chrome"
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val prefs = getSharedPreferences("maya", Context.MODE_PRIVATE)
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
        input.hint = "Maya se kuch likho"
        val btn = Button(this)
        btn.text = "Send"
        row.addView(input, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(btn)
        root.addView(title)
        root.addView(key)
        root.addView(scroll, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(row)
        setContentView(root)
        say("Maya: Namaste! Upar API key daalo, phir 'youtube kholo' ya koi sawal likho.")
        btn.setOnClickListener { send(prefs) }
    }

    private fun say(s: String) {
        out.append(s + "\n\n")
        scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
    }

    private fun send(prefs: SharedPreferences) {
        val t = input.text.toString().trim()
        if (t.isEmpty()) return
        val k = key.text.toString().trim()
        prefs.edit().putString("key", k).apply()
        input.setText("")
        say("Tum: " + t)
        val opened = openApp(t)
        if (opened != null) {
            say("Maya: " + opened)
            return
        }
        if (k.isEmpty()) {
            say("Maya: Pehle upar API key daalo.")
            return
        }
        thread {
            val r = ask(t, k)
            runOnUiThread { say("Maya: " + r) }
        }
    }

    private fun openApp(text: String): String? {
        val low = text.lowercase()
        if (!(low.contains("kholo") || low.contains("open"))) return null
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
            val sys = "Tu Maya hai, Jarvis jaisa phone assistant. Hinglish me chhote, saaf jawab de. Markdown ya emoji mat use kar."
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
