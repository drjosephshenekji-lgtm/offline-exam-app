package com.offlineexam.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.roundToInt

enum class ExamState { WAITING, RUNNING, ENDED }

class EventRec(val time: Long, val type: String, val severity: String, val text: String)

class Alert(val time: Long, val studentId: String, val name: String, val severity: String, val text: String)

class StudentRec(
    val id: String,
    var name: String,
    val device: String,
    val qOrder: List<Int>,
    val optOrder: Map<Int, List<Int>>
) {
    var lastSeen = System.currentTimeMillis()
    var submitted = false
    var submittedAt = 0L
    var locked = false
    var removed = false
    var pinned = false
    var web = false   // joined from a web browser (e.g. iPhone Safari) or the Windows exam window
    var platform = "android"   // "android", "web" (phone/tablet browser) or "windows"
    val answers = HashMap<Int, Int>()          // multiple choice: question → chosen option
    val texts = HashMap<Int, String>()         // written: question → typed answer
    val writtenOk = HashSet<Int>()             // written answers the teacher marked correct
    var writtenGraded = false
    val events = ArrayList<EventRec>()
    var violations = 0
    var warnings = 0
    var battery = -1          // last battery level the phone reported (-1 = unknown)
    var charging = false
    var shutdown = false      // the phone said it is switching off
    var offlineNoted = false  // a "lost contact" note was already written for this disconnection
}

/** status is one of: Removed, Submitted, Offline, Paused, Waiting, Answering */
class StudentView(
    val id: String,
    val name: String,
    val status: String,
    val answered: Int,
    val score: Int,
    val violations: Int,
    val warnings: Int,
    val pinned: Boolean,
    val locked: Boolean,
    val events: List<EventRec>,
    val web: Boolean,
    val texts: Map<Int, String>,
    val writtenOk: Set<Int>,
    val writtenGraded: Boolean,
    val platform: String
)

class ServerInfo(
    val state: ExamState,
    val remainingSec: Long,
    val title: String,
    val totalQuestions: Int,
    val durationMin: Int,
    val alertSeq: Int,
    val violationSeq: Int
)

/**
 * A tiny HTTP server that runs on the teacher's phone.
 * Students' phones talk to it over the hotspot / router Wi-Fi. No internet is used.
 *
 *  GET  /            exam page for iPhone / web browsers (assets/exam.html)
 *  GET  /img/<name>  question pictures
 *  POST /ping /join /sync /submit /exam   JSON API used by the app and the web page
 */
object ExamServer {
    const val PORT = 8080
    private const val GRACE_MS = 10_000L      // extra time to receive auto-submitted answers
    private const val OFFLINE_MS = 8_000L     // no contact for this long = "Offline"
    private val safeName = Regex("^[A-Za-z0-9_.\\-]{1,100}$")

    private val lock = Any()
    private var config: ExamConfig? = null
    private var state = ExamState.WAITING
    private var endAt = 0L
    private val students = LinkedHashMap<String, StudentRec>()
    private val byDevice = HashMap<String, String>()
    private val alerts = ArrayList<Alert>()
    private var alertSeq = 0
    private var violationSeq = 0

    /** The Safari / web-browser exam page (loaded from assets/exam.html). */
    @Volatile var webPage: ByteArray? = null
    /** Folder holding the question pictures. */
    @Volatile var imagesDir: File? = null

    @Volatile private var serverSocket: ServerSocket? = null
    @Volatile var running = false
        private set
    private val pool = Executors.newCachedThreadPool()

    // ---------------------------------------------------------------- lifecycle

    @Throws(IOException::class)
    fun start(cfg: ExamConfig) {
        stop()
        synchronized(lock) {
            config = cfg
            state = ExamState.WAITING
            endAt = 0L
            students.clear()
            byDevice.clear()
            alerts.clear()
            alertSeq = 0
            violationSeq = 0
        }
        val ss = ServerSocket()
        ss.reuseAddress = true
        ss.bind(InetSocketAddress(PORT))
        serverSocket = ss
        running = true
        Thread({
            while (running) {
                try {
                    val s = ss.accept()
                    pool.execute { handle(s) }
                } catch (e: IOException) {
                    if (!running) break
                    try { Thread.sleep(50) } catch (ie: InterruptedException) { }
                }
            }
        }, "exam-server").start()
    }

    fun stop() {
        running = false
        try { serverSocket?.close() } catch (ignored: Exception) { }
        serverSocket = null
    }

    // ---------------------------------------------------------------- texts in the exam language

    private fun ar(): Boolean = config?.lang == "ar"
    private fun tr(en: String, arText: String): String = if (ar()) arText else en

    /** Turns an event sent by a student's phone into a readable sentence in the exam language. */
    private fun describe(type: String, secs: Long, extra: String, fallback: String): String {
        val web = extra == "web"
        val pc = extra == "windows"
        return when (type) {
            "left_app" -> if (pc) tr(
                "Left the exam window (Alt+Tab, Windows key or another program)",
                "خرج من نافذة الامتحان (Alt+Tab أو زر ويندوز أو برنامج آخر)"
            ) else if (web) tr(
                "Left the exam page (home screen, another app or another tab)",
                "خرج من صفحة الامتحان (الشاشة الرئيسية أو تطبيق أو تبويب آخر)"
            ) else tr(
                "Left the exam app (home, recent apps or another app)",
                "خرج من تطبيق الامتحان (الشاشة الرئيسية أو تطبيق آخر)"
            )
            "returned" -> tr("Came back to the exam after $secs seconds", "عاد إلى الامتحان بعد $secs ثانية")
            "covered" -> if (web) tr(
                "Exam page lost focus (notifications, Control Center, Siri or a pop-up)",
                "فقدت صفحة الامتحان التركيز (إشعارات أو مركز التحكم أو Siri أو نافذة منبثقة)"
            ) else tr(
                "Exam screen covered (Gemini/assistant, notifications, a pop-up or a floating app)",
                "تمت تغطية شاشة الامتحان (Gemini أو المساعد أو الإشعارات أو نافذة عائمة)"
            )
            "covered_long" -> tr("Exam screen was covered for $secs seconds", "بقيت شاشة الامتحان مغطاة لمدة $secs ثانية")
            "back" -> tr("Back on the exam after $secs s", "عاد إلى الامتحان بعد $secs ث")
            "screenshot" -> tr("Tried to take a screenshot", "حاول التقاط صورة للشاشة")
            "unpinned" -> tr("Unpinned the exam screen", "ألغى تثبيت شاشة الامتحان")
            "split" -> tr("Opened split screen or a floating window", "فتح تقسيم الشاشة أو نافذة عائمة")
            "screen_off" -> tr("Turned the screen off", "أطفأ الشاشة")
            "screen_readers" -> tr(
                "Apps that can read or translate the screen are turned on: $extra",
                "تطبيقات تستطيع قراءة الشاشة أو ترجمتها مفعّلة: $extra"
            )
            "screen_readers_on" -> tr(
                "Turned on an app that can read or translate the screen: $extra",
                "شغّل تطبيقًا يستطيع قراءة الشاشة أو ترجمتها: $extra"
            )
            "overlay" -> tr(
                "An app is floating over the exam screen (translator or chat bubble)",
                "تطبيق عائم فوق شاشة الامتحان (مترجم أو فقاعة محادثة)"
            )
            "charger" -> if (extra == "out") tr("Unplugged the charger", "فصل الشاحن")
                else tr("Plugged in the charger", "وصل الشاحن")
            "system_popup" -> tr(
                "A system message covered the exam for $secs s (charging or battery warning) — not cheating",
                "غطّت رسالة من النظام الامتحان $secs ث (شحن أو تحذير بطارية) — ليست غشًا"
            )
            "battery_low" -> tr("Battery low ($extra%)", "البطارية منخفضة ($extra%)")
            "shutdown" -> tr(
                "The phone is switching off (battery $extra%) — answers so far are saved",
                "الهاتف يُطفأ (البطارية $extra%) — الإجابات حتى الآن محفوظة"
            )
            "start" -> if (pc) tr("Started the exam (Windows PC)", "بدأ الامتحان (حاسوب ويندوز)")
                else if (web) tr("Started the exam (iPhone / web browser)", "بدأ الامتحان (آيفون / متصفح)")
                else tr("Started the exam", "بدأ الامتحان")
            "auto_submit" -> tr("Time over — answers submitted automatically", "انتهى الوقت — أُرسلت الإجابات تلقائيًا")
            "copy" -> tr("Tried to copy exam text", "حاول نسخ نص الامتحان")
            "translate" -> tr("Tried to translate the exam", "حاول ترجمة الامتحان")
            "paste" -> tr("Pasted text into a written answer", "لصق نصًا في إجابة كتابية")
            "close_attempt" -> tr("Tried to close the exam window", "حاول إغلاق نافذة الامتحان")
            "multi_display" -> tr("A second screen is connected to the computer", "شاشة ثانية موصولة بالحاسوب")
            else -> fallback.ifBlank { type }
        }
    }

    fun statusText(status: String, arabic: Boolean): String = if (!arabic) status else when (status) {
        "Removed" -> "مُستبعد"
        "Submitted" -> "سلّم"
        "Offline" -> "غير متصل"
        "Paused" -> "موقوف"
        "Waiting" -> "بانتظار البدء"
        "Answering" -> "يجيب"
        else -> status
    }

    // ---------------------------------------------------------------- teacher actions

    fun startExam() {
        synchronized(lock) {
            val cfg = config ?: return
            if (state != ExamState.WAITING) return
            state = ExamState.RUNNING
            endAt = System.currentTimeMillis() + cfg.durationMin * 60_000L
        }
    }

    fun endExam() {
        synchronized(lock) {
            if (state == ExamState.RUNNING) endLocked(tr(
                "Exam ended by the teacher — saved answers submitted",
                "أنهى المعلم الامتحان — أُرسلت الإجابات المحفوظة"
            ))
        }
    }

    fun addMinutes(m: Int) {
        synchronized(lock) {
            if (state == ExamState.RUNNING) endAt += m * 60_000L
        }
    }

    fun unlock(id: String) {
        synchronized(lock) {
            val s = students[id] ?: return
            s.locked = false
            s.events.add(EventRec(System.currentTimeMillis(), "unlock", "info", tr("Unlocked by the teacher", "فتح المعلم الامتحان")))
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            val s = students[id] ?: return
            s.removed = true
            s.locked = false
            s.events.add(EventRec(System.currentTimeMillis(), "removed", "info", tr("Removed by the teacher", "استبعده المعلم")))
        }
    }

    /** Teacher marks which written answers of this student are correct. */
    fun gradeWritten(id: String, correct: Set<Int>) {
        synchronized(lock) {
            val s = students[id] ?: return
            val cfg = config ?: return
            s.writtenOk.clear()
            for (q in correct) if (q in cfg.questions.indices && cfg.questions[q].written) s.writtenOk.add(q)
            s.writtenGraded = true
        }
    }

    /** The exam's questions (for the grading screen). */
    fun questions(): List<Question> = synchronized(lock) { config?.questions ?: emptyList() }

    fun info(): ServerInfo = synchronized(lock) {
        tickLocked()
        val cfg = config
        ServerInfo(
            state,
            remainingSecLocked(),
            cfg?.title ?: "",
            cfg?.questions?.size ?: 0,
            cfg?.durationMin ?: 0,
            alertSeq,
            violationSeq
        )
    }

    fun snapshot(): List<StudentView> = synchronized(lock) {
        tickLocked()
        val now = System.currentTimeMillis()
        students.values.map { s ->
            StudentView(
                s.id, s.name, statusLabel(s, now), answeredCount(s), score(s),
                s.violations, s.warnings, s.pinned, s.locked, ArrayList(s.events), s.web,
                HashMap(s.texts), HashSet(s.writtenOk), s.writtenGraded, s.platform
            )
        }
    }

    fun alertsSnapshot(): List<Alert> = synchronized(lock) { ArrayList(alerts) }

    fun buildCsv(): String = synchronized(lock) {
        val cfg = config ?: return@synchronized ""
        val arabic = cfg.lang == "ar"
        val now = System.currentTimeMillis()
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        val total = cfg.questions.size
        val sb = StringBuilder()
        val header = if (arabic) mutableListOf(
            "الاسم", "العلامة", "من", "النسبة", "الحالة", "وقت التسليم",
            "مخالفات", "تحذيرات", "التنبيهات", "الجهاز"
        ) else mutableListOf(
            "Name", "Score", "Total", "Percent", "Status", "Submitted at",
            "Violations", "Warnings", "Alerts", "Device"
        )
        for (i in 0 until total) header.add(if (arabic) "س${i + 1}" else "Q${i + 1}")
        sb.append(header.joinToString(",") { csv(it) }).append("\r\n")

        for (s in students.values) {
            val sc = score(s)
            val row = mutableListOf(
                s.name,
                sc.toString(),
                total.toString(),
                if (total > 0) "${(sc * 100.0 / total).roundToInt()}%" else "",
                statusText(statusLabel(s, now), arabic),
                if (s.submittedAt > 0) fmt.format(Date(s.submittedAt)) else "",
                s.violations.toString(),
                s.warnings.toString(),
                s.events.filter { it.severity != "info" }
                    .joinToString(" | ") { "${fmt.format(Date(it.time))} ${it.text}" },
                when (s.platform) {
                    "windows" -> if (arabic) "حاسوب ويندوز" else "Windows PC"
                    "pcweb" -> if (arabic) "متصفح حاسوب (غير مقفل)" else "PC browser (not locked)"
                    "web" -> if (arabic) "آيفون/متصفح" else "iPhone/browser"
                    else -> "Android"
                }
            )
            for (i in 0 until total) {
                if (cfg.questions[i].written) {
                    val txt = s.texts[i] ?: ""
                    row.add(if (txt.isNotBlank() && i in s.writtenOk) "$txt ✓" else txt)
                    continue
                }
                val a = s.answers[i]
                row.add(
                    if (a == null) "" else {
                        val letter = Tr.letter(a, arabic)
                        if (a == cfg.questions[i].correct) "$letter ✓" else letter
                    }
                )
            }
            sb.append(row.joinToString(",") { csv(it) }).append("\r\n")
        }
        val key = mutableListOf(if (arabic) "مفتاح الإجابات" else "ANSWER KEY", "", "", "", "", "", "", "", "", "")
        for (q in cfg.questions) {
            key.add(if (q.written) (q.model ?: (if (arabic) "(كتابي)" else "(written)")) else Tr.letter(q.correct, arabic))
        }
        sb.append(key.joinToString(",") { csv(it) }).append("\r\n")
        sb.toString()
    }

    // ---------------------------------------------------------------- internal helpers (hold lock)

    private fun remainingSecLocked(): Long {
        if (state != ExamState.RUNNING) return 0
        val ms = endAt - System.currentTimeMillis()
        return if (ms <= 0) 0 else (ms + 999) / 1000
    }

    private fun tickLocked() {
        if (state == ExamState.RUNNING) {
            val now = System.currentTimeMillis()
            for (s in students.values) {
                if (s.removed || s.submitted || s.offlineNoted || now - s.lastSeen <= OFFLINE_MS) continue
                s.offlineNoted = true
                val b = s.battery
                if (s.shutdown || (b in 0..5 && !s.charging)) {
                    addEvent(s, "phone_off", "notice", tr(
                        "Lost contact: the phone switched off (battery ${if (b >= 0) "$b%" else "empty"}). Saved answers are kept — let the student rejoin with the same name.",
                        "انقطع الاتصال: انطفأ الهاتف (البطارية ${if (b >= 0) "$b%" else "فارغة"}). الإجابات المحفوظة باقية — دع الطالب ينضم مجددًا بالاسم نفسه."
                    ))
                }
            }
        }
        if (state == ExamState.RUNNING && System.currentTimeMillis() >= endAt + GRACE_MS) {
            endLocked(tr("Time over — saved answers submitted automatically", "انتهى الوقت — أُرسلت الإجابات المحفوظة تلقائيًا"))
        }
    }

    private fun endLocked(reason: String) {
        state = ExamState.ENDED
        val now = System.currentTimeMillis()
        for (s in students.values) {
            s.locked = false
            if (!s.removed && !s.submitted) {
                s.submitted = true
                s.submittedAt = now
                s.events.add(EventRec(now, "auto_submit", "info", reason))
            }
        }
    }

    private fun statusLabel(s: StudentRec, now: Long): String = when {
        s.removed -> "Removed"
        s.submitted -> "Submitted"
        now - s.lastSeen > OFFLINE_MS -> "Offline"
        s.locked -> "Paused"
        state == ExamState.WAITING -> "Waiting"
        else -> "Answering"
    }

    private fun score(s: StudentRec): Int {
        val cfg = config ?: return 0
        var n = 0
        for ((q, o) in s.answers) {
            if (q in cfg.questions.indices && cfg.questions[q].isMcq && cfg.questions[q].correct == o) n++
        }
        for (q in s.writtenOk) if (q in cfg.questions.indices && cfg.questions[q].written) n++
        return n
    }

    private fun answeredCount(s: StudentRec): Int = s.answers.size + s.texts.values.count { it.isNotBlank() }

    private fun addEvent(s: StudentRec, type: String, severity: String, text: String) {
        val now = System.currentTimeMillis()
        val sev = if (severity == "warning" || severity == "violation" || severity == "notice") severity else "info"
        val clean = text.take(200)
        s.events.add(EventRec(now, type, sev, clean))
        if (s.events.size > 400) s.events.removeAt(0)
        if (sev == "warning") s.warnings++
        if (sev == "violation") {
            s.violations++
            violationSeq++
            if (config?.pauseOnViolation == true && state == ExamState.RUNNING && !s.submitted) {
                s.locked = true
            }
        }
        if (sev != "info") {
            alerts.add(Alert(now, s.id, s.name, sev, clean))
            if (alerts.size > 500) alerts.removeAt(0)
            alertSeq++
        }
    }

    private fun applyAnswers(s: StudentRec, answers: JSONObject?) {
        val cfg = config ?: return
        if (answers == null || state != ExamState.RUNNING || s.submitted || s.removed) return
        val keys = answers.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val q = k.toIntOrNull() ?: continue
            val o = answers.optInt(k, -1)
            if (q in cfg.questions.indices && cfg.questions[q].isMcq && o in cfg.questions[q].options.indices) {
                s.answers[q] = o
            }
        }
    }

    private fun applyTexts(s: StudentRec, texts: JSONObject?) {
        val cfg = config ?: return
        if (texts == null || state != ExamState.RUNNING || s.submitted || s.removed) return
        val keys = texts.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            val q = k.toIntOrNull() ?: continue
            if (q in cfg.questions.indices && cfg.questions[q].written) {
                val v = texts.optString(k).take(5000)
                if (v.isBlank()) s.texts.remove(q) else s.texts[q] = v
            }
        }
    }

    private fun applyEvents(s: StudentRec, events: JSONArray?) {
        if (events == null) return
        for (i in 0 until events.length()) {
            val e = events.optJSONObject(i) ?: continue
            val type = e.optString("type")
            if (type == "shutdown") s.shutdown = true
            val text = describe(type, e.optLong("secs", 0), e.optString("extra"), e.optString("text"))
            addEvent(s, type, e.optString("severity", "info"), text)
        }
    }

    private fun ok(): JSONObject = JSONObject().put("ok", true)
    private fun err(msg: String): JSONObject = JSONObject().put("ok", false).put("error", msg)
    private fun unknown(): JSONObject = err("Unknown student").put("code", "UNKNOWN")

    private fun statusOf(s: StudentRec): JSONObject {
        val cfg = config
        val o = ok()
            .put("state", state.name)
            .put("remaining", remainingSecLocked())
            .put("locked", s.locked)
            .put("submitted", s.submitted)
            .put("removed", s.removed)
            .put("title", cfg?.title ?: "")
            .put("total", cfg?.questions?.size ?: 0)
            .put("showScore", cfg?.showScore ?: false)
            .put("lang", cfg?.lang ?: "en")
        if (cfg != null) {
            val written = cfg.questions.count { it.written }
            o.put("written", written).put("mcqTotal", cfg.questions.size - written)
        }
        if (s.submitted && cfg?.showScore == true) o.put("score", score(s))
        return o
    }

    // ---------------------------------------------------------------- request handlers

    private fun route(path: String, body: JSONObject): JSONObject = synchronized(lock) {
        tickLocked()
        when (path) {
            "/ping" -> ok().put("title", config?.title ?: "").put("lang", config?.lang ?: "en")
            "/join" -> join(body)
            "/sync" -> sync(body, submit = false)
            "/submit" -> sync(body, submit = true)
            "/exam" -> exam(body)
            else -> err("Not found")
        }
    }

    private fun join(body: JSONObject): JSONObject {
        val cfg = config ?: return err(tr("No exam is running", "لا يوجد امتحان مفتوح"))
        val name = body.optString("name").trim().take(60)
        val device = body.optString("device").trim().take(80)
        val client = body.optString("client")
        val web = client == "web" || client == "windows"
        val ua = body.optString("_ua")
        // A computer's ordinary web browser instead of the locked Windows exam app (or a phone).
        val pcBrowser = client == "web" && (ua.contains("Windows NT") || ua.contains("CrOS") ||
            (ua.contains("Linux x86_64") && !ua.contains("Android")))
        if (name.isEmpty()) return err(tr("Please enter your name", "اكتب اسمك"))
        if (state == ExamState.ENDED) return err(tr("This exam has already ended", "انتهى هذا الامتحان"))

        val existingId = if (device.isNotEmpty()) byDevice[device] else null
        val existing = if (existingId != null) students[existingId] else null
        if (existing != null) {
            if (existing.removed) return err(tr("Your teacher removed you from this exam", "استبعدك المعلم من هذا الامتحان"))
            if (existing.submitted) return err(tr("You already submitted this exam", "لقد سلّمت هذا الامتحان مسبقًا"))
            existing.name = name
            if (web) {
                existing.web = true
                if (existing.platform != "pcweb") existing.platform = body.optString("client")
            }
            existing.lastSeen = System.currentTimeMillis()
            val b = existing.battery
            val wasOff = existing.shutdown || (b in 0..5 && !existing.charging)
            existing.shutdown = false
            existing.offlineNoted = false
            if (wasOff) addEvent(
                existing, "rejoin", if (state == ExamState.RUNNING) "notice" else "info",
                tr("Rejoined after the phone switched off (battery)", "عاد للانضمام بعد انطفاء الهاتف (البطارية)")
            ) else addEvent(
                existing, "rejoin",
                if (state == ExamState.RUNNING) "warning" else "info",
                tr("Rejoined the exam (app or page was closed or reloaded)", "عاد للانضمام (أُغلق التطبيق أو أُعيد تحميل الصفحة)")
            )
            return ok().put("id", existing.id).put("title", cfg.title).put("lang", cfg.lang)
        }
        if (students.size >= 300) return err(tr("Too many students in this session", "عدد الطلاب في هذه الجلسة كبير جدًا"))

        val n = cfg.questions.size
        val qOrder = (0 until n).toMutableList()
        if (cfg.shuffleQuestions) qOrder.shuffle()
        val optOrder = HashMap<Int, List<Int>>()
        for (i in 0 until n) {
            val o = cfg.questions[i].options.indices.toMutableList()
            if (cfg.shuffleAnswers) o.shuffle()
            optOrder[i] = o
        }
        val id = UUID.randomUUID().toString().replace("-", "").take(12)
        val s = StudentRec(id, name, device, qOrder, optOrder)
        s.web = web
        if (web) s.platform = if (pcBrowser) "pcweb" else client
        val duplicate = students.values.any { !it.removed && it.name.equals(name, ignoreCase = true) }
        students[id] = s
        if (device.isNotEmpty()) byDevice[device] = id
        if (duplicate) {
            addEvent(s, "duplicate_name", "warning", tr("Another phone already joined with this name", "انضم هاتف آخر بنفس الاسم"))
        } else {
            addEvent(s, "join", "info", tr("Joined", "انضم"))
        }
        if (pcBrowser) {
            addEvent(s, "pc_browser", "warning", tr(
                "Joined from a computer's web browser, not the locked exam app",
                "انضم من متصفح حاسوب وليس من تطبيق الامتحان المقفل"
            ))
        }
        return ok().put("id", id).put("title", cfg.title).put("lang", cfg.lang)
    }

    private fun sync(body: JSONObject, submit: Boolean): JSONObject {
        val s = students[body.optString("id")] ?: return unknown()
        s.lastSeen = System.currentTimeMillis()
        s.offlineNoted = false
        s.pinned = body.optBoolean("pinned", false)
        if (body.has("battery")) {
            s.battery = body.optInt("battery", -1)
            s.charging = body.optBoolean("charging", false)
        }
        val client = body.optString("client")
        if (client == "web" || client == "windows") {
            s.web = true
            if (s.platform != "pcweb") s.platform = client
        }
        if (s.removed) return statusOf(s)
        applyEvents(s, body.optJSONArray("events"))
        applyAnswers(s, body.optJSONObject("answers"))
        applyTexts(s, body.optJSONObject("texts"))
        if (submit && !s.submitted && state == ExamState.RUNNING) {
            s.submitted = true
            s.submittedAt = System.currentTimeMillis()
            s.locked = false
            val total = config?.questions?.size ?: 0
            s.events.add(EventRec(
                s.submittedAt, "submit", "info",
                tr("Submitted (${answeredCount(s)}/$total answered)", "سلّم (أجاب عن ${answeredCount(s)} من $total)")
            ))
        }
        return statusOf(s)
    }

    private fun exam(body: JSONObject): JSONObject {
        val s = students[body.optString("id")] ?: return unknown()
        val cfg = config ?: return err("No exam")
        if (s.removed) return err("Removed")
        if (state != ExamState.RUNNING) return err(tr("The exam is not open", "الامتحان غير مفتوح"))
        val arr = JSONArray()
        for ((k, qi) in s.qOrder.withIndex()) {
            val q = cfg.questions[qi]
            val opts = JSONArray()
            for (oi in s.optOrder[qi] ?: q.options.indices.toList()) {
                opts.put(JSONObject().put("oid", oi).put("text", q.options[oi]))
            }
            val qo = JSONObject().put("qid", qi).put("n", k + 1).put("text", q.text).put("options", opts)
            if (q.written) qo.put("type", "written")
            if (q.image != null) qo.put("img", "/img/" + q.image)
            arr.put(qo)
        }
        val ans = JSONObject()
        for ((k, v) in s.answers) ans.put(k.toString(), v)
        val texts = JSONObject()
        for ((k, v) in s.texts) texts.put(k.toString(), v)
        return ok().put("title", cfg.title).put("questions", arr).put("answers", ans).put("texts", texts).put("lang", cfg.lang)
    }

    // ---------------------------------------------------------------- raw HTTP

    private fun writeResponse(out: OutputStream, status: String, type: String, bytes: ByteArray, cache: String) {
        val head = "HTTP/1.1 $status\r\n" +
            "Content-Type: $type\r\n" +
            "Content-Length: ${bytes.size}\r\n" +
            "Cache-Control: $cache\r\n" +
            "Access-Control-Allow-Origin: *\r\n" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray(StandardCharsets.ISO_8859_1))
        out.write(bytes)
        out.flush()
    }

    private fun serveGet(path: String, out: OutputStream) {
        if (path == "/" || path == "/index.html" || path == "/exam") {
            val page = webPage
            if (page != null) {
                writeResponse(out, "200 OK", "text/html; charset=utf-8", page, "no-store")
                return
            }
        }
        if (path.startsWith("/img/")) {
            val name = path.removePrefix("/img/")
            val dir = imagesDir
            if (dir != null && safeName.matches(name)) {
                val f = File(dir, name)
                if (f.isFile) {
                    val type = if (name.endsWith(".png", ignoreCase = true)) "image/png" else "image/jpeg"
                    writeResponse(out, "200 OK", type, f.readBytes(), "max-age=3600")
                    return
                }
            }
        }
        writeResponse(out, "404 Not Found", "text/plain; charset=utf-8", "Not found".toByteArray(), "no-store")
    }

    private fun handle(socket: Socket) {
        try {
            socket.use { s ->
                s.soTimeout = 10_000
                val input = s.getInputStream().buffered()
                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0].uppercase()
                val target = parts[1]
                var contentLength = 0
                var userAgent = ""
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0 && line.substring(0, idx).trim().equals("Content-Length", ignoreCase = true)) {
                        contentLength = line.substring(idx + 1).trim().toIntOrNull() ?: 0
                    }
                    if (idx > 0 && line.substring(0, idx).trim().equals("User-Agent", ignoreCase = true)) {
                        userAgent = line.substring(idx + 1).trim().take(300)
                    }
                }
                if (contentLength < 0 || contentLength > 2_000_000) return
                val bodyBytes = ByteArray(contentLength)
                var off = 0
                while (off < contentLength) {
                    val r = input.read(bodyBytes, off, contentLength - off)
                    if (r < 0) break
                    off += r
                }
                val bodyText = String(bodyBytes, 0, off, StandardCharsets.UTF_8)
                val path = target.substringBefore('?')
                if (method == "GET" && path != "/ping") {
                    serveGet(path, s.getOutputStream())
                    return
                }
                val body = try {
                    if (bodyText.isBlank()) JSONObject() else JSONObject(bodyText)
                } catch (e: Exception) {
                    JSONObject()
                }
                val query = target.substringAfter('?', "")
                if (query.isNotEmpty()) {
                    for (pair in query.split('&')) {
                        val k = pair.substringBefore('=')
                        val v = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                        if (k.isNotEmpty() && !body.has(k)) body.put(k, v)
                    }
                }
                body.put("_ua", userAgent)
                val response = try {
                    route(path, body)
                } catch (e: Exception) {
                    err(e.message ?: "Server error")
                }
                writeResponse(
                    s.getOutputStream(), "200 OK", "application/json; charset=utf-8",
                    response.toString().toByteArray(StandardCharsets.UTF_8), "no-store"
                )
            }
        } catch (ignored: Exception) {
        }
    }

    private fun readLine(input: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b == -1) {
                return if (buf.size() == 0) null else String(buf.toByteArray(), StandardCharsets.ISO_8859_1)
            }
            if (b == '\n'.code) break
            if (b != '\r'.code) buf.write(b)
            if (buf.size() > 16_384) throw IOException("Header line too long")
        }
        return String(buf.toByteArray(), StandardCharsets.ISO_8859_1)
    }

    private fun csv(s: String): String {
        return if (s.contains(',') || s.contains('"') || s.contains('\n') || s.contains('\r')) {
            "\"" + s.replace("\"", "\"\"") + "\""
        } else s
    }
}
