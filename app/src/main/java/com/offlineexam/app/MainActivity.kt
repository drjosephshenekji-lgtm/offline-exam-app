package com.offlineexam.app

import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Lang.init(this)
        title = t("Offline Exam", "الامتحان دون إنترنت")
        val (scroll, col) = page()

        // Language switch
        val langRow = LinearLayout(this)
        langRow.orientation = LinearLayout.HORIZONTAL
        langRow.gravity = Gravity.END
        val switchBtn = button(if (Lang.ar) "English" else "العربية", C.GRAY) {
            Lang.set(this, !Lang.ar)
            recreate()
        }
        switchBtn.textSize = 14f
        switchBtn.setPadding(dp(14), dp(6), dp(14), dp(6))
        langRow.addView(switchBtn)
        col.add(langRow, 8)

        col.add(label(t("Offline Exam", "الامتحان دون إنترنت"), 30f, C.TEXT, bold = true), 12)
        col.add(
            label(
                t(
                    "Multiple-choice exams with no internet. Students join through your phone's hotspot " +
                        "(up to about 10 phones) or a Wi-Fi router (for bigger classes). iPhone students use Safari.",
                    "امتحانات اختيار من متعدد دون إنترنت. ينضم الطلاب عبر نقطة الاتصال في هاتفك " +
                        "(حتى نحو 10 هواتف) أو عبر راوتر واي فاي (للصفوف الكبيرة). طلاب الآيفون يستخدمون Safari."
                ),
                16f, C.GRAY
            )
        )

        col.add(button(t("👩‍🏫  I'm the teacher", "👩‍🏫  أنا المعلم")) {
            startActivity(Intent(this, TeacherSetupActivity::class.java))
        }, 32)
        col.add(button(t("🎓  I'm a student", "🎓  أنا طالب"), C.GREEN) {
            startActivity(Intent(this, StudentJoinActivity::class.java))
        }, 14)

        val tips = card()
        tips.add(label(t("How it works", "طريقة العمل"), 16f, C.TEXT, bold = true), 0)
        tips.add(
            label(
                t(
                    "1. Teacher: turn on your hotspot (or connect to the classroom router), write the questions, open the session.\n" +
                        "2. Students: connect to the same Wi-Fi, tap \"I'm a student\", type their name and scan the QR code. iPhone: scan the code with the Camera.\n" +
                        "3. Teacher: press Start. You'll see live alerts if a student leaves the exam, takes a screenshot or opens Gemini / another app over it.",
                    "1. المعلم: شغّل نقطة الاتصال (أو اتصل براوتر الصف)، اكتب الأسئلة، ثم افتح الجلسة.\n" +
                        "2. الطلاب: اتصلوا بنفس شبكة الواي فاي، اضغطوا \"أنا طالب\"، اكتبوا الاسم وامسحوا رمز QR. الآيفون: امسح الرمز بالكاميرا.\n" +
                        "3. المعلم: اضغط ابدأ. ستصلك تنبيهات فورية إذا خرج طالب من الامتحان أو التقط صورة للشاشة أو فتح Gemini أو تطبيقًا آخر فوقه."
                ),
                14f, C.GRAY
            ), 6
        )
        col.add(tips, 28)
        col.add(creditFooter(), 36)
        setContentView(scroll)
        Lang.apply(this)
    }
}
