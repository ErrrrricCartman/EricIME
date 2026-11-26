/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2023 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.input.keyboard

import org.fcitx.fcitx5.android.core.KeyStates
import org.fcitx.fcitx5.android.core.KeySym
import org.fcitx.fcitx5.android.core.ScancodeMapping
import org.fcitx.fcitx5.android.input.picker.PickerWindow

sealed class KeyAction {

    data class FcitxKeyAction(
        val act: String,
        val code: Int = ScancodeMapping.charToScancode(act[0]),
        val states: KeyStates = KeyStates.Virtual
    ) : KeyAction()

    data class SymAction(val sym: KeySym, val states: KeyStates = KeyStates.Virtual) : KeyAction()

    data class CommitAction(val text: String) : KeyAction()

    data class CapsAction(val lock: Boolean) : KeyAction()

    data object QuickPhraseAction : KeyAction()

    data object UnicodeAction : KeyAction()

    data object LangSwitchAction : KeyAction()

    data object ShowInputMethodPickerAction : KeyAction()

    data class LayoutSwitchAction(val act: String = "") : KeyAction()

    data class MoveSelectionAction(val start: Int = 0, val end: Int = 0) : KeyAction()

    data class DeleteSelectionAction(val totalCnt: Int = 0) : KeyAction()

    data class PickerSwitchAction(val key: PickerWindow.Key? = null) : KeyAction()

    data object SpaceLongPressAction : KeyAction()

    /* ========== Eric输入法 ========== */

    /** 中/英键：中文 ⇄ 英文 */
    data object EricLangToggleAction : KeyAction()

    /** 中/英键长按：弹出语言菜单 */
    data object EricLangMenuAction : KeyAction()

    /** 语言菜单的选项：zh 中文、en 英文、ja 日语、kana 平假名 ⇄ 片假名 */
    data class EricLanguageAction(val lang: String) : KeyAction()

    /** 9 键左侧筛选栏选中一个拼音 */
    data class EricT9PinyinAction(val pinyin: String, val column: List<String> = emptyList()) : KeyAction()

    /** 9 键的 1 键：输入中作分词符，没在输入时打开颜文字 */
    data object EricT9OneAction : KeyAction()

    /** 切换中文 26 键 / 9 键 */
    data object EricToggleLayoutAction : KeyAction()
}
