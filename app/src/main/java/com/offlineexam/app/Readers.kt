package com.offlineexam.app

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.os.Build
import android.view.accessibility.AccessibilityManager

/**
 * Apps switched on in Settings → Accessibility can read everything on the screen and draw over it,
 * even over a pinned, secure exam. Some screen translators and "AI helper" apps work this way.
 *
 * Real assistive tools (TalkBack, Select to Speak, Switch Access, Voice Access…) are not reported:
 * on Android 12+ the system tells us which services are accessibility tools; before that we use a list.
 */
object Readers {
    private val knownTools = setOf(
        "com.google.android.marvin.talkback",
        "com.samsung.android.accessibility.talkback",
        "com.samsung.accessibility",
        "com.android.switchaccess",
        "com.google.android.accessibility.switchaccess",
        "com.google.android.apps.accessibility.voiceaccess",
        "com.google.android.accessibility.selecttospeak",
        "com.google.audio.hearing.visualization.accessibility.scribe",
        "com.android.talkback",
    )

    class Found(val untrusted: List<String>, val tools: List<String>)

    fun find(ctx: Context): Found {
        val untrusted = ArrayList<String>()
        val tools = ArrayList<String>()
        try {
            val am = ctx.getSystemService(AccessibilityManager::class.java) ?: return Found(untrusted, tools)
            val list = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            for (info in list) {
                val si = info.resolveInfo?.serviceInfo
                val pkg = si?.packageName ?: ""
                val name = info.resolveInfo?.loadLabel(ctx.packageManager)?.toString()?.takeIf { it.isNotBlank() } ?: pkg
                if (pkg == ctx.packageName) continue
                val isTool = pkg in knownTools || (Build.VERSION.SDK_INT >= 31 && info.isAccessibilityTool)
                if (isTool) tools.add(name) else untrusted.add(name)
            }
        } catch (e: Exception) {
        }
        return Found(untrusted.distinct(), tools.distinct())
    }
}
