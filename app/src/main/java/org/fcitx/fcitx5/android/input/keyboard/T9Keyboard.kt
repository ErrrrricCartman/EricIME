/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.2：中文 9 键键盘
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
import org.fcitx.fcitx5.android.core.InputMethodEntry
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.data.theme.ThemeManager
import org.fcitx.fcitx5.android.utils.pressHighlightDrawable
import splitties.dimensions.dp
import splitties.views.imageResource

/**
 * 布局（参考常见中文输入法的 9 键）：
 * ```
 * | 筛选栏 | ^_^  | ABC | DEF  | ⌫   |
 * |        | GHI  | JKL | MNO  | ab  |
 * |        | PQRS | TUV | WXYZ | 123 |
 * |        | 符   | ␣   | 中/英 | ↵   |
 * ```
 * 左侧筛选栏没在输入时是常用标点（点一下直接上屏），输入时是当前数字可能的拼音。
 */
@SuppressLint("ViewConstructor")
class T9Keyboard(
    context: Context,
    theme: Theme
) : BaseKeyboard(context, theme, Layout) {

    companion object {
        const val Name = "T9"

        /** 9 键按键的上下边距（dp）：行距约为 26 键的一半，按键更高 */
        private const val VERTICAL_MARGIN_DP = 3

        fun create(context: Context, theme: Theme): T9Keyboard {
            KeyView.ericVerticalMarginOverride = VERTICAL_MARGIN_DP
            try {
                return T9Keyboard(context, theme)
            } finally {
                KeyView.ericVerticalMarginOverride = -1
            }
        }

        private const val SIDE = 0.162f

        val Layout: List<List<KeyDef>> = listOf(
            listOf(
                EricT9PlaceholderKey(),
                EricT9OneKey(),
                EricT9Key('2', "ABC"),
                EricT9Key('3', "DEF"),
                EricBackspaceKey(SIDE)
            ),
            listOf(
                EricT9PlaceholderKey(),
                EricT9Key('4', "GHI"),
                EricT9Key('5', "JKL"),
                EricT9Key('6', "MNO"),
                EricFunctionTextKey("ab", KeyAction.EricLanguageAction("en"), SIDE, 20f)
            ),
            listOf(
                EricT9PlaceholderKey(),
                EricT9Key('7', "PQRS"),
                EricT9Key('8', "TUV"),
                EricT9Key('9', "WXYZ"),
                ericNumberKey(SIDE)
            ),
            listOf(
                EricT9PlaceholderKey(),
                ericSymbolKey(0.226f),
                EricSpaceKey(0.226f),
                EricLangKey(0.226f),
                ReturnKey(SIDE)
            )
        )

        /** 没在输入时筛选栏显示的标点：键面文字 to 上屏文字 */
        private val idleSymbols = listOf(
            "，" to "，", "。" to "。", "？" to "？", "！" to "！", "…" to "……",
            "、" to "、", "：" to "：", "；" to "；", "~" to "～", "@" to "@"
        )
    }

    val lang: TextKeyView by lazy { findViewById(R.id.button_eric_lang) }
    private val langLabel by lazy { EricLangLabel(lang) }
    val `return`: ImageKeyView by lazy { findViewById(R.id.button_return) }

    private val prefs = ThemeManager.prefs
    private val hMargin: Int
    private val vMargin: Int

    private val listLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
    }

    private val scrollView = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(listLayout)
    }

    /** 当前筛选栏显示的是拼音（true）还是标点（false） */
    private var showingPinyin = false
    private var shownItems: List<String> = emptyList()

    /** v1.1：高亮项（全部点选完时是最后点选的拼音），-1 表示没有 */
    private var highlight = -1

    init {
        val landscape = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
        hMargin = dp((if (landscape) prefs.keyHorizontalMarginLandscape else prefs.keyHorizontalMargin).getValue())
        vMargin = if (landscape) dp(prefs.keyVerticalMarginLandscape.getValue()) else dp(VERTICAL_MARGIN_DP)
        // 占位键不显示，筛选栏盖在它们上面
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
            if (bottom - top != oldBottom - oldTop) post { renderItems() }
        }
        showSymbols()
    }

    private fun itemHeight(): Int {
        val h = scrollView.height - vMargin * 2
        return if (h > 0) h / 5 else dp(40)
    }

    private fun renderItems() {
        listLayout.removeAllViews()
        val height = itemHeight()
        shownItems.forEachIndexed { index, label ->
            if (index > 0) {
                listLayout.addView(View(context).apply {
                    setBackgroundColor(theme.dividerColor)
                }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 1).apply {
                    leftMargin = dp(8); rightMargin = dp(8)
                })
            }
            val selected = showingPinyin && index == highlight
            listLayout.addView(TextView(context).apply {
                text = label
                gravity = Gravity.CENTER
                setTextColor(if (selected) theme.genericActiveBackgroundColor else theme.keyTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, if (showingPinyin) 17f else 20f)
                if (selected) setTypeface(typeface, android.graphics.Typeface.BOLD)
                background = if (selected) InsetDrawable(
                    GradientDrawable().apply {
                        cornerRadius = dp(8f)
                        setColor(theme.keyPressHighlightColor)
                    }, dp(4), dp(3), dp(4), dp(3)
                ) else pressHighlightDrawable(theme.keyPressHighlightColor)
                setOnClickListener { v ->
                    InputFeedbacks.hapticFeedback(v)
                    InputFeedbacks.soundEffect(InputFeedbacks.SoundEffect.Standard)
                    onItemClick(index)
                }
            }, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, height))
        }
        val h = highlight
        scrollView.post { scrollView.scrollTo(0, if (showingPinyin && h > 0) (h - 1).coerceAtLeast(0) * height else 0) }
    }

    private fun onItemClick(index: Int) {
        if (showingPinyin) {
            val pinyin = shownItems.getOrNull(index) ?: return
            if (index == highlight) return
            onAction(KeyAction.EricT9PinyinAction(pinyin, shownItems))
        } else {
            val (_, commit) = idleSymbols.getOrNull(index) ?: return
            onAction(KeyAction.CommitAction(commit))
        }
    }

    private fun showSymbols() {
        if (!showingPinyin && shownItems.isNotEmpty()) return
        showingPinyin = false
        shownItems = idleSymbols.map { it.first }
        renderItems()
    }

    /**
     * 由 [KeyboardWindow] 在预编辑或候选变化时调用。[preedit] 是 Rime 的预编辑文字，
     * [comments] 是当前候选的拼音注释（第一个候选对应的拼音排最前）。
     */
    fun ericUpdateComposition(preedit: String, comments: List<String> = emptyList()) {
        val column = EricT9.column(preedit, comments)
        if (column == null) {
            showSymbols()
            return
        }
        if (showingPinyin && column.items == shownItems && column.highlight == highlight) return
        showingPinyin = true
        shownItems = column.items
        highlight = column.highlight
        renderItems()
    }

    override fun onAttach() {
        showSymbols()
    }

    override fun onReturnDrawableUpdate(returnDrawable: Int) {
        `return`.img.imageResource = returnDrawable
    }

    override fun onInputMethodUpdate(ime: InputMethodEntry) {
        langLabel.update(ime)
    }
}
