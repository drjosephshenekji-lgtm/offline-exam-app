"use strict";
// The exam server that runs on the teacher's Windows computer.
// It speaks exactly the same JSON protocol as the Android teacher app, so Android phones,
// iPhones (Safari) and Windows PCs can all join it.
//
//  GET  /                exam page for browsers and the Windows exam window (exam.html)
//  GET  /img/<name>      question pictures
//  POST /ping /join /sync /submit /exam     student API
//  /admin/*              teacher screen API (only from this computer)

const http = require("http");
const fs = require("fs");
const path = require("path");
const crypto = require("crypto");
const os = require("os");
const parser = require("./parser");

const PORT = 8080;
const GRACE_MS = 10000;     // extra time to receive auto-submitted answers
const OFFLINE_MS = 8000;    // no contact for this long = "Offline"
const SAFE_NAME = /^[A-Za-z0-9_.\-]{1,100}$/;
const LETTERS_AR = ["أ", "ب", "ج", "د", "هـ", "و", "ز", "ح"];

function letter(i, arabic) { return arabic ? (LETTERS_AR[i] || String(i + 1)) : String.fromCharCode(65 + i); }
function shuffle(a) { for (let i = a.length - 1; i > 0; i--) { const j = crypto.randomInt(i + 1); [a[i], a[j]] = [a[j], a[i]]; } return a; }
function csvCell(s) { s = String(s); return /[",\r\n]/.test(s) ? '"' + s.replace(/"/g, '""') + '"' : s; }
function hhmmss(t) { const d = new Date(t); return [d.getHours(), d.getMinutes(), d.getSeconds()].map(n => String(n).padStart(2, "0")).join(":"); }

const STATUS_AR = { Removed: "مُستبعد", Submitted: "سلّم", Offline: "غير متصل", Paused: "موقوف", Waiting: "بانتظار البدء", Answering: "يجيب" };

class ExamServer {
  constructor(opts) {
    this.dataDir = opts.dataDir;
    this.imagesDir = path.join(this.dataDir, "images");
    fs.mkdirSync(this.imagesDir, { recursive: true });
    this.webPage = opts.webPage || null;        // Buffer with exam.html
    this.teacherPage = opts.teacherPage || null; // Buffer with teacher.html
    this.qr = opts.qr || null;                   // async (text) => svg string
    this.onEnded = opts.onEnded || null;         // (csv) => void, called once when an exam ends
    this.http = null;
    this.reset(null);
  }

  // ---------------------------------------------------------------- state
  reset(cfg) {
    this.config = cfg;
    this.state = "WAITING";
    this.endAt = 0;
    this.students = new Map();
    this.byDevice = new Map();
    this.alerts = [];
    this.alertSeq = 0;
    this.violationSeq = 0;
    this.endedNotified = false;
  }
  hasSession() { return !!this.config; }
  ar() { return this.config && this.config.lang === "ar"; }
  tr(en, ar) { return this.ar() ? ar : en; }
  now() { return Date.now(); }

  listen(port = PORT) {
    return new Promise((resolve, reject) => {
      this.http = http.createServer((req, res) => this.handle(req, res));
      this.http.on("error", reject);
      this.http.listen(port, "0.0.0.0", () => resolve());
    });
  }
  close() { try { this.http && this.http.close(); } catch (e) { /* ignore */ } }

  // ---------------------------------------------------------------- texts in the exam language
  describe(type, secs, extra, fallback) {
    const web = extra === "web", pc = extra === "windows";
    const tr = (a, b) => this.tr(a, b);
    switch (type) {
      case "left_app":
        if (pc) return tr("Left the exam window (Alt+Tab, Windows key or another program)", "خرج من نافذة الامتحان (Alt+Tab أو زر ويندوز أو برنامج آخر)");
        if (web) return tr("Left the exam page (home screen, another app or another tab)", "خرج من صفحة الامتحان (الشاشة الرئيسية أو تطبيق أو تبويب آخر)");
        return tr("Left the exam app (home, recent apps or another app)", "خرج من تطبيق الامتحان (الشاشة الرئيسية أو تطبيق آخر)");
      case "returned": return tr(`Came back to the exam after ${secs} seconds`, `عاد إلى الامتحان بعد ${secs} ثانية`);
      case "covered":
        if (web) return tr("Exam page lost focus (notifications, Control Center, Siri or a pop-up)", "فقدت صفحة الامتحان التركيز (إشعارات أو مركز التحكم أو Siri أو نافذة منبثقة)");
        return tr("Exam screen covered (Gemini/assistant, notifications, a pop-up or a floating app)", "تمت تغطية شاشة الامتحان (Gemini أو المساعد أو الإشعارات أو نافذة عائمة)");
      case "covered_long": return tr(`Exam screen was covered for ${secs} seconds`, `بقيت شاشة الامتحان مغطاة لمدة ${secs} ثانية`);
      case "back": return tr(`Back on the exam after ${secs} s`, `عاد إلى الامتحان بعد ${secs} ث`);
      case "screenshot": return tr("Tried to take a screenshot", "حاول التقاط صورة للشاشة");
      case "unpinned": return tr("Unpinned the exam screen", "ألغى تثبيت شاشة الامتحان");
      case "split": return tr("Opened split screen or a floating window", "فتح تقسيم الشاشة أو نافذة عائمة");
      case "screen_off": return tr("Turned the screen off", "أطفأ الشاشة");
      case "screen_readers": return tr(`Apps that can read or translate the screen are turned on: ${extra}`, `تطبيقات تستطيع قراءة الشاشة أو ترجمتها مفعّلة: ${extra}`);
      case "screen_readers_on": return tr(`Turned on an app that can read or translate the screen: ${extra}`, `شغّل تطبيقًا يستطيع قراءة الشاشة أو ترجمتها: ${extra}`);
      case "overlay": return tr("An app is floating over the exam screen (translator or chat bubble)", "تطبيق عائم فوق شاشة الامتحان (مترجم أو فقاعة محادثة)");
      case "charger": return extra === "out" ? tr("Unplugged the charger", "فصل الشاحن") : tr("Plugged in the charger", "وصل الشاحن");
      case "system_popup": return tr(`A system message covered the exam for ${secs} s (charging or battery warning) — not cheating`, `غطّت رسالة من النظام الامتحان ${secs} ث (شحن أو تحذير بطارية) — ليست غشًا`);
      case "battery_low": return tr(`Battery low (${extra}%)`, `البطارية منخفضة (${extra}%)`);
      case "shutdown": return tr(`The phone is switching off (battery ${extra}%) — answers so far are saved`, `الهاتف يُطفأ (البطارية ${extra}%) — الإجابات حتى الآن محفوظة`);
      case "start":
        if (pc) return tr("Started the exam (Windows PC)", "بدأ الامتحان (حاسوب ويندوز)");
        if (web) return tr("Started the exam (iPhone / web browser)", "بدأ الامتحان (آيفون / متصفح)");
        return tr("Started the exam", "بدأ الامتحان");
      case "auto_submit": return tr("Time over — answers submitted automatically", "انتهى الوقت — أُرسلت الإجابات تلقائيًا");
      case "copy": return tr("Tried to copy exam text", "حاول نسخ نص الامتحان");
      case "translate": return tr("Tried to translate the exam", "حاول ترجمة الامتحان");
      case "paste": return tr("Pasted text into a written answer", "لصق نصًا في إجابة كتابية");
      case "close_attempt": return tr("Tried to close the exam window", "حاول إغلاق نافذة الامتحان");
      case "multi_display": return tr("A second screen is connected to the computer", "شاشة ثانية موصولة بالحاسوب");
      default: return fallback || type;
    }
  }

  // ---------------------------------------------------------------- teacher actions
  startExam() {
    if (!this.config || this.state !== "WAITING") return;
    this.state = "RUNNING";
    this.endAt = this.now() + this.config.durationMin * 60000;
  }
  endExam() { if (this.state === "RUNNING") this.endLocked(this.tr("Exam ended by the teacher — saved answers submitted", "أنهى المعلم الامتحان — أُرسلت الإجابات المحفوظة")); }
  addMinutes(m) { if (this.state === "RUNNING") this.endAt += m * 60000; }
  unlock(id) {
    const s = this.students.get(id); if (!s) return;
    s.locked = false;
    s.events.push({ time: this.now(), type: "unlock", severity: "info", text: this.tr("Unlocked by the teacher", "فتح المعلم الامتحان") });
  }
  remove(id) {
    const s = this.students.get(id); if (!s) return;
    s.removed = true; s.locked = false;
    s.events.push({ time: this.now(), type: "removed", severity: "info", text: this.tr("Removed by the teacher", "استبعده المعلم") });
  }
  gradeWritten(id, correct) {
    const s = this.students.get(id); if (!s || !this.config) return;
    s.writtenOk = new Set();
    for (const q of correct || []) if (this.config.questions[q] && this.config.questions[q].written) s.writtenOk.add(q);
    s.writtenGraded = true;
  }

  // ---------------------------------------------------------------- helpers
  remainingSec() {
    if (this.state !== "RUNNING") return 0;
    const ms = this.endAt - this.now();
    return ms <= 0 ? 0 : Math.ceil(ms / 1000);
  }
  tick() {
    if (this.state === "RUNNING") {
      const now = this.now();
      for (const s of this.students.values()) {
        if (s.removed || s.submitted || s.offlineNoted || now - s.lastSeen <= OFFLINE_MS) continue;
        s.offlineNoted = true;
        const b = s.battery;
        if (s.shutdown || (b >= 0 && b <= 5 && !s.charging)) {
          const pct = b >= 0 ? b + "%" : null;
          this.addEvent(s, "phone_off", "notice", this.tr(
            `Lost contact: the phone switched off (battery ${pct || "empty"}). Saved answers are kept — let the student rejoin with the same name.`,
            `انقطع الاتصال: انطفأ الهاتف (البطارية ${pct || "فارغة"}). الإجابات المحفوظة باقية — دع الطالب ينضم مجددًا بالاسم نفسه.`));
        }
      }
    }
    if (this.state === "RUNNING" && this.now() >= this.endAt + GRACE_MS) {
      this.endLocked(this.tr("Time over — saved answers submitted automatically", "انتهى الوقت — أُرسلت الإجابات المحفوظة تلقائيًا"));
    }
  }
  endLocked(reason) {
    this.state = "ENDED";
    const now = this.now();
    for (const s of this.students.values()) {
      s.locked = false;
      if (!s.removed && !s.submitted) {
        s.submitted = true; s.submittedAt = now;
        s.events.push({ time: now, type: "auto_submit", severity: "info", text: reason });
      }
    }
    if (!this.endedNotified && this.onEnded) {
      this.endedNotified = true;
      try { this.onEnded(this.buildCsv()); } catch (e) { /* ignore */ }
    }
  }
  statusLabel(s, now) {
    if (s.removed) return "Removed";
    if (s.submitted) return "Submitted";
    if (now - s.lastSeen > OFFLINE_MS) return "Offline";
    if (s.locked) return "Paused";
    if (this.state === "WAITING") return "Waiting";
    return "Answering";
  }
  statusText(st, arabic) { return arabic ? (STATUS_AR[st] || st) : st; }
  score(s) {
    const qs = this.config ? this.config.questions : [];
    let n = 0;
    for (const [q, o] of s.answers) if (qs[q] && !qs[q].written && qs[q].correct === o) n++;
    for (const q of s.writtenOk) if (qs[q] && qs[q].written) n++;
    return n;
  }
  answeredCount(s) { let n = s.answers.size; for (const v of s.texts.values()) if (v.trim()) n++; return n; }

  addEvent(s, type, severity, text) {
    const now = this.now();
    const sev = severity === "warning" || severity === "violation" || severity === "notice" ? severity : "info";
    const clean = String(text || "").slice(0, 200);
    s.events.push({ time: now, type, severity: sev, text: clean });
    if (s.events.length > 400) s.events.shift();
    if (sev === "warning") s.warnings++;
    if (sev === "violation") {
      s.violations++; this.violationSeq++;
      if (this.config && this.config.pauseOnViolation && this.state === "RUNNING" && !s.submitted) s.locked = true;
    }
    if (sev !== "info") {
      this.alerts.push({ time: now, studentId: s.id, name: s.name, severity: sev, text: clean });
      if (this.alerts.length > 500) this.alerts.shift();
      this.alertSeq++;
    }
  }
  applyAnswers(s, answers) {
    if (!answers || !this.config || this.state !== "RUNNING" || s.submitted || s.removed) return;
    const qs = this.config.questions;
    for (const k of Object.keys(answers)) {
      const q = parseInt(k, 10), o = Number(answers[k]);
      if (Number.isInteger(q) && qs[q] && !qs[q].written && Number.isInteger(o) && o >= 0 && o < qs[q].options.length) s.answers.set(q, o);
    }
  }
  applyTexts(s, texts) {
    if (!texts || !this.config || this.state !== "RUNNING" || s.submitted || s.removed) return;
    const qs = this.config.questions;
    for (const k of Object.keys(texts)) {
      const q = parseInt(k, 10);
      if (Number.isInteger(q) && qs[q] && qs[q].written) {
        const v = String(texts[k] == null ? "" : texts[k]).slice(0, 5000);
        if (v.trim()) s.texts.set(q, v); else s.texts.delete(q);
      }
    }
  }
  applyEvents(s, events) {
    if (!Array.isArray(events)) return;
    for (const e of events) {
      if (!e || typeof e !== "object") continue;
      const type = String(e.type || "");
      if (type === "shutdown") s.shutdown = true;
      this.addEvent(s, type, String(e.severity || "info"), this.describe(type, Number(e.secs) || 0, String(e.extra || ""), String(e.text || "")));
    }
  }
  statusOf(s) {
    const cfg = this.config;
    const written = cfg ? cfg.questions.filter(q => q.written).length : 0;
    const o = {
      ok: true, state: this.state, remaining: this.remainingSec(), locked: s.locked, submitted: s.submitted,
      removed: s.removed, title: cfg ? cfg.title : "", total: cfg ? cfg.questions.length : 0,
      showScore: cfg ? !!cfg.showScore : false, lang: cfg ? cfg.lang : "en",
      written, mcqTotal: cfg ? cfg.questions.length - written : 0
    };
    if (s.submitted && cfg && cfg.showScore) o.score = this.score(s);
    return o;
  }
  err(msg) { return { ok: false, error: msg }; }
  unknown() { return { ok: false, error: "Unknown student", code: "UNKNOWN" }; }

  // ---------------------------------------------------------------- student API
  route(p, body) {
    this.tick();
    switch (p) {
      case "/ping": return { ok: true, title: this.config ? this.config.title : "", lang: this.config ? this.config.lang : "en" };
      case "/join": return this.join(body);
      case "/sync": return this.sync(body, false);
      case "/submit": return this.sync(body, true);
      case "/exam": return this.exam(body);
      default: return this.err("Not found");
    }
  }
  join(body) {
    const cfg = this.config;
    if (!cfg) return this.err("No exam is running");
    const name = String(body.name || "").trim().slice(0, 60);
    const device = String(body.device || "").trim().slice(0, 80);
    const client = String(body.client || "");
    const web = client === "web" || client === "windows";
    const ua = String(body._ua || "");
    // A computer's ordinary web browser instead of the locked Windows exam app (or a phone).
    const pcBrowser = client === "web" && (ua.includes("Windows NT") || ua.includes("CrOS") || (ua.includes("Linux x86_64") && !ua.includes("Android")));
    if (!name) return this.err(this.tr("Please enter your name", "اكتب اسمك"));
    if (this.state === "ENDED") return this.err(this.tr("This exam has already ended", "انتهى هذا الامتحان"));

    const existingId = device ? this.byDevice.get(device) : null;
    const existing = existingId ? this.students.get(existingId) : null;
    if (existing) {
      if (existing.removed) return this.err(this.tr("Your teacher removed you from this exam", "استبعدك المعلم من هذا الامتحان"));
      if (existing.submitted) return this.err(this.tr("You already submitted this exam", "لقد سلّمت هذا الامتحان مسبقًا"));
      existing.name = name;
      if (web) { existing.web = true; if (existing.platform !== "pcweb") existing.platform = client; }
      existing.lastSeen = this.now();
      const b = existing.battery, wasOff = existing.shutdown || (b >= 0 && b <= 5 && !existing.charging);
      existing.shutdown = false; existing.offlineNoted = false;
      if (wasOff) this.addEvent(existing, "rejoin", this.state === "RUNNING" ? "notice" : "info",
        this.tr("Rejoined after the phone switched off (battery)", "عاد للانضمام بعد انطفاء الهاتف (البطارية)"));
      else this.addEvent(existing, "rejoin", this.state === "RUNNING" ? "warning" : "info",
        this.tr("Rejoined the exam (app or page was closed or reloaded)", "عاد للانضمام (أُغلق التطبيق أو أُعيد تحميل الصفحة)"));
      return { ok: true, id: existing.id, title: cfg.title, lang: cfg.lang };
    }
    if (this.students.size >= 300) return this.err(this.tr("Too many students in this session", "عدد الطلاب في هذه الجلسة كبير جدًا"));

    const n = cfg.questions.length;
    const qOrder = [...Array(n).keys()];
    if (cfg.shuffleQuestions) shuffle(qOrder);
    const optOrder = new Map();
    for (let i = 0; i < n; i++) {
      const o = [...Array(cfg.questions[i].options.length).keys()];
      if (cfg.shuffleAnswers) shuffle(o);
      optOrder.set(i, o);
    }
    const id = crypto.randomBytes(6).toString("hex");
    const s = {
      id, name, device, qOrder, optOrder, lastSeen: this.now(), submitted: false, submittedAt: 0,
      locked: false, removed: false, pinned: false, web, platform: web ? (pcBrowser ? "pcweb" : client) : "android",
      answers: new Map(), texts: new Map(), writtenOk: new Set(), writtenGraded: false,
      events: [], violations: 0, warnings: 0, battery: -1, charging: false, shutdown: false, offlineNoted: false
    };
    const duplicate = [...this.students.values()].some(x => !x.removed && x.name.toLowerCase() === name.toLowerCase());
    this.students.set(id, s);
    if (device) this.byDevice.set(device, id);
    if (duplicate) this.addEvent(s, "duplicate_name", "warning", this.tr("Another phone already joined with this name", "انضم هاتف آخر بنفس الاسم"));
    else this.addEvent(s, "join", "info", this.tr("Joined", "انضم"));
    if (pcBrowser) this.addEvent(s, "pc_browser", "warning", this.tr("Joined from a computer's web browser, not the locked exam app", "انضم من متصفح حاسوب وليس من تطبيق الامتحان المقفل"));
    return { ok: true, id, title: cfg.title, lang: cfg.lang };
  }
  sync(body, submit) {
    const s = this.students.get(String(body.id || ""));
    if (!s) return this.unknown();
    s.lastSeen = this.now();
    s.offlineNoted = false;
    s.pinned = !!body.pinned;
    if (body.battery !== undefined) { s.battery = Number(body.battery); s.charging = !!body.charging; }
    const client = String(body.client || "");
    if (client === "web" || client === "windows") { s.web = true; if (s.platform !== "pcweb") s.platform = client; }
    if (s.removed) return this.statusOf(s);
    this.applyEvents(s, body.events);
    this.applyAnswers(s, body.answers);
    this.applyTexts(s, body.texts);
    if (submit && !s.submitted && this.state === "RUNNING") {
      s.submitted = true; s.submittedAt = this.now(); s.locked = false;
      const total = this.config.questions.length, a = this.answeredCount(s);
      s.events.push({ time: s.submittedAt, type: "submit", severity: "info", text: this.tr(`Submitted (${a}/${total} answered)`, `سلّم (أجاب عن ${a} من ${total})`) });
    }
    return this.statusOf(s);
  }
  exam(body) {
    const s = this.students.get(String(body.id || ""));
    if (!s) return this.unknown();
    const cfg = this.config;
    if (!cfg) return this.err("No exam");
    if (s.removed) return this.err("Removed");
    if (this.state !== "RUNNING") return this.err(this.tr("The exam is not open", "الامتحان غير مفتوح"));
    const questions = s.qOrder.map((qi, k) => {
      const q = cfg.questions[qi];
      const order = s.optOrder.get(qi) || [...q.options.keys()];
      const qo = { qid: qi, n: k + 1, text: q.text, options: order.map(oi => ({ oid: oi, text: q.options[oi] })) };
      if (q.written) qo.type = "written";
      if (q.image) qo.img = "/img/" + q.image;
      return qo;
    });
    const answers = {}; for (const [k, v] of s.answers) answers[k] = v;
    const texts = {}; for (const [k, v] of s.texts) texts[k] = v;
    return { ok: true, title: cfg.title, questions, answers, texts, lang: cfg.lang };
  }

  // ---------------------------------------------------------------- teacher screen data
  info() {
    this.tick();
    const c = this.config;
    return {
      session: !!c, state: this.state, remainingSec: this.remainingSec(), title: c ? c.title : "",
      totalQuestions: c ? c.questions.length : 0, durationMin: c ? c.durationMin : 0,
      alertSeq: this.alertSeq, violationSeq: this.violationSeq, lang: c ? c.lang : "en",
      hasWritten: c ? c.questions.some(q => q.written) : false
    };
  }
  snapshot() {
    this.tick();
    const now = this.now();
    return [...this.students.values()].map(s => ({
      id: s.id, name: s.name, status: this.statusLabel(s, now), answered: this.answeredCount(s), score: this.score(s),
      violations: s.violations, warnings: s.warnings, pinned: s.pinned, locked: s.locked, web: s.web, platform: s.platform,
      events: s.events.slice(), texts: Object.fromEntries(s.texts), writtenOk: [...s.writtenOk], writtenGraded: s.writtenGraded
    }));
  }
  buildCsv() {
    const cfg = this.config; if (!cfg) return "";
    const arabic = cfg.lang === "ar", now = this.now(), total = cfg.questions.length;
    const header = arabic
      ? ["الاسم", "العلامة", "من", "النسبة", "الحالة", "وقت التسليم", "مخالفات", "تحذيرات", "التنبيهات", "الجهاز"]
      : ["Name", "Score", "Total", "Percent", "Status", "Submitted at", "Violations", "Warnings", "Alerts", "Device"];
    for (let i = 0; i < total; i++) header.push(arabic ? `س${i + 1}` : `Q${i + 1}`);
    const lines = [header.map(csvCell).join(",")];
    for (const s of this.students.values()) {
      const sc = this.score(s);
      const device = s.platform === "windows" ? (arabic ? "حاسوب ويندوز" : "Windows PC")
        : s.platform === "pcweb" ? (arabic ? "متصفح حاسوب (غير مقفل)" : "PC browser (not locked)")
        : s.platform === "web" ? (arabic ? "آيفون/متصفح" : "iPhone/browser") : "Android";
      const row = [s.name, sc, total, total ? Math.round(sc * 100 / total) + "%" : "", this.statusText(this.statusLabel(s, now), arabic),
        s.submittedAt ? hhmmss(s.submittedAt) : "", s.violations, s.warnings,
        s.events.filter(e => e.severity !== "info").map(e => `${hhmmss(e.time)} ${e.text}`).join(" | "), device];
      for (let i = 0; i < total; i++) {
        if (cfg.questions[i].written) {
          const t = s.texts.get(i) || "";
          row.push(t.trim() && s.writtenOk.has(i) ? t + " ✓" : t);
          continue;
        }
        const a = s.answers.get(i);
        row.push(a === undefined ? "" : (a === cfg.questions[i].correct ? letter(a, arabic) + " ✓" : letter(a, arabic)));
      }
      lines.push(row.map(csvCell).join(","));
    }
    const key = [arabic ? "مفتاح الإجابات" : "ANSWER KEY", "", "", "", "", "", "", "", "", ""];
    for (const q of cfg.questions) key.push(q.written ? (q.model || (arabic ? "(كتابي)" : "(written)")) : letter(q.correct, arabic));
    lines.push(key.map(csvCell).join(","));
    return lines.join("\r\n") + "\r\n";
  }

  /** Opens a new exam session from the teacher's settings. Returns null or an error message. */
  openSession(settings) {
    const arabicUi = settings.uiLang === "ar";
    const r = parser.parse(settings.questions || "", arabicUi);
    if (r.error) return r.error;
    for (let i = 0; i < r.questions.length; i++) {
      const img = r.questions[i].image;
      if (img && !fs.existsSync(path.join(this.imagesDir, img))) {
        return arabicUi ? `السؤال ${i + 1}: صورته غير موجودة على هذا الحاسوب. أضف الصورة من جديد أو احذف السطر [img:${img}].`
          : `Question ${i + 1}: its picture is missing on this computer. Add the picture again, or delete the line [img:${img}].`;
      }
    }
    const d = parseInt(settings.duration, 10);
    if (!(d >= 1 && d <= 600)) return arabicUi ? "يجب أن تكون المدة بين 1 و600 دقيقة" : "Time limit must be between 1 and 600 minutes";
    this.reset({
      title: String(settings.title || "").trim() || (arabicUi ? "امتحان" : "Exam"),
      durationMin: d,
      shuffleQuestions: !!settings.shuffleQ, shuffleAnswers: !!settings.shuffleA,
      pauseOnViolation: !!settings.pause, showScore: !!settings.showScore,
      questions: r.questions, lang: settings.examLang === "ar" ? "ar" : "en"
    });
    return null;
  }

  // ---------------------------------------------------------------- HTTP
  send(res, status, type, body, cache) {
    const buf = Buffer.isBuffer(body) ? body : Buffer.from(String(body), "utf8");
    res.writeHead(status, {
      "Content-Type": type, "Content-Length": buf.length, "Cache-Control": cache || "no-store",
      "Access-Control-Allow-Origin": "*", "Connection": "close"
    });
    res.end(buf);
  }
  json(res, obj) { this.send(res, 200, "application/json; charset=utf-8", JSON.stringify(obj)); }

  isLocal(req) {
    const a = req.socket.remoteAddress || "";
    return a === "127.0.0.1" || a === "::1" || a === "::ffff:127.0.0.1";
  }

  readBody(req, limit) {
    return new Promise((resolve) => {
      const chunks = []; let size = 0, over = false;
      req.on("data", c => { size += c.length; if (size > limit) over = true; else chunks.push(c); });
      req.on("end", () => resolve(over ? null : Buffer.concat(chunks).toString("utf8")));
      req.on("error", () => resolve(null));
    });
  }

  async handle(req, res) {
    try {
      const url = new URL(req.url, "http://x");
      const p = url.pathname;
      if (p.startsWith("/admin/") || p === "/teacher") {
        if (!this.isLocal(req)) return this.send(res, 403, "text/plain", "Forbidden");
        return await this.handleAdmin(req, res, url);
      }
      if (req.method === "GET" && p !== "/ping") {
        if ((p === "/" || p === "/index.html" || p === "/exam") && this.webPage) return this.send(res, 200, "text/html; charset=utf-8", this.webPage);
        if (p.startsWith("/img/")) {
          const name = decodeURIComponent(p.slice(5));
          if (SAFE_NAME.test(name)) {
            const f = path.join(this.imagesDir, name);
            if (fs.existsSync(f)) return this.send(res, 200, name.toLowerCase().endsWith(".png") ? "image/png" : "image/jpeg", fs.readFileSync(f), "max-age=3600");
          }
        }
        return this.send(res, 404, "text/plain; charset=utf-8", "Not found");
      }
      const text = await this.readBody(req, 2000000);
      let body = {};
      try { body = text ? JSON.parse(text) : {}; } catch (e) { body = {}; }
      if (!body || typeof body !== "object") body = {};
      for (const [k, v] of url.searchParams) if (!(k in body)) body[k] = v;
      body._ua = String(req.headers["user-agent"] || "").slice(0, 300);
      let out;
      try { out = this.route(p, body); } catch (e) { out = this.err(e.message || "Server error"); }
      return this.json(res, out);
    } catch (e) {
      try { this.json(res, this.err("Server error")); } catch (e2) { /* ignore */ }
    }
  }

  // ---------------------------------------------------------------- teacher screen API (this computer only)
  settingsFile() { return path.join(this.dataDir, "teacher.json"); }
  loadSettings() { try { return JSON.parse(fs.readFileSync(this.settingsFile(), "utf8")); } catch (e) { return {}; } }
  saveSettings(s) { try { fs.writeFileSync(this.settingsFile(), JSON.stringify(s, null, 2), "utf8"); } catch (e) { /* ignore */ } }

  async handleAdmin(req, res, url) {
    const p = url.pathname;
    if (p === "/teacher") return this.send(res, 200, "text/html; charset=utf-8", this.teacherPage || "Missing teacher page");
    if (req.method === "GET" && p === "/admin/state") {
      return this.json(res, {
        info: this.info(), students: this.snapshot(), alerts: this.alerts.slice(-30),
        addresses: localAddresses(), questions: this.config ? this.config.questions.map(q => ({ text: q.text, written: q.written, model: q.model })) : []
      });
    }
    if (req.method === "GET" && p === "/admin/settings") return this.json(res, this.loadSettings());
    if (req.method === "GET" && p === "/admin/samples") return this.json(res, { en: parser.SAMPLE, ar: parser.SAMPLE_AR });
    if (req.method === "GET" && p === "/admin/csv") return this.send(res, 200, "text/csv; charset=utf-8", Buffer.concat([Buffer.from([0xEF, 0xBB, 0xBF]), Buffer.from(this.buildCsv(), "utf8")]));
    if (req.method === "GET" && p === "/admin/qr") {
      const svg = this.qr ? await this.qr(url.searchParams.get("text") || "") : "";
      return this.send(res, 200, "image/svg+xml", svg || "<svg xmlns='http://www.w3.org/2000/svg'/>");
    }
    const text = await this.readBody(req, 30000000);
    let body = {};
    try { body = text ? JSON.parse(text) : {}; } catch (e) { body = {}; }
    switch (p) {
      case "/admin/settings": this.saveSettings(body); return this.json(res, { ok: true });
      case "/admin/parse": {
        const r = parser.parse(body.text || "", body.uiLang === "ar");
        const missing = (r.questions || []).map(q => q.image && !fs.existsSync(path.join(this.imagesDir, q.image)) ? q.image : null);
        return this.json(res, { ...r, missing });
      }
      case "/admin/image": {
        const m = /^data:image\/(jpeg|png);base64,(.+)$/.exec(String(body.dataUrl || ""));
        if (!m) return this.json(res, { ok: false, error: "Not a picture" });
        const name = "img_" + Date.now() + (m[1] === "png" ? ".png" : ".jpg");
        fs.writeFileSync(path.join(this.imagesDir, name), Buffer.from(m[2], "base64"));
        return this.json(res, { ok: true, name });
      }
      case "/admin/open": {
        this.saveSettings(body);
        const e = this.openSession(body);
        return this.json(res, e ? { ok: false, error: e } : { ok: true });
      }
      case "/admin/close": this.reset(null); return this.json(res, { ok: true });
      case "/admin/action": {
        this.tick();
        const a = body.action;
        if (a === "start") this.startExam();
        else if (a === "end") this.endExam();
        else if (a === "add5") this.addMinutes(5);
        else if (a === "unlock") this.unlock(body.id);
        else if (a === "remove") this.remove(body.id);
        else if (a === "grade") this.gradeWritten(body.id, body.correct);
        return this.json(res, { ok: true });
      }
      default: return this.send(res, 404, "text/plain", "Not found");
    }
  }
}

/** This computer's addresses that students can reach, best guess first (hotspot, Wi-Fi, Ethernet). */
function localAddresses() {
  const found = [];
  const ifs = os.networkInterfaces();
  for (const name of Object.keys(ifs)) {
    for (const a of ifs[name] || []) {
      if (a.family !== "IPv4" && a.family !== 4) continue;
      if (a.internal || a.address.startsWith("169.254.")) continue;
      const n = name.toLowerCase();
      let rank = 5;
      if (a.address === "192.168.137.1" || n.includes("local area connection*")) rank = 0;       // Windows Mobile hotspot
      else if (n.includes("wi-fi") || n.includes("wifi") || n.includes("wlan") || n.includes("wireless")) rank = 1;
      else if (n.includes("ethernet") || n.startsWith("eth") || n.startsWith("en")) rank = 2;
      if (n.includes("vmware") || n.includes("virtualbox") || n.includes("vethernet") || n.includes("hyper-v") || n.includes("docker") || n.includes("wsl")) rank = 9;
      found.push({ rank, addr: `${a.address}:${PORT}`, name, netmask: a.netmask, ip: a.address });
    }
  }
  found.sort((x, y) => x.rank - y.rank);
  const seen = new Set();
  return found.filter(f => !seen.has(f.addr) && seen.add(f.addr)).map(f => ({ addr: f.addr, name: f.name, ip: f.ip, netmask: f.netmask }));
}

module.exports = { ExamServer, localAddresses, PORT };
