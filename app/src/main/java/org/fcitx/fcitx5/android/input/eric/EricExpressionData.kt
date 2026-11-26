/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：表情面板的数据（Emoji 分类、颜文字、最近使用）
 */
package org.fcitx.fcitx5.android.input.eric

import android.content.Context
import org.fcitx.fcitx5.android.input.picker.PickerData
import org.fcitx.fcitx5.android.utils.appContext

object EricExpressionData {

    /** 「最近使用」分类在分类栏里显示成时钟图标 */
    const val RECENT = "\u0000recent"

    private const val MAX_RECENT = 32
    private const val SEP = "\u0001"

    private val prefs by lazy { appContext.getSharedPreferences("eric_expression", Context.MODE_PRIVATE) }

    /** fcitx5-android 自带的 Emoji 表按 Unicode 分组排列，这里只换成中文分类名 */
    private val emojiNames = listOf("黄脸", "人物", "动植物", "食物", "出行", "活动", "物品", "符号", "旗帜")

    private val emoji: List<Pair<String, Array<String>>> by lazy {
        PickerData.Emoji.mapIndexed { i, (_, arr) -> (emojiNames.getOrNull(i) ?: "其他") to arr }
    }

    private fun list(s: String) = s.trim().split(Regex("\\s{2,}|\n")).map { it.trim() }
        .filter { it.isNotEmpty() }.toTypedArray()

    /** 颜文字：两个以上空格或换行分隔（颜文字里本身可能有单个空格） */
    private val kaomoji: List<Pair<String, Array<String>>> by lazy {
        listOf(
            "开心" to list(
                """
                (＾▽＾)  (*^▽^*)  ヾ(≧▽≦*)o  (≧∇≦)ﾉ  ٩(๑❛ᴗ❛๑)۶  (๑´ㅂ`๑)  (*´∀`)~♥  ヽ(✿ﾟ▽ﾟ)ノ
                (^_^)  (^o^)/  \(^o^)/  (●'◡'●)  ( •̀ ω •́ )✧  (๑˃̵ᴗ˂̵)و  o(^▽^)o  (☆▽☆)
                (๑•̀ㅂ•́)و✧  o(*￣▽￣*)ブ  (｡♥‿♥｡)  ✧*｡٩(ˊᗜˋ*)و✧*｡  (^_−)☆  (≧▽≦)
                """
            ),
            "卖萌" to list(
                """
                (｡･ω･｡)  (=^･ω･^=)  (✿◠‿◠)  (｡◕‿◕｡)  (〃'▽'〃)  ฅ^•ﻌ•^ฅ  (๑•́ ₃ •̀๑)  (｡>﹏<｡)
                (つ≧▽≦)つ  (っ´ω`c)  ʕ•ᴥ•ʔ  (*/ω＼*)  (´,,•ω•,,)♡  (≧ω≦)  (◕ᴗ◕✿)  ٩(｡•́‿•̀｡)۶
                (｡・∀・)ノ゛  (*≧ω≦)  (｡･ˇ_ˇ･｡)  (๑¯∀¯๑)  (⁄ ⁄•⁄ω⁄•⁄ ⁄)  (｡˘•ε•˘｡)
                """
            ),
            "无语" to list(
                """
                (￣▽￣)"  (-_-;)  (￣_￣|||)  ╮(╯▽╰)╭  ┑(￣Д ￣)┍  (・_・;)  (¬_¬)  ┐(´ー｀)┌
                (；一_一)  ...(⊙_⊙;)...  ( ´_ゝ`)  (゜-゜)  (－‸ლ)  (￣、￣)  ¯\_(ツ)_/¯  (=_=)
                (°ー°〃)  (￣ー￣)  (ーー;)  (￣ω￣;)  (；¬_¬)  ( ˘•ω•˘ )
                """
            ),
            "伤心" to list(
                """
                (T_T)  (╥﹏╥)  (；′⌒`)  (´；ω；`)  (ಥ_ಥ)  (。┰ω┰。)  (╯︵╰)  (つ﹏⊂)
                (ノへ￣、)  ･ﾟ･(｡>ω<｡)･ﾟ･  (இωஇ)  (｡•́︿•̀｡)  o(╥﹏╥)o  (；´д｀)ゞ  (π__π)  (ㄒoㄒ)
                (っ˘̩╭╮˘̩)っ  (ToT)  (´-ω-`)  (｡ŏ﹏ŏ)
                """
            ),
            "生气" to list(
                """
                (╬▔皿▔)╯  (｀Д´)  ヽ(#`Д´)ﾉ  (╯°□°）╯︵ ┻━┻  (ノ｀Д)ノ  (#｀皿´)  ٩(๑`^´๑)۶  (｀へ´)
                (｀ε´)  ヽ(`⌒´メ)ノ  (╬ Ò﹏Ó)  ┻━┻︵╰(‵□′)╯︵┻━┻  (╯‵□′)╯  (#`Д´)  (｀・ω・´)  (〃＞皿＜)
                """
            ),
            "惊讶" to list(
                """
                (⊙o⊙)  Σ(っ °Д °;)っ  (°ロ°)  (ﾟДﾟ*)ﾉ  w(ﾟДﾟ)w  (O_O)  (⊙ˍ⊙)  Σ(ﾟдﾟ;)
                (((ﾟДﾟ;)))  (*ﾟーﾟ)  (°□°)  ∑(O_O；)  ヽ(°〇°)ﾉ  (⊙﹏⊙)  (゜o゜;)  (ﾟoﾟ;
                """
            ),
            "问候" to list(
                """
                (｡･ω･)ﾉﾞ  ヾ(•ω•`)o  (^_^)/  ヾ(＾∇＾)  (｀・ω・´)ゞ  m(_ _)m  (＿ ＿*) Z z z  (￣o￣) . z Z
                (*￣3￣)╭  (づ￣ 3￣)づ  ( ˘ ³˘)♥  (ง •_•)ง  ᕦ(ò_óˇ)ᕤ  ┏(＾0＾)┛  (～￣▽￣)～  ♪(´▽｀)
                φ(゜▽゜*)♪  (。・ω・。)ﾉ♡  (￣▽￣)ノ  (^_^)v  ( ´ ▽ ` )ﾉ  (*￣▽￣)b
                """
            )
        )
    }

    fun categories(tab: EricExpressionWindow.Tab): List<Pair<String, Array<String>>> = when (tab) {
        EricExpressionWindow.Tab.Emoji -> emoji
        EricExpressionWindow.Tab.Kaomoji -> kaomoji
        // 符号分类和「常用」页的自定义内容沿用 v0.2 的 EricSymbols，每次打开都重新读取设置；
        // v1.1：「常用」页按使用次数从多到少排，次数相同的保持设置里的顺序
        EricExpressionWindow.Tab.Symbol -> org.fcitx.fcitx5.android.input.picker.EricSymbols.categories()
            .mapIndexed { i, (cat, arr) -> cat.label to if (i == 0) sortByUse(arr) else arr }
    }

    /* ---------- v1.1：符号使用次数 ---------- */

    private const val KEY_SYMBOL_COUNTS = "symbol_counts"

    /** 符号 → 使用次数，存成「符号<SEP>次数」一行一个 */
    private fun symbolCounts(): Map<String, Int> =
        prefs.getString(KEY_SYMBOL_COUNTS, null).orEmpty().split('\n').mapNotNull { line ->
            val parts = line.split(SEP)
            if (parts.size != 2) null else parts[1].toIntOrNull()?.let { parts[0] to it }
        }.toMap()

    /** 从符号页上屏一次记一次；无痕模式不记 */
    fun addSymbolUse(text: String) {
        if (org.fcitx.fcitx5.android.data.eric.EricTools.incognito) return
        val counts = symbolCounts().toMutableMap()
        counts[text] = (counts[text] ?: 0) + 1
        prefs.edit().putString(KEY_SYMBOL_COUNTS, counts.entries.joinToString("\n") { "${it.key}$SEP${it.value}" }).apply()
    }

    /** 稳定排序：用得多的在前，没用过的保持原顺序 */
    private fun sortByUse(arr: Array<String>): Array<String> {
        val counts = symbolCounts()
        if (counts.isEmpty()) return arr
        return arr.sortedByDescending { counts[it] ?: 0 }.toTypedArray()
    }

    private fun key(tab: EricExpressionWindow.Tab) = "recent_" + tab.name.lowercase()

    fun recent(tab: EricExpressionWindow.Tab): Array<String> =
        prefs.getString(key(tab), null)?.split(SEP)?.filter { it.isNotEmpty() }?.toTypedArray() ?: emptyArray()

    fun addRecent(tab: EricExpressionWindow.Tab, text: String) {
        val list = (listOf(text) + recent(tab).filter { it != text }).take(MAX_RECENT)
        prefs.edit().putString(key(tab), list.joinToString(SEP)).apply()
    }
}
