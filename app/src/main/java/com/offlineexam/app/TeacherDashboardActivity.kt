package com.offlineexam.app

import android.content.ContentValues
import android.content.Intent
import android.graphics.Color
import android.media.AudioManager
import android.media.ToneGenerator
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.BarcodeFormat
import com.journeyapps.barcodescanner.BarcodeEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TeacherDashboardActivity : AppCompatActivity() {
    private val ui = Handler(Looper.getMainLooper())
    private lateinit var stateText: TextView
    private lateinit var timerText: TextView
    private lateinit var countsText: TextView
    private lateinit var addrText: TextView
    private lateinit var qrImage: ImageView
    private lateinit var nextAddrBtn: View
    private lateinit var controls: LinearLayout
    private lateinit var alertsBox: LinearLayout
    private lateinit var studentsBox: LinearLayout

    private var addresses: List<String> = emptyList()
    private var addrIndex = 0
    private var lastStudentsSig = ""
    private var lastAlertSeq = -1
    private var lastViolationSeq = -1
    private var lastState: ExamState? = null
    private var tickCount = 0
    private var resultsSaved = false

    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var tone: ToneGenerator? = null
    private val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.US)

    private val refresher = object : Runnable {
        override fun run() {
            render()
            ui.postDelayed(this, 1000)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!ExamServer.running) {
            finish()
            return
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        Lang.init(this)
        title = t("Exam control", "إدارة الامتحان")
        val (scroll, col) = page()

        // --- status
        val head = card()
        val info = ExamServer.info()
        head.add(label(info.title, 20f, C.TEXT, bold = true), 0)
        head.add(label(t("${info.totalQuestions} questions · ${info.durationMin} minutes", "${info.totalQuestions} سؤالًا · ${info.durationMin} دقيقة"), 14f, C.GRAY), 2)
        stateText = label("", 16f, C.TEXT, bold = true)
        head.add(stateText, 10)
        timerText = label("", 34f, C.PRIMARY, bold = true)
        head.add(timerText, 2)
        countsText = label("", 14f, C.GRAY)
        head.add(countsText, 6)
        col.add(head, 12)

        // --- controls
        controls = column()
        col.add(controls, 8)

        // --- join card
        val join = card()
        join.add(label(t("How students join", "كيف ينضم الطلاب"), 16f, C.TEXT, bold = true), 0)
        join.add(
            label(
                t(
                    "1. Students connect to the same Wi-Fi as this phone (your hotspot or the router). " +
                        "If their phone says \"No internet\", they choose \"Stay connected\".\n" +
                        "2. Android: open Offline Exam → I'm a student → type their name → scan this code.\n" +
                        "3. iPhone: open the Camera, scan this code and tap the link. The exam opens in Safari.\n" +
                    "4. Windows PC: open Offline Exam → I'm a student → pick this teacher or type the address below.",
                    "1. يتصل الطلاب بنفس شبكة الواي فاي لهذا الهاتف (نقطة الاتصال أو الراوتر). " +
                        "إذا ظهر \"لا يوجد إنترنت\" يختارون \"البقاء متصلًا\".\n" +
                        "2. أندرويد: افتح التطبيق ← أنا طالب ← اكتب الاسم ← امسح هذا الرمز.\n" +
                        "3. آيفون: افتح الكاميرا، امسح هذا الرمز واضغط الرابط. يفتح الامتحان في Safari.\n" +
                        "4. حاسوب ويندوز: افتح التطبيق ← أنا طالب ← اختر هذا المعلم أو اكتب العنوان أدناه."
                ),
                14f, C.GRAY
            ), 6
        )
        qrImage = ImageView(this)
        qrImage.adjustViewBounds = true
        val qrLp = LinearLayout.LayoutParams(dp(250), dp(250))
        qrLp.gravity = Gravity.CENTER_HORIZONTAL
        qrLp.topMargin = dp(12)
        join.addView(qrImage, qrLp)
        addrText = label("", 18f, C.TEXT, bold = true)
        addrText.gravity = Gravity.CENTER
        join.add(addrText, 6)
        val addrRow = LinearLayout(this)
        addrRow.orientation = LinearLayout.HORIZONTAL
        val refreshBtn = button(t("Refresh", "تحديث"), C.GRAY) { refreshAddresses() }
        nextAddrBtn = button(t("Try other address", "عنوان آخر"), C.GRAY) {
            if (addresses.isNotEmpty()) {
                addrIndex = (addrIndex + 1) % addresses.size
                showAddress()
            }
        }
        val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp.marginEnd = dp(8)
        addrRow.addView(refreshBtn, lp)
        addrRow.addView(nextAddrBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        join.add(addrRow, 10)
        col.add(join, 12)

        // --- alerts
        val alertsCard = card()
        alertsCard.add(label(t("🚨 Alerts", "🚨 التنبيهات"), 16f, C.TEXT, bold = true), 0)
        alertsBox = column()
        alertsCard.add(alertsBox, 6)
        col.add(alertsCard, 12)

        // --- students
        val studentsCard = card()
        studentsCard.add(label(t("Students (tap a name for details)", "الطلاب (اضغط على الاسم للتفاصيل)"), 16f, C.TEXT, bold = true), 0)
        studentsBox = column()
        studentsCard.add(studentsBox, 6)
        col.add(studentsCard, 12)

        setContentView(scroll)
        Lang.apply(this)
        acquireLocks()
        try {
            tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
        } catch (e: Exception) {
            tone = null
        }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = confirmClose()
        })

        refreshAddresses()
        ui.post(refresher)
    }

    override fun onDestroy() {
        ui.removeCallbacks(refresher)
        try { wakeLock?.release() } catch (e: Exception) { }
        try { wifiLock?.release() } catch (e: Exception) { }
        try { tone?.release() } catch (e: Exception) { }
        super.onDestroy()
    }

    // ------------------------------------------------------------------ rendering

    private fun render() {
        tickCount++
        if (addresses.isEmpty() && tickCount % 4 == 0) refreshAddresses()

        val info = ExamServer.info()
        when (info.state) {
            ExamState.WAITING -> {
                stateText.text = t("🟡 Waiting — students can join now", "🟡 بانتظار البدء — يمكن للطلاب الانضمام الآن")
                timerText.text = "${info.durationMin}:00"
                timerText.setTextColor(C.GRAY)
            }
            ExamState.RUNNING -> {
                stateText.text = t("🟢 Exam running", "🟢 الامتحان جارٍ")
                val r = info.remainingSec
                if (r <= 0) {
                    timerText.text = t("Time over…", "انتهى الوقت…")
                    timerText.setTextColor(C.RED)
                } else {
                    timerText.text = String.format(Locale.US, "%02d:%02d", r / 60, r % 60)
                    timerText.setTextColor(if (r < 60) C.RED else C.PRIMARY)
                }
            }
            ExamState.ENDED -> {
                stateText.text = t("🔴 Exam finished", "🔴 انتهى الامتحان")
                timerText.text = "00:00"
                timerText.setTextColor(C.GRAY)
            }
        }

        if (info.state != lastState) {
            val previous = lastState
            lastState = info.state
            buildControls(info.state)
            if (info.state == ExamState.ENDED && previous != null && !resultsSaved) {
                resultsSaved = true
                val uri = saveCsv(ExamServer.buildCsv())
                toast(if (uri != null) t("Results saved in your Downloads folder", "حُفظت النتائج في مجلد التنزيلات") else t("Exam finished. Tap \"Share results\" to keep them.", "انتهى الامتحان. اضغط \"مشاركة النتائج\" لحفظها."))
            }
        }

        val students = ExamServer.snapshot()
        val online = students.count { it.status == "Waiting" || it.status == "Answering" || it.status == "Paused" }
        val submitted = students.count { it.status == "Submitted" }
        val notPinned = students.count { !it.web && !it.pinned && (it.status == "Waiting" || it.status == "Answering") }
        countsText.text = t(
            "Joined ${students.size}  ·  Connected $online  ·  Submitted $submitted",
            "انضم ${students.size}  ·  متصل $online  ·  سلّم $submitted"
        ) + (if (notPinned > 0) t("  ·  Not pinned $notPinned", "  ·  غير مثبّت $notPinned") else "")

        val sig = students.joinToString("|") {
            "${it.id},${it.name},${it.status},${it.answered},${it.score},${it.violations},${it.warnings},${it.pinned},${it.web},${it.writtenGraded}"
        } + info.state.name
        if (sig != lastStudentsSig) {
            lastStudentsSig = sig
            studentsBox.removeAllViews()
            if (students.isEmpty()) {
                studentsBox.add(label(t("No students yet.", "لا يوجد طلاب بعد."), 14f, C.GRAY), 4)
            }
            for (s in students) studentsBox.add(studentRow(s, info), 6)
        }

        if (info.alertSeq != lastAlertSeq) {
            lastAlertSeq = info.alertSeq
            val alerts = ExamServer.alertsSnapshot()
            alertsBox.removeAllViews()
            if (alerts.isEmpty()) {
                alertsBox.add(label(t("No alerts. 👍", "لا توجد تنبيهات. 👍"), 14f, C.GRAY), 4)
            } else {
                for (a in alerts.takeLast(20).reversed()) {
                    val icon = when (a.severity) { "violation" -> "🔴"; "notice" -> "🔵"; else -> "🟠" }
                    val line = label("$icon ${timeFmt.format(Date(a.time))}  ${a.name}: ${a.text}", 14f, C.TEXT)
                    line.textDirection = View.TEXT_DIRECTION_LOCALE
                    alertsBox.add(line, 4)
                }
            }
        }
        if (info.violationSeq != lastViolationSeq) {
            if (lastViolationSeq >= 0 && info.violationSeq > lastViolationSeq) beep()
            lastViolationSeq = info.violationSeq
        }
    }

    private fun studentRow(s: StudentView, info: ServerInfo): View {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(12), dp(10), dp(12), dp(10))
        val bg = when {
            s.status == "Paused" || s.violations > 0 -> C.LIGHT_RED
            s.status == "Offline" || s.warnings > 0 -> C.LIGHT_ORANGE
            s.status == "Submitted" -> C.LIGHT_GREEN
            else -> Color.WHITE
        }
        row.background = rounded(bg, 10, C.LINE)

        val left = column()
        left.addView(label(s.name, 16f, C.TEXT, bold = true))
        val total = info.totalQuestions
        val detail = StringBuilder(statusIcon(s.status) + " " + ExamServer.statusText(s.status, Lang.ar))
        if (info.state != ExamState.WAITING) detail.append(t(" · ${s.answered}/$total answered", " · أجاب ${s.answered}/$total"))
        if (s.status == "Submitted") detail.append(t(" · score ${s.score}/$total", " · العلامة ${s.score}/$total"))
        if (s.status == "Submitted" && !s.writtenGraded && s.texts.values.any { it.isNotBlank() }) {
            detail.append(t(" · ✍ written to grade", " · ✍ إجابات كتابية للتصحيح"))
        }
        if (s.platform == "windows") detail.append(t(" · Windows PC", " · حاسوب ويندوز"))
        else if (s.platform == "pcweb") detail.append(t(" · ⚠ PC browser (not locked)", " · ⚠ متصفح حاسوب (غير مقفل)"))
        else if (s.web) detail.append(t(" · iPhone/Safari", " · آيفون/Safari"))
        else if (!s.pinned && (s.status == "Waiting" || s.status == "Answering")) detail.append(t(" · not pinned", " · غير مثبّت"))
        left.addView(label(detail.toString(), 13f, C.GRAY))
        row.addView(left, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))

        val count = s.violations + s.warnings
        if (count > 0) {
            val badge = label("⚠ $count", 14f, Color.WHITE, bold = true)
            badge.background = rounded(if (s.violations > 0) C.RED else C.ORANGE, 12)
            badge.setPadding(dp(10), dp(4), dp(10), dp(4))
            row.addView(badge)
        }
        row.setOnClickListener { showStudent(s.id) }
        return row
    }

    private fun statusIcon(status: String): String = when (status) {
        "Waiting" -> "⏳"
        "Answering" -> "✏️"
        "Paused" -> "⏸"
        "Submitted" -> "✅"
        "Offline" -> "📵"
        "Removed" -> "🚫"
        else -> "•"
    }

    private fun buildControls(state: ExamState) {
        controls.removeAllViews()
        when (state) {
            ExamState.WAITING -> {
                controls.add(button(t("▶  Start exam now", "▶  ابدأ الامتحان الآن"), C.GREEN) { confirmStart() }, 0)
            }
            ExamState.RUNNING -> {
                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                val lp = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                lp.marginEnd = dp(8)
                row.addView(button(t("+5 minutes", "+5 دقائق"), C.PRIMARY) {
                    ExamServer.addMinutes(5)
                    toast(t("Added 5 minutes", "أُضيفت 5 دقائق"))
                }, lp)
                row.addView(
                    button(t("■  End exam now", "■  أنهِ الامتحان الآن"), C.RED) { confirmEnd() },
                    LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                )
                controls.add(row, 0)
            }
            ExamState.ENDED -> {
                controls.add(label(t("Exam finished. All answers are collected.", "انتهى الامتحان. جُمعت كل الإجابات."), 15f, C.GREEN, bold = true), 0)
            }
        }
        controls.add(button(t("📤  Share / save results", "📤  مشاركة / حفظ النتائج"), C.GRAY) { shareResults() }, 8)
    }

    // ------------------------------------------------------------------ actions

    private fun confirmStart() {
        val n = ExamServer.snapshot().count { it.status == "Waiting" }
        AlertDialog.Builder(this)
            .setTitle(t("Start the exam?", "بدء الامتحان؟"))
            .setMessage(t("$n student(s) are waiting. The timer starts now. Late students can still join.", "$n طالب بانتظار البدء. يبدأ المؤقت الآن، ويمكن للمتأخرين الانضمام."))
            .setPositiveButton(t("Start", "ابدأ")) { _, _ -> ExamServer.startExam(); render() }
            .setNegativeButton(t("Cancel", "إلغاء"), null)
            .show()
    }

    private fun confirmEnd() {
        AlertDialog.Builder(this)
            .setTitle(t("End the exam now?", "إنهاء الامتحان الآن؟"))
            .setMessage(t("Everyone's saved answers will be submitted and the exam closes for all students.", "ستُرسل الإجابات المحفوظة لكل الطلاب ويُغلق الامتحان للجميع."))
            .setPositiveButton(t("End exam", "إنهاء")) { _, _ -> ExamServer.endExam(); render() }
            .setNegativeButton(t("Cancel", "إلغاء"), null)
            .show()
    }

    private fun showStudent(id: String) {
        val s = ExamServer.snapshot().firstOrNull { it.id == id } ?: return
        val msg = StringBuilder()
        msg.append(t("Status: ", "الحالة: ") + ExamServer.statusText(s.status, Lang.ar) + "\n")
        msg.append(t("Answered: ${s.answered}   Score: ${s.score}\n", "أجاب: ${s.answered}   العلامة: ${s.score}\n"))
        if (s.platform == "windows") msg.append(t("Device: Windows PC (locked exam window)\n\n", "الجهاز: حاسوب ويندوز (نافذة امتحان مقفلة)\n\n"))
        else if (s.web) msg.append(t("Device: iPhone / web browser (screenshots can't be detected)\n\n", "الجهاز: آيفون / متصفح (لا يمكن كشف لقطات الشاشة)\n\n"))
        else msg.append(t("Screen pinned: ", "الشاشة مثبّتة: ") + (if (s.pinned) t("yes", "نعم") else t("no", "لا")) + "\n\n")
        if (s.events.isEmpty()) msg.append(t("No events.", "لا توجد أحداث."))
        for (e in s.events.reversed()) {
            val icon = when (e.severity) {
                "violation" -> "🔴"
                "warning" -> "🟠"
                "notice" -> "🔵"
                else -> "⚪"
            }
            msg.append("$icon ${timeFmt.format(Date(e.time))}  ${e.text}\n")
        }
        val b = AlertDialog.Builder(this)
            .setTitle(s.name)
            .setMessage(msg.toString())
            .setNeutralButton(t("Close", "إغلاق"), null)
        val hasWritten = ExamServer.questions().any { it.written }
        if (s.locked) {
            b.setPositiveButton(t("Unlock exam", "فتح الامتحان")) { _, _ ->
                ExamServer.unlock(id)
                lastStudentsSig = ""
                render()
            }
        } else if (hasWritten) {
            b.setPositiveButton(t("✍ Grade written answers", "✍ تصحيح الإجابات الكتابية")) { _, _ -> gradeWritten(id) }
        }
        if (s.status != "Removed") {
            b.setNegativeButton(t("Remove", "استبعاد")) { _, _ ->
                AlertDialog.Builder(this)
                    .setTitle(t("Remove ${s.name}?", "استبعاد ${s.name}؟"))
                    .setMessage(t("Their exam will close. They won't be able to rejoin from the same phone.", "سيُغلق امتحانه ولن يستطيع الانضمام من نفس الهاتف."))
                    .setPositiveButton(t("Remove", "استبعاد")) { _, _ -> ExamServer.remove(id); render() }
                    .setNegativeButton(t("Cancel", "إلغاء"), null)
                    .show()
            }
        }
        b.show()
    }

    /** Shows each written answer of the student; the teacher ticks the correct ones. */
    private fun gradeWritten(id: String) {
        val s = ExamServer.snapshot().firstOrNull { it.id == id } ?: return
        val qs = ExamServer.questions()
        val idx = qs.indices.filter { qs[it].written }
        if (idx.isEmpty()) return
        val labels = idx.map { i ->
            val ans = s.texts[i]?.trim().orEmpty()
            val q = qs[i].text.replace('\n', ' ').take(80)
            val model = qs[i].model
            t("Q${i + 1}: ", "س${i + 1}: ") + q + "\n" +
                (if (model != null) t("Model answer: ", "الإجابة النموذجية: ") + model + "\n" else "") +
                "➜ " + ans.ifEmpty { t("(no answer)", "(بلا إجابة)") }
        }.toTypedArray<CharSequence>()
        val checked = BooleanArray(idx.size) { idx[it] in s.writtenOk }
        AlertDialog.Builder(this)
            .setTitle(t("${s.name}: tick the correct answers", "${s.name}: علّم الإجابات الصحيحة"))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(t("Save", "حفظ")) { _, _ ->
                val ok = HashSet<Int>()
                for (k in idx.indices) if (checked[k]) ok.add(idx[k])
                ExamServer.gradeWritten(id, ok)
                lastStudentsSig = ""
                render()
                toast(t("Saved. Score updated.", "حُفظ التصحيح وتحدّثت العلامة."))
            }
            .setNegativeButton(t("Cancel", "إلغاء"), null)
            .show()
    }

    private fun confirmClose() {
        AlertDialog.Builder(this)
            .setTitle(t("Close this exam session?", "إغلاق جلسة الامتحان؟"))
            .setMessage(t("Students will be disconnected and the results on this phone will be cleared. Save the results first if you need them.", "سينقطع اتصال الطلاب وتُمسح النتائج من هذا الهاتف. احفظ النتائج أولًا إن كنت تحتاجها."))
            .setPositiveButton(t("Close session", "إغلاق الجلسة")) { _, _ ->
                ExamServer.stop()
                finish()
            }
            .setNeutralButton(t("Save results", "حفظ النتائج")) { _, _ -> shareResults() }
            .setNegativeButton(t("Cancel", "إلغاء"), null)
            .show()
    }

    private fun shareResults() {
        val csv = ExamServer.buildCsv()
        val uri = saveCsv(csv)
        val send = Intent(Intent.ACTION_SEND)
        if (uri != null) {
            send.type = "text/csv"
            send.putExtra(Intent.EXTRA_STREAM, uri)
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            toast(t("Saved in Downloads. You can also send it:", "حُفظت في التنزيلات. يمكنك أيضًا إرسالها:"))
        } else {
            send.type = "text/plain"
            send.putExtra(Intent.EXTRA_TEXT, csv)
        }
        send.putExtra(Intent.EXTRA_SUBJECT, t("Exam results", "نتائج الامتحان"))
        try {
            startActivity(Intent.createChooser(send, t("Send results", "إرسال النتائج")))
        } catch (e: Exception) {
            toast(t("No app available to share the results", "لا يوجد تطبيق لمشاركة النتائج"))
        }
    }

    /** Saves the CSV (opens in Excel / Google Sheets) to the Downloads folder. Android 10+ only. */
    private fun saveCsv(csv: String): Uri? {
        if (Build.VERSION.SDK_INT < 29 || csv.isEmpty()) return null
        return try {
            val name = "exam_results_" + SimpleDateFormat("yyyy-MM-dd_HH-mm-ss", Locale.US).format(Date()) + ".csv"
            val values = ContentValues()
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            values.put(MediaStore.MediaColumns.MIME_TYPE, "text/csv")
            values.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
            contentResolver.openOutputStream(uri)?.use { out ->
                out.write(byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())) // UTF-8 BOM so Excel shows Arabic names
                out.write(csv.toByteArray(Charsets.UTF_8))
            }
            uri
        } catch (e: Exception) {
            null
        }
    }

    private fun refreshAddresses() {
        val list = Net.localAddresses()
        if (list != addresses) {
            addresses = list
            addrIndex = 0
        }
        showAddress()
    }

    private fun showAddress() {
        if (addresses.isEmpty()) {
            qrImage.setImageBitmap(null)
            qrImage.visibility = View.GONE
            addrText.setTextColor(C.RED)
            addrText.text = t("No network found.\nTurn on your hotspot, or connect this phone to the router's Wi-Fi.", "لا توجد شبكة.\nشغّل نقطة الاتصال أو اتصل بشبكة الراوتر.")
            nextAddrBtn.visibility = View.GONE
            return
        }
        val addr = addresses[addrIndex]
        addrText.setTextColor(C.TEXT)
        addrText.text = t("Address: ", "العنوان: ") + addr
        nextAddrBtn.visibility = if (addresses.size > 1) View.VISIBLE else View.GONE
        qrImage.visibility = View.VISIBLE
        try {
            val bmp = BarcodeEncoder().encodeBitmap("http://$addr/", BarcodeFormat.QR_CODE, 600, 600)
            qrImage.setImageBitmap(bmp)
        } catch (e: Exception) {
            qrImage.visibility = View.GONE
        }
    }

    private fun acquireLocks() {
        try {
            val pm = getSystemService(PowerManager::class.java)!!
            val wl = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "OfflineExam:server")
            wl.setReferenceCounted(false)
            wl.acquire(8 * 60 * 60 * 1000L)
            wakeLock = wl
        } catch (e: Exception) {
        }
        try {
            val wm = applicationContext.getSystemService(WifiManager::class.java)!!
            @Suppress("DEPRECATION")
            val wf = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "OfflineExam:wifi")
            wf.setReferenceCounted(false)
            wf.acquire()
            wifiLock = wf
        } catch (e: Exception) {
        }
    }

    private fun beep() {
        try {
            tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
        } catch (e: Exception) {
        }
    }
}
