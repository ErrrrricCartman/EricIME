/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.4：AI 与语音的设置、用量和统计
 */
package org.fcitx.fcitx5.android.data.eric.ai

import android.content.Context
import android.content.SharedPreferences
import org.fcitx.fcitx5.android.utils.appContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object EricAi {

    enum class Provider(val label: String) { Gemini("Gemini"), OpenAi("阿里云百炼（OpenAI 兼容）") }

    /** 不同任务用不同的模型和思考等级 */
    enum class Task { Voice, Text, Generate }

    /** 这次请求走的是哪个 Key */
    enum class Tier(val label: String) { Free("免费"), Paid("付费"), Single("") }

    const val DEFAULT_GEMINI_BASE = "https://generativelanguage.googleapis.com"
    const val DEFAULT_GEMINI_MODEL = "gemini-4-hydrogen"
    const val DEFAULT_OPENAI_BASE = "https://dashscope.aliyuncs.com/compatible-mode/v1"
    const val DEFAULT_OPENAI_VOICE = "qwen3.8-omni-flash"
    const val DEFAULT_OPENAI_TEXT = "qwen-flash"
    const val DEFAULT_OPENAI_GENERATE = "qwen3.8-flash"

    val thinkingLevels = listOf("", "LOW", "MEDIUM", "HIGH", "XHIGH")

    val prefs: SharedPreferences by lazy { appContext.getSharedPreferences("eric_ai", Context.MODE_PRIVATE) }

    private fun str(k: String, d: String) = prefs.getString(k, d) ?: d
    private fun put(k: String, v: String) = prefs.edit().putString(k, v.trim()).apply()

    fun registerListener(l: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.registerOnSharedPreferenceChangeListener(l)
    fun unregisterListener(l: SharedPreferences.OnSharedPreferenceChangeListener) = prefs.unregisterOnSharedPreferenceChangeListener(l)

    /* ---------- 基本 ---------- */

    /** 联网总开关：关掉后语音和 AI 都不可用 */
    var netEnabled: Boolean
        get() = prefs.getBoolean("net", true)
        set(v) = prefs.edit().putBoolean("net", v).apply()

    var provider: Provider
        get() = runCatching { Provider.valueOf(str("provider", Provider.Gemini.name)) }.getOrDefault(Provider.Gemini)
        set(v) = put("provider", v.name)

    /** 隐私锁：打开后（Gemini）只走付费 Key，内容不进免费层 */
    var privacyLock: Boolean
        get() = prefs.getBoolean("privacy_lock", false)
        set(v) = prefs.edit().putBoolean("privacy_lock", v).apply()

    /** 无痕模式：不记剪贴板、不记最近选择、语音和 AI 不可用 */
    var incognito: Boolean
        get() = prefs.getBoolean("incognito", false)
        set(v) = prefs.edit().putBoolean("incognito", v).apply()

    /* ---------- Gemini ---------- */

    var geminiBase: String
        get() = str("gemini_base", DEFAULT_GEMINI_BASE).ifBlank { DEFAULT_GEMINI_BASE }
        set(v) = put("gemini_base", v)

    var geminiModel: String
        get() = str("gemini_model", DEFAULT_GEMINI_MODEL).ifBlank { DEFAULT_GEMINI_MODEL }
        set(v) = put("gemini_model", v)

    /** 语音单独的模型，留空 = 和文字一样 */
    var geminiVoiceModel: String
        get() = str("gemini_voice_model", "")
        set(v) = put("gemini_voice_model", v)

    var autoPaid: Boolean
        get() = prefs.getBoolean("auto_paid", true)
        set(v) = prefs.edit().putBoolean("auto_paid", v).apply()

    fun thinking(task: Task): String = str(
        "think_${task.name}", when (task) {
            Task.Generate -> "MEDIUM"
            else -> "LOW"
        }
    )

    fun setThinking(task: Task, level: String) = put("think_${task.name}", level)

    /** 某个模型不认识 thinkingConfig（返回 400）时记下来，以后不再发 */
    fun noThinking(model: String) = prefs.getBoolean("no_think_$model", false)
    fun setNoThinking(model: String) = prefs.edit().putBoolean("no_think_$model", true).apply()

    /** 每月付费预算（美元），0 = 不限 */
    var budgetUsd: Float
        get() = prefs.getFloat("budget", 5f)
        set(v) = prefs.edit().putFloat("budget", v).apply()

    /** 每百万 token 的价格（美元），用来估算付费用量 */
    var priceIn: Float
        get() = prefs.getFloat("price_in", 1.5f)
        set(v) = prefs.edit().putFloat("price_in", v).apply()

    var priceOut: Float
        get() = prefs.getFloat("price_out", 7.5f)
        set(v) = prefs.edit().putFloat("price_out", v).apply()

    /** 免费额度停用到这个时间（每日额度用完时设为下一个太平洋时间 0 点） */
    var freeDisabledUntil: Long
        get() = prefs.getLong("free_off_until", 0L)
        set(v) = prefs.edit().putLong("free_off_until", v).apply()

    fun freeAvailableNow() = System.currentTimeMillis() >= freeDisabledUntil

    /** 下一个太平洋时间 0 点（Gemini 每日额度在这时重置） */
    fun nextPacificMidnight(now: Long = System.currentTimeMillis()): Long {
        val c = Calendar.getInstance(TimeZone.getTimeZone("America/Los_Angeles"))
        c.timeInMillis = now
        c.add(Calendar.DAY_OF_MONTH, 1)
        c.set(Calendar.HOUR_OF_DAY, 0)
        c.set(Calendar.MINUTE, 0)
        c.set(Calendar.SECOND, 0)
        c.set(Calendar.MILLISECOND, 0)
        return c.timeInMillis
    }

    /* ---------- 百炼（OpenAI 兼容） ---------- */

    var openaiBase: String
        get() = str("openai_base", DEFAULT_OPENAI_BASE).ifBlank { DEFAULT_OPENAI_BASE }
        set(v) = put("openai_base", v)

    var openaiVoiceModel: String
        get() = str("openai_voice", DEFAULT_OPENAI_VOICE).ifBlank { DEFAULT_OPENAI_VOICE }
        set(v) = put("openai_voice", v)

    var openaiTextModel: String
        get() = str("openai_text", DEFAULT_OPENAI_TEXT).ifBlank { DEFAULT_OPENAI_TEXT }
        set(v) = put("openai_text", v)

    var openaiGenerateModel: String
        get() = str("openai_generate", DEFAULT_OPENAI_GENERATE).ifBlank { DEFAULT_OPENAI_GENERATE }
        set(v) = put("openai_generate", v)

    /** 发 enable_thinking=false（百炼的 qwen3 系列默认开思考，照常计费） */
    var openaiNoThinking: Boolean
        get() = prefs.getBoolean("openai_no_think", true)
        set(v) = prefs.edit().putBoolean("openai_no_think", v).apply()

    /* ---------- 是否能用 ---------- */

    fun hasKey(): Boolean = when (provider) {
        Provider.Gemini -> EricSecrets.has(EricSecrets.GEMINI_FREE) || EricSecrets.has(EricSecrets.GEMINI_PAID)
        Provider.OpenAi -> EricSecrets.has(EricSecrets.OPENAI)
    }

    /* ---------- 用量 ---------- */

    private fun month(t: Long = System.currentTimeMillis()) = SimpleDateFormat("yyyyMM", Locale.ROOT).format(Date(t))
    private fun day(t: Long = System.currentTimeMillis()) = SimpleDateFormat("yyyyMMdd", Locale.ROOT).format(Date(t))

    @Synchronized
    fun recordUsage(tier: Tier, inTokens: Long, outTokens: Long) {
        val m = month()
        val p = "u_${m}_${tier.name}"
        prefs.edit()
            .putLong("${p}_in", prefs.getLong("${p}_in", 0) + inTokens)
            .putLong("${p}_out", prefs.getLong("${p}_out", 0) + outTokens)
            .putLong("${p}_calls", prefs.getLong("${p}_calls", 0) + 1)
            .putLong("d_${day()}_${tier.name}", prefs.getLong("d_${day()}_${tier.name}", 0) + 1)
            .apply()
    }

    class Usage(val inTokens: Long, val outTokens: Long, val calls: Long)

    fun monthUsage(tier: Tier): Usage {
        val p = "u_${month()}_${tier.name}"
        return Usage(prefs.getLong("${p}_in", 0), prefs.getLong("${p}_out", 0), prefs.getLong("${p}_calls", 0))
    }

    fun todayCalls(tier: Tier) = prefs.getLong("d_${day()}_${tier.name}", 0)

    fun monthPaidCostUsd(): Double {
        val u = monthUsage(Tier.Paid)
        return (u.inTokens * priceIn + u.outTokens * priceOut) / 1_000_000.0
    }

    fun overBudget(): Boolean {
        val b = budgetUsd
        return b > 0 && monthPaidCostUsd() >= b
    }

    /* ---------- 每个操作的使用次数和直接采用比例（只计数，不记内容） ---------- */

    fun recordUsed(action: String) {
        prefs.edit().putLong("s_used_$action", prefs.getLong("s_used_$action", 0) + 1).apply()
    }

    fun recordAdopted(action: String) {
        prefs.edit().putLong("s_adopt_$action", prefs.getLong("s_adopt_$action", 0) + 1).apply()
    }

    /** (操作名, 使用次数, 采用次数)，按使用次数排序 */
    fun stats(): List<Triple<String, Long, Long>> = prefs.all.keys
        .filter { it.startsWith("s_used_") }
        .map { k ->
            val a = k.removePrefix("s_used_")
            Triple(a, prefs.getLong(k, 0), prefs.getLong("s_adopt_$a", 0))
        }
        .sortedByDescending { it.second }

    fun clearStats() {
        val e = prefs.edit()
        prefs.all.keys.filter { it.startsWith("s_used_") || it.startsWith("s_adopt_") }.forEach { e.remove(it) }
        e.apply()
    }
}
