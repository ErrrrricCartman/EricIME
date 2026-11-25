/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.2：自研键盘用到的按键定义
 */
package org.fcitx.fcitx5.android.input.keyboard

import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.text.style.RelativeSizeSpan
import android.text.style.StyleSpan
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.core.FcitxKeyMapping
import org.fcitx.fcitx5.android.core.InputMethodEntry
import org.fcitx.fcitx5.android.core.KeySym
import org.fcitx.fcitx5.android.data.InputFeedbacks
import org.fcitx.fcitx5.android.data.theme.Theme
import org.fcitx.fcitx5.android.input.keyboard.KeyDef.Appearance.Border
import org.fcitx.fcitx5.android.input.keyboard.KeyDef.Appearance.Variant
import org.fcitx.fcitx5.android.input.picker.PickerWindow

/** fcitx 里的英文键盘输入法名 */
const val ERIC_IME_ENGLISH = "keyboard-us"

/** Rime 输入法名 */
const val ERIC_IME_RIME = "rime"

/** Rime 方案名（Rime 把方案名报告为 subMode），见 default.yaml 的 schema_list */
const val ERIC_SCHEMA_NAME_PINYIN = "雾凇拼音"
const val ERIC_SCHEMA_NAME_T9 = "中文九键"
const val ERIC_SCHEMA_NAME_JA = "日本語"

fun InputMethodEntry.ericIsRime() = uniqueName == ERIC_IME_RIME

fun InputMethodEntry.ericIsJapanese() = ericIsRime() && subMode.name == ERIC_SCHEMA_NAME_JA

/**
 * 中/英键的键面：当前语言加粗、用按键文字色，另一个用浅灰。日语模式显示「日/英」。
 */
fun ericLangLabel(ime: InputMethodEntry, theme: Theme): CharSequence {
    val active = ime.ericIsRime()
    val first = if (ime.ericIsJapanese()) "日" else "中"
    val dim = theme.candidateCommentColor
    val strong = theme.altKeyTextColor
    return SpannableStringBuilder().apply {
        fun part(s: String, on: Boolean, sizeScale: Float) {
            val start = length
            append(s)
            setSpan(ForegroundColorSpan(if (on) strong else dim), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (on) setSpan(StyleSpan(Typeface.BOLD), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            setSpan(RelativeSizeSpan(sizeScale), start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        part(first, active, if (active) 1f else 0.85f)
        part("/", false, 0.85f)
        part("英", !active, if (!active) 1f else 0.85f)
    }
}

/**
 * 中/英键的键面文字。按键默认的 [org.fcitx.fcitx5.android.input.AutoScaleTextView] 只画纯文本，
 * 显示不了「当前语言加粗」，所以把它隐藏，换一个普通 TextView 盖在上面。
 */
class EricLangLabel(private val key: TextKeyView) {
    private val label = android.widget.TextView(key.context).apply {
        isClickable = false
        isFocusable = false
        setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 18f)
        includeFontPadding = false
    }

    init {
        key.mainText.visibility = android.view.View.INVISIBLE
        key.addView(
            label,
            android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                android.view.Gravity.CENTER
            )
        )
    }

    fun update(ime: InputMethodEntry) {
        label.text = ericLangLabel(ime, key.theme)
    }
}

/**
 * 26 键字母键：键面只显示字母（不显示上滑提示），上滑出数字或符号，长按弹出备选。
 */
class EricAlphabetKey(
    val character: String,
    val swipe: String
) : KeyDef(
    Appearance.Text(
        displayText = character,
        textSize = 24f,
        percentWidth = 0.1f
    ),
    setOf(
        Behavior.Press(KeyAction.FcitxKeyAction(character)),
        Behavior.Swipe(KeyAction.FcitxKeyAction(swipe))
    ),
    arrayOf(
        Popup.AltPreview(character, swipe),
        Popup.Keyboard.Preset(character)
    )
)

class EricBackspaceKey(percentWidth: Float = 0.14f) : KeyDef(
    Appearance.Image(
        src = R.drawable.ic_eric_backspace,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
        viewId = R.id.button_backspace,
        soundEffect = InputFeedbacks.SoundEffect.Delete
    ),
    setOf(
        Behavior.Press(KeyAction.SymAction(KeySym(FcitxKeyMapping.FcitxKey_BackSpace))),
        Behavior.Repeat(KeyAction.SymAction(KeySym(FcitxKeyMapping.FcitxKey_BackSpace)))
    )
)

/** 功能键上的文字（123、符、ab） */
class EricFunctionTextKey(
    displayText: String,
    action: KeyAction,
    percentWidth: Float = 0.14f,
    textSize: Float = 18f,
    viewId: Int = -1
) : KeyDef(
    Appearance.Text(
        displayText = displayText,
        textSize = textSize,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
        viewId = viewId
    ),
    setOf(Behavior.Press(action))
)

fun ericNumberKey(percentWidth: Float = 0.14f) =
    EricFunctionTextKey("123", KeyAction.LayoutSwitchAction(NumberKeyboard.Name), percentWidth)

fun ericSymbolKey(percentWidth: Float = 0.14f) =
    EricFunctionTextKey("符", KeyAction.PickerSwitchAction(PickerWindow.Key.Symbol), percentWidth)

/** 底行的逗号、句号：中文模式下键面和上屏都是全角（由标点映射负责） */
class EricPunctuationKey(symbol: String, percentWidth: Float = 0.1f) : KeyDef(
    Appearance.Text(
        displayText = symbol,
        textSize = 22f,
        percentWidth = percentWidth
    ),
    setOf(Behavior.Press(KeyAction.FcitxKeyAction(symbol))),
    arrayOf(
        Popup.Preview(symbol),
        Popup.Keyboard.Preset(symbol)
    )
)

/** 空格键：键面是空格符号加一个小麦克风，左右滑动移动光标 */
class EricSpaceKey(percentWidth: Float = 0f) : KeyDef(
    Appearance.Image(
        src = R.drawable.ic_eric_space,
        percentWidth = percentWidth,
        border = Border.Special,
        viewId = R.id.button_space,
        soundEffect = InputFeedbacks.SoundEffect.SpaceBar
    ),
    setOf(
        Behavior.Press(KeyAction.SymAction(KeySym(FcitxKeyMapping.FcitxKey_space))),
        Behavior.LongPress(KeyAction.SpaceLongPressAction)
    )
)

/**
 * 中/英键：键面「中/英」，当前语言加粗加深，另一个变灰（由键盘在输入法变化时更新）。
 * 点按切换中英文，长按弹出语言菜单（中文 / English / 日本語 / 平片假名）。
 */
class EricLangKey(percentWidth: Float = 0.14f) : KeyDef(
    Appearance.Text(
        displayText = "中/英",
        textSize = 18f,
        textStyle = Typeface.NORMAL,
        percentWidth = percentWidth,
        variant = Variant.Alternative,
        viewId = R.id.button_eric_lang
    ),
    // 长按弹出文字菜单（fcitx 自带的弹出菜单只显示图标，几种语言分不清）
    setOf(
        Behavior.Press(KeyAction.EricLangToggleAction),
        Behavior.LongPress(KeyAction.EricLangMenuAction)
    )
)

/** v0.3：26 键上方的数字行。输入中按数字由 Rime 处理（选第几个候选），没在输入时直接上屏数字 */
class EricDigitKey(digit: String) : KeyDef(
    Appearance.Text(
        displayText = digit,
        textSize = 20f,
        percentWidth = 0.1f
    ),
    setOf(Behavior.Press(KeyAction.FcitxKeyAction(digit))),
    arrayOf(Popup.Preview(digit))
)

/** 9 键数字键：键面显示字母组（ABC），按下发送对应数字给 Rime 的 t9 方案 */
class EricT9Key(digit: Char, letters: String) : KeyDef(
    Appearance.Text(
        displayText = letters,
        textSize = 22f,
        percentWidth = 0.226f
    ),
    setOf(Behavior.Press(KeyAction.FcitxKeyAction(digit.toString())))
)

/** 9 键的 1 键（^_^）：输入中当分词符，没在输入时打开颜文字 */
class EricT9OneKey : KeyDef(
    Appearance.Text(
        displayText = "^_^",
        textSize = 20f,
        percentWidth = 0.226f,
        viewId = R.id.button_eric_t9_1
    ),
    setOf(Behavior.Press(KeyAction.EricT9OneAction))
)

/**
 * 9 键左侧筛选栏的占位键：不可见、不响应，实际内容由 [T9Keyboard] 覆盖在上面的列表显示。
 */
class EricT9PlaceholderKey : KeyDef(
    Appearance.Text(
        displayText = "",
        textSize = 1f,
        percentWidth = 0.16f,
        border = Border.Off
    ),
    emptySet()
)
