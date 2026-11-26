/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2025 Fcitx5 for Android Contributors
 */

package org.fcitx.fcitx5.android.input.candidates.expanded.window

import android.content.res.Configuration
import android.os.SystemClock
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.Gravity
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearSmoothScroller
import androidx.recyclerview.widget.RecyclerView
import org.fcitx.fcitx5.android.core.CandidateWord
import org.fcitx.fcitx5.android.core.FcitxEvent
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.input.candidates.CandidateViewHolder
import org.fcitx.fcitx5.android.input.candidates.expanded.EricCharOnlyPagingSource
import org.fcitx.fcitx5.android.input.candidates.expanded.EricSpanHelper
import org.fcitx.fcitx5.android.input.candidates.expanded.ExpandedCandidateLayout
import org.fcitx.fcitx5.android.input.candidates.expanded.GridPagingCandidateViewAdapter
import org.fcitx.fcitx5.android.input.keyboard.EricT9
import org.fcitx.fcitx5.android.input.keyboard.KeyboardWindow
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.mechdancer.dependency.manager.must
import splitties.dimensions.dp
import java.util.IdentityHashMap
import kotlin.math.ceil

/**
 * Eric输入法 v1.0：展开候选改成讯飞的样子（布局见 [ExpandedCandidateLayout]）：
 * - 候选是白色圆角卡片，一行 4 格，字多的按实际宽度占 2 格或 4 格，一行放不下下一个时把当前这个拉满
 * - 候选区固定 4 行，「︿」「﹀」整页翻
 * - 9 键时顶部是第一段数字的拼音条，点了换成这个拼音（和键盘左侧筛选栏一样）；右侧「单字」只看单个字
 */
class GridExpandedCandidateWindow :
    BaseExpandedCandidateWindow<GridExpandedCandidateWindow>() {

    private val ericWindowManager: InputWindowManager by manager.must()

    private val gridSpanCount by lazy {
        if (context.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) 4
        else AppPrefs.getInstance().keyboard.expandedCandidateGridSpanCountLandscape.getValue()
    }

    /** 打开面板时是不是 9 键（面板每次展开都会新建） */
    private val ericT9 = EricT9.active

    private lateinit var ericLayout: ExpandedCandidateLayout

    /** 每行高度、每格宽度：候选区布局好之后才知道 */
    private var rowHeight = 0
    private var cellWidth = 0

    private val textSizePx by lazy {
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, 20f, context.resources.displayMetrics)
    }

    /* ---------- 单字模式 ---------- */

    private var charOnly = false
    private val charIndex = IdentityHashMap<CandidateWord, Int>()

    override fun ericPagingSource(total: Int, offset: Int) =
        if (charOnly) EricCharOnlyPagingSource(fcitx, total, offset, charIndex)
        else super.ericPagingSource(total, offset)

    override fun ericOnCharToggle() {
        charOnly = !charOnly
        synchronized(charIndex) { charIndex.clear() }
        ericLayout.embeddedKeyboard.ericSetCharOnly(charOnly)
        ericLayout.resetPosition()
        ericRefreshCandidates()
    }

    /* ---------- 9 键拼音条 ---------- */

    private var ericApplyingAt = 0L

    override fun ericHoldOpen() = SystemClock.uptimeMillis() - ericApplyingAt < 1000

    private val keyboardWindow: KeyboardWindow?
        get() = ericWindowManager.getEssentialWindow(KeyboardWindow) as? KeyboardWindow

    private fun ericUpdatePinyin(panelPreedit: String) {
        if (!ericT9 || !::ericLayout.isInitialized) return
        val preedit = panelPreedit.ifEmpty { keyboardWindow?.ericCurrentPreedit.orEmpty() }
        val options = EricT9.column(preedit, keyboardWindow?.ericCurrentComments.orEmpty())?.items ?: emptyList()
        ericLayout.ericSetPinyin(options) { py ->
            ericApplyingAt = SystemClock.uptimeMillis()
            keyboardWindow?.ericApplyT9Pinyin(py, options)
        }
    }

    override fun onInputPanelUpdate(data: FcitxEvent.InputPanelEvent.Data) {
        super.onInputPanelUpdate(data)
        ericUpdatePinyin(data.preedit.strings.joinToString(""))
    }

    override fun onAttached() {
        super.onAttached()
        ericUpdatePinyin(fcitx.runImmediately { inputPanelCached }.preedit.strings.joinToString(""))
    }

    /* ---------- 卡片 ---------- */

    /** 把候选的 UI 改成卡片：背景是圆角白底，文字靠左 */
    private fun ericStyleCard(holder: CandidateViewHolder) {
        val root = holder.ui.root
        root.background = ericLayout.ericCardBackground()
        (root as? ViewGroup)?.getChildAt(0)?.let { text ->
            (text.layoutParams as? FrameLayout.LayoutParams)?.let { lp ->
                lp.gravity = Gravity.START or Gravity.CENTER_VERTICAL
                lp.marginStart = ericLayout.ericCardHMargin + context.dp(12)
                lp.marginEnd = ericLayout.ericCardHMargin + context.dp(8)
                text.layoutParams = lp
            }
        }
    }

    private fun fallbackRowHeight() = context.dp(52)

    /** 至少占几格：文字宽度 + 左右留白，除以每格宽度 */
    private fun minSpan(position: Int): Int {
        val em = adapter.measureWidth(position)
        val cw = cellWidth
        if (cw <= 0) return ceil(em / 1.5).toInt().coerceAtLeast(1)
        val need = em * textSizePx + ericLayout.ericCardHMargin * 2 + context.dp(20) + context.dp(6)
        return ceil(need / cw).toInt().coerceIn(1, gridSpanCount)
    }

    override val adapter by lazy {
        object : GridPagingCandidateViewAdapter(theme) {
            override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CandidateViewHolder {
                return super.onCreateViewHolder(parent, viewType).also { ericStyleCard(it) }
            }

            override fun onBindViewHolder(holder: CandidateViewHolder, position: Int) {
                val candidate = getItem(position) ?: CandidateWord.Empty
                // 单字模式下要用候选在完整列表里的序号
                val idx = if (charOnly) synchronized(charIndex) { charIndex[candidate] } ?: (position + offset)
                else position + offset
                holder.update(idx, candidate)
                holder.itemView.layoutParams?.let { lp ->
                    val h = if (rowHeight > 0) rowHeight else fallbackRowHeight()
                    if (lp.height != h) {
                        lp.height = h
                        holder.itemView.layoutParams = lp
                    }
                }
                bindCandidateUiViewHolder(holder)
            }

            override fun onViewRecycled(holder: CandidateViewHolder) {
                recycleCandidateViewHolder(holder)
                super.onViewRecycled(holder)
            }
        }
    }

    override val layoutManager by lazy {
        GridLayoutManager(context, gridSpanCount).apply {
            spanSizeLookup = EricSpanHelper(adapter, this) { minSpan(it) }
        }
    }

    override fun onCreateCandidateLayout(): ExpandedCandidateLayout =
        ExpandedCandidateLayout(context, theme, ericT9).apply {
            ericLayout = this
            recyclerView.apply {
                adapter = this@GridExpandedCandidateWindow.adapter
                layoutManager = this@GridExpandedCandidateWindow.layoutManager
                addOnScrollListener(object : RecyclerView.OnScrollListener() {
                    override fun onScrolled(recyclerView: RecyclerView, dx: Int, dy: Int) {
                        (recyclerView.layoutManager as GridLayoutManager).apply {
                            pageUpBtn.isEnabled = findFirstCompletelyVisibleItemPosition() > 0
                            pageDnBtn.isEnabled =
                                findLastCompletelyVisibleItemPosition() < itemCount - 1
                        }
                    }
                })
                // 候选区大小确定后：每行高 = 高度 / 4，每格宽 = 宽度 / 4，重新排一次
                addOnLayoutChangeListener { v, l, t, r, b, ol, ot, orr, ob ->
                    val w = r - l
                    val h = b - t
                    if (w == orr - ol && h == ob - ot && rowHeight > 0) return@addOnLayoutChangeListener
                    val newRow = h / ExpandedCandidateLayout.ERIC_ROWS
                    val newCell = (w - v.paddingLeft - v.paddingRight) / gridSpanCount
                    if (newRow == rowHeight && newCell == cellWidth) return@addOnLayoutChangeListener
                    rowHeight = newRow
                    cellWidth = newCell
                    v.post {
                        this@GridExpandedCandidateWindow.layoutManager.spanSizeLookup.invalidateSpanIndexCache()
                        @Suppress("NotifyDataSetChanged")
                        this@GridExpandedCandidateWindow.adapter.notifyDataSetChanged()
                    }
                }
            }
        }

    override fun prevPage() {
        layoutManager.apply {
            var prev = findFirstCompletelyVisibleItemPosition() - 1
            if (prev < 0) prev = 0
            startSmoothScroll(object : LinearSmoothScroller(context) {
                override fun getVerticalSnapPreference() = SNAP_TO_END
                override fun calculateSpeedPerPixel(dm: DisplayMetrics?) =
                    if (disableAnimation) Float.MIN_VALUE else super.calculateSpeedPerPixel(dm)
            }.apply { targetPosition = prev })
        }
    }

    override fun nextPage() {
        layoutManager.apply {
            var next = findLastCompletelyVisibleItemPosition() + 1
            if (next >= itemCount) next = itemCount - 1
            startSmoothScroll(object : LinearSmoothScroller(context) {
                override fun getVerticalSnapPreference() = SNAP_TO_START
                override fun calculateSpeedPerPixel(dm: DisplayMetrics?) =
                    if (disableAnimation) Float.MIN_VALUE else super.calculateSpeedPerPixel(dm)
            }.apply { targetPosition = next })
        }
    }
}
