/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法：Rime（雾凇拼音）相关的用户配置
 */
package org.fcitx.fcitx5.android.data.eric

import android.content.Context
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import org.fcitx.fcitx5.android.core.Action
import org.fcitx.fcitx5.android.core.FcitxAPI
import org.fcitx.fcitx5.android.core.data.DataManager
import org.fcitx.fcitx5.android.utils.appContext
import timber.log.Timber
import java.io.File

/**
 * 管理两类用户配置，保存后都需要调用 [deploy] 让 Rime 重新部署：
 * - 模糊音：生成 `rime_ice.custom.yaml`，往雾凇方案的 speller/algebra 末尾追加 derive 规则
 * - 自定义词语：生成用户目录下的 `custom_phrase.txt`（雾凇默认短语 + 用户词条）
 */
object EricRime {

    /** 雾凇拼音的方案 ID */
    const val SCHEMA_ID = "rime_ice"

    /** Rime 插件在 fcitx 里的 addon 名，用于触发部署 */
    private const val RIME_ADDON = "rime"

    private const val PREFS_NAME = "eric_rime"
    private const val PREF_FUZZY_PREFIX = "fuzzy_"

    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true }

    private val prefs by lazy { appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }

    /** Rime 用户数据目录，与设置页「RIME 用户数据目录」一致 */
    val userDir: File
        get() = File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "data/rime")
            .also { it.mkdirs() }

    /** 插件安装到主程序数据目录里的雾凇共享数据 */
    private val sharedDir: File
        get() = File(DataManager.dataDir, "usr/share/rime-data")

    /* ========== 模糊音 ========== */

    /**
     * 每一项是一对双向模糊音。规则写法参考雾凇方案 speller/algebra 中注释掉的模糊音示例。
     */
    enum class Fuzzy(val label: String, val example: String, val rules: List<String>) {
        AN_ANG("an ↔ ang", "fan / fang", listOf("derive/an$/ang/", "derive/ang$/an/")),
        EN_ENG("en ↔ eng", "chen / cheng", listOf("derive/en$/eng/", "derive/eng$/en/")),
        IN_ING("in ↔ ing", "lin / ling", listOf("derive/in$/ing/", "derive/ing$/in/")),
        Z_ZH("z ↔ zh", "zi / zhi", listOf("derive/^zh/z/", "derive/^z([^h])/zh$1/")),
        C_CH("c ↔ ch", "ci / chi", listOf("derive/^ch/c/", "derive/^c([^h])/ch$1/")),
        S_SH("s ↔ sh", "si / shi", listOf("derive/^sh/s/", "derive/^s([^h])/sh$1/")),
        N_L("n ↔ l", "nan / lan", listOf("derive/^n/l/", "derive/^l/n/")),
        F_H("f ↔ h", "fu / hu", listOf("derive/^f/h/", "derive/^h/f/")),
        R_L("r ↔ l", "ran / lan", listOf("derive/^r/l/", "derive/^l/r/"));

        val prefKey: String get() = PREF_FUZZY_PREFIX + name.lowercase()
    }

    fun isFuzzyEnabled(f: Fuzzy): Boolean = prefs.getBoolean(f.prefKey, false)

    fun setFuzzyEnabled(f: Fuzzy, enabled: Boolean) {
        prefs.edit().putBoolean(f.prefKey, enabled).apply()
    }

    /* ---------- 常见误按纠错（v0.2） ---------- */

    /**
     * 雾凇自带 ign→ing、hzi→zhi 等纠错；这里补上它注释掉的旧式拼写：uen→un、uei→ui、iou→iu。
     */
    private val correctionRules = listOf("derive/un$/uen/", "derive/ui$/uei/", "derive/iu$/iou/")

    private const val PREF_CORRECTION = "correction"

    var correctionEnabled: Boolean
        get() = prefs.getBoolean(PREF_CORRECTION, true)
        set(value) {
            prefs.edit().putBoolean(PREF_CORRECTION, value).apply()
        }

    /* ---------- 9 键方案（v0.2） ---------- */

    /** 雾凇 9 键方案的 ID */
    const val T9_SCHEMA_ID = "t9"

    /**
     * 雾凇 t9.schema.yaml 的拼写规则（数字映射在最后）。模糊音和纠错规则必须放在数字映射之前，
     * 所以 9 键的补丁要整段替换 speller/algebra，雾凇更新时这里要同步。
     */
    private val t9BaseAlgebra = listOf(
        "abbrev/^([a-z]).+$/$1/",
        "abbrev/^([zcs]h).+$/$1/",
        "derive/^([nl])ve$/$1ue/",
        "derive/^([jqxy])u/$1v/",
        "derive/un$/uen/",
        "derive/ui$/uei/",
        "derive/iu$/iou/",
        "derive/([aeiou])ng$/$1gn/",
        "derive/([dtngkhrzcs])o(u|ng)$/$1o/",
        "derive/ong$/on/",
        "derive/ao$/oa/",
        "derive/([iu])a(o|ng?)$/a$1$2/",
        "derive/[abc]/2/",
        "derive/[def]/3/",
        "derive/[hgi]/4/",
        "derive/[jkl]/5/",
        "derive/[omn]/6/",
        "derive/[pqrs]/7/",
        "derive/[tuv]/8/",
        "derive/[wxyz]/9/"
    )

    /**
     * v0.3：最近选过的候选排第一（见 rime-data/lua/eric_recent.lua）。
     * 放在过滤器末尾，排序在雾凇的 Emoji、去重等处理之后再调整。
     */
    private const val RECENT_FILTER = "lua_filter@*eric_recent"

    /** v0.3：快捷短语（见 rime-data/lua/eric_phrase.lua 和 [EricPhrases]） */
    private const val PHRASE_TRANSLATOR = "lua_translator@*eric_phrase"

    /**
     * 把当前模糊音 / 纠错开关写成 Rime 补丁文件（全拼和 9 键各一份），
     * 同时挂上「最近选过的排第一」过滤器。
     */
    fun writeFuzzyPatch() {
        val cells = EricCells.hasDict()
        val fuzzyRules = Fuzzy.entries.filter { isFuzzyEnabled(it) }.flatMap { it.rules }
        val rules = (fuzzyRules + if (correctionEnabled) correctionRules else emptyList()).distinct()
        val t9Algebra = fuzzyRules.distinct() + t9BaseAlgebra
        writeHelperSchemas(t9Algebra, cells)
        // 全拼：追加到雾凇规则末尾
        File(userDir, "$SCHEMA_ID.custom.yaml").writeText(buildString {
            appendLine(GENERATED_HEADER)
            appendLine("patch:")
            if (rules.isNotEmpty()) {
                // "/+" 表示追加到列表末尾，保留雾凇原有的简拼等规则
                appendLine("  \"speller/algebra/+\":")
                rules.forEach { appendLine("    - \"$it\"") }
            }
            // v1.3：雾凇的 corrector 会清掉拼音注释，所以先在最前面记下每个候选是不是完全匹配，
            // 最后再排序（见 rime-data/lua/eric_exact.lua）
            appendLine("  \"engine/filters/@before 0\": \"$EXACT_MARK\"")
            appendLine("  \"engine/filters/+\":")
            appendLine("    - \"$EXACT_FILTER\"")
            appendLine("    - \"$RECENT_FILTER\"")
            appendLine("  \"engine/translators/+\":")
            appendLine("    - \"$PHRASE_TRANSLATOR\"")
            if (cells) appendLine("    - \"script_translator@eric_cells\"")
            if (cells) {
                // 额外的词典要挂在「依赖方案」上才会被部署编译（雾凇的英文词库 melt_eng 也是这样）
                appendLine("  \"schema/dependencies/+\":")
                appendLine("    - eric_cells")
                appendCellsNode(prism = null)
            }
        })
        // 9 键：模糊音放在数字映射之前（9 键方案自带了纠错规则）
        File(userDir, "$T9_SCHEMA_ID.custom.yaml").writeText(buildString {
            appendLine(GENERATED_HEADER)
            appendLine("patch:")
            appendLine("  \"speller/algebra\":")
            t9Algebra.forEach { appendLine("    - \"$it\"") }
            // v0.3：保留候选的拼音注释（雾凇 t9 默认如此）。键盘用它把预编辑的数字显示成拼音、
            // 给候选置顶找拼音编码；候选栏里不显示这个注释（见 EricT9.hideComment）
            // v1.1：拼音栏点选 / 删除键撤销点选在 Rime 里直接改输入串（放在最前面，先于 Rime 自己的退格处理）
            appendLine("  \"engine/processors/@before 0\": \"$T9_EDIT\"")
            appendLine("  \"engine/filters/+\":")
            appendLine("    - \"$EXACT_FILTER\"")
            appendLine("    - \"$RECENT_FILTER\"")
            appendLine("    - \"$T9_ORDER\"")
            appendLine("  \"engine/translators/+\":")
            appendLine("    - \"$PHRASE_TRANSLATOR\"")
            appendLine("    - \"$T9_TAIL\"")
            if (cells) appendLine("    - \"script_translator@eric_cells\"")
            if (cells) {
                appendLine("  \"schema/dependencies/+\":")
                appendLine("    - eric_cells_t9")
            }
            // 9 键的拼写规则不同，细胞词库的 prism 要单独起名，不能和全拼共用
            if (cells) appendCellsNode(prism = "eric_cells_t9")
        })
    }

    /** v1.0：9 键最后一个音节只打声母时补出整词（926943646 → 验证码），见 rime-data/lua/eric_t9tail.lua */
    private const val T9_TAIL = "lua_translator@*eric_t9tail"

    /** v1.1：9 键拼音栏点选 / 撤销（rime-data/lua/eric_t9edit.lua），键盘用 F35 包住命令发过来 */
    private const val T9_EDIT = "lua_processor@*eric_t9edit"

    /** v1.3：完全匹配的候选排在模糊音 / 纠错 / 补全前面，见 rime-data/lua/eric_exact.lua */
    private const val EXACT_FILTER = "lua_filter@*eric_exact"
    private const val EXACT_MARK = "lua_filter@*eric_exact@mark"

    /** v1.1：第一个候选和拼音栏第一项一致（按一个 3 先出 d 的字），见 rime-data/lua/eric_t9order.lua */
    private const val T9_ORDER = "lua_filter@*eric_t9order"

    private const val T9_ALPHABET = "zyxwvutsrqponmlkjihgfedcbaZYXWVUTSRQPONMLKJIHGFEDCBA9876543210="

    /**
     * 只为编译词典 / prism 存在的辅助方案（不在方案列表里，挂在 schema/dependencies 上）：
         * - eric_cells / eric_cells_t9：细胞词库（含内置补充读音），全拼和 9 键各一份 prism
     */
    private fun writeHelperSchemas(t9Algebra: List<String>, cells: Boolean) {
        fun t9Speller(extraFirst: List<String>) = buildString {
            appendLine("speller:")
            appendLine("  alphabet: $T9_ALPHABET")
            appendLine("  initials: $T9_ALPHABET")
            appendLine("  delimiter: \" '\"")
            appendLine("  algebra:")
            (extraFirst + t9Algebra).forEach { appendLine("    - \"$it\"") }
        }
        fun schema(id: String, name: String, body: String) {
            File(userDir, "$id.schema.yaml").writeText(buildString {
                appendLine("# 由 Eric输入法自动生成，手动修改会被覆盖")
                appendLine("schema:")
                appendLine("  schema_id: $id")
                appendLine("  name: $name")
                appendLine("  version: \"1\"")
                appendLine("engine:")
                appendLine("  translators:")
                appendLine("    - script_translator")
                append(body)
            })
        }
        if (cells) {
            schema("eric_cells", "Eric 细胞词库", buildString {
                appendLine("speller:")
                appendLine("  __include: rime_ice.schema.yaml:/speller")
                appendLine("translator:")
                appendLine("  dictionary: eric_cells")
            })
            schema("eric_cells_t9", "Eric 细胞词库（9 键）", t9Speller(emptyList()) + buildString {
                appendLine("translator:")
                appendLine("  dictionary: eric_cells")
                appendLine("  prism: eric_cells_t9")
            })
        }
    }

    /** v1.0：细胞词库（见 [EricCells]）翻译器的配置，排序略低于雾凇主词库 */
    private fun StringBuilder.appendCellsNode(prism: String?) {
        appendLine("  eric_cells:")
        appendLine("    dictionary: eric_cells")
        if (prism != null) appendLine("    prism: $prism")
        appendLine("    enable_user_dict: false")
        appendLine("    enable_sentence: false")
        appendLine("    enable_completion: false")
        appendLine("    initial_quality: 1")
        if (prism != null) appendLine("    spelling_hints: 50")
    }

    /**
     * 补丁和短语文件格式的版本。改了生成规则就加一，升级后会重新生成并部署一次。
     * 12：v1.2 换成筛掉生僻词的词库（scripts/eric_filter_dicts.py），要重新编译词典
     * 13：v1.3 加了 eric_exact 过滤器（完全匹配优先）
     */
    private const val PATCH_VERSION = 13
    private const val PREF_PATCH_VERSION = "patch_version"

    /** 启动时发现补丁要更新：fcitx 就绪后做一次完整部署（见 Fcitx.ericDeployMissingSchemas） */
    @Volatile
    var deployRequested = false

    /** 首次启动 / 升级时生成补丁，保证纠错等默认生效；之后由设置页负责 */
    fun ensureSpellerPatch() {
        runCatching {
            val version = prefs.getInt(PREF_PATCH_VERSION, 0)
            if (version != PATCH_VERSION || !File(userDir, "$T9_SCHEMA_ID.custom.yaml").exists()) {
                // v1.0：补充读音词典（如「那」的 ne / nei）+ 细胞词库，写完会顺带生成补丁
                EricCells.writeRimeDict()
                writeCustomPhrase(loadWords())
                prefs.edit().putInt(PREF_PATCH_VERSION, PATCH_VERSION).apply()
                // 全新安装时 Rime 自己会做首次部署；升级的才需要主动部署
                if (version != 0 || File(userDir, "build").exists()) deployRequested = true
            }
        }.onFailure { Timber.w(it, "Failed to prepare speller patch") }
    }

    private const val GENERATED_HEADER = "# 由 Eric输入法「模糊音」设置页自动生成，手动修改会被覆盖"

    /* ========== 自定义词语 ========== */

    @Serializable
    data class Word(val text: String, val code: String, val weight: Int = 0) {
        /** 写入 Rime 文本词典的一行：词汇<Tab>编码[<Tab>权重] */
        fun toTsv(): String = if (weight > 0) "$text\t$code\t$weight" else "$text\t$code"
    }

    private val wordsFile: File
        get() = File(appContext.filesDir, "eric_custom_words.json")

    fun loadWords(): List<Word> = runCatching {
        if (!wordsFile.exists()) emptyList()
        else json.decodeFromString<List<Word>>(wordsFile.readText())
    }.onFailure { Timber.w(it, "Failed to load custom words") }.getOrDefault(emptyList())

    /** 候选置顶（v0.2）：放到自定义词语最前面，同词同编码的旧条目去掉 */
    fun pinWord(text: String, code: String) {
        val words = loadWords().filterNot { it.text == text && it.code == code }
        saveWords(listOf(Word(text, code)) + words)
    }

    fun saveWords(words: List<Word>) {
        wordsFile.writeText(json.encodeToString(words))
        writeCustomPhrase(words)
    }

    /**
     * 用户目录的 custom_phrase.txt 会覆盖共享目录里雾凇自带的那份，
     * 所以这里把雾凇默认内容原样保留，再把用户词条放在最前面（同编码时排在前面）。
     */
    private fun writeCustomPhrase(words: List<Word>) {
        val shared = File(sharedDir, "custom_phrase.txt")
        val defaultLines = if (shared.exists()) shared.readLines() else listOf(
            "# Rime table",
            "# coding: utf-8",
            "#@/db_name\tcustom_phrase.txt",
            "#@/db_type\ttabledb",
            "#"
        )
        // 雾凇文件的结构：注释头（以 # 开头的行）+ 数据行
        val header = defaultLines.takeWhile { it.startsWith("#") || it.isBlank() }
        val data = defaultLines.drop(header.size)
        val out = buildList {
            addAll(header)
            words.forEach { add(it.toTsv()) }
            add("")
            addAll(data)
        }
        File(userDir, "custom_phrase.txt").writeText(out.joinToString("\n") + "\n")
        writeT9CustomPhrase(words)
    }

    /**
     * v0.3：9 键方案的自定义短语（编码是数字）。用户词条按拼音换算成数字，
     * 这样在 26 键里加的词语、置顶，在 9 键里同样生效。
     */
    private fun writeT9CustomPhrase(words: List<Word>) {
        val shared = File(sharedDir, "custom_phrase_t9.txt")
        val defaultLines = if (shared.exists()) shared.readLines() else listOf(
            "# Rime table",
            "# coding: utf-8",
            "#@/db_name\tcustom_phrase_t9.txt",
            "#@/db_type\ttabledb",
            "#"
        )
        val header = defaultLines.takeWhile { it.startsWith("#") || it.isBlank() }
        val data = defaultLines.drop(header.size)
        val out = buildList {
            addAll(header)
            words.forEach { w ->
                val digits = org.fcitx.fcitx5.android.input.keyboard.EricT9.toDigits(w.code)
                add(w.copy(code = digits).toTsv())
            }
            add("")
            addAll(data)
        }
        File(userDir, "custom_phrase_t9.txt").writeText(out.joinToString("\n") + "\n")
    }

    /**
     * Rime 只从用户目录读取 custom_phrase.txt。用户还没保存过自定义词语时，
     * 先生成一份（只含雾凇默认短语），保证雾凇自带的短语从一开始就生效。
     * 在 fcitx 启动、Rime 部署之前调用。
     */
    fun ensureUserCustomPhrase() {
        runCatching {
            if (!File(userDir, "custom_phrase.txt").exists()) writeCustomPhrase(loadWords())
        }.onFailure { Timber.w(it, "Failed to prepare custom_phrase.txt") }
    }

    /** 从文本导入：每行「词汇<Tab>编码[<Tab>权重]」，也接受空格分隔；# 开头的行跳过 */
    fun parseWords(text: String): List<Word> = text.lineSequence()
        .map { it.trim() }
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val parts = if ('\t' in line) line.split('\t') else line.split(Regex("\\s+"))
            if (parts.size < 2) return@mapNotNull null
            val code = parts[1].filter { it.isLetter() }.lowercase()
            if (parts[0].isBlank() || code.isEmpty()) return@mapNotNull null
            Word(parts[0], code, parts.getOrNull(2)?.toIntOrNull() ?: 0)
        }
        .toList()

    fun exportWords(words: List<Word>): String = buildString {
        appendLine("# Eric输入法 自定义词语")
        appendLine("# 格式：词汇<Tab>编码<Tab>权重（权重可省略）")
        words.forEach { appendLine(it.toTsv()) }
    }

    /* ========== 方案切换（v0.2） ========== */

    private fun findAction(actions: Array<Action>?, match: (Action) -> Boolean): Action? {
        actions?.forEach {
            if (!it.isSeparator && match(it)) return it
            findAction(it.menu, match)?.let { found -> return found }
        }
        return null
    }

    /**
     * 通过 fcitx 状态栏里 Rime 的方案菜单切换方案（[schemaName] 是方案的显示名，如「中文九键」）。
     * 需要在 Rime 已是当前输入法时调用。
     * @return 找到并切换了返回 true
     */
    suspend fun selectSchema(fcitx: FcitxAPI, schemaName: String): Boolean {
        val action = findAction(fcitx.statusArea()) { it.shortText == schemaName }
        if (action != null) {
            fcitx.activateAction(action.id)
            return true
        }
        // 方案还没编译好时，Rime 菜单里显示的是方案 ID 而不是名字（例如首次部署中途进程被杀）。
        // 这时重新部署一次，每个进程只做一次，避免反复部署
        val id = schemaIdOf(schemaName) ?: return false
        if (findAction(fcitx.statusArea()) { it.shortText == id } != null && !redeployRequested) {
            redeployRequested = true
            Timber.w("Eric: schema $id not deployed, redeploying")
            deploy(fcitx)
        }
        return false
    }

    private var redeployRequested = false

    private fun schemaIdOf(name: String): String? = when (name) {
        "雾凇拼音" -> SCHEMA_ID
        "中文九键" -> T9_SCHEMA_ID
        "日本語" -> "jp_kana"
        else -> null
    }

    /** 日语方案里切换平假名 / 片假名（方案开关在状态栏里显示为当前状态） */
    suspend fun toggleKana(fcitx: FcitxAPI): Boolean {
        // 开关在状态栏里显示为「ひらがな → カタカナ」这样的形式
        val action = findAction(fcitx.statusArea()) {
            it.menu.isNullOrEmpty() && (it.shortText.contains("ひらがな") || it.shortText.contains("カタカナ"))
        } ?: return false
        fcitx.activateAction(action.id)
        return true
    }

    /* ========== 部署 ========== */

    /** 让 Rime 重新部署。词库较大时手机上可能需要几十秒，期间输入法会有部署提示 */
    suspend fun deploy(fcitx: FcitxAPI) {
        fcitx.setAddonSubConfig(RIME_ADDON, "deploy")
    }
}
