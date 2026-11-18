package com.offlineexam.app

import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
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
    var web = false   // joined from a web browser (e.g. iPhone Safari)
    val answers = HashMap<Int, Int>()
    val events = ArrayList<EventRec>()
    var violations = 0
    var warnings = 0
}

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
    val web: Boolean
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
 */
object ExamServer {
    const val PORT = 8080
    private const val GRACE_MS = 10_000L      // extra time to receive auto-submitted answers
    private const val OFFLINE_MS = 8_000L     // no contact for this long = "Offline"

    private val lock = Any()
    private var config: ExamConfig? = null
    private var state = ExamState.WAITING
    private var endAt = 0L
    private val students = LinkedHashMap<String, StudentRec>()
    private val byDevice = HashMap<String, String>()
    private val alerts = ArrayList<Alert>()
    private var alertSeq = 0
    private var violationSeq = 0

    @Volatile private var serverSocket: ServerSocket? = null
    /** The Safari / web-browser exam page (loaded from assets/exam.html). */
    @Volatile var webPage: ByteArray? = null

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
            if (state == ExamState.RUNNING) endLocked("Exam ended by the teacher — saved answers submitted")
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
            s.events.add(EventRec(System.currentTimeMillis(), "unlock", "info", "Unlocked by the teacher"))
        }
    }

    fun remove(id: String) {
        synchronized(lock) {
            val s = students[id] ?: return
            s.removed = true
            s.locked = false
            s.events.add(EventRec(System.currentTimeMillis(), "removed", "info", "Removed by the teacher"))
        }
    }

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
                s.id, s.name, statusLabel(s, now), s.answers.size, score(s),
                s.violations, s.warnings, s.pinned, s.locked, ArrayList(s.events), s.web
            )
        }
    }

    fun alertsSnapshot(): List<Alert> = synchronized(lock) { ArrayList(alerts) }

    fun buildCsv(): String = synchronized(lock) {
        val cfg = config ?: return@synchronized ""
        val now = System.currentTimeMillis()
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        val total = cfg.questions.size
        val sb = StringBuilder()
        val header = mutableListOf(
            "Name", "Score", "Total", "Percent", "Status", "Submitted at",
            "Violations", "Warnings", "Alerts"
        )
        for (i in 0 until total) header.add("Q${i + 1}")
        sb.append(header.joinToString(",") { csv(it) }).append("\r\n")

        for (s in students.values) {
            val sc = score(s)
            val row = mutableListOf(
                s.name,
                sc.toString(),
                total.toString(),
                if (total > 0) "${(sc * 100.0 / total).roundToInt()}%" else "",
                statusLabel(s, now),
                if (s.submittedAt > 0) fmt.format(Date(s.submittedAt)) else "",
                s.violations.toString(),
                s.warnings.toString(),
                s.events.filter { it.severity != "info" }
                    .joinToString(" | ") { "${fmt.format(Date(it.time))} ${it.text}" }
            )
            for (i in 0 until total) {
                val a = s.answers[i]
                row.add(
                    if (a == null) "" else {
                        val letter = ('A' + a).toString()
                        if (a == cfg.questions[i].correct) "$letter ✓" else letter
                    }
                )
            }
            sb.append(row.joinToString(",") { csv(it) }).append("\r\n")
        }
        val key = mutableListOf("ANSWER KEY", "", "", "", "", "", "", "", "")
        for (q in cfg.questions) key.add(('A' + q.correct).toString())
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
        if (state == ExamState.RUNNING && System.currentTimeMillis() >= endAt + GRACE_MS) {
            endLocked("Time over — saved answers submitted automatically")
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
            if (q in cfg.questions.indices && cfg.questions[q].correct == o) n++
        }
        return n
    }

    private fun addEvent(s: StudentRec, type: String, severity: String, text: String) {
        val now = System.currentTimeMillis()
        val sev = if (severity == "warning" || severity == "violation") severity else "info"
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
            if (q in cfg.questions.indices && o in cfg.questions[q].options.indices) {
                s.answers[q] = o
            }
        }
    }

    private fun applyEvents(s: StudentRec, events: JSONArray?) {
        if (events == null) return
        for (i in 0 until events.length()) {
            val e = events.optJSONObject(i) ?: continue
            addEvent(s, e.optString("type"), e.optString("severity", "info"), e.optString("text"))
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
        if (s.submitted && cfg?.showScore == true) o.put("score", score(s))
        return o
    }

    // ---------------------------------------------------------------- request handlers

    private fun route(path: String, body: JSONObject): JSONObject = synchronized(lock) {
        tickLocked()
        when (path) {
            "/ping" -> ok().put("title", config?.title ?: "")
            "/join" -> join(body)
            "/sync" -> sync(body, submit = false)
            "/submit" -> sync(body, submit = true)
            "/exam" -> exam(body)
            else -> err("Not found")
        }
    }

    private fun join(body: JSONObject): JSONObject {
        val cfg = config ?: return err("No exam is running")
        val name = body.optString("name").trim().take(60)
        val device = body.optString("device").trim().take(80)
        if (name.isEmpty()) return err("Please enter your name")
        if (state == ExamState.ENDED) return err("This exam has already ended")

        val existingId = if (device.isNotEmpty()) byDevice[device] else null
        val existing = if (existingId != null) students[existingId] else null
        if (existing != null) {
            if (existing.removed) return err("Your teacher removed you from this exam")
            if (existing.submitted) return err("You already submitted this exam")
            existing.name = name
            if (body.optString("client") == "web") existing.web = true
            existing.lastSeen = System.currentTimeMillis()
            addEvent(
                existing, "rejoin",
                if (state == ExamState.RUNNING) "warning" else "info",
                "Rejoined the exam (app was closed or restarted)"
            )
            return ok().put("id", existing.id).put("title", cfg.title)
        }
        if (students.size >= 300) return err("Too many students in this session")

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
        s.web = body.optString("client") == "web"
        val duplicate = students.values.any { !it.removed && it.name.equals(name, ignoreCase = true) }
        students[id] = s
        if (device.isNotEmpty()) byDevice[device] = id
        if (duplicate) {
            addEvent(s, "duplicate_name", "warning", "Another phone already joined with this name")
        } else {
            addEvent(s, "join", "info", "Joined")
        }
        return ok().put("id", id).put("title", cfg.title)
    }

    private fun sync(body: JSONObject, submit: Boolean): JSONObject {
        val s = students[body.optString("id")] ?: return unknown()
        s.lastSeen = System.currentTimeMillis()
        s.pinned = body.optBoolean("pinned", false)
        if (s.removed) return statusOf(s)
        applyEvents(s, body.optJSONArray("events"))
        applyAnswers(s, body.optJSONObject("answers"))
        if (submit && !s.submitted && state == ExamState.RUNNING) {
            s.submitted = true
            s.submittedAt = System.currentTimeMillis()
            s.locked = false
            val total = config?.questions?.size ?: 0
            s.events.add(
                EventRec(s.submittedAt, "submit", "info", "Submitted (${s.answers.size}/$total answered)")
            )
        }
        return statusOf(s)
    }

    private fun exam(body: JSONObject): JSONObject {
        val s = students[body.optString("id")] ?: return unknown()
        val cfg = config ?: return err("No exam")
        if (s.removed) return err("Removed")
        if (state != ExamState.RUNNING) return err("The exam is not open")
        val arr = JSONArray()
        for ((k, qi) in s.qOrder.withIndex()) {
            val q = cfg.questions[qi]
            val opts = JSONArray()
            for (oi in s.optOrder[qi] ?: q.options.indices.toList()) {
                opts.put(JSONObject().put("oid", oi).put("text", q.options[oi]))
            }
            arr.put(
                JSONObject().put("qid", qi).put("n", k + 1).put("text", q.text).put("options", opts)
            )
        }
        val ans = JSONObject()
        for ((k, v) in s.answers) ans.put(k.toString(), v)
        return ok().put("title", cfg.title).put("questions", arr).put("answers", ans)
    }

    // ---------------------------------------------------------------- raw HTTP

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
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0 && line.substring(0, idx).trim().equals("Content-Length", ignoreCase = true)) {
                        contentLength = line.substring(idx + 1).trim().toIntOrNull() ?: 0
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
                    val page = webPage
                    val isPage = path == "/" || path == "/index.html" || path == "/exam"
                    val bytes = if (isPage && page != null) page else "Not found".toByteArray(StandardCharsets.UTF_8)
                    val head = (if (isPage && page != null) "HTTP/1.1 200 OK\r\n" else "HTTP/1.1 404 Not Found\r\n") +
                        "Content-Type: " + (if (isPage) "text/html" else "text/plain") + "; charset=utf-8\r\n" +
                        "Content-Length: ${bytes.size}\r\n" +
                        "Cache-Control: no-store\r\n" +
                        "Connection: close\r\n\r\n"
                    val out = s.getOutputStream()
                    out.write(head.toByteArray(StandardCharsets.ISO_8859_1))
                    out.write(bytes)
                    out.flush()
                    return
                }
                val body = try {
                    if (bodyText.isBlank()) JSONObject() else JSONObject(bodyText)
                } catch (e: Exception) {
                    JSONObject()
                }
                // Allow ?id=... in the URL as well (handy for testing in a browser)
                val query = target.substringAfter('?', "")
                if (query.isNotEmpty()) {
                    for (pair in query.split('&')) {
                        val k = pair.substringBefore('=')
                        val v = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8")
                        if (k.isNotEmpty() && !body.has(k)) body.put(k, v)
                    }
                }
                val response = try {
                    route(path, body)
                } catch (e: Exception) {
                    err(e.message ?: "Server error")
                }
                val bytes = response.toString().toByteArray(StandardCharsets.UTF_8)
                val out = s.getOutputStream()
                val head = "HTTP/1.1 200 OK\r\n" +
                    "Content-Type: application/json; charset=utf-8\r\n" +
                    "Content-Length: ${bytes.size}\r\n" +
                    "Connection: close\r\n" +
                    "Access-Control-Allow-Origin: *\r\n\r\n"
                out.write(head.toByteArray(StandardCharsets.ISO_8859_1))
                out.write(bytes)
                out.flush()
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
