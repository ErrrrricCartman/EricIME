/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：常用语面板
 */
package org.fcitx.fcitx5.android.input.eric

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.eric.EricPhrases
import org.fcitx.fcitx5.android.input.dependency.theme
import org.fcitx.fcitx5.android.input.keyboard.CommonKeyActionListener
import org.fcitx.fcitx5.android.input.keyboard.CustomGestureView
import org.fcitx.fcitx5.android.input.keyboard.KeyAction
import org.fcitx.fcitx5.android.input.keyboard.KeyActionListener
import org.fcitx.fcitx5.android.input.keyboard.KeyboardWindow
import org.fcitx.fcitx5.android.input.wm.InputWindow
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.fcitx.fcitx5.android.utils.AppUtil
import org.fcitx.fcitx5.android.utils.pressHighlightDrawable
import org.mechdancer.dependency.manager.must
import splitties.dimensions.dp

/**
 * ```
 * | ←   全部  工作  聊天  客套话 …            ⚙ |   ← 工具栏位置：分组
 * | ┌ 收到，我看一下。                          ┐ |
 * | └──────────────────────────────────── dz ┘ |   ← 有编码的在右边显示编码
 * ```
 * 点一条直接上屏；⚙ 打开设置里的「快捷短语与常用语」。
 */
class EricPhraseWindow : InputWindow.ExtendedInputWindow<EricPhraseWindow>() {

    private val theme by manager.theme()
    private val windowManager: InputWindowManager by manager.must()
    private val commonKeyActionListener: CommonKeyActionListener by manager.must()

    override val showTitle = false

    override fun enterAnimation(lastWindow: InputWindow) = null

    override fun exitAnimation(nextWindow: InputWindow) = null

    private var all: List<EricPhrases.Phrase> = emptyList()
    private var shown: List<EricPhrases.Phrase> = emptyList()
    private var group: String? = null // null = 全部

    private lateinit var list: RecyclerView
    private lateinit var empty: TextView
    private lateinit var tabBar: LinearLayout

    private fun iconButton(icon: Int, onClick: (View) -> Unit) = CustomGestureView(context).apply {
        background = pressHighlightDrawable(theme.keyPressHighlightColor)
        addView(ImageView(context).apply {
            setImageResource(icon)
            setColorFilter(theme.altKeyTextColor)
            scaleType = ImageView.ScaleType.CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setOnClickListener {
            InputFeedbacks.hapticFeedback(it)
            onClick(it)
        }
    }

    private fun select(g: String?) {
        group = g
        shown = if (g == null) all else all.filter { it.group.ifBlank { EricPhrases.DEFAULT_GROUP } == g }
        @Suppress("NotifyDataSetChanged")
        list.adapter?.notifyDataSetChanged()
        empty.visibility = if (shown.isEmpty()) View.VISIBLE else View.GONE
        for (i in 0 until tabBar.childCount) {
            val tv = tabBar.getChildAt(i) as TextView
            val active = tv.tag == (g ?: "")
            tv.setTextColor(if (active) theme.keyTextColor else theme.candidateCommentColor)
            tv.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        }
    }

    private inner class Holder(val root: LinearLayout, val text: TextView, val code: TextView) :
        RecyclerView.ViewHolder(root)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = shown.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val ctx = parent.context
            val text = TextView(ctx).apply {
                setTextColor(theme.keyTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                maxLines = 3
                ellipsize = TextUtils.TruncateAt.END
            }
            val code = TextView(ctx).apply {
                setTextColor(theme.candidateCommentColor)
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
                setPadding(ctx.dp(8), 0, 0, 0)
            }
            val card = GradientDrawable().apply {
                setColor(theme.keyBackgroundColor)
                cornerRadius = ctx.dp(8f)
            }
            val root = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = RippleDrawable(ColorStateList.valueOf(theme.keyPressHighlightColor), card, card)
                setPadding(ctx.dp(14), ctx.dp(12), ctx.dp(14), ctx.dp(12))
                addView(text, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                addView(code, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT))
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    setMargins(ctx.dp(8), ctx.dp(4), ctx.dp(8), ctx.dp(4))
                }
            }
            return Holder(root, text, code).apply {
                root.setOnClickListener {
                    val p = shown.getOrNull(bindingAdapterPosition) ?: return@setOnClickListener
                    InputFeedbacks.hapticFeedback(it)
                    InputFeedbacks.soundEffect(InputFeedbacks.SoundEffect.Standard)
                    commonKeyActionListener.listener.onKeyAction(
                        KeyAction.CommitAction(EricPhrases.expand(p.text)), KeyActionListener.Source.Keyboard
                    )
                }
            }
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val p = shown[position]
            holder.text.text = EricPhrases.expand(p.text)
            holder.code.text = p.code
            holder.code.visibility = if (p.code.isBlank()) View.GONE else View.VISIBLE
        }
    }

    override fun onCreateView(): View {
        // 分组栏放在工具栏位置，但 onAttached 比工具栏扩展先调用，所以在这里先建好
        tabBar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        list = RecyclerView(context).apply {
            layoutManager = LinearLayoutManager(context)
            adapter = Adapter()
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(0, context.dp(4), 0, context.dp(4))
            clipToPadding = false
        }
        empty = TextView(context).apply {
            text = context.getString(R.string.eric_phrase_empty)
            gravity = Gravity.CENTER
            setTextColor(theme.candidateCommentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            visibility = View.GONE
        }
        return FrameLayout(context).apply {
            setBackgroundColor(theme.backgroundColor)
            addView(list, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(empty, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    override fun onCreateBarExtension(): View {
        (tabBar.parent as? ViewGroup)?.removeView(tabBar)
        val scroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(tabBar, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(iconButton(R.drawable.ic_eric_back) { windowManager.attachWindow(KeyboardWindow) },
                LinearLayout.LayoutParams(context.dp(48), ViewGroup.LayoutParams.MATCH_PARENT))
            addView(scroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            addView(iconButton(R.drawable.ic_baseline_settings_24) {
                AppUtil.launchMainToEricPhrases(context)
            }, LinearLayout.LayoutParams(context.dp(48), ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    private fun renderTabs() {
        tabBar.removeAllViews()
        val groups = listOf<String?>(null) + EricPhrases.groups(all)
        groups.forEach { g ->
            tabBar.addView(TextView(context).apply {
                text = g ?: context.getString(R.string.eric_phrase_all)
                tag = g ?: ""
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
                setPadding(context.dp(12), 0, context.dp(12), 0)
                background = pressHighlightDrawable(theme.keyPressHighlightColor)
                setOnClickListener {
                    InputFeedbacks.hapticFeedback(it)
                    select(g)
                }
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
    }

    override fun onAttached() {
        // 每次打开都重新读，设置里改了马上能看到
        all = EricPhrases.load()
        renderTabs()
        select(group?.takeIf { g -> all.any { it.group == g } })
    }

    override fun onDetached() {}
}
