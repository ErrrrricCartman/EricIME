/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v1.0：展开候选的格子分配（照搬 SpanHelper 的逻辑，每个候选占几格由外面算）
 */
package org.fcitx.fcitx5.android.input.candidates.expanded

import androidx.recyclerview.widget.GridLayoutManager
import kotlin.math.max
import kotlin.math.min

/**
 * 和 [SpanHelper] 一样一行一行地排：放不下下一个候选时，把当前这个拉宽填满这一行。
 * 区别是每个候选至少占几格由 [minSpan] 决定（按实际格子宽度和文字宽度算）。
 */
class EricSpanHelper(
    private val adapter: GridPagingCandidateViewAdapter,
    private val manager: GridLayoutManager,
    private val minSpan: (position: Int) -> Int
) : GridLayoutManager.SpanSizeLookup() {

    data class ItemLayout(val spanIndex: Int, val spanSize: Int, val groupIndex: Int)

    private val layout = ArrayList<ItemLayout>()

    private fun getMinSpanSize(position: Int) = min(max(1, minSpan(position)), manager.spanCount)

    override fun invalidateSpanIndexCache() {
        layout.clear()
        super.invalidateSpanIndexCache()
    }

    private fun layoutItem(position: Int): ItemLayout {
        if (layout.size > position) return layout[position]
        val spanCount = manager.spanCount
        var span = 0
        var group = 0
        layout.lastOrNull()?.also { last ->
            val lastSpan = last.spanIndex + last.spanSize
            if (lastSpan == spanCount) {
                group = last.groupIndex + 1
            } else {
                span = lastSpan
                group = last.groupIndex
            }
        }
        val itemCount = adapter.itemCount
        val batchEnd = min(spanCount * (position / spanCount + 1), itemCount).coerceAtLeast(position + 1)
        for (i in layout.size until batchEnd) {
            var size = getMinSpanSize(i)
            // 这一行剩下的格子不够放当前这个：换行
            if (span + size > spanCount) {
                span = 0
                group++
            }
            val nextSize = if (i + 1 < itemCount) getMinSpanSize(i + 1) else null
            // 还有空格子但放不下下一个：把当前这个拉宽填满
            if (nextSize != null && span + size + nextSize > spanCount) {
                size = spanCount - span
            }
            layout.add(ItemLayout(span, size, group))
            span += size
            if (span == spanCount) {
                span = 0
                group++
            }
        }
        return layout[position]
    }

    override fun getSpanIndex(position: Int, spanCount: Int): Int = layoutItem(position).spanIndex

    override fun getSpanGroupIndex(adapterPosition: Int, spanCount: Int): Int = layoutItem(adapterPosition).groupIndex

    override fun getSpanSize(position: Int): Int = layoutItem(position).spanSize
}
