/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v1.1：常驻工具栏的定制（放哪几个按钮、什么顺序）
 */
package org.fcitx.fcitx5.android.input.eric

import android.content.Context
import android.content.SharedPreferences
import androidx.annotation.DrawableRes
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.utils.WeakHashSet
import org.fcitx.fcitx5.android.utils.appContext

/**
 * 常驻工具栏（logo 和收起按钮中间那一排）最少 [MIN] 个、最多 [MAX] 个，其余的在功能菜单（展开页）里。
 * 在功能菜单点「定制工具栏」可以拖动调整，点「保存」才生效。
 */
object EricToolbar {

    /** 能放进常驻工具栏的功能 */
    enum class Tool(@DrawableRes val icon: Int, val label: String) {
        Layout(R.drawable.ic_eric_keyboard, "键盘切换"),
        Voice(R.drawable.ic_eric_mic, "语音输入"),
        Translate(R.drawable.ic_eric_translate, "输入翻译"),
        Ai(R.drawable.ic_eric_ai, "AI 写作"),
        Cursor(R.drawable.ic_eric_cursor, "光标编辑"),
        Phrase(R.drawable.ic_eric_phrase, "常用语"),
        Emoji(R.drawable.ic_eric_emoji, "表情"),
        /** v1.2：剪贴板从功能菜单的固定项改成可放进常驻工具栏 */
        Clipboard(R.drawable.ic_eric_clipboard, "剪贴板")
    }

    const val MIN = 4
    const val MAX = 6

    val DEFAULT = listOf(Tool.Layout, Tool.Voice, Tool.Translate, Tool.Ai, Tool.Cursor, Tool.Emoji)

    private val prefs: SharedPreferences by lazy {
        appContext.getSharedPreferences("eric_toolbar", Context.MODE_PRIVATE)
    }

    private const val KEY = "tools"

    /** 当前的常驻工具栏 */
    fun load(): List<Tool> {
        val saved = prefs.getString(KEY, null) ?: return DEFAULT
        val list = saved.split(',').mapNotNull { name -> Tool.entries.firstOrNull { it.name == name } }.distinct()
        return if (list.size in MIN..MAX) list else DEFAULT
    }

    fun save(list: List<Tool>) {
        if (list.size !in MIN..MAX) return
        prefs.edit().putString(KEY, list.joinToString(",") { it.name }).apply()
        listeners.forEach { it.invoke() }
    }

    private val listeners = WeakHashSet<() -> Unit>()

    /** 保存后通知（工具栏重新排按钮）。弱引用，调用方自己持有回调 */
    fun addListener(l: () -> Unit) {
        listeners.add(l)
    }
}
