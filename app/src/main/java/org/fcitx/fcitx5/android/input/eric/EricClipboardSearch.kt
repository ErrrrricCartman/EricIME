/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3.1：剪贴板搜索
 */
package org.fcitx.fcitx5.android.input.eric

import androidx.annotation.Keep
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.clipboard.ClipboardManager
import org.fcitx.fcitx5.android.data.clipboard.db.ClipboardEntry
import org.fcitx.fcitx5.android.input.clipboard.ClipboardWindow
import org.fcitx.fcitx5.android.utils.appContext

/**
 * 剪贴板面板右上角点「搜索」进来：
 * ```
 * | ←  [ 快递|                    3 条 ✕ ]  完成 |
 * | [SF1489203357621] [顺丰快递 …] [快递到了]      |   ← 点一下直接上屏
 * ```
 * 用正常键盘打字（拼音、9 键都行），字进输入条；「完成」或回车回到剪贴板面板，只列出匹配的条目。
 */
object EricClipboardSearch : EricStrip.Owner {

    /** 剪贴板面板当前的过滤词，空串表示不过滤 */
    var panelQuery: String = ""

    private val scope = MainScope()
    private var job: Job? = null
    private var results: List<ClipboardEntry> = emptyList()
    private var resultsQuery: String? = null

    @Keep
    private val barListener: () -> Unit = { onTextChanged() }

    init {
        EricInputBar.addListener(barListener)
    }

    private val searching get() = EricInputBar.mode == EricInputBar.Mode.Search && EricStrip.isOwner(this)

    fun start(initial: String = panelQuery) {
        results = emptyList()
        resultsQuery = null
        // 先占住这一条（会让别的主人退出），再打开输入条
        EricStrip.show(this, EricStrip.State())
        EricInputBar.start(EricInputBar.Mode.Search, initial) { openPanel() }
        EricHost.inputView?.ericAttachKeyboard()
        render()
        search()
    }

    override fun cancel() {
        job?.cancel()
        if (EricInputBar.mode == EricInputBar.Mode.Search) EricInputBar.stop()
    }

    private fun close() {
        EricStrip.hide(this)
        cancel()
    }

    private fun onTextChanged() {
        if (!searching) return
        render()
        search()
    }

    private fun search() {
        job?.cancel()
        val q = EricInputBar.text.trim()
        job = scope.launch {
            delay(120)
            results = ClipboardManager.search(q, 30)
            resultsQuery = q
            if (searching) render()
        }
    }

    private fun oneLine(s: String): String {
        val t = s.replace(Regex("\\s+"), " ").trim()
        return if (t.length > 40) t.take(40) + "…" else t
    }

    private fun render() {
        val q = EricInputBar.text
        val ctx = appContext
        val loaded = resultsQuery == q.trim()
        val chips = when {
            !loaded -> emptyList()
            results.isEmpty() -> listOf(EricStrip.Chip(ctx.getString(R.string.eric_clip_search_none)) {})
            else -> results.map { e -> EricStrip.Chip(oneLine(e.text)) { paste(e) } }
        }
        EricStrip.show(
            this, EricStrip.State(
                input = EricStrip.InputRow(
                    leadingIcon = R.drawable.ic_eric_back,
                    onLeading = { close() },
                    text = q,
                    hint = ctx.getString(R.string.eric_clip_search_hint),
                    status = if (loaded && q.isNotBlank()) ctx.getString(R.string.eric_clip_search_count, results.size) else null,
                    doneLabel = ctx.getString(R.string.eric_done),
                    onDone = { openPanel() },
                    onClear = { EricInputBar.setText("") }
                ),
                chips = chips,
                chipsKey = if (loaded) q.trim() to results.map { it.id } else null
            )
        )
    }

    private fun paste(e: ClipboardEntry) {
        close()
        EricHost.service?.commitText(e.text)
    }

    /** 回到剪贴板面板，只显示匹配的条目 */
    private fun openPanel() {
        panelQuery = EricInputBar.text.trim()
        close()
        EricHost.inputView?.ericAttachWindow(ClipboardWindow())
    }
}
