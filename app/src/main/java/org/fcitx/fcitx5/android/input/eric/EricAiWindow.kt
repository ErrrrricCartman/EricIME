/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.5：AI 写作面板
 */
package org.fcitx.fcitx5.android.input.eric

import android.content.res.ColorStateList
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.android.flexbox.FlexWrap
import com.google.android.flexbox.FlexboxLayout
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.eric.ai.EricAi
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts
import org.fcitx.fcitx5.android.input.dependency.theme
import org.fcitx.fcitx5.android.input.keyboard.CustomGestureView
import org.fcitx.fcitx5.android.input.keyboard.KeyboardWindow
import org.fcitx.fcitx5.android.input.wm.InputWindow
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.fcitx.fcitx5.android.utils.AppUtil
import org.fcitx.fcitx5.android.utils.pressHighlightDrawable
import org.mechdancer.dependency.manager.must
import splitties.dimensions.dp

/**
 * ```
 * | ←  AI 写作                         🔒隐私锁  ⚙ |
 * | 选中文字只处理选中部分；没选中时处理整个输入框      |
 * | 改写   [更简短] [更客气] [纠错] [润色]            |
 * | 翻译   [译成英文] [译成日语] [译成中文]            |
 * | 生成   [按要求生成] [工作消息] [续写]             |
 * | 回复   [婉拒] [答应] [追问]   ← 用剪贴板里对方的消息 |
 * | 工具   [提取信息] [假名转汉字]                    |
 * ```
 * 点一个按钮：回到键盘，结果在工具栏上方的预览卡里流式显示，确认后写回。
 */
class EricAiWindow : InputWindow.ExtendedInputWindow<EricAiWindow>() {

    private val theme by manager.theme()
    private val windowManager: InputWindowManager by manager.must()

    override val showTitle = false

    override fun enterAnimation(lastWindow: InputWindow) = null

    override fun exitAnimation(nextWindow: InputWindow) = null

    private lateinit var content: LinearLayout
    private lateinit var lockButton: TextView

    private fun iconButton(icon: Int, onClick: (View) -> Unit) = CustomGestureView(context).apply {
        background = pressHighlightDrawable(theme.keyPressHighlightColor)
        addView(ImageView(context).apply {
            setImageResource(icon)
            imageTintList = ColorStateList.valueOf(theme.altKeyTextColor)
            scaleType = ImageView.ScaleType.CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setOnClickListener {
            InputFeedbacks.hapticFeedback(it)
            onClick(it)
        }
    }

    private fun chip(p: EricAiPrompts.Prompt) = TextView(context).apply {
        text = p.name
        setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
        setTextColor(theme.keyTextColor)
        gravity = Gravity.CENTER
        setPadding(context.dp(14), 0, context.dp(14), 0)
        val bg = GradientDrawable().apply {
            setColor(theme.keyBackgroundColor)
            cornerRadius = context.dp(17f)
        }
        background = RippleDrawable(ColorStateList.valueOf(theme.keyPressHighlightColor), bg, bg)
        setOnClickListener {
            InputFeedbacks.hapticFeedback(it)
            EricAiSession.run(p)
        }
    }

    private fun renderLock() {
        val on = EricAi.privacyLock
        lockButton.visibility = if (EricAi.provider == EricAi.Provider.Gemini) View.VISIBLE else View.GONE
        val fg = if (on) theme.genericActiveForegroundColor else theme.altKeyTextColor
        lockButton.setTextColor(fg)
        lockButton.compoundDrawableTintList = ColorStateList.valueOf(fg)
        lockButton.background = GradientDrawable().apply {
            cornerRadius = context.dp(14f)
            if (on) setColor(theme.genericActiveBackgroundColor) else setStroke(context.dp(1), theme.dividerColor)
        }
    }

    override fun onCreateView(): View {
        content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(context.dp(12), context.dp(6), context.dp(12), context.dp(12))
        }
        lockButton = TextView(context).apply {
            text = context.getString(R.string.eric_ai_privacy_lock)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            gravity = Gravity.CENTER
            setPadding(context.dp(10), 0, context.dp(10), 0)
            setCompoundDrawablesRelativeWithIntrinsicBounds(R.drawable.ic_eric_lock, 0, 0, 0)
            compoundDrawablePadding = context.dp(4)
            setOnClickListener {
                InputFeedbacks.hapticFeedback(it)
                EricAi.privacyLock = !EricAi.privacyLock
                renderLock()
                android.widget.Toast.makeText(
                    context,
                    if (EricAi.privacyLock) R.string.eric_ai_privacy_on else R.string.eric_ai_privacy_off,
                    android.widget.Toast.LENGTH_SHORT
                ).show()
            }
        }
        return ScrollView(context).apply {
            setBackgroundColor(theme.backgroundColor)
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
    }

    override fun onCreateBarExtension(): View {
        (lockButton.parent as? ViewGroup)?.removeView(lockButton)
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            addView(iconButton(R.drawable.ic_eric_back) { windowManager.attachWindow(KeyboardWindow) },
                LinearLayout.LayoutParams(context.dp(48), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(TextView(context).apply {
                text = context.getString(R.string.eric_ai_title)
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                setTextColor(theme.keyTextColor)
                typeface = Typeface.DEFAULT_BOLD
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(lockButton, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(28)))
            addView(iconButton(R.drawable.ic_baseline_settings_24) { AppUtil.launchMainToEricAi(context) },
                LinearLayout.LayoutParams(context.dp(48), ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    override fun onAttached() {
        renderLock()
        content.removeAllViews()
        content.addView(TextView(context).apply {
            text = context.getString(R.string.eric_ai_hint)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            setTextColor(theme.candidateCommentColor)
            setPadding(context.dp(2), 0, 0, context.dp(4))
        })
        val all = EricAiPrompts.load()
        EricAiPrompts.groups(all).forEach { g ->
            content.addView(TextView(context).apply {
                text = g
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                setTextColor(theme.candidateCommentColor)
                typeface = Typeface.DEFAULT_BOLD
                setPadding(context.dp(2), context.dp(10), 0, context.dp(6))
            })
            val box = FlexboxLayout(context).apply { flexWrap = FlexWrap.WRAP }
            all.filter { it.group.ifBlank { "改写" } == g }.forEach { p ->
                box.addView(chip(p), FlexboxLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(36)).apply {
                    setMargins(0, 0, context.dp(8), context.dp(8))
                })
            }
            content.addView(box)
        }
    }

    override fun onDetached() {}
}
