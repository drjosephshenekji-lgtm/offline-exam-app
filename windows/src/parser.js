"use strict";
// Reads questions written in the same text format as the Android app:
//
//   1. What is the capital of France?
//   [img:img_123.jpg]              (optional picture)
//   a) London
//   b) Paris *                     (* marks the correct answer)
//
//   2. Explain osmosis.
//   [written: expected answer]     (written-answer question; model answer optional)

const optionRegex = /^(\*?)\s*([A-Fa-f]|أ|ا|ب|ج|د|هـ|ه|و)\s*[).:\-]\s*(.+)$/;
const numberPrefix = /^(?:[Qq]\s*\d*\s*[:.)\-]\s*|س\s*\d*\s*[:.)\-]\s*|[0-9٠-٩]+\s*[.):\-]\s+)/;
const imageRegex = /^\[\s*(?:img|image|صورة)\s*:\s*([A-Za-z0-9_.\-]+)\s*]$/i;
const writtenRegex = /^\[\s*(?:written|essay|text|كتابي|مقالي)\s*(?:[:：]\s*(.*?))?\s*]$/i;

const SAMPLE = `1. What is the capital of France?
a) London
b) Paris *
c) Rome
d) Madrid

2. Which planet is known as the Red Planet?
a) Venus
b) Jupiter
c) Mars *
d) Saturn

3. 7 × 8 = ?
a) 54
b) 56 *
c) 64
d) 48

4. In one sentence, why do leaves look green?
[written: because of chlorophyll]`;

const SAMPLE_AR = `1. ما عاصمة سوريا؟
أ) حلب
ب) دمشق *
ج) حمص
د) اللاذقية

2. ما الكوكب المعروف بالكوكب الأحمر؟
أ) الزهرة
ب) المشتري
ج) المريخ *
د) زحل

3. ناتج 7 × 8 = ؟
أ) 54
ب) 56 *
ج) 64
د) 48

4. اشرح في جملة واحدة: لماذا تبدو أوراق النبات خضراء؟
[كتابي: بسبب اليخضور (الكلوروفيل)]`;

/** @returns {{questions: Array, error: string|null, insertLines: number[], imageLines: number[]}} */
function parse(text, arabic) {
  const e = (en, ar) => (arabic ? ar : en);
  const out = [], insertLines = [], imageLines = [];
  let qText = null, qInsert = -1, qImage = null, qImageLine = -1, qWritten = false, qModel = null;
  let opts = [], correct = -1, correctCount = 0;

  function reset() {
    qText = null; qInsert = -1; qImage = null; qImageLine = -1; qWritten = false; qModel = null;
    opts = []; correct = -1; correctCount = 0;
  }

  function finish() {
    if (qText === null) return null;
    const n = out.length + 1;
    const preview = qText.slice(0, 40);
    if (qWritten) {
      if (opts.length) return e(
        `Question ${n} is marked as written but also has answers a) b)…: "${preview}"`,
        `السؤال ${n} عليه علامة [كتابي] وفيه أيضًا إجابات أ) ب)…: "${preview}"`);
      out.push({ text: qText.trim(), options: [], correct: -1, image: qImage, written: true, model: qModel });
    } else {
      if (opts.length < 2) return e(`Question ${n} has fewer than 2 answers: "${preview}"`, `السؤال ${n} فيه أقل من إجابتين: "${preview}"`);
      if (correctCount === 0) return e(
        `Question ${n} has no correct answer. Put * after the correct answer: "${preview}"`,
        `السؤال ${n} بلا إجابة صحيحة. ضع * بعد الإجابة الصحيحة: "${preview}"`);
      if (correctCount > 1) return e(
        `Question ${n} has more than one answer marked with *: "${preview}"`,
        `السؤال ${n} فيه أكثر من إجابة عليها *: "${preview}"`);
      out.push({ text: qText.trim(), options: opts.slice(), correct, image: qImage, written: false, model: null });
    }
    insertLines.push(qInsert);
    imageLines.push(qImageLine);
    reset();
    return null;
  }

  const lines = String(text || "").split(/\r?\n/);
  for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line) continue;

    const wr = writtenRegex.exec(line);
    if (wr) {
      if (qText === null) return { questions: out, error: e(`Line ${i + 1}: [written] appears before any question`, `السطر ${i + 1}: [كتابي] قبل أي سؤال`) };
      qWritten = true;
      qModel = (wr[1] || "").trim() || null;
      continue;
    }

    const img = imageRegex.exec(line);
    if (img) {
      if (qText === null) return { questions: out, error: e(`Line ${i + 1}: a picture line appears before any question`, `السطر ${i + 1}: سطر صورة قبل أي سؤال`) };
      qImage = img[1];
      qImageLine = i;
      if (!opts.length) qInsert = i + 1;
      continue;
    }

    const m = optionRegex.exec(line);
    if (m) {
      if (qText === null) return { questions: out, error: e(`Line ${i + 1}: an answer appears before any question: "${line.slice(0, 40)}"`, `السطر ${i + 1}: إجابة قبل أي سؤال: "${line.slice(0, 40)}"`) };
      let body = m[3].trim();
      let isCorrect = m[1] === "*";
      if (body.endsWith("*")) { isCorrect = true; body = body.slice(0, -1).trim(); }
      if (body.startsWith("*")) { isCorrect = true; body = body.slice(1).trim(); }
      if (!body) return { questions: out, error: e(`Line ${i + 1}: empty answer`, `السطر ${i + 1}: إجابة فارغة`) };
      if (opts.length >= 6) return { questions: out, error: e(`Line ${i + 1}: a question can have at most 6 answers`, `السطر ${i + 1}: السؤال يمكن أن يحوي 6 إجابات كحد أقصى`) };
      if (!opts.length && qImageLine < 0) qInsert = i;
      if (isCorrect) { correct = opts.length; correctCount++; }
      opts.push(body);
    } else {
      if (qText !== null && (opts.length || qWritten)) {
        const err = finish();
        if (err) return { questions: out, error: err };
      }
      if (qText === null) qText = line.replace(numberPrefix, "");
      else qText += "\n" + line;
      qInsert = i + 1;
    }
  }
  const err = finish();
  if (err) return { questions: out, error: err };
  if (!out.length) return { questions: out, error: e("No questions found.", "لم يتم العثور على أسئلة.") };
  return { questions: out, error: null, insertLines, imageLines };
}

module.exports = { parse, SAMPLE, SAMPLE_AR, imageRegex };
