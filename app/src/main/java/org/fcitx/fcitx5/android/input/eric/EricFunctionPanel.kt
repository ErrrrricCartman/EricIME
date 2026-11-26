/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v1.1：功能菜单（工具栏展开页）和「定制工具栏」
 */
package org.fcitx.fcitx5.android.input.eric

import android.annotation.SuppressLint
import android.content.res.ColorStateList
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.input.status.StatusAreaEntry
import splitties.dimensions.dp

/**
 * 普通状态：白色圆角卡片的网格，每行 4 个——不在常驻工具栏上的功能、「定制工具栏」、其他设置项。
 *
 * 定制状态（点「定制工具栏」进入，像安卓桌面）：
 * ```
 * | [⌨ ⊖] [🎤 ⊖] [译 ⊖] [✦ ⊖] [ ⊖] [ ]   |  ← 常驻工具栏，4–6 个，长按拖动排序，⊖ 移出
 * | 提示文字                                |
 * | [常用语] …                              |  ← 只列能放进常驻栏的功能：长按拖上去，或点一下加到最后
 * | ✎ 编辑管理          [恢复默认] [保存]   |
 * ```
 * 点「保存」才生效；不保存直接退出就丢弃改动。
 */
@SuppressLint("ViewConstructor")
class EricFunctionPanel(
    private val theme: Theme,
    context: android.content.Context,
    private val host: Host
) : FrameLayout(context) {

    interface Host {
        fun runTool(tool: EricToolbar.Tool)
        fun runEntry(view: View, entry: StatusAreaEntry)
    }

    private sealed class Item {
        class ToolItem(val tool: EricToolbar.Tool) : Item()
        class EntryItem(val entry: StatusAreaEntry) : Item()
        object Customize : Item()
    }

    var entries: Array<StatusAreaEntry> = emptyArray()
        set(value) {
            field = value
            if (!editing) render()
        }

    private var editing = false
    private var working = mutableListOf<EricToolbar.Tool>()

    private val content = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }

    init {
        setBackgroundColor(theme.backgroundColor)
        addView(content, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        render()
    }

    private fun toast(msg: String) = Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()

    /* ---------- 样式 ---------- */

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        cornerRadius = dp(radius).toFloat()
        setColor(color)
    }

    private fun cardBackground() = RippleDrawable(
        ColorStateList.valueOf(theme.keyPressHighlightColor),
        rounded(theme.keyBackgroundColor, 12),
        rounded(android.graphics.Color.WHITE, 12)
    )

    /** 网格里的一张卡片：图标在上、文字在下 */
    private fun card(icon: Int, label: String, active: Boolean = false): LinearLayout =
        LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = cardBackground()
            val tint = if (active) theme.genericActiveBackgroundColor else theme.keyTextColor
            if (icon != 0) {
                addView(ImageView(context).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(tint)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                }, LinearLayout.LayoutParams(dp(26), dp(26)))
            } else {
                addView(TextView(context).apply {
                    text = label.take(1)
                    setTextColor(tint)
                    setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20f)
                    setTypeface(typeface, Typeface.BOLD)
                    gravity = Gravity.CENTER
                }, LinearLayout.LayoutParams(dp(26), dp(26)))
            }
            addView(TextView(context).apply {
                text = label
                setTextColor(if (active) theme.genericActiveBackgroundColor else theme.altKeyTextColor)
                setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
                gravity = Gravity.CENTER
                isSingleLine = true
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8)
            })
        }

    private fun itemView(item: Item): LinearLayout = when (item) {
        is Item.ToolItem -> card(item.tool.icon, item.tool.label)
        is Item.EntryItem -> card(item.entry.icon, item.entry.label, item.entry.active)
        Item.Customize -> card(R.drawable.ic_baseline_tune_24, "定制工具栏")
    }

    /** 每行 4 个的网格 */
    private fun grid(views: List<View>): LinearLayout = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(6), dp(6), dp(6), dp(6))
        views.chunked(4).forEach { rowViews ->
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                rowViews.forEach { v ->
                    addView(v, LinearLayout.LayoutParams(0, dp(78), 1f).apply {
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    })
                }
                repeat(4 - rowViews.size) {
                    addView(View(context), LinearLayout.LayoutParams(0, dp(78), 1f).apply {
                        setMargins(dp(5), dp(5), dp(5), dp(5))
                    })
                }
            })
        }
    }

    private fun scroll(child: View) = ScrollView(context).apply {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        addView(child)
    }

    private fun feedback(v: View) {
        InputFeedbacks.hapticFeedback(v)
        InputFeedbacks.soundEffect(InputFeedbacks.SoundEffect.Standard)
    }

    /* ---------- 普通状态 ---------- */

    private fun render() {
        content.removeAllViews()
        if (editing) renderEditing() else renderNormal()
    }

    private fun renderNormal() {
        val resident = EricToolbar.load()
        val items = EricToolbar.Tool.entries.filter { it !in resident }.map { Item.ToolItem(it) } +
                Item.Customize + entries.map { Item.EntryItem(it) }
        val views = items.map { item ->
            itemView(item).apply {
                setOnClickListener { v ->
                    feedback(v)
                    when (item) {
                        is Item.ToolItem -> host.runTool(item.tool)
                        is Item.EntryItem -> host.runEntry(v, item.entry)
                        Item.Customize -> startEditing()
                    }
                }
            }
        }
        content.addView(scroll(grid(views)), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
    }

    /* ---------- 定制状态 ---------- */

    private fun startEditing() {
        editing = true
        working = EricToolbar.load().toMutableList()
        render()
    }

    private lateinit var residentRow: LinearLayout

    /** 拖动中常驻栏的预览（拖着的那个放在插入位置），null 表示没在拖或不在常驻栏上 */
    private var preview: List<EricToolbar.Tool>? = null

    private fun renderEditing() {
        residentRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(6), dp(6), dp(6), dp(2))
        }
        renderResident()
        content.addView(residentRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(66)))
        content.addView(TextView(context).apply {
            text = "长按拖动调整顺序，拖出或点 ⊖ 移出；长按下方功能拖上去，或点一下加到最后（${EricToolbar.MIN}–${EricToolbar.MAX} 个）"
            setTextColor(theme.candidateCommentColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 12f)
            setPadding(dp(14), dp(4), dp(14), dp(2))
        })
        val candidates = EricToolbar.Tool.entries.filter { it !in working }
        val views = candidates.map { tool ->
            itemView(Item.ToolItem(tool)).apply {
                setOnClickListener { v ->
                    feedback(v)
                    if (working.size >= EricToolbar.MAX) {
                        toast("常驻工具栏最多 ${EricToolbar.MAX} 个")
                    } else {
                        working.add(tool)
                        render()
                    }
                }
                setOnLongClickListener { v -> startDrag(tool, fromRow = false, source = v); true }
            }
        }
        val gridView = if (views.isEmpty()) TextView(context).apply {
            text = "所有功能都在常驻工具栏上了"
            setTextColor(theme.altKeyTextColor)
            gravity = Gravity.CENTER
            setPadding(0, dp(24), 0, dp(24))
        } else grid(views)
        content.addView(scroll(gridView), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        content.addView(bottomBar(), LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
    }

    private fun renderResident() {
        residentRow.removeAllViews()
        val list = preview ?: working
        for (i in 0 until EricToolbar.MAX) {
            val tool = list.getOrNull(i)
            val lp = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                setMargins(dp(4), 0, dp(4), 0)
            }
            if (tool == null) {
                // 空位：虚线框，表示还能放
                residentRow.addView(View(context).apply {
                    background = GradientDrawable().apply {
                        cornerRadius = dp(10).toFloat()
                        setStroke(dp(1), theme.dividerColor, dp(4).toFloat(), dp(3).toFloat())
                    }
                }, lp)
                continue
            }
            residentRow.addView(residentSlot(tool, dragging = drag?.tool == tool), lp)
        }
    }

    private fun residentSlot(tool: EricToolbar.Tool, dragging: Boolean): View = FrameLayout(context).apply {
        alpha = if (dragging) 0.35f else 1f
        addView(FrameLayout(context).apply {
            background = rounded(theme.keyBackgroundColor, 10)
            addView(ImageView(context).apply {
                setImageResource(tool.icon)
                imageTintList = ColorStateList.valueOf(theme.keyTextColor)
            }, LayoutParams(dp(24), dp(24), Gravity.CENTER))
            setOnLongClickListener { v -> startDrag(tool, fromRow = true, source = v); true }
            setOnClickListener { }
        }, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply {
            topMargin = dp(6); marginEnd = dp(6)
        })
        // 右上角的 ⊖
        addView(TextView(context).apply {
            text = "−"
            gravity = Gravity.CENTER
            setTextColor(android.graphics.Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13f)
            setTypeface(typeface, Typeface.BOLD)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(theme.candidateCommentColor)
            }
            setOnClickListener { v ->
                feedback(v)
                removeTool(tool)
            }
        }, LayoutParams(dp(18), dp(18), Gravity.TOP or Gravity.END))
    }

    private fun removeTool(tool: EricToolbar.Tool) {
        if (working.size <= EricToolbar.MIN) {
            toast("常驻工具栏至少保留 ${EricToolbar.MIN} 个")
            return
        }
        working.remove(tool)
        render()
    }

    private fun bottomBar(): View = LinearLayout(context).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setBackgroundColor(theme.barColor)
        setPadding(dp(14), 0, dp(10), 0)
        addView(ImageView(context).apply {
            setImageResource(R.drawable.ic_baseline_edit_24)
            imageTintList = ColorStateList.valueOf(theme.keyTextColor)
        }, LinearLayout.LayoutParams(dp(20), dp(20)))
        addView(TextView(context).apply {
            text = "编辑管理"
            setTextColor(theme.keyTextColor)
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16f)
        }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginStart = dp(8)
        })
        fun pill(label: String, primary: Boolean, onClick: () -> Unit) = TextView(context).apply {
            text = label
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15f)
            setTextColor(if (primary) theme.genericActiveForegroundColor else theme.keyTextColor)
            background = RippleDrawable(
                ColorStateList.valueOf(theme.keyPressHighlightColor),
                rounded(if (primary) theme.genericActiveBackgroundColor else theme.altKeyBackgroundColor, 20),
                null
            )
            setPadding(dp(20), 0, dp(20), 0)
            setOnClickListener { v -> feedback(v); onClick() }
        }
        addView(pill("恢复默认", false) {
            working = EricToolbar.DEFAULT.toMutableList()
            render()
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)))
        addView(pill("保存", true) {
            EricToolbar.save(working)
            editing = false
            render()
            toast("常驻工具栏已保存")
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(40)).apply {
            marginStart = dp(10)
        })
    }

    /* ---------- 拖动 ---------- */

    private class Drag(val tool: EricToolbar.Tool, val fromRow: Boolean, val ghost: View, val dx: Float, val dy: Float)

    private var drag: Drag? = null
    private var needCancel = false
    private var lastX = 0f
    private var lastY = 0f

    private fun startDrag(tool: EricToolbar.Tool, fromRow: Boolean, source: View) {
        InputFeedbacks.hapticFeedback(source, longPress = true)
        val r = rectInSelf(source)
        val ghost = FrameLayout(context).apply {
            background = rounded(theme.keyBackgroundColor, 10)
            elevation = dp(6).toFloat()
            addView(ImageView(context).apply {
                setImageResource(tool.icon)
                imageTintList = ColorStateList.valueOf(theme.genericActiveBackgroundColor)
            }, LayoutParams(dp(26), dp(26), Gravity.CENTER))
        }
        val w = minOf(r.width(), dp(64))
        val h = minOf(r.height(), dp(54))
        addView(ghost, LayoutParams(w, h))
        drag = Drag(tool, fromRow, ghost, w / 2f, h / 2f)
        needCancel = true
        moveGhost(lastX, lastY)
        updatePreview(lastX, lastY)
    }

    private fun rectInSelf(v: View): Rect {
        val a = IntArray(2)
        val b = IntArray(2)
        v.getLocationInWindow(a)
        getLocationInWindow(b)
        return Rect(a[0] - b[0], a[1] - b[1], a[0] - b[0] + v.width, a[1] - b[1] + v.height)
    }

    private fun moveGhost(x: Float, y: Float) {
        val d = drag ?: return
        d.ghost.translationX = x - d.dx
        d.ghost.translationY = y - d.dy
    }

    /** 手指在常驻栏上时，返回插入位置，否则 -1 */
    private fun insertIndex(x: Float, y: Float, count: Int): Int {
        val r = rectInSelf(residentRow)
        // 上下放宽一些，好拖
        if (y < r.top - dp(10) || y > r.bottom + dp(24)) return -1
        val slot = (r.width() - residentRow.paddingLeft - residentRow.paddingRight) / EricToolbar.MAX.toFloat()
        val i = ((x - r.left - residentRow.paddingLeft) / slot).toInt()
        return i.coerceIn(0, count)
    }

    private fun updatePreview(x: Float, y: Float) {
        val d = drag ?: return
        val base = working.filter { it != d.tool }
        val canInsert = d.fromRow || working.size < EricToolbar.MAX
        val idx = if (canInsert) insertIndex(x, y, base.size) else -1
        val next = if (idx < 0) null else base.toMutableList().apply { add(idx, d.tool) }
        if (next != preview) {
            preview = next
            renderResident()
        }
    }

    private fun endDrag() {
        val d = drag ?: return
        val result = preview
        removeView(d.ghost)
        drag = null
        preview = null
        when {
            result != null -> working = result.toMutableList()
            d.fromRow -> {
                // 拖出常驻栏：移出（少于下限时提示并放回去）
                removeTool(d.tool)
            }
            working.size >= EricToolbar.MAX && insertIndex(lastX, lastY, working.size) >= 0 ->
                toast("常驻工具栏最多 ${EricToolbar.MAX} 个")
        }
        render()
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastX = ev.x
        lastY = ev.y
        if (drag == null) return super.dispatchTouchEvent(ev)
        if (needCancel) {
            // 拖动开始后，按下去的那张卡片和外面的滚动都不再处理这次触摸
            needCancel = false
            val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
            super.dispatchTouchEvent(cancel)
            cancel.recycle()
        }
        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                moveGhost(ev.x, ev.y)
                updatePreview(ev.x, ev.y)
            }
            MotionEvent.ACTION_UP -> endDrag()
            MotionEvent.ACTION_CANCEL -> {
                drag?.let { removeView(it.ghost) }
                drag = null
                preview = null
                render()
            }
        }
        return true
    }
}
