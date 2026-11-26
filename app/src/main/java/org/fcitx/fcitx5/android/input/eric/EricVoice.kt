/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.4：语音输入（录音 → 大模型返回逐字稿和整理稿 → 预览 → 确认上屏）
 */
package org.fcitx.fcitx5.android.input.eric

import android.Manifest
import android.annotation.SuppressLint
import android.content.ClipData
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.Toast
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Job
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.ai.EricAi
import org.fcitx.fcitx5.android.data.eric.ai.EricLlm
import org.fcitx.fcitx5.android.data.eric.ai.LlmException
import org.fcitx.fcitx5.android.data.eric.ai.LlmRequest
import org.fcitx.fcitx5.android.utils.AppUtil
import org.fcitx.fcitx5.android.utils.WeakHashSet
import org.fcitx.fcitx5.android.utils.appContext
import org.fcitx.fcitx5.android.utils.clipboardManager
import timber.log.Timber
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

/**
 * 工具栏话筒：
 * - 按住说话，松手发送
 * - 或者点一下开始，再点一下（或「完成」）发送
 *
 * 录音是 16kHz 单声道 PCM，加 44 字节 WAV 头后内联发给模型，一次请求返回逐字稿和整理稿。
 * 录音只在内存里，确认或取消后丢弃；失败时可以用同一段录音重试。
 *
 * 目标是 App 时，结果显示在预览卡里，点「上屏」才写进输入框；
 * 目标是输入条（输入翻译里的话筒）时，直接把整理稿追加到输入条里。
 */
object EricVoice : EricStrip.Owner {

    enum class Phase { Idle, Recording, Processing, Result, Error }
    enum class Target { App, InputBar }

    var phase = Phase.Idle
        private set
    var target = Target.App
        private set

    private const val RATE = 16000
    private const val MAX_MS = 180_000L
    private const val HOLD_MS = 450L
    const val ACTION_NAME = "语音输入"

    private val main = Handler(Looper.getMainLooper())
    private val scope = MainScope()

    @Volatile
    private var recording = false
    private var recordThread: Thread? = null
    private var pcm = ByteArrayOutputStream()
    @Volatile
    private var level = 0f
    private var startedAt = 0L
    private var wav: ByteArray? = null

    private var job: Job? = null
    private var session = 0L
    private var transcript = ""
    private var cleaned = ""
    private var showCleaned = true
    private var error: String? = null
    private var badge: String? = null
    private var streaming = ""

    private val listeners = WeakHashSet<() -> Unit>()
    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners.add(l) }
    private fun notifyListeners() = synchronized(listeners) { listeners.toList() }.forEach { it() }

    const val SYSTEM = "你是手机输入法的语音转写引擎。听录音（可能是中文、英文、日文，或中英混说），输出 JSON：" +
            "{\"transcript\": 逐字稿, \"cleaned\": 整理稿}。\n" +
            "transcript：忠实转写说出的内容，不改写、不翻译、不删减，只加基本标点。\n" +
            "cleaned：在逐字稿基础上轻度整理：补全标点，内容长时分段；删掉「嗯、啊、那个、就是说」等口头禅和无意义的重复；改正明显的同音错字。" +
            "必须保留所有姓名、日期、时间、数字、金额和肯定 / 否定的意思；不增加原话没有的内容，不改变语气和人称，不翻译。" +
            "时间和数字用阿拉伯数字（如 3:30、5 点、200 元）。\n" +
            "录音里没有清楚的人声时，两个字段都返回空字符串。只输出 JSON。"

    private val FIELDS = listOf("transcript", "cleaned")

    /* ---------- 入口 ---------- */

    /** 检查能不能用；不能用时提示并返回 false */
    private fun ready(): Boolean {
        val ctx = appContext
        fun toast(res: Int) = Toast.makeText(ctx, res, Toast.LENGTH_LONG).show()
        when {
            EricHost.isPassword && target == Target.App -> { toast(R.string.eric_ai_password); return false }
            EricAi.incognito -> { toast(R.string.eric_ai_incognito); return false }
            !EricAi.netEnabled -> { toast(R.string.eric_ai_net_off); return false }
            !EricAi.hasKey() -> {
                toast(R.string.eric_ai_no_key)
                AppUtil.launchMainToEricAi(ctx)
                return false
            }
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED -> {
                toast(R.string.eric_voice_need_permission)
                ctx.startActivity(Intent(ctx, EricPermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return false
            }
        }
        return true
    }

    private var pressAt = 0L
    private var startedByPress = false

    /** 话筒按下 */
    fun onPress(t: Target) {
        pressAt = SystemClock.uptimeMillis()
        startedByPress = false
        if (phase == Phase.Recording) return // 点按模式下的第二次点击，松手时结束
        if (start(t)) startedByPress = true
    }

    /** 话筒松开：按住超过一小会儿算「按住说话」，松手就发送；短按则继续录，等再点一下 */
    fun onRelease() {
        if (phase != Phase.Recording) return
        val held = SystemClock.uptimeMillis() - pressAt
        if (!startedByPress || held >= HOLD_MS) stopAndSend()
    }

    fun start(t: Target): Boolean {
        target = t
        if (!ready()) return false
        if (t == Target.App) EricStrip.show(this, EricStrip.State()) // 占住预览条，让别的预览退出
        else job?.cancel()
        session = EricHost.session
        transcript = ""; cleaned = ""; error = null; badge = null; streaming = ""; showCleaned = true
        if (!startRecording()) {
            phase = Phase.Error
            error = appContext.getString(R.string.eric_voice_mic_failed)
            render()
            return false
        }
        phase = Phase.Recording
        render()
        tick()
        return true
    }

    @SuppressLint("MissingPermission")
    private fun startRecording(): Boolean {
        val min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (min <= 0) return false
        val bufSize = maxOf(min, RATE / 5 * 2)
        val rec = runCatching {
            AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize * 2)
        }.getOrNull() ?: return false
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            rec.release(); return false
        }
        pcm = ByteArrayOutputStream()
        level = 0f
        recording = true
        startedAt = SystemClock.uptimeMillis()
        runCatching { rec.startRecording() }.onFailure { rec.release(); recording = false; return false }
        recordThread = Thread {
            val buf = ByteArray(bufSize)
            try {
                while (recording) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    synchronized(this) { pcm.write(buf, 0, n) }
                    // 音量（RMS），给界面画音量条
                    var sum = 0.0
                    val sb = ByteBuffer.wrap(buf, 0, n).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    val count = sb.remaining()
                    while (sb.hasRemaining()) {
                        val v = sb.get().toDouble(); sum += v * v
                    }
                    if (count > 0) level = (sqrt(sum / count) / 6000.0).toFloat().coerceIn(0f, 1f)
                    if (SystemClock.uptimeMillis() - startedAt > MAX_MS) {
                        main.post { if (phase == Phase.Recording) stopAndSend() }
                        break
                    }
                }
            } catch (e: Exception) {
                Timber.w(e, "recording failed")
            } finally {
                runCatching { rec.stop() }
                rec.release()
            }
        }.apply { name = "EricVoiceRecord"; start() }
        return true
    }

    private fun stopRecording(): ByteArray {
        recording = false
        recordThread?.join(500)
        recordThread = null
        val data = synchronized(this) { pcm.toByteArray() }
        pcm = ByteArrayOutputStream()
        return data
    }

    private val ticker = Runnable { tick() }

    /** 录音时每 120ms 刷新一次计时和音量条 */
    private fun tick() {
        main.removeCallbacks(ticker)
        if (phase != Phase.Recording) return
        render()
        main.postDelayed(ticker, 120)
    }

    fun stopAndSend() {
        if (phase != Phase.Recording) return
        val data = stopRecording()
        main.removeCallbacks(ticker)
        // 不到半秒基本是误触
        if (data.size < RATE * 2 / 2) {
            phase = Phase.Idle
            if (target == Target.App) EricStrip.hide(this)
            notifyListeners()
            Toast.makeText(appContext, R.string.eric_voice_too_short, Toast.LENGTH_SHORT).show()
            return
        }
        wav = wavOf(data)
        send()
    }

    private fun send() {
        val audio = wav ?: return
        phase = Phase.Processing
        error = null
        streaming = ""
        render()
        job?.cancel()
        EricAi.recordUsed(ACTION_NAME)
        val privacy = EricAi.privacyLock && EricAi.provider == EricAi.Provider.Gemini
        job = scope.launch {
            try {
                val r = EricLlm.run(
                    LlmRequest(EricAi.Task.Voice, SYSTEM, "请转写这段录音。", audioWav = audio, jsonFields = FIELDS, privacy = privacy)
                ) { text, _ ->
                    streaming = EricLlm.partialField(text, "cleaned")?.takeIf { it.isNotBlank() }
                        ?: EricLlm.partialField(text, "transcript").orEmpty()
                    render()
                }
                if (session != EricHost.session && target == Target.App) return@launch // 换了输入框：丢弃
                val fields = EricLlm.parseFields(r.text, FIELDS)
                transcript = fields?.get("transcript")?.trim() ?: r.text.trim()
                cleaned = fields?.get("cleaned")?.trim().orEmpty()
                badge = when {
                    privacy -> "🔒 付费"
                    r.tier == EricAi.Tier.Paid -> "付费"
                    else -> null
                }
                if (transcript.isEmpty() && cleaned.isEmpty()) {
                    phase = Phase.Error
                    error = appContext.getString(R.string.eric_voice_empty)
                } else if (target == Target.InputBar) {
                    EricInputBar.type(cleaned.ifEmpty { transcript })
                    EricAi.recordAdopted(ACTION_NAME)
                    phase = Phase.Idle
                } else {
                    // 整理失败（空）时直接用逐字稿
                    showCleaned = cleaned.isNotEmpty()
                    phase = Phase.Result
                }
            } catch (e: LlmException) {
                phase = Phase.Error
                error = e.message
                if (e.partial.isNotBlank()) transcript = e.partial
            }
            render()
        }
    }

    /* ---------- 预览卡 ---------- */

    private fun bars(): String {
        val n = (level * 8).toInt().coerceIn(0, 8)
        return "▮".repeat(n) + "▯".repeat(8 - n)
    }

    private fun render() {
        notifyListeners()
        if (target != Target.App) {
            if (phase == Phase.Error) {
                Toast.makeText(appContext, error ?: "", Toast.LENGTH_LONG).show()
                phase = Phase.Idle
                notifyListeners()
            }
            return
        }
        val ctx = appContext
        val card = when (phase) {
            Phase.Idle -> { EricStrip.hide(this); return }
            Phase.Recording -> {
                val sec = (SystemClock.uptimeMillis() - startedAt) / 1000
                EricStrip.Card(
                    title = ctx.getString(R.string.eric_voice_listening, sec / 60, sec % 60),
                    badge = if (EricAi.privacyLock && EricAi.provider == EricAi.Provider.Gemini) "🔒" else null,
                    body = bars(),
                    actions = listOf(
                        EricStrip.Action(ctx.getString(R.string.eric_cancel)) { close() },
                        EricStrip.Action(ctx.getString(R.string.eric_done), primary = true) { stopAndSend() }
                    ),
                    onClose = { close() }
                )
            }
            Phase.Processing -> EricStrip.Card(
                title = ctx.getString(R.string.eric_voice_processing),
                busy = true,
                body = streaming,
                bodyHint = ctx.getString(R.string.eric_voice_processing_hint),
                actions = listOf(EricStrip.Action(ctx.getString(R.string.eric_cancel)) { close() }),
                onClose = { close() }
            )
            Phase.Result -> {
                val text = if (showCleaned) cleaned else transcript
                val tabs = if (cleaned.isNotEmpty() && transcript.isNotEmpty() && cleaned != transcript) listOf(
                    EricStrip.Chip(ctx.getString(R.string.eric_voice_cleaned), selected = showCleaned) { showCleaned = true; render() },
                    EricStrip.Chip(ctx.getString(R.string.eric_voice_transcript), selected = !showCleaned) { showCleaned = false; render() }
                ) else emptyList()
                EricStrip.Card(
                    title = ctx.getString(R.string.eric_voice),
                    badge = badge,
                    tabs = tabs,
                    body = text,
                    actions = listOf(
                        EricStrip.Action(ctx.getString(R.string.eric_voice_rerecord)) { start(Target.App) },
                        EricStrip.Action(ctx.getString(R.string.eric_copy)) { copy(text) },
                        EricStrip.Action(ctx.getString(R.string.eric_commit), primary = true) { commit(text) }
                    ),
                    onClose = { close() }
                )
            }
            Phase.Error -> EricStrip.Card(
                title = ctx.getString(R.string.eric_voice),
                body = buildString {
                    append(error ?: "")
                    if (transcript.isNotBlank()) append("\n").append(transcript)
                },
                error = true,
                actions = buildList {
                    if (wav != null) add(EricStrip.Action(ctx.getString(R.string.eric_retry)) { send() })
                    add(EricStrip.Action(ctx.getString(R.string.eric_voice_rerecord), primary = true) { start(Target.App) })
                },
                onClose = { close() }
            )
        }
        EricStrip.show(this, EricStrip.State(card = card))
    }

    private fun copy(text: String) {
        appContext.clipboardManager.setPrimaryClip(ClipData.newPlainText(null, text))
        Toast.makeText(appContext, R.string.eric_copied, Toast.LENGTH_SHORT).show()
    }

    private fun commit(text: String) {
        val service = EricHost.service
        if (session != EricHost.session || service == null) {
            // 换过输入框（正常情况下已经被取消了）：只能复制
            copy(text)
            close()
            return
        }
        EricAi.recordAdopted(ACTION_NAME)
        close()
        // 语音是新内容，插在当前光标处
        service.commitText(text)
    }

    private fun close() {
        if (target == Target.App) EricStrip.hide(this)
        cancel()
    }

    override fun cancel() {
        job?.cancel()
        job = null
        if (recording) stopRecording()
        main.removeCallbacks(ticker)
        phase = Phase.Idle
        wav = null
        notifyListeners()
    }

    /* ---------- WAV ---------- */

    private fun wavOf(pcm: ByteArray): ByteArray {
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
            put("RIFF".toByteArray()); putInt(36 + pcm.size); put("WAVE".toByteArray())
            put("fmt ".toByteArray()); putInt(16); putShort(1); putShort(1)
            putInt(RATE); putInt(RATE * 2); putShort(2); putShort(16)
            put("data".toByteArray()); putInt(pcm.size)
        }.array()
        return header + pcm
    }
}
