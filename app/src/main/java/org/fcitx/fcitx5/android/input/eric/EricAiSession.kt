/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.5：AI 写作（改写、翻译、生成、回复建议……）和结果写回
 */
package org.fcitx.fcitx5.android.input.eric

import android.content.ClipData
import android.view.inputmethod.ExtractedTextRequest
import android.view.inputmethod.InputConnection
import android.widget.Toast
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.clipboard.ClipboardManager
import org.fcitx.fcitx5.android.data.eric.ai.EricAi
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts.Output
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts.Source
import org.fcitx.fcitx5.android.data.eric.ai.EricLlm
import org.fcitx.fcitx5.android.data.eric.ai.LlmException
import org.fcitx.fcitx5.android.data.eric.ai.LlmRequest
import org.fcitx.fcitx5.android.utils.AppUtil
import org.fcitx.fcitx5.android.utils.appContext
import org.fcitx.fcitx5.android.utils.clipboardManager

/**
 * AI 结果写回规则（见需求文档「AI 结果写回规则」）：
 * 1. 发起时记下现场：输入框编号、要替换的范围和原文；插入类记下光标位置和光标前的文字。
 * 2. 结果只进预览；点「替换 / 插入」时重新核对，全部一致才写回。
 * 3. 现场变了就不写：撤掉「替换」，只留「复制」；换了输入框时请求被取消、预览清空，之后到达的结果直接丢弃。
 */
object EricAiSession : EricStrip.Owner {

    private class Scene(
        val session: Long,
        val output: Output,
        /** 替换：范围和原文；插入：光标位置 */
        val start: Int,
        val end: Int,
        val original: String,
        /** 插入时光标前的一小段文字，用来核对光标没动 */
        val before: String,
        /** 宿主 App 拿不到可靠的文字和选区时为 false，只能复制 */
        val writable: Boolean
    )

    private val scope = MainScope()
    private var job: Job? = null
    private var prompt: EricAiPrompts.Prompt? = null
    private var scene: Scene? = null
    private var input = ""
    private var result = ""
    private var busy = false
    private var error: String? = null
    private var stale = false
    private var badge: String? = null

    private fun toast(res: Int) = Toast.makeText(appContext, res, Toast.LENGTH_LONG).show()

    /** 能不能发起 AI；不能时提示 */
    fun ready(): Boolean {
        when {
            EricHost.isPassword -> { toast(R.string.eric_ai_password); return false }
            EricAi.incognito -> { toast(R.string.eric_ai_incognito); return false }
            !EricAi.netEnabled -> { toast(R.string.eric_ai_net_off); return false }
            !EricAi.hasKey() -> {
                toast(R.string.eric_ai_no_key)
                AppUtil.launchMainToEricAi(appContext)
                return false
            }
        }
        return true
    }

    /** 整个输入框的文字；宿主不支持或只给了一部分时返回 null */
    fun fullText(ic: InputConnection): String? {
        val et = ic.getExtractedText(ExtractedTextRequest().apply { hintMaxChars = 20000 }, 0) ?: return null
        if (et.startOffset != 0) return null
        return et.text?.toString()
    }

    fun run(p: EricAiPrompts.Prompt) {
        if (!ready()) return
        val service = EricHost.service ?: return
        val ic = service.currentInputConnection ?: return
        val sel = service.currentInputSelection
        val sc: Scene
        when (p.sourceEnum) {
            Source.Text -> {
                val selected = if (sel.end > sel.start) ic.getSelectedText(0)?.toString().orEmpty() else ""
                if (selected.isNotEmpty()) {
                    input = selected
                    sc = Scene(EricHost.session, p.outputEnum, sel.start, sel.end, selected, "", true)
                } else {
                    val full = fullText(ic)
                    if (full != null) {
                        input = full
                        sc = Scene(EricHost.session, p.outputEnum, 0, full.length, full, "", true)
                    } else {
                        // 拿不到完整文字：用光标前后拼起来处理，但结果只能复制
                        input = (ic.getTextBeforeCursor(4000, 0)?.toString().orEmpty() +
                                ic.getTextAfterCursor(4000, 0)?.toString().orEmpty())
                        sc = Scene(EricHost.session, p.outputEnum, 0, 0, input, "", false)
                    }
                }
            }
            Source.Before -> {
                input = ic.getTextBeforeCursor(2000, 0)?.toString().orEmpty()
                val pos = sel.end
                sc = Scene(EricHost.session, Output.Insert, pos, pos, "", input.takeLast(40), true)
            }
            Source.Clipboard -> {
                input = ClipboardManager.lastEntry?.text.orEmpty()
                if (input.isBlank()) {
                    toast(R.string.eric_ai_clipboard_empty); return
                }
                // 输入框里已经写了一些的话，替换类结果仍然插在光标处
                val pos = sel.end
                val before = ic.getTextBeforeCursor(40, 0)?.toString().orEmpty()
                sc = Scene(EricHost.session, Output.Insert, pos, pos, "", before, true)
            }
        }
        if (input.isBlank()) {
            toast(R.string.eric_ai_no_text); return
        }
        prompt = p
        scene = sc
        result = ""
        error = null
        stale = false
        badge = null
        EricHost.inputView?.ericAttachKeyboard()
        start()
    }

    private fun start() {
        val p = prompt ?: return
        val privacy = EricAi.privacyLock && EricAi.provider == EricAi.Provider.Gemini
        busy = true
        error = null
        result = ""
        render()
        job?.cancel()
        EricAi.recordUsed(p.name)
        val task = if (p.generate) EricAi.Task.Generate else EricAi.Task.Text
        val mySession = scene?.session
        job = scope.launch {
            try {
                val r = EricLlm.run(
                    LlmRequest(task, EricAiPrompts.SYSTEM, EricAiPrompts.userMessage(p, input), privacy = privacy)
                ) { text, _ ->
                    result = text
                    render()
                }
                if (mySession != EricHost.session) return@launch
                result = r.text.trim()
                badge = when {
                    privacy -> "🔒 付费"
                    r.tier == EricAi.Tier.Paid -> "付费"
                    else -> null
                }
                if (result.isEmpty()) error = appContext.getString(R.string.eric_ai_empty)
            } catch (e: LlmException) {
                error = e.message
                result = e.partial
            }
            busy = false
            render()
        }
    }

    private fun render() {
        val p = prompt ?: return
        val sc = scene ?: return
        val ctx = appContext
        val writeLabel = if (sc.output == Output.Replace) R.string.eric_ai_replace else R.string.eric_ai_insert
        val actions = when {
            busy -> listOf(EricStrip.Action(ctx.getString(R.string.eric_cancel)) { close() })
            error != null -> buildList {
                add(EricStrip.Action(ctx.getString(R.string.eric_retry), primary = result.isEmpty()) { start() })
                if (result.isNotEmpty()) add(EricStrip.Action(ctx.getString(R.string.eric_copy)) { copy() })
            }
            else -> buildList {
                add(EricStrip.Action(ctx.getString(R.string.eric_retry)) { start() })
                add(EricStrip.Action(ctx.getString(R.string.eric_copy), primary = stale || !sc.writable) { copy() })
                if (!stale && sc.writable) add(EricStrip.Action(ctx.getString(writeLabel), primary = true) { confirm() })
            }
        }
        val body = when {
            error != null && result.isNotEmpty() -> result
            error != null -> error!!
            else -> result
        }
        val note = when {
            busy -> null
            stale -> ctx.getString(R.string.eric_ai_stale)
            !sc.writable -> ctx.getString(R.string.eric_ai_copy_only)
            error != null && result.isNotEmpty() -> error
            else -> null
        }
        EricStrip.show(
            this, EricStrip.State(
                card = EricStrip.Card(
                    title = "AI · ${p.name}",
                    badge = badge ?: if (EricAi.privacyLock && EricAi.provider == EricAi.Provider.Gemini) "🔒" else null,
                    body = if (note != null && body.isNotEmpty()) "$body\n\n（$note）" else body,
                    bodyHint = ctx.getString(R.string.eric_ai_thinking),
                    error = error != null && result.isEmpty(),
                    busy = busy,
                    actions = actions,
                    onClose = { close() }
                )
            )
        )
    }

    private fun copy() {
        appContext.clipboardManager.setPrimaryClip(ClipData.newPlainText(null, result))
        Toast.makeText(appContext, R.string.eric_copied, Toast.LENGTH_SHORT).show()
    }

    /** 写回前重新核对现场 */
    private fun confirm() {
        val sc = scene ?: return
        val p = prompt ?: return
        val service = EricHost.service
        val ic = service?.currentInputConnection
        if (service == null || ic == null || sc.session != EricHost.session) {
            stale = true; render(); return
        }
        val ok = when (sc.output) {
            Output.Replace -> {
                val cur = fullText(ic)
                if (cur != null && sc.end <= cur.length && cur.substring(sc.start, sc.end) == sc.original) {
                    ic.beginBatchEdit()
                    ic.finishComposingText()
                    ic.setSelection(sc.start, sc.end)
                    ic.commitText(result, 1)
                    ic.endBatchEdit()
                    true
                } else false
            }
            Output.Insert -> {
                val sel = service.currentInputSelection
                val before = ic.getTextBeforeCursor(sc.before.length, 0)?.toString().orEmpty()
                if (sel.start == sc.start && sel.end == sc.end && before == sc.before) {
                    ic.commitText(result, 1)
                    true
                } else false
            }
        }
        if (!ok) {
            stale = true
            render()
            return
        }
        EricAi.recordAdopted(p.name)
        close()
    }

    private fun close() {
        EricStrip.hide(this)
        cancel()
    }

    override fun cancel() {
        job?.cancel()
        job = null
        busy = false
    }
}
