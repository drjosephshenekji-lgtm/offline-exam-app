# Offline Exam (Android)

Multiple-choice exams with **no internet**. The teacher's phone runs the exam; students join over the
teacher's **hotspot** (about 10 phones) or a **Wi-Fi router** (30+ phones). One app for everyone:
the teacher taps *I'm the teacher*, students tap *I'm a student*.

## What it does

**Teacher**
- Write or paste the questions (simple text format, see below). Arabic and English both work.
- Open a session: a QR code appears. Students scan it to join with their name.
- See every student live: waiting / answering / paused / submitted / offline, how many questions they answered, and whether their screen is pinned.
- Start the exam (timer), add 5 minutes, end it early.
- **Live alerts with a beep** when a student cheats. Tap a student to see everything they did, unlock them, or remove them.
- Results are graded automatically and saved as a CSV file in **Downloads** (opens in Excel / Google Sheets), with each student's answers, score and alerts. You can also share it (WhatsApp, email…).

**Student phone: protection and detection**

| What the student tries | What happens |
|---|---|
| Screenshot or screen recording | Blocked (the image comes out black). Android 14+ also **reports the attempt** to the teacher. |
| Gemini "Ask about screen" / Circle to Search / Google Lens | They only get a black screen, so they can't read the questions. Opening the assistant over the exam is **reported**. |
| Home button, recent apps, another app | The app is **pinned**, so they must unpin first. Unpinning and leaving are both **reported**, and their exam is paused. |
| Pulling down notifications, pop-ups, floating apps | **Reported** ("screen covered"). Covered for more than 5 seconds counts as cheating. Floating translate bubbles are hidden (Android 12+). |
| Copy / select / translate the text | Text can't be selected. Screen-reading "helper" apps are blocked from reading the questions (Android 14+), and any that are turned on are reported. |
| Split screen | **Reported** |
| Closing the app and coming back | Their answers are kept, and the rejoin is **reported** |
| Turning the screen off | Reported as a warning |

When "Pause a student's exam when they cheat" is on, a cheating student's exam is covered by a
**"Your exam is paused"** screen until you tap their name → **Unlock exam**.

> Honest limits: no app can stop a student photographing the screen with a second phone, so you
> still need to watch the room. Screen pinning on a student's own phone needs their confirmation;
> if they refuse, the teacher list shows **"not pinned"** next to their name.

## iPhone students (Safari, nothing to install)

The teacher's Android app also serves the exam as a web page. iPhone students:
1. Connect to the teacher's hotspot / router Wi-Fi.
2. Open the **Camera**, point it at the QR code on the teacher's phone and tap the link. The exam opens in **Safari**.
   (Or type the address shown under the QR code into Safari, e.g. `http://192.168.43.1:8080`.)
3. Type their name and tap **Join exam**.

They appear in your list marked **iPhone/Safari**. On iPhone the page:
- reports leaving the page (home screen, another app, another tab) and pauses the exam,
- reports notifications / Control Center / Siri covering it,
- blocks selecting and copying text, and reports copy attempts,
- detects translation (the text is put back and it's reported),
- keeps answers if the page is reloaded (reported as a rejoin).

Limit: a web page **cannot block or detect screenshots** on iPhone. Watch iPhone students more closely, or use the Android app where possible.

## Arabic

- Tap **العربية** on the home screen to switch the app to Arabic (right-to-left). Tap **English** to switch back.
- In *Create exam → Settings → Exam language*, choose **العربية** so the iPhone page, the alerts you receive and the results file are in Arabic. Android students who never picked a language follow the exam language too.
- Questions and answers can be written in Arabic with أ) ب) ج) د).

## Written-answer questions

Put the line `[written]` (or `[كتابي]`) under a question, with no a) b) answers. Students get a text box and type their answer. Or tap **✍ Add written-answer question**.

```
5. Explain why leaves look green.
[written: because of chlorophyll]
```

- The part after the colon is an optional **model answer**, visible only to you (in the grading screen and the results file).
- Answers are saved while the student types, and survive reloads and reconnects.
- **Pasting is blocked** and reported to you. A big block of text arriving at once is also reported.
- **Grading:** tap a student → **✍ Grade written answers** → tick the correct ones → **Save**. Their score updates. Students marked "✍ written to grade" still need grading.
- Students who see their score after submitting get the multiple-choice score, with a note that the teacher grades the written answers.
- The results file has each written answer in its question's column (✓ when you marked it correct).

## Pictures in questions

1. Write the questions as usual.
2. Tap **🖼 Add picture to a question**, choose the question, then pick a picture from the gallery.
3. A line like `[img:img_1732..jpg]` appears under that question. Don't edit that line; delete it to remove the picture, or use the button again to replace or remove it.
4. **Check questions** shows small previews of all pictures.

Pictures are resized automatically (max 1280 px) so 30 students can load them quickly over the hotspot or router. Students tap a picture to see it full screen and pinch to zoom. On Android, screenshots of pictures are blocked like the rest of the exam.

## Windows version

One Windows app, **Offline Exam**, with both modes. It speaks the same language as the Android app, so any mix works:
an Android or Windows teacher, with Android, iPhone (Safari) and Windows students.

**Install:** run `OfflineExam-Setup-x.y.z.exe` (or use `OfflineExam-Portable-x.y.z.exe`, which runs without installing; good for exam labs).
Windows may show "Windows protected your PC" because the app isn't signed: click **More info → Run anyway**.

**Teacher on Windows**
1. Connect the computer to the classroom router / lab network, or turn on *Settings → Network → Mobile hotspot* (up to 8 devices).
2. Open Offline Exam → **I'm the teacher**. When Windows Firewall asks, click **Allow** (tick *Private networks*).
3. Write the questions (same format, pictures and written questions work the same), then **Open exam session**.
4. The control screen shows the QR code and address, students, alerts and grading, like on Android. Results are saved automatically in **Documents\OfflineExam** when the exam ends, and the **Save results** button saves them any time.

**Student on a Windows PC**
1. Connect to the teacher's network, open Offline Exam → **I'm a student**.
2. Teachers with an open exam appear in the list (or type the address shown on the teacher's screen) → **Join** → type the name.
3. The exam opens full screen and locked:
   - always on top, can't be closed or minimised until the exam is submitted;
   - screenshots, screen recording and screen sharing see a **black window**; the **PrintScreen** key is blocked and reported;
   - switching to another program (Alt+Tab, Windows key, Snipping Tool, Task Manager) is **reported** and pauses the exam, and the window comes back in front;
   - copy/paste blocked and the clipboard is cleared; a **second screen** is reported.

**Using a normal browser on a PC instead of the app** is detected too: the teacher sees "⚠ PC browser (not locked)" next to that student.

Limits: Ctrl+Alt+Del and the Windows key can't be blocked by any normal app, but using them takes the student out of the exam window, which is reported. A phone camera pointed at the screen can't be detected.

## Question format

```
1. What is the capital of France?
a) London
b) Paris *
c) Rome
d) Madrid

2. ما عاصمة سوريا؟
أ) حلب
ب) دمشق *
ج) حمص
```

- A question line, then 2–6 answers starting with `a)` `b)` `c)`… (or `A.` `B-` or `أ)` `ب)` `ج)` `د)`).
- Put a star `*` after the correct answer.
- Tap **Check questions** to find mistakes before the exam.
- Quick way: ask Claude or Gemini *"Write 20 multiple-choice questions about … in this format: question line, then a) b) c) d) answers, star * after the correct one"* and paste the result.

## Running an exam

**Small class (≤ 10 students): your phone's hotspot**
1. Turn on the hotspot. On Samsung you can raise the device limit in *Hotspot → Advanced → Max connections*. Mobile data can be off.
2. Open the app → *I'm the teacher* → write the questions → **Open exam session**.
3. Students connect to your hotspot. When the phone says "No internet", they choose **Stay connected**.
4. Students open the app → *I'm a student* → name → **Scan teacher's QR code** → they accept **Pin**.
5. When everyone's name is on your list, press **Start exam now**.

**Big class (30+): a Wi-Fi router**
1. Any cheap Wi-Fi router (TP-Link etc.) plugged into power. **It doesn't need internet.** Make sure *AP isolation / client isolation* is **off** in the router settings (it usually is).
2. Your phone and all students' phones connect to the router's Wi-Fi.
3. Same steps as above. The QR code automatically shows your phone's router address.

**Tips**
- Keep the teacher app open on screen during the exam (the screen stays on by itself). Keep the phone charging if the exam is long.
- If a student can't connect: check they're on the right Wi-Fi with mobile data off, or have them type the address shown under your QR code.
- If the QR shows a wrong address, tap **Try other address**.
- Before the first exam, ask students to enable **App pinning** (Settings → Security → *App pinning* / *Pin windows*) so the pin prompt appears.

## Installing

The app is installed from an APK file, not the Play Store:
1. Send `OfflineExam.apk` to each phone (WhatsApp, Bluetooth, Nearby Share, USB).
2. Tap it → allow *Install unknown apps* for that app → **Install**. If Play Protect warns, choose *Install anyway* (it's because the app isn't from the Play Store).

## Building the APK yourself (optional)

**Option A: Android Studio (Windows or Mac)**
1. Install Android Studio from developer.android.com/studio.
2. *File → Open* → choose this `OfflineExam` folder. Wait for "Gradle sync" to finish (first time downloads ~1 GB).
3. *Build → Build App Bundle(s) / APK(s) → Build APK(s)* → click **locate**. The file is `app-debug.apk`.

**Option B: GitHub (no software to install)**
This folder includes `.github/workflows/build.yml`. Upload the project to a GitHub repository; GitHub
builds the APK automatically. Open the **Actions** tab → latest run → download **OfflineExam-APK**.

## Project layout (for developers / AI assistants)

| File | Purpose |
|---|---|
| `ExamServer.kt` | Small HTTP/JSON server on the teacher phone (port 8080): join, sync, exam, submit; grading; CSV |
| `Net.kt` | Student HTTP client, binds traffic to Wi-Fi, finds the teacher's addresses |
| `Models.kt` | Question model and text-format parser |
| `TeacherSetupActivity.kt` | Exam editor and settings |
| `TeacherDashboardActivity.kt` | QR code, live student list, alerts, controls, results |
| `StudentJoinActivity.kt` | Name, QR scan, join |
| `StudentExamActivity.kt` | Exam screen, FLAG_SECURE, screen pinning, all cheating detection |
| `Ui.kt` | Small helpers for building screens in code |
