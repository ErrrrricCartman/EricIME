/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：快捷短语 / 常用语（同一份数据）
 */
package org.fcitx.fcitx5.android.data.eric

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.fcitx.fcitx5.android.input.keyboard.EricT9
import org.fcitx.fcitx5.android.utils.appContext
import timber.log.Timber
import java.io.File

/**
 * 一条短语：
 * - 有编码的，打编码时出候选（快捷短语，如 dz → 地址），也会出现在常用语面板里
 * - 编码留空的，只在常用语面板里出现
 *
 * 打字触发由 Rime 的 lua 翻译器 `eric_phrase.lua` 负责：它读用户目录下的 `eric_phrases.txt`，
 * 每隔几秒看一眼文件第一行的版本号，变了就重新读，所以改完不用重新部署。
 */
object EricPhrases {

    @Serializable
    data class Phrase(val text: String, val code: String = "", val group: String = DEFAULT_GROUP)

    const val DEFAULT_GROUP = "聊天"

    /** 常用语面板默认的分组顺序；用户自己加的分组排在后面 */
    val defaultGroups = listOf("工作", "聊天", "客套话")

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private val file: File get() = File(appContext.filesDir, "eric_phrases.json")

    /** 首次使用时给几条示例（只有面板用，不占编码），用户可以随意删改 */
    private val samples = listOf(
        Phrase("收到，我看一下。", group = "工作"),
        Phrase("好的，我这边处理完同步你。", group = "工作"),
        Phrase("稍等，我在开会，晚点回复你。", group = "工作"),
        Phrase("辛苦了，谢谢！", group = "工作"),
        Phrase("好的好的", group = "聊天"),
        Phrase("哈哈哈哈哈", group = "聊天"),
        Phrase("我到了", group = "聊天"),
        Phrase("马上到！", group = "聊天"),
        Phrase("不客气～", group = "客套话"),
        Phrase("麻烦你了，谢谢！", group = "客套话"),
        Phrase("抱歉，回复晚了。", group = "客套话"),
        Phrase("有问题随时找我。", group = "客套话")
    )

    fun load(): List<Phrase> = runCatching {
        if (!file.exists()) samples
        else json.decodeFromString<List<Phrase>>(file.readText())
    }.onFailure { Timber.w(it, "Failed to load phrases") }.getOrDefault(emptyList())

    fun save(list: List<Phrase>) {
        runCatching {
            file.writeText(json.encodeToString(list))
            writeRimeFile(list)
        }.onFailure { Timber.w(it, "Failed to save phrases") }
    }

    /** 面板里显示的分组：默认分组在前（即使暂时没有短语也显示），其余按出现顺序 */
    fun groups(list: List<Phrase>): List<String> =
        (defaultGroups + list.map { it.group.ifBlank { DEFAULT_GROUP } }).distinct()

    /**
     * 写给 lua 翻译器的文件。第一行是版本号（写入时间），之后每行「全拼编码<Tab>9 键编码<Tab>文字」，
     * 文字里的换行写成 \n、反斜杠写成 \\。
     */
    private fun writeRimeFile(list: List<Phrase>) {
        val out = buildString {
            appendLine("# eric_phrases ${System.currentTimeMillis()}")
            list.filter { it.code.isNotBlank() }.forEach { p ->
                val code = p.code.lowercase().filter { it in 'a'..'z' }
                if (code.isEmpty()) return@forEach
                val text = p.text.replace("\\", "\\\\").replace("\r", "").replace("\n", "\\n").replace("\t", " ")
                append(code).append('\t').append(EricT9.toDigits(code)).append('\t').append(text).append('\n')
            }
        }
        File(EricRime.userDir, "eric_phrases.txt").writeText(out)
    }

    /** 动态变量，和 eric_phrase.lua 一致：{日期} {时间} {星期} {年} {月} {日} */
    fun expand(text: String): String {
        if ('{' !in text) return text
        val c = java.util.Calendar.getInstance()
        val vars = mapOf(
            "日期" to String.format(java.util.Locale.ROOT, "%04d-%02d-%02d", c.get(java.util.Calendar.YEAR), c.get(java.util.Calendar.MONTH) + 1, c.get(java.util.Calendar.DAY_OF_MONTH)),
            "时间" to String.format(java.util.Locale.ROOT, "%02d:%02d", c.get(java.util.Calendar.HOUR_OF_DAY), c.get(java.util.Calendar.MINUTE)),
            "星期" to "星期" + "日一二三四五六"[c.get(java.util.Calendar.DAY_OF_WEEK) - 1],
            "年" to c.get(java.util.Calendar.YEAR).toString(),
            "月" to (c.get(java.util.Calendar.MONTH) + 1).toString(),
            "日" to c.get(java.util.Calendar.DAY_OF_MONTH).toString()
        )
        return Regex("""\{([^{}]+)\}""").replace(text) { m -> vars[m.groupValues[1]] ?: m.value }
    }

    /** Rime 启动前调用：保证 lua 翻译器能读到文件（升级上来的用户还没有这个文件） */
    fun ensureRimeFile() {
        runCatching {
            if (!File(EricRime.userDir, "eric_phrases.txt").exists()) writeRimeFile(load())
        }.onFailure { Timber.w(it, "Failed to prepare eric_phrases.txt") }
    }
}
