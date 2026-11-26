/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：效率工具与布局
 */
package org.fcitx.fcitx5.android.ui.main.settings.eric

import android.Manifest
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.activityViewModels
import androidx.preference.ListPreference
import androidx.preference.Preference
import androidx.preference.SwitchPreferenceCompat
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.EricOtp
import org.fcitx.fcitx5.android.data.eric.EricTools
import org.fcitx.fcitx5.android.ui.common.PaddingPreferenceFragment
import org.fcitx.fcitx5.android.ui.main.MainViewModel
import org.fcitx.fcitx5.android.ui.main.settings.SettingsRoute
import org.fcitx.fcitx5.android.utils.addCategory
import org.fcitx.fcitx5.android.utils.navigateWithAnim

class ToolsFragment : PaddingPreferenceFragment() {

    /** 对话框类的设置项必须有 key（弹框时按 key 找回这一项） */
    private var ericListKey = 0

    private val viewModel: MainViewModel by activityViewModels()

    private var otpSwitch: SwitchPreferenceCompat? = null

    private val smsPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        EricTools.otpEnabled = granted
        otpSwitch?.isChecked = granted
        if (!granted) Toast.makeText(requireContext(), R.string.eric_otp_denied, Toast.LENGTH_LONG).show()
    }

    private fun switch(titleRes: Int, summaryRes: Int, checked: Boolean, onChange: (Boolean) -> Boolean) =
        SwitchPreferenceCompat(requireContext()).apply {
            isIconSpaceReserved = false
            isSingleLineTitle = false
            isPersistent = false
            title = getString(titleRes)
            summary = getString(summaryRes)
            isChecked = checked
            setOnPreferenceChangeListener { _, v -> onChange(v as Boolean) }
        }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val ctx = requireContext()
        preferenceScreen = preferenceManager.createPreferenceScreen(ctx).apply {
            addCategory(R.string.eric_tools_input) {
                otpSwitch = switch(R.string.eric_otp, R.string.eric_otp_summary, EricTools.otpEnabled && EricOtp.hasSmsPermission(ctx)) { on ->
                    if (on && !EricOtp.hasSmsPermission(ctx)) {
                        smsPermission.launch(Manifest.permission.READ_SMS)
                        false
                    } else {
                        EricTools.otpEnabled = on
                        true
                    }
                }
                addPreference(otpSwitch!!)
                addPreference(switch(R.string.eric_per_app, R.string.eric_per_app_summary, EricTools.perAppLanguage) {
                    EricTools.perAppLanguage = it
                    true
                })
                addPreference(Preference(ctx).apply {
                    isIconSpaceReserved = false
                    isSingleLineTitle = false
                    title = getString(R.string.eric_per_app_clear)
                    summary = getString(R.string.eric_per_app_clear_summary, EricTools.rememberedAppCount())
                    setOnPreferenceClickListener {
                        EricTools.clearAppLanguages()
                        summary = getString(R.string.eric_per_app_clear_summary, 0)
                        true
                    }
                })
            }
            addCategory(R.string.eric_tools_edit) {
                addPreference(switch(R.string.eric_auto_pair, R.string.eric_auto_pair_summary, EricTools.autoPair) {
                    EricTools.autoPair = it
                    true
                })
            }
            addCategory(R.string.eric_tools_clipboard) {
                addPreference(ListPreference(ctx).apply {
                    key = "eric_tools_list_" + (++ericListKey)
                    isIconSpaceReserved = false
                    isPersistent = false
                    title = getString(R.string.eric_clipboard_expire)
                    dialogTitle = title
                    fun label(d: Int) = if (d == 0) getString(R.string.eric_clipboard_never) else getString(R.string.eric_clipboard_days, d)
                    entries = EricTools.clipboardExpireChoices.map { label(it) }.toTypedArray()
                    entryValues = EricTools.clipboardExpireChoices.map { it.toString() }.toTypedArray()
                    value = EricTools.clipboardExpireDays.toString()
                    summary = getString(R.string.eric_clipboard_expire_summary, label(EricTools.clipboardExpireDays))
                    setOnPreferenceChangeListener { p, v ->
                        val d = (v as String).toInt()
                        EricTools.clipboardExpireDays = d
                        p.summary = getString(R.string.eric_clipboard_expire_summary, label(d))
                        true
                    }
                })
            }
            addCategory(R.string.eric_tools_layout) {
                addPreference(ListPreference(ctx).apply {
                    key = "eric_tools_list_" + (++ericListKey)
                    isIconSpaceReserved = false
                    isPersistent = false
                    title = getString(R.string.eric_one_handed)
                    dialogTitle = title
                    entries = EricTools.OneHanded.entries.map { it.label }.toTypedArray()
                    entryValues = EricTools.OneHanded.entries.map { it.name }.toTypedArray()
                    value = EricTools.oneHanded.name
                    summary = getString(R.string.eric_one_handed_summary, EricTools.oneHanded.label)
                    setOnPreferenceChangeListener { p, v ->
                        val mode = EricTools.OneHanded.valueOf(v as String)
                        EricTools.oneHanded = mode
                        p.summary = getString(R.string.eric_one_handed_summary, mode.label)
                        true
                    }
                })
                addPreference(switch(R.string.eric_number_row, R.string.eric_number_row_summary, EricTools.numberRow) {
                    EricTools.numberRow = it
                    true
                })
                addPreference(Preference(ctx).apply {
                    isIconSpaceReserved = false
                    isSingleLineTitle = false
                    title = getString(R.string.eric_keyboard_size)
                    summary = getString(R.string.eric_keyboard_size_summary)
                    setOnPreferenceClickListener {
                        navigateWithAnim(SettingsRoute.VirtualKeyboard)
                        true
                    }
                })
            }
            addCategory(R.string.eric_tools_privacy) {
                addPreference(switch(R.string.eric_incognito, R.string.eric_incognito_summary, EricTools.incognito) {
                    EricTools.incognito = it
                    true
                })
            }
            addCategory(R.string.eric_tools_data) {
                addPreference(Preference(ctx).apply {
                    isIconSpaceReserved = false
                    isSingleLineTitle = false
                    title = getString(R.string.eric_backup)
                    summary = getString(R.string.eric_backup_summary)
                    setOnPreferenceClickListener {
                        navigateWithAnim(SettingsRoute.Advanced)
                        true
                    }
                })
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setToolbarTitle(getString(R.string.eric_tools))
    }
}
