/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v1.0：预编辑（左上角的拼音）可以点开放大，点位置移动光标修改中间的拼音
 */
package org.fcitx.fcitx5.android.input.preedit

import android.content.Context
import android.graphics.Rect
import android.graphics.Region
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.inputmethodservice.InputMethodService
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import org.fcitx.fcitx5.android.data.theme.Theme
import splitties.dimensions.dp
import java.lang.ref.WeakReference

/**
 * 在原来的 [PreeditUi] 外面包一层：
 * ```
 * ┌───────────────┐
 * │ wo'ba'am|   ⊖ │   ← 放大后：大号字、能看到光标；点 ⊖ 缩回去
 * └───────────────┘
 * ```
 * 平时还是原来的小圆角条（17sp）。
 */
class EricPreeditUi(
    ctx: Context,
    private val theme: Theme,
    setupTextView: (TextView.() -> Unit)? = null
) : PreeditUi(ctx, theme, setupTextView) {

    /** 原来的两行（上：预编辑，下：辅助信息） */
    private val inner: View = super.root

    /** 预编辑那一行 */
    val upText: TextView = (inner as ViewGroup).getChildAt(0) as TextView

    /** 缩小按钮 ⊖ */
    val minusButton = TextView(ctx).apply {
        text = "−"
        gravity = Gravity.CENTER
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        setTextColor(theme.keyTextColor)
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(theme.barColor)
            setStroke(ctx.dp(1.5f).toInt(), theme.keyTextColor)
        }
        visibility = View.GONE
    }

    private val wrapper = FrameLayout(ctx).apply {
        addView(inner, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        addView(minusButton, FrameLayout.LayoutParams(ctx.dp(30), ctx.dp(30)).apply {
            gravity = Gravity.TOP or Gravity.END
            topMargin = ctx.dp(8)
            marginEnd = ctx.dp(14)
        })
    }

    override val root: View = FrameLayout(ctx).apply {
        addView(wrapper, FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.START or Gravity.BOTTOM
        })
    }

    /* ---------- 大小两种样式 ---------- */

    private val smallTextSize = upText.textSize // px
    private val smallBackground = upText.background
    private val smallPadding = intArrayOf(upText.paddingLeft, upText.paddingTop, upText.paddingRight, upText.paddingBottom)

    private val largeBackground by lazy {
        val pill = GradientDrawable().apply {
            setColor(theme.barColor)
            cornerRadius = ctx.dp(14f)
            setStroke(ctx.dp(1), theme.dividerColor)
        }
        InsetDrawable(pill, ctx.dp(6), ctx.dp(2), ctx.dp(6), ctx.dp(4))
    }

    var enlarged = false
        private set

    fun setEnlarged(on: Boolean) {
        if (on == enlarged) return
        enlarged = on
        if (on) {
            upText.background = largeBackground
            upText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 30f)
            upText.setPadding(ctx.dp(20), ctx.dp(10), ctx.dp(54), ctx.dp(14))
            minusButton.visibility = View.VISIBLE
        } else {
            upText.background = smallBackground
            upText.setTextSize(TypedValue.COMPLEX_UNIT_PX, smallTextSize)
            upText.setPadding(smallPadding[0], smallPadding[1], smallPadding[2], smallPadding[3])
            minusButton.visibility = View.GONE
        }
    }

    init {
        EricPreeditTouch.register(this)
    }
}

/**
 * 预编辑浮在键盘上方，不在输入法窗口的可点区域里。这里算出它的位置，
 * 让输入法服务在 onComputeInsets 里把它加进可点区域（见 [applyInsets]）。
 */
object EricPreeditTouch {

    private var ref: WeakReference<EricPreeditUi>? = null

    fun register(ui: EricPreeditUi) {
        ref = WeakReference(ui)
    }

    private val loc = IntArray(2)

    /** 预编辑（和 ⊖ 按钮）在窗口里的范围；不显示时返回 false */
    fun rect(out: Rect): Boolean {
        val ui = ref?.get() ?: return false
        val v = ui.upText
        if (!ui.root.isShown || !v.isShown || v.width == 0) return false
        v.getLocationInWindow(loc)
        out.set(loc[0], loc[1], loc[0] + v.width, loc[1] + v.height)
        val m = ui.minusButton
        if (m.isShown) {
            m.getLocationInWindow(loc)
            out.union(loc[0], loc[1], loc[0] + m.width, loc[1] + m.height)
        }
        return true
    }

    private val tmp = Rect()

    /**
     * 在 FcitxInputMethodService.onComputeInsets 里调用：键盘区域（keyboardTop 以下）加上预编辑。
     * 预编辑不显示时什么都不改。
     */
    fun applyInsets(outInsets: InputMethodService.Insets, keyboardTop: Int, width: Int, height: Int) {
        if (!rect(tmp)) return
        outInsets.touchableInsets = InputMethodService.Insets.TOUCHABLE_INSETS_REGION
        outInsets.touchableRegion.set(0, keyboardTop, width, height)
        outInsets.touchableRegion.op(tmp, Region.Op.UNION)
    }
}
