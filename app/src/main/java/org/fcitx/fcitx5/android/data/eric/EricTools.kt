/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：效率工具的开关（验证码、按 App 记忆中英文、单手模式、数字行）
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

    fun registerListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.registerOnSharedPreferenceChangeListener(l)

    fun unregisterListener(l: SharedPreferences.OnSharedPreferenceChangeListener) =
        prefs.unregisterOnSharedPreferenceChangeListener(l)
}
