/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：验证码一键填
 */
package org.fcitx.fcitx5.android.data.eric

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import timber.log.Timber

/**
 * 从短信里取验证码：键盘弹出时（以及键盘开着时收到新短信）读收件箱里 5 分钟内最新的一条，
 * 含「验证码」等关键词就取出 4–8 位数字，放到工具栏位置，点一下上屏。
 *
 * 隐私：验证码只存在内存里，用过一次或超过 5 分钟就清掉；短信全文读完即丢，不保存、不记日志。
 */
object EricOtp {

    data class Code(val code: String, val source: String, val time: Long)

    private const val VALID_MS = 5 * 60 * 1000L

    private val keywords = Regex(
        "验证码|校验码|动态码|确认码|激活码|安全码|动态密码|驗證碼|認証コード|確認コード|verification|code|otp|passcode",
        RegexOption.IGNORE_CASE
    )
    private val digits = Regex("(?<![0-9A-Za-z])[0-9]{4,8}(?![0-9A-Za-z])")

    @Volatile
    private var current: Code? = null

    /**
     * 已经用过（或用户关掉提示）的那条短信，同一条不再出现。
     * 输入法进程可能被系统回收重启，所以存一个哈希值（不存验证码本身）。
     */
    private val prefs by lazy {
        org.fcitx.fcitx5.android.utils.appContext.getSharedPreferences("eric_otp", Context.MODE_PRIVATE)
    }

    private fun keyOf(code: String, time: Long) = (code + "@" + time).hashCode()

    private var dismissed: Int
        get() = prefs.getInt("dismissed", 0)
        set(v) = prefs.edit().putInt("dismissed", v).apply()

    /** 弱引用：键盘界面重建后旧的监听自动失效 */
    private val listeners = org.fcitx.fcitx5.android.utils.WeakHashSet<() -> Unit>()

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners.add(l) }
    fun removeListener(l: () -> Unit) = synchronized(listeners) { listeners.remove(l) }
    private fun notifyListeners() {
        val copy = synchronized(listeners) { listeners.toList() }
        mainHandler.post { copy.forEach { it() } }
    }

    /** 当前可用的验证码（5 分钟内、没用过） */
    fun current(): Code? = current?.takeIf { System.currentTimeMillis() - it.time < VALID_MS }

    fun markUsed() {
        current?.let { dismissed = keyOf(it.code, it.time) }
        current = null
        notifyListeners()
    }

    /** 从一段文字里取验证码：取离关键词最近的 4–8 位数字；没有关键词返回 null */
    fun extract(text: String): String? {
        val keywordHits = keywords.findAll(text).map { it.range.first }.toList()
        if (keywordHits.isEmpty()) return null
        val candidates = digits.findAll(text).toList()
        if (candidates.isEmpty()) return null
        return candidates.minByOrNull { m ->
            keywordHits.minOf { k -> kotlin.math.abs(m.range.first - k) }
        }?.value
    }

    private fun offer(text: String, source: String, time: Long) {
        val code = extract(text) ?: return
        if (dismissed == keyOf(code, time)) return
        if (current?.code == code && current?.time == time) return
        current = Code(code, source, time)
        notifyListeners()
    }

    /* ---------- 短信 ---------- */

    private val mainHandler = Handler(Looper.getMainLooper())
    private val smsUri: Uri = Uri.parse("content://sms/inbox")

    fun hasSmsPermission(context: Context) =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) == PackageManager.PERMISSION_GRANTED

    /** 读收件箱里 5 分钟内最新的一条短信 */
    fun checkInbox(context: Context) {
        if (!EricTools.otpEnabled || !hasSmsPermission(context)) return
        runCatching {
            val since = System.currentTimeMillis() - VALID_MS
            context.contentResolver.query(
                smsUri, arrayOf("body", "date"), "date > ?", arrayOf(since.toString()), "date DESC"
            )?.use { c ->
                if (c.moveToFirst()) {
                    val body = c.getString(0) ?: return@use
                    val date = c.getLong(1)
                    offer(body, "短信", date)
                }
            }
        }.onFailure { Timber.w("Eric: failed to read sms: ${it.javaClass.simpleName}") }
    }

    private var observer: ContentObserver? = null

    /** 输入法服务启动时调用；没开功能或没权限时什么也不做 */
    fun startObserving(context: Context) {
        if (observer != null || !EricTools.otpEnabled || !hasSmsPermission(context)) return
        val app = context.applicationContext
        observer = object : ContentObserver(mainHandler) {
            override fun onChange(selfChange: Boolean) {
                checkInbox(app)
            }
        }.also {
            runCatching { app.contentResolver.registerContentObserver(Uri.parse("content://sms"), true, it) }
                .onFailure { e -> Timber.w("Eric: failed to observe sms: ${e.javaClass.simpleName}") }
        }
    }

    fun stopObserving(context: Context) {
        observer?.let { runCatching { context.applicationContext.contentResolver.unregisterContentObserver(it) } }
        observer = null
    }
}
