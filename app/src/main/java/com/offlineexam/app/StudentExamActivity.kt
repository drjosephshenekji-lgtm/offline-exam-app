package com.offlineexam.app

import android.app.Activity
import android.app.ActivityManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.IntentFilter
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/**
 * The exam screen on the student's phone.
 *
 * Protection:
 *  - FLAG_SECURE: screenshots / screen recording / Circle to Search / Gemini "ask about screen" see a black screen
 *  - Screen pinning (startLockTask): the student can't switch apps without unpinning (unpinning is reported)
 *  - Floating apps are hidden (Android 12+); on older phones they are detected and block the exam until closed
 *  - Screen-reading / translating apps (accessibility services) are reported, and the questions are hidden from them
 *  - Charging pop-ups, low-battery warnings and the phone switching off are NOT counted as cheating
 *  - Text can't be selected or copied
 *
 * Detection (reported live to the teacher):
 *  - leaving the app, screen covered (Gemini, notifications, pop-ups), screenshot attempts (Android 14+),
 *    unpinning, split screen, screen-reading apps, closing and rejoining
 */
class StudentExamActivity : AppCompatActivity() {
    private lateinit var addr: String
    private lateinit var sid: String
    private lateinit var studentName: String

    private val ui = Handler(Looper.getMainLooper())
    private val wakeQueue = LinkedBlockingQueue<Int>()
    @Volatile private var syncRunning = true
    @Volatile private var submitRequested = false
    private val pendingLock = Any()
    private val pendingAnswers = LinkedHashMap<Int, Int>()
    private val pendingTexts = LinkedHashMap<Int, String>()
    private val pendingEvents = ArrayList<JSONObject>()
    private var failCount = 0

    // exam state (UI thread)
    private var state = ""
    private var terminal = false
    private var endElapsed = 0L
    private var examLoaded = false
    private var loadingExam = false
    private var totalQuestions = 0
    private val chosen = HashMap<Int, Int>()
    private val typed = HashMap<Int, String>()            // written answers (non-blank)
    private val writtenFields = ArrayList<EditText>()
    private var locked = false
    private val textWake = Runnable { wakeQueue.offer(1) }
    private var lastOk = SystemClock.elapsedRealtime()
    private var mode = ""

    // monitoring (UI thread)
    private var monitoring = false
    private var pinAsked = false
    private var graceUntil = 0L
    private var focusLostAt = 0L
    private var leftAt = 0L
    private var dialogOpen = false
    private var wasPinned = false
    private var splitReported = false
    private var captureCallback: Any? = null
    private var coverReported = false
    private var focusSystem = false

    // battery / charger (system pop-ups that are not cheating)
    private var powerReceiver: BroadcastReceiver? = null
    @Volatile private var batteryLevel = -1
    @Volatile private var charging = false
    private var systemEventAt = 0L
    private var shuttingDown = false

    // floating apps and screen readers
    private var lastOverlayReport = 0L
    private var warnText = ""
    private var readerShield = false
    private var readersSeen = HashSet<String>()
    private var lastReaderCheck = 0L

    // views
    private lateinit var timerText: TextView
    private lateinit var progressText: TextView
    private lateinit var banner: TextView
    private lateinit var content: LinearLayout
    private lateinit var scroll: ScrollView
    private lateinit var overlay: LinearLayout
    private lateinit var warnBar: TextView
    private var submitButton: Button? = null

    private val ticker = object : Runnable {
        override fun run() {
            tick()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        addr = intent.getStringExtra("addr") ?: ""
        sid = intent.getStringExtra("id") ?: ""
        studentName = intent.getStringExtra("name") ?: ""
        if (addr.isEmpty() || sid.isEmpty()) {
            finish()
            return
        }
        Lang.init(this)
        val examTitle = intent.getStringExtra("title")
        title = if (examTitle.isNullOrBlank()) t("Exam", "الامتحان") else examTitle

        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE or WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= 31) {
            try { window.setHideOverlayWindows(true) } catch (e: Exception) { }
        }
        buildLayout()
        registerPower()

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (terminal) finish() else toast(t("You can't leave until you submit the exam.", "لا يمكنك الخروج قبل تسليم الامتحان."))
            }
        })

        showMessage("connecting", t("Connecting…", "جارٍ الاتصال…"), t("Talking to your teacher's phone.", "جارٍ التواصل مع هاتف المعلم."))
        thread(name = "exam-sync") { syncLoop() }
        ui.post(ticker)
    }

    override fun onDestroy() {
        try { powerReceiver?.let { unregisterReceiver(it) } } catch (e: Exception) { }
        powerReceiver = null
        syncRunning = false
        wakeQueue.offer(1)
        ui.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ------------------------------------------------------------------ layout

    private fun buildLayout() {
        val root = FrameLayout(this)
        val main = column()
        main.setBackgroundColor(C.BG)

        val top = LinearLayout(this)
        top.orientation = LinearLayout.HORIZONTAL
        top.gravity = Gravity.CENTER_VERTICAL
        top.setBackgroundColor(Color.WHITE)
        top.setPadding(dp(16), dp(10), dp(16), dp(10))
        val who = column()
        who.addView(label(studentName, 16f, C.TEXT, bold = true))
        progressText = label("", 13f, C.GRAY)
        who.addView(progressText)
        top.addView(who, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        timerText = label("", 24f, C.PRIMARY, bold = true)
        top.addView(timerText)
        main.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        banner = label(
            t(
                "⚠ Lost connection to the teacher. Stay in this app — your answers are kept and will be sent automatically.",
                "⚠ انقطع الاتصال بالمعلم. ابقَ في التطبيق — إجاباتك محفوظة وستُرسل تلقائيًا."
            ),
            14f, Color.WHITE
        )
        banner.setBackgroundColor(C.ORANGE)
        banner.setPadding(dp(16), dp(8), dp(16), dp(8))
        banner.visibility = View.GONE
        main.addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        warnBar = label("", 14f, Color.WHITE, bold = true)
        warnBar.setBackgroundColor(C.RED)
        warnBar.setPadding(dp(16), dp(10), dp(16), dp(10))
        warnBar.visibility = View.GONE
        main.addView(warnBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        scroll = ScrollView(this)
        content = column()
        content.setPadding(dp(14), dp(4), dp(14), dp(48))
        scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        main.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(main, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        // Android 14+: only real accessibility tools (TalkBack…) may read the exam, not translator / helper apps.
        if (Build.VERSION.SDK_INT >= 34) {
            try { root.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES) } catch (e: Exception) { }
        }

        overlay = column()
        overlay.gravity = Gravity.CENTER
        overlay.setBackgroundColor(Color.parseColor("#F7FFFFFF"))
        overlay.setPadding(dp(32), dp(32), dp(32), dp(32))
        overlay.isClickable = true
        overlay.isFocusable = true
        val icon = label("⏸", 60f, C.RED)
        icon.gravity = Gravity.CENTER
        overlay.add(icon, 0)
        val h = label(t("Your exam is paused", "امتحانك موقوف"), 24f, C.RED, bold = true)
        h.gravity = Gravity.CENTER
        overlay.add(h, 8)
        val b = label(
            t(
                "Your teacher was alerted that you left the exam, covered it or tried to take a screenshot.\n\n" +
                    "Raise your hand. Only your teacher can unlock your exam.",
                "وصل تنبيه إلى المعلم بأنك خرجت من الامتحان أو غطّيته أو حاولت التقاط صورة للشاشة.\n\n" +
                    "ارفع يدك. المعلم وحده يستطيع فتح امتحانك."
            ),
            16f, C.TEXT
        )
        b.gravity = Gravity.CENTER
        overlay.add(b, 12)
        overlay.visibility = View.GONE
        root.addView(overlay, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))

        if (Build.VERSION.SDK_INT >= 34) {
            // Only real accessibility tools (e.g. TalkBack) may read the screen; translator/"helper" apps can't.
            try { root.setAccessibilityDataSensitive(View.ACCESSIBILITY_DATA_SENSITIVE_YES) } catch (e: Exception) { }
        }
        setContentView(root)
        Lang.apply(this)
    }

    private fun showMessage(key: String, heading: String, body: String, actionText: String? = null, action: (() -> Unit)? = null) {
        if (mode == key) return
        mode = key
        submitButton = null
        content.removeAllViews()
        val c = card()
        c.add(label(heading, 22f, C.TEXT, bold = true), 0)
        if (body.isNotEmpty()) c.add(label(body, 16f, C.GRAY), 10)
        if (actionText != null && action != null) c.add(button(actionText) { action() }, 18)
        content.add(c, 24)
        if (key == "end") content.add(creditFooter(), 32)
    }

    private fun buildQuestions(r: JSONObject) {
        val qs = r.getJSONArray("questions")
        val saved = r.optJSONObject("answers")
        totalQuestions = qs.length()
        mode = "questions"
        content.removeAllViews()
        chosen.clear()
        typed.clear()
        writtenFields.clear()
        val savedTexts = r.optJSONObject("texts")

        for (i in 0 until qs.length()) {
            val q = qs.getJSONObject(i)
            val qid = q.getInt("qid")
            val c = card()
            c.add(label(t("Question ${q.optInt("n", i + 1)} of $totalQuestions", "السؤال ${q.optInt("n", i + 1)} من $totalQuestions"), 13f, C.GRAY, bold = true), 0)
            c.add(label(q.optString("text"), 18f, C.TEXT), 6)
            val imgPath = q.optString("img")
            if (imgPath.isNotEmpty()) c.add(pictureView(imgPath), 10)

            if (q.optString("type") == "written") {
                c.add(writtenField(qid, savedTexts?.optString(qid.toString(), "") ?: ""), 10)
                content.add(c, 12)
                continue
            }

            val group = RadioGroup(this)
            group.orientation = RadioGroup.VERTICAL
            val savedOid = saved?.optInt(qid.toString(), -1) ?: -1
            val opts = q.getJSONArray("options")
            for (j in 0 until opts.length()) {
                val o = opts.getJSONObject(j)
                val oid = o.getInt("oid")
                val rb = RadioButton(this)
                rb.id = View.generateViewId()
                rb.text = "${Tr.letter(j)})  ${o.optString("text")}"
                rb.textSize = 17f
                rb.setTextColor(C.TEXT)
                rb.setPadding(dp(6), dp(10), dp(6), dp(10))
                group.addView(rb, RadioGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                if (oid == savedOid) {
                    rb.isChecked = true
                    chosen[qid] = oid
                }
                rb.setOnCheckedChangeListener { _, checked ->
                    if (checked) onAnswer(qid, oid)
                }
            }
            c.add(group, 8)
            content.add(c, 12)
        }

        val sb = button(t("Submit exam", "تسليم الامتحان"), C.GREEN) { confirmSubmit() }
        submitButton = sb
        content.add(sb, 24)
        if (submitRequested) {
            sb.isEnabled = false
            sb.text = t("Submitting…", "جارٍ التسليم…")
        }
        updateProgress()
    }

    // ------------------------------------------------------------------ question pictures

    private val pictures = HashMap<String, Bitmap>()

    private fun pictureView(path: String): View {
        val box = FrameLayout(this)
        box.background = rounded(Color.parseColor("#F9FAFB"), 10, C.LINE)
        val img = ImageView(this)
        img.adjustViewBounds = true
        img.maxHeight = dp(300)
        img.scaleType = ImageView.ScaleType.FIT_CENTER
        val msg = label(t("Loading picture…", "جارٍ تحميل الصورة…"), 14f, C.GRAY)
        msg.gravity = Gravity.CENTER
        msg.setPadding(dp(12), dp(24), dp(12), dp(24))
        box.addView(msg, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(img, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        val hint = label(t("🔍 Tap to enlarge", "🔍 اضغط للتكبير"), 12f, Color.WHITE)
        hint.background = rounded(Color.parseColor("#99000000"), 8)
        hint.setPadding(dp(8), dp(3), dp(8), dp(3))
        hint.visibility = View.GONE
        val hlp = FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        hlp.gravity = Gravity.BOTTOM or Gravity.END
        hlp.setMargins(dp(6), dp(6), dp(6), dp(6))
        box.addView(hint, hlp)

        fun showBitmap(b: Bitmap) {
            img.setImageBitmap(b)
            msg.visibility = View.GONE
            hint.visibility = View.VISIBLE
            box.setOnClickListener {
                ZoomImageView.show(this, b, secure = true,
                    onShown = { dialogOpen = true },
                    onClosed = {
                        dialogOpen = false
                        graceUntil = SystemClock.elapsedRealtime() + 1000
                    })
            }
        }

        fun load() {
            msg.text = t("Loading picture…", "جارٍ تحميل الصورة…")
            box.setOnClickListener(null)
            thread {
                val b = try {
                    val bytes = Net.getBytes(addr, path)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                } catch (e: Exception) {
                    null
                }
                ui.post {
                    if (b != null) {
                        pictures[path] = b
                        showBitmap(b)
                    } else {
                        msg.text = t("Couldn't load the picture. Tap to try again.", "تعذّر تحميل الصورة. اضغط للمحاولة مجددًا.")
                        box.setOnClickListener { load() }
                    }
                }
            }
        }

        val cached = pictures[path]
        if (cached != null) showBitmap(cached) else load()
        return box
    }

    // ------------------------------------------------------------------ written answers

    /** A text box that refuses pasting (and reports the attempt). */
    private class NoPasteEditText(ctx: Context, private val onPaste: () -> Unit) : EditText(ctx) {
        override fun onTextContextMenuItem(id: Int): Boolean {
            if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
                onPaste()
                return true
            }
            return super.onTextContextMenuItem(id)
        }
    }

    private var lastPasteReport = 0L

    private fun reportPaste() {
        val now = SystemClock.elapsedRealtime()
        if (now - lastPasteReport > 10_000) {
            lastPasteReport = now
            report("paste", "Pasted text into a written answer", "warning")
        }
    }

    private fun writtenField(qid: Int, saved: String): View {
        val e = NoPasteEditText(this) {
            reportPaste()
            toast(t("Pasting is not allowed in the exam.", "اللصق غير مسموح في الامتحان."))
        }
        e.setText(saved)
        if (saved.isNotBlank()) typed[qid] = saved
        e.hint = t("Type your answer here…", "اكتب إجابتك هنا…")
        e.textSize = 17f
        e.setTextColor(C.TEXT)
        e.minLines = 3
        e.gravity = Gravity.TOP or Gravity.START
        e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        e.setSingleLine(false)
        e.textDirection = View.TEXT_DIRECTION_FIRST_STRONG
        e.background = rounded(Color.WHITE, 8, C.LINE)
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
        e.isEnabled = !submitRequested && !locked
        e.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                // A big block of text arriving at once is almost always a paste from the keyboard's clipboard.
                if (count - before >= 40 && monitoring) reportPaste()
            }
            override fun afterTextChanged(s: Editable?) {
                onTextAnswer(qid, s?.toString() ?: "")
            }
        })
        writtenFields.add(e)
        return e
    }

    private fun onTextAnswer(qid: Int, text: String) {
        if (terminal || submitRequested) return
        if (text.isBlank()) typed.remove(qid) else typed[qid] = text
        synchronized(pendingLock) { pendingTexts[qid] = text }
        ui.removeCallbacks(textWake)
        ui.postDelayed(textWake, 1500)   // send after the student pauses typing
        updateProgress()
    }

    private fun setLocked(l: Boolean) {
        overlay.visibility = if (l) View.VISIBLE else View.GONE
        if (l == locked) return
        locked = l
        for (f in writtenFields) f.isEnabled = !l && !submitRequested
        if (l) {
            val v = currentFocus
            if (v != null) {
                v.clearFocus()
                try {
                    getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
                } catch (e: Exception) {
                }
            }
        }
    }

    private fun updateProgress() {
        val done = chosen.size + typed.size
        progressText.text = if (totalQuestions > 0) t("Answered $done of $totalQuestions", "أجبت عن $done من $totalQuestions") else ""
    }

    // ------------------------------------------------------------------ answers & submit

    private fun onAnswer(qid: Int, oid: Int) {
        if (terminal || submitRequested) return
        chosen[qid] = oid
        synchronized(pendingLock) { pendingAnswers[qid] = oid }
        wakeQueue.offer(1)
        updateProgress()
    }

    private fun confirmSubmit() {
        if (submitRequested) return
        val unanswered = totalQuestions - chosen.size - typed.size
        dialogOpen = true
        AlertDialog.Builder(this)
            .setTitle(t("Submit your exam?", "تسليم الامتحان؟"))
            .setMessage(
                if (unanswered > 0) t("You have $unanswered unanswered question(s). After submitting you can't change your answers.",
                    "لديك $unanswered سؤال دون إجابة. بعد التسليم لا يمكنك تغيير إجاباتك.")
                else t("All questions answered. After submitting you can't change your answers.",
                    "أجبت عن كل الأسئلة. بعد التسليم لا يمكنك تغيير إجاباتك.")
            )
            .setPositiveButton(t("Submit", "تسليم")) { _, _ -> requestSubmit(false) }
            .setNegativeButton(t("Go back", "رجوع"), null)
            .setOnDismissListener {
                dialogOpen = false
                graceUntil = SystemClock.elapsedRealtime() + 1000
            }
            .show()
    }

    private fun requestSubmit(auto: Boolean) {
        if (submitRequested || terminal) return
        submitRequested = true
        if (auto) report("auto_submit", "Time over — answers submitted automatically", "info")
        submitButton?.isEnabled = false
        submitButton?.text = t("Submitting…", "جارٍ التسليم…")
        for (f in writtenFields) f.isEnabled = false
        wakeQueue.offer(1)
    }

    // ------------------------------------------------------------------ talking to the teacher

    private fun syncLoop() {
        while (syncRunning) {
            doSync()
            try {
                wakeQueue.poll(2, TimeUnit.SECONDS)
            } catch (e: InterruptedException) {
            }
            wakeQueue.clear()
        }
    }

    private fun doSync() {
        val snapshot = synchronized(pendingLock) {
            Triple(HashMap(pendingAnswers), ArrayList(pendingEvents), HashMap(pendingTexts))
        }
        val ans = snapshot.first
        val evs = snapshot.second
        val txts = snapshot.third
        val textsJson = JSONObject()
        for ((k, v) in txts) textsJson.put(k.toString(), v)
        val answersJson = JSONObject()
        for ((k, v) in ans) answersJson.put(k.toString(), v)
        val body = JSONObject()
            .put("id", sid)
            .put("pinned", isPinned())
            .put("answers", answersJson)
            .put("events", JSONArray(evs))
            .put("texts", textsJson)
            .put("battery", batteryLevel)
            .put("charging", charging)
        val path = if (submitRequested) "/submit" else "/sync"
        try {
            val r = Net.post(addr, path, body)
            synchronized(pendingLock) {
                for ((k, v) in ans) if (pendingAnswers[k] == v) pendingAnswers.remove(k)
                for ((k, v) in txts) if (pendingTexts[k] == v) pendingTexts.remove(k)
                repeat(evs.size) { if (pendingEvents.isNotEmpty()) pendingEvents.removeAt(0) }
            }
            failCount = 0
            ui.post { onStatus(r) }
        } catch (e: Exception) {
            failCount++
            if (failCount % 3 == 0) Net.bindToWifi(applicationContext)
        }
    }

    private fun onStatus(r: JSONObject) {
        if (terminal) return
        lastOk = SystemClock.elapsedRealtime()
        banner.visibility = View.GONE
        if (!r.optBoolean("ok")) {
            if (r.optString("code") == "UNKNOWN") {
                endSession(
                    t("Session not found", "الجلسة غير موجودة"),
                    t("Your teacher's exam session was closed or restarted. Join again to continue.", "أُغلقت جلسة الامتحان أو أُعيد تشغيلها. انضم مجددًا للمتابعة."),
                    rejoin = true
                )
            }
            return
        }
        state = r.optString("state")
        when {
            r.optBoolean("removed") ->
                endSession(t("Removed from the exam", "استُبعدت من الامتحان"), t("Your teacher removed you from this exam.", "استبعدك المعلم من هذا الامتحان."))
            r.optBoolean("submitted") -> {
                val written = r.optInt("written", 0)
                val body = if (r.optBoolean("showScore") && r.has("score")) {
                    if (written > 0) t(
                        "Multiple-choice score: ${r.optInt("score")} / ${r.optInt("mcqTotal")}\nYour written answers will be graded by your teacher.",
                        "علامة الاختيار من متعدد: ${r.optInt("score")} من ${r.optInt("mcqTotal")}\nسيصحح المعلم إجاباتك الكتابية."
                    ) else t("Your score: ${r.optInt("score")} / ${r.optInt("total")}", "علامتك: ${r.optInt("score")} من ${r.optInt("total")}")
                } else t("Your teacher has received your answers.", "استلم المعلم إجاباتك.")
                endSession(t("✅ Answers submitted", "✅ تم تسليم الإجابات"), body)
            }
            state == "ENDED" ->
                endSession(t("The exam has ended", "انتهى الامتحان"), t("Your saved answers were sent to your teacher.", "أُرسلت إجاباتك المحفوظة إلى المعلم."))
            state == "WAITING" -> {
                showMessage(
                    "waiting", t("You're in, $studentName 👋", "أهلًا $studentName 👋 أنت في الامتحان"),
                    t(
                        "Wait here — the questions will appear by themselves when your teacher starts the exam.\n\n" +
                            "Don't leave this app and keep the screen on.",
                        "انتظر هنا — ستظهر الأسئلة تلقائيًا عندما يبدأ المعلم الامتحان.\n\n" +
                            "لا تخرج من التطبيق وأبقِ الشاشة مضاءة."
                    )
                )
                if (!pinAsked) {
                    pinAsked = true
                    requestPin()
                }
            }
            state == "RUNNING" -> {
                endElapsed = SystemClock.elapsedRealtime() + r.optLong("remaining") * 1000L
                startMonitoring()
                if (!examLoaded) {
                    if (mode != "loading" && mode != "questions") showMessage("loading", t("Loading questions…", "جارٍ تحميل الأسئلة…"), "")
                    if (!loadingExam) loadExam()
                }
                setLocked(r.optBoolean("locked"))
            }
        }
    }

    private fun loadExam() {
        loadingExam = true
        thread {
            val r = try {
                Net.post(addr, "/exam", JSONObject().put("id", sid), 8000)
            } catch (e: Exception) {
                null
            }
            ui.post {
                loadingExam = false
                if (!terminal && r != null && r.optBoolean("ok")) {
                    try {
                        buildQuestions(r)
                        examLoaded = true
                        if (readerShield) shieldFromReaders(content)
                    } catch (e: Exception) {
                        mode = ""
                    }
                }
            }
        }
    }

    private fun endSession(heading: String, body: String, rejoin: Boolean = false) {
        if (terminal) return
        terminal = true
        monitoring = false
        syncRunning = false
        wakeQueue.offer(1)
        overlay.visibility = View.GONE
        banner.visibility = View.GONE
        timerText.text = ""
        try { stopLockTask() } catch (e: Exception) { }
        mode = ""
        if (rejoin) {
            showMessage("end", heading, body, t("Join again", "انضم مجددًا")) {
                startActivity(Intent(this, StudentJoinActivity::class.java))
                finish()
            }
        } else {
            showMessage("end", heading, body, t("Close", "إغلاق")) { finish() }
        }
    }

    // ------------------------------------------------------------------ cheating detection

    /** [text] is only a fallback: the teacher's phone writes the alert in the exam language from [type]. */
    private fun report(type: String, text: String, severity: String, secs: Long = 0, extra: String = "") {
        val e = JSONObject().put("type", type).put("text", text).put("severity", severity)
            .put("secs", secs).put("extra", extra)
        synchronized(pendingLock) {
            pendingEvents.add(e)
            if (pendingEvents.size > 200) pendingEvents.removeAt(0)
        }
        wakeQueue.offer(1)
    }

    private fun startMonitoring() {
        if (monitoring || terminal) return
        monitoring = true
        report("start", "Started the exam", "info")
        if (isPinned()) wasPinned = true else requestPin()
        checkReaders(first = true)
    }

    private fun isPinned(): Boolean {
        return try {
            val am = getSystemService(ActivityManager::class.java)
            am != null && am.lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
        } catch (e: Exception) {
            false
        }
    }

    private fun requestPin() {
        graceUntil = SystemClock.elapsedRealtime() + 8000   // the "pin app?" prompt steals focus; don't report it
        try { startLockTask() } catch (e: Exception) { }
    }

    private fun tick() {
        if (terminal) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastOk > 7000) banner.visibility = View.VISIBLE
        if (!monitoring) return

        val rem = ((endElapsed - now) / 1000).coerceAtLeast(0)
        timerText.text = String.format(Locale.US, "%02d:%02d", rem / 60, rem % 60)
        timerText.setTextColor(if (rem < 60) C.RED else C.PRIMARY)
        if (rem <= 0 && !submitRequested) requestSubmit(true)

        // Unpinned?
        val pinned = isPinned()
        if (pinned) {
            wasPinned = true
        } else if (wasPinned) {
            wasPinned = false
            report("unpinned", "Unpinned the exam screen", "violation")
            requestPin()
        }
        // A screen-reading / translating app switched on during the exam?
        if (now - lastReaderCheck > 4000) {
            lastReaderCheck = now
            checkReaders(first = false)
        }
        // Split screen / floating window?
        if (isInMultiWindowMode) {
            if (!splitReported) {
                splitReported = true
                report("split", "Opened split screen or a floating window", "violation")
            }
        } else {
            splitReported = false
        }
    }

    /** Charging pop-ups, low-battery warnings and switching off are the phone's doing, not the student's. */
    private fun systemCause(): Boolean {
        val now = SystemClock.elapsedRealtime()
        return shuttingDown || now - systemEventAt < 10_000 || (batteryLevel in 0..5 && !charging)
    }

    // Wait a moment before calling a lost focus "covered": the charger / battery broadcast can arrive just after.
    private val coverCheck = Runnable {
        if (focusLostAt > 0 && !coverReported) {
            if (systemCause()) {
                focusSystem = true
            } else {
                coverReported = true
                report("covered", "Exam screen covered (Gemini/assistant, notifications, a pop-up or a floating app)", "warning")
            }
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!monitoring) return
        val now = SystemClock.elapsedRealtime()
        if (!hasFocus) {
            if (dialogOpen || now < graceUntil) return
            focusLostAt = now
            coverReported = false
            focusSystem = false
            ui.removeCallbacks(coverCheck)
            ui.postDelayed(coverCheck, 1500)
        } else if (focusLostAt > 0) {
            ui.removeCallbacks(coverCheck)
            val secs = (now - focusLostAt) / 1000
            val system = focusSystem || systemCause()
            focusLostAt = 0
            if (system && !coverReported) {
                report("system_popup", "A system message covered the exam (charging or battery)", "info", secs)
            } else {
                if (!coverReported) report("covered", "Exam screen covered (Gemini/assistant, notifications, a pop-up or a floating app)", "warning")
                if (secs >= 5) report("covered_long", "Exam screen was covered for $secs seconds", "violation", secs)
                else report("back", "Back on the exam after $secs s", "info", secs)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        registerScreenshotDetection()
        if (monitoring && leftAt > 0) {
            val secs = (SystemClock.elapsedRealtime() - leftAt) / 1000
            report("returned", "Came back to the exam after $secs seconds", "info", secs)
        }
        leftAt = 0
    }

    override fun onStop() {
        super.onStop()
        unregisterScreenshotDetection()
        if (monitoring && !isFinishing && !isChangingConfigurations) {
            focusLostAt = 0
            ui.removeCallbacks(coverCheck)
            leftAt = SystemClock.elapsedRealtime()
            val pm = getSystemService(PowerManager::class.java)
            if (shuttingDown || (batteryLevel in 0..2 && !charging)) {
                // The battery is empty: the phone is switching itself off.
                if (!shuttingDown) report("shutdown", "The phone is switching off (battery)", "notice", 0, batteryLevel.toString())
                shuttingDown = true
                wakeQueue.offer(1)
            } else if (pm != null && !pm.isInteractive) {
                report("screen_off", "Turned the screen off", "warning")
            } else {
                report("left_app", "Left the exam app (home, recent apps or another app)", "violation")
            }
        }
    }

    private fun registerScreenshotDetection() {
        if (Build.VERSION.SDK_INT >= 34 && captureCallback == null) {
            val cb = Activity.ScreenCaptureCallback {
                if (monitoring) report("screenshot", "Tried to take a screenshot", "violation")
            }
            try {
                registerScreenCaptureCallback(mainExecutor, cb)
                captureCallback = cb
            } catch (e: Exception) {
            }
        }
    }

    private fun unregisterScreenshotDetection() {
        if (Build.VERSION.SDK_INT >= 34) {
            val cb = captureCallback
            if (cb is Activity.ScreenCaptureCallback) {
                try { unregisterScreenCaptureCallback(cb) } catch (e: Exception) { }
            }
            captureCallback = null
        }
    }

    // ------------------------------------------------------------------ charger and battery

    private fun registerPower() {
        val f = IntentFilter()
        f.addAction(Intent.ACTION_POWER_CONNECTED)
        f.addAction(Intent.ACTION_POWER_DISCONNECTED)
        f.addAction(Intent.ACTION_BATTERY_LOW)
        f.addAction(Intent.ACTION_BATTERY_CHANGED)
        f.addAction(Intent.ACTION_SHUTDOWN)
        val r = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) { onPower(i) }
        }
        try {
            val sticky = ContextCompat.registerReceiver(this, r, f, ContextCompat.RECEIVER_NOT_EXPORTED)
            powerReceiver = r
            if (sticky != null) onPower(sticky)
        } catch (e: Exception) {
        }
    }

    private fun onPower(i: Intent) {
        val now = SystemClock.elapsedRealtime()
        when (i.action) {
            Intent.ACTION_BATTERY_CHANGED -> {
                val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
                val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
                if (level >= 0 && scale > 0) batteryLevel = level * 100 / scale
                charging = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            }
            Intent.ACTION_POWER_CONNECTED -> {
                systemEventAt = now
                charging = true
                if (monitoring) report("charger", "Plugged in the charger", "info", 0, "in")
            }
            Intent.ACTION_POWER_DISCONNECTED -> {
                systemEventAt = now
                charging = false
                if (monitoring) report("charger", "Unplugged the charger", "info", 0, "out")
            }
            Intent.ACTION_BATTERY_LOW -> {
                systemEventAt = now
                if (monitoring) report("battery_low", "Battery low", "notice", 0, batteryLevel.toString())
            }
            Intent.ACTION_SHUTDOWN -> {
                if (!shuttingDown && monitoring) report("shutdown", "The phone is switching off (battery)", "notice", 0, batteryLevel.toString())
                shuttingDown = true
                wakeQueue.offer(1)
            }
        }
    }

    // ------------------------------------------------------------------ floating apps

    /**
     * Android tells the app when a touch passes through a window that another app draws over it
     * (a floating translator, chat bubble…). On Android 12+ such windows are hidden anyway.
     * While one is there the exam ignores touches, shows a warning and the teacher is told.
     */
    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (monitoring && !terminal) {
            var obscured = ev.flags and MotionEvent.FLAG_WINDOW_IS_OBSCURED != 0
            if (!obscured && Build.VERSION.SDK_INT >= 29 &&
                ev.flags and MotionEvent.FLAG_WINDOW_IS_PARTIALLY_OBSCURED != 0 && !keyboardShown()
            ) obscured = true
            if (obscured) {
                if (ev.actionMasked == MotionEvent.ACTION_DOWN) onFloatingApp()
                return true
            } else if (warnText == "overlay" && ev.actionMasked == MotionEvent.ACTION_DOWN) {
                showWarn("", "")
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    private fun keyboardShown(): Boolean = try {
        ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    } catch (e: Exception) {
        false
    }

    private fun onFloatingApp() {
        showWarn(
            "overlay",
            t(
                "⚠ An app is floating over the exam (translator or chat bubble). Close it to continue — your teacher has been told.",
                "⚠ يوجد تطبيق عائم فوق الامتحان (مترجم أو فقاعة محادثة). أغلقه لتتابع — وصل تنبيه إلى المعلم."
            )
        )
        val now = SystemClock.elapsedRealtime()
        if (now - lastOverlayReport > 60_000) {
            lastOverlayReport = now
            report("overlay", "An app is floating over the exam screen", "violation")
        }
    }

    private fun showWarn(kind: String, text: String) {
        warnText = kind
        if (kind.isEmpty()) {
            warnBar.visibility = View.GONE
        } else {
            warnBar.text = text
            warnBar.visibility = View.VISIBLE
        }
    }

    // ------------------------------------------------------------------ screen-reading / translating apps

    private fun checkReaders(first: Boolean) {
        val found = Readers.find(this)
        val fresh = found.untrusted.filter { it !in readersSeen }
        if (fresh.isNotEmpty()) {
            readersSeen.addAll(fresh)
            val names = fresh.joinToString(", ").take(150)
            report(if (first) "screen_readers" else "screen_readers_on", "Screen-reading apps are turned on", "violation", 0, names)
            if (!readerShield) {
                readerShield = true
                shieldFromReaders(content)
                if (Build.VERSION.SDK_INT < 34) {
                    content.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
                }
            }
        }
        if (found.untrusted.isNotEmpty()) {
            if (warnText != "overlay") showWarn(
                "readers",
                t(
                    "⚠ Turn off: ${found.untrusted.joinToString(", ")} (Settings → Accessibility). It can read or translate the exam — your teacher has been told.",
                    "⚠ أوقف: ${found.untrusted.joinToString("، ")} (الإعدادات ← إمكانية الوصول). يستطيع قراءة الامتحان أو ترجمته — وصل تنبيه إلى المعلم."
                )
            )
        } else if (warnText == "readers") {
            showWarn("", "")
        }
        if (first && found.tools.isNotEmpty()) {
            report("screen_readers_tools", "Accessibility tools on: " + found.tools.joinToString(", "), "info")
        }
    }

    /** Hides the exam text from screen-reading apps (Android 14+ does this by itself for non-tools). */
    private val shieldDelegate = object : View.AccessibilityDelegate() {
        override fun onInitializeAccessibilityNodeInfo(host: View, info: AccessibilityNodeInfo) {
            super.onInitializeAccessibilityNodeInfo(host, info)
            if (readerShield) {
                info.text = null
                info.contentDescription = null
                if (Build.VERSION.SDK_INT >= 26) info.hintText = null
            }
        }

        override fun onPopulateAccessibilityEvent(host: View, event: AccessibilityEvent) {
            if (readerShield) event.text.clear() else super.onPopulateAccessibilityEvent(host, event)
        }
    }

    private fun shieldFromReaders(v: View) {
        if (Build.VERSION.SDK_INT >= 34) return
        v.accessibilityDelegate = shieldDelegate
        if (v is ViewGroup) for (i in 0 until v.childCount) shieldFromReaders(v.getChildAt(i))
    }
}
