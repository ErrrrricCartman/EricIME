/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.4：输入法服务不能直接申请运行时权限，跳一个透明 Activity 申请录音权限
 */
package org.fcitx.fcitx5.android.input.eric

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import org.fcitx.fcitx5.android.R

class EricPermissionActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        ) {
            finish()
            return
        }
        requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        Toast.makeText(
            this,
            if (granted) R.string.eric_voice_permission_granted else R.string.eric_voice_permission_denied,
            Toast.LENGTH_LONG
        ).show()
        finish()
    }
}
