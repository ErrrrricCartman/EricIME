/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v1.0：剪贴板识别（验证码、快递单号、手机号、链接、邮箱）
 */
package org.fcitx.fcitx5.android.data.eric

/**
 * 复制了这几类内容时，工具栏的剪贴板建议条前面加一个标签，例如「快递单号 · SF1489203357621」，
 * 点一下照常粘贴。只看文字本身，不联网、不记录。
 */
object EricClipKind {

    private val otp = Regex("""^\d{4,8}$""")
    private val phone = Regex("""^(\+?86[- ]?)?1[3-9]\d[- ]?\d{4}[- ]?\d{4}$""")
    private val express = Regex("""^(SF|YT|JT|ZT|ZTO|YD|STO|EMS|JD|JDV|DPK|YZ|DB|KYE)[A-Z]{0,3}\d{9,20}$""", RegexOption.IGNORE_CASE)
    private val longNumber = Regex("""^\d{10,20}$""")
    private val url = Regex("""^(https?://|www\.)\S+$""", RegexOption.IGNORE_CASE)
    private val email = Regex("""^[\w.+-]+@[\w-]+(\.[\w-]+)+$""")

    /** 识别不出时返回 null */
    fun label(text: String): String? {
        val t = text.trim()
        if (t.isEmpty() || t.length > 200 || t.contains('\n')) return null
        return when {
            otp.matches(t) -> "验证码"
            phone.matches(t) -> "手机号"
            express.matches(t) -> "快递单号"
            longNumber.matches(t) -> "单号"
            url.matches(t) -> "链接"
            email.matches(t) -> "邮箱"
            else -> null
        }
    }

    /** 建议条显示的文字 */
    fun decorate(text: String, shown: String): String = label(text)?.let { "$it · $shown" } ?: shown
}
