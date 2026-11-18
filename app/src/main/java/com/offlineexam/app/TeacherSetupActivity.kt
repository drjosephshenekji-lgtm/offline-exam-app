package com.offlineexam.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.InputType
import android.view.Gravity
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import kotlin.concurrent.thread

class TeacherSetupActivity : AppCompatActivity() {
    private lateinit var titleEt: EditText
    private lateinit var durationEt: EditText
    private lateinit var questionsEt: EditText
    private lateinit var shuffleQ: CheckBox
    private lateinit var shuffleA: CheckBox
    private lateinit var pauseCb: CheckBox
    private lateinit var showScoreCb: CheckBox
    private lateinit var resultText: TextView
    private val prefs by lazy { getSharedPreferences("teacher", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Create exam"
        val (scroll, col) = page()

        val basics = card()
        basics.add(label("Exam title", 14f, C.GRAY, bold = true), 0)
        titleEt = field(prefs.getString("title", "My exam") ?: "My exam")
        titleEt.setSingleLine()
        basics.add(titleEt, 4)
        basics.add(label("Time limit (minutes)", 14f, C.GRAY, bold = true), 14)
        durationEt = field(prefs.getInt("duration", 20).toString())
        durationEt.inputType = InputType.TYPE_CLASS_NUMBER
        basics.add(durationEt, 4)
        col.add(basics, 12)

        val settings = card()
        settings.add(label("Settings", 16f, C.TEXT, bold = true), 0)
        shuffleQ = check("Shuffle question order for each student", prefs.getBoolean("shuffleQ", true))
        shuffleA = check("Shuffle answer order for each student", prefs.getBoolean("shuffleA", true))
        pauseCb = check("Pause a student's exam when they cheat (you unlock it)", prefs.getBoolean("pause", true))
        showScoreCb = check("Show students their score after they submit", prefs.getBoolean("showScore", false))
        for (c in listOf(shuffleQ, shuffleA, pauseCb, showScoreCb)) settings.add(c, 6)
        col.add(settings, 12)

        val qCard = card()
        qCard.add(label("Questions", 16f, C.TEXT, bold = true), 0)
        qCard.add(
            label(
                "Write each question, then its answers on separate lines starting with a) b) c) d). " +
                    "Put a star * after the correct answer. Leave a blank line between questions.\n\n" +
                    "Tip: ask Claude or Gemini: \"Write 20 multiple-choice questions about … in this format: " +
                    "question line, then a) b) c) d) answers, star * after the correct one.\" and paste the result here.",
                13f, C.GRAY
            ), 4
        )
        questionsEt = field(prefs.getString("questions", QuestionParser.SAMPLE) ?: QuestionParser.SAMPLE)
        questionsEt.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        questionsEt.minLines = 12
        questionsEt.gravity = Gravity.TOP or Gravity.START
        questionsEt.setSingleLine(false)
        qCard.add(questionsEt, 10)

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val checkBtn = button("Check questions", C.GRAY) { checkQuestions() }
        val exampleBtn = button("Load example", C.GRAY) { loadExample() }
        val lp1 = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        lp1.marginEnd = dp(8)
        row.addView(checkBtn, lp1)
        row.addView(exampleBtn, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        qCard.add(row, 10)
        resultText = label("", 14f, C.GRAY)
        qCard.add(resultText, 8)
        col.add(qCard, 12)

        col.add(button("Open exam session ▶", C.GREEN) { openSession() }, 18)
        col.add(
            label(
                "Before opening: turn on your phone's hotspot (up to ~10 students) or connect your phone " +
                    "to the classroom router's Wi-Fi (for 30+ students).",
                13f, C.GRAY
            ), 8
        )
        setContentView(scroll)
    }

    private fun field(text: String): EditText {
        val e = EditText(this)
        e.setText(text)
        e.textSize = 16f
        e.setTextColor(C.TEXT)
        e.background = rounded(Color.WHITE, 8, C.LINE)
        e.setPadding(dp(12), dp(10), dp(12), dp(10))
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

    private fun checkQuestions() {
        val r = QuestionParser.parse(questionsEt.text.toString())
        if (r.error != null) {
            resultText.setTextColor(C.RED)
            resultText.text = "❌ ${r.error}"
        } else {
            resultText.setTextColor(C.GREEN)
            resultText.text = "✅ ${r.questions.size} questions ready"
        }
    }

    private fun loadExample() {
        AlertDialog.Builder(this)
            .setTitle("Load example?")
            .setMessage("This replaces the questions you typed with 3 example questions.")
            .setPositiveButton("Replace") { _, _ ->
                questionsEt.setText(QuestionParser.SAMPLE)
                checkQuestions()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun openSession() {
        val r = QuestionParser.parse(questionsEt.text.toString())
        if (r.error != null) {
            checkQuestions()
            AlertDialog.Builder(this)
                .setTitle("Fix the questions first")
                .setMessage(r.error)
                .setPositiveButton("OK", null)
                .show()
            return
        }
        val duration = durationEt.text.toString().trim().toIntOrNull()
        if (duration == null || duration < 1 || duration > 600) {
            toast("Time limit must be between 1 and 600 minutes")
            return
        }
        val examTitle = titleEt.text.toString().trim().ifEmpty { "Exam" }
        prefs.edit()
            .putString("title", examTitle)
            .putInt("duration", duration)
            .putString("questions", questionsEt.text.toString())
            .putBoolean("shuffleQ", shuffleQ.isChecked)
            .putBoolean("shuffleA", shuffleA.isChecked)
            .putBoolean("pause", pauseCb.isChecked)
            .putBoolean("showScore", showScoreCb.isChecked)
            .apply()

        val cfg = ExamConfig(
            examTitle, duration, shuffleQ.isChecked, shuffleA.isChecked,
            pauseCb.isChecked, showScoreCb.isChecked, r.questions
        )

        if (ExamServer.running) {
            AlertDialog.Builder(this)
                .setTitle("A session is already open")
                .setMessage("Go back to the open session, or close it and start this new one? Closing clears its results.")
                .setPositiveButton("Go to open session") { _, _ ->
                    startActivity(Intent(this, TeacherDashboardActivity::class.java))
                }
                .setNegativeButton("Start new") { _, _ -> startServer(cfg) }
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
                        .setTitle("Couldn't open the session")
                        .setMessage("$error\n\nClose the app completely and try again.")
                        .setPositiveButton("OK", null)
                        .show()
                }
            }
        }
    }
}
