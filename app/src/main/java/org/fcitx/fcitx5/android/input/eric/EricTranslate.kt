/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.6：输入翻译（在单独的输入条里打中文，译文实时显示在输入框里）
 */
package org.fcitx.fcitx5.android.input.eric

import android.widget.Toast
import androidx.annotation.Keep
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.ai.EricAi
import org.fcitx.fcitx5.android.data.eric.ai.EricLlm
import org.fcitx.fcitx5.android.data.eric.ai.LlmException
import org.fcitx.fcitx5.android.data.eric.ai.LlmRequest
import org.fcitx.fcitx5.android.utils.appContext

/**
 * ```
 * | [自动·英]  🎤  [ 今天吃晚饭了吗|        翻译中… ✕ ]  完成 |
 * | [自动检测 ✓] [英语] [日语] [西班牙语] [法语] [意大利语]       |  ← 点左边的语言按钮才展开
 * ```
 * - 输入条里的字用正常键盘打（拼音、9 键、话筒都行）
 * - 停顿约半秒后翻译，译文作为「未上屏文字」（带下划线）实时显示在 App 的输入框里
 * - 「完成」或回车：译文上屏；✕ / 收起键盘 / 换输入框：译文清掉，不留在输入框里
 * - 自动检测：输入是中文时译成目标语言，是其他语言时译成中文
 */
object EricTranslate : EricStrip.Owner {

    class Lang(val label: String, val short: String, val english: String)

    val langs = listOf(
        Lang("英语", "英", "English"),
        Lang("日语", "日", "Japanese"),
        Lang("西班牙语", "西", "Spanish"),
        Lang("法语", "法", "French"),
        Lang("意大利语", "意", "Italian")
    )

    const val ACTION_NAME = "输入翻译"

    private val prefs get() = EricAi.prefs

    var target: Lang
        get() = langs.find { it.english == prefs.getString("tr_target", "English") } ?: langs[0]
        set(v) = prefs.edit().putString("tr_target", v.english).apply()

    /** 自动检测方向 */
    var auto: Boolean
        get() = prefs.getBoolean("tr_auto", true)
        set(v) = prefs.edit().putBoolean("tr_auto", v).apply()

    /** 不自动检测时：false = 中文 → 目标语言，true = 目标语言 → 中文 */
    var reverse: Boolean
        get() = prefs.getBoolean("tr_reverse", false)
        set(v) = prefs.edit().putBoolean("tr_reverse", v).apply()

    private val scope = MainScope()
    private var job: Job? = null
    private var showLangs = false
    private var output = ""
    /** output 对应的输入 */
    private var outputFor = ""
    private var busy = false
    private var error: String? = null
    private var finishWhenReady = false
    private var session = 0L

    @Keep
    private val barListener: () -> Unit = { onTextChanged() }

    @Keep
    private val voiceListener: () -> Unit = { if (active) render() }

    init {
        EricInputBar.addListener(barListener)
        EricVoice.addListener(voiceListener)
    }

    private val active get() = EricInputBar.mode == EricInputBar.Mode.Translate && EricStrip.isOwner(this)

    fun start() {
        if (!EricAiSession.ready()) return
        EricStrip.show(this, EricStrip.State())
        session = EricHost.session
        output = ""; outputFor = ""; busy = false; error = null; finishWhenReady = false; showLangs = false
        EricInputBar.start(EricInputBar.Mode.Translate, "") { done() }
        EricHost.inputView?.ericAttachKeyboard()
        EricAi.recordUsed(ACTION_NAME)
        render()
    }

    private fun onTextChanged() {
        if (!active) return
        error = null
        render()
        schedule()
    }

    private fun schedule(delayMs: Long = 550) {
        job?.cancel()
        val q = EricInputBar.text
        if (q.isBlank()) {
            busy = false
            output = ""; outputFor = ""
            setComposing("")
            render()
            return
        }
        job = scope.launch {
            delay(delayMs)
            translate(q)
        }
    }

    private fun hasCjk(s: String) = s.any { Character.UnicodeScript.of(it.code) == Character.UnicodeScript.HAN }

    private fun systemPrompt(q: String): String {
        val t = target.label
        val toChinese = if (auto) !hasCjk(q) else reverse
        val dest = if (toChinese) "简体中文" else t
        return "你是输入法里的翻译引擎。把用户的文字翻译成$dest，用聊天时自然的口吻。" +
                "只输出译文：不要解释，不要加引号，不要注音。保留数字、人名、链接和 emoji。"
    }

    private suspend fun translate(q: String) {
        busy = true
        render()
        val privacy = EricAi.privacyLock && EricAi.provider == EricAi.Provider.Gemini
        try {
            val r = EricLlm.run(LlmRequest(EricAi.Task.Text, systemPrompt(q), q, privacy = privacy)) { text, _ ->
                if (active && EricInputBar.text == q) setComposing(text)
            }
            if (!active || session != EricHost.session) return
            output = r.text.trim()
            outputFor = q
            if (EricInputBar.text == q) setComposing(output)
            busy = false
            render()
            if (finishWhenReady && EricInputBar.text == q) done()
        } catch (e: LlmException) {
            busy = false
            error = e.message
            finishWhenReady = false
            render()
        }
    }

    /** 把译文作为未上屏文字放进 App 的输入框 */
    private fun setComposing(text: String) {
        val ic = EricHost.service?.currentInputConnection ?: return
        ic.setComposingText(text, 1)
    }

    /** 完成：译文上屏 */
    private fun done() {
        if (!active) return
        val q = EricInputBar.text
        if (q.isBlank()) {
            close(); return
        }
        if (busy || outputFor != q) {
            // 还没翻完：等结果到了自动上屏
            finishWhenReady = true
            if (!busy) schedule(0)
            render()
            return
        }
        val ic = EricHost.service?.currentInputConnection
        ic?.setComposingText(output, 1)
        ic?.finishComposingText()
        EricAi.recordAdopted(ACTION_NAME)
        output = ""; outputFor = ""
        EricStrip.hide(this)
        job?.cancel()
        if (EricInputBar.mode == EricInputBar.Mode.Translate) EricInputBar.stop()
    }

    private fun close() {
        EricStrip.hide(this)
        cancel()
    }

    /** 取消：清掉还没上屏的译文 */
    override fun cancel() {
        job?.cancel()
        job = null
        busy = false
        if (EricVoice.target == EricVoice.Target.InputBar && EricVoice.phase != EricVoice.Phase.Idle) EricVoice.cancel()
        EricHost.service?.currentInputConnection?.let { ic ->
            ic.setComposingText("", 1)
            ic.finishComposingText()
        }
        output = ""; outputFor = ""
        if (EricInputBar.mode == EricInputBar.Mode.Translate) EricInputBar.stop()
    }

    private fun leadingLabel(): String {
        val t = target.short
        return when {
            auto -> "自动·$t"
            reverse -> "$t→中"
            else -> "中→$t"
        }
    }

    private fun render() {
        if (!active) return
        val ctx = appContext
        val voice = EricVoice.target == EricVoice.Target.InputBar
        val recording = voice && EricVoice.phase == EricVoice.Phase.Recording
        val recognizing = voice && EricVoice.phase == EricVoice.Phase.Processing
        val status = when {
            recording -> ctx.getString(R.string.eric_translate_listening)
            recognizing -> ctx.getString(R.string.eric_voice_processing)
            finishWhenReady -> ctx.getString(R.string.eric_translate_finishing)
            busy -> ctx.getString(R.string.eric_translate_busy)
            error != null -> ctx.getString(R.string.eric_translate_failed)
            else -> null
        }
        val chips = mutableListOf<EricStrip.Chip>()
        if (error != null) {
            chips += EricStrip.Chip(ctx.getString(R.string.eric_translate_retry, error)) { schedule(0) }
        }
        if (showLangs) {
            chips += EricStrip.Chip(ctx.getString(R.string.eric_translate_auto), selected = auto) {
                auto = !auto; rerender()
            }
            if (!auto) chips += EricStrip.Chip(if (reverse) "${target.short} → 中" else "中 → ${target.short}", selected = true) {
                reverse = !reverse; rerender()
            }
            langs.forEach { l ->
                chips += EricStrip.Chip(l.label, selected = l == target) {
                    target = l; showLangs = false; rerender()
                }
            }
        }
        EricStrip.show(
            this, EricStrip.State(
                input = EricStrip.InputRow(
                    leadingText = leadingLabel(),
                    onLeading = { showLangs = !showLangs; render() },
                    mic = recording,
                    onMic = {
                        if (recording) EricVoice.stopAndSend() else EricVoice.start(EricVoice.Target.InputBar)
                    },
                    text = EricInputBar.text,
                    hint = ctx.getString(R.string.eric_translate_hint, target.label),
                    status = status,
                    doneLabel = ctx.getString(R.string.eric_done),
                    onDone = { done() },
                    onClear = { EricInputBar.setText("") }
                ),
                chips = chips,
                chipsKey = Triple(showLangs, "$auto/$reverse/${target.english}", error)
            )
        )
    }

    /** 换了语言或方向：重新翻译当前输入 */
    private fun rerender() {
        render()
        if (EricInputBar.text.isNotBlank()) schedule(0)
    }

    /** 工具栏「译」按钮 */
    fun toggle() {
        if (active) close() else {
            if (EricHost.isPassword) {
                Toast.makeText(appContext, R.string.eric_ai_password, Toast.LENGTH_LONG).show(); return
            }
            start()
        }
    }
}
