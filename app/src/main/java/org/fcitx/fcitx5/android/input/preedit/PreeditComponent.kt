/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.preedit

import android.annotation.SuppressLint
import android.os.Handler
import android.os.Looper
import android.text.Spanned
import android.view.MotionEvent
import android.view.View
import androidx.core.text.buildSpannedString
import org.fcitx.fcitx5.android.core.FcitxEvent
import org.fcitx.fcitx5.android.core.FcitxKeyMapping
import org.fcitx.fcitx5.android.core.FormattedText
import org.fcitx.fcitx5.android.core.KeyStates
import org.fcitx.fcitx5.android.core.KeySym
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.input.keyboard.EricT9
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.data.theme.ThemeManager
import org.fcitx.fcitx5.android.input.broadcast.InputBroadcastReceiver
import org.fcitx.fcitx5.android.input.dependency.context
import org.fcitx.fcitx5.android.input.dependency.inputMethodService
import org.fcitx.fcitx5.android.input.dependency.theme
import org.mechdancer.dependency.Dependent
import org.mechdancer.dependency.UniqueComponent
import org.mechdancer.dependency.manager.ManagedHandler
import org.mechdancer.dependency.manager.managedHandler
import splitties.dimensions.dp

class PreeditComponent : UniqueComponent<PreeditComponent>(), Dependent, InputBroadcastReceiver,
    ManagedHandler by managedHandler() {

    private val context by manager.context()
    private val theme by manager.theme()
    private val service by manager.inputMethodService()

    val ui by lazy {
        val keyBorder = ThemeManager.prefs.keyBorder.getValue()
        val bkgColor =
            if (!keyBorder && theme is Theme.Builtin) theme.barColor else theme.backgroundColor
        EricPreeditUi(context, theme, setupTextView = {
            // Eric输入法 v0.3：预编辑改成浮在候选栏左上方的圆角小条，不再是半透明的长条
            val pill = android.graphics.drawable.GradientDrawable().apply {
                setColor(if (theme is Theme.Builtin) theme.barColor else bkgColor)
                cornerRadius = dp(10f)
                setStroke(dp(1), theme.dividerColor)
            }
            background = android.graphics.drawable.InsetDrawable(pill, dp(6), dp(2), 0, dp(4))
            setPadding(dp(6 + 12), dp(2 + 3), dp(12), dp(4 + 3))
            textSize = 17f
        }).apply {
            root.visibility = View.INVISIBLE
            ericSetupTouch(this)
        }
    }

    private var lastPanel = FcitxEvent.InputPanelEvent.Data()
    private var comments: List<String> = emptyList()

    override fun onInputPanelUpdate(data: FcitxEvent.InputPanelEvent.Data) {
        lastPanel = data
        render()
        ericStepMove()
    }

    /** Eric输入法 v0.3：9 键时预编辑用第一个候选的拼音注释显示，不显示数字 */
    override fun onCandidateUpdate(data: FcitxEvent.CandidateListEvent.Data) {
        val list = data.candidates.take(12).map { it.comment }
        if (list == comments) return
        comments = list
        if (EricT9.active) render()
    }

    /* ========== Eric输入法 v1.0：放大预编辑、点位置移动光标 ========== */

    private fun Char.isCode() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    /** 末尾还没转换的编码部分（字母、数字、分隔符、空格）的起点 */
    private fun tailStart(s: String): Int {
        var i = s.length
        while (i > 0) {
            val c = s[i - 1]
            if (c.isCode() || c == ' ' || c == '\'') i-- else break
        }
        return i
    }

    /** s 的编码部分里，位置 pos 之前有几个编码字符（不算分隔符和空格） */
    private fun codeCountBefore(s: String, pos: Int): Int {
        val start = tailStart(s)
        if (pos <= start) return 0
        return s.substring(start, pos.coerceAtMost(s.length)).count { it.isCode() }
    }

    /** 在 s 的编码部分里，第 n 个编码字符之后的位置 */
    private fun positionAfterCode(s: String, n: Int): Int {
        val start = tailStart(s)
        if (n <= 0) return start
        var count = 0
        for (i in start until s.length) {
            if (s[i].isCode()) {
                count++
                if (count == n) return i + 1
            }
        }
        return s.length
    }

    /** 当前显示的文字（9 键是拼音）和光标位置（-1 表示在末尾） */
    private fun displayText(): Pair<String, Int> {
        val (shown, cursor, _) = displayFull()
        return shown to cursor
    }

    /** v1.1：9 键已点选确定的拼音加下划线，第三项是下划线范围（没有时为空） */
    private fun displayFull(): Triple<String, Int, IntRange> {
        val raw = lastPanel.preedit.strings.joinToString("")
        val rawCursor = lastPanel.preedit.cursor
        if (!(EricT9.active && raw.isNotEmpty())) return Triple(raw, rawCursor, IntRange.EMPTY)
        val d = EricT9.display(raw, comments)
        val shown = d.text
        val ul = if (d.underlineEnd > d.underlineStart) d.underlineStart until d.underlineEnd else IntRange.EMPTY
        if (shown == raw) return Triple(raw, rawCursor, ul)
        // 9 键：原文是数字、显示的是拼音，一个数字对应一个字母，按编码字符数换算光标位置
        val cursor = if (rawCursor < 0 || rawCursor >= raw.length) -1
        else positionAfterCode(shown, codeCountBefore(raw, rawCursor))
        return Triple(shown, cursor, ul)
    }

    private fun render() {
        var data = lastPanel
        val (shown, cursor, ul) = displayFull()
        val raw = data.preedit.strings.joinToString("")
        if (EricT9.active && data.preedit.length > 0 && (shown != raw || !ul.isEmpty())) {
            data = if (ul.isEmpty()) {
                data.copy(preedit = FormattedText(arrayOf(shown), intArrayOf(0), cursor))
            } else {
                val parts = arrayOf(
                    shown.substring(0, ul.first),
                    shown.substring(ul.first, ul.last + 1),
                    shown.substring(ul.last + 1)
                )
                val underline = org.fcitx.fcitx5.android.core.TextFormatFlag.Underline.flag
                data.copy(preedit = FormattedText(parts, intArrayOf(0, underline, 0), cursor))
            }
        }
        ui.update(data)
        if (!ui.visible) {
            ui.setEnlarged(false)
            ericMoveTarget = -1
        } else if (ui.enlarged) {
            ericRenderLarge(shown, cursor, ul)
        }
        ui.root.visibility = if (ui.visible) View.VISIBLE else View.INVISIBLE
    }

    /** 放大时自己画文字：光标一直显示（在末尾也显示），颜色用强调色 */
    private var ericCaretIndex = -1

    private fun ericRenderLarge(shown: String, cursor: Int, ul: IntRange = IntRange.EMPTY) {
        val pos = if (cursor < 0 || cursor > shown.length) shown.length else cursor
        ericCaretIndex = pos
        val caret = PreeditUi.CursorSpan(context, theme.genericActiveBackgroundColor, ui.upText.paint.fontMetricsInt)
        ui.upText.text = buildSpannedString {
            append(shown, 0, pos)
            append('|')
            setSpan(caret, pos, pos + 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            append(shown, pos, shown.length)
            if (!ul.isEmpty()) {
                // 显示的文字里多了一个光标符号
                val a = ul.first + if (pos <= ul.first) 1 else 0
                val b = ul.last + 1 + if (pos <= ul.last + 1) 1 else 0
                setSpan(android.text.style.UnderlineSpan(), a, b, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun ericSetupTouch(u: EricPreeditUi) {
        u.upText.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) {
                InputFeedbacks.hapticFeedback(v)
                if (!u.enlarged) {
                    u.setEnlarged(true)
                    render()
                } else {
                    ericTapAt(e.x, e.y)
                }
            }
            true
        }
        u.minusButton.setOnClickListener {
            InputFeedbacks.hapticFeedback(it)
            u.setEnlarged(false)
            render()
        }
    }

    /** 点了放大后的文字：把 Rime 的光标移到点的位置 */
    private fun ericTapAt(x: Float, y: Float) {
        val (shown, _) = displayText()
        var offset = ui.upText.getOffsetForPosition(x, y)
        if (offset < 0) return
        // 显示的文字里多了一个光标符号
        if (ericCaretIndex in 0 until offset) offset -= 1
        val target = codeCountBefore(shown, offset.coerceIn(0, shown.length))
        ericMoveTarget = target
        ericMoveSteps = 0
        ericLastCode = -1
        ericStuck = 0
        ericStepMove()
    }

    /**
     * 一次按一下左 / 右方向键，等 Rime 更新预编辑后再看光标到没到。
     * librime 的 navigator：Right 是按字符右移；Left 有的版本按音节回退（rewind），
     * 这里每一步都重新比较，超过了再往回挪，所以两种都能收敛。
     */
    private var ericMoveTarget = -1
    private var ericMoveSteps = 0
    private var ericLastCode = -1
    private var ericStuck = 0
    private val ericHandler = Handler(Looper.getMainLooper())
    private val ericMoveTimeout = Runnable { ericMoveTarget = -1 }

    private fun ericCurrentCode(): Int {
        val raw = lastPanel.preedit.strings.joinToString("")
        val c = lastPanel.preedit.cursor
        val pos = if (c < 0 || c > raw.length) raw.length else c
        return codeCountBefore(raw, pos)
    }

    private fun ericStepMove() {
        val target = ericMoveTarget
        if (target < 0) return
        ericHandler.removeCallbacks(ericMoveTimeout)
        if (lastPanel.preedit.length == 0) {
            ericMoveTarget = -1; return
        }
        val c = ericCurrentCode()
        if (c == target || ericMoveSteps >= 60) {
            ericMoveTarget = -1; return
        }
        if (c == ericLastCode) {
            if (++ericStuck >= 3) {
                ericMoveTarget = -1; return
            }
        } else ericStuck = 0
        ericLastCode = c
        ericMoveSteps++
        val sym = if (c > target) FcitxKeyMapping.FcitxKey_Left else FcitxKeyMapping.FcitxKey_Right
        service.postFcitxJob { sendKey(KeySym(sym), KeyStates.Virtual) }
        // Rime 没反应（没有预编辑更新）时不要一直等着
        ericHandler.postDelayed(ericMoveTimeout, 500)
    }
}
