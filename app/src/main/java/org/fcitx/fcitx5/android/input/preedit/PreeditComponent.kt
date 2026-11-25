/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.preedit

import android.view.View
import org.fcitx.fcitx5.android.core.FcitxEvent
import org.fcitx.fcitx5.android.core.FormattedText
import org.fcitx.fcitx5.android.input.keyboard.EricT9
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.data.theme.ThemeManager
import org.fcitx.fcitx5.android.input.broadcast.InputBroadcastReceiver
import org.fcitx.fcitx5.android.input.dependency.context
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

    val ui by lazy {
        val keyBorder = ThemeManager.prefs.keyBorder.getValue()
        val bkgColor =
            if (!keyBorder && theme is Theme.Builtin) theme.barColor else theme.backgroundColor
        PreeditUi(context, theme, setupTextView = {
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
        }
    }

    private var lastPanel = FcitxEvent.InputPanelEvent.Data()
    private var comments: List<String> = emptyList()

    override fun onInputPanelUpdate(data: FcitxEvent.InputPanelEvent.Data) {
        lastPanel = data
        render()
    }

    /** Eric输入法 v0.3：9 键时预编辑用第一个候选的拼音注释显示，不显示数字 */
    override fun onCandidateUpdate(data: FcitxEvent.CandidateListEvent.Data) {
        val list = data.candidates.take(12).map { it.comment }
        if (list == comments) return
        comments = list
        if (EricT9.active) render()
    }

    private fun render() {
        var data = lastPanel
        if (EricT9.active && data.preedit.length > 0) {
            val raw = data.preedit.strings.joinToString("")
            val shown = EricT9.displayPreedit(raw, comments)
            if (shown != raw) {
                data = data.copy(preedit = FormattedText(arrayOf(shown), intArrayOf(0), -1))
            }
        }
        ui.update(data)
        ui.root.visibility = if (ui.visible) View.VISIBLE else View.INVISIBLE
    }
}
