package com.offlineexam.app

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Colours used across the app. */
object C {
    val PRIMARY = Color.parseColor("#1E5AA8")
    val GREEN = Color.parseColor("#1E8E4E")
    val RED = Color.parseColor("#C62828")
    val ORANGE = Color.parseColor("#E07B00")
    val GRAY = Color.parseColor("#6B7280")
    val TEXT = Color.parseColor("#111827")
    val BG = Color.parseColor("#F3F5F9")
    val LINE = Color.parseColor("#E5E7EB")
    val LIGHT_RED = Color.parseColor("#FDECEC")
    val LIGHT_GREEN = Color.parseColor("#E8F6EE")
    val LIGHT_ORANGE = Color.parseColor("#FFF4E5")
}

fun Context.dp(v: Int): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

fun Context.rounded(color: Int, radiusDp: Int = 12, strokeColor: Int? = null): GradientDrawable {
    val d = GradientDrawable()
    d.setColor(color)
    d.cornerRadius = dp(radiusDp).toFloat()
    if (strokeColor != null) d.setStroke(dp(1), strokeColor)
    return d
}

fun Context.label(s: CharSequence, sizeSp: Float = 16f, color: Int = C.TEXT, bold: Boolean = false): TextView {
    val t = TextView(this)
    t.text = s
    t.textSize = sizeSp
    t.setTextColor(color)
    if (bold) t.setTypeface(t.typeface, Typeface.BOLD)
    t.setLineSpacing(0f, 1.15f)
    return t
}

fun Context.button(s: String, color: Int = C.PRIMARY, onClick: () -> Unit): Button {
    val b = Button(this)
    b.text = s
    b.isAllCaps = false
    b.textSize = 16f
    b.setTextColor(Color.WHITE)
    b.background = rounded(color, 10)
    b.setPadding(dp(16), dp(12), dp(16), dp(12))
    b.stateListAnimator = null
    b.setOnClickListener { onClick() }
    return b
}

fun Context.column(): LinearLayout {
    val l = LinearLayout(this)
    l.orientation = LinearLayout.VERTICAL
    return l
}

fun Context.card(): LinearLayout {
    val l = column()
    l.background = rounded(Color.WHITE, 14, C.LINE)
    l.setPadding(dp(16), dp(14), dp(16), dp(14))
    return l
}

/** Adds a full-width child with a top margin. */
fun LinearLayout.add(v: View, topMarginDp: Int = 10): View {
    val lp = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )
    lp.topMargin = context.dp(topMarginDp)
    addView(v, lp)
    return v
}

/** A scrolling page with a padded vertical column inside. */
fun Context.page(): Pair<ScrollView, LinearLayout> {
    val col = column()
    col.setPadding(dp(16), dp(8), dp(16), dp(40))
    val sv = ScrollView(this)
    sv.setBackgroundColor(C.BG)
    sv.isFillViewport = true
    sv.addView(
        col,
        ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    )
    return Pair(sv, col)
}

fun Context.toast(s: String) {
    Toast.makeText(this, s, Toast.LENGTH_LONG).show()
}

/** Credit line shown at the end of screens. */
fun Context.creditFooter(): TextView {
    val t = label(
        "Developed and conceptualized by\nDr. Joseph George Shenekji\nPhD in Biotechnology Engineering\nDr.Josephshenekji@gmail.com",
        13f, C.GRAY
    )
    t.gravity = android.view.Gravity.CENTER
    return t
}
