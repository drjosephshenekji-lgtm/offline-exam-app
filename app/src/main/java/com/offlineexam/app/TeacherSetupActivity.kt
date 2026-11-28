package com.offlineexam.app

import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Rect
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.CheckBox
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.TextView
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

class TeacherSetupActivity : AppCompatActivity() {
    private lateinit var titleEt: EditText
    private lateinit var durationEt: EditText
    private lateinit var questionsEt: EditText
    private lateinit var shuffleQ: CheckBox
    private lateinit var shuffleA: CheckBox
    private lateinit var pauseCb: CheckBox
    private lateinit var showScoreCb: CheckBox
    private lateinit var langEn: RadioButton
    private lateinit var langAr: RadioButton
    private lateinit var resultText: TextView
    private lateinit var thumbs: LinearLayout
    private var pendingQuestion = -1
    private val prefs by lazy { getSharedPreferences("teacher", MODE_PRIVATE) }
    private val imagesDir by lazy { File(filesDir, "images").apply { mkdirs() } }

    private val pickImage = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        val q = pendingQuestion
        if (uri != null && q >= 0) {
            resultText.setTextColor(C.GRAY)
            resultText.text = t("Preparing the picture…", "جارٍ تجهيز الصورة…")
            thread {
                val name = try { saveImage(uri) } catch (e: Exception) { null }
                runOnUiThread {
                    if (name == null) {
                        resultText.setTextColor(C.RED)
                        resultText.text = t("❌ Couldn't read that picture. Try another one.", "❌ تعذّرت قراءة الصورة. جرّب صورة أخرى.")
                    } else {
                        setImageLine(q, name)
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.init(this)
        title = t("Create exam", "إنشاء امتحان")
        val (scroll, col) = page()

        val basics = card()
        basics.add(label(t("Exam title", "عنوان الامتحان"), 14f, C.GRAY, bold = true), 0)
        val defTitle = t("My exam", "امتحاني")
        titleEt = field(prefs.getString("title", defTitle) ?: defTitle)
        titleEt.setSingleLine()
        basics.add(titleEt, 4)
        basics.add(label(t("Time limit (minutes)", "المدة (بالدقائق)"), 14f, C.GRAY, bold = true), 14)
        durationEt = field(prefs.getInt("duration", 20).toString())
        durationEt.inputType = InputType.TYPE_CLASS_NUMBER
        basics.add(durationEt, 4)
        col.add(basics, 12)

        val settings = card()
        settings.add(label(t("Settings", "الإعدادات"), 16f, C.TEXT, bold = true), 0)
        shuffleQ = check(t("Shuffle question order for each student", "ترتيب عشوائي للأسئلة لكل طالب"), prefs.getBoolean("shuffleQ", true))
        shuffleA = check(t("Shuffle answer order for each student", "ترتيب عشوائي للإجابات لكل طالب"), prefs.getBoolean("shuffleA", true))
        pauseCb = check(t("Pause a student's exam when they cheat (you unlock it)", "إيقاف امتحان الطالب عند الغش (وأنت تفتحه)"), prefs.getBoolean("pause", true))
        showScoreCb = check(t("Show students their score after they submit", "إظهار العلامة للطالب بعد التسليم"), prefs.getBoolean("showScore", false))
        for (c in listOf(shuffleQ, shuffleA, pauseCb, showScoreCb)) settings.add(c, 6)

        settings.add(label(t("Exam language (students' iPhone page, alerts and results)", "لغة الامتحان (صفحة الآيفون والتنبيهات والنتائج)"), 14f, C.GRAY, bold = true), 14)
        val group = RadioGroup(this)
        group.orientation = RadioGroup.HORIZONTAL
        langEn = RadioButton(this)
        langEn.id = android.view.View.generateViewId()
        langEn.text = "English"
        langEn.textSize = 15f
        langAr = RadioButton(this)
        langAr.id = android.view.View.generateViewId()
        langAr.text = "العربية"
        langAr.textSize = 15f
        group.addView(langEn)
        group.addView(langAr)
        val examLang = prefs.getString("examLang", if (Lang.ar) "ar" else "en")
        if (examLang == "ar") langAr.isChecked = true else langEn.isChecked = true
        settings.add(group, 4)
        col.add(settings, 12)

        val qCard = card()
        qCard.add(label(t("Questions", "الأسئلة"), 16f, C.TEXT, bold = true), 0)
        qCard.add(
            label(
                t(
                    "Write each question, then its answers on separate lines starting with a) b) c) d). " +
                        "Put a star * after the correct answer. Leave a blank line between questions.\n\n" +
                        "Pictures: tap \"Add picture\" and choose the question. A line like [img:img_123.jpg] appears under it — don't change that line.\n\n" +
                        "Written answers: put the line [written] under a question (no a) b) answers). Students type their answer; you grade it. " +
                        "You can add a model answer for yourself: [written: expected answer].\n\n" +
                        "Tip: ask Claude or Gemini: \"Write 20 multiple-choice questions about … in this format: " +
                        "question line, then a) b) c) d) answers, star * after the correct one.\" and paste the result here.",
                    "اكتب كل سؤال، ثم إجاباته في أسطر منفصلة تبدأ بـ أ) ب) ج) د). " +
                        "ضع نجمة * بعد الإجابة الصحيحة. اترك سطرًا فارغًا بين الأسئلة.\n\n" +
                        "الصور: اضغط \"إضافة صورة\" واختر السؤال. سيظهر تحته سطر مثل [img:img_123.jpg] — لا تغيّر هذا السطر.\n\n" +
                        "الإجابة الكتابية: ضع السطر [كتابي] تحت السؤال (دون إجابات أ) ب)). يكتب الطالب إجابته وأنت تصححها. " +
                        "يمكنك إضافة إجابة نموذجية لك: [كتابي: الإجابة المتوقعة].\n\n" +
                        "نصيحة: اطلب من Claude أو Gemini: \"اكتب 20 سؤال اختيار من متعدد عن … بهذا الشكل: " +
                        "سطر السؤال، ثم الإجابات أ) ب) ج) د)، ونجمة * بعد الإجابة الصحيحة.\" والصق النتيجة هنا."
                ),
                13f, C.GRAY
            ), 4
        )
        val sample = if (Lang.ar) QuestionParser.SAMPLE_AR else QuestionParser.SAMPLE
        questionsEt = field(prefs.getString("questions", sample) ?: sample)
        questionsEt.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        questionsEt.minLines = 12
        questionsEt.gravity = Gravity.TOP or Gravity.START
        questionsEt.setSingleLine(false)
        qCard.add(questionsEt, 10)

        qCard.add(button(t("🖼  Add picture to a question", "🖼  إضافة صورة لسؤال"), C.PRIMARY) { pictureMenu() }, 10)
        qCard.add(button(t("✍  Add written-answer question", "✍  إضافة سؤال بإجابة كتابية"), C.PRIMARY) { addWrittenQuestion() }, 8)
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val checkBtn = button(t("Check questions", "فحص الأسئلة"), C.GRAY) { checkQuestions() }
        val exampleBtn = button(t("Load example", "تحميل مثال"), C.GRAY) { loadExample() }
        val lp1 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp1.marginEnd = dp(8)
        row.addView(checkBtn, lp1)
        row.addView(exampleBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        qCard.add(row, 8)
        resultText = label("", 14f, C.GRAY)
        qCard.add(resultText, 8)
        val hs = HorizontalScrollView(this)
        thumbs = LinearLayout(this)
        thumbs.orientation = LinearLayout.HORIZONTAL
        hs.addView(thumbs)
        qCard.add(hs, 6)
        col.add(qCard, 12)

        col.add(button(t("Open exam session ▶", "فتح جلسة الامتحان ◀"), C.GREEN) { openSession() }, 18)
        col.add(
            label(
                t(
                    "Before opening: turn on your phone's hotspot (up to ~10 students) or connect your phone " +
                        "to the classroom router's Wi-Fi (for 30+ students).",
                    "قبل الفتح: شغّل نقطة الاتصال في هاتفك (حتى نحو 10 طلاب) أو اتصل بشبكة راوتر الصف (لـ 30 طالبًا أو أكثر)."
                ),
                13f, C.GRAY
            ), 8
        )
        setContentView(scroll)
        Lang.apply(this)
        checkQuestions()
    }

    private fun field(text: String): EditText {
        val e = EditText(this)
        e.setText(text)
        e.textSize = 16f
        e.setTextColor(C.TEXT)
        e.background = rounded(Color.WHITE, 8, C.LINE)
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
        e.textDirection = android.view.View.TEXT_DIRECTION_FIRST_STRONG
        return e
    }

    private fun check(text: String, checked: Boolean): CheckBox {
        val c = CheckBox(this)
        c.text = text
        c.textSize = 15f
        c.setTextColor(C.TEXT)
        c.isChecked = checked
        return c
    }

    // ------------------------------------------------------------------ checking

    /** Parses the questions and also makes sure every picture file still exists. */
    private fun parseAll(): ParseResult {
        val r = QuestionParser.parse(questionsEt.text.toString())
        if (r.error != null) return r
        for ((i, q) in r.questions.withIndex()) {
            val img = q.image ?: continue
            if (!File(imagesDir, img).isFile) {
                return ParseResult(
                    r.questions,
                    t(
                        "Question ${i + 1}: its picture is missing on this phone. Add the picture again, or delete the line [img:$img].",
                        "السؤال ${i + 1}: صورته غير موجودة على هذا الهاتف. أضف الصورة من جديد أو احذف السطر [img:$img]."
                    ),
                    r.insertLines, r.imageLines
                )
            }
        }
        return r
    }

    private fun checkQuestions() {
        val r = parseAll()
        thumbs.removeAllViews()
        if (r.error != null) {
            resultText.setTextColor(C.RED)
            resultText.text = "❌ ${r.error}"
            return
        }
        val withImg = r.questions.count { it.image != null }
        val written = r.questions.count { it.written }
        resultText.setTextColor(C.GREEN)
        val extras = ArrayList<String>()
        if (withImg > 0) extras.add(t("$withImg with pictures", "$withImg بصور"))
        if (written > 0) extras.add(t("$written written", "$written كتابية"))
        resultText.text = t("✅ ${r.questions.size} questions ready", "✅ ${r.questions.size} سؤالًا جاهزًا") +
            (if (extras.isEmpty()) "" else " (" + extras.joinToString(t(", ", "، ")) + ")")
        for ((i, q) in r.questions.withIndex()) {
            val img = q.image ?: continue
            val bmp = loadThumb(File(imagesDir, img)) ?: continue
            val box = column()
            box.gravity = Gravity.CENTER_HORIZONTAL
            val iv = ImageView(this)
            iv.setImageBitmap(bmp)
            iv.scaleType = ImageView.ScaleType.CENTER_CROP
            iv.background = rounded(Color.WHITE, 6, C.LINE)
            box.addView(iv, LinearLayout.LayoutParams(dp(72), dp(72)))
            box.addView(label(t("Q${i + 1}", "س${i + 1}"), 12f, C.GRAY))
            box.setOnClickListener {
                val full = BitmapFactory.decodeFile(File(imagesDir, img).absolutePath)
                if (full != null) ZoomImageView.show(this, full, secure = false)
            }
            val lp = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
            lp.marginEnd = dp(8)
            thumbs.addView(box, lp)
        }
    }

    private fun loadThumb(f: File): Bitmap? {
        return try {
            val o = BitmapFactory.Options()
            o.inSampleSize = 4
            BitmapFactory.decodeFile(f.absolutePath, o)
        } catch (e: Exception) {
            null
        }
    }

    private fun loadExample() {
        AlertDialog.Builder(this)
            .setTitle(t("Load example?", "تحميل مثال؟"))
            .setMessage(t("This replaces the questions you typed with 3 example questions.", "سيستبدل هذا أسئلتك بثلاثة أسئلة كمثال."))
            .setPositiveButton(t("Replace", "استبدال")) { _, _ ->
                questionsEt.setText(if (langAr.isChecked) QuestionParser.SAMPLE_AR else QuestionParser.SAMPLE)
                checkQuestions()
            }
            .setNegativeButton(t("Cancel", "إلغاء"), null)
            .show()
    }

    // ------------------------------------------------------------------ written questions

    private fun addWrittenQuestion() {
        val r = QuestionParser.parse(questionsEt.text.toString())
        val n = r.questions.size + 1
        val marker = if (langAr.isChecked) "[كتابي]" else "[written]"
        val q = if (langAr.isChecked) "$n. اكتب سؤالك هنا" else "$n. Write your question here"
        val current = questionsEt.text.toString().trimEnd()
        val add = (if (current.isEmpty()) "" else "\n\n") + q + "\n" + marker
        questionsEt.setText(current + add)
        // select the placeholder text so the teacher can type the question straight away
        val start = current.length + (if (current.isEmpty()) 0 else 2)
        questionsEt.requestFocus()
        questionsEt.setSelection(start + "$n. ".length, start + q.length)
        checkQuestions()
    }

    // ------------------------------------------------------------------ pictures

    private fun pictureMenu() {
        val r = QuestionParser.parse(questionsEt.text.toString())
        if (r.error != null) {
            checkQuestions()
            AlertDialog.Builder(this)
                .setTitle(t("Fix the questions first", "صحّح الأسئلة أولًا"))
                .setMessage(r.error)
                .setPositiveButton(t("OK", "حسنًا"), null)
                .show()
            return
        }
        val items = r.questions.mapIndexed { i, q ->
            (if (q.image != null) "🖼 " else "") + "${i + 1}. " + q.text.replace('\n', ' ').take(60)
        }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(t("Add a picture to which question?", "إضافة صورة لأي سؤال؟"))
            .setItems(items) { _, which ->
                if (r.questions[which].image != null) {
                    AlertDialog.Builder(this)
                        .setTitle(t("Question ${which + 1} has a picture", "السؤال ${which + 1} فيه صورة"))
                        .setPositiveButton(t("Replace", "استبدال")) { _, _ -> pick(which) }
                        .setNegativeButton(t("Remove", "حذف")) { _, _ -> removeImageLine(which) }
                        .setNeutralButton(t("Cancel", "إلغاء"), null)
                        .show()
                } else {
                    pick(which)
                }
            }
            .setNegativeButton(t("Cancel", "إلغاء"), null)
            .show()
    }

    private fun pick(question: Int) {
        pendingQuestion = question
        try {
            pickImage.launch("image/*")
        } catch (e: Exception) {
            toast(t("No gallery app found", "لا يوجد تطبيق للصور"))
        }
    }

    private fun setImageLine(question: Int, name: String) {
        val r = QuestionParser.parse(questionsEt.text.toString())
        if (r.error != null || question >= r.questions.size) {
            toast(t("The questions changed. Choose the question again.", "تغيّرت الأسئلة. اختر السؤال من جديد."))
            return
        }
        val lines = questionsEt.text.toString().lines().toMutableList()
        val existing = r.imageLines[question]
        if (existing >= 0) lines[existing] = "[img:$name]"
        else lines.add(r.insertLines[question].coerceIn(0, lines.size), "[img:$name]")
        questionsEt.setText(lines.joinToString("\n"))
        checkQuestions()
    }

    private fun removeImageLine(question: Int) {
        val r = QuestionParser.parse(questionsEt.text.toString())
        if (r.error != null || question >= r.questions.size) return
        val idx = r.imageLines[question]
        if (idx < 0) return
        val lines = questionsEt.text.toString().lines().toMutableList()
        lines.removeAt(idx)
        questionsEt.setText(lines.joinToString("\n"))
        checkQuestions()
    }

    /** Copies the chosen picture into the app, upright, at most 1280 px, as JPEG. Returns its file name. */
    private fun saveImage(uri: Uri): String {
        val maxSide = 1280
        val bounds = BitmapFactory.Options()
        bounds.inJustDecodeBounds = true
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Not a picture")
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= maxSide || bounds.outHeight / (sample * 2) >= maxSide) sample *= 2
        val opts = BitmapFactory.Options()
        opts.inSampleSize = sample
        var src = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IOException("Not a picture")

        // Phone photos are often stored sideways; turn them upright.
        val rotation = try {
            contentResolver.openInputStream(uri)?.use {
                when (ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (e: Exception) {
            0f
        }
        if (rotation != 0f) {
            val m = Matrix()
            m.postRotate(rotation)
            src = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        }

        val scale = min(1f, maxSide / max(src.width, src.height).toFloat())
        val w = max(1, (src.width * scale).roundToInt())
        val h = max(1, (src.height * scale).roundToInt())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        canvas.drawColor(Color.WHITE)   // transparent pictures get a white background
        canvas.drawBitmap(src, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        val name = "img_" + System.currentTimeMillis() + ".jpg"
        FileOutputStream(File(imagesDir, name)).use { out.compress(Bitmap.CompressFormat.JPEG, 82, it) }
        return name
    }

    // ------------------------------------------------------------------ open the session

    private fun openSession() {
        val r = parseAll()
        if (r.error != null) {
            checkQuestions()
            AlertDialog.Builder(this)
                .setTitle(t("Fix the questions first", "صحّح الأسئلة أولًا"))
                .setMessage(r.error)
                .setPositiveButton(t("OK", "حسنًا"), null)
                .show()
            return
        }
        val duration = durationEt.text.toString().trim().toIntOrNull()
        if (duration == null || duration < 1 || duration > 600) {
            toast(t("Time limit must be between 1 and 600 minutes", "يجب أن تكون المدة بين 1 و600 دقيقة"))
            return
        }
        val examTitle = titleEt.text.toString().trim().ifEmpty { t("Exam", "امتحان") }
        val examLang = if (langAr.isChecked) "ar" else "en"
        prefs.edit()
            .putString("title", examTitle)
            .putInt("duration", duration)
            .putString("questions", questionsEt.text.toString())
            .putBoolean("shuffleQ", shuffleQ.isChecked)
            .putBoolean("shuffleA", shuffleA.isChecked)
            .putBoolean("pause", pauseCb.isChecked)
            .putBoolean("showScore", showScoreCb.isChecked)
            .putString("examLang", examLang)
            .apply()

        val cfg = ExamConfig(
            examTitle, duration, shuffleQ.isChecked, shuffleA.isChecked,
            pauseCb.isChecked, showScoreCb.isChecked, r.questions, examLang
        )

        if (ExamServer.running) {
            AlertDialog.Builder(this)
                .setTitle(t("A session is already open", "هناك جلسة مفتوحة"))
                .setMessage(t(
                    "Go back to the open session, or close it and start this new one? Closing clears its results.",
                    "هل تعود إلى الجلسة المفتوحة، أم تغلقها وتبدأ هذه الجلسة الجديدة؟ الإغلاق يمسح نتائجها."
                ))
                .setPositiveButton(t("Go to open session", "العودة للجلسة")) { _, _ ->
                    startActivity(Intent(this, TeacherDashboardActivity::class.java))
                }
                .setNegativeButton(t("Start new", "بدء جلسة جديدة")) { _, _ -> startServer(cfg) }
                .show()
        } else {
            startServer(cfg)
        }
    }

    private fun startServer(cfg: ExamConfig) {
        thread {
            ExamServer.webPage = try {
                assets.open("exam.html").use { it.readBytes() }
            } catch (e: Exception) {
                null
            }
            ExamServer.imagesDir = imagesDir
            val error = try {
                ExamServer.start(cfg)
                null
            } catch (e: Exception) {
                e.message ?: e.toString()
            }
            runOnUiThread {
                if (error == null) {
                    startActivity(Intent(this, TeacherDashboardActivity::class.java))
                } else {
                    AlertDialog.Builder(this)
                        .setTitle(t("Couldn't open the session", "تعذّر فتح الجلسة"))
                        .setMessage(error + t("\n\nClose the app completely and try again.", "\n\nأغلق التطبيق تمامًا وحاول مجددًا."))
                        .setPositiveButton(t("OK", "حسنًا"), null)
                        .show()
                }
            }
        }
    }
}
