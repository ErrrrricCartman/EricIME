/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.clipboard

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.view.View
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.input.keyboard.CustomGestureView
import splitties.dimensions.dp
import splitties.resources.drawable
import splitties.views.dsl.constraintlayout.below
import splitties.views.dsl.constraintlayout.bottomOfParent
import splitties.views.dsl.constraintlayout.topOfParent
import splitties.views.dsl.constraintlayout.centerVertically
import splitties.views.dsl.constraintlayout.constraintLayout
import splitties.views.dsl.constraintlayout.endOfParent
import splitties.views.dsl.constraintlayout.lParams
import splitties.views.dsl.core.Ui
import splitties.views.dsl.core.add
import splitties.views.dsl.core.imageView
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.textView
import splitties.views.dsl.core.wrapContent
import splitties.views.imageDrawable
import splitties.views.setPaddingDp

class ClipboardEntryUi(override val ctx: Context, private val theme: Theme, radius: Float) : Ui {

    val textView = textView {
        minLines = 1
        maxLines = 4
        textSize = 15f
        // Eric输入法 v0.3：卡片留白大一些，底部留出时间
        setPaddingDp(12, 10, 12, 2)
        ellipsize = TextUtils.TruncateAt.END
        setTextColor(theme.keyTextColor)
    }

    /** Eric输入法 v0.3：复制时间（刚刚、5 分钟前、昨天 14:20） */
    val timeView = textView {
        textSize = 11f
        setPaddingDp(12, 0, 12, 8)
        setTextColor(theme.candidateCommentColor)
    }

    val pin = imageView {
        imageDrawable = drawable(R.drawable.ic_baseline_push_pin_24)!!.apply {
            // Eric输入法 v0.3：置顶标记用强调色，一眼能看出来
            setTint(theme.genericActiveBackgroundColor)
        }
    }

    val layout = constraintLayout {
        add(textView, lParams(matchParent, wrapContent) {
            topOfParent()
        })
        add(timeView, lParams(matchParent, wrapContent) {
            below(textView)
            bottomOfParent()
        })
        add(pin, lParams(dp(14), dp(14)) {
            bottomOfParent(dp(8))
            endOfParent(dp(10))
        })
    }

    override val root = CustomGestureView(ctx).apply {
        isClickable = true
        minimumHeight = dp(30)
        foreground = RippleDrawable(
            ColorStateList.valueOf(theme.keyPressHighlightColor), null,
            GradientDrawable().apply {
                cornerRadius = radius
                setColor(Color.WHITE)
            }
        )
        background = GradientDrawable().apply {
            cornerRadius = radius
            setColor(theme.clipboardEntryColor)
        }
        add(layout, lParams(matchParent, matchParent))
    }

    fun setEntry(text: String, pinned: Boolean, timestamp: Long = -1L) {
        textView.text = text
        pin.visibility = if (pinned) View.VISIBLE else View.GONE
        timeView.text = if (timestamp > 0) ericRelativeTime(timestamp) else ""
    }

    private fun ericRelativeTime(t: Long): String {
        val diff = System.currentTimeMillis() - t
        val min = diff / 60_000L
        val cal = java.util.Calendar.getInstance()
        val today = cal.apply { timeInMillis = System.currentTimeMillis() }.get(java.util.Calendar.DAY_OF_YEAR)
        val day = java.util.Calendar.getInstance().apply { timeInMillis = t }
        val hm = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))
        return when {
            min < 1 -> "刚刚"
            min < 60 -> "${min} 分钟前"
            day.get(java.util.Calendar.DAY_OF_YEAR) == today && diff < 86_400_000L -> "今天 $hm"
            diff < 2 * 86_400_000L -> "昨天 $hm"
            else -> java.text.SimpleDateFormat("M月d日 HH:mm", java.util.Locale.getDefault()).format(java.util.Date(t))
        }
    }
}