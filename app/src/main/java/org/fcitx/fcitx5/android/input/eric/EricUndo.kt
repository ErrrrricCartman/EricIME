/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：批量删除后的撤销
 */
package org.fcitx.fcitx5.android.input.eric

import android.os.Handler
import android.os.Looper

/**
 * 删除键左滑选中一段文字、松手删除后，记下删掉的文字，工具栏位置显示「撤销删除」几秒钟，
 * 点一下把文字放回去。只存在内存里，换输入框或超时就丢掉。
 */
object EricUndo {

    const val VISIBLE_MS = 6000L

    @Volatile
    var deleted: String? = null
        private set

    private val handler = Handler(Looper.getMainLooper())
    private val listeners = org.fcitx.fcitx5.android.utils.WeakHashSet<() -> Unit>()

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners.add(l) }

    private fun notifyListeners() {
        val copy = synchronized(listeners) { listeners.toList() }
        handler.post { copy.forEach { it() } }
    }

    private val expire = Runnable { clear() }

    fun onBatchDeleted(text: CharSequence?) {
        val t = text?.toString()
        if (t.isNullOrEmpty()) return
        deleted = t
        handler.removeCallbacks(expire)
        handler.postDelayed(expire, VISIBLE_MS)
        notifyListeners()
    }

    fun clear() {
        if (deleted == null) return
        deleted = null
        handler.removeCallbacks(expire)
        notifyListeners()
    }
}
