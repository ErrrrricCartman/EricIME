/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.2：9 键拼音筛选栏的计算
 */
package org.fcitx.fcitx5.android.input.keyboard

/**
 * 9 键拼音：Rime 的 t9 方案负责把数字解码成汉字，这里只负责左侧筛选栏——
 * 根据待输入编码里第一段连续数字，列出可能的拼音（如 94 → xi、yi、zi），
 * 用户点选后把这段数字换成拼音字母，让 Rime 按这个读音出字。
 */
object EricT9 {

    private val letterToDigit: Map<Char, Char> = buildMap {
        listOf("abc", "def", "ghi", "jkl", "mno", "pqrs", "tuv", "wxyz").forEachIndexed { i, s ->
            s.forEach { put(it, '2' + i) }
        }
    }

    /** 普通话全部合法音节，大致按常用程度排列（同一数字串下靠前的先显示） */
    private val syllables: List<String> = """
        de shi yi bu le zai ren you wo ta zhe ge zhong da guo shang wei ge men he
        di dao jiu ye hui ke dui sheng chu xia neng zi jia qu fa nian dong zuo shuo
        guan ming jian mei xiang kan zheng xue li ge shou xin hao qi tian san yao
        chang yong zhi xing gong ji jing fen lai mian ba ma na ni ne ai an ao
        a o e en er ou ang eng
        bo bai ban bang bao bei ben beng bi bian biao bie bin bing
        pa po pai pan pang pao pei pen peng pi pian piao pie pin ping pou pu
        mo me mai man mang mao mei men meng mi mian miao mie min ming miu mou mu
        fo fan fang fei feng fou fu
        dai dan dang dei den deng dia dian diao die ding diu dou du duan dun duo
        ta te tai tan tang tao teng ti tian tiao tie ting tong tou tu tuan tui tun tuo
        nai nan nang nao nei nen neng nia nian niang niao nie nin ning niu nong nou nu nuan nuo nv nve
        la lai lan lang lao lei leng lia lian liang liao lie lin ling liu long lou lu luan lun luo lv lve
        ga gai gan gang gao gei gen geng gou gu gua guai guang gui gun
        ka kai kan kang kao kei ken keng kong kou ku kua kuai kuan kuang kui kun kuo
        ha hai han hang hao hei hen heng hong hou hu hua huai huan huang hun huo
        jiang jiao jie jin jiong ju juan jue jun
        qia qian qiang qiao qie qin qing qiong qiu qu quan que qun
        xi xian xiao xie xiong xiu xu xuan xun
        zha zhai zhan zhao zhen zhou zhu zhua zhuai zhuan zhuang zhui zhun zhuo
        cha chai chan chao che chen cheng chi chong chou chuai chuan chuang chui chun chuo
        sha shai shan shao she shei shen shu shua shuai shuan shuang shui shun
        ra ran rang rao re ri rong rou ru rua ruan rui run ruo
        za zan zang zao ze zei zen zeng zong zou zu zuan zui zun
        ca cai can cang cao ce cen ceng ci cong cou cu cuan cui cun cuo
        sa sai san sang sao se sen seng si song sou su suan sui sun suo
        wa wai wan wang wen weng wu
        ya yan yang yin ying yo yu yuan yue yun
        chu zhang reng ei zhei ne
    """.trim().split(Regex("\\s+")).distinct()

    private val byDigits: Map<String, List<String>> = syllables.groupBy { toDigits(it) }

    fun toDigits(pinyin: String): String = pinyin.map { letterToDigit[it] ?: it }.joinToString("")

    /**
     * 从 Rime 的预编辑文字里取出还没转换的编码，例如「西 94 26」→「94'26」里的数字部分。
     * 预编辑由已选汉字 + 剩余编码组成，剩余编码只含字母、数字、分隔符和 Rime 插入的空格。
     */
    fun pendingCode(preedit: String): String {
        val tail = preedit.takeLastWhile { it.isAsciiCode() || it == ' ' || it == '\'' }
        return tail.filter { it != ' ' }
    }

    private fun Char.isAsciiCode() = this in 'a'..'z' || this in 'A'..'Z' || this in '0'..'9'

    /**
     * 第一段连续数字（前面已经确定成字母的拼音跳过）。返回 (起始下标, 数字串)，没有则返回 null。
     */
    fun firstDigitRun(code: String): Pair<Int, String>? {
        val start = code.indexOfFirst { it in '2'..'9' }
        if (start < 0) return null
        val run = code.substring(start).takeWhile { it in '2'..'9' }
        return start to run
    }

    /**
     * 筛选栏的拼音选项：优先列出能吃掉最长数字前缀的音节（两个字母以上），
     * 最后是首位数字键上的字母，按键面顺序（DEF 键是 d e f，不是 e d f）。
     */
    fun options(digits: String, limit: Int = 24): List<String> {
        if (digits.isEmpty()) return emptyList()
        val result = LinkedHashSet<String>()
        for (len in minOf(6, digits.length) downTo 2) {
            byDigits[digits.substring(0, len)]?.let { list -> result.addAll(list.filter { it.length > 1 }) }
        }
        val first = digits[0]
        letterToDigit.filterValues { it == first }.keys.sorted().forEach { result.add(it.toString()) }
        return result.take(limit)
    }

    /* ========== v0.3：预编辑显示拼音 ========== */

    /**
     * 当前是不是 9 键方案（Rime 的「中文九键」）。由 [KeyboardWindow] 在输入法变化时更新，
     * 候选栏据此隐藏拼音注释，预编辑据此把数字显示成拼音。
     */
    @Volatile
    var active = false

    /** 9 键方案的候选注释是拼音，候选栏里不显示 */
    val hideComment: Boolean get() = active

    private val firstLetter = mapOf(
        '2' to 'a', '3' to 'd', '4' to 'g', '5' to 'j', '6' to 'm', '7' to 'p', '8' to 't', '9' to 'w'
    )

    /** 候选注释里的拼音音节（雾凇 t9 的注释形如「ni hao」），不是拼音时返回空 */
    fun commentSyllables(comment: String): List<String> {
        val parts = comment.trim().split(Regex("[\\s']+")).filter { it.isNotEmpty() }
        if (parts.isEmpty() || parts.any { p -> p.any { it !in 'a'..'z' } }) return emptyList()
        return parts
    }

    /** 预编辑的显示：[text] 里 [underlineStart, underlineEnd) 是已经点选确定的拼音，要加下划线 */
    data class Display(val text: String, val underlineStart: Int, val underlineEnd: Int)

    /** 编码开头已经点选确定的拼音（字母和分隔符），如「zhuan'ni'7426」→「zhuan'ni'」 */
    private fun resolvedPart(code: String): String = code.takeWhile { it in 'a'..'z' || it == '\'' }

    /** 已经点选确定的拼音音节 */
    fun resolvedGroups(code: String): List<String> =
        resolvedPart(code).split('\'').filter { it.isNotEmpty() }

    /**
     * 第一个候选在左侧拼音栏对应的选项：能吃掉两位以上数字的音节（du），否则是音节的首字母（d）。
     * 和 rime-data/lua/eric_t9order.lua 的规则一致，那边保证第一个候选就是拼音栏优先的那一项。
     */
    fun topOption(code: String, comments: List<String>): String? {
        val run = firstDigitRun(code)?.second ?: return null
        val k = resolvedGroups(code).size
        val syl = comments.asSequence().map { commentSyllables(it) }.firstOrNull { it.size > k } ?: return null
        val s = syl[k]
        if (s.length >= 2 && run.startsWith(toDigits(s))) return s
        val c = s[0]
        return if (letterToDigit[c] == run[0]) c.toString() else null
    }

    /** 左侧拼音栏的选项：第一个候选对应的那一项排最前，预编辑、候选、拼音栏三者一致 */
    fun orderedOptions(code: String, comments: List<String>): List<String> {
        val run = firstDigitRun(code)?.second ?: return emptyList()
        val list = options(run)
        val top = topOption(code, comments) ?: return list
        return listOf(top) + (list - top)
    }

    /**
     * 把预编辑里还没转换的数字编码显示成拼音：例如「你 6442 6」配合候选的拼音注释「hao」
     * 显示成「你hao'm」。拼音以第一个候选为准（和左侧拼音栏第一项一致），
     * 同一个开头音节的候选里取能对上最多位编码的那个。下一个音节只打了开头时显示候选拼音的开头（zh、d），
     * 再对不上的数字显示成该键的第一个字母。已经点选确定的拼音照原样显示，加下划线。
     */
    fun display(preedit: String, comments: List<String>): Display {
        val tail = preedit.takeLastWhile { it.isAsciiCode() || it == ' ' || it == '\'' }
        val prefix = preedit.substring(0, preedit.length - tail.length)
        val code = tail.filter { it != ' ' }
        val resolved = resolvedPart(code)
        val groups = resolvedGroups(code)
        val digits = code.substring(resolved.length).filter { it != '\'' }
        val k = groups.size
        val out = groups.toMutableList()
        if (digits.isNotEmpty()) {
            val parsed = comments.map { commentSyllables(it) }.filter { it.size > k }
            val top = parsed.firstOrNull()
            val pool = if (top == null) emptyList() else parsed.filter { it[k] == top[k] }
            var best = emptyList<String>()
            var bestSyl = top
            var bestPos = 0
            for (syl in pool) {
                val got = mutableListOf<String>()
                var pos = 0
                for (s in syl.drop(k)) {
                    if (pos + s.length > digits.length) break
                    if (digits.substring(pos, pos + s.length) != toDigits(s)) break
                    got.add(s)
                    pos += s.length
                }
                if (pos > bestPos) {
                    best = got; bestSyl = syl; bestPos = pos
                    if (pos == digits.length) break
                }
            }
            out.addAll(best)
            if (bestPos < digits.length) {
                val rest = digits.substring(bestPos)
                // 下一个音节只打了开头（简拼）：用候选拼音的开头几个字母
                val next = bestSyl?.getOrNull(k + best.size).orEmpty()
                var n = 0
                while (n < next.length && n < rest.length && letterToDigit[next[n]] == rest[n]) n++
                out.add(next.substring(0, n) + rest.substring(n).map { firstLetter[it] ?: it }.joinToString("").lowercase())
            }
        }
        val text = prefix + out.joinToString("'")
        val ulEnd = prefix.length + groups.joinToString("'").length
        return Display(text, prefix.length, ulEnd)
    }

    /* ========== v1.1：拼音栏点选 ========== */

    /** 发给 Rime 的命令的起止标记（XK_F35），见 rime-data/lua/eric_t9edit.lua */
    const val CMD_KEY = 0xffe0

    /**
     * 最近一次点选：点的拼音和当时的拼音栏。全部点选完以后，拼音栏保留这一栏并高亮选中项（像讯飞）。
     */
    @Volatile
    var lastPick: Pair<String, List<String>>? = null

    /**
     * 拼音栏当前该显示什么。[highlight] 是高亮项（全部点选完时是最后点选的拼音），
     * 没在输入时返回 null。
     */
    data class Column(val items: List<String>, val highlight: Int)

    fun column(preedit: String, comments: List<String>): Column? {
        val code = pendingCode(preedit)
        if (code.isEmpty()) return null
        if (firstDigitRun(code) != null) return Column(orderedOptions(code, comments), -1)
        val last = resolvedGroups(code).lastOrNull() ?: return Column(emptyList(), -1)
        val pick = lastPick
        var items = if (pick != null && pick.first == last && last in pick.second) pick.second
        else options(toDigits(last))
        if (last !in items) items = listOf(last) + items
        return Column(items, items.indexOf(last))
    }

    /**
     * 置顶用的拼音编码：9 键时从候选注释取（「shi」「ni hao」→ nihao），取不到返回 null。
     */
    fun pinyinFromComment(comment: String): String? =
        commentSyllables(comment).joinToString("").takeIf { it.isNotEmpty() }
}
