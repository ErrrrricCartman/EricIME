/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.2：符号面板分类
 */
package org.fcitx.fcitx5.android.input.picker

import android.content.Context
import org.fcitx.fcitx5.android.input.picker.PickerData.Category
import org.fcitx.fcitx5.android.utils.appContext

/**
 * 符号面板分类：常用、中文、英文、数学、箭头、序号、单位、拼音、特殊。
 * 「常用」页的内容和顺序来自设置（空格分隔），没设置时用 [DEFAULT_COMMON]。
 * 数学、箭头、序号、特殊沿用 fcitx5-android 自带的符号表。
 */
object EricSymbols {

    private const val PREFS = "eric_keyboard"
    private const val KEY_COMMON = "common_symbols"

    const val DEFAULT_COMMON =
        "， 。 ？ ！ 、 ： ； “ ” ‘ ’ （ ） 《 》 【 】 …… —— · ～ ￥ @ # % & * + - = / _ ~ √ × ÷ ° ℃"

    private val chinese = arrayOf(
        "，", "。", "？", "！", "、", "：", "；", "……", "——", "·",
        "“", "”", "‘", "’", "（", "）", "《", "》", "〈", "〉",
        "【", "】", "「", "」", "『", "』", "〔", "〕", "［", "］",
        "｛", "｝", "～", "￥", "＠", "＃", "％", "＆", "＊", "＋",
        "－", "＝", "／", "＼", "｜", "＿", "〃", "々", "〇"
    )

    private val english = arrayOf(
        ",", ".", "?", "!", ":", ";", "'", "\"", "`", "...",
        "(", ")", "[", "]", "{", "}", "<", ">", "@", "#",
        "$", "%", "^", "&", "*", "-", "_", "+", "=", "/",
        "\\", "|", "~", "€", "£", "¥", "©", "®", "™", "§"
    )

    private val units = arrayOf(
        "℃", "℉", "°", "′", "″", "%", "‰", "‱", "￥", "$",
        "€", "£", "¢", "₩", "₽", "₹", "㎜", "㎝", "㎞", "㎡",
        "㎥", "㎎", "㎏", "㏄", "㎖", "㎗", "㎘", "㏑", "㏒", "㎐",
        "㎑", "㎒", "㎓", "㎾", "㎿", "㏈", "Ω", "μ", "№", "㏕"
    )

    private val pinyin = arrayOf(
        "ā", "á", "ǎ", "à", "ō", "ó", "ǒ", "ò", "ē", "é",
        "ě", "è", "ī", "í", "ǐ", "ì", "ū", "ú", "ǔ", "ù",
        "ǖ", "ǘ", "ǚ", "ǜ", "ü", "ê", "ń", "ň", "ǹ", "ḿ",
        "Ā", "Á", "Ǎ", "À", "Ō", "Ó", "Ǒ", "Ò", "Ē", "É",
        "Ě", "È", "Ī", "Í", "Ǐ", "Ì", "Ū", "Ú", "Ǔ", "Ù",
        "ㄅ", "ㄆ", "ㄇ", "ㄈ", "ㄉ", "ㄊ", "ㄋ", "ㄌ", "ㄍ", "ㄎ",
        "ㄏ", "ㄐ", "ㄑ", "ㄒ", "ㄓ", "ㄔ", "ㄕ", "ㄖ", "ㄗ", "ㄘ",
        "ㄙ", "ㄧ", "ㄨ", "ㄩ", "ㄚ", "ㄛ", "ㄜ", "ㄝ", "ㄞ", "ㄟ",
        "ㄠ", "ㄡ", "ㄢ", "ㄣ", "ㄤ", "ㄥ", "ㄦ"
    )

    private val prefs by lazy { appContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }

    var commonText: String
        get() = prefs.getString(KEY_COMMON, null)?.takeIf { it.isNotBlank() } ?: DEFAULT_COMMON
        set(value) {
            prefs.edit().putString(KEY_COMMON, value.trim()).apply()
        }

    fun commonSymbols(): Array<String> =
        commonText.split(Regex("\\s+")).filter { it.isNotEmpty() }.distinct().toTypedArray()

    /** fcitx5-android 原有的符号表，按标签取，取不到就返回空 */
    private fun builtin(label: String): Array<String> =
        PickerData.Symbol.firstOrNull { it.first.label == label }?.second ?: emptyArray()

    fun categories(): List<Pair<Category, Array<String>>> = listOf(
        Category("常用") to commonSymbols(),
        Category("中文") to chinese,
        Category("英文") to english,
        Category("数学") to builtin("±"),
        Category("箭头") to builtin("⇄"),
        Category("序号") to builtin("①"),
        Category("单位") to units,
        Category("拼音") to pinyin,
        Category("特殊") to builtin("◇")
    )
}
