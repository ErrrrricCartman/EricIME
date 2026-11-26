/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 * Eric输入法 v1.0：数字键盘改成和 9 键一样的格子
 */
package org.fcitx.fcitx5.android.input.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import androidx.core.view.allViews
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.FcitxKeyMapping
import org.fcitx.fcitx5.android.core.KeySym
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.data.theme.ThemeManager
import org.fcitx.fcitx5.android.input.popup.PopupAction
import org.fcitx.fcitx5.android.utils.pressHighlightDrawable
import splitties.dimensions.dp
import splitties.views.imageResource

/**
 * 和 9 键同样的列宽、行距（用户要求「以九宫格为准」）：
 * ```
 * | 符号栏 | 1 | 2 | 3 | ⌫   |
 * |        | 4 | 5 | 6 | ␣   |
 * |        | 7 | 8 | 9 | 返回 |   ← 和 9 键「123」同一个位置，回到中文键盘
 * |        | 符 | 0 | . | ↵   |
 * ```
 * 左边一列和 9 键的标点栏一样是可以上下滑的列表：+ - * / = , % ( ) : 等，点一下直接上屏。
 */
@SuppressLint("ViewConstructor")
class NumberKeyboard(
    context: Context,
    theme: Theme,
) : BaseKeyboard(context, theme, Layout) {

    companion object {
        const val Name = "Number"

        private const val SIDE = 0.162f
        private const val MID = 0.226f

        /** 和 [T9Keyboard] 一样的行距 */
        fun create(context: Context, theme: Theme): NumberKeyboard {
            KeyView.ericVerticalMarginOverride = 3
            try {
                return NumberKeyboard(context, theme)
            } finally {
                KeyView.ericVerticalMarginOverride = -1
            }
        }

        private class SpaceKey(percentWidth: Float) : KeyDef(
            Appearance.Image(
                src = R.drawable.ic_eric_space,
                percentWidth = percentWidth,
                variant = Appearance.Variant.Alternative,
                viewId = R.id.button_mini_space
            ),
            setOf(Behavior.Press(KeyAction.SymAction(KeySym(FcitxKeyMapping.FcitxKey_space))))
        )

        val Layout: List<List<KeyDef>> = listOf(
            listOf(
                EricT9PlaceholderKey(),
                NumPadKey("1", 0xffb1, 30f, MID),
                NumPadKey("2", 0xffb2, 30f, MID),
                NumPadKey("3", 0xffb3, 30f, MID),
                EricBackspaceKey(SIDE)
            ),
            listOf(
                EricT9PlaceholderKey(),
                NumPadKey("4", 0xffb4, 30f, MID),
                NumPadKey("5", 0xffb5, 30f, MID),
                NumPadKey("6", 0xffb6, 30f, MID),
                SpaceKey(SIDE)
            ),
            listOf(
                EricT9PlaceholderKey(),
                NumPadKey("7", 0xffb7, 30f, MID),
                NumPadKey("8", 0xffb8, 30f, MID),
                NumPadKey("9", 0xffb9, 30f, MID),
                EricFunctionTextKey("返回", KeyAction.LayoutSwitchAction(TextKeyboard.Name), SIDE)
            ),
            listOf(
                EricT9PlaceholderKey(),
                ericSymbolKey(MID),
                NumPadKey("0", 0xffb0, 30f, MID),
                NumPadKey(".", 0xffae, 30f, MID),
                ReturnKey(SIDE)
            )
        )

        /** 左边符号栏 */
        private val symbols = listOf("+", "-", "*", "/", "=", ",", "%", "(", ")", ":", "#", "@", "¥", "$")
    }

    val backspace: ImageKeyView by lazy { findViewById(R.id.button_backspace) }
    val `return`: ImageKeyView by lazy { findViewById(R.id.button_return) }

    private val listLayout = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    private val scrollView = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(listLayout)
    }

    private val vMargin: Int

    init {
        val prefs = ThemeManager.prefs
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        val hMargin = dp((if (landscape) prefs.keyHorizontalMarginLandscape else prefs.keyHorizontalMargin).getValue())
        vMargin = if (landscape) dp(prefs.keyVerticalMarginLandscape.getValue()) else dp(3)
        // 占位键不显示，符号栏盖在它们上面
        allViews.filterIsInstance<TextKeyView>()
            .filter { (it.def as? KeyDef.Appearance.Text)?.displayText == "" && it.def.border == KeyDef.Appearance.Border.Off }
            .forEach { it.visibility = View.INVISIBLE }
        scrollView.background = InsetDrawable(
            GradientDrawable().apply {
                cornerRadius = dp(prefs.keyRadius.getValue().toFloat())
                setColor(theme.keyBackgroundColor)
            },
            hMargin, vMargin, hMargin, vMargin
        )
        scrollView.setPadding(hMargin, vMargin, hMargin, vMargin)
        addView(scrollView, ConstraintLayout.LayoutParams(0, 0).apply {
            leftToLeft = ConstraintLayout.LayoutParams.PARENT_ID
            topToTop = ConstraintLayout.LayoutParams.PARENT_ID
            bottomToBottom = ConstraintLayout.LayoutParams.PARENT_ID
            matchConstraintPercentWidth = 0.16f
        })
        scrollView.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if (bottom - top != oldBottom - oldTop) post { renderSymbols() }
        }
    }

    private fun renderSymbols() {
        listLayout.removeAllViews()
        val h = scrollView.height - vMargin * 2
        val itemHeight = if (h > 0) h / 5 else dp(40)
        symbols.forEachIndexed { index, s ->
            if (index > 0) {
                listLayout.addView(View(context).apply { setBackgroundColor(theme.dividerColor) },
                    LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                        leftMargin = dp(8); rightMargin = dp(8)
                    })
            }
            listLayout.addView(TextView(context).apply {
                text = s
                gravity = Gravity.CENTER
                setTextColor(theme.keyTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
                background = pressHighlightDrawable(theme.keyPressHighlightColor)
                setOnClickListener { v ->
                    InputFeedbacks.hapticFeedback(v)
                    InputFeedbacks.soundEffect(InputFeedbacks.SoundEffect.Standard)
                    onAction(KeyAction.CommitAction(s))
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, itemHeight))
        }
    }

    override fun onReturnDrawableUpdate(returnDrawable: Int) {
        `return`.img.imageResource = returnDrawable
    }

    @SuppressLint("MissingSuperCall")
    override fun onPopupAction(action: PopupAction) {
        // leave empty on purpose to disable popup in NumberKeyboard
    }
}
