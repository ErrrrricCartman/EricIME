/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2025 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.bar

import android.graphics.Color
import android.os.Build
import android.util.Size
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InlineSuggestion
import android.view.inputmethod.InlineSuggestionsResponse
import android.view.inputmethod.InputMethodSubtype
import android.widget.FrameLayout
import android.widget.ViewAnimator
import android.widget.inline.InlineContentView
import androidx.annotation.Keep
import androidx.annotation.RequiresApi
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.CapabilityFlag
import org.fcitx.fcitx5.android.core.CapabilityFlags
import org.fcitx.fcitx5.android.core.FcitxEvent.CandidateListEvent
import org.fcitx.fcitx5.android.data.clipboard.ClipboardManager
import org.fcitx.fcitx5.android.data.clipboard.db.ClipboardEntry
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreference
import org.fcitx.fcitx5.android.data.theme.ThemeManager
import org.fcitx.fcitx5.android.input.bar.ExpandButtonStateMachine.State.ClickToAttachWindow
import org.fcitx.fcitx5.android.input.bar.ExpandButtonStateMachine.State.ClickToDetachWindow
import org.fcitx.fcitx5.android.input.bar.ExpandButtonStateMachine.State.Hidden
import org.fcitx.fcitx5.android.input.bar.KawaiiBarStateMachine.BooleanKey.CandidateEmpty
import org.fcitx.fcitx5.android.input.bar.KawaiiBarStateMachine.BooleanKey.PreeditEmpty
import org.fcitx.fcitx5.android.input.bar.KawaiiBarStateMachine.TransitionEvent.CandidatesUpdated
import org.fcitx.fcitx5.android.input.bar.KawaiiBarStateMachine.TransitionEvent.ExtendedWindowAttached
import org.fcitx.fcitx5.android.input.bar.KawaiiBarStateMachine.TransitionEvent.PreeditUpdated
import org.fcitx.fcitx5.android.input.bar.KawaiiBarStateMachine.TransitionEvent.WindowDetached
import org.fcitx.fcitx5.android.input.bar.ui.CandidateUi
import org.fcitx.fcitx5.android.input.bar.ui.IdleUi
import org.fcitx.fcitx5.android.input.bar.ui.TitleUi
import org.fcitx.fcitx5.android.input.bar.ui.ToolButton
import org.fcitx.fcitx5.android.input.broadcast.InputBroadcastReceiver
import org.fcitx.fcitx5.android.input.candidates.expanded.ExpandedCandidateStyle
import org.fcitx.fcitx5.android.input.candidates.expanded.window.FlexboxExpandedCandidateWindow
import org.fcitx.fcitx5.android.input.candidates.expanded.window.GridExpandedCandidateWindow
import org.fcitx.fcitx5.android.input.candidates.horizontal.HorizontalCandidateComponent
import org.fcitx.fcitx5.android.input.clipboard.ClipboardWindow
import org.fcitx.fcitx5.android.input.dependency.UniqueViewComponent
import org.fcitx.fcitx5.android.input.dependency.context
import org.fcitx.fcitx5.android.input.dependency.inputMethodService
import org.fcitx.fcitx5.android.input.dependency.theme
import org.fcitx.fcitx5.android.input.editing.TextEditingWindow
import org.fcitx.fcitx5.android.input.keyboard.CommonKeyActionListener
import org.fcitx.fcitx5.android.input.keyboard.CustomGestureView
import org.fcitx.fcitx5.android.input.keyboard.KeyboardWindow
import org.fcitx.fcitx5.android.input.picker.PickerWindow
import org.fcitx.fcitx5.android.input.popup.PopupComponent
import org.fcitx.fcitx5.android.input.status.StatusAreaWindow
import org.fcitx.fcitx5.android.input.wm.InputWindow
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.fcitx.fcitx5.android.utils.AppUtil
import org.fcitx.fcitx5.android.utils.InputMethodUtil
import org.mechdancer.dependency.DynamicScope
import org.mechdancer.dependency.manager.must
import splitties.bitflags.hasFlag
import splitties.dimensions.dp
import splitties.views.backgroundColor
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import java.util.concurrent.Executor
import kotlin.coroutines.resume
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.min

class KawaiiBarComponent : UniqueViewComponent<KawaiiBarComponent, FrameLayout>(),
    InputBroadcastReceiver {

    private val context by manager.context()
    private val theme by manager.theme()
    private val service by manager.inputMethodService()
    private val windowManager: InputWindowManager by manager.must()
    private val horizontalCandidate: HorizontalCandidateComponent by manager.must()
    private val commonKeyActionListener: CommonKeyActionListener by manager.must()
    private val popup: PopupComponent by manager.must()

    private val prefs = AppPrefs.getInstance()

    private val clipboardSuggestion = prefs.clipboard.clipboardSuggestion
    private val clipboardItemTimeout = prefs.clipboard.clipboardItemTimeout
    private val clipboardMaskSensitive by prefs.clipboard.clipboardMaskSensitive
    private val expandedCandidateStyle by prefs.keyboard.expandedCandidateStyle
    private val expandToolbarByDefault by prefs.keyboard.expandToolbarByDefault
    private val toolbarNumRowOnPassword by prefs.keyboard.toolbarNumRowOnPassword
    private val showVoiceInputButton by prefs.keyboard.showVoiceInputButton
    private val preferredVoiceInput by prefs.keyboard.preferredVoiceInput

    private var clipboardTimeoutJob: Job? = null

    private var isClipboardFresh: Boolean = false
    private var isInlineSuggestionPresent: Boolean = false
    private var isCapabilityFlagsPassword: Boolean = false
    private var isKeyboardLayoutNumber: Boolean = false
    private var isToolbarManuallyToggled: Boolean = false

    private enum class NumberRowState { Auto, ForceShow, ForceHide }

    private var numberRowState = NumberRowState.Auto

    @Keep
    private val onClipboardUpdateListener =
        ClipboardManager.OnClipboardUpdateListener {
            if (!clipboardSuggestion.getValue()) return@OnClipboardUpdateListener
            service.lifecycleScope.launch {
                if (it.text.isEmpty()) {
                    isClipboardFresh = false
                } else {
                    if (ericOtpCode != null || ericUndoText != null) ericClipboardText = if (it.sensitive && clipboardMaskSensitive) {
                        ClipboardEntry.BULLET.repeat(min(42, it.text.length))
                    } else {
                        it.text.take(42)
                    } else idleUi.clipboardUi.text.text = if (it.sensitive && clipboardMaskSensitive) {
                        ClipboardEntry.BULLET.repeat(min(42, it.text.length))
                    } else {
                        // Eric输入法 v1.0：识别验证码、快递单号、手机号等，前面加标签
                        org.fcitx.fcitx5.android.data.eric.EricClipKind.decorate(it.text, it.text.take(42))
                    }
                    isClipboardFresh = true
                    launchClipboardTimeoutJob()
                }
                evalIdleUiState()
            }
        }

    @Keep
    private val onClipboardSuggestionUpdateListener =
        ManagedPreference.OnChangeListener<Boolean> { _, it ->
            if (!it) {
                isClipboardFresh = false
                evalIdleUiState()
                clipboardTimeoutJob?.cancel()
                clipboardTimeoutJob = null
            }
        }

    @Keep
    private val onClipboardTimeoutUpdateListener =
        ManagedPreference.OnChangeListener<Int> { _, _ ->
            // renew timeout when clipboard suggestion is present（Eric输入法 v1.1：建议行单独一行）
            if (isClipboardFresh) launchClipboardTimeoutJob()
        }

    private fun launchClipboardTimeoutJob() {
        clipboardTimeoutJob?.cancel()
        val timeout = clipboardItemTimeout.getValue() * 1000L
        // never transition to ClipboardTimedOut state when timeout < 0
        if (timeout < 0L) return
        clipboardTimeoutJob = service.lifecycleScope.launch {
            delay(timeout)
            isClipboardFresh = false
            clipboardTimeoutJob = null
            // Eric输入法 v1.1：建议行是单独一行，超时要收起来
            evalIdleUiState()
        }
    }

    /* ========== Eric输入法 v1.0：无痕模式时 logo 换成「隐私」图标 ========== */

    private var ericAppPrivate = false

    private fun ericUpdatePrivate() {
        idleUi.privateMode(ericAppPrivate || org.fcitx.fcitx5.android.data.eric.EricTools.incognito)
    }

    @Keep
    private val ericAiPrefsListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "incognito") ericUpdatePrivate()
    }

    /* ========== Eric输入法 v0.3：验证码一键填 ========== */

    private var ericOtpCode: org.fcitx.fcitx5.android.data.eric.EricOtp.Code? = null

    /** 记下剪贴板建议条原来的文字，验证码用完后恢复 */
    private var ericClipboardText: CharSequence = ""

    @Keep
    private val ericOtpListener: () -> Unit = { ericRefreshOtp() }

    /** 批量删除后可以撤销的文字（见 EricUndo） */
    private var ericUndoText: String? = null

    @Keep
    private val ericUndoListener: () -> Unit = { ericRefreshOtp() }

    /** 剪贴板建议条的位置依次显示：验证码 > 撤销删除 > 剪贴板 */
    private fun ericRefreshOtp() {
        val code = org.fcitx.fcitx5.android.data.eric.EricOtp.current()
        val undo = org.fcitx.fcitx5.android.input.eric.EricUndo.deleted
        if (code == ericOtpCode && undo == ericUndoText) return
        val wasChip = ericOtpCode != null || ericUndoText != null
        if (!wasChip && (code != null || undo != null)) ericClipboardText = idleUi.clipboardUi.text.text
        ericOtpCode = code
        ericUndoText = undo
        when {
            code != null -> {
                idleUi.clipboardUi.text.text = context.getString(R.string.eric_otp_suggestion, code.code)
                idleUi.clipboardUi.ericSetIcon(R.drawable.ic_eric_sms)
            }
            undo != null -> {
                idleUi.clipboardUi.text.text = context.getString(R.string.eric_undo_delete)
                idleUi.clipboardUi.ericSetIcon(R.drawable.ic_baseline_undo_24)
            }
            else -> {
                idleUi.clipboardUi.text.text = ericClipboardText
                idleUi.clipboardUi.ericSetIcon(R.drawable.ic_clipboard)
            }
        }
        evalIdleUiState()
    }

    private fun evalIdleUiState(fromUser: Boolean = false) {
        val newState = when {
            numberRowState == NumberRowState.ForceShow -> IdleUi.State.NumberRow
            // Eric输入法 v1.1：剪贴板 / 验证码 / 撤销删除不再占用工具栏，改在工具栏上方单独一行（见 ericSuggestionRow）
            isInlineSuggestionPresent -> IdleUi.State.InlineSuggestion
            isCapabilityFlagsPassword && !isKeyboardLayoutNumber && numberRowState != NumberRowState.ForceHide -> IdleUi.State.NumberRow
            /**
             * state matrix:
             *                               expandToolbarByDefault
             *                          |   \   |    true |   false
             * isToolbarManuallyToggled |  true |   Empty | Toolbar
             *                          | false | Toolbar |   Empty
             */
            // Eric输入法：工具栏常驻，不再有「收起工具栏」的空白状态
            else -> IdleUi.State.Toolbar
        }
        ericUpdateSuggestionRow()
        if (newState == idleUi.currentState) return
        idleUi.updateState(newState, fromUser)
    }

    /**
     * Eric输入法 v1.1：功能菜单里点了不在常驻工具栏上的功能，效果和点工具栏按钮一样。
     * 语音是按住说话的按钮，这里按「点一下开始、再点一下发送」处理。
     */
    fun ericRunTool(tool: org.fcitx.fcitx5.android.input.eric.EricToolbar.Tool) {
        when (tool) {
            org.fcitx.fcitx5.android.input.eric.EricToolbar.Tool.Voice -> {
                windowManager.attachWindow(KeyboardWindow)
                org.fcitx.fcitx5.android.input.eric.EricVoice.onPress(
                    org.fcitx.fcitx5.android.input.eric.EricVoice.Target.App
                )
                org.fcitx.fcitx5.android.input.eric.EricVoice.onRelease()
            }
            org.fcitx.fcitx5.android.input.eric.EricToolbar.Tool.Translate -> {
                windowManager.attachWindow(KeyboardWindow)
                org.fcitx.fcitx5.android.input.eric.EricTranslate.toggle()
            }
            else -> idleUi.buttonsUi.buttonFor(tool).performClick()
        }
    }

    /* ========== Eric输入法 v1.1：剪贴板建议单独一行，叠在工具栏上方 ========== */

    private val ericRowIcon by lazy {
        android.widget.ImageView(context).apply {
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
        }
    }

    private val ericRowText by lazy {
        android.widget.TextView(context).apply {
            isSingleLine = true
            ellipsize = android.text.TextUtils.TruncateAt.END
            setTextColor(theme.keyTextColor)
            textSize = 15f
            gravity = android.view.Gravity.CENTER_VERTICAL
        }
    }

    /** 工具栏上方的建议行：点文字粘贴 / 填验证码 / 撤销删除，点 ✕ 收起（同一条复制内容不会再弹出） */
    val ericSuggestionRow: View by lazy {
        val row = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(theme.barColor)
            visibility = View.GONE
        }
        val body = android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            background = android.graphics.drawable.InsetDrawable(
                android.graphics.drawable.GradientDrawable().apply {
                    cornerRadius = context.dp(10f)
                    setColor(theme.keyBackgroundColor)
                }, context.dp(8), context.dp(4), 0, context.dp(4)
            )
            setPadding(context.dp(8 + 12), 0, context.dp(12), 0)
            addView(ericRowIcon, android.widget.LinearLayout.LayoutParams(context.dp(18), context.dp(18)))
            addView(ericRowText, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f).apply {
                marginStart = context.dp(8)
            })
            setOnClickListener {
                org.fcitx.fcitx5.android.data.InputFeedbacks.hapticFeedback(it)
                idleUi.clipboardUi.suggestionView.performClick()
            }
            setOnLongClickListener {
                idleUi.clipboardUi.suggestionView.performLongClick()
            }
        }
        val close = android.widget.ImageView(context).apply {
            setImageResource(R.drawable.ic_eric_close)
            imageTintList = android.content.res.ColorStateList.valueOf(theme.altKeyTextColor)
            scaleType = android.widget.ImageView.ScaleType.CENTER_INSIDE
            setPadding(context.dp(10), context.dp(10), context.dp(10), context.dp(10))
            background = org.fcitx.fcitx5.android.utils.rippleDrawable(theme.keyPressHighlightColor)
            contentDescription = context.getString(android.R.string.cancel)
            setOnClickListener {
                org.fcitx.fcitx5.android.data.InputFeedbacks.hapticFeedback(it)
                ericDismissSuggestion()
            }
        }
        row.addView(body, android.widget.LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        row.addView(close, android.widget.LinearLayout.LayoutParams(context.dp(44), ViewGroup.LayoutParams.MATCH_PARENT))
        row
    }

    /** 建议行的高度（dp） */
    private val ericRowHeight = 44

    private fun ericUpdateSuggestionRow() {
        val show = ericOtpCode != null || ericUndoText != null || isClipboardFresh
        val row = ericSuggestionRow
        if (show) {
            ericRowText.text = idleUi.clipboardUi.text.text
            ericRowIcon.setImageResource(
                when {
                    ericOtpCode != null -> R.drawable.ic_eric_sms
                    ericUndoText != null -> R.drawable.ic_baseline_undo_24
                    else -> R.drawable.ic_clipboard
                }
            )
            ericRowIcon.imageTintList = android.content.res.ColorStateList.valueOf(theme.altKeyTextColor)
        }
        val v = if (show) View.VISIBLE else View.GONE
        if (row.visibility != v) {
            row.visibility = v
            row.layoutParams?.let {
                it.height = if (show) context.dp(ericRowHeight) else 0
                row.layoutParams = it
            }
        }
    }

    /** 点 ✕：验证码标记为用过，撤销删除清掉，剪贴板这条不再显示 */
    private fun ericDismissSuggestion() {
        when {
            ericOtpCode != null -> org.fcitx.fcitx5.android.data.eric.EricOtp.markUsed()
            ericUndoText != null -> org.fcitx.fcitx5.android.input.eric.EricUndo.clear()
            else -> {
                clipboardTimeoutJob?.cancel()
                clipboardTimeoutJob = null
                isClipboardFresh = false
                evalIdleUiState()
            }
        }
    }

    private val hideKeyboardCallback = View.OnClickListener {
        service.requestHideSelf(0)
    }

    private val swipeDownExpandCallback = CustomGestureView.OnGestureListener { _, e ->
        if (e.type == CustomGestureView.GestureType.Up && e.totalY > 0) {
            service.requestHideSelf(0)
            true
        } else false
    }

    // Combined gesture: determine primary direction by comparing totalX and totalY.
    // - If horizontal is dominant and left, show number row (when allowed).
    // - If vertical is dominant and down, hide keyboard.
    private val swipeHideKeyboardCallback = CustomGestureView.OnGestureListener { v, e ->
        require(v is ToolButton)
        val numberRowAvailable = isCapabilityFlagsPassword && !isKeyboardLayoutNumber
        if (numberRowAvailable) {
            val dir = if (context.resources.configuration.layoutDirection == View.LAYOUT_DIRECTION_LTR) 1 else -1
            // `e.x` and `e.y` are relative to the view's top-left corner
            val centerX = e.x - v.width / 2f
            val centerY = e.y - v.height / 2f

            val distance = hypot(centerX, centerY)
            // the button is ↓, so apply -90 degrees offset
            var angle = atan2(-centerX, centerY) * (180f / PI.toFloat())

            when (e.type) {
                CustomGestureView.GestureType.Move -> {
                    angle = if (angle in -45f..45f) {
                        angle.coerceIn(-10f, 10f)
                    } else abs(angle).coerceIn(90f - 10f, 90f + 10f) * dir
                    v.iconRotation = angle
                }
                CustomGestureView.GestureType.Up -> {
                    val handled = when (angle) {
                        in -45f..45f if distance > v.swipeThresholdX -> {
                            service.requestHideSelf(0)
                            true
                        }
                        !in -45f..45f if distance > v.swipeThresholdY -> {
                            v.iconRotation = 90f * dir
                            numberRowState = NumberRowState.ForceShow
                            evalIdleUiState(fromUser = true)
                            true
                        }
                        else -> false
                    }
                    v.iconRotation = 0f
                    return@OnGestureListener handled
                }
                else -> {}
            }
        }

        if (e.type == CustomGestureView.GestureType.Up && abs(e.totalY) > abs(e.totalX) && e.totalY > 0) {
            service.requestHideSelf(0)
            true
        } else false
    }

    private var voiceInputSubtype: Pair<String, InputMethodSubtype>? = null

    private val switchToVoiceInputCallback = View.OnClickListener {
        val (id, subtype) = voiceInputSubtype ?: return@OnClickListener
        InputMethodUtil.switchInputMethod(service, id, subtype)
    }

    private val idleUi: IdleUi by lazy {
        IdleUi(context, theme, popup, commonKeyActionListener).apply {
            // Eric输入法：logo 打开功能菜单（剪贴板、主题、输入法选项等）
            menuButton.setOnClickListener {
                windowManager.attachWindow(StatusAreaWindow())
            }
            hideKeyboardButton.apply {
                setOnClickListener(hideKeyboardCallback)
                swipeEnabled = true
                swipeThresholdY = dp(HEIGHT.toFloat())
                swipeThresholdX = swipeThresholdY
                onGestureListener = swipeHideKeyboardCallback
            }
            buttonsUi.apply {
                layoutButton.setOnClickListener {
                    windowManager.attachWindow(KeyboardWindow)
                    (windowManager.getEssentialWindow(KeyboardWindow) as? KeyboardWindow)
                        ?.ericToggleChineseLayout()
                }
                // v0.4：Eric 自己的语音输入。按住说话松手发送；或点一下开始、再点一下发送。
                voiceButton.setOnTouchListener { v, e ->
                    when (e.actionMasked) {
                        android.view.MotionEvent.ACTION_DOWN -> {
                            v.isPressed = true
                            org.fcitx.fcitx5.android.data.InputFeedbacks.hapticFeedback(v)
                            org.fcitx.fcitx5.android.input.eric.EricVoice.onPress(
                                org.fcitx.fcitx5.android.input.eric.EricVoice.Target.App
                            )
                        }
                        android.view.MotionEvent.ACTION_UP -> {
                            v.isPressed = false
                            org.fcitx.fcitx5.android.input.eric.EricVoice.onRelease()
                        }
                        android.view.MotionEvent.ACTION_CANCEL -> v.isPressed = false
                    }
                    true
                }
                translateButton.setOnClickListener {
                    org.fcitx.fcitx5.android.input.eric.EricTranslate.toggle()
                }
                aiButton.setOnClickListener {
                    if (org.fcitx.fcitx5.android.input.eric.EricAiSession.ready()) {
                        windowManager.attachWindow(org.fcitx.fcitx5.android.input.eric.EricAiWindow())
                    }
                }
                cursorMoveButton.setOnClickListener {
                    windowManager.attachWindow(TextEditingWindow())
                }
                phraseButton.setOnClickListener {
                    windowManager.attachWindow(org.fcitx.fcitx5.android.input.eric.EricPhraseWindow())
                }
                emojiButton.setOnClickListener {
                    windowManager.attachWindow(org.fcitx.fcitx5.android.input.eric.EricExpressionWindow())
                }
                clipboardButton.setOnClickListener {
                    windowManager.attachWindow(ClipboardWindow())
                }
            }
            clipboardUi.suggestionView.apply {
                setOnClickListener {
                    ericOtpCode?.let { code ->
                        service.commitText(code.code)
                        org.fcitx.fcitx5.android.data.eric.EricOtp.markUsed()
                        return@setOnClickListener
                    }
                    ericUndoText?.let { text ->
                        service.commitText(text)
                        org.fcitx.fcitx5.android.input.eric.EricUndo.clear()
                        return@setOnClickListener
                    }
                    ClipboardManager.lastEntry?.let {
                        service.commitText(it.text)
                    }
                    clipboardTimeoutJob?.cancel()
                    clipboardTimeoutJob = null
                    isClipboardFresh = false
                    evalIdleUiState()
                }
                setOnLongClickListener {
                    if (ericOtpCode != null) {
                        // 长按验证码：不用了，收起
                        org.fcitx.fcitx5.android.data.eric.EricOtp.markUsed()
                        return@setOnLongClickListener true
                    }
                    ClipboardManager.lastEntry?.let {
                        AppUtil.launchClipboardEdit(context, it.id, true)
                    }
                    true
                }
            }
            numberRow.apply {
                onCollapseListener = {
                    numberRowState = NumberRowState.ForceHide
                    evalIdleUiState(fromUser = true)
                }
            }
        }
    }

    private val candidateUi by lazy {
        CandidateUi(context, theme, horizontalCandidate.view).apply {
            expandButton.apply {
                swipeEnabled = true
                swipeThresholdY = dp(HEIGHT.toFloat())
                onGestureListener = swipeDownExpandCallback
            }
        }
    }

    private val titleUi by lazy {
        TitleUi(context, theme)
    }

    private val barStateMachine = KawaiiBarStateMachine.new {
        switchUiByState(it)
    }

    val expandButtonStateMachine = ExpandButtonStateMachine.new {
        when (it) {
            ClickToAttachWindow -> {
                setExpandButtonToAttach()
                setExpandButtonEnabled(true)
            }
            ClickToDetachWindow -> {
                setExpandButtonToDetach()
                setExpandButtonEnabled(true)
            }
            Hidden -> {
                setExpandButtonEnabled(false)
            }
        }
    }

    // set expand candidate button to create expand candidate
    private fun setExpandButtonToAttach() {
        candidateUi.expandButton.setOnClickListener {
            windowManager.attachWindow(
                when (expandedCandidateStyle) {
                    ExpandedCandidateStyle.Grid -> GridExpandedCandidateWindow()
                    ExpandedCandidateStyle.Flexbox -> FlexboxExpandedCandidateWindow()
                }
            )
        }
        candidateUi.expandButton.setIcon(R.drawable.ic_baseline_expand_more_24)
        candidateUi.expandButton.contentDescription = context.getString(R.string.expand_candidates_list)
    }

    // set expand candidate button to close expand candidate
    private fun setExpandButtonToDetach() {
        candidateUi.expandButton.setOnClickListener {
            windowManager.attachWindow(KeyboardWindow)
        }
        candidateUi.expandButton.setIcon(R.drawable.ic_baseline_expand_less_24)
        candidateUi.expandButton.contentDescription = context.getString(R.string.hide_candidates_list)
    }

    // should be used with setExpandButtonToAttach or setExpandButtonToDetach
    private fun setExpandButtonEnabled(enabled: Boolean) {
        candidateUi.expandButton.visibility = if (enabled) View.VISIBLE else View.INVISIBLE
    }

    private fun switchUiByState(state: KawaiiBarStateMachine.State) {
        val index = state.ordinal
        if (view.displayedChild == index) return
        val new = view.getChildAt(index)
        if (new != titleUi.root) {
            titleUi.setReturnButtonOnClickListener { }
            titleUi.setTitle("")
            titleUi.removeExtension()
        }
        view.displayedChild = index
    }

    override val view by lazy {
        ViewAnimator(context).apply {
            // Eric输入法：工具栏 / 候选栏始终用 barColor（浅色主题是白底），和键盘区分开
            backgroundColor = theme.barColor
            add(idleUi.root, lParams(matchParent, matchParent))
            add(candidateUi.root, lParams(matchParent, matchParent))
            add(titleUi.root, lParams(matchParent, matchParent))
        }
    }

    override fun onScopeSetupFinished(scope: DynamicScope) {
        ClipboardManager.lastEntry?.let {
            val now = System.currentTimeMillis()
            val clipboardTimeout = clipboardItemTimeout.getValue() * 1000L
            if (now - it.timestamp < clipboardTimeout) {
                onClipboardUpdateListener.onUpdate(it)
            }
        }
        ClipboardManager.addOnUpdateListener(onClipboardUpdateListener)
        org.fcitx.fcitx5.android.data.eric.EricOtp.addListener(ericOtpListener)
        org.fcitx.fcitx5.android.input.eric.EricUndo.addListener(ericUndoListener)
        org.fcitx.fcitx5.android.data.eric.ai.EricAi.registerListener(ericAiPrefsListener)
        clipboardSuggestion.registerOnChangeListener(onClipboardSuggestionUpdateListener)
        clipboardItemTimeout.registerOnChangeListener(onClipboardTimeoutUpdateListener)
    }

    override fun onStartInput(info: EditorInfo, capFlags: CapabilityFlags) {
        // 换了输入框，撤销删除就没有意义了
        org.fcitx.fcitx5.android.input.eric.EricUndo.clear()
        ericRefreshOtp()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            ericAppPrivate = info.imeOptions.hasFlag(EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING)
        }
        ericUpdatePrivate()
        isCapabilityFlagsPassword = toolbarNumRowOnPassword && capFlags.has(CapabilityFlag.Password)
        isInlineSuggestionPresent = false
        numberRowState = NumberRowState.Auto
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            idleUi.inlineSuggestionsBar.clear()
        }
        voiceInputSubtype = InputMethodUtil.findVoiceSubtype(preferredVoiceInput)
        val shouldShowVoiceInput =
            showVoiceInputButton && voiceInputSubtype != null && !capFlags.has(CapabilityFlag.Password)
        // Eric输入法：语音按钮固定在工具栏中间，右侧始终是收起键盘
        idleUi.setHideKeyboardIsVoiceInput(false, hideKeyboardCallback)
        // 密码框里语音、翻译、AI 不可用，图标变淡
        val ericAiAlpha = if (capFlags.has(CapabilityFlag.Password)) 0.4f else 1f
        idleUi.buttonsUi.voiceButton.alpha = ericAiAlpha
        idleUi.buttonsUi.translateButton.alpha = ericAiAlpha
        idleUi.buttonsUi.aiButton.alpha = ericAiAlpha
        evalIdleUiState()
    }

    override fun onPreeditEmptyStateUpdate(empty: Boolean) {
        barStateMachine.push(PreeditUpdated, PreeditEmpty to empty)
    }

    override fun onCandidateUpdate(data: CandidateListEvent.Data) {
        barStateMachine.push(CandidatesUpdated, CandidateEmpty to data.candidates.isEmpty())
    }

    override fun onWindowAttached(window: InputWindow) {
        when (window) {
            is InputWindow.ExtendedInputWindow<*> -> {
                titleUi.setTitle(window.title)
                window.onCreateBarExtension()?.let { titleUi.addExtension(it, window.showTitle) }
                titleUi.setReturnButtonOnClickListener {
                    windowManager.attachWindow(KeyboardWindow)
                }
                barStateMachine.push(ExtendedWindowAttached)
            }
            else -> {}
        }
    }

    override fun onWindowDetached(window: InputWindow) {
        barStateMachine.push(WindowDetached)
    }

    private val suggestionSize by lazy {
        Size(ViewGroup.LayoutParams.WRAP_CONTENT, context.dp(HEIGHT))
    }

    private val directExecutor by lazy {
        Executor { it.run() }
    }

    @RequiresApi(Build.VERSION_CODES.R)
    fun handleInlineSuggestions(response: InlineSuggestionsResponse): Boolean {
        val suggestions = response.inlineSuggestions
        if (suggestions.isEmpty()) {
            isInlineSuggestionPresent = false
            evalIdleUiState()
            idleUi.inlineSuggestionsBar.clear()
            return true
        }
        var pinned: InlineSuggestion? = null
        val scrollable = mutableListOf<InlineSuggestion>()
        var extraPinnedCount = 0
        suggestions.forEach {
            if (it.info.isPinned) {
                if (pinned == null) {
                    pinned = it
                } else {
                    scrollable.add(extraPinnedCount++, it)
                }
            } else {
                scrollable.add(it)
            }
        }
        service.lifecycleScope.launch {
            idleUi.inlineSuggestionsBar.setPinnedView(
                pinned?.let { inflateInlineContentView(it) }
            )
        }
        service.lifecycleScope.launch {
            val views = scrollable.map { s ->
                service.lifecycleScope.async {
                    inflateInlineContentView(s)
                }
            }.awaitAll()
            idleUi.inlineSuggestionsBar.setScrollableViews(views)
        }
        isInlineSuggestionPresent = true
        evalIdleUiState()
        return true
    }

    @RequiresApi(Build.VERSION_CODES.R)
    private suspend fun inflateInlineContentView(suggestion: InlineSuggestion): InlineContentView? {
        return suspendCancellableCoroutine { c ->
            // callback view might be null
            suggestion.inflate(context, suggestionSize, directExecutor) { v ->
                c.resume(v)
            }
        }
    }

    companion object {
        const val HEIGHT = 40
    }

    fun onKeyboardLayoutSwitched(isNumber: Boolean) {
        isKeyboardLayoutNumber = isNumber
        evalIdleUiState()
    }

}
