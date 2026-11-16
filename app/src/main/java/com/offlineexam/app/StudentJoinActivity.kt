package com.offlineexam.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import org.json.JSONObject
import java.util.UUID
import kotlin.concurrent.thread

class StudentJoinActivity : AppCompatActivity() {
    private lateinit var nameEt: EditText
    private lateinit var addrEt: EditText
    private lateinit var statusText: TextView
    private lateinit var joinBtn: Button
    private var joining = false
    private val prefs by lazy { getSharedPreferences("student", MODE_PRIVATE) }

    private val scanLauncher = registerForActivityResult(ScanContract()) { result ->
        val contents = result.contents
        if (contents != null) {
            val a = Net.normalizeAddress(contents)
            if (a == null) {
                showStatus("❌ That QR code isn't an Offline Exam code.", true)
            } else {
                addrEt.setText(a)
                if (nameEt.text.toString().trim().length >= 2) join()
                else showStatus("Now type your full name and tap Join.", false)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Join exam"
        val (scroll, col) = page()

        val steps = card()
        steps.add(label("Before you join", 16f, C.TEXT, bold = true), 0)
        steps.add(
            label(
                "1. Connect to your teacher's Wi-Fi (hotspot or classroom router).\n" +
                    "2. If your phone says \"No internet\", choose \"Stay connected\" / \"Keep Wi-Fi\".\n" +
                    "3. Turn off mobile data.\n" +
                    "4. When asked to pin the app, tap \"Got it\" / \"Pin\". The exam stays on screen until you submit.",
                14f, C.GRAY
            ), 6
        )
        col.add(steps, 12)

        val form = card()
        form.add(label("Your full name", 14f, C.GRAY, bold = true), 0)
        nameEt = field(prefs.getString("name", "") ?: "")
        nameEt.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        nameEt.setSingleLine()
        form.add(nameEt, 4)

        form.add(button("📷  Scan teacher's QR code") { scan() }, 16)

        form.add(label("…or type the address shown on the teacher's phone", 14f, C.GRAY, bold = true), 16)
        addrEt = field(prefs.getString("addr", "") ?: "")
        addrEt.hint = "e.g. 192.168.43.1:8080"
        addrEt.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        addrEt.setSingleLine()
        form.add(addrEt, 4)

        joinBtn = button("Join exam", C.GREEN) { join() }
        form.add(joinBtn, 16)
        statusText = label("", 15f, C.GRAY)
        form.add(statusText, 10)
        col.add(form, 12)

        setContentView(scroll)
    }

    private fun field(text: String): EditText {
        val e = EditText(this)
        e.setText(text)
        e.textSize = 17f
        e.setTextColor(C.TEXT)
        e.background = rounded(Color.WHITE, 8, C.LINE)
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
        return e
    }

    private fun scan() {
        val options = ScanOptions()
        options.setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        options.setPrompt("Point the camera at the QR code on the teacher's phone")
        options.setBeepEnabled(false)
        options.setOrientationLocked(false)
        scanLauncher.launch(options)
    }

    private fun showStatus(s: String, error: Boolean) {
        statusText.setTextColor(if (error) C.RED else C.GRAY)
        statusText.text = s
    }

    private fun deviceKey(): String {
        val saved = prefs.getString("device", null)
        if (saved != null) return saved
        val k = UUID.randomUUID().toString()
        prefs.edit().putString("device", k).apply()
        return k
    }

    private fun join() {
        if (joining) return
        val name = nameEt.text.toString().trim().replace(Regex("\\s+"), " ")
        if (name.length < 2) {
            showStatus("❌ Type your full name first.", true)
            return
        }
        val addr = Net.normalizeAddress(addrEt.text.toString())
        if (addr == null) {
            showStatus("❌ Scan the QR code, or type the address shown on the teacher's phone.", true)
            return
        }
        prefs.edit().putString("name", name).putString("addr", addr).apply()
        joining = true
        joinBtn.isEnabled = false
        joinBtn.alpha = 0.5f
        showStatus("Connecting to the teacher…", false)
        val device = deviceKey()

        thread {
            val onWifi = Net.bindToWifi(applicationContext)
            var result: JSONObject? = null
            var failure: String? = null
            try {
                result = Net.post(addr, "/join", JSONObject().put("name", name).put("device", device), 6000)
            } catch (e: Exception) {
                failure = e.message
            }
            runOnUiThread {
                joining = false
                joinBtn.isEnabled = true
                joinBtn.alpha = 1f
                val r = result
                when {
                    r == null -> showStatus(
                        if (!onWifi) "❌ You're not connected to Wi-Fi. Connect to the teacher's hotspot or the classroom router, then try again."
                        else "❌ Can't reach the teacher's phone at $addr.\nCheck you joined the right Wi-Fi and the teacher has opened the session." +
                            (if (failure != null) "\n($failure)" else ""),
                        true
                    )
                    !r.optBoolean("ok") -> showStatus("❌ " + r.optString("error", "Could not join"), true)
                    else -> {
                        val i = Intent(this, StudentExamActivity::class.java)
                        i.putExtra("addr", addr)
                        i.putExtra("id", r.optString("id"))
                        i.putExtra("name", name)
                        i.putExtra("title", r.optString("title"))
                        startActivity(i)
                        finish()
                    }
                }
            }
        }
    }
}
