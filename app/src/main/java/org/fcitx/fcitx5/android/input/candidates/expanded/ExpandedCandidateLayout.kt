/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2024 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.candidates.expanded

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Typeface
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.constraintlayout.widget.ConstraintLayout
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.data.theme.ThemeManager
import org.fcitx.fcitx5.android.input.keyboard.BaseKeyboard
import org.fcitx.fcitx5.android.input.keyboard.EricBackspaceKey
import org.fcitx.fcitx5.android.input.keyboard.ImageKeyView
import org.fcitx.fcitx5.android.input.keyboard.ImageLayoutSwitchKey
import org.fcitx.fcitx5.android.input.keyboard.KeyAction
import org.fcitx.fcitx5.android.input.keyboard.KeyDef
import org.fcitx.fcitx5.android.input.keyboard.KeyView
import org.fcitx.fcitx5.android.input.keyboard.TextKeyView
import org.fcitx.fcitx5.android.input.keyboard.insetRadiusDrawable
import org.fcitx.fcitx5.android.input.keyboard.shadowedKeyBackgroundDrawable
import org.fcitx.fcitx5.android.utils.setVerticalScrollbarThumbColor
import org.fcitx.fcitx5.android.utils.singleSideBorderDrawable
import splitties.dimensions.dp
import splitties.views.backgroundColor
import splitties.views.dsl.constraintlayout.above
import splitties.views.dsl.constraintlayout.below
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.centerHorizontally
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.constraintlayout.leftOfParent
import splitties.views.dsl.constraintlayout.leftToRightOf
import splitties.views.dsl.constraintlayout.rightOfParent
import splitties.views.dsl.constraintlayout.rightToLeftOf
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.core.add
import splitties.views.dsl.core.wrapContent
import splitties.views.dsl.recyclerview.recyclerView

/**
 * Eric输入法 v1.0：展开的候选面板改成讯飞的样子
 * ```
 * | [ fei   de   d   e        ] | 单字 |   ← 只有 9 键有这一行：第一段数字的拼音
 * | [飞机] [费力] [非礼] [斐济] |  ⌫   |
 * | [肺里] [菲力] [肥鸡] [翡丽] |  ︿  |   ← 候选是白色圆角小卡片，字多的占两格或四格
 * | [肥力] [菲姬] [得 ] [飞 ]   |  ﹀  |
 * | ……                          | 返回 |   ← 返回是强调色，点了回到键盘
 * ```
 */
@SuppressLint("ViewConstructor")
class ExpandedCandidateLayout(
    context: Context,
    private val theme: Theme,
    /** 9 键：上面多一行拼音条，右侧多一个「单字」键 */
    val ericT9: Boolean = false
) : ConstraintLayout(context) {

    class Keyboard(context: Context, theme: Theme, ericT9: Boolean = false) :
        BaseKeyboard(context, theme, if (ericT9) LayoutT9 else Layout) {
        companion object {
            const val UpBtnLabel = "U"
            const val DownBtnLabel = "D"

            /** Eric：回到键盘 */
            const val BackBtnLabel = "EricBack"

            /** Eric：只看单字 / 全部 */
            const val CharBtnLabel = "EricChar"

            const val UpBtnId = 0xff55
            const val DownBtnId = 0xff56
            const val BackBtnId = 0xff57
            const val CharBtnId = 0xff58

            private fun up() = ImageLayoutSwitchKey(
                R.drawable.ic_baseline_expand_less_24,
                to = UpBtnLabel,
                percentWidth = 1f,
                variant = KeyDef.Appearance.Variant.Alternative,
                viewId = UpBtnId
            )

            private fun down() = ImageLayoutSwitchKey(
                R.drawable.ic_baseline_expand_more_24,
                to = DownBtnLabel,
                percentWidth = 1f,
                variant = KeyDef.Appearance.Variant.Alternative,
                viewId = DownBtnId
            )

            private fun back() = KeyDef(
                KeyDef.Appearance.Text(
                    displayText = "返回",
                    textSize = 16f,
                    textStyle = Typeface.BOLD,
                    percentWidth = 1f,
                    // 背景在 [ericStyleBackKey] 里换成强调色
                    variant = KeyDef.Appearance.Variant.Accent,
                    viewId = BackBtnId
                ),
                setOf(KeyDef.Behavior.Press(KeyAction.LayoutSwitchAction(BackBtnLabel)))
            )

            private fun charToggle() = KeyDef(
                KeyDef.Appearance.Text(
                    displayText = "单字",
                    textSize = 16f,
                    percentWidth = 1f,
                    variant = KeyDef.Appearance.Variant.Alternative,
                    viewId = CharBtnId
                ),
                setOf(KeyDef.Behavior.Press(KeyAction.LayoutSwitchAction(CharBtnLabel)))
            )

            val Layout: List<List<KeyDef>> = listOf(
                listOf(EricBackspaceKey(percentWidth = 1f)),
                listOf(up()),
                listOf(down()),
                listOf(back())
            )

            val LayoutT9: List<List<KeyDef>> = listOf(
                listOf(charToggle()),
                listOf(EricBackspaceKey(percentWidth = 1f)),
                listOf(up()),
                listOf(down()),
                listOf(back())
            )
        }

        val pageUpBtn: ImageKeyView by lazy { findViewById(UpBtnId) }
        val pageDnBtn: ImageKeyView by lazy { findViewById(DownBtnId) }
        val backspace: ImageKeyView by lazy { findViewById(R.id.button_backspace) }
        val ericBackBtn: TextKeyView by lazy { findViewById(BackBtnId) }
        val ericCharBtn: TextKeyView? by lazy { findViewById(CharBtnId) }

        init {
            ericStyleBackKey(theme)
        }

        /** 「返回」用强调色（和首选候选一样的蓝色），白字 */
        private fun ericStyleBackKey(theme: Theme) {
            val key = ericBackBtn
            val appearance = key.getChildAt(0) ?: return
            val color = theme.genericActiveBackgroundColor
            appearance.background = if (key.bordered) shadowedKeyBackgroundDrawable(
                color, theme.keyShadowColor, key.radius, key.dp(1), key.hMargin, key.vMargin
            ) else insetRadiusDrawable(key.hMargin, key.vMargin, key.radius, color)
            key.mainText.setTextColor(theme.genericActiveForegroundColor)
        }

        /** 「单字」键：打开时显示「全部」 */
        fun ericSetCharOnly(on: Boolean) {
            ericCharBtn?.mainText?.text = if (on) "全部" else "单字"
        }

        // 这一列没有回车键了
        override fun onReturnDrawableUpdate(returnDrawable: Int) {}
    }

    private val keyBorder by ThemeManager.prefs.keyBorder
    private val keyVerticalMargin by ThemeManager.prefs.keyVerticalMargin
    private val keyVerticalMarginLandscape by ThemeManager.prefs.keyVerticalMarginLandscape

    private val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE

    /* ---------- Eric：候选卡片和按键用同样的间距、圆角 ---------- */

    val ericCardHMargin: Int = dp(
        if (landscape) ThemeManager.prefs.keyHorizontalMarginLandscape.getValue()
        else ThemeManager.prefs.keyHorizontalMargin.getValue()
    )

    val ericCardVMargin: Int = dp(if (landscape) keyVerticalMarginLandscape else ERIC_V_MARGIN_DP)

    val ericCardRadius: Float = dp(ThemeManager.prefs.keyRadius.getValue().toFloat())

    val ericBordered: Boolean get() = keyBorder

    /** 卡片背景：和字母键一样的白色圆角（带阴影），按下有高亮 */
    fun ericCardBackground() = RippleDrawable(
        ColorStateList.valueOf(theme.keyPressHighlightColor),
        if (keyBorder) shadowedKeyBackgroundDrawable(
            theme.keyBackgroundColor, theme.keyShadowColor, ericCardRadius, dp(1), ericCardHMargin, ericCardVMargin
        ) else insetRadiusDrawable(ericCardHMargin, ericCardVMargin, ericCardRadius, theme.keyBackgroundColor),
        insetRadiusDrawable(ericCardHMargin, ericCardVMargin, ericCardRadius, android.graphics.Color.WHITE)
    )

    val recyclerView = recyclerView {
        // disable item cross-fade animation
        itemAnimator = null
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
    }

    val tabsContainer = constraintLayout()

    val scrollableTabs = recyclerView {
        itemAnimator = null
        // always show scrollbar
        isScrollbarFadingEnabled = false
        scrollBarSize = dp(1)
        setVerticalScrollbarThumbColor(theme.candidateTextColor)
    }

    val pinnedTabs = recyclerView {
        itemAnimator = null
        // prevent scrolling in pinned tabs at bottom
        overScrollMode = OVER_SCROLL_NEVER
        isNestedScrollingEnabled = false
        isVerticalScrollBarEnabled = false
    }

    var pageUpBtn: ImageKeyView
    var pageDnBtn: ImageKeyView

    /** 右侧这一列和 9 键一样用 3dp 的上下间距（见 T9Keyboard.VERTICAL_MARGIN_DP） */
    val embeddedKeyboard = run {
        val prev = KeyView.ericVerticalMarginOverride
        KeyView.ericVerticalMarginOverride = ERIC_V_MARGIN_DP
        try {
            Keyboard(context, theme, ericT9)
        } finally {
            KeyView.ericVerticalMarginOverride = prev
        }
    }.also {
        pageUpBtn = it.pageUpBtn
        pageDnBtn = it.pageDnBtn
    }

    /* ---------- Eric：9 键的拼音条 ---------- */

    private val ericPinyinRow = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }

    private val ericPinyinScroll = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(ericPinyinRow, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    /** 一整条白色圆角卡片，里面横排拼音 */
    val ericPinyinBar = FrameLayout(context).apply {
        background = if (keyBorder) shadowedKeyBackgroundDrawable(
            theme.keyBackgroundColor, theme.keyShadowColor, ericCardRadius, dp(1), ericCardHMargin, ericCardVMargin
        ) else insetRadiusDrawable(ericCardHMargin, ericCardVMargin, ericCardRadius, theme.keyBackgroundColor)
        setPadding(ericCardHMargin + dp(6), ericCardVMargin, ericCardHMargin + dp(6), ericCardVMargin)
        addView(ericPinyinScroll, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        visibility = if (ericT9) View.VISIBLE else View.GONE
    }

    private var ericPinyinShown: List<String>? = null

    /** 更新拼音条；options 没变时不重建 */
    fun ericSetPinyin(options: List<String>, onClick: (String) -> Unit) {
        if (options == ericPinyinShown) return
        ericPinyinShown = options
        ericPinyinRow.removeAllViews()
        options.forEach { py ->
            ericPinyinRow.addView(TextView(context).apply {
                text = py
                setTextColor(theme.keyTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
                gravity = Gravity.CENTER
                // 先设背景再设内边距：设背景会把内边距重置成背景图的内边距
                background = RippleDrawable(ColorStateList.valueOf(theme.keyPressHighlightColor), null,
                    insetRadiusDrawable(0, dp(4), ericCardRadius, android.graphics.Color.WHITE))
                setPadding(dp(14), 0, dp(14), 0)
                setOnClickListener {
                    InputFeedbacks.hapticFeedback(it)
                    onClick(py)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        ericPinyinScroll.scrollTo(0, 0)
    }

    init {
        id = R.id.expanded_candidate_view

        val inset = dp(if (landscape) keyVerticalMarginLandscape else keyVerticalMargin)
        tabsContainer.background =
            singleSideBorderDrawable(dp(1), theme.dividerColor, Gravity.RIGHT, inset)
        if (!keyBorder) {
            backgroundColor = theme.barColor
            embeddedKeyboard.background =
                singleSideBorderDrawable(dp(1), theme.dividerColor, Gravity.LEFT, inset)
        }

        add(tabsContainer, lParams {
            matchConstraintPercentWidth = 0.15f
            topOfParent()
            leftOfParent()
            bottomOfParent()
        })
        tabsContainer.apply {
            add(scrollableTabs, lParams {
                topOfParent()
                centerHorizontally()
                above(pinnedTabs)
            })
            add(pinnedTabs, lParams(height = wrapContent) {
                bottomOfParent()
                centerHorizontally()
            })
        }
        if (ericT9) {
            // 拼音条占一行（右侧 5 个键中的第一行高度）
            add(ericPinyinBar, lParams {
                matchConstraintPercentHeight = 0.2f
                topOfParent()
                bottomOfParent()
                verticalBias = 0f
                leftToRightOf(tabsContainer)
                rightToLeftOf(embeddedKeyboard)
            })
            add(recyclerView, lParams {
                below(ericPinyinBar)
                leftToRightOf(tabsContainer)
                rightToLeftOf(embeddedKeyboard)
                bottomOfParent()
            })
        } else {
            add(recyclerView, lParams {
                topOfParent()
                leftToRightOf(tabsContainer)
                rightToLeftOf(embeddedKeyboard)
                bottomOfParent()
            })
        }
        add(embeddedKeyboard, lParams {
            matchConstraintPercentWidth = 0.15f
            topOfParent()
            leftToRightOf(recyclerView)
            rightOfParent()
            bottomOfParent()
        })
    }

    fun resetPosition() {
        recyclerView.scrollToPosition(0)
    }

    companion object {
        /** 和 9 键一样的按键上下间距 */
        const val ERIC_V_MARGIN_DP = 3

        /** 候选区可见的行数（翻页一次翻这么多行） */
        const val ERIC_ROWS = 4
    }
}
