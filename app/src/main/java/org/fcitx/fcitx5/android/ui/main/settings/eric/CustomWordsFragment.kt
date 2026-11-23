/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法：自定义词语（写入雾凇拼音的 custom_phrase.txt）
 */
package org.fcitx.fcitx5.android.ui.main.settings.eric

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.MenuProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.EricRime
import org.fcitx.fcitx5.android.data.eric.EricRime.Word
import org.fcitx.fcitx5.android.ui.common.BaseDynamicListUi
import org.fcitx.fcitx5.android.ui.common.OnItemChangedListener
import org.fcitx.fcitx5.android.ui.main.EditDeleteMenuProvider
import org.fcitx.fcitx5.android.ui.main.MainViewModel
import org.fcitx.fcitx5.android.ui.main.MainViewModel.ButtonMode
import org.fcitx.fcitx5.android.utils.item
import org.fcitx.fcitx5.android.utils.materialTextInput
import org.fcitx.fcitx5.android.utils.onPositiveButtonClick
import org.fcitx.fcitx5.android.utils.str
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.verticalLayout
import splitties.views.setPaddingDp

class CustomWordsFragment : Fragment(), OnItemChangedListener<Word> {

    private val viewModel: MainViewModel by activityViewModels()

    private lateinit var ui: BaseDynamicListUi<Word>

    /** 列表有改动时置 true，离开页面时保存并重新部署 */
    private var dirty = false

    private val exportLauncher =
        registerForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
            uri ?: return@registerForActivityResult
            val ctx = requireContext().applicationContext
            val text = EricRime.exportWords(ui.entries)
            lifecycleScope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(text.toByteArray()) }
                }.isSuccess
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        ctx, if (ok) R.string.eric_export_done else R.string.eric_export_failed,
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }

    private val importLauncher =
        registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
            uri ?: return@registerForActivityResult
            val ctx = requireContext().applicationContext
            lifecycleScope.launch {
                val words = withContext(Dispatchers.IO) {
                    runCatching {
                        ctx.contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
                    }.map { EricRime.parseWords(it) }.getOrNull()
                }
                if (words == null) {
                    Toast.makeText(ctx, R.string.eric_import_failed, Toast.LENGTH_SHORT).show()
                    return@launch
                }
                // 已存在的「词汇+编码」不重复添加
                val existing = ui.entries.map { it.text to it.code }.toSet()
                val added = words.filter { (it.text to it.code) !in existing }.distinctBy { it.text to it.code }
                added.forEach { ui.addItem(item = it) }
                Toast.makeText(
                    ctx, getString(R.string.eric_import_done, added.size), Toast.LENGTH_SHORT
                ).show()
            }
        }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        ui = object : BaseDynamicListUi<Word>(
            requireContext(),
            Mode.FreeAdd("", converter = { Word("", "") }),
            EricRime.loadWords(),
            enableOrder = true
        ) {
            override fun showEntry(x: Word): String = buildString {
                append(x.text)
                append("　")
                append(x.code)
                if (x.weight > 0) append("　").append(x.weight)
            }

            override fun showEditDialog(title: String, entry: Word?, block: (Word) -> Unit) {
                showWordDialog(title, entry, block)
            }
        }
        ui.addOnItemChangedListener(this)
        ui.addTouchCallback()
        ui.setViewModel(viewModel)
        return ui.root
    }

    private fun showWordDialog(title: String, entry: Word?, block: (Word) -> Unit) {
        val ctx = requireContext()
        val (textLayout, textField) = ctx.materialTextInput {
            hint = getString(R.string.eric_word_text)
        }
        textField.apply {
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_NEXT
        }
        val (codeLayout, codeField) = ctx.materialTextInput {
            hint = getString(R.string.eric_word_code)
            helperText = getString(R.string.eric_word_code_hint)
        }
        codeField.apply {
            isSingleLine = true
            filters = arrayOf(InputFilter { source, _, _, _, _, _ ->
                source.filter { it in 'a'..'z' || it in 'A'..'Z' }.toString().lowercase()
            })
            imeOptions = EditorInfo.IME_ACTION_NEXT
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val (weightLayout, weightField) = ctx.materialTextInput {
            hint = getString(R.string.eric_word_weight)
            helperText = getString(R.string.eric_word_weight_hint)
        }
        weightField.apply {
            isSingleLine = true
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        entry?.let {
            textField.setText(it.text)
            codeField.setText(it.code)
            if (it.weight > 0) weightField.setText(it.weight.toString())
        }
        val layout = ctx.verticalLayout {
            setPaddingDp(20, 10, 20, 0)
            add(textLayout, lParams(matchParent))
            add(codeLayout, lParams(matchParent))
            add(weightLayout, lParams(matchParent))
        }
        AlertDialog.Builder(ctx)
            .setTitle(title)
            .setView(layout)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
            .onPositiveButtonClick onClick@{
                val text = textField.str.trim()
                if (text.isEmpty()) {
                    textField.error = getString(R.string._cannot_be_empty, getString(R.string.eric_word_text))
                    textField.requestFocus()
                    return@onClick false
                }
                val code = codeField.str.trim().lowercase()
                if (code.isEmpty()) {
                    codeField.error = getString(R.string._cannot_be_empty, getString(R.string.eric_word_code))
                    codeField.requestFocus()
                    return@onClick false
                }
                val weight = weightField.str.toIntOrNull()?.coerceAtLeast(0) ?: 0
                block(Word(text, code, weight))
                true
            }
            .setCanceledOnTouchOutside(false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel.toolbarButton.value =
            if (ui.entries.isNotEmpty()) ButtonMode.EDIT else ButtonMode.NONE
        requireActivity().addMenuProvider(
            EditDeleteMenuProvider(
                buttonMode = viewModel.toolbarButton,
                editButtonAction = { ui.enterMultiSelect(requireActivity().onBackPressedDispatcher) },
                deleteButtonAction = { ui.deleteSelected(); ui.exitMultiSelect() },
                menuHost = requireActivity(),
                lifecycleOwner = viewLifecycleOwner,
            ),
            viewLifecycleOwner,
            Lifecycle.State.STARTED
        )
        requireActivity().addMenuProvider(object : MenuProvider {
            override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                menu.item(R.string.eric_import_words) { importLauncher.launch("text/*") }
                menu.item(R.string.eric_export_words) { exportLauncher.launch("eric_custom_words.txt") }
            }

            override fun onMenuItemSelected(menuItem: MenuItem): Boolean = false
        }, viewLifecycleOwner, Lifecycle.State.STARTED)
    }

    override fun onItemAdded(idx: Int, item: Word) {
        dirty = true
        viewModel.toolbarButton.value = ButtonMode.EDIT
    }

    override fun onItemRemoved(idx: Int, item: Word) {
        dirty = true
    }

    override fun onItemRemovedBatch(indexed: List<Pair<Int, Word>>) {
        dirty = true
    }

    override fun onItemUpdated(idx: Int, old: Word, new: Word) {
        dirty = true
    }

    override fun onItemSwapped(fromIdx: Int, toIdx: Int, item: Word) {
        dirty = true
    }

    private fun saveIfDirty() {
        if (!dirty) return
        dirty = false
        val words = ui.entries.toList()
        val ctx = requireContext().applicationContext
        requireActivity().lifecycleScope.launch {
            withContext(Dispatchers.IO) { EricRime.saveWords(words) }
            viewModel.fcitx.runOnReady { EricRime.deploy(this) }
            Toast.makeText(ctx, R.string.eric_deploying, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setToolbarTitle(getString(R.string.eric_custom_words))
    }

    override fun onStop() {
        saveIfDirty()
        ui.exitMultiSelect()
        super.onStop()
    }

    override fun onDestroy() {
        ui.removeItemChangedListener()
        super.onDestroy()
    }
}
