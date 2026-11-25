/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.ui.main.modified

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Bundle
import android.view.View
import androidx.core.content.ContextCompat
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceCategory
import androidx.preference.PreferenceGroupAdapter
import androidx.recyclerview.widget.RecyclerView
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceFragmentCompat

abstract class MyPreferenceFragment : PreferenceFragmentCompat() {

    /**
     * Eric输入法 v0.3：设置页的每一组放进一张白色圆角卡片，组标题留在卡片外面（浅灰底上）。
     * 所有设置页都继承这个类，统一生效。
     */
    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        setDivider(null)
        listView.addItemDecoration(EricCardDecoration())
    }

    private class EricCardDecoration : RecyclerView.ItemDecoration() {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val rect = RectF()

        private fun isCard(parent: RecyclerView, child: View): Boolean {
            val pos = parent.getChildAdapterPosition(child)
            if (pos == RecyclerView.NO_POSITION) return false
            val adapter = parent.adapter as? PreferenceGroupAdapter ?: return false
            return adapter.getItem(pos) !is PreferenceCategory
        }

        override fun getItemOffsets(outRect: android.graphics.Rect, view: View, parent: RecyclerView, state: RecyclerView.State) {
            if (!isCard(parent, view)) return
            val m = (12 * parent.resources.displayMetrics.density).toInt()
            outRect.left = m
            outRect.right = m
        }

        override fun onDraw(c: Canvas, parent: RecyclerView, state: RecyclerView.State) {
            val d = parent.resources.displayMetrics.density
            paint.color = ContextCompat.getColor(parent.context, org.fcitx.fcitx5.android.R.color.eric_surface)
            var start: View? = null
            var last: View? = null
            fun flush() {
                val s = start ?: return
                val e = last ?: return
                rect.set(12 * d, s.top + s.translationY, parent.width - 12 * d, e.bottom + e.translationY)
                c.drawRoundRect(rect, 14 * d, 14 * d, paint)
                start = null
                last = null
            }
            for (i in 0 until parent.childCount) {
                val child = parent.getChildAt(i)
                if (isCard(parent, child)) {
                    if (start == null) start = child
                    last = child
                } else flush()
            }
            flush()
        }
    }
    @Suppress("DEPRECATION")
    override fun onDisplayPreferenceDialog(preference: Preference) {
        if (parentFragmentManager.findFragmentByTag(javaClass.name) != null) return
        val f = when (preference) {
            is EditTextPreference -> MyEditTextPreferenceDialogFragment.newInstance(preference.key)
            is ListPreference -> MyListPreferenceDialogFragment.newInstance(preference.key)
            else -> return super.onDisplayPreferenceDialog(preference)
        }
        f.setTargetFragment(this, 0)
        f.show(parentFragmentManager, javaClass.name)
    }
}