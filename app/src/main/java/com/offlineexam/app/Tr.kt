package com.offlineexam.app

/** Current screen language for this phone (plain Kotlin, no Android classes). */
object Tr {
    @Volatile var ar = false

    /** Answer letters: A B C … or أ ب ج … */
    fun letter(i: Int, arabic: Boolean = ar): String {
        val arLetters = arrayOf("أ", "ب", "ج", "د", "هـ", "و", "ز", "ح")
        return if (arabic) arLetters.getOrElse(i) { (i + 1).toString() } else ('A' + i).toString()
    }
}

/** Picks the English or Arabic text for the current screen language. */
fun t(en: String, ar: String): String = if (Tr.ar) ar else en
