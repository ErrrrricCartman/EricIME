/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v1.0：细胞词库导入（搜狗 .scel → Rime 词典）
 */
package org.fcitx.fcitx5.android.data.eric

import java.io.File

/**
 * 每导入一个 .scel，解析成「词<Tab>拼音」存到 Rime 用户目录的 `eric_cells/<名字>.txt`，
 * 再把所有词库（加上内置的补充读音）合并成一个 `eric_cells.dict.yaml`，由补丁挂成第二个拼音翻译器（全拼和 9 键都能用）。
 * 存在 Rime 用户目录里，所以「导出用户数据」会一起备份。改完要重新部署。
 */
object EricCells {

    class Dict(val name: String, val count: Int, val file: File)

    private val dir: File get() = File(EricRime.userDir, "eric_cells").also { it.mkdirs() }

    private val dictFile: File get() = File(EricRime.userDir, "eric_cells.dict.yaml")

    fun hasDict() = dictFile.exists()

    fun list(): List<Dict> = (dir.listFiles() ?: emptyArray())
        .filter { it.isFile && it.name.endsWith(".txt") }
        .sortedBy { it.name }
        .map { f -> Dict(f.name.removeSuffix(".txt"), f.useLines { l -> l.count { it.isNotBlank() } }, f) }

    /* ---------- .scel 解析 ---------- */

    class Parsed(val title: String, val words: List<Pair<String, String>>)

    /**
     * 搜狗细胞词库格式：
     * - 0x130 起是词库名（UTF-16LE）
     * - 0x1540 起是拼音表：4 字节头，之后每项「序号(2) 长度(2) 拼音(UTF-16LE)」
     * - 词表从 0x2628 开始（新版文件第 5 个字节是 0x45 时从 0x26C4 开始）：
     *   每组「同音词数(2) 拼音索引长度(2) 拼音索引…」，接着每个词「词长(2) 词(UTF-16LE) 扩展长度(2) 扩展」
     */
    fun parseScel(b: ByteArray): Parsed {
        require(b.size > 0x2628 && b[0] == 0x40.toByte() && b[1] == 0x15.toByte()) { "不是搜狗细胞词库（.scel）文件" }
        fun u16(i: Int) = (b[i].toInt() and 0xff) or ((b[i + 1].toInt() and 0xff) shl 8)
        fun str(off: Int, len: Int) = String(b, off, len, Charsets.UTF_16LE)
        val start = if (b[4] == 0x45.toByte()) 0x26C4 else 0x2628
        val title = str(0x130, 0x338 - 0x130).substringBefore('\u0000').trim()
        val py = HashMap<Int, String>()
        var p = 0x1540 + 4
        while (p + 4 <= start) {
            val idx = u16(p)
            val len = u16(p + 2)
            p += 4
            if (len <= 0 || p + len > start) break
            py[idx] = str(p, len)
            p += len
        }
        val out = ArrayList<Pair<String, String>>()
        p = start
        loop@ while (p + 4 <= b.size) {
            val same = u16(p)
            val pyLen = u16(p + 2)
            p += 4
            if (pyLen <= 0 || pyLen % 2 != 0 || p + pyLen > b.size) break
            val syl = (0 until pyLen / 2).map { py[u16(p + it * 2)].orEmpty() }
            p += pyLen
            val valid = syl.all { s -> s.isNotEmpty() && s.all { it in 'a'..'z' } }
            val pinyin = syl.joinToString(" ")
            for (k in 0 until same) {
                if (p + 2 > b.size) break@loop
                val wl = u16(p)
                p += 2
                if (p + wl > b.size) break@loop
                val word = str(p, wl).trim()
                p += wl
                if (p + 2 > b.size) break@loop
                val el = u16(p)
                p += 2 + el
                // 词的字数要和拼音音节数一致，否则 Rime 编译时会报错
                if (valid && word.isNotEmpty() && word.codePointCount(0, word.length) == syl.size) {
                    out += word to pinyin
                }
            }
        }
        require(out.isNotEmpty()) { "没有读出词条" }
        return Parsed(title, out)
    }

    /** 导入：存成 txt 并重新生成 Rime 词典。返回词库名 */
    fun import(bytes: ByteArray, fallbackName: String): Dict {
        val parsed = parseScel(bytes)
        val name = (parsed.title.ifBlank { fallbackName.removeSuffix(".scel") })
            .replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").take(40).ifBlank { "词库" }
        val f = File(dir, "$name.txt")
        f.writeText(parsed.words.joinToString("\n") { "${it.first}\t${it.second}" } + "\n")
        writeRimeDict()
        return Dict(name, parsed.words.size, f)
    }

    fun delete(name: String) {
        File(dir, "$name.txt").delete()
        writeRimeDict()
    }

    /**
     * 雾凇词库里缺的口语读音，随输入法内置（和细胞词库放在同一个词典里）。
     * 例如「那」在雾凇里只有 na，但很多人打 ne / nei（那个 nèige）。
     * 权重比「呢」低，打 ne 时「呢」仍在前面。
     */
    private val builtin = listOf(
        "那\tne\t100000",
        "那\tnei\t300000",
        "那个\tnei ge\t100000",
        "那些\tnei xie\t50000",
        "哪\tnei\t50000",
        "哪个\tnei ge\t50000",
    )

    /** 合并内置读音和所有已导入的词库 */
    fun writeRimeDict() {
        val seen = HashSet<String>()
        val lines = ArrayList<String>(builtin)
        list().forEach { d ->
            d.file.forEachLine { line ->
                val t = line.trim()
                if (t.isNotEmpty() && seen.add(t)) lines += "$t\t1"
            }
        }
        if (lines.isEmpty()) {
            dictFile.delete()
        } else {
            dictFile.writeText(buildString {
                appendLine("# 由 Eric输入法「细胞词库」自动生成，手动修改会被覆盖")
                appendLine("---")
                appendLine("name: eric_cells")
                appendLine("version: \"${System.currentTimeMillis()}\"")
                appendLine("sort: by_weight")
                appendLine("...")
                lines.forEach { appendLine(it) }
            })
        }
        EricRime.writeFuzzyPatch()
    }
}
