/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * Eric输入法 v0.5：AI 指令列表
 */
package org.fcitx.fcitx5.android.ui.main.settings.eric

import android.app.AlertDialog
import android.os.Bundle
import android.text.InputType
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.CheckBox
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.lifecycle.Lifecycle
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts.Output
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts.Prompt
import org.fcitx.fcitx5.android.data.eric.ai.EricAiPrompts.Source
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
 * 每条指令就是键盘 AI 面板里的一个按钮：名字、要求、处理哪段文字、结果怎么写回、放在哪一组。
 */
class AiPromptsFragment : Fragment(), OnItemChangedListener<Prompt> {

    private val viewModel: MainViewModel by activityViewModels()

    private lateinit var ui: BaseDynamicListUi<Prompt>

    private var dirty = false

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        ui = object : BaseDynamicListUi<Prompt>(
            requireContext(),
            Mode.FreeAdd("", converter = { Prompt("", "") }),
            EricAiPrompts.load(),
            enableOrder = true
        ) {
            override fun showEntry(x: Prompt): String = buildString {
                append("［").append(x.group.ifBlank { "改写" }).append("］ ").append(x.name)
                append("\n").append(x.instruction.take(40)).append(if (x.instruction.length > 40) "…" else "")
            }

            override fun showEditDialog(title: String, entry: Prompt?, block: (Prompt) -> Unit) {
                showPromptDialog(title, entry, block)
            }
        }
        ui.addOnItemChangedListener(this)
        ui.addTouchCallback()
        ui.setViewModel(viewModel)
        return ui.root
    }

    private fun showPromptDialog(title: String, entry: Prompt?, block: (Prompt) -> Unit) {
        val ctx = requireContext()
        val (nameLayout, nameField) = ctx.materialTextInput { hint = "按钮名字" }
        nameField.isSingleLine = true
        val (insLayout, insField) = ctx.materialTextInput {
            hint = "要求"
            helperText = "告诉 AI 怎么处理，例如「改成更正式的语气」"
        }
        insField.apply {
            isSingleLine = false
            minLines = 2
            maxLines = 6
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        }
        fun label(text: String) = TextView(ctx).apply {
            this.text = text
            setPadding(0, ctx.resources.displayMetrics.density.times(10).toInt(), 0, 0)
        }
        val sourceSpinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, Source.entries.map { it.label })
        }
        val outputSpinner = Spinner(ctx).apply {
            adapter = ArrayAdapter(ctx, android.R.layout.simple_spinner_dropdown_item, Output.entries.map { it.label })
        }
        val groupField = AutoCompleteTextView(ctx).apply {
            hint = "分组"
            isSingleLine = true
            threshold = 0
            setAdapter(ArrayAdapter(ctx, android.R.layout.simple_dropdown_item_1line, EricAiPrompts.groups(ui.entries).ifEmpty { EricAiPrompts.groupsOrder }))
            setOnFocusChangeListener { v, hasFocus -> if (hasFocus) (v as AutoCompleteTextView).showDropDown() }
        }
        val generateBox = CheckBox(ctx).apply { text = "用「生成」的模型和思考等级（较长的写作）" }
        entry?.let {
            nameField.setText(it.name)
            insField.setText(it.instruction)
            sourceSpinner.setSelection(it.sourceEnum.ordinal)
            outputSpinner.setSelection(it.outputEnum.ordinal)
            groupField.setText(it.group)
            generateBox.isChecked = it.generate
        } ?: groupField.setText("改写")
        val layout = ctx.verticalLayout {
            setPaddingDp(20, 10, 20, 0)
            add(nameLayout, lParams(matchParent))
            add(insLayout, lParams(matchParent))
            add(label("处理哪段文字"), lParams(matchParent))
            add(sourceSpinner, lParams(matchParent))
            add(label("结果怎么写回"), lParams(matchParent))
            add(outputSpinner, lParams(matchParent))
            add(groupField, lParams(matchParent))
            add(generateBox, lParams(matchParent))
        }
        AlertDialog.Builder(ctx)
            .setTitle(title)
            .setView(android.widget.ScrollView(ctx).apply { addView(layout) })
            .setPositiveButton(android.R.string.ok, null)
            .setNegativeButton(android.R.string.cancel, null)
            .show()
            .onPositiveButtonClick onClick@{
                val name = nameField.str.trim()
                val ins = insField.str.trim()
                if (name.isEmpty()) {
                    nameField.error = getString(R.string._cannot_be_empty, "按钮名字"); return@onClick false
                }
                if (ins.isEmpty()) {
                    insField.error = getString(R.string._cannot_be_empty, "要求"); return@onClick false
                }
                block(
                    Prompt(
                        name = name,
                        instruction = ins,
                        source = Source.entries[sourceSpinner.selectedItemPosition].name,
                        output = Output.entries[outputSpinner.selectedItemPosition].name,
                        group = groupField.text.toString().trim().ifEmpty { "改写" },
                        generate = generateBox.isChecked
                    )
                )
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

    override fun onItemAdded(idx: Int, item: Prompt) {
        dirty = true
        viewModel.toolbarButton.value = ButtonMode.EDIT
    }

    override fun onItemRemoved(idx: Int, item: Prompt) {
        dirty = true
    }

    override fun onItemRemovedBatch(indexed: List<Pair<Int, Prompt>>) {
        dirty = true
    }

    override fun onItemUpdated(idx: Int, old: Prompt, new: Prompt) {
        dirty = true
    }

    override fun onItemSwapped(fromIdx: Int, toIdx: Int, item: Prompt) {
        dirty = true
    }

    override fun onStart() {
        super.onStart()
        viewModel.setToolbarTitle("AI 指令")
    }

    override fun onStop() {
        if (dirty) {
            dirty = false
            EricAiPrompts.save(ui.entries.toList())
            Toast.makeText(requireContext().applicationContext, R.string.eric_phrase_saved, Toast.LENGTH_SHORT).show()
        }
        ui.exitMultiSelect()
        super.onStop()
    }

    override fun onDestroy() {
        ui.removeItemChangedListener()
        super.onDestroy()
    }
}
