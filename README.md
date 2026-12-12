<p align="center"><img src="docs/img/icon.png" width="110" alt="Offline Exam icon"></p>

<h1 align="center">Offline Exam · الامتحان دون إنترنت</h1>

<p align="center"><b>Secure classroom exams with no internet.</b><br>
The teacher's phone or computer becomes the exam server. Students join over its hotspot with a QR code.</p>

<p align="center">
<a href="https://drive.google.com/uc?export=download&id=188q8QUiWksOBC8MWd7XmL8eWJMLWO6oE"><b>⬇ Android</b></a> ·
<a href="https://drive.google.com/file/d/17rk8lXlVHv2XQqenCu8xDVdaiBi_5CxV/view?usp=sharing"><b>⬇ Windows</b></a> ·
<b>iPhone: nothing to install</b> ·
<a href="#العربية">العربية ↓</a>
</p>

<p align="center"><img src="docs/img/banner.png" width="720" alt="Offline Exam"></p>

Free · no account · no ads · works fully offline · English and Arabic

---

## Quick start (picture guide)

<p align="center"><img src="docs/img/quickstart-en.png" width="640" alt="Quick start: download, teacher prepares, students join, exam and results"></p>

## Download

| Device | File | Notes |
|---|---|---|
| **Android** 7 or newer | [OfflineExam.apk](https://drive.google.com/uc?export=download&id=188q8QUiWksOBC8MWd7XmL8eWJMLWO6oE) (3 MB) | Teacher and student |
| **Windows** 10 / 11 | [OfflineExam-Setup.exe](https://drive.google.com/file/d/17rk8lXlVHv2XQqenCu8xDVdaiBi_5CxV/view?usp=sharing) (81 MB) | Teacher and student |
| **iPhone / iPad** | Nothing to download | Students open the exam in Safari |

The files are hosted on Google Drive. On Drive, tap the download icon if a preview opens.

## Install

**Android**
1. Open the download link on the phone. `OfflineExam.apk` downloads.
2. Open the file from your notifications or the Downloads folder.
3. If the phone asks, allow installing from this source, then tap **Install**.

**Windows**
1. Download and run `OfflineExam-Setup.exe`.
2. If Google Drive says it can't scan the file for viruses, click **Download anyway** (the file is too large for Drive to scan).
3. If you see "Windows protected your PC", click **More info → Run anyway**. The app is safe, it just isn't signed by Microsoft.
4. On the teacher's computer, click **Allow** when Windows Firewall asks.

**iPhone / iPad**: nothing to install. The student connects to the teacher's hotspot, scans the QR code with the Camera, and the exam opens in Safari.

## How to use it

### Teacher (5 steps)
1. **Turn on your phone's hotspot.** Mobile data can be off; no internet is needed. For more than about 10 students use a Wi-Fi router.
2. Open the app → **I'm the teacher**.
3. **Write the questions** (format below), or tap **Example** to see one. Set the time, then tap **Open exam session**.
4. A **QR code** appears. When every student's name is on your screen, tap **Start exam**.
5. Watch the live screen: who's answering, and a red alert if anyone leaves the exam, takes a screenshot or uses translation. At the end, tap **Save results** to get an Excel (CSV) file.

### Student (3 steps)
1. **Connect to the teacher's hotspot** (Wi-Fi).
2. Open the app → **I'm a student** → scan the teacher's QR code (iPhone: use the Camera app) → type your name.
3. Answer and tap **Submit**. Don't leave the exam screen: the teacher is told and your exam pauses.

### Writing questions

Plain text. One blank line between questions. Put `*` after the correct answer.

```
1. What is the capital of Syria?
a) Aleppo
b) Damascus *
c) Homs

2. What does the arrow point to?  [img:cell.jpg]
a) Nucleus *
b) Mitochondrion

3. Explain why leaves are green.
[written]
```

- `[img:name.jpg]` adds a picture (use the **Add picture** button).
- `[written]` makes an open question. You mark it yourself on the teacher screen.
- Arabic works the same way: `أ) ب) ج)` and `[كتابي]`.

## What it protects against

- **Leaving the exam** (switching apps, Google Lens, Gemini, translators, Alt+Tab): the student's exam pauses and the teacher gets an alert.
- **Screenshots and screen recording**: blocked on Android and Windows; attempts are reported.
- **Copy and paste**: blocked. Questions and answers are **shuffled** for each student.
- **Joining from a normal web browser on a PC** instead of the app: the teacher sees a warning.

No app can stop a second phone pointed at the screen, so keep watching the room. iPhone (Safari) can't block screenshots, but leaving the exam is still reported.

## Screenshots

| Teacher's live screen | Question editor | Student phone |
|---|---|---|
| <img src="docs/img/en-dashboard.jpg" width="330"> | <img src="docs/img/en-editor.jpg" width="330"> | <img src="docs/img/en-phone.jpg" width="150"> |

## Tips

- **Phone hotspot**: about 10 devices. **Windows laptop hotspot**: about 8. **More students**: a small Wi-Fi router (no internet line needed) or a computer-lab network.
- Students who installed an older test version must uninstall it before installing this one.
- More detail: [Detailed guide](docs/DETAILED-GUIDE.md).

---

<a id="العربية"></a>
<div dir="rtl">

## العربية: دليل مختصر

**الامتحان دون إنترنت** يحوّل هاتف المعلم أو حاسوبه إلى خادم امتحان. ينضم الطلاب عبر نقطة الاتصال برمز QR، دون إنترنت ودون حسابات. مجاني ويدعم العربية والإنجليزية.

### دليل مصوّر

<p align="center"><img src="docs/img/quickstart-ar.png" width="640" alt="دليل سريع مصوّر"></p>

### التحميل

- **أندرويد** (7 أو أحدث): [OfflineExam.apk](https://drive.google.com/uc?export=download&id=188q8QUiWksOBC8MWd7XmL8eWJMLWO6oE)
- **ويندوز** (10 / 11): [OfflineExam-Setup.exe](https://drive.google.com/file/d/17rk8lXlVHv2XQqenCu8xDVdaiBi_5CxV/view?usp=sharing)
- **آيفون وآيباد**: لا حاجة إلى تثبيت؛ يفتح الامتحان في Safari.

### التثبيت

**أندرويد:** افتح رابط التحميل على الهاتف، ثم افتح الملف من الإشعارات أو مجلد التنزيلات. إذا طلب الهاتف، اسمح بالتثبيت من هذا المصدر ثم اضغط **تثبيت**.

**ويندوز:** حمّل الملف (إذا قال Google Drive إنه لا يستطيع فحصه فاضغط **Download anyway**)، ثم شغّله. إذا ظهرت رسالة "Windows protected your PC" فاضغط **More info ← Run anyway**. على حاسوب المعلم، اضغط **Allow** عندما يسأل جدار الحماية.

**آيفون:** اتصل بنقطة اتصال المعلم، وامسح رمز QR بالكاميرا، فيفتح الامتحان في Safari.

### المعلم (5 خطوات)
1. **شغّل نقطة الاتصال في هاتفك.** لا حاجة إلى بيانات أو إنترنت. لأكثر من 10 طلاب تقريبًا استخدم راوتر Wi-Fi.
2. افتح التطبيق ← **أنا المعلم**.
3. **اكتب الأسئلة** (الطريقة أدناه) أو اضغط **مثال**، وحدّد الوقت، ثم اضغط **فتح جلسة الامتحان**.
4. يظهر **رمز QR**. عندما تظهر أسماء جميع الطلاب، اضغط **ابدأ الامتحان**.
5. تابع الشاشة: من يجيب، وتنبيه أحمر إذا خرج أحد من الامتحان أو التقط صورة للشاشة أو استخدم الترجمة. في النهاية اضغط **حفظ النتائج** لتحصل على ملف Excel (CSV).

### الطالب (3 خطوات)
1. **اتصل بنقطة اتصال المعلم** (Wi-Fi).
2. افتح التطبيق ← **أنا طالب** ← امسح رمز QR (في الآيفون استخدم الكاميرا) ← اكتب اسمك.
3. أجب ثم اضغط **تسليم**. لا تخرج من شاشة الامتحان: سيُبلَّغ المعلم ويتوقف امتحانك.

### كتابة الأسئلة

نص عادي، وسطر فارغ بين كل سؤالين، وضع `*` بعد الإجابة الصحيحة:

</div>

```
1. ما عاصمة سوريا؟
أ) حلب
ب) دمشق *
ج) حمص

2. اشرح لماذا تبدو الأوراق خضراء.
[كتابي]
```

<div dir="rtl">

- `[img:name.jpg]` لإضافة صورة (استخدم زر **إضافة صورة**).
- `[كتابي]` لسؤال بإجابة مكتوبة يصحّحه المعلم من شاشته.

### الحماية من الغش
- **الخروج من الامتحان** (تبديل التطبيقات، عدسة Google، Gemini، الترجمة، Alt+Tab): يتوقف امتحان الطالب ويصل تنبيه للمعلم.
- **لقطات الشاشة وتسجيلها**: ممنوعة على أندرويد وويندوز، وتُبلَّغ المحاولات.
- **النسخ واللصق** ممنوع، والأسئلة والإجابات **بترتيب مختلف** لكل طالب.

لا يمكن لأي تطبيق منع هاتف آخر يصوّر الشاشة، لذا تابع القاعة. في الآيفون لا يمكن منع لقطة الشاشة، لكن الخروج من الامتحان يُبلَّغ.

### نصائح
- نقطة اتصال الهاتف: نحو 10 أجهزة. حاسوب ويندوز: نحو 8. لعدد أكبر: راوتر Wi-Fi صغير (دون خط إنترنت) أو شبكة مختبر الحاسوب.
- من ثبّت نسخة تجريبية قديمة يجب أن يحذفها قبل تثبيت هذه النسخة.

| شاشة المعلم | محرّر الأسئلة | هاتف الطالب |
|---|---|---|
| <img src="docs/img/ar-dashboard.jpg" width="330"> | <img src="docs/img/ar-editor.jpg" width="330"> | <img src="docs/img/ar-phone.jpg" width="150"> |

</div>

---

<p align="center"><b>Developed by Dr. Joseph George Shenekji</b> · تطوير د. جوزيف جورج شنكجي<br>
PhD in Biotechnology Engineering · dr.josephshenekji@gmail.com<br>
© 2026 Joseph George Shenekji. All rights reserved.</p>
