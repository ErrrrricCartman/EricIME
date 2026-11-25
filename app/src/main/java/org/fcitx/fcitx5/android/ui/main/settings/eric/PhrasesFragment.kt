/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.3：快捷短语与常用语
 */
package org.fcitx.fcitx5.android.ui.main.settings.eric

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputFilter
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.EricPhrases
import org.fcitx.fcitx5.android.data.eric.EricPhrases.Phrase
import org.fcitx.fcitx5.android.ui.common.BaseDynamicListUi
import org.fcitx.fcitx5.android.ui.common.OnItemChangedListener
import org.fcitx.fcitx5.android.ui.main.EditDeleteMenuProvider
import org.fcitx.fcitx5.android.ui.main.MainViewModel
import org.fcitx.fcitx5.android.ui.main.MainViewModel.ButtonMode
import org.fcitx.fcitx5.android.utils.materialTextInput
import org.fcitx.fcitx5.android.utils.onPositiveButtonClick
import org.fcitx.fcitx5.android.utils.str
import splitties.views.dsl.core.add
import splitties.views.dsl.core.lParams
import splitties.views.dsl.core.matchParent
import splitties.views.dsl.core.verticalLayout
import splitties.views.setPaddingDp

/**
 * 一份数据两种用法：填了编码的，打编码就出（快捷短语）；不填编码的，只在键盘工具栏的「常用语」面板里出现。
 * 保存后立即生效，不需要重新部署（见 [EricPhrases]）。
 */
class PhrasesFragment : Fragment(), OnItemChangedListener<Phrase> {

    private val viewModel: MainViewModel by activityViewModels()

    private lateinit var ui: BaseDynamicListUi<Phrase>

    private var dirty = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        ui = object : BaseDynamicListUi<Phrase>(
            requireContext(),
            Mode.FreeAdd("", converter = { Phrase("") }),
            EricPhrases.load(),
            enableOrder = true
        ) {
            override fun showEntry(x: Phrase): String = buildString {
                append("［").append(x.group.ifBlank { EricPhrases.DEFAULT_GROUP }).append("］ ")
                append(x.text.replace('\n', '⏎'))
                if (x.code.isNotBlank()) append("　").append(x.code)
            }

            override fun showEditDialog(title: String, entry: Phrase?, block: (Phrase) -> Unit) {
                showPhraseDialog(title, entry, block)
            }
        }
        ui.addOnItemChangedListener(this)
        ui.addTouchCallback()
        ui.setViewModel(viewModel)
        return ui.root
    }

    private fun showPhraseDialog(title: String, entry: Phrase?, block: (Phrase) -> Unit) {
        val ctx = requireContext()
        val (textLayout, textField) = ctx.materialTextInput {
            hint = getString(R.string.eric_phrase_text)
            helperText = getString(R.string.eric_phrase_text_hint)
        }
        textField.apply {
            isSingleLine = false
            minLines = 2
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        val (codeLayout, codeField) = ctx.materialTextInput {
            hint = getString(R.string.eric_phrase_code)
            helperText = getString(R.string.eric_phrase_code_hint)
        }
        codeField.apply {
            isSingleLine = true
            filters = arrayOf(InputFilter { source, _, _, _, _, _ ->
                source.filter { it in 'a'..'z' || it in 'A'..'Z' }.toString().lowercase()
            })
            imeOptions = EditorInfo.IME_ACTION_NEXT
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
        }
        val groups = EricPhrases.groups(ui.entries)
        val groupField = AutoCompleteTextView(ctx).apply {
            hint = getString(R.string.eric_phrase_group)
            isSingleLine = true
            threshold = 0
            setAdapter(ArrayAdapter(ctx, android.R.layout.simple_dropdown_item_1line, groups))
            setOnFocusChangeListener { v, hasFocus -> if (hasFocus) (v as AutoCompleteTextView).showDropDown() }
        }
        entry?.let {
            textField.setText(it.text)
            codeField.setText(it.code)
            groupField.setText(it.group)
        } ?: groupField.setText(EricPhrases.DEFAULT_GROUP)
        val layout = ctx.verticalLayout {
            setPaddingDp(20, 10, 20, 0)
            add(textLayout, lParams(matchParent))
            add(codeLayout, lParams(matchParent))
            add(groupField, lParams(matchParent))
        }
        AlertDialog.Builder(ctx)
            .setTitle(title)
            .setView(layout)
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
            .onPositiveButtonClick onClick@{
                val text = textField.str.trimEnd()
                if (text.isBlank()) {
                    textField.error = getString(R.string._cannot_be_empty, getString(R.string.eric_phrase_text))
                    textField.requestFocus()
                    return@onClick false
                }
                val group = groupField.text.toString().trim().ifEmpty { EricPhrases.DEFAULT_GROUP }
                block(Phrase(text, codeField.str.trim().lowercase(), group))
                true
            }
            .setCanceledOnTouchOutside(false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        viewModel.toolbarButton.value = if (ui.entries.isNotEmpty()) ButtonMode.EDIT else ButtonMode.NONE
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
    }

    override fun onItemAdded(idx: Int, item: Phrase) {
        dirty = true
        viewModel.toolbarButton.value = ButtonMode.EDIT
    }

    override fun onItemRemoved(idx: Int, item: Phrase) {
        dirty = true
    }

    override fun onItemRemovedBatch(indexed: List<Pair<Int, Phrase>>) {
        dirty = true
    }

    override fun onItemUpdated(idx: Int, old: Phrase, new: Phrase) {
        dirty = true
    }

    override fun onItemSwapped(fromIdx: Int, toIdx: Int, item: Phrase) {
        dirty = true
    }

    private fun saveIfDirty() {
        if (!dirty) return
        dirty = false
        val list = ui.entries.toList()
        val ctx = requireContext().applicationContext
        requireActivity().lifecycleScope.launch {
            withContext(Dispatchers.IO) { EricPhrases.save(list) }
            Toast.makeText(ctx, R.string.eric_phrase_saved, Toast.LENGTH_SHORT).show()
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.setToolbarTitle(getString(R.string.eric_phrases))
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
