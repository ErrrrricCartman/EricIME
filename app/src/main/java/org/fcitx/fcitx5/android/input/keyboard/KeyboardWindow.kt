/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.keyboard

import android.os.SystemClock
import android.text.InputType
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.FrameLayout
import androidx.core.content.ContextCompat
import androidx.transition.Slide
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.CapabilityFlags
import org.fcitx.fcitx5.android.core.FcitxEvent
import org.fcitx.fcitx5.android.core.FcitxKeyMapping
import org.fcitx.fcitx5.android.core.FormattedText
import org.fcitx.fcitx5.android.core.InputMethodEntry
import org.fcitx.fcitx5.android.core.KeySym
import org.fcitx.fcitx5.android.data.eric.EricRime
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.input.bar.KawaiiBarComponent
import org.fcitx.fcitx5.android.input.broadcast.InputBroadcastReceiver
import org.fcitx.fcitx5.android.input.broadcast.ReturnKeyDrawableComponent
import org.fcitx.fcitx5.android.input.dependency.fcitx
import org.fcitx.fcitx5.android.input.dependency.inputMethodService
import org.fcitx.fcitx5.android.input.dependency.theme
import org.fcitx.fcitx5.android.input.picker.PickerWindow
import org.fcitx.fcitx5.android.input.popup.PopupActionListener
import org.fcitx.fcitx5.android.input.popup.PopupComponent
import org.fcitx.fcitx5.android.input.wm.EssentialWindow
import org.fcitx.fcitx5.android.input.wm.InputWindow
import org.fcitx.fcitx5.android.input.wm.InputWindowManager
import org.mechdancer.dependency.manager.must
import splitties.views.dsl.core.add
import splitties.views.dsl.core.frameLayout
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent

class KeyboardWindow : InputWindow.SimpleInputWindow<KeyboardWindow>(), EssentialWindow,
    InputBroadcastReceiver {

    private val service by manager.inputMethodService()
    private val fcitx by manager.fcitx()
    private val theme by manager.theme()
    private val commonKeyActionListener: CommonKeyActionListener by manager.must()
    private val windowManager: InputWindowManager by manager.must()
    private val popup: PopupComponent by manager.must()
    private val bar: KawaiiBarComponent by manager.must()
    private val returnKeyDrawable: ReturnKeyDrawableComponent by manager.must()

    companion object : EssentialWindow.Key {
        private const val ERIC_ENGLISH_IME = "keyboard-us"
        private const val ERIC_DOUBLE_SPACE_MS = 500L
    }

    override val key: EssentialWindow.Key
        get() = KeyboardWindow

    override fun enterAnimation(lastWindow: InputWindow) = Slide().apply {
        slideEdge = Gravity.BOTTOM
    }.takeIf {
        // disable animation switching between picker
        lastWindow !is PickerWindow
    }

    override fun exitAnimation(nextWindow: InputWindow) =
        super.exitAnimation(nextWindow).takeIf {
            // disable animation switching between picker
            nextWindow !is PickerWindow
        }

    private lateinit var keyboardView: FrameLayout

    private val keyboards: HashMap<String, BaseKeyboard> by lazy {
        hashMapOf(
            TextKeyboard.Name to TextKeyboard(context, theme),
            NumberKeyboard.Name to NumberKeyboard.create(context, theme),
            T9Keyboard.Name to T9Keyboard.create(context, theme)
        )
    }
    private var currentKeyboardName = ""
    private var lastSymbolType: String by AppPrefs.getInstance().internal.lastSymbolLayout

    private val currentKeyboard: BaseKeyboard? get() = keyboards[currentKeyboardName]

    private val keyActionListener = KeyActionListener { it, source ->
        if (ericHandleAction(it)) {
            // Eric输入法自己的按键动作，已处理
        } else if (it is KeyAction.LayoutSwitchAction && it.act == TextKeyboard.Name) {
            // 从数字键盘等返回时，回到用户选的中文布局（26 键或 9 键）
            switchLayout(ericTextLayout(), remember = false)
        } else if (it is KeyAction.LayoutSwitchAction) {
            switchLayout(it.act)
        } else if (it is KeyAction.SymAction && it.sym.sym == FcitxKeyMapping.FcitxKey_space &&
            ericHandleDoubleSpace()
        ) {
            // 已替换成「. 」，这次空格不再交给 fcitx
        } else {
            commonKeyActionListener.listener.onKeyAction(it, source)
        }
    }

    /* ========== Eric输入法 v0.2：26 / 9 键、中英日切换、9 键筛选栏 ========== */

    private val ericPrefs by lazy {
        service.getSharedPreferences("eric_keyboard", android.content.Context.MODE_PRIVATE)
    }

    /** 中文布局：26 键还是 9 键，记住上次的选择 */
    private var ericUseT9: Boolean
        get() = ericPrefs.getBoolean("chinese_t9", false)
        set(value) {
            ericPrefs.edit().putBoolean("chinese_t9", value).apply()
        }

    /**
     * 用户是不是主动选了日语（v0.3）。Rime 的方案是全局记住的，偶尔会停在日语上
     * （例如首次部署过程中），这时按「中/英」回到 Rime 应该是中文；只有用户自己选了日语才保持日语。
     */
    private var ericWantJapanese: Boolean
        get() = ericPrefs.getBoolean("want_japanese", false)
        set(value) {
            ericPrefs.edit().putBoolean("want_japanese", value).apply()
        }

    /** Rime 的预编辑文字（9 键筛选栏要用） */
    private var ericPreedit = ""

    /** Eric输入法 v1.0：展开的候选面板（9 键拼音条）要读当前预编辑 */
    val ericCurrentPreedit: String get() = ericPreedit

    private fun ericCurrentIme(): InputMethodEntry = fcitx.runImmediately { inputMethodEntryCached }

    /** 文字输入框应该用的布局：中文且选了 9 键时用 9 键，其余（英文、日语）用 26 键 */
    private fun ericTextLayout(ime: InputMethodEntry = ericCurrentIme()): String =
        if (ericUseT9 && ime.ericIsRime() && !ime.ericIsJapanese()) T9Keyboard.Name else TextKeyboard.Name

    private val ericIsTextLayout get() = currentKeyboardName == TextKeyboard.Name || currentKeyboardName == T9Keyboard.Name

    private var ericLastSchemaRequest = 0L

    /** 让 Rime 方案和当前布局一致：9 键用「中文九键」，26 键用「雾凇拼音」；日语不动 */
    private fun ericSyncSchema(ime: InputMethodEntry) {
        if (!ime.ericIsRime() || !ericIsTextLayout) return
        val schema = ime.subMode.name
        // 按「应该用的布局」判断，不看当前布局：switchLayout 是异步的，这时可能还没换过来
        val wantT9 = ericTextLayout(ime) == T9Keyboard.Name
        val target = when {
            schema == ERIC_SCHEMA_NAME_JA && ericWantJapanese -> return
            schema == ERIC_SCHEMA_NAME_JA -> if (ericUseT9) ERIC_SCHEMA_NAME_T9 else ERIC_SCHEMA_NAME_PINYIN
            wantT9 && schema != ERIC_SCHEMA_NAME_T9 -> ERIC_SCHEMA_NAME_T9
            !wantT9 && schema == ERIC_SCHEMA_NAME_T9 -> ERIC_SCHEMA_NAME_PINYIN
            else -> return
        }
        // 避免方案切换失败时反复重试
        val now = SystemClock.uptimeMillis()
        if (now - ericLastSchemaRequest < 1000L) return
        ericLastSchemaRequest = now
        service.postFcitxJob {
            // 排队期间状态可能已经变了（例如用户刚选了日语），按最新状态重新判断
            val latest = currentIme()
            if (!latest.ericIsRime() || (latest.ericIsJapanese() && ericWantJapanese)) return@postFcitxJob
            val latestWantT9 = ericUseT9
            val latestTarget = if (latestWantT9) ERIC_SCHEMA_NAME_T9 else ERIC_SCHEMA_NAME_PINYIN
            if (latest.subMode.name == latestTarget || latestTarget != target) return@postFcitxJob
            if (!EricRime.selectSchema(this, target) && now - ericLastNotReadyToast > 30_000L) {
                // 方案还没准备好（首次部署中），提示一下，免得用户以为 9 键坏了
                ericLastNotReadyToast = now
                ericToastRimeNotReady()
            }
        }
    }

    private var ericLastNotReadyToast = 0L

    private fun ericApplyLayoutForIme(ime: InputMethodEntry) {
        if (ericIsTextLayout) {
            // 不在这里和 currentKeyboardName 比较：之前的 switchLayout 可能还在排队，
            // 交给 switchLayout 执行时再判断，保证最后一次请求生效
            switchLayout(ericTextLayout(ime), remember = false)
        }
        ericSyncSchema(ime)
    }

    /** 工具栏「键盘」按钮：中文 26 键 ⇄ 9 键。英文状态下按它会顺便切回中文 */
    fun ericToggleChineseLayout() {
        ericUseT9 = !ericUseT9
        android.widget.Toast.makeText(
            service, if (ericUseT9) R.string.eric_layout_9 else R.string.eric_layout_26,
            android.widget.Toast.LENGTH_SHORT
        ).show()
        if (!ericCurrentIme().ericIsRime()) {
            service.postFcitxJob { activateIme(ERIC_IME_RIME) }
        } else {
            switchLayout(ericTextLayout(), remember = false)
            ericSyncSchema(ericCurrentIme())
        }
    }

    /** @return true 表示是 Eric输入法自己的动作并已处理 */
    private fun ericHandleAction(action: KeyAction): Boolean {
        when (action) {
            is KeyAction.EricLangToggleAction -> service.postFcitxJob {
                if (currentIme().uniqueName == ERIC_IME_RIME) {
                    ericRememberAppLanguage("en")
                    activateIme(ERIC_IME_ENGLISH)
                } else {
                    ericRememberAppLanguage("zh")
                    activateIme(ERIC_IME_RIME)
                }
            }
            is KeyAction.EricLanguageAction -> when (action.lang.also {
                if (it != "kana") ericRememberAppLanguage(if (it == "en") "en" else "zh")
            }) {
                "en" -> service.postFcitxJob { activateIme(ERIC_IME_ENGLISH) }
                "zh" -> service.postFcitxJob {
                    ericWantJapanese = false
                    activateIme(ERIC_IME_RIME)
                    EricRime.selectSchema(this, if (ericUseT9) ERIC_SCHEMA_NAME_T9 else ERIC_SCHEMA_NAME_PINYIN)
                }
                "ja" -> service.postFcitxJob {
                    ericWantJapanese = true
                    activateIme(ERIC_IME_RIME)
                    if (!EricRime.selectSchema(this, ERIC_SCHEMA_NAME_JA)) ericToastRimeNotReady()
                }
                "kana" -> service.postFcitxJob {
                    ericWantJapanese = true
                    if (!currentIme().ericIsJapanese()) {
                        activateIme(ERIC_IME_RIME)
                        EricRime.selectSchema(this, ERIC_SCHEMA_NAME_JA)
                    }
                    EricRime.toggleKana(this)
                }
            }
            is KeyAction.EricToggleLayoutAction -> ericToggleChineseLayout()
            is KeyAction.EricLangMenuAction -> ericShowLangMenu()
            is KeyAction.EricT9OneAction -> {
                if (EricT9.pendingCode(ericPreedit).isNotEmpty()) {
                    // 输入中：当分词符，例如 94'26 → xi'an
                    commonKeyActionListener.listener.onKeyAction(
                        KeyAction.FcitxKeyAction("'"), KeyActionListener.Source.Keyboard
                    )
                } else {
                    commonKeyActionListener.listener.onKeyAction(
                        KeyAction.PickerSwitchAction(PickerWindow.Key.Emoticon), KeyActionListener.Source.Keyboard
                    )
                }
            }
            is KeyAction.EricT9PinyinAction -> ericApplyT9Pinyin(action.pinyin, action.column)
            else -> return false
        }
        return true
    }

    /** v0.3：用户手动切换语言时，记到当前 App 上（见 FcitxInputMethodService.ericApplyAppLanguage） */
    private fun ericRememberAppLanguage(lang: String) {
        val pkg = service.currentInputEditorInfo?.packageName ?: return
        org.fcitx.fcitx5.android.data.eric.EricTools.setAppLanguage(pkg, lang)
    }

    private var ericLangMenu: android.widget.PopupMenu? = null

    /** 中/英键长按：中文 / English / 日本語 / 平假名⇄片假名 */
    private fun ericShowLangMenu() {
        val anchor = currentKeyboard?.findViewById<View>(R.id.button_eric_lang) ?: return
        ericLangMenu?.dismiss()
        val items = listOf(
            "中文" to "zh", "English" to "en", "日本語" to "ja", "平假名 ⇄ 片假名" to "kana"
        )
        ericLangMenu = android.widget.PopupMenu(context, anchor).apply {
            items.forEachIndexed { i, (label, _) -> menu.add(0, i, i, label) }
            setOnMenuItemClickListener { item ->
                ericHandleAction(KeyAction.EricLanguageAction(items[item.itemId].second))
                true
            }
            setOnDismissListener { ericLangMenu = null }
            show()
        }
    }

    private fun ericToastRimeNotReady() {
        ContextCompat.getMainExecutor(service).execute {
            android.widget.Toast.makeText(service, R.string.eric_rime_not_ready, android.widget.Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * 9 键拼音栏点选（v1.1）：还有没确定的数字时，把第一串数字的开头换成这个拼音；
     * 全部点选完时（拼音栏保留最后一栏、高亮选中项），把最后一次点选改成这个拼音。
     * 由 Rime 里的 eric_t9edit.lua 直接改输入串，不再连发退格（前面已选了「赚你」时退格会先撤销那次选择）。
     * [column] 是点选时的拼音栏，全部点选完以后继续显示它。
     */
    fun ericApplyT9Pinyin(pinyin: String, column: List<String> = emptyList()) {
        val code = EricT9.pendingCode(ericPreedit)
        val groups = EricT9.resolvedGroups(code)
        val op = when {
            EricT9.firstDigitRun(code) != null -> 'p'
            groups.isNotEmpty() -> if (groups.last() == pinyin) return else 'r'
            else -> return
        }
        EricT9.lastPick = pinyin to column
        service.postFcitxJob {
            sendKey(EricT9.CMD_KEY)
            "$op$pinyin".forEach { sendKey(it) }
            sendKey(EricT9.CMD_KEY)
        }
    }

    private fun ericOnPreedit(text: String) {
        ericPreedit = text
        ericRefreshT9()
    }

    /** 当前候选的注释（9 键是拼音），拼音栏据此把第一个候选对应的拼音排最前 */
    private var ericComments: List<String> = emptyList()
    val ericCurrentComments: List<String> get() = ericComments

    override fun onCandidateUpdate(data: FcitxEvent.CandidateListEvent.Data) {
        val list = data.candidates.take(12).map { it.comment }
        if (list == ericComments) return
        ericComments = list
        ericRefreshT9()
    }

    private fun ericRefreshT9() {
        (currentKeyboard as? T9Keyboard)?.ericUpdateComposition(ericPreedit, ericComments)
    }

    private var ericPanelPreedit = ""
    private var ericClientPreedit = ""

    override fun onInputPanelUpdate(data: FcitxEvent.InputPanelEvent.Data) {
        ericPanelPreedit = data.preedit.strings.joinToString("")
        ericOnPreedit(ericPanelPreedit.ifEmpty { ericClientPreedit })
    }

    override fun onClientPreeditUpdate(data: FormattedText) {
        ericClientPreedit = data.strings.joinToString("")
        ericOnPreedit(ericPanelPreedit.ifEmpty { ericClientPreedit })
    }

    /* ========== Eric输入法：英文句首大写、双击空格出句号 ========== */

    private var ericLastSpaceTime = 0L

    private fun ericIsEnglish(): Boolean =
        fcitx.runImmediately { inputMethodEntryCached }.uniqueName == ERIC_ENGLISH_IME

    /** 只在普通文本框里生效；密码、邮箱、网址等输入框保持原样 */
    private fun ericIsPlainTextEditor(): Boolean {
        val type = service.currentInputEditorInfo?.inputType ?: return false
        if (type and InputType.TYPE_MASK_CLASS != InputType.TYPE_CLASS_TEXT) return false
        return when (type and InputType.TYPE_MASK_VARIATION) {
            InputType.TYPE_TEXT_VARIATION_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD,
            InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_WEB_EMAIL_ADDRESS,
            InputType.TYPE_TEXT_VARIATION_URI,
            InputType.TYPE_TEXT_VARIATION_FILTER -> false
            else -> true
        }
    }

    private fun ericUpdateAutoCaps() {
        val keyboard = currentKeyboard as? TextKeyboard ?: return
        if (!ericIsEnglish() || !ericIsPlainTextEditor()) return
        val before = service.currentInputConnection?.getTextBeforeCursor(64, 0) ?: return
        val caps = before.isEmpty() ||
                TextUtils.getCapsMode(before, before.length, TextUtils.CAP_MODE_SENTENCES) != 0
        keyboard.ericSetAutoCaps(caps)
    }

    /**
     * 英文模式下 0.5 秒内连按两次空格，且光标前是「字母或数字 + 空格」时，换成「. 」。
     * @return true 表示已经处理，不要再把这次空格交给 fcitx
     */
    private fun ericHandleDoubleSpace(): Boolean {
        // 输入条（剪贴板搜索、输入翻译）打开时不动 App 里的文字
        if (org.fcitx.fcitx5.android.input.eric.EricInputBar.active) return false
        if (!ericIsEnglish() || !ericIsPlainTextEditor()) return false
        val now = SystemClock.uptimeMillis()
        val last = ericLastSpaceTime
        ericLastSpaceTime = now
        if (now - last > ERIC_DOUBLE_SPACE_MS) return false
        val ic = service.currentInputConnection ?: return false
        val before = ic.getTextBeforeCursor(2, 0) ?: return false
        if (before.length != 2 || before[1] != ' ' || !before[0].isLetterOrDigit()) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(1, 0)
        ic.commitText(". ", 1)
        ic.endBatchEdit()
        // 避免第三次空格再次触发
        ericLastSpaceTime = 0L
        return true
    }

    override fun onSelectionUpdate(start: Int, end: Int) {
        if (start == end) ericUpdateAutoCaps()
    }

    private val popupActionListener: PopupActionListener by lazy {
        popup.listener
    }

    // This will be called EXACTLY ONCE
    override fun onCreateView(): View {
        keyboardView = context.frameLayout(R.id.keyboard_view)
        attachLayout(TextKeyboard.Name)
        return keyboardView
    }

    private fun detachCurrentLayout() {
        currentKeyboard?.also {
            it.onDetach()
            keyboardView.removeView(it)
            it.keyActionListener = null
            it.popupActionListener = null
        }
    }

    private fun attachLayout(target: String) {
        currentKeyboardName = target
        currentKeyboard?.let {
            it.keyActionListener = keyActionListener
            it.popupActionListener = popupActionListener
            keyboardView.apply { add(it, lParams(matchParent, matchParent)) }
            it.onAttach()
            it.onReturnDrawableUpdate(returnKeyDrawable.resourceId)
            it.onInputMethodUpdate(fcitx.runImmediately { inputMethodEntryCached })
        }
    }

    fun switchLayout(to: String, remember: Boolean = true) {
        val target = to.ifEmpty { lastSymbolType }
        ContextCompat.getMainExecutor(service).execute {
            if (keyboards.containsKey(target)) {
                if (remember && target != TextKeyboard.Name) {
                    lastSymbolType = target
                }
                if (target == currentKeyboardName) return@execute
                detachCurrentLayout()
                attachLayout(target)
                if (windowManager.isAttached(this)) {
                    notifyBarLayoutChanged()
                }
            } else {
                if (remember) {
                    lastSymbolType = PickerWindow.Key.Symbol.name
                }
                // Eric输入法 v0.3：符号改用新的表情 / 符号面板
                windowManager.attachWindow(
                    org.fcitx.fcitx5.android.input.eric.EricExpressionWindow(
                        org.fcitx.fcitx5.android.input.eric.EricExpressionWindow.Tab.Symbol
                    )
                )
            }
        }
    }

    override fun onStartInput(info: EditorInfo, capFlags: CapabilityFlags) {
        val targetLayout = when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER -> NumberKeyboard.Name
            InputType.TYPE_CLASS_PHONE -> NumberKeyboard.Name
            else -> ericTextLayout()
        }
        switchLayout(targetLayout, remember = false)
    }

    override fun onImeUpdate(ime: InputMethodEntry) {
        EricT9.active = ime.ericIsRime() && ime.subMode.name == ERIC_SCHEMA_NAME_T9
        ericApplyLayoutForIme(ime)
        currentKeyboard?.onInputMethodUpdate(ime)
        ericUpdateAutoCaps()
    }

    override fun onPunctuationUpdate(mapping: Map<String, String>) {
        currentKeyboard?.onPunctuationUpdate(mapping)
    }

    override fun onReturnKeyDrawableUpdate(resourceId: Int) {
        currentKeyboard?.onReturnDrawableUpdate(resourceId)
    }

    override fun onAttached() {
        currentKeyboard?.let {
            it.keyActionListener = keyActionListener
            it.popupActionListener = popupActionListener
            it.onAttach()
        }
        notifyBarLayoutChanged()
        ericUpdateAutoCaps()
    }

    override fun onDetached() {
        currentKeyboard?.let {
            it.onDetach()
            it.keyActionListener = null
            it.popupActionListener = null
        }
        popup.dismissAll()
    }

    // Call this when
    // 1) the keyboard window was newly attached
    // 2) currently keyboard window is attached and switchLayout was used
    private fun notifyBarLayoutChanged() {
        bar.onKeyboardLayoutSwitched(currentKeyboardName == NumberKeyboard.Name)
    }
}