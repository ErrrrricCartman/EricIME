/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.5：AI 指令（内置的改写、翻译和自定义指令共用一份数据）
 */
package org.fcitx.fcitx5.android.data.eric.ai

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.fcitx.fcitx5.android.utils.appContext
import timber.log.Timber
import java.io.File

object EricAiPrompts {

    /** 处理哪段文字 */
    enum class Source(val label: String) {
        /** 选中的文字；没选中时整个输入框 */
        Text("选中文字（没选中时整个输入框）"),

        /** 光标前的文字（续写） */
        Before("光标前的文字"),

        /** 剪贴板里最近一条（对方的消息、要提取的长文本） */
        Clipboard("剪贴板（对方的消息等）")
    }

    /** 结果怎么写回 */
    enum class Output(val label: String) {
        Replace("替换原文"),
        Insert("插入到光标处")
    }

    @Serializable
    data class Prompt(
        val name: String,
        val instruction: String,
        val source: String = Source.Text.name,
        val output: String = Output.Replace.name,
        val group: String = "改写",
        /** 用「生成」的模型和思考等级（长一点、要想一想的任务） */
        val generate: Boolean = false
    ) {
        val sourceEnum get() = runCatching { Source.valueOf(source) }.getOrDefault(Source.Text)
        val outputEnum get() = runCatching { Output.valueOf(output) }.getOrDefault(Output.Replace)
    }

    val groupsOrder = listOf("改写", "翻译", "生成", "回复", "工具")

    val defaults = listOf(
        Prompt("更简短", "把文字改得更简短，保留所有关键信息，语言和原文一致。"),
        Prompt("更客气", "把文字改得更礼貌、客气，适合发给同事或客户，意思不变，语言和原文一致。"),
        Prompt("纠错", "只改正错别字、标点和明显的语病，尽量少改动，不改变意思、语气和用词风格。"),
        Prompt("润色", "润色文字，让表达更通顺自然，意思和语气不变，语言和原文一致。"),
        Prompt("译成英文", "把文字翻译成自然地道的英文。", group = "翻译"),
        Prompt("译成日语", "把文字翻译成自然的日语，语气与原文对应（口语用です・ます体）。", group = "翻译"),
        Prompt("译成中文", "把文字翻译成自然的简体中文。", group = "翻译"),
        Prompt(
            "按要求生成", "文字是一条写作要求（例如「帮我写个请假条，周五请一天」）。按要求写出可以直接发送的成稿，不要复述要求。",
            group = "生成", generate = true
        ),
        Prompt(
            "工作消息", "文字是口述的要点，整理成一条可以直接发给同事的工作消息：通顺、简洁、礼貌，保留所有时间、人名、数字和肯定否定。",
            group = "生成"
        ),
        Prompt(
            "续写", "接着文字往下写一两句，风格和语气保持一致。只输出新增的部分，不要重复已有的文字。",
            source = Source.Before.name, output = Output.Insert.name, group = "生成", generate = true
        ),
        Prompt(
            "婉拒", "文字是对方发来的消息。替我写一条礼貌、简短的婉拒回复，给一个合理的理由，语言和对方一致。",
            source = Source.Clipboard.name, output = Output.Insert.name, group = "回复"
        ),
        Prompt(
            "答应", "文字是对方发来的消息。替我写一条简短、自然的答应回复，语言和对方一致。",
            source = Source.Clipboard.name, output = Output.Insert.name, group = "回复"
        ),
        Prompt(
            "追问", "文字是对方发来的消息。替我写一条简短的追问，问清楚还不明确的关键细节，语言和对方一致。",
            source = Source.Clipboard.name, output = Output.Insert.name, group = "回复"
        ),
        Prompt(
            "提取信息", "从文字里提取地址、姓名、电话、日期时间、金额、单号等关键信息，每行一项，格式「项目：内容」；没有的项目不要写。",
            source = Source.Clipboard.name, output = Output.Insert.name, group = "工具"
        ),
        Prompt(
            "假名转汉字", "文字是用平假名或片假名写的日语，转换成正常的汉字假名混写，不要改变意思。",
            group = "工具"
        ),
    )

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private val file: File get() = File(appContext.filesDir, "eric_ai_prompts.json")

    fun load(): List<Prompt> = runCatching {
        if (!file.exists()) defaults else json.decodeFromString<List<Prompt>>(file.readText())
    }.onFailure { Timber.w(it, "Failed to load AI prompts") }.getOrDefault(defaults)

    fun save(list: List<Prompt>) {
        runCatching { file.writeText(json.encodeToString(list)) }
            .onFailure { Timber.w(it, "Failed to save AI prompts") }
    }

    fun resetDefaults() {
        file.delete()
    }

    fun groups(list: List<Prompt>) = (groupsOrder + list.map { it.group.ifBlank { "改写" } }).distinct()
        .filter { g -> list.any { it.group.ifBlank { "改写" } == g } }

    /** 写作类任务共用的系统提示 */
    const val SYSTEM = "你是手机输入法里的写作助手。按「指令」处理「文字」。" +
            "只输出处理后的最终文字：不要解释，不要加引号、标题或前缀，不要用 Markdown。" +
            "保留原文里的姓名、数字、日期、链接和 emoji，不编造原文没有的事实。"

    fun userMessage(p: Prompt, text: String): String = "指令：${p.instruction}\n\n文字：\n$text"
}
