/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2024-2026 Fcitx5 for Android Contributors
 */

package org.fcitx.fcitx5.android.input.candidates

import androidx.recyclerview.widget.RecyclerView
import org.fcitx.fcitx5.android.core.CandidateWord

class CandidateViewHolder(val ui: CandidateItemUi) : RecyclerView.ViewHolder(ui.root) {
    var idx = -1
        private set

    var candidate: CandidateWord = CandidateWord.Empty
        private set

    fun update(newIndex: Int, newCandidate: CandidateWord) {
        // Eric输入法 v0.3：第一个候选（空格上屏的那个）用强调色
        val highlight = newIndex == 0
        if (candidate != newCandidate || (idx == 0) != highlight) {
            candidate = newCandidate
            idx = newIndex
            ui.updateCandidate(newCandidate, highlight)
        }
        idx = newIndex
    }

    fun clear() {
        update(-1, CandidateWord.Empty)
    }
}
