/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v1.0：展开候选的「单字」模式：只列出单个字的候选
 */
package org.fcitx.fcitx5.android.input.candidates.expanded

import androidx.paging.PagingSource
import androidx.paging.PagingState
import org.fcitx.fcitx5.android.core.CandidateWord
import org.fcitx.fcitx5.android.daemon.FcitxConnection
import java.util.IdentityHashMap

/**
 * 从 fcitx 按页取候选，只留下单个字（一个码位）的。
 * 选候选要用它在完整列表里的序号，所以把「候选对象 → 原序号」记在 [indexOf] 里
 * （每个 CandidateWord 都是新建的对象，按对象本身查，不按内容）。
 */
class EricCharOnlyPagingSource(
    private val fcitx: FcitxConnection,
    private val total: Int,
    private val offset: Int,
    private val indexOf: IdentityHashMap<CandidateWord, Int>
) : PagingSource<Int, CandidateWord>() {

    private fun isSingleChar(c: CandidateWord): Boolean {
        val t = c.text.trim()
        return t.isNotEmpty() && t.codePointCount(0, t.length) == 1
    }

    override suspend fun load(params: LoadParams<Int>): LoadResult<Int, CandidateWord> {
        var start = params.key ?: offset
        val pageSize = params.loadSize
        val out = ArrayList<CandidateWord>()
        var end = false
        // 一页里可能一个单字都没有：多取几页，攒够一些再返回，避免分页停住
        var rounds = 0
        while (out.size < pageSize / 2 && rounds < 8) {
            val candidates = fcitx.runOnReady { getCandidates(start, pageSize) }
            candidates.forEachIndexed { i, c ->
                if (isSingleChar(c)) {
                    synchronized(indexOf) { indexOf[c] = start + i }
                    out += c
                }
            }
            start += candidates.size
            rounds++
            if (candidates.size < pageSize || (total > 0 && start >= total)) {
                end = true
                break
            }
        }
        return LoadResult.Page(out, null, if (end) null else start)
    }

    override fun getRefreshKey(state: PagingState<Int, CandidateWord>) = null
}
