/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3.1：工具栏上方的一条（输入条 / 语音和 AI 预览）
 */
package org.fcitx.fcitx5.android.input.eric

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import androidx.annotation.Keep
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.utils.WeakHashSet
import org.fcitx.fcitx5.android.utils.pressHighlightDrawable
import splitties.dimensions.dp

/**
 * 同一时间只有一个「主人」（剪贴板搜索、输入翻译、语音、AI）占用这一条。
 * 新主人上来时，旧主人会收到 [Owner.cancel]。
 *
 * ```
 * | 🔍  [ 搜索的文字|            ✕ ]   完成 |   ← 输入条（搜索 / 翻译）
 * | [结果 1] [结果 2] [结果 3] …            |   ← 一排小卡片（搜索结果 / 语言）
 * | 标题  付费   整理稿|逐字稿         ✕    |
 * | 预览的文字……                            |   ← 预览卡（语音 / AI）
 * |                    重试  复制  [ 上屏 ] |
 * ```
 */
object EricStrip {

    interface Owner {
        fun cancel()
    }

    class InputRow(
        val leadingText: String? = null,
        val leadingIcon: Int = 0,
        val onLeading: (() -> Unit)? = null,
        /** null：不显示话筒；false：话筒空闲；true：正在录音 */
        val mic: Boolean? = null,
        val onMic: (() -> Unit)? = null,
        val text: String,
        val hint: String,
        /** 输入框右侧的小字，如「翻译中…」 */
        val status: String? = null,
        val doneLabel: String,
        val onDone: () -> Unit,
        val onClear: () -> Unit
    )

    class Chip(
        val label: String,
        val selected: Boolean = false,
        val onLongClick: (() -> Unit)? = null,
        val onClick: () -> Unit
    )

    class Action(val label: String, val primary: Boolean = false, val onClick: () -> Unit)

    class Card(
        val title: String,
        val badge: String? = null,
        val tabs: List<Chip> = emptyList(),
        val body: String,
        val bodyHint: String? = null,
        val error: Boolean = false,
        val busy: Boolean = false,
        val actions: List<Action> = emptyList(),
        val onClose: () -> Unit
    )

    class State(
        val input: InputRow? = null,
        val chips: List<Chip> = emptyList(),
        /** chips 变了才重建；同一批 chips 传同一个 key 可以避免闪动 */
        val chipsKey: Any? = null,
        val card: Card? = null
    )

    private var owner: Owner? = null

    var state: State? = null
        private set

    private val views = WeakHashSet<EricStripView>()

    fun register(v: EricStripView) {
        views.add(v)
        v.render(state)
    }

    fun isOwner(o: Owner) = owner === o

    fun show(o: Owner, s: State) {
        if (owner !== o) {
            val prev = owner
            owner = o
            prev?.cancel()
        }
        state = s
        views.toList().forEach { it.render(s) }
    }

    fun hide(o: Owner) {
        if (owner !== o) return
        owner = null
        state = null
        views.toList().forEach { it.render(null) }
    }

    /** 换输入框、收起键盘时：谁占着都取消 */
    fun cancelAll() {
        val o = owner ?: return
        owner = null
        state = null
        o.cancel()
        views.toList().forEach { it.render(null) }
    }
}

class EricStripView(context: Context, private val theme: Theme) : LinearLayout(context) {

    private val accent = theme.genericActiveBackgroundColor
    private val textColor = theme.keyTextColor
    private val hintColor = theme.candidateCommentColor

    private fun sp(v: Float) = v

    private fun rounded(color: Int, radiusDp: Int, stroke: Int = 0) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != 0) setStroke(dp(1), stroke)
    }

    private fun clickable(v: View, onClick: () -> Unit) {
        v.setOnClickListener {
            InputFeedbacks.hapticFeedback(it)
            onClick()
        }
    }

    private fun icon(res: Int, tint: Int = theme.altKeyTextColor) = ImageView(context).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
        scaleType = ImageView.ScaleType.CENTER
        background = pressHighlightDrawable(theme.keyPressHighlightColor)
    }

    /* ---------- 输入条 ---------- */

    private val leadingText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
        setTextColor(textColor)
        gravity = Gravity.CENTER
        setPadding(dp(10), 0, dp(10), 0)
        background = rounded(theme.barColor, 16, theme.dividerColor)
        maxLines = 1
    }
    private val leadingIcon = icon(R.drawable.ic_eric_search)
    private val micButton = icon(R.drawable.ic_eric_mic)
    private val fieldText = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(textColor)
        isSingleLine = true
        ellipsize = TextUtils.TruncateAt.START
        gravity = Gravity.CENTER_VERTICAL
    }
    private val fieldCursor = View(context).apply {
        setBackgroundColor(accent)
    }
    private val cursorBlink = ObjectAnimator.ofFloat(fieldCursor, "alpha", 1f, 0f).apply {
        duration = 530
        repeatMode = ValueAnimator.REVERSE
        repeatCount = ValueAnimator.INFINITE
    }
    private val fieldStatus = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
        setTextColor(hintColor)
        maxLines = 1
        setPadding(dp(6), 0, dp(2), 0)
    }
    private val fieldClear = icon(R.drawable.ic_eric_close, hintColor)
    /** 文字靠左、光标紧跟在文字后面；文字太长时从开头省略，给右边的状态和 ✕ 留位置 */
    private val field = object : LinearLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val total = MeasureSpec.getSize(widthMeasureSpec)
            fieldStatus.measure(MeasureSpec.makeMeasureSpec(total, MeasureSpec.AT_MOST), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED))
            val reserved = paddingLeft + paddingRight + dp(6) +
                    (if (fieldStatus.visibility == VISIBLE) fieldStatus.measuredWidth else 0) +
                    (if (fieldClear.visibility == VISIBLE) dp(32) else 0)
            val max = (total - reserved).coerceAtLeast(0)
            if (fieldText.maxWidth != max) fieldText.maxWidth = max
            super.onMeasure(widthMeasureSpec, heightMeasureSpec)
        }
    }.apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(4), 0)
        addView(fieldText, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(fieldCursor, LayoutParams(dp(2), dp(20)))
        addView(View(context), LayoutParams(0, 1, 1f))
        addView(fieldStatus, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(fieldClear, LayoutParams(dp(32), dp(32)))
    }
    private val doneButton = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
        setTextColor(accent)
        typeface = Typeface.DEFAULT_BOLD
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        background = pressHighlightDrawable(theme.keyPressHighlightColor)
    }
    private val inputRow = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), dp(4), dp(4), dp(4))
        addView(leadingText, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)).apply { marginEnd = dp(6) })
        addView(leadingIcon, LayoutParams(dp(36), dp(36)))
        addView(micButton, LayoutParams(dp(36), dp(36)).apply { marginEnd = dp(4) })
        addView(field, LayoutParams(0, dp(38), 1f))
        addView(doneButton, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38)))
    }

    /* ---------- 一排小卡片 ---------- */

    private val chipsBox = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(8), 0, dp(8), 0)
    }
    private val chipsRow = HorizontalScrollView(context).apply {
        isHorizontalScrollBarEnabled = false
        addView(chipsBox, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }
    private var chipsKey: Any? = null

    /* ---------- 预览卡 ---------- */

    private val cardTitle = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        setTextColor(hintColor)
        typeface = Typeface.DEFAULT_BOLD
        maxLines = 1
    }
    private val cardBadge = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
        setTextColor(accent)
        setPadding(dp(6), dp(1), dp(6), dp(1))
        background = rounded(0, 8, accent)
    }
    private val cardTabs = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
    }
    private val cardBusy = ProgressBar(context).apply {
        isIndeterminate = true
        indeterminateTintList = ColorStateList.valueOf(accent)
    }
    private val cardClose = icon(R.drawable.ic_eric_close, hintColor)
    private val cardHeader = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        addView(cardTitle, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(cardBadge, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginStart = dp(6) })
        addView(cardBusy, LayoutParams(dp(16), dp(16)).apply { marginStart = dp(8) })
        addView(View(context), LayoutParams(0, 1, 1f))
        addView(cardTabs, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(cardClose, LayoutParams(dp(32), dp(32)))
    }
    private val cardBody = TextView(context).apply {
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
        setTextColor(textColor)
        setLineSpacing(0f, 1.15f)
        setTextIsSelectable(false)
    }
    private val cardScroll = object : ScrollView(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(120), MeasureSpec.AT_MOST))
        }
    }.apply {
        addView(cardBody, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }
    private val cardActions = LinearLayout(context).apply {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL or Gravity.END
    }
    private val card = LinearLayout(context).apply {
        orientation = VERTICAL
        setPadding(dp(12), dp(2), dp(6), dp(6))
        addView(cardHeader, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(32)))
        addView(cardScroll, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { marginEnd = dp(6) })
        addView(cardActions, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(40)).apply { topMargin = dp(4) })
    }

    private val divider = View(context).apply { setBackgroundColor(theme.dividerColor) }

    init {
        orientation = VERTICAL
        setBackgroundColor(theme.barColor)
        addView(inputRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)))
        addView(chipsRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(42)))
        addView(card, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(divider, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)))
        // 吃掉点击，免得点到下面
        isClickable = true
        visibility = GONE
        EricStrip.register(this)
    }

    private fun chipView(c: EricStrip.Chip, small: Boolean = false) = TextView(context).apply {
        text = c.label
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (small) 13f else 14f)
        setTextColor(if (c.selected) theme.genericActiveForegroundColor else textColor)
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        maxWidth = dp(220)
        gravity = Gravity.CENTER
        setPadding(dp(12), 0, dp(12), 0)
        background = if (c.selected) rounded(accent, 15) else rounded(theme.keyBackgroundColor, 15, theme.dividerColor)
        clickable(this, c.onClick)
        c.onLongClick?.let { l -> setOnLongClickListener { l(); true } }
    }

    fun render(s: EricStrip.State?) {
        if (s == null) {
            visibility = GONE
            cursorBlink.cancel()
            return
        }
        visibility = VISIBLE
        // 输入条
        val input = s.input
        if (input == null) {
            inputRow.visibility = GONE
            cursorBlink.cancel()
        } else {
            inputRow.visibility = VISIBLE
            leadingText.visibility = if (input.leadingText != null) VISIBLE else GONE
            leadingText.text = input.leadingText ?: ""
            leadingIcon.visibility = if (input.leadingText == null && input.leadingIcon != 0) VISIBLE else GONE
            if (input.leadingIcon != 0) leadingIcon.setImageResource(input.leadingIcon)
            val lead = input.onLeading
            if (lead != null) {
                clickable(leadingText, lead); clickable(leadingIcon, lead)
            } else {
                leadingText.setOnClickListener(null); leadingIcon.setOnClickListener(null)
            }
            micButton.visibility = if (input.mic != null) VISIBLE else GONE
            micButton.imageTintList = ColorStateList.valueOf(if (input.mic == true) 0xFFE5484D.toInt() else theme.altKeyTextColor)
            micButton.background = if (input.mic == true) rounded(0x22E5484D, 18) else pressHighlightDrawable(theme.keyPressHighlightColor)
            input.onMic?.let { m -> clickable(micButton, m) }
            field.background = rounded(theme.keyboardColor, 19, accent)
            if (input.text.isEmpty()) {
                fieldText.text = input.hint
                fieldText.setTextColor(hintColor)
            } else {
                fieldText.text = input.text
                fieldText.setTextColor(textColor)
            }
            // 没字时光标放在提示文字前面
            if (input.text.isEmpty()) {
                field.removeView(fieldCursor)
                field.addView(fieldCursor, 0, LinearLayout.LayoutParams(dp(2), dp(20)).apply { marginEnd = dp(2) })
            } else {
                field.removeView(fieldCursor)
                field.addView(fieldCursor, 1, LinearLayout.LayoutParams(dp(2), dp(20)))
            }
            if (!cursorBlink.isStarted) cursorBlink.start()
            fieldStatus.text = input.status ?: ""
            fieldStatus.visibility = if (input.status.isNullOrEmpty()) GONE else VISIBLE
            fieldClear.visibility = if (input.text.isEmpty()) GONE else VISIBLE
            clickable(fieldClear, input.onClear)
            doneButton.text = input.doneLabel
            clickable(doneButton, input.onDone)
        }
        // 小卡片
        if (s.chips.isEmpty()) {
            chipsRow.visibility = GONE
            chipsBox.removeAllViews()
            chipsKey = null
        } else {
            chipsRow.visibility = VISIBLE
            if (s.chipsKey == null || s.chipsKey != chipsKey) {
                chipsKey = s.chipsKey
                chipsBox.removeAllViews()
                s.chips.forEach {
                    chipsBox.addView(chipView(it), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(30)).apply { marginEnd = dp(8) })
                }
                chipsRow.scrollTo(0, 0)
            }
        }
        // 预览卡
        val c = s.card
        if (c == null) {
            card.visibility = GONE
        } else {
            card.visibility = VISIBLE
            cardTitle.text = c.title
            cardBadge.visibility = if (c.badge.isNullOrEmpty()) GONE else VISIBLE
            cardBadge.text = c.badge ?: ""
            cardBusy.visibility = if (c.busy) VISIBLE else GONE
            cardTabs.removeAllViews()
            c.tabs.forEach {
                cardTabs.addView(chipView(it, small = true), LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(26)).apply { marginEnd = dp(6) })
            }
            clickable(cardClose, c.onClose)
            if (c.body.isEmpty()) {
                cardBody.text = c.bodyHint ?: ""
                cardBody.setTextColor(hintColor)
            } else {
                cardBody.text = c.body
                cardBody.setTextColor(if (c.error) 0xFFE5484D.toInt() else textColor)
            }
            if (c.busy) cardScroll.post { cardScroll.fullScroll(View.FOCUS_DOWN) }
            cardActions.removeAllViews()
            cardActions.visibility = if (c.actions.isEmpty()) GONE else VISIBLE
            c.actions.forEach { a ->
                cardActions.addView(TextView(context).apply {
                    text = a.label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    gravity = Gravity.CENTER
                    setPadding(dp(14), 0, dp(14), 0)
                    if (a.primary) {
                        setTextColor(theme.genericActiveForegroundColor)
                        background = rounded(accent, 17)
                    } else {
                        setTextColor(textColor)
                        background = rounded(theme.keyBackgroundColor, 17, theme.dividerColor)
                    }
                    clickable(this, a.onClick)
                }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)).apply { marginStart = dp(8) })
            }
        }
    }

    override fun onDetachedFromWindow() {
        cursorBlink.cancel()
        super.onDetachedFromWindow()
    }
}
