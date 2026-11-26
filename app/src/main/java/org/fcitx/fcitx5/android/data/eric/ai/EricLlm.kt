/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.4：大模型提供商接口（Gemini 原生 / OpenAI 兼容），流式返回
 */
package org.fcitx.fcitx5.android.data.eric.ai

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.fcitx.fcitx5.android.data.eric.ai.EricAi.Provider
import org.fcitx.fcitx5.android.data.eric.ai.EricAi.Task
import org.fcitx.fcitx5.android.data.eric.ai.EricAi.Tier
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.IOException
import java.net.Inet4Address
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

class LlmRequest(
    val task: Task,
    val system: String,
    val user: String,
    /** 16kHz 单声道 WAV，只有语音任务有 */
    val audioWav: ByteArray? = null,
    /** 需要结构化 JSON 输出时的字段名（值都是字符串） */
    val jsonFields: List<String>? = null,
    /** 隐私锁：只走付费 Key */
    val privacy: Boolean = false
)

class LlmResult(val text: String, val tier: Tier)

/** 给用户看的错误；partial 是出错前已经生成的内容 */
class LlmException(message: String, val partial: String = "") : Exception(message)

object EricLlm {

    /** 流式请求。onDelta 在主线程收到「到目前为止的全部文字」 */
    suspend fun run(req: LlmRequest, onDelta: (String, Tier) -> Unit): LlmResult {
        if (!EricAi.netEnabled) throw LlmException("联网总开关已关闭（设置 → AI 与语音）")
        if (EricAi.incognito) throw LlmException("无痕模式下语音和 AI 不可用")
        return when (EricAi.provider) {
            Provider.Gemini -> gemini(req, onDelta)
            Provider.OpenAi -> openAi(req, onDelta)
        }
    }

    /* ==================== HTTP + SSE ==================== */

    private class HttpFail(val code: Int, val body: String) : Exception("HTTP $code")

    private val JSON = "application/json; charset=utf-8".toMediaType()

    /**
     * 解析域名时 IPv4 地址排在前面：Google 对部分 IPv6 出口会误判地区，
     * 返回 400「User location is not supported」，同一台机器走 IPv4 就正常。
     * IPv4 连不上时 OkHttp 会自动接着试 IPv6。
     */
    private object Ipv4First : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val all = Dns.SYSTEM.lookup(hostname)
            return all.filterIsInstance<Inet4Address>() + all.filterNot { it is Inet4Address }
        }
    }

    private val http by lazy {
        OkHttpClient.Builder()
            .dns(Ipv4First)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .build()
    }

    /** 发 POST，按 SSE 逐个事件回调 data 内容 */
    private suspend fun sse(
        url: String,
        headers: Map<String, String>,
        body: String,
        onEvent: suspend (String) -> Unit
    ) = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url(url)
            .post(body.toRequestBody(JSON))
            .header("Accept", "text/event-stream")
            .apply { headers.forEach { (k, v) -> header(k, v) } }
            .build()
        val call = http.newCall(request)
        // 协程取消时取消请求，readLine 会立刻抛出
        val handle = coroutineContext[Job]?.invokeOnCompletion { call.cancel() }
        try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = runCatching { resp.body?.string() }.getOrNull().orEmpty()
                    throw HttpFail(resp.code, err)
                }
                val stream = resp.body?.byteStream() ?: throw IOException("响应为空")
                stream.bufferedReader(Charsets.UTF_8).use { r ->
                    val data = StringBuilder()
                    while (true) {
                        coroutineContext.ensureActive()
                        val line = r.readLine() ?: break
                        when {
                            line.startsWith("data:") -> {
                                if (data.isNotEmpty()) data.append('\n')
                                data.append(line.removePrefix("data:").trimStart())
                            }
                            line.isEmpty() -> if (data.isNotEmpty()) {
                                onEvent(data.toString())
                                data.clear()
                            }
                        }
                    }
                    if (data.isNotEmpty()) onEvent(data.toString())
                }
            }
        } finally {
            handle?.dispose()
        }
    }

    private fun netError(e: Exception, partial: String): LlmException = when (e) {
        is LlmException -> e
        is UnknownHostException -> LlmException("连不上服务器，检查网络（或在大陆用百炼 / 代理地址）", partial)
        is SocketTimeoutException -> LlmException("请求超时，稍后重试", partial)
        is IOException -> LlmException("网络中断：${e.message ?: e.javaClass.simpleName}", partial)
        else -> LlmException("出错了：${e.message ?: e.javaClass.simpleName}", partial)
    }

    private fun errMessage(body: String): String = runCatching {
        val o = JSONObject(body)
        val e = o.optJSONObject("error") ?: o
        e.optString("message").ifBlank { body.take(200) }
    }.getOrElse { body.take(200) }

    private fun audioB64(wav: ByteArray) = Base64.encodeToString(wav, Base64.NO_WRAP)

    /* ==================== Gemini ==================== */

    /** 免费层 429 的类型：看 error.details 里 QuotaFailure 的 quotaId，不看 message */
    private enum class Quota { PerDay, PerMinute, Other }

    private class QuotaFail(val kind: Quota, val msg: String) : Exception(msg)

    private fun quotaKind(body: String): Quota = runCatching {
        val details = JSONObject(body).optJSONObject("error")?.optJSONArray("details") ?: return Quota.Other
        for (i in 0 until details.length()) {
            val d = details.optJSONObject(i) ?: continue
            if (!d.optString("@type").endsWith("QuotaFailure")) continue
            val v = d.optJSONArray("violations") ?: continue
            for (j in 0 until v.length()) {
                val id = v.optJSONObject(j)?.optString("quotaId").orEmpty()
                if (id.contains("PerDay", ignoreCase = true)) return Quota.PerDay
                if (id.contains("PerMinute", ignoreCase = true)) return Quota.PerMinute
            }
        }
        Quota.Other
    }.getOrDefault(Quota.Other)

    private fun resetTimeText(t: Long) = SimpleDateFormat("HH:mm", Locale.ROOT).format(Date(t))

    /** 按顺序要试的 Key */
    private fun geminiTiers(privacy: Boolean): List<Tier> {
        val hasFree = EricSecrets.has(EricSecrets.GEMINI_FREE)
        val hasPaid = EricSecrets.has(EricSecrets.GEMINI_PAID)
        if (!hasFree && !hasPaid) throw LlmException("还没有填 API Key（设置 → AI 与语音）")
        if (privacy) {
            if (!hasPaid) throw LlmException("隐私锁需要付费 Key：在设置里填付费 Key，或关掉隐私锁")
            return listOf(Tier.Paid)
        }
        val list = mutableListOf<Tier>()
        if (hasFree && EricAi.freeAvailableNow()) list += Tier.Free
        if (hasPaid && (EricAi.autoPaid || !hasFree)) list += Tier.Paid
        if (list.isEmpty()) {
            throw LlmException("今天的免费额度已用完，${resetTimeText(EricAi.freeDisabledUntil)} 后恢复；也可以在设置里填付费 Key 并打开自动转付费")
        }
        return list
    }

    private suspend fun gemini(req: LlmRequest, onDelta: (String, Tier) -> Unit): LlmResult {
        val tiers = geminiTiers(req.privacy)
        var last: LlmException? = null
        for (tier in tiers) {
            if (tier == Tier.Paid && EricAi.overBudget()) {
                last = LlmException("本月付费预算（$${EricAi.budgetUsd}）已用完，可以在设置里调高")
                continue
            }
            val key = EricSecrets.get(if (tier == Tier.Free) EricSecrets.GEMINI_FREE else EricSecrets.GEMINI_PAID)
            try {
                return geminiOnce(req, tier, key, onDelta, allowThinking = true)
            } catch (q: QuotaFail) {
                if (tier == Tier.Free) {
                    when (q.kind) {
                        // 每日额度用完：到下一个太平洋时间 0 点前不再先试免费 Key
                        Quota.PerDay -> EricAi.freeDisabledUntil = EricAi.nextPacificMidnight()
                        // 每分钟限流 / 临时拥塞：只这一次改走付费
                        else -> {}
                    }
                }
                last = LlmException(
                    when (q.kind) {
                        Quota.PerDay -> "今天的免费额度已用完，${resetTimeText(EricAi.nextPacificMidnight())} 后恢复"
                        Quota.PerMinute -> "请求太频繁（每分钟限额），稍等再试"
                        Quota.Other -> "服务繁忙（429），稍后重试"
                    } + if (tier == Tier.Free && !EricSecrets.has(EricSecrets.GEMINI_PAID)) "；填付费 Key 后会自动切换" else ""
                )
            }
        }
        throw last ?: LlmException("请求失败")
    }

    private fun geminiBody(req: LlmRequest, model: String, thinking: Boolean): String {
        val parts = JSONArray().put(JSONObject().put("text", req.user))
        req.audioWav?.let {
            parts.put(JSONObject().put("inlineData", JSONObject().put("mimeType", "audio/wav").put("data", audioB64(it))))
        }
        val gen = JSONObject()
        val level = EricAi.thinking(req.task)
        if (thinking && level.isNotEmpty() && !EricAi.noThinking(model)) {
            gen.put("thinkingConfig", JSONObject().put("thinkingLevel", level))
        }
        req.jsonFields?.let { fields ->
            val props = JSONObject()
            fields.forEach { props.put(it, JSONObject().put("type", "STRING")) }
            gen.put("responseMimeType", "application/json")
            gen.put(
                "responseSchema", JSONObject()
                    .put("type", "OBJECT")
                    .put("properties", props)
                    .put("required", JSONArray(fields))
                    .put("propertyOrdering", JSONArray(fields))
            )
        }
        return JSONObject()
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", req.system))))
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", gen)
            .toString()
    }

    private suspend fun geminiOnce(
        req: LlmRequest,
        tier: Tier,
        key: String,
        onDelta: (String, Tier) -> Unit,
        allowThinking: Boolean
    ): LlmResult {
        val model = if (req.task == Task.Voice) EricAi.geminiVoiceModel.ifBlank { EricAi.geminiModel } else EricAi.geminiModel
        val url = "${EricAi.geminiBase.trimEnd('/')}/v1beta/models/$model:streamGenerateContent?alt=sse"
        val text = StringBuilder()
        var inTok = 0L
        var outTok = 0L
        var blocked: String? = null
        try {
            sse(url, mapOf("x-goog-api-key" to key), geminiBody(req, model, allowThinking)) { data ->
                val o = runCatching { JSONObject(data) }.getOrNull() ?: return@sse
                o.optJSONObject("error")?.let { err ->
                    // 流已经开始后服务端发来的错误：不自动重试，保留已生成的内容
                    throw LlmException("生成中断：${err.optString("message").ifBlank { "服务端错误" }}", text.toString())
                }
                o.optJSONObject("usageMetadata")?.let { u ->
                    inTok = u.optLong("promptTokenCount", inTok)
                    outTok = u.optLong("candidatesTokenCount", 0) + u.optLong("thoughtsTokenCount", 0)
                }
                val cand = o.optJSONArray("candidates")?.optJSONObject(0) ?: return@sse
                val parts = cand.optJSONObject("content")?.optJSONArray("parts")
                var changed = false
                if (parts != null) for (i in 0 until parts.length()) {
                    val p = parts.optJSONObject(i) ?: continue
                    if (p.optBoolean("thought")) continue
                    val t = p.optString("text")
                    if (t.isNotEmpty()) {
                        text.append(t); changed = true
                    }
                }
                when (cand.optString("finishReason")) {
                    "SAFETY", "PROHIBITED_CONTENT", "BLOCKLIST", "RECITATION" -> blocked = cand.optString("finishReason")
                }
                if (changed) {
                    val snapshot = text.toString()
                    withContext(Dispatchers.Main) { onDelta(snapshot, tier) }
                }
            }
        } catch (e: HttpFail) {
            when (e.code) {
                429 -> throw QuotaFail(quotaKind(e.body), errMessage(e.body))
                400 -> {
                    val msg = errMessage(e.body)
                    // 模型不认识思考参数：记下来，去掉后重发一次
                    if (allowThinking && msg.contains("think", ignoreCase = true)) {
                        EricAi.setNoThinking(model)
                        return geminiOnce(req, tier, key, onDelta, allowThinking = false)
                    }
                    if (msg.contains("API key", ignoreCase = true)) throw LlmException("API Key 无效（${tier.label} Key）")
                    if (msg.contains("location is not supported", ignoreCase = true)) {
                        throw LlmException("Google 判定当前网络所在地区不支持 Gemini，换个网络 / 代理，或改用百炼")
                    }
                    throw LlmException("请求被拒绝：$msg")
                }
                401, 403 -> throw LlmException("API Key 无效或没有权限（${tier.label} Key，HTTP ${e.code}）")
                404 -> throw LlmException("找不到模型 $model，检查设置里的模型名（${errMessage(e.body)}）")
                503 -> throw LlmException("模型 $model 现在太忙（Google 返回 503），稍后重试或在设置里换个模型")
                in 500..599 -> throw LlmException("服务暂时不可用（HTTP ${e.code}），稍后重试")
                else -> throw LlmException("请求失败（HTTP ${e.code}）：${errMessage(e.body)}")
            }
        } catch (e: QuotaFail) {
            throw e
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw netError(e, text.toString())
        } finally {
            if (inTok > 0 || outTok > 0) EricAi.recordUsage(tier, inTok, outTok)
        }
        if (text.isEmpty() && blocked != null) throw LlmException("内容被安全策略拦截（$blocked）")
        Timber.d("gemini done: tier=$tier in=$inTok out=$outTok")
        return LlmResult(text.toString(), tier)
    }

    /* ==================== OpenAI 兼容（百炼） ==================== */

    private suspend fun openAi(req: LlmRequest, onDelta: (String, Tier) -> Unit): LlmResult {
        val key = EricSecrets.get(EricSecrets.OPENAI)
        if (key.isBlank()) throw LlmException("还没有填百炼的 API Key（设置 → AI 与语音）")
        return openAiOnce(req, key, onDelta, EricAi.openaiNoThinking)
    }

    private fun openAiBody(req: LlmRequest, model: String, noThinking: Boolean): String {
        val user: Any = if (req.audioWav != null) {
            JSONArray()
                .put(
                    JSONObject().put("type", "input_audio").put(
                        "input_audio",
                        JSONObject().put("data", "data:;base64," + audioB64(req.audioWav)).put("format", "wav")
                    )
                )
                .put(JSONObject().put("type", "text").put("text", req.user))
        } else req.user
        val o = JSONObject()
            .put("model", model)
            .put("stream", true)
            .put("stream_options", JSONObject().put("include_usage", true))
            .put(
                "messages", JSONArray()
                    .put(JSONObject().put("role", "system").put("content", req.system))
                    .put(JSONObject().put("role", "user").put("content", user))
            )
        if (req.audioWav != null) o.put("modalities", JSONArray().put("text"))
        else if (req.jsonFields != null) o.put("response_format", JSONObject().put("type", "json_object"))
        if (noThinking) o.put("enable_thinking", false)
        return o.toString()
    }

    private suspend fun openAiOnce(
        req: LlmRequest,
        key: String,
        onDelta: (String, Tier) -> Unit,
        noThinking: Boolean
    ): LlmResult {
        val model = when (req.task) {
            Task.Voice -> EricAi.openaiVoiceModel
            Task.Text -> EricAi.openaiTextModel
            Task.Generate -> EricAi.openaiGenerateModel
        }
        val url = "${EricAi.openaiBase.trimEnd('/')}/chat/completions"
        val text = StringBuilder()
        var inTok = 0L
        var outTok = 0L
        try {
            sse(url, mapOf("Authorization" to "Bearer $key"), openAiBody(req, model, noThinking)) { data ->
                if (data == "[DONE]") return@sse
                val o = runCatching { JSONObject(data) }.getOrNull() ?: return@sse
                o.optJSONObject("error")?.let { err ->
                    throw LlmException("生成中断：${err.optString("message").ifBlank { "服务端错误" }}", text.toString())
                }
                o.optJSONObject("usage")?.let { u ->
                    inTok = u.optLong("prompt_tokens", inTok)
                    outTok = u.optLong("completion_tokens", outTok)
                }
                val delta = o.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta") ?: return@sse
                val t = delta.optString("content").takeIf { !delta.isNull("content") }.orEmpty()
                if (t.isNotEmpty()) {
                    text.append(t)
                    val snapshot = text.toString()
                    withContext(Dispatchers.Main) { onDelta(snapshot, Tier.Single) }
                }
            }
        } catch (e: HttpFail) {
            val msg = errMessage(e.body)
            if (e.code == 403 && (e.body.contains("AllocationQuota") || e.body.contains("FreeTierOnly"))) {
                throw LlmException("模型 $model 的免费额度用完了（百炼控制台开着「仅使用免费额度」）。设置里换个模型，或去控制台充值 / 关掉这个开关")
            }
            when (e.code) {
                400 -> {
                    if (noThinking && msg.contains("thinking", ignoreCase = true)) {
                        return openAiOnce(req, key, onDelta, noThinking = false)
                    }
                    throw LlmException("请求被拒绝：$msg")
                }
                401, 403 -> throw LlmException("百炼 API Key 无效或没有权限（HTTP ${e.code}）；注意 Key 要和 API 地址的地域对应。$msg")
                404 -> throw LlmException("找不到模型 $model 或 API 地址不对")
                429 -> throw LlmException("请求太频繁或额度不足（429）：$msg")
                in 500..599 -> throw LlmException("服务暂时不可用（HTTP ${e.code}），稍后重试")
                else -> throw LlmException("请求失败（HTTP ${e.code}）：$msg")
            }
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            throw netError(e, text.toString())
        } finally {
            if (inTok > 0 || outTok > 0) EricAi.recordUsage(Tier.Single, inTok, outTok)
        }
        return LlmResult(text.toString(), Tier.Single)
    }

    /* ==================== JSON 输出的解析 ==================== */

    /** 完整解析：从文字里找第一个 { 到最后一个 }，取出各字段 */
    fun parseFields(text: String, fields: List<String>): Map<String, String>? = runCatching {
        val s = text.indexOf('{')
        val e = text.lastIndexOf('}')
        if (s < 0 || e <= s) return null
        val o = JSONObject(text.substring(s, e + 1))
        fields.associateWith { o.optString(it) }
    }.getOrNull()

    /** 流式过程中的半截 JSON：尽量取出某个字段已经生成的部分 */
    fun partialField(text: String, field: String): String? {
        val m = Regex("\"" + Regex.escape(field) + "\"\\s*:\\s*\"").find(text) ?: return null
        val sb = StringBuilder()
        var i = m.range.last + 1
        while (i < text.length) {
            val c = text[i]
            if (c == '\\') {
                if (i + 1 >= text.length) break
                when (val n = text[i + 1]) {
                    'n' -> sb.append('\n')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (i + 5 < text.length) {
                            text.substring(i + 2, i + 6).toIntOrNull(16)?.let { sb.append(it.toChar()) }
                            i += 6; continue
                        } else break
                    }
                    else -> sb.append(n)
                }
                i += 2
                continue
            }
            if (c == '"') break
            sb.append(c)
            i++
        }
        return sb.toString()
    }

    /** 设置页「测试连接」：发一个很短的请求 */
    suspend fun test(): String {
        val start = System.currentTimeMillis()
        val r = run(LlmRequest(Task.Text, "只回复 OK 两个字母。", "ping")) { _, _ -> }
        val sec = (System.currentTimeMillis() - start) / 1000.0
        val tier = if (r.tier == Tier.Single) "" else "，${r.tier.label} Key"
        return "连接成功（%.1f 秒%s）：%s".format(Locale.ROOT, sec, tier, r.text.trim().take(20))
    }
}
