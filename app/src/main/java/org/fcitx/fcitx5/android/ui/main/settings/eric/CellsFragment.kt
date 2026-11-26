/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v1.0：细胞词库
 */
package org.fcitx.fcitx5.android.ui.main.settings.eric

import android.app.AlertDialog
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.lifecycleScope
import androidx.preference.Preference
import androidx.preference.PreferenceCategory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.EricCells
import org.fcitx.fcitx5.android.data.eric.EricRime
import org.fcitx.fcitx5.android.ui.common.PaddingPreferenceFragment
import org.fcitx.fcitx5.android.ui.main.MainViewModel

/**
 * 导入搜狗细胞词库（.scel，可以在搜狗输入法官网的词库页面下载，如计算机、游戏、地名、行业术语）。
 * 导入或删除后自动重新部署。
 */
class CellsFragment : PaddingPreferenceFragment() {

    private val viewModel: MainViewModel by activityViewModels()

    private lateinit var listCat: PreferenceCategory

    private val picker = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { importUri(it) }
    }

    private fun displayName(uri: Uri): String = runCatching {
        requireContext().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: "词库"

    private fun importUri(uri: Uri) {
        val ctx = requireContext().applicationContext
        val name = displayName(uri)
        lifecycleScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val bytes = ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    EricCells.import(bytes, name)
                }
            }
            result.onSuccess { d ->
                Toast.makeText(ctx, "已导入「${d.name}」${d.count} 个词，正在部署…", Toast.LENGTH_LONG).show()
                deploy()
            }.onFailure {
                Toast.makeText(ctx, "导入失败：${it.message}", Toast.LENGTH_LONG).show()
            }
            refresh()
        }
    }

    private fun deploy() {
        val ctx = requireContext().applicationContext
        requireActivity().lifecycleScope.launch {
            viewModel.fcitx.runOnReady { EricRime.deploy(this) }
            Toast.makeText(ctx, R.string.eric_deploying, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        val ctx = requireContext()
        preferenceScreen = preferenceManager.createPreferenceScreen(ctx).apply {
            addPreference(Preference(ctx).apply {
                isIconSpaceReserved = false
                isSingleLineTitle = false
                title = "导入 .scel 词库"
                summary = "搜狗细胞词库：在搜狗输入法官网的「词库」页面下载，例如计算机词汇、游戏、地名、医学、法律。导入后打对应的拼音就能出这些词"
                setOnPreferenceClickListener {
                    picker.launch(arrayOf("*/*"))
                    true
                }
            })
            listCat = PreferenceCategory(ctx).apply {
                title = "已导入"
                isIconSpaceReserved = false
            }
            addPreference(listCat)
        }
        refresh()
    }

    private fun refresh() {
        if (!::listCat.isInitialized) return
        listCat.removeAll()
        val ctx = requireContext()
        val dicts = EricCells.list()
        if (dicts.isEmpty()) {
            listCat.addPreference(Preference(ctx).apply {
                isIconSpaceReserved = false
                title = "还没有导入词库"
                isSelectable = false
            })
            return
        }
        dicts.forEach { d ->
            listCat.addPreference(Preference(ctx).apply {
                isIconSpaceReserved = false
                title = d.name
                summary = "${d.count} 个词 · 点一下删除"
                setOnPreferenceClickListener {
                    AlertDialog.Builder(ctx)
                        .setTitle("删除「${d.name}」")
                        .setMessage("删除后重新部署，这些词就打不出来了。")
                        .setPositiveButton(android.R.string.ok) { _, _ ->
                            lifecycleScope.launch {
                                withContext(Dispatchers.IO) { EricCells.delete(d.name) }
                                refresh()
                                deploy()
                            }
                        }
                        .setNegativeButton(android.R.string.cancel, null)
                        .show()
                    true
                }
            })
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setToolbarTitle("细胞词库")
    }
}
