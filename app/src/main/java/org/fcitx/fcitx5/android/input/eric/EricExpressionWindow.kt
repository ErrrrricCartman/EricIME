/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：表情面板（Emoji / 颜文字）
 */
package org.fcitx.fcitx5.android.input.eric

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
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
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.FcitxKeyMapping
import org.fcitx.fcitx5.android.core.KeySym
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.input.dependency.theme
import org.fcitx.fcitx5.android.input.keyboard.CommonKeyActionListener
import org.fcitx.fcitx5.android.input.keyboard.CustomGestureView
import org.fcitx.fcitx5.android.input.keyboard.KeyAction
import org.fcitx.fcitx5.android.input.keyboard.KeyActionListener
import org.fcitx.fcitx5.android.input.keyboard.KeyboardWindow
import org.fcitx.fcitx5.android.input.wm.InputWindow
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.fcitx.fcitx5.android.utils.pressHighlightDrawable
import org.mechdancer.dependency.manager.must
import splitties.dimensions.dp

/**
 * 参考常见中文输入法的表情面板：
 * ```
 * | ←      Emoji   颜文字             |   ← 工具栏位置（标签）
 * | 😀 😃 😄 😁 😆 😅 🤣 😂           |
 * | …… 网格，上下滑动 ……                |
 * | 🕘 | 黄脸 人物 动植物 食物 …  | ⌫ |   ← 分类栏，点分类跳到对应位置
 * ```
 * 所有分类连成一个可上下滑动的网格，滑动时底部分类跟着高亮。
 */
class EricExpressionWindow(private var tab: Tab = Tab.Emoji) :
    InputWindow.ExtendedInputWindow<EricExpressionWindow>() {

    enum class Tab(val label: String, val columns: Int) {
        Emoji("Emoji", 8),
        Kaomoji("颜文字", 3),
        Symbol("符号", 6)
    }

    private val theme by manager.theme()
    private val windowManager: InputWindowManager by manager.must()
    private val commonKeyActionListener: CommonKeyActionListener by manager.must()

    override val showTitle = false

    override fun enterAnimation(lastWindow: InputWindow) = null

    override fun exitAnimation(nextWindow: InputWindow) = null

    /* ---------- 数据 ---------- */

    /** 网格里的一项：分类起点记在 [sections] 里 */
    private var items: List<String> = emptyList()
    private var sections: List<Pair<String, Int>> = emptyList() // 分类名 to 起始下标

    private fun loadTab() {
        val cats = buildList {
            val recent = EricExpressionData.recent(tab)
            if (recent.isNotEmpty()) add(EricExpressionData.RECENT to recent)
            addAll(EricExpressionData.categories(tab))
        }
        val list = ArrayList<String>()
        val secs = ArrayList<Pair<String, Int>>()
        cats.forEach { (name, arr) ->
            secs.add(name to list.size)
            list.addAll(arr)
            // 每个分类补齐到整行，点分类跳过去时从新的一行开始
            while (list.size % tab.columns != 0) list.add("")
        }
        items = list
        sections = secs
    }

    private fun commit(text: String) {
        EricExpressionData.addRecent(tab, text)
        // v1.1：符号页记使用次数，「常用」页下次打开时按次数排
        if (tab == Tab.Symbol) EricExpressionData.addSymbolUse(text)
        commonKeyActionListener.listener.onKeyAction(KeyAction.CommitAction(text), KeyActionListener.Source.Keyboard)
    }

    /* ---------- 视图 ---------- */

    private lateinit var grid: RecyclerView
    private lateinit var gridLayout: GridLayoutManager
    private lateinit var categoryBar: LinearLayout
    private lateinit var categoryScroll: HorizontalScrollView
    private val tabViews = HashMap<Tab, TextView>()
    private var activeSection = -1

    private val dimColor get() = theme.candidateCommentColor

    @SuppressLint("NotifyDataSetChanged")
    private fun switchTab(t: Tab) {
        tab = t
        loadTab()
        tabViews.forEach { (k, v) -> styleTab(v, k == t) }
        gridLayout.spanCount = t.columns
        grid.adapter?.notifyDataSetChanged()
        renderCategories()
        // 有「最近」时默认跳过它，从第一个正式分类开始（和常见输入法一致：先看到全部表情）
        val start = if (sections.size > 1 && sections[0].first == EricExpressionData.RECENT) 1 else 0
        gridLayout.scrollToPositionWithOffset(sections.getOrNull(start)?.second ?: 0, 0)
        highlightSection(start)
    }

    private fun styleTab(v: TextView, active: Boolean) {
        v.setTextColor(if (active) theme.keyTextColor else dimColor)
        v.typeface = if (active) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        (v.tag as? View)?.visibility = if (active) View.VISIBLE else View.INVISIBLE
    }

    private fun renderCategories() {
        categoryBar.removeAllViews()
        sections.forEachIndexed { i, (name, _) ->
            val view: View = if (name == EricExpressionData.RECENT) {
                ImageView(context).apply {
                    setImageResource(R.drawable.ic_eric_recent)
                    setColorFilter(theme.altKeyTextColor)
                    scaleType = ImageView.ScaleType.CENTER
                }
            } else {
                TextView(context).apply {
                    text = name
                    gravity = Gravity.CENTER
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
                    setTextColor(theme.keyTextColor)
                    setPadding(context.dp(14), 0, context.dp(14), 0)
                }
            }
            view.setOnClickListener {
                InputFeedbacks.hapticFeedback(it)
                gridLayout.scrollToPositionWithOffset(sections[i].second, 0)
                highlightSection(i)
            }
            val w = if (view is ImageView) context.dp(48) else ViewGroup.LayoutParams.WRAP_CONTENT
            categoryBar.addView(view, LinearLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        activeSection = -1
    }

    private fun highlightSection(index: Int) {
        if (index == activeSection) return
        activeSection = index
        for (i in 0 until categoryBar.childCount) {
            val v = categoryBar.getChildAt(i)
            v.background = if (i == index) GradientDrawable().apply {
                setColor(theme.keyPressHighlightColor)
                cornerRadius = context.dp(8f)
            } else null
        }
        categoryBar.getChildAt(index)?.let { v ->
            categoryScroll.post {
                val target = v.left - (categoryScroll.width - v.width) / 2
                categoryScroll.smoothScrollTo(target.coerceAtLeast(0), 0)
            }
        }
    }

    private fun sectionOf(position: Int): Int =
        sections.indexOfLast { it.second <= position }.coerceAtLeast(0)

    private inner class Holder(val text: TextView) : RecyclerView.ViewHolder(text)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = items.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val tv = TextView(parent.context).apply {
                gravity = Gravity.CENTER
                setTextColor(theme.keyTextColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                background = pressHighlightDrawable(theme.keyPressHighlightColor)
                isHapticFeedbackEnabled = false
            }
            return Holder(tv).apply {
                tv.setOnClickListener {
                    val pos = bindingAdapterPosition
                    if (pos == RecyclerView.NO_POSITION || items[pos].isEmpty()) return@setOnClickListener
                    InputFeedbacks.hapticFeedback(it)
                    InputFeedbacks.soundEffect(InputFeedbacks.SoundEffect.Standard)
                    commit(items[pos])
                }
            }
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            holder.text.apply {
                text = items[position]
                isClickable = items[position].isNotEmpty()
                val (size, height) = when (tab) {
                    Tab.Emoji -> 27f to 50
                    Tab.Kaomoji -> 15f to 54
                    Tab.Symbol -> 20f to 50
                }
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
                layoutParams = RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(height))
            }
        }
    }

    /** 颜文字网格的分隔线（参考图里的格子线） */
    private inner class GridLines : RecyclerView.ItemDecoration() {
        private val paint = Paint().apply {
            color = theme.dividerColor
            strokeWidth = 1f
        }

        override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
            if (tab == Tab.Emoji) return
            for (i in 0 until parent.childCount) {
                val v = parent.getChildAt(i)
                c.drawLine(v.left.toFloat(), v.bottom.toFloat(), v.right.toFloat(), v.bottom.toFloat(), paint)
                c.drawLine(v.right.toFloat(), v.top.toFloat(), v.right.toFloat(), v.bottom.toFloat(), paint)
            }
        }
    }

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

    override fun onCreateView(): View {
        loadTab()
        gridLayout = GridLayoutManager(context, tab.columns)
        grid = RecyclerView(context).apply {
            layoutManager = gridLayout
            adapter = Adapter()
            overScrollMode = View.OVER_SCROLL_NEVER
            setPadding(context.dp(4), context.dp(2), context.dp(4), context.dp(2))
            clipToPadding = false
            addItemDecoration(GridLines())
            addOnScrollListener(object : RecyclerView.OnScrollListener() {
                override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                    if (dy == 0) return
                    highlightSection(sectionOf(gridLayout.findFirstVisibleItemPosition()))
                }
            })
        }
        categoryBar = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
        categoryScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(categoryBar, ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val backspace = iconButton(R.drawable.ic_eric_backspace) {
            commonKeyActionListener.listener.onKeyAction(
                KeyAction.SymAction(KeySym(FcitxKeyMapping.FcitxKey_BackSpace)), KeyActionListener.Source.Keyboard
            )
        }.apply {
            repeatEnabled = true
            onRepeatListener = {
                commonKeyActionListener.listener.onKeyAction(
                    KeyAction.SymAction(KeySym(FcitxKeyMapping.FcitxKey_BackSpace)), KeyActionListener.Source.Keyboard
                )
            }
        }
        val bottom = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(theme.barColor)
            val pad = context.dp(4)
            setPadding(pad, pad, pad, pad)
            addView(categoryScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
            addView(View(context).apply { setBackgroundColor(theme.dividerColor) },
                LinearLayout.LayoutParams(context.dp(1), ViewGroup.LayoutParams.MATCH_PARENT).apply {
                    topMargin = context.dp(6); bottomMargin = context.dp(6)
                })
            addView(backspace, LinearLayout.LayoutParams(context.dp(56), ViewGroup.LayoutParams.MATCH_PARENT))
        }
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(theme.backgroundColor)
            addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
            addView(View(context).apply { setBackgroundColor(theme.dividerColor) },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1))
            addView(bottom, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(46)))
        }
        renderCategories()
        return root
    }

    /** 工具栏位置：返回箭头 + 标签 */
    override fun onCreateBarExtension(): View {
        val bar = FrameLayout(context)
        val back = iconButton(R.drawable.ic_eric_back) {
            windowManager.attachWindow(KeyboardWindow)
        }
        bar.addView(back, FrameLayout.LayoutParams(context.dp(48), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.START))
        val tabs = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        Tab.entries.forEach { t ->
            val indicator = View(context).apply {
                background = GradientDrawable().apply {
                    setColor(theme.genericActiveBackgroundColor)
                    cornerRadius = context.dp(2f)
                }
            }
            val label = TextView(context).apply {
                text = t.label
                gravity = Gravity.CENTER
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17f)
                tag = indicator
            }
            val cell = FrameLayout(context).apply {
                setPadding(context.dp(16), 0, context.dp(16), 0)
                addView(label, FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
                ))
                addView(indicator, FrameLayout.LayoutParams(context.dp(20), context.dp(3),
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = context.dp(2) })
                setOnClickListener {
                    InputFeedbacks.hapticFeedback(it)
                    if (tab != t) switchTab(t)
                }
            }
            tabViews[t] = label
            styleTab(label, t == tab)
            tabs.addView(cell, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
        }
        bar.addView(tabs, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER
        ))
        return bar
    }

    override fun onAttached() {
        switchTab(tab)
    }

    override fun onDetached() {}

}
