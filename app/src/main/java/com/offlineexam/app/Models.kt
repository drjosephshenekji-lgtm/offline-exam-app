package com.offlineexam.app

data class Question(val text: String, val options: List<String>, val correct: Int)

data class ExamConfig(
    val title: String,
    val durationMin: Int,
    val shuffleQuestions: Boolean,
    val shuffleAnswers: Boolean,
    val pauseOnViolation: Boolean,
    val showScore: Boolean,
    val questions: List<Question>
)

class ParseResult(val questions: List<Question>, val error: String?)

/**
 * Reads questions written in this simple format:
 *
 *   1. What is the capital of France?
 *   a) London
 *   b) Paris *
 *   c) Rome
 *
 * The correct answer is marked with a star (*). Blank lines are ignored.
 * Answer letters A-F (or Arabic أ ب ج د هـ و) followed by ) . : or - are accepted.
 */
object QuestionParser {
    private val optionRegex =
        Regex("^(\\*?)\\s*([A-Fa-f]|أ|ا|ب|ج|د|هـ|ه|و)\\s*[).:\\-]\\s*(.+)$")
    private val numberPrefix =
        Regex("^(?:[Qq]\\s*\\d*\\s*[:.)\\-]\\s*|\\d+\\s*[.):\\-]\\s+)")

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
d) 48"""

    fun parse(text: String): ParseResult {
        val out = ArrayList<Question>()
        var qText: StringBuilder? = null
        val opts = ArrayList<String>()
        var correct = -1
        var correctCount = 0

        fun finish(): String? {
            val t = qText ?: return null
            val n = out.size + 1
            val preview = t.toString().take(40)
            if (opts.size < 2) return "Question $n has fewer than 2 answers: \"$preview\""
            if (correctCount == 0) return "Question $n has no correct answer. Put * after the correct answer: \"$preview\""
            if (correctCount > 1) return "Question $n has more than one answer marked with *: \"$preview\""
            out.add(Question(t.toString().trim(), ArrayList(opts), correct))
            qText = null
            opts.clear()
            correct = -1
            correctCount = 0
            return null
        }

        val lines = text.lines()
        for (i in lines.indices) {
            val line = lines[i].trim()
            if (line.isEmpty()) continue
            val m = optionRegex.find(line)
            if (m != null) {
                if (qText == null) {
                    return ParseResult(out, "Line ${i + 1}: an answer appears before any question: \"${line.take(40)}\"")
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
                if (body.isEmpty()) return ParseResult(out, "Line ${i + 1}: empty answer")
                if (opts.size >= 6) return ParseResult(out, "Line ${i + 1}: a question can have at most 6 answers")
                if (isCorrect) {
                    correct = opts.size
                    correctCount++
                }
                opts.add(body)
            } else {
                if (qText != null && opts.isNotEmpty()) {
                    val e = finish()
                    if (e != null) return ParseResult(out, e)
                }
                val current = qText
                if (current == null) {
                    qText = StringBuilder(line.replaceFirst(numberPrefix, ""))
                } else {
                    current.append('\n').append(line)
                }
            }
        }
        val e = finish()
        if (e != null) return ParseResult(out, e)
        if (out.isEmpty()) return ParseResult(out, "No questions found.")
        return ParseResult(out, null)
    }
}
