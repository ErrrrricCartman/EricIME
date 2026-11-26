/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.bar.ui.idle

import android.content.Context
import android.content.res.ColorStateList
import androidx.annotation.DrawableRes
import com.google.android.flexbox.AlignItems
import com.google.android.flexbox.FlexboxLayout
import com.google.android.flexbox.JustifyContent
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.input.bar.ui.ToolButton
import org.fcitx.fcitx5.android.input.eric.EricToolbar
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.view

/**
 * Eric输入法：工具栏中间的按钮——26/9 键切换、语音、翻译、AI、光标编辑、常用语、表情。
 * v1.1 起放哪几个（4–6 个）、什么顺序由 [EricToolbar] 决定，其余在功能菜单里。
 * 左侧 logo（功能菜单）和右侧收起按钮在 [org.fcitx.fcitx5.android.input.bar.ui.IdleUi] 里。
 */
class ButtonsBarUi(override val ctx: Context, private val theme: Theme) : Ui {

    override val root = view(::FlexboxLayout) {
        alignItems = AlignItems.CENTER
        justifyContent = JustifyContent.SPACE_AROUND
    }

    private fun toolButton(@DrawableRes icon: Int) = ToolButton(ctx, icon, theme).also {
        ericTintToolButton(it, theme)
    }

    private fun buttonParams() = FlexboxLayout.LayoutParams(0, ctx.dp(44)).apply {
        // v0.4 起按钮多了：平分宽度，最宽 48dp
        flexGrow = 1f
        maxWidth = ctx.dp(48)
    }

    val layoutButton = toolButton(R.drawable.ic_eric_keyboard).apply {
        contentDescription = ctx.getString(R.string.eric_switch_layout)
    }

    val voiceButton = toolButton(R.drawable.ic_eric_mic).apply {
        contentDescription = ctx.getString(R.string.switch_to_voice_input)
    }

    /** v0.6：输入翻译 */
    val translateButton = toolButton(R.drawable.ic_eric_translate).apply {
        contentDescription = ctx.getString(R.string.eric_translate)
    }

    /** v0.5：AI 写作 */
    val aiButton = toolButton(R.drawable.ic_eric_ai).apply {
        contentDescription = ctx.getString(R.string.eric_ai)
    }

    val cursorMoveButton = toolButton(R.drawable.ic_eric_cursor).apply {
        contentDescription = ctx.getString(R.string.text_editing)
    }

    /** v0.3：常用语面板 */
    val phraseButton = toolButton(R.drawable.ic_eric_phrase).apply {
        contentDescription = ctx.getString(R.string.eric_phrase_panel)
    }

    val emojiButton = toolButton(R.drawable.ic_eric_emoji).apply {
        contentDescription = ctx.getString(R.string.eric_emoji)
    }

    /** v1.2：剪贴板 */
    val clipboardButton = toolButton(R.drawable.ic_eric_clipboard).apply {
        contentDescription = ctx.getString(R.string.clipboard)
    }

    /** v1.1：常驻工具栏可定制（见 EricToolbar），按钮对象都在，只是放哪几个、什么顺序不同 */
    fun buttonFor(tool: EricToolbar.Tool): ToolButton = when (tool) {
        EricToolbar.Tool.Layout -> layoutButton
        EricToolbar.Tool.Voice -> voiceButton
        EricToolbar.Tool.Translate -> translateButton
        EricToolbar.Tool.Ai -> aiButton
        EricToolbar.Tool.Cursor -> cursorMoveButton
        EricToolbar.Tool.Phrase -> phraseButton
        EricToolbar.Tool.Emoji -> emojiButton
        EricToolbar.Tool.Clipboard -> clipboardButton
    }

    fun applyTools(tools: List<EricToolbar.Tool> = EricToolbar.load()) {
        root.removeAllViews()
        tools.forEach { root.addView(buttonFor(it), buttonParams()) }
    }

    private val toolbarListener: () -> Unit = { root.post { applyTools() } }

    init {
        applyTools()
        EricToolbar.addListener(toolbarListener)
    }

    companion object {
        /** 工具栏图标用候选注释色（中灰），比按键文字浅一些，和参考样式一致 */
        fun ericTintToolButton(button: ToolButton, theme: Theme) {
            button.setIconTint(ColorStateList.valueOf(theme.candidateCommentColor))
        }
    }
}
