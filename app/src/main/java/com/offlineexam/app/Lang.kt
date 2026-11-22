package com.offlineexam.app

import android.app.Activity
import android.content.Context
import android.view.View
import java.util.Locale

/**
 * App language (English / Arabic) for this phone's screens.
 * The choice is saved; until the user picks, the phone's own language decides.
 */
object Lang {
    val ar: Boolean get() = Tr.ar
    private var loaded = false

    fun init(ctx: Context) {
        if (loaded) return
        val saved = ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getString("lang", null)
        Tr.ar = if (saved != null) saved == "ar" else Locale.getDefault().language == "ar"
        loaded = true
    }

    /** True when the user picked a language themselves (not just the phone default). */
    fun chosen(ctx: Context): Boolean =
        ctx.getSharedPreferences("app", Context.MODE_PRIVATE).getString("lang", null) != null

    fun set(ctx: Context, arabic: Boolean, remember: Boolean = true) {
        Tr.ar = arabic
        loaded = true
        if (remember) {
            ctx.getSharedPreferences("app", Context.MODE_PRIVATE).edit()
                .putString("lang", if (arabic) "ar" else "en").apply()
        }
    }

    /** Right-to-left layout for Arabic. Call after setContentView. */
    fun apply(activity: Activity) {
        activity.window.decorView.layoutDirection =
            if (Tr.ar) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
    }
}
