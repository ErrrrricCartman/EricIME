/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3.1：单独的输入条（剪贴板搜索、输入翻译共用）
 */
package org.fcitx.fcitx5.android.input.eric

import java.lang.ref.WeakReference
import org.fcitx.fcitx5.android.input.FcitxInputMethodService
import org.fcitx.fcitx5.android.input.InputView
import org.fcitx.fcitx5.android.utils.WeakHashSet

/**
 * 输入条打开时，键盘打出来的字（Rime 上屏的、标点、空格）、删除键、回车都进这里，不进 App 的输入框。
 * 拼音的预编辑照常显示在键盘上方的小条里，候选照常在候选栏。
 *
 * 由 [FcitxInputMethodService] 在 commitText / 删除 / 回车处拦截；
 * 同时它不再把 Rime 的预编辑写进 App，也不因为 App 里光标变化去重置 Rime。
 */
object EricInputBar {

    enum class Mode { Search, Translate }

    var mode: Mode? = null
        private set

    val active: Boolean get() = mode != null

    var text: String = ""
        private set

    /** 回车键（或「完成」）的处理 */
    var onEnter: (() -> Unit)? = null

    private val listeners = WeakHashSet<() -> Unit>()

    fun addListener(l: () -> Unit) = synchronized(listeners) { listeners.add(l) }

    private fun notifyListeners() {
        val copy = synchronized(listeners) { listeners.toList() }
        copy.forEach { it() }
    }

    fun start(m: Mode, initial: String = "", enter: (() -> Unit)? = null) {
        mode = m
        text = initial
        onEnter = enter
        notifyListeners()
    }

    fun stop() {
        if (mode == null) return
        mode = null
        text = ""
        onEnter = null
        notifyListeners()
    }

    fun type(s: String) {
        if (!active || s.isEmpty()) return
        text += s
        notifyListeners()
    }

    fun setText(s: String) {
        if (!active) return
        text = s
        notifyListeners()
    }

    fun backspace() {
        if (!active || text.isEmpty()) return
        val end = text.length
        val start = text.offsetByCodePoints(end, -1)
        text = text.substring(0, start)
        notifyListeners()
    }

    fun enter() {
        onEnter?.invoke()
    }
}

/** 给 Eric 的各个控制器（搜索、翻译、语音、AI）拿到当前的输入法服务和键盘界面 */
object EricHost {
    private var serviceRef: WeakReference<FcitxInputMethodService>? = null
    private var inputViewRef: WeakReference<InputView>? = null

    var service: FcitxInputMethodService?
        get() = serviceRef?.get()
        set(value) {
            serviceRef = value?.let { WeakReference(it) }
        }

    var inputView: InputView?
        get() = inputViewRef?.get()
        set(value) {
            inputViewRef = value?.let { WeakReference(it) }
        }

    /** 每个输入框一个编号：换了输入框（哪怕同一个 App 里）就变 */
    var session: Long = 0L
        private set

    /** 当前输入框是不是密码框（AI、语音不可用） */
    var isPassword: Boolean = false

    private var lastField: String? = null

    /** onStartInput 时调用；restarting 且还是同一个框时不换编号 */
    fun onStartInput(pkg: String?, fieldId: Int, inputType: Int, restarting: Boolean): Boolean {
        val key = "$pkg/$fieldId/$inputType"
        if (restarting && key == lastField) return false
        lastField = key
        session += 1
        return true
    }
}
