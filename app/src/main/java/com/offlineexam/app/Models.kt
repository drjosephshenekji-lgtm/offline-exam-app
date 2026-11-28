package com.offlineexam.app

data class Question(
    val text: String,
    val options: List<String>,
    val correct: Int,
    val image: String? = null,         // picture file name, or null
    val written: Boolean = false,      // the student types the answer (graded by the teacher)
    val model: String? = null          // optional model answer for a written question (teacher only)
) {
    val isMcq: Boolean get() = !written
}

data class ExamConfig(
    val title: String,
    val durationMin: Int,
    val shuffleQuestions: Boolean,
    val shuffleAnswers: Boolean,
    val pauseOnViolation: Boolean,
    val showScore: Boolean,
    val questions: List<Question>,
    val lang: String = "en"            // "en" or "ar": students' web page, alerts and results
)

/**
 * questionLines[i]: line number of question i's first line.
 * insertLines[i]: line number where a picture line can be inserted for question i (just before its answers).
 * imageLines[i]: line number of question i's picture line, or -1.
 */
class ParseResult(
    val questions: List<Question>,
    val error: String?,
    val insertLines: List<Int> = emptyList(),
    val imageLines: List<Int> = emptyList()
)

/**
 * Reads questions written in this simple format:
 *
 *   1. What is the capital of France?
 *   [img:img_123.jpg]          (optional picture, added with the "Add picture" button)
 *   a) London
 *   b) Paris *
 *   c) Rome
 *
 * The correct answer is marked with a star (*). Blank lines are ignored.
 * A question followed by the line [written] (or [كتابي]) has no choices: the student types the answer.
 * An optional model answer for the teacher: [written: the expected answer].
 * Answer letters A-F (or Arabic أ ب ج د هـ و) followed by ) . : or - are accepted.
 */
object QuestionParser {
    private val optionRegex =
        Regex("^(\\*?)\\s*([A-Fa-f]|أ|ا|ب|ج|د|هـ|ه|و)\\s*[).:\\-]\\s*(.+)$")
    private val numberPrefix =
        Regex("^(?:[Qq]\\s*\\d*\\s*[:.)\\-]\\s*|س\\s*\\d*\\s*[:.)\\-]\\s*|[0-9٠-٩]+\\s*[.):\\-]\\s+)")
    val writtenRegex = Regex(
        "^\\[\\s*(?:written|essay|text|كتابي|مقالي)\\s*(?:[:：]\\s*(.*?))?\\s*]$", RegexOption.IGNORE_CASE
    )
    val imageRegex = Regex("^\\[\\s*(?:img|image|صورة)\\s*:\\s*([A-Za-z0-9_.\\-]+)\\s*]$", RegexOption.IGNORE_CASE)

    const val SAMPLE = """1. What is the capital of France?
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
[written: because of chlorophyll]"""

    const val SAMPLE_AR = """1. ما عاصمة سوريا؟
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
[كتابي: بسبب اليخضور (الكلوروفيل)]"""

    private fun e(en: String, ar: String) = t(en, ar)

    fun parse(text: String): ParseResult {
        val out = ArrayList<Question>()
        val insertLines = ArrayList<Int>()
        val imageLines = ArrayList<Int>()
        var qText: StringBuilder? = null
        var qInsert = -1
        var qImage: String? = null
        var qImageLine = -1
        var qWritten = false
        var qModel: String? = null
        val opts = ArrayList<String>()
        var correct = -1
        var correctCount = 0

        fun finish(): String? {
            val tx = qText ?: return null
            val n = out.size + 1
            val preview = tx.toString().take(40)
            if (qWritten) {
                if (opts.isNotEmpty()) return e(
                    "Question $n is marked as written but also has answers a) b)…: \"$preview\"",
                    "السؤال $n عليه علامة [كتابي] وفيه أيضًا إجابات أ) ب)…: \"$preview\""
                )
                out.add(Question(tx.toString().trim(), emptyList(), -1, qImage, true, qModel))
                insertLines.add(qInsert)
                imageLines.add(qImageLine)
                qText = null
                qInsert = -1
                qImage = null
                qImageLine = -1
                qWritten = false
                qModel = null
                return null
            }
            if (opts.size < 2) return e(
                "Question $n has fewer than 2 answers: \"$preview\"",
                "السؤال $n فيه أقل من إجابتين: \"$preview\""
            )
            if (correctCount == 0) return e(
                "Question $n has no correct answer. Put * after the correct answer: \"$preview\"",
                "السؤال $n بلا إجابة صحيحة. ضع * بعد الإجابة الصحيحة: \"$preview\""
            )
            if (correctCount > 1) return e(
                "Question $n has more than one answer marked with *: \"$preview\"",
                "السؤال $n فيه أكثر من إجابة عليها *: \"$preview\""
            )
            out.add(Question(tx.toString().trim(), ArrayList(opts), correct, qImage))
            insertLines.add(qInsert)
            imageLines.add(qImageLine)
            qText = null
            qInsert = -1
            qImage = null
            qImageLine = -1
            opts.clear()
            correct = -1
            correctCount = 0
            return null
        }

        val lines = text.lines()
        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue

            val wr = writtenRegex.find(line)
            if (wr != null) {
                if (qText == null) {
                    return ParseResult(out, e(
                        "Line ${i + 1}: [written] appears before any question",
                        "السطر ${i + 1}: [كتابي] قبل أي سؤال"
                    ))
                }
                qWritten = true
                qModel = wr.groupValues[1].trim().ifEmpty { null }
                continue
            }

            val img = imageRegex.find(line)
            if (img != null) {
                if (qText == null) {
                    return ParseResult(out, e(
                        "Line ${i + 1}: a picture line appears before any question",
                        "السطر ${i + 1}: سطر صورة قبل أي سؤال"
                    ))
                }
                qImage = img.groupValues[1]
                qImageLine = i
                if (opts.isEmpty()) qInsert = i + 1
                continue
            }

            val m = optionRegex.find(line)
            if (m != null) {
                if (qText == null) {
                    return ParseResult(out, e(
                        "Line ${i + 1}: an answer appears before any question: \"${line.take(40)}\"",
                        "السطر ${i + 1}: إجابة قبل أي سؤال: \"${line.take(40)}\""
                    ))
                }
                var body = m.groupValues[3].trim()
                var isCorrect = m.groupValues[1] == "*"
                if (body.endsWith("*")) {
                    isCorrect = true
                    body = body.dropLast(1).trim()
                }
                if (body.startsWith("*")) {
                    isCorrect = true
                    body = body.drop(1).trim()
                }
                if (body.isEmpty()) return ParseResult(out, e("Line ${i + 1}: empty answer", "السطر ${i + 1}: إجابة فارغة"))
                if (opts.size >= 6) return ParseResult(out, e(
                    "Line ${i + 1}: a question can have at most 6 answers",
                    "السطر ${i + 1}: السؤال يمكن أن يحوي 6 إجابات كحد أقصى"
                ))
                if (opts.isEmpty() && qImageLine < 0) qInsert = i
                if (isCorrect) {
                    correct = opts.size
                    correctCount++
                }
                opts.add(body)
            } else {
                if (qText != null && (opts.isNotEmpty() || qWritten)) {
                    val err = finish()
                    if (err != null) return ParseResult(out, err)
                }
                val current = qText
                if (current == null) {
                    qText = StringBuilder(line.replaceFirst(numberPrefix, ""))
                } else {
                    current.append('\n').append(line)
                }
                qInsert = i + 1
            }
        }
        val err = finish()
        if (err != null) return ParseResult(out, err)
        if (out.isEmpty()) return ParseResult(out, e("No questions found.", "لم يتم العثور على أسئلة."))
        return ParseResult(out, null, insertLines, imageLines)
    }
}
