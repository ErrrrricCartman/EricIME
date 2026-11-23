/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法：Rime（雾凇拼音）相关的用户配置
 */
package org.fcitx.fcitx5.android.data.eric

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.fcitx.fcitx5.android.core.FcitxAPI
import org.fcitx.fcitx5.android.core.data.DataManager
import org.fcitx.fcitx5.android.utils.appContext
import timber.log.Timber
import java.io.File

/**
 * 管理两类用户配置，保存后都需要调用 [deploy] 让 Rime 重新部署：
 * - 模糊音：生成 `rime_ice.custom.yaml`，往雾凇方案的 speller/algebra 末尾追加 derive 规则
 * - 自定义词语：生成用户目录下的 `custom_phrase.txt`（雾凇默认短语 + 用户词条）
 */
object EricRime {

    /** 雾凇拼音的方案 ID */
    const val SCHEMA_ID = "rime_ice"

    /** Rime 插件在 fcitx 里的 addon 名，用于触发部署 */
    private const val RIME_ADDON = "rime"

    private const val PREFS_NAME = "eric_rime"
    private const val PREF_FUZZY_PREFIX = "fuzzy_"

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private val prefs by lazy { appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    /** Rime 用户数据目录，与设置页「RIME 用户数据目录」一致 */
    val userDir: File
        get() = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "data/rime")
            .also { it.mkdirs() }

    /** 插件安装到主程序数据目录里的雾凇共享数据 */
    private val sharedDir: File
        get() = File(DataManager.dataDir, "usr/share/rime-data")

    /* ========== 模糊音 ========== */

    /**
     * 每一项是一对双向模糊音。规则写法参考雾凇方案 speller/algebra 中注释掉的模糊音示例。
     */
    enum class Fuzzy(val label: String, val example: String, val rules: List<String>) {
        AN_ANG("an ↔ ang", "fan / fang", listOf("derive/an$/ang/", "derive/ang$/an/")),
        EN_ENG("en ↔ eng", "chen / cheng", listOf("derive/en$/eng/", "derive/eng$/en/")),
        IN_ING("in ↔ ing", "lin / ling", listOf("derive/in$/ing/", "derive/ing$/in/")),
        Z_ZH("z ↔ zh", "zi / zhi", listOf("derive/^zh/z/", "derive/^z([^h])/zh$1/")),
        C_CH("c ↔ ch", "ci / chi", listOf("derive/^ch/c/", "derive/^c([^h])/ch$1/")),
        S_SH("s ↔ sh", "si / shi", listOf("derive/^sh/s/", "derive/^s([^h])/sh$1/")),
        N_L("n ↔ l", "nan / lan", listOf("derive/^n/l/", "derive/^l/n/")),
        F_H("f ↔ h", "fu / hu", listOf("derive/^f/h/", "derive/^h/f/")),
        R_L("r ↔ l", "ran / lan", listOf("derive/^r/l/", "derive/^l/r/"));

        val prefKey: String get() = PREF_FUZZY_PREFIX + name.lowercase()
    }

    fun isFuzzyEnabled(f: Fuzzy): Boolean = prefs.getBoolean(f.prefKey, false)

    fun setFuzzyEnabled(f: Fuzzy, enabled: Boolean) {
        prefs.edit().putBoolean(f.prefKey, enabled).apply()
    }

    /** 把当前开关状态写成 Rime 补丁文件 */
    fun writeFuzzyPatch() {
        val rules = Fuzzy.entries.filter { isFuzzyEnabled(it) }.flatMap { it.rules }.distinct()
        val file = File(userDir, "$SCHEMA_ID.custom.yaml")
        if (rules.isEmpty()) {
            // 没有开启任何模糊音时不需要补丁；只删除我们自己生成的文件
            if (file.exists() && file.readText().startsWith(GENERATED_HEADER)) file.delete()
            return
        }
        val body = buildString {
            appendLine(GENERATED_HEADER)
            appendLine("patch:")
            // "/+" 表示追加到列表末尾，保留雾凇原有的简拼等规则
            appendLine("  \"speller/algebra/+\":")
            rules.forEach { appendLine("    - $it") }
        }
        file.writeText(body)
    }

    private const val GENERATED_HEADER = "# 由 Eric输入法「模糊音」设置页自动生成，手动修改会被覆盖"

    /* ========== 自定义词语 ========== */

    @Serializable
    data class Word(val text: String, val code: String, val weight: Int = 0) {
        /** 写入 Rime 文本词典的一行：词汇<Tab>编码[<Tab>权重] */
        fun toTsv(): String = if (weight > 0) "$text\t$code\t$weight" else "$text\t$code"
    }

    private val wordsFile: File
        get() = File(appContext.filesDir, "eric_custom_words.json")

    fun loadWords(): List<Word> = runCatching {
        if (!wordsFile.exists()) emptyList()
        else json.decodeFromString<List<Word>>(wordsFile.readText())
    }.onFailure { Timber.w(it, "Failed to load custom words") }.getOrDefault(emptyList())

    fun saveWords(words: List<Word>) {
        wordsFile.writeText(json.encodeToString(words))
        writeCustomPhrase(words)
    }

    /**
     * 用户目录的 custom_phrase.txt 会覆盖共享目录里雾凇自带的那份，
     * 所以这里把雾凇默认内容原样保留，再把用户词条放在最前面（同编码时排在前面）。
     */
    private fun writeCustomPhrase(words: List<Word>) {
        val shared = File(sharedDir, "custom_phrase.txt")
        val defaultLines = if (shared.exists()) shared.readLines() else listOf(
            "# Rime table",
            "# coding: utf-8",
            "#@/db_name\tcustom_phrase.txt",
            "#@/db_type\ttabledb",
            "#"
        )
        // 雾凇文件的结构：注释头（以 # 开头的行）+ 数据行
        val header = defaultLines.takeWhile { it.startsWith("#") || it.isBlank() }
        val data = defaultLines.drop(header.size)
        val out = buildList {
            addAll(header)
            words.forEach { add(it.toTsv()) }
            add("")
            addAll(data)
        }
        File(userDir, "custom_phrase.txt").writeText(out.joinToString("\n") + "\n")
    }

    /**
     * Rime 只从用户目录读取 custom_phrase.txt。用户还没保存过自定义词语时，
     * 先生成一份（只含雾凇默认短语），保证雾凇自带的短语从一开始就生效。
     * 在 fcitx 启动、Rime 部署之前调用。
     */
    fun ensureUserCustomPhrase() {
        runCatching {
            if (!File(userDir, "custom_phrase.txt").exists()) writeCustomPhrase(loadWords())
        }.onFailure { Timber.w(it, "Failed to prepare custom_phrase.txt") }
    }

    /** 从文本导入：每行「词汇<Tab>编码[<Tab>权重]」，也接受空格分隔；# 开头的行跳过 */
    fun parseWords(text: String): List<Word> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val parts = if ('\t' in line) line.split('\t') else line.split(Regex("\\s+"))
            if (parts.size < 2) return@mapNotNull null
            val code = parts[1].filter { it.isLetter() }.lowercase()
            if (parts[0].isBlank() || code.isEmpty()) return@mapNotNull null
            Word(parts[0], code, parts.getOrNull(2)?.toIntOrNull() ?: 0)
        }
        .toList()

    fun exportWords(words: List<Word>): String = buildString {
        appendLine("# Eric输入法 自定义词语")
        appendLine("# 格式：词汇<Tab>编码<Tab>权重（权重可省略）")
        words.forEach { appendLine(it.toTsv()) }
    }

    /* ========== 部署 ========== */

    /** 让 Rime 重新部署。词库较大时手机上可能需要几十秒，期间输入法会有部署提示 */
    suspend fun deploy(fcitx: FcitxAPI) {
        fcitx.setAddonSubConfig(RIME_ADDON, "deploy")
    }
}
