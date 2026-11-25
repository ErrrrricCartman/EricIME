/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2026 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.keyboard

import android.annotation.SuppressLint
import android.content.Context
import android.view.View
import androidx.annotation.Keep
import androidx.core.view.allViews
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.InputMethodEntry
import org.fcitx.fcitx5.android.core.KeyState
import org.fcitx.fcitx5.android.core.KeyStates
import org.fcitx.fcitx5.android.data.prefs.AppPrefs
import org.fcitx.fcitx5.android.data.prefs.ManagedPreference
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.input.popup.PopupAction
import splitties.views.imageResource

@SuppressLint("ViewConstructor")
class TextKeyboard(
    context: Context,
    theme: Theme
) : BaseKeyboard(context, theme, ericLayout()) {

    enum class CapsState { None, Once, Lock }

    companion object {
        const val Name = "Text"

        /** Eric输入法 v0.3：设置里开了「数字行」时，在字母上方加一行 1–0 */
        fun ericLayout(): List<List<KeyDef>> =
            if (org.fcitx.fcitx5.android.data.eric.EricTools.numberRow)
                listOf("1234567890".map { EricDigitKey(it.toString()) }) + Layout
            else Layout

        /**
         * Eric输入法 v0.2 的 26 键布局（参考常见中文输入法）：
         * 字母键不显示上滑提示，上滑仍然出数字和常用符号；
         * 底行是 123、符、逗号、空格、句号、中/英、回车。
         */
        val Layout: List<List<KeyDef>> = listOf(
            listOf(
                EricAlphabetKey("Q", "1"),
                EricAlphabetKey("W", "2"),
                EricAlphabetKey("E", "3"),
                EricAlphabetKey("R", "4"),
                EricAlphabetKey("T", "5"),
                EricAlphabetKey("Y", "6"),
                EricAlphabetKey("U", "7"),
                EricAlphabetKey("I", "8"),
                EricAlphabetKey("O", "9"),
                EricAlphabetKey("P", "0")
            ),
            listOf(
                EricAlphabetKey("A", "@"),
                EricAlphabetKey("S", "*"),
                EricAlphabetKey("D", "+"),
                EricAlphabetKey("F", "-"),
                EricAlphabetKey("G", "="),
                EricAlphabetKey("H", "/"),
                EricAlphabetKey("J", "#"),
                EricAlphabetKey("K", "("),
                EricAlphabetKey("L", ")")
            ),
            listOf(
                CapsKey(),
                EricAlphabetKey("Z", "'"),
                EricAlphabetKey("X", ":"),
                EricAlphabetKey("C", "\""),
                EricAlphabetKey("V", "?"),
                EricAlphabetKey("B", "!"),
                EricAlphabetKey("N", "~"),
                EricAlphabetKey("M", "\\"),
                EricBackspaceKey()
            ),
            listOf(
                ericNumberKey(),
                ericSymbolKey(),
                EricPunctuationKey(","),
                EricSpaceKey(),
                EricPunctuationKey("."),
                EricLangKey(),
                ReturnKey(0.14f)
            )
        )
    }

    val caps: ImageKeyView by lazy { findViewById(R.id.button_caps) }
    val backspace: ImageKeyView by lazy { findViewById(R.id.button_backspace) }
    val lang: TextKeyView by lazy { findViewById(R.id.button_eric_lang) }
    private val langLabel by lazy { EricLangLabel(lang) }
    val `return`: ImageKeyView by lazy { findViewById(R.id.button_return) }

    private val keepLettersUppercase by AppPrefs.getInstance().keyboard.keepLettersUppercase

    private val textKeys: List<TextKeyView> by lazy {
        allViews.filterIsInstance(TextKeyView::class.java).toList()
    }

    private var capsState: CapsState = CapsState.None

    private fun transformAlphabet(c: String): String {
        return when (capsState) {
            CapsState.None -> c.lowercase()
            else -> c.uppercase()
        }
    }

    private var punctuationMapping: Map<String, String> = mapOf()
    private fun transformPunctuation(p: String) = punctuationMapping.getOrDefault(p, p)

    override fun onAction(action: KeyAction, source: KeyActionListener.Source) {
        var transformed = action
        when (action) {
            is KeyAction.FcitxKeyAction -> when (source) {
                KeyActionListener.Source.Keyboard -> {
                    when (capsState) {
                        CapsState.None -> {
                            transformed = action.copy(act = action.act.lowercase())
                        }
                        CapsState.Once -> {
                            transformed = action.copy(
                                act = action.act.uppercase(),
                                states = KeyStates(KeyState.Virtual, KeyState.Shift)
                            )
                            switchCapsState()
                        }
                        CapsState.Lock -> {
                            transformed = action.copy(
                                act = action.act.uppercase(),
                                states = KeyStates(KeyState.Virtual, KeyState.CapsLock)
                            )
                        }
                    }
                }
                KeyActionListener.Source.Popup -> {
                    if (capsState == CapsState.Once) {
                        switchCapsState()
                    }
                }
            }
            is KeyAction.CapsAction -> switchCapsState(action.lock)
            else -> {}
        }
        super.onAction(transformed, source)
    }

    override fun onAttach() {
        capsState = CapsState.None
        updateCapsButtonIcon()
        updateAlphabetKeys()
    }

    override fun onReturnDrawableUpdate(returnDrawable: Int) {
        `return`.img.imageResource = returnDrawable
    }

    override fun onPunctuationUpdate(mapping: Map<String, String>) {
        punctuationMapping = mapping
        updatePunctuationKeys()
    }

    override fun onInputMethodUpdate(ime: InputMethodEntry) {
        langLabel.update(ime)
        if (capsState != CapsState.None) {
            switchCapsState()
        }
    }

    private fun transformPopupPreview(c: String): String {
        if (c.length != 1) return c
        if (c[0].isLetter()) return transformAlphabet(c)
        return transformPunctuation(c)
    }

    override fun onPopupAction(action: PopupAction) {
        val newAction = when (action) {
            is PopupAction.PreviewAction -> action.copy(content = transformPopupPreview(action.content))
            is PopupAction.PreviewUpdateAction -> action.copy(content = transformPopupPreview(action.content))
            is PopupAction.ShowKeyboardAction -> {
                when (action.keyboard) {
                    is KeyDef.Popup.Keyboard.Preset -> {
                        val label = action.keyboard.label
                        if (label.length == 1 && label[0].isLetter())
                            action.copy(
                                keyboard = action.keyboard.copy(label = transformAlphabet(label))
                            )
                        else action
                    }
                    is KeyDef.Popup.Keyboard.Explicit -> action
                }
            }
            else -> action
        }
        super.onPopupAction(newAction)
    }

    /**
     * Eric输入法：句首自动大写。由 [KeyboardWindow] 根据光标前的文字决定，
     * 只在「无 / 单次大写」之间切换，不打断用户手动开启的大写锁定。
     */
    fun ericSetAutoCaps(on: Boolean) {
        if (capsState == CapsState.Lock) return
        val target = if (on) CapsState.Once else CapsState.None
        if (target == capsState) return
        capsState = target
        updateCapsButtonIcon()
        updateAlphabetKeys()
    }

    private fun switchCapsState(lock: Boolean = false) {
        capsState =
            if (lock) {
                when (capsState) {
                    CapsState.Lock -> CapsState.None
                    else -> CapsState.Lock
                }
            } else {
                when (capsState) {
                    CapsState.None -> CapsState.Once
                    else -> CapsState.None
                }
            }
        updateCapsButtonIcon()
        updateAlphabetKeys()
    }

    private fun updateCapsButtonIcon() {
        caps.img.apply {
            imageResource = when (capsState) {
                CapsState.None -> R.drawable.ic_capslock_none
                CapsState.Once -> R.drawable.ic_capslock_once
                CapsState.Lock -> R.drawable.ic_capslock_lock
            }
        }
    }

    private fun updateAlphabetKeys() {
        // Eric输入法：字母键改成了不带上滑提示的 Text 键，这里同时处理 Text 和 AltText
        textKeys.forEach {
            val str = (it.def as? KeyDef.Appearance.Text)?.displayText ?: return@forEach
            if (str.length != 1 || !str[0].isLetter() || str[0].code > 0x7f) return@forEach
            it.mainText.text = if (keepLettersUppercase) str.uppercase() else transformAlphabet(str)
        }
    }

    private fun updatePunctuationKeys() {
        textKeys.forEach {
            if (it is AltTextKeyView) {
                it.def as KeyDef.Appearance.AltText
                it.altText.text = transformPunctuation(it.def.altText)
            } else {
                it.def as KeyDef.Appearance.Text
                it.mainText.text = it.def.displayText.let { str ->
                    if (str[0].run { isLetter() || isWhitespace() }) return@forEach
                    transformPunctuation(str)
                }
            }
        }
    }

}