"use strict";
// Offline Exam for Windows — one app with two modes:
//  • Teacher: runs the exam server on this computer (same protocol as the Android app) and shows the control screen.
//  • Student: opens a locked full-screen exam window that joins a teacher (Android phone or Windows PC).

const {
  app, BrowserWindow, ipcMain, globalShortcut, screen, clipboard, dialog, powerSaveBlocker, Menu
} = require("electron");
const path = require("path");
const fs = require("fs");
const dgram = require("dgram");
const QR = require("qrcode");
const { ExamServer, localAddresses, PORT } = require("./server");

const DISCOVERY_PORT = 41234;
const UI = path.join(__dirname, "ui");

let homeWin = null, teacherWin = null, studentWin = null;
let server = null, beaconTimer = null, beaconSock = null;
let teacherBlocker = null;

// ---------------------------------------------------------------- app start
if (!app.requestSingleInstanceLock()) { app.quit(); }
app.on("second-instance", () => {
  const w = studentWin || teacherWin || homeWin;
  if (w) { if (w.isMinimized()) w.restore(); w.show(); w.focus(); }
});
Menu.setApplicationMenu(null);

app.whenReady().then(createHome);
app.on("window-all-closed", () => { stopServer(); app.quit(); });
app.on("will-quit", () => globalShortcut.unregisterAll());

function createHome() {
  homeWin = new BrowserWindow({
    width: 980, height: 760, minWidth: 720, minHeight: 600, title: "Offline Exam", show: false,
    backgroundColor: "#F3F5F9",
    webPreferences: { preload: path.join(__dirname, "preload.js"), contextIsolation: true, nodeIntegration: false, sandbox: true }
  });
  homeWin.loadFile(path.join(UI, "home.html"));
  homeWin.once("ready-to-show", () => homeWin.show());
  homeWin.on("closed", () => { homeWin = null; });
}

function t(lang, en, ar) { return lang === "ar" ? ar : en; }

// ---------------------------------------------------------------- teacher mode
function resultsDir() {
  const d = path.join(app.getPath("documents"), "OfflineExam");
  fs.mkdirSync(d, { recursive: true });
  return d;
}

async function startServer() {
  if (server) return null;
  const s = new ExamServer({
    dataDir: path.join(app.getPath("userData"), "teacher"),
    webPage: fs.readFileSync(path.join(UI, "exam.html")),
    teacherPage: fs.readFileSync(path.join(UI, "teacher.html")),
    qr: (text) => QR.toString(text, { type: "svg", margin: 1, errorCorrectionLevel: "M" }),
    onEnded: (csv) => {
      try {
        const d = new Date(), p = (n) => String(n).padStart(2, "0");
        const f = path.join(resultsDir(), `exam_results_${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}_${p(d.getHours())}-${p(d.getMinutes())}.csv`);
        fs.writeFileSync(f, Buffer.concat([Buffer.from([0xEF, 0xBB, 0xBF]), Buffer.from(csv, "utf8")]));
      } catch (e) { /* ignore */ }
    }
  });
  try {
    await s.listen(PORT);
  } catch (e) {
    return e.code === "EADDRINUSE"
      ? "Port 8080 is already in use on this computer. Close the other program (or another copy of Offline Exam) and try again."
      : (e.message || String(e));
  }
  server = s;
  startBeacon();
  return null;
}

function stopServer() {
  if (beaconTimer) { clearInterval(beaconTimer); beaconTimer = null; }
  if (beaconSock) { try { beaconSock.close(); } catch (e) { /* ignore */ } beaconSock = null; }
  if (server) { server.close(); server = null; }
  if (teacherBlocker !== null) { try { powerSaveBlocker.stop(teacherBlocker); } catch (e) { /* ignore */ } teacherBlocker = null; }
}

/** Announces the open exam on the local network so Windows students can find it without typing an address. */
function broadcastAddr(ip, mask) {
  const a = ip.split(".").map(Number), m = (mask || "255.255.255.0").split(".").map(Number);
  if (a.length !== 4 || m.length !== 4) return null;
  return a.map((x, i) => (x & m[i]) | (~m[i] & 255)).join(".");
}
function startBeacon() {
  try {
    beaconSock = dgram.createSocket({ type: "udp4", reuseAddr: true });
    beaconSock.on("error", () => { /* ignore: discovery is optional */ });
    beaconSock.bind(() => {
      try { beaconSock.setBroadcast(true); } catch (e) { /* ignore */ }
      beaconTimer = setInterval(() => {
        if (!server || !server.hasSession()) return;
        const title = server.config.title;
        for (const a of localAddresses()) {
          const msg = Buffer.from(JSON.stringify({ app: "offlineexam", v: 1, addr: a.addr, title }));
          const targets = new Set(["255.255.255.255"]);
          const b = broadcastAddr(a.ip, a.netmask); if (b) targets.add(b);
          for (const tgt of targets) beaconSock.send(msg, DISCOVERY_PORT, tgt, () => {});
        }
      }, 2000);
    });
  } catch (e) { /* ignore */ }
}

ipcMain.handle("open-teacher", async (_e, lang) => {
  const err = await startServer();
  if (err) {
    dialog.showMessageBox(homeWin, { type: "error", title: "Offline Exam", message: t(lang, "Couldn't start the exam server", "تعذّر تشغيل خادم الامتحان"), detail: err });
    return false;
  }
  if (teacherBlocker === null) teacherBlocker = powerSaveBlocker.start("prevent-display-sleep");
  teacherWin = new BrowserWindow({
    width: 1366, height: 860, title: t(lang, "Offline Exam — Teacher", "الامتحان دون إنترنت — المعلم"), show: false,
    backgroundColor: "#F3F5F9",
    webPreferences: { contextIsolation: true, nodeIntegration: false, sandbox: true }
  });
  teacherWin.loadURL(`http://127.0.0.1:${PORT}/teacher?lang=${lang === "ar" ? "ar" : "en"}`);
  teacherWin.once("ready-to-show", () => { teacherWin.maximize(); teacherWin.show(); });
  teacherWin.webContents.setWindowOpenHandler(() => ({ action: "deny" }));
  // "Save results" downloads go to Documents\OfflineExam unless the teacher picks another place
  teacherWin.webContents.session.on("will-download", (_ev, item) => {
    item.setSaveDialogOptions({ defaultPath: path.join(resultsDir(), item.getFilename()) });
  });
  teacherWin.on("close", (e) => {
    if (server && server.hasSession() && server.state !== "ENDED") {
      const r = dialog.showMessageBoxSync(teacherWin, {
        type: "warning", buttons: [t(lang, "Keep exam open", "إبقاء الامتحان مفتوحًا"), t(lang, "Close anyway", "إغلاق على أي حال")],
        defaultId: 0, cancelId: 0, title: "Offline Exam",
        message: t(lang, "An exam session is open.", "هناك جلسة امتحان مفتوحة."),
        detail: t(lang, "Closing disconnects all students and clears this session. Save the results first if you need them.",
          "الإغلاق يقطع اتصال جميع الطلاب ويمسح هذه الجلسة. احفظ النتائج أولًا إن كنت تحتاجها.")
      });
      if (r === 0) { e.preventDefault(); return; }
    }
  });
  teacherWin.on("closed", () => {
    teacherWin = null;
    stopServer();
    if (homeWin) homeWin.show(); else createHome();
  });
  if (homeWin) homeWin.hide();
  return true;
});

// ---------------------------------------------------------------- student: find teachers on the network
ipcMain.handle("discover", () => new Promise((resolve) => {
  const found = new Map();
  let sock;
  try {
    sock = dgram.createSocket({ type: "udp4", reuseAddr: true });
  } catch (e) { resolve([]); return; }
  sock.on("message", (buf, rinfo) => {
    try {
      const m = JSON.parse(buf.toString("utf8"));
      if (m.app !== "offlineexam") return;
      // Prefer the address the packet actually came from (reachable from this computer)
      const port = String(m.addr || "").split(":")[1] || String(PORT);
      const addr = `${rinfo.address}:${port}`;
      found.set(addr, { addr, title: String(m.title || "") });
    } catch (e) { /* ignore */ }
  });
  sock.on("error", () => { try { sock.close(); } catch (e) { /* ignore */ } resolve([...found.values()]); });
  try { sock.bind(DISCOVERY_PORT); } catch (e) { resolve([]); return; }
  setTimeout(() => { try { sock.close(); } catch (e) { /* ignore */ } resolve([...found.values()]); }, 2600);
}));

// ---------------------------------------------------------------- student: the locked exam window
let examState = "join";
let studentBlocker = null, clipTimer = null;

function normalizeAddress(input) {
  let s = String(input || "").trim();
  s = s.replace(/^offlineexam:\/\//i, "").replace(/^https?:\/\//i, "").replace(/\/.*$/, "").trim();
  if (!/^[A-Za-z0-9.\-]+(:\d{1,5})?$/.test(s)) return null;
  if (!s.includes(":")) s += ":" + PORT;
  return s;
}

function report(type, severity) {
  if (!studentWin || studentWin.isDestroyed()) return;
  studentWin.webContents.executeJavaScript(
    `window.__examReport && window.__examReport(${JSON.stringify(type)}, ${JSON.stringify(severity)}, 0)`
  ).catch(() => {});
}

function canClose() { return examState !== "running"; }

function startRunningProtections() {
  try { clipboard.clear(); } catch (e) { /* ignore */ }
  if (!clipTimer) clipTimer = setInterval(() => { try { clipboard.clear(); } catch (e) { /* ignore */ } }, 4000);
  if (screen.getAllDisplays().length > 1) report("multi_display", "warning");
}
function stopRunningProtections() {
  if (clipTimer) { clearInterval(clipTimer); clipTimer = null; }
}

function registerKeys() {
  // PrintScreen variants: swallow the key (no screenshot is taken) and tell the teacher.
  for (const acc of ["PrintScreen", "Alt+PrintScreen", "Control+PrintScreen", "Shift+PrintScreen"]) {
    try { globalShortcut.register(acc, () => report("screenshot", "violation")); } catch (e) { /* ignore */ }
  }
}

ipcMain.handle("open-student", (_e, input, lang) => {
  const addr = normalizeAddress(input);
  if (!addr) return { ok: false, error: t(lang, "Type the address shown on the teacher's screen, e.g. 192.168.1.10:8080", "اكتب العنوان الظاهر على شاشة المعلم، مثل 192.168.1.10:8080") };
  if (studentWin) return { ok: true };
  examState = "join";

  studentWin = new BrowserWindow({
    show: false, kiosk: true, fullscreen: true, frame: false, alwaysOnTop: true, skipTaskbar: false,
    minimizable: false, maximizable: false, resizable: false, autoHideMenuBar: true, backgroundColor: "#F3F5F9",
    title: "Offline Exam",
    webPreferences: {
      preload: path.join(__dirname, "examPreload.js"), contextIsolation: true, nodeIntegration: false,
      sandbox: true, devTools: false, spellcheck: false
    }
  });
  // Screenshots, screen recording and screen sharing see a black window (Windows 10 2004+ hides it completely).
  studentWin.setContentProtection(true);
  studentWin.setAlwaysOnTop(true, "screen-saver");
  registerKeys();
  studentBlocker = powerSaveBlocker.start("prevent-display-sleep");

  const wc = studentWin.webContents;
  const origin = `http://${addr}`;
  wc.setWindowOpenHandler(() => ({ action: "deny" }));
  wc.on("will-navigate", (ev, url) => { if (!url.startsWith(origin + "/")) ev.preventDefault(); });
  wc.on("before-input-event", (ev, input) => {
    const k = String(input.key || "").toLowerCase();
    const ctrl = input.control || input.meta;
    // devtools, reload, print, close-tab, save, find, zoom reset… are not needed in an exam
    if (k === "f12" || k === "f5" || k === "f11" || (ctrl && ["r", "p", "w", "s", "o", "n", "t", "f", "i", "j", "u"].includes(k)) ||
        (ctrl && input.shift && ["i", "j", "c"].includes(k)) || (input.alt && k === "f4")) {
      ev.preventDefault();
    }
  });
  wc.on("render-process-gone", () => { if (studentWin && !studentWin.isDestroyed()) studentWin.reload(); });
  wc.on("did-fail-load", (_ev, code, desc, url, isMain) => {
    if (!isMain || code === -3) return; // -3 = aborted (normal during navigation)
    const msg = t(lang, `Can't reach the teacher at ${addr}.`, `تعذّر الوصول إلى المعلم على ${addr}.`);
    const detail = t(lang,
      "Check that this computer is on the same Wi-Fi / network as the teacher, that the teacher opened the session, and that the address is right.",
      "تأكد أن هذا الحاسوب على نفس شبكة المعلم، وأن المعلم فتح الجلسة، وأن العنوان صحيح.");
    closeStudent(true);
    dialog.showMessageBox(homeWin, { type: "error", title: "Offline Exam", message: msg, detail });
  });

  studentWin.on("blur", () => {
    if (examState !== "running" && examState !== "waiting") return;
    // Bring the exam back in front (the page itself reports leaving to the teacher).
    setTimeout(() => {
      if (!studentWin || studentWin.isDestroyed() || examState === "terminal") return;
      studentWin.setAlwaysOnTop(true, "screen-saver");
      studentWin.show(); studentWin.moveTop(); studentWin.focus();
    }, 300);
  });
  studentWin.on("close", (ev) => {
    if (!canClose()) { ev.preventDefault(); report("close_attempt", "warning"); }
  });
  studentWin.on("closed", () => {
    studentWin = null;
    screen.removeListener("display-added", onDisplayAdded);
    globalShortcut.unregisterAll();
    stopRunningProtections();
    if (studentBlocker !== null) { try { powerSaveBlocker.stop(studentBlocker); } catch (e) { /* ignore */ } studentBlocker = null; }
    if (homeWin) homeWin.show(); else createHome();
  });
  screen.on("display-added", onDisplayAdded);

  studentWin.loadURL(`${origin}/?client=windows`);
  studentWin.once("ready-to-show", () => { studentWin.show(); studentWin.focus(); });
  if (homeWin) homeWin.hide();
  return { ok: true };
});

function onDisplayAdded() { if (examState === "running") report("multi_display", "warning"); }

function closeStudent(force) {
  if (!studentWin) return;
  if (force) examState = "join";
  screen.removeListener("display-added", onDisplayAdded);
  if (canClose()) studentWin.destroy();
}

// messages from the exam page (examPreload.js)
ipcMain.on("exam-state", (_e, st) => {
  const prev = examState;
  examState = ["join", "waiting", "running", "terminal"].includes(st) ? st : examState;
  if (examState === "running" && prev !== "running") startRunningProtections();
  if (examState !== "running" && prev === "running") stopRunningProtections();
  if (examState === "terminal") globalShortcut.unregisterAll();
});
ipcMain.on("exam-quit", () => { if (canClose()) closeStudent(false); });
