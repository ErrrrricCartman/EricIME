/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.4：AI 与语音设置
 */
package org.fcitx.fcitx5.android.ui.main.settings.eric

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.preference.EditTextPreference
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import androidx.preference.SwitchPreferenceCompat
import kotlinx.coroutines.launch
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.ai.EricAi
import org.fcitx.fcitx5.android.data.eric.ai.EricAi.Provider
import org.fcitx.fcitx5.android.data.eric.ai.EricAi.Task
import org.fcitx.fcitx5.android.data.eric.ai.EricAi.Tier
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts
import org.fcitx.fcitx5.android.data.eric.ai.EricLlm
import org.fcitx.fcitx5.android.data.eric.ai.EricSecrets
import org.fcitx.fcitx5.android.data.eric.ai.LlmException
import org.fcitx.fcitx5.android.ui.common.PaddingPreferenceFragment
import org.fcitx.fcitx5.android.ui.main.MainViewModel
import org.fcitx.fcitx5.android.ui.main.settings.SettingsRoute
import org.fcitx.fcitx5.android.utils.navigateWithAnim
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 语音和 AI 共用一套提供商设置：
 * - Gemini：免费 / 付费两个 Key，免费层 429 时自动转付费（规则见需求文档「免费层用完自动转付费」）
 * - 阿里云百炼：OpenAI 兼容接口，一个 Key
 * API Key 用 Android Keystore 加密保存，不进「导出用户数据」的备份包。
 */
class AiFragment : PaddingPreferenceFragment() {

    private val viewModel: MainViewModel by activityViewModels()

    private lateinit var geminiCat: PreferenceCategory
    private lateinit var openaiCat: PreferenceCategory
    private lateinit var usagePref: Preference
    private lateinit var freeStatePref: Preference
    private lateinit var statsPref: Preference
    private lateinit var testPref: Preference

    private fun pref(title: String, summary: String? = null, onClick: (Preference.() -> Unit)? = null) =
        Preference(requireContext()).apply {
            isIconSpaceReserved = false
            isSingleLineTitle = false
            isPersistent = false
            this.title = title
            this.summary = summary
            onClick?.let { c -> setOnPreferenceClickListener { c(); true } }
        }

    private fun switch(title: String, summary: String, checked: Boolean, onChange: (Boolean) -> Unit) =
        SwitchPreferenceCompat(requireContext()).apply {
            isIconSpaceReserved = false
            isSingleLineTitle = false
            isPersistent = false
            this.title = title
            this.summary = summary
            isChecked = checked
            setOnPreferenceChangeListener { _, v -> onChange(v as Boolean); true }
        }

    /** 文字设置：summary 显示当前值（空时显示 emptyText） */
    private fun text(
        title: String,
        value: () -> String,
        emptyText: String,
        secret: Boolean = false,
        numeric: Boolean = false,
        hint: String? = null,
        id: String = title,
        onSave: (String) -> Unit
    ) = EditTextPreference(requireContext()).apply {
        // 对话框类的设置项必须有 key（弹框时按 key 找回这一项），而且全页唯一：
        // Gemini 和百炼都有「API 地址」「语音用的模型」，重名时弹框会找到另一个（隐藏的）那项
        key = "eric_ai_" + id
        isIconSpaceReserved = false
        isSingleLineTitle = false
        isPersistent = false
        this.title = title
        dialogTitle = title
        hint?.let { dialogMessage = it }
        fun refresh() {
            val v = value()
            summary = when {
                v.isEmpty() -> emptyText
                secret -> "已填写 ••••" + v.takeLast(4)
                else -> v
            }
            text = v
        }
        refresh()
        setOnBindEditTextListener { et ->
            et.isSingleLine = true
            et.inputType = when {
                secret -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                numeric -> InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
                else -> InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS or InputType.TYPE_TEXT_VARIATION_URI
            }
            et.setSelection(et.text.length)
        }
        setOnPreferenceChangeListener { _, v ->
            onSave((v as String).trim())
            refresh()
            refreshAll()
            false
        }
    }

    private fun thinkingList(title: String, task: Task) = ListPreference(requireContext()).apply {
        key = "eric_ai_think_" + task.name
        isIconSpaceReserved = false
        isPersistent = false
        this.title = title
        dialogTitle = title
        entries = EricAi.thinkingLevels.map { it.ifEmpty { "不传（用模型默认）" } }.toTypedArray()
        entryValues = EricAi.thinkingLevels.toTypedArray()
        value = EricAi.thinking(task)
        summary = value.ifEmpty { "不传（用模型默认）" }
        setOnPreferenceChangeListener { p, v ->
            EricAi.setThinking(task, v as String)
            p.summary = v.ifEmpty { "不传（用模型默认）" }
            true
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val ctx = requireContext()
        preferenceScreen = preferenceManager.createPreferenceScreen(ctx).apply {
            /* ---------- 基本 ---------- */
            category("基本") { cat ->
                cat.addPreference(switch("联网", "语音输入、AI 写作、输入翻译需要联网；关掉后只用本地输入", EricAi.netEnabled) {
                    EricAi.netEnabled = it
                })
                cat.addPreference(ListPreference(ctx).apply {
                    key = "eric_ai_provider"
                    isIconSpaceReserved = false
                    isPersistent = false
                    title = "提供商"
                    dialogTitle = title
                    entries = Provider.entries.map { it.label }.toTypedArray()
                    entryValues = Provider.entries.map { it.name }.toTypedArray()
                    value = EricAi.provider.name
                    summary = EricAi.provider.label + "（中国大陆用百炼）"
                    setOnPreferenceChangeListener { p, v ->
                        EricAi.provider = Provider.valueOf(v as String)
                        p.summary = EricAi.provider.label + "（中国大陆用百炼）"
                        refreshAll()
                        true
                    }
                })
                testPref = pref("测试连接", "用当前设置发一个很短的请求") { runTest() }
                cat.addPreference(testPref)
                cat.addPreference(switch(
                    "隐私锁",
                    "只对 Gemini 有效：打开后请求只走付费 Key，内容不会被用于改进 Google 的产品。键盘的 AI 面板里也能开关",
                    EricAi.privacyLock
                ) { EricAi.privacyLock = it })
            }

            /* ---------- Gemini ---------- */
            geminiCat = PreferenceCategory(ctx).apply { title = "Gemini"; isIconSpaceReserved = false }
            addPreference(geminiCat)
            geminiCat.addPreference(text("免费 Key", { EricSecrets.get(EricSecrets.GEMINI_FREE) }, "未填写：来自没开计费的 Google Cloud 项目", secret = true) {
                EricSecrets.set(EricSecrets.GEMINI_FREE, it)
            })
            geminiCat.addPreference(text("付费 Key", { EricSecrets.get(EricSecrets.GEMINI_PAID) }, "未填写：来自开了计费的项目，免费额度用完时自动切过去", secret = true) {
                EricSecrets.set(EricSecrets.GEMINI_PAID, it)
            })
            geminiCat.addPreference(switch(
                "免费额度用完自动转付费",
                "返回 429 时：每日额度用完则到太平洋时间 0 点前都走付费；每分钟限流只这一次走付费",
                EricAi.autoPaid
            ) { EricAi.autoPaid = it })
            freeStatePref = pref("免费额度状态") {
                if (!EricAi.freeAvailableNow()) {
                    EricAi.freeDisabledUntil = 0
                    refreshAll()
                }
            }
            geminiCat.addPreference(freeStatePref)
            geminiCat.addPreference(text("模型", { EricAi.geminiModel }, EricAi.DEFAULT_GEMINI_MODEL) { EricAi.geminiModel = it })
            geminiCat.addPreference(text("语音用的模型", { EricAi.geminiVoiceModel }, "留空：和上面一样") { EricAi.geminiVoiceModel = it })
            geminiCat.addPreference(thinkingList("思考等级 · 语音", Task.Voice))
            geminiCat.addPreference(thinkingList("思考等级 · 改写、翻译", Task.Text))
            geminiCat.addPreference(thinkingList("思考等级 · 生成、续写", Task.Generate))
            geminiCat.addPreference(text("API 地址", { EricAi.geminiBase }, EricAi.DEFAULT_GEMINI_BASE,
                hint = "一般不用改；用代理时填代理地址") { EricAi.geminiBase = it })

            /* ---------- 百炼 ---------- */
            openaiCat = PreferenceCategory(ctx).apply { title = "阿里云百炼（OpenAI 兼容）"; isIconSpaceReserved = false }
            addPreference(openaiCat)
            openaiCat.addPreference(text("API Key", { EricSecrets.get(EricSecrets.OPENAI) }, "未填写", secret = true) {
                EricSecrets.set(EricSecrets.OPENAI, it)
            })
            openaiCat.addPreference(text("API 地址", { EricAi.openaiBase }, EricAi.DEFAULT_OPENAI_BASE, id = "openai_base",
                hint = "Key 要和地址的地域对应。北京地域也可以用 https://{WorkspaceId}.cn-beijing.maas.aliyuncs.com/compatible-mode/v1") {
                EricAi.openaiBase = it
            })
            openaiCat.addPreference(text("语音用的模型", { EricAi.openaiVoiceModel }, EricAi.DEFAULT_OPENAI_VOICE, id = "openai_voice_model") { EricAi.openaiVoiceModel = it })
            openaiCat.addPreference(text("改写、翻译用的模型", { EricAi.openaiTextModel }, EricAi.DEFAULT_OPENAI_TEXT) { EricAi.openaiTextModel = it })
            openaiCat.addPreference(text("生成、续写用的模型", { EricAi.openaiGenerateModel }, EricAi.DEFAULT_OPENAI_GENERATE) { EricAi.openaiGenerateModel = it })
            openaiCat.addPreference(switch("关闭思考", "发 enable_thinking=false；模型不支持时自动去掉", EricAi.openaiNoThinking) {
                EricAi.openaiNoThinking = it
            })

            /* ---------- 用量与预算 ---------- */
            category("用量与预算") { cat ->
                cat.addPreference(text("每月付费预算（美元）", { EricAi.budgetUsd.toString() }, "不限", numeric = true,
                    hint = "Gemini 付费 Key 本月估算费用到这个数后停用付费 Key；0 表示不限") {
                    EricAi.budgetUsd = it.toFloatOrNull() ?: EricAi.budgetUsd
                })
                cat.addPreference(text("价格（美元 / 百万 token，输入,输出）", { "${EricAi.priceIn},${EricAi.priceOut}" }, "1.5,7.5",
                    hint = "用来估算付费用量，按模型的官方价格填") {
                    val parts = it.split(',', '，', ' ').mapNotNull { s -> s.trim().toFloatOrNull() }
                    if (parts.size >= 2) {
                        EricAi.priceIn = parts[0]; EricAi.priceOut = parts[1]
                    }
                })
                usagePref = pref("本月用量")
                cat.addPreference(usagePref)
            }

            /* ---------- 指令与统计 ---------- */
            category("AI 指令") { cat ->
                cat.addPreference(pref("编辑 AI 指令", "键盘 AI 面板里的按钮：改写、翻译、生成、回复建议、续写、提取信息…可以增删改") {
                    navigateWithAnim(SettingsRoute.EricAiPrompts)
                })
                cat.addPreference(pref("恢复默认指令", "删掉自己改过的，回到内置的那一套") {
                    AlertDialog.Builder(ctx)
                        .setTitle("恢复默认指令")
                        .setMessage("自己添加和修改的指令都会被删掉。")
                        .setPositiveButton(android.R.string.ok) { _, _ -> EricAiPrompts.resetDefaults() }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                })
                statsPref = pref("使用统计") {
                    AlertDialog.Builder(ctx)
                        .setTitle("清空使用统计")
                        .setMessage("统计只在本机计数（次数和采用比例），不记内容。确定清空？")
                        .setPositiveButton(android.R.string.ok) { _, _ -> EricAi.clearStats(); refreshAll() }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                }
                cat.addPreference(statsPref)
            }
        }
        refreshAll()
    }

    /** PreferenceCategory 要先加到 screen 上才能往里加东西 */
    private fun androidx.preference.PreferenceScreen.category(title: String, block: (PreferenceCategory) -> Unit): PreferenceCategory {
        val cat = PreferenceCategory(context).apply {
            this.title = title
            isIconSpaceReserved = false
        }
        addPreference(cat)
        block(cat)
        return cat
    }

    private fun tokens(n: Long) = if (n >= 10_000) "%.1f 万".format(Locale.ROOT, n / 10_000.0) else n.toString()

    private fun refreshAll() {
        if (!::geminiCat.isInitialized) return
        val gemini = EricAi.provider == Provider.Gemini
        geminiCat.isVisible = gemini
        openaiCat.isVisible = !gemini
        freeStatePref.summary = if (EricAi.freeAvailableNow()) "可用" else
            "每日额度已用完，停用到 " + SimpleDateFormat("M月d日 HH:mm", Locale.ROOT).format(Date(EricAi.freeDisabledUntil)) + "（点一下立即恢复尝试）"
        usagePref.summary = if (gemini) {
            val paid = EricAi.monthUsage(Tier.Paid)
            val free = EricAi.monthUsage(Tier.Free)
            "付费：约 $%.3f（输入 %s、输出 %s token，%d 次）\n免费：%d 次（今天 %d 次）".format(
                Locale.ROOT, EricAi.monthPaidCostUsd(), tokens(paid.inTokens), tokens(paid.outTokens), paid.calls,
                free.calls, EricAi.todayCalls(Tier.Free)
            ) + (if (EricAi.overBudget()) "\n已达到本月预算，付费 Key 停用" else "")
        } else {
            val u = EricAi.monthUsage(Tier.Single)
            "百炼：输入 %s、输出 %s token，%d 次（今天 %d 次）".format(
                Locale.ROOT, tokens(u.inTokens), tokens(u.outTokens), u.calls, EricAi.todayCalls(Tier.Single)
            )
        }
        val stats = EricAi.stats()
        statsPref.summary = if (stats.isEmpty()) "还没有使用记录（点一下可清空）" else stats.joinToString("\n") { (name, used, adopted) ->
            val rate = if (used > 0) adopted * 100 / used else 0
            "$name：使用 $used 次，直接采用 $adopted 次（$rate%）"
        }
    }

    private fun runTest() {
        testPref.summary = "测试中…"
        lifecycleScope.launch {
            testPref.summary = try {
                EricLlm.test()
            } catch (e: LlmException) {
                "失败：${e.message}"
            } catch (e: Exception) {
                "失败：${e.message ?: e.javaClass.simpleName}"
            }
            refreshAll()
        }
    }

    override fun onResume() {
        super.onResume()
        refreshAll()
    }

    override fun onStart() {
        super.onStart()
        viewModel.setToolbarTitle(getString(R.string.eric_ai_settings))
    }
}
