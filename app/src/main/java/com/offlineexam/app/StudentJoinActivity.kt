package com.offlineexam.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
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
                showStatus(t("❌ That QR code isn't an Offline Exam code.", "❌ هذا الرمز ليس رمز امتحان."), true)
            } else {
                addrEt.setText(a)
                if (nameEt.text.toString().trim().length >= 2) join()
                else showStatus(t("Now type your full name and tap Join.", "اكتب الآن اسمك الكامل واضغط انضمام."), false)
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.init(this)
        title = t("Join exam", "الانضمام إلى الامتحان")
        val (scroll, col) = page()

        val steps = card()
        steps.add(label(t("Before you join", "قبل الانضمام"), 16f, C.TEXT, bold = true), 0)
        steps.add(
            label(
                t(
                    "1. Connect to your teacher's Wi-Fi (hotspot or classroom router).\n" +
                        "2. If your phone says \"No internet\", choose \"Stay connected\" / \"Keep Wi-Fi\".\n" +
                        "3. Turn off mobile data.\n" +
                        "4. When asked to pin the app, tap \"Got it\" / \"Pin\". The exam stays on screen until you submit.",
                    "1. اتصل بشبكة الواي فاي الخاصة بالمعلم (نقطة الاتصال أو راوتر الصف).\n" +
                        "2. إذا ظهر \"لا يوجد إنترنت\" اختر \"البقاء متصلًا\".\n" +
                        "3. أوقف بيانات الهاتف.\n" +
                        "4. عند طلب تثبيت التطبيق اضغط \"حسنًا\" / \"تثبيت\". يبقى الامتحان على الشاشة حتى التسليم."
                ),
                14f, C.GRAY
            ), 6
        )
        col.add(steps, 12)

        val form = card()
        form.add(label(t("Your full name", "اسمك الكامل"), 14f, C.GRAY, bold = true), 0)
        nameEt = field(prefs.getString("name", "") ?: "")
        nameEt.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS
        nameEt.setSingleLine()
        form.add(nameEt, 4)

        form.add(button(t("📷  Scan teacher's QR code", "📷  امسح رمز QR من هاتف المعلم")) { scan() }, 16)

        form.add(label(t("…or type the address shown on the teacher's phone", "…أو اكتب العنوان الظاهر على هاتف المعلم"), 14f, C.GRAY, bold = true), 16)
        addrEt = field(prefs.getString("addr", "") ?: "")
        addrEt.hint = t("e.g. 192.168.43.1:8080", "مثال: 192.168.43.1:8080")
        addrEt.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
        addrEt.setSingleLine()
        form.add(addrEt, 4)

        joinBtn = button(t("Join exam", "انضمام"), C.GREEN) { join() }
        form.add(joinBtn, 16)
        statusText = label("", 15f, C.GRAY)
        form.add(statusText, 10)
        col.add(form, 12)

        setContentView(scroll)
        Lang.apply(this)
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
        options.setPrompt(t("Point the camera at the QR code on the teacher's phone", "وجّه الكاميرا إلى رمز QR على هاتف المعلم"))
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

    private var readersOk = false

    private fun join() {
        if (joining) return
        // Apps that can read or translate the screen must be turned off before the exam.
        val readers = Readers.find(this).untrusted
        if (readers.isNotEmpty() && !readersOk) {
            AlertDialog.Builder(this)
                .setTitle(t("Turn these apps off first", "أوقف هذه التطبيقات أولًا"))
                .setMessage(t(
                    "These apps can read or translate the exam screen:\n\n• ${readers.joinToString("\n• ")}\n\n" +
                        "Open Settings → Accessibility and turn them off. If they are on during the exam, your teacher is alerted and your exam may be paused.",
                    "هذه التطبيقات تستطيع قراءة شاشة الامتحان أو ترجمتها:\n\n• ${readers.joinToString("\n• ")}\n\n" +
                        "افتح الإعدادات ← إمكانية الوصول وأوقفها. إذا بقيت مفعّلة أثناء الامتحان يصل تنبيه إلى المعلم وقد يتوقف امتحانك."
                ))
                .setPositiveButton(t("Open settings", "فتح الإعدادات")) { _, _ ->
                    try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) } catch (e: Exception) { }
                }
                .setNegativeButton(t("Join anyway", "انضم رغم ذلك")) { _, _ ->
                    readersOk = true
                    join()
                }
                .show()
            return
        }
        val name = nameEt.text.toString().trim().replace(Regex("\\s+"), " ")
        if (name.length < 2) {
            showStatus(t("❌ Type your full name first.", "❌ اكتب اسمك الكامل أولًا."), true)
            return
        }
        val addr = Net.normalizeAddress(addrEt.text.toString())
        if (addr == null) {
            showStatus(t("❌ Scan the QR code, or type the address shown on the teacher's phone.", "❌ امسح رمز QR أو اكتب العنوان الظاهر على هاتف المعلم."), true)
            return
        }
        prefs.edit().putString("name", name).putString("addr", addr).apply()
        joining = true
        joinBtn.isEnabled = false
        joinBtn.alpha = 0.5f
        showStatus(t("Connecting to the teacher…", "جارٍ الاتصال بالمعلم…"), false)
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
                        if (!onWifi) t("❌ You're not connected to Wi-Fi. Connect to the teacher's hotspot or the classroom router, then try again.",
                            "❌ لست متصلًا بالواي فاي. اتصل بنقطة اتصال المعلم أو راوتر الصف ثم حاول مجددًا.")
                        else t("❌ Can't reach the teacher's phone at $addr.\nCheck you joined the right Wi-Fi and the teacher has opened the session.",
                            "❌ تعذّر الوصول إلى هاتف المعلم على $addr.\nتأكد من الاتصال بالشبكة الصحيحة وأن المعلم فتح الجلسة.") +
                            (if (failure != null) "\n($failure)" else ""),
                        true
                    )
                    !r.optBoolean("ok") -> showStatus("❌ " + r.optString("error", t("Could not join", "تعذّر الانضمام")), true)
                    else -> {
                        // If the student never picked a language, follow the exam's language.
                        if (!Lang.chosen(this)) Lang.set(this, r.optString("lang") == "ar", remember = false)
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
