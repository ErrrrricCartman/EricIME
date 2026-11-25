/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法：模糊音开关
 */
package org.fcitx.fcitx5.android.ui.main.settings.eric

import android.os.Bundle
import android.widget.Toast
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.preference.SwitchPreferenceCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.EricRime
import org.fcitx.fcitx5.android.ui.common.PaddingPreferenceFragment
import org.fcitx.fcitx5.android.ui.main.MainViewModel
import org.fcitx.fcitx5.android.utils.addCategory

class FuzzyPinyinFragment : PaddingPreferenceFragment() {

    private val viewModel: MainViewModel by activityViewModels()

    /** 页面打开时的状态，用来判断离开时是否需要重新部署 */
    private lateinit var initialState: Map<EricRime.Fuzzy, Boolean>
    private var initialCorrection = true

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        initialState = EricRime.Fuzzy.entries.associateWith { EricRime.isFuzzyEnabled(it) }
        initialCorrection = EricRime.correctionEnabled
        preferenceScreen = preferenceManager.createPreferenceScreen(requireContext()).apply {
            addCategory(R.string.eric_fuzzy_category) {
                EricRime.Fuzzy.entries.forEach { fuzzy ->
                    addPreference(SwitchPreferenceCompat(context).apply {
                        isIconSpaceReserved = false
                        isSingleLineTitle = false
                        // 不让 SharedPreferences 默认存储接管，状态由 EricRime 自己保存
                        isPersistent = false
                        title = fuzzy.label
                        summary = getString(R.string.eric_fuzzy_example, fuzzy.example)
                        isChecked = EricRime.isFuzzyEnabled(fuzzy)
                        setOnPreferenceChangeListener { _, newValue ->
                            EricRime.setFuzzyEnabled(fuzzy, newValue as Boolean)
                            true
                        }
                    })
                }
            }
            // v0.2：常见误按纠错
            addCategory(R.string.eric_correction) {
                addPreference(SwitchPreferenceCompat(context).apply {
                    isIconSpaceReserved = false
                    isSingleLineTitle = false
                    isPersistent = false
                    title = getString(R.string.eric_correction)
                    summary = getString(R.string.eric_correction_summary)
                    isChecked = EricRime.correctionEnabled
                    setOnPreferenceChangeListener { _, newValue ->
                        EricRime.correctionEnabled = newValue as Boolean
                        true
                    }
                })
            }
        }
    }

    override fun onStop() {
        val current = EricRime.Fuzzy.entries.associateWith { EricRime.isFuzzyEnabled(it) }
        if (current != initialState || EricRime.correctionEnabled != initialCorrection) {
            initialState = current
            initialCorrection = EricRime.correctionEnabled
            val ctx = requireContext().applicationContext
            // 用 viewModel 所在的生命周期之外的作用域也可以，这里跟随 Activity 足够
            requireActivity().lifecycleScope.launch {
                withContext(Dispatchers.IO) { EricRime.writeFuzzyPatch() }
                viewModel.fcitx.runOnReady { EricRime.deploy(this) }
                Toast.makeText(ctx, R.string.eric_deploying, Toast.LENGTH_SHORT).show()
            }
        }
        super.onStop()
    }

    override fun onStart() {
        super.onStart()
        viewModel.setToolbarTitle(getString(R.string.eric_fuzzy_pinyin))
    }
}
