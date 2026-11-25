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
import splitties.dimensions.dp
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.view

/**
 * Eric输入法：工具栏中间的四个按钮——26/9 键切换、语音、光标编辑、表情。
 * 左侧 logo（功能菜单）和右侧收起按钮在 [org.fcitx.fcitx5.android.input.bar.ui.IdleUi] 里。
 */
class ButtonsBarUi(override val ctx: Context, private val theme: Theme) : Ui {

    override val root = view(::FlexboxLayout) {
        alignItems = AlignItems.CENTER
        justifyContent = JustifyContent.SPACE_AROUND
    }

    private fun toolButton(@DrawableRes icon: Int) = ToolButton(ctx, icon, theme).also {
        ericTintToolButton(it, theme)
        val size = ctx.dp(44)
        root.addView(it, FlexboxLayout.LayoutParams(size, size))
    }

    val layoutButton = toolButton(R.drawable.ic_eric_keyboard).apply {
        contentDescription = ctx.getString(R.string.eric_switch_layout)
    }

    val voiceButton = toolButton(R.drawable.ic_eric_mic).apply {
        contentDescription = ctx.getString(R.string.switch_to_voice_input)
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

    companion object {
        /** 工具栏图标用候选注释色（中灰），比按键文字浅一些，和参考样式一致 */
        fun ericTintToolButton(button: ToolButton, theme: Theme) {
            button.setIconTint(ColorStateList.valueOf(theme.candidateCommentColor))
        }
    }
}
