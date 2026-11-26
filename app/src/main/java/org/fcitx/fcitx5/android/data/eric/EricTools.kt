/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：效率工具的开关（验证码、按 App 记忆中英文、单手模式、数字行；v1.0 成对符号、无痕模式）
 */
package org.fcitx.fcitx5.android.data.eric

import android.content.Context
import android.content.SharedPreferences
import org.fcitx.fcitx5.android.utils.appContext

object EricTools {

    private val prefs: SharedPreferences by lazy {
        appContext.getSharedPreferences("eric_tools", Context.MODE_PRIVATE)
    }

    /* ---------- 验证码一键填 ---------- */

    var otpEnabled: Boolean
        get() = prefs.getBoolean("otp", false)
        set(v) = prefs.edit().putBoolean("otp", v).apply()

    /* ---------- 按 App 记忆中英文 ---------- */

    var perAppLanguage: Boolean
        get() = prefs.getBoolean("per_app_lang", true)
        set(v) = prefs.edit().putBoolean("per_app_lang", v).apply()

    /** 没记录过时默认用英文的 App：终端、SSH 一类 */
    private val englishByDefault = listOf(
        "com.termux", "com.sonelli.juicessh", "org.connectbot", "com.server.auditor.ssh.client",
        "jackpal.androidterm", "com.offsec.nhterm"
    )

    /** @return "zh" / "en"，没有记录且不是终端类 App 时返回 null（保持当前状态） */
    fun appLanguage(pkg: String): String? =
        prefs.getString("lang_$pkg", null) ?: if (englishByDefault.any { pkg.startsWith(it) }) "en" else null

    fun setAppLanguage(pkg: String, lang: String) {
        if (pkg.isBlank()) return
        prefs.edit().putString("lang_$pkg", lang).apply()
    }

    fun clearAppLanguages() {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("lang_") }.forEach { e.remove(it) }
        e.apply()
    }

    fun rememberedAppCount(): Int = prefs.all.keys.count { it.startsWith("lang_") }

    /* ---------- 剪贴板 ---------- */

    /** 未置顶的剪贴板条目保留天数，0 表示不自动清理 */
    var clipboardExpireDays: Int
        get() = prefs.getInt("clipboard_expire_days", 7)
        set(v) = prefs.edit().putInt("clipboard_expire_days", v).apply()

    val clipboardExpireChoices = listOf(1, 3, 7, 30, 0)

    /* ---------- 布局 ---------- */

    enum class OneHanded(val label: String) { Off("关闭"), Left("靠左"), Right("靠右") }

    var oneHanded: OneHanded
        get() = runCatching { OneHanded.valueOf(prefs.getString("one_handed", null) ?: "Off") }
            .getOrDefault(OneHanded.Off)
        set(v) = prefs.edit().putString("one_handed", v.name).apply()

    /** 单手模式时键盘宽度占屏幕的比例 */
    const val ONE_HANDED_WIDTH = 0.82f

    /** 26 键上方加一行数字 1–0 */
    var numberRow: Boolean
        get() = prefs.getBoolean("number_row", false)
        set(v) = prefs.edit().putBoolean("number_row", v).apply()

    /* ---------- v1.0：成对符号 ---------- */

    /** 打左半边时自动补右半边，光标停在中间 */
    var autoPair: Boolean
        get() = prefs.getBoolean("auto_pair", true)
        set(v) = prefs.edit().putBoolean("auto_pair", v).apply()

    /** 英文半角的引号不配对（左右是同一个字符，容易打乱） */
    val pairOf = mapOf(
        "（" to "）", "【" to "】", "「" to "」", "『" to "』", "《" to "》", "〈" to "〉",
        "“" to "”", "‘" to "’", "(" to ")", "[" to "]", "{" to "}"
    )

    val pairClosers = pairOf.values.toSet()

    /* ---------- v1.0：无痕模式 ---------- */

    /**
     * 无痕模式：不写剪贴板历史、不记「最近选过的候选」、语音和 AI 不可用。
     * Rime 自己的词频学习关不掉（要重新部署才能改），这一点在设置里说明。
     * 开关存在 EricAi.prefs；同时在 Rime 用户目录放一个标记文件给 eric_recent.lua 看。
     */
    var incognito: Boolean
        get() = org.fcitx.fcitx5.android.data.eric.ai.EricAi.incognito
        set(v) {
            org.fcitx.fcitx5.android.data.eric.ai.EricAi.incognito = v
            syncIncognitoFlag()
            prefs.edit().putLong("incognito_changed", System.currentTimeMillis()).apply()
        }

    fun syncIncognitoFlag() {
        runCatching {
            val f = java.io.File(EricRime.userDir, "eric_incognito")
            if (org.fcitx.fcitx5.android.data.eric.ai.EricAi.incognito) f.writeText("1") else f.delete()
        }
    }

    fun registerListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(l)

    fun unregisterListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(l)
}
