/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.4：API Key 加密保存
 */
package org.fcitx.fcitx5.android.data.eric.ai

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.fcitx.fcitx5.android.utils.appContext
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * API Key 用 Android Keystore 里的 AES-256-GCM 密钥加密，存在 `files/eric_secrets.json`：
 * - 不在 shared_prefs / databases / 外部目录里，所以「导出用户数据」不会带上它
 * - 系统备份规则里也排除了这个文件；就算被拷到别的手机上，那边的 Keystore 也解不开
 */
object EricSecrets {

    const val GEMINI_FREE = "gemini_free"
    const val GEMINI_PAID = "gemini_paid"
    const val OPENAI = "openai"

    private const val ALIAS = "eric_ai_keys"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"

    private val file: File get() = File(appContext.filesDir, "eric_secrets.json")

    private var cache: MutableMap<String, String>? = null

    private fun secretKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    private fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey())
        val ct = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(cipher.iv + ct, Base64.NO_WRAP)
    }

    private fun decrypt(enc: String): String {
        val raw = Base64.decode(enc, Base64.NO_WRAP)
        val iv = raw.copyOfRange(0, 12)
        val ct = raw.copyOfRange(12, raw.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, secretKey(), GCMParameterSpec(128, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }

    @Synchronized
    private fun load(): MutableMap<String, String> {
        cache?.let { return it }
        val map = mutableMapOf<String, String>()
        runCatching {
            if (file.exists()) {
                val obj = JSONObject(file.readText())
                obj.keys().forEach { k ->
                    runCatching { map[k] = decrypt(obj.getString(k)) }
                        .onFailure { Timber.w("Cannot decrypt secret $k") }
                }
            }
        }.onFailure { Timber.w(it, "Failed to load secrets") }
        cache = map
        return map
    }

    fun get(name: String): String = load()[name].orEmpty()

    fun has(name: String) = get(name).isNotBlank()

    @Synchronized
    fun set(name: String, value: String) {
        val map = load()
        val v = value.trim()
        if (v.isEmpty()) map.remove(name) else map[name] = v
        runCatching {
            val obj = JSONObject()
            map.forEach { (k, plain) -> obj.put(k, encrypt(plain)) }
            file.writeText(obj.toString())
        }.onFailure { Timber.w(it, "Failed to save secrets") }
    }

    /** 设置页显示用：只露出后 4 位 */
    fun masked(name: String): String {
        val v = get(name)
        if (v.isEmpty()) return ""
        return "••••" + v.takeLast(4)
    }
}
