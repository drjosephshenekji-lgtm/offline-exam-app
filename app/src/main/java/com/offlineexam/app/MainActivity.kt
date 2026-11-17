package com.offlineexam.app

import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        title = "Offline Exam"
        val (scroll, col) = page()

        col.add(label("Offline Exam", 30f, C.TEXT, bold = true), 24)
        col.add(
            label(
                "Multiple-choice exams with no internet. Students join through your phone's hotspot " +
                    "(up to about 10 phones) or a Wi-Fi router (for bigger classes).",
                16f, C.GRAY
            )
        )

        col.add(button("👩‍🏫  I'm the teacher") {
            startActivity(Intent(this, TeacherSetupActivity::class.java))
        }, 32)
        col.add(button("🎓  I'm a student", C.GREEN) {
            startActivity(Intent(this, StudentJoinActivity::class.java))
        }, 14)

        val tips = card()
        tips.add(label("How it works", 16f, C.TEXT, bold = true), 0)
        tips.add(
            label(
                "1. Teacher: turn on your hotspot (or connect to the classroom router), write the questions, open the session.\n" +
                    "2. Students: connect to the same Wi-Fi, tap \"I'm a student\", type their name and scan the QR code.\n" +
                    "3. Teacher: press Start. You'll see live alerts if a student leaves the exam, takes a screenshot or opens Gemini / another app over it.",
                14f, C.GRAY
            ), 6
        )
        col.add(tips, 28)
        col.add(creditFooter(), 36)
        setContentView(scroll)
    }
}
