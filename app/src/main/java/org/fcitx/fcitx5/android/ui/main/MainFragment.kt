/*
 * SPDX-License-Identifier: LGPL-2.1-or-later
 * SPDX-FileCopyrightText: Copyright 2021-2025 Fcitx5 for Android Contributors
 */
package org.fcitx.fcitx5.android.ui.main

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.core.view.MenuProvider
import androidx.lifecycle.Lifecycle
import androidx.preference.PreferenceCategory
import org.fcitx.fcitx5.android.R
import org.fcitx.fcitx5.android.ui.common.PaddingPreferenceFragment
import org.fcitx.fcitx5.android.ui.main.settings.SettingsRoute
import org.fcitx.fcitx5.android.utils.Const
import org.fcitx.fcitx5.android.utils.addCategory
import org.fcitx.fcitx5.android.utils.addPreference
import org.fcitx.fcitx5.android.utils.item
import org.fcitx.fcitx5.android.utils.navigateWithAnim

class MainFragment : PaddingPreferenceFragment() {

    override fun onViewCreated(
        view: View, savedInstanceState: Bundle?
    ) {
        super.onViewCreated(view, savedInstanceState)
        // AboutMenuProvider is tied to viewLifecycleOwner, so the about menu items
        // are automatically shown when this Fragment is visible and removed when it's not
        requireActivity().addMenuProvider(
            AboutMenuProvider(), viewLifecycleOwner, Lifecycle.State.STARTED
        )
    }

    private inner class AboutMenuProvider : MenuProvider {
        override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
            menu.item(R.string.faq) {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Const.faqUrl)))
            }
            menu.item(R.string.developer) {
                navigateWithAnim(SettingsRoute.Developer)
            }
            menu.item(R.string.about) {
                navigateWithAnim(SettingsRoute.About)
            }
        }

        override fun onMenuItemSelected(menuItem: MenuItem): Boolean = false
    }

    private fun PreferenceCategory.addDestinationPreference(
        @StringRes title: Int,
        @DrawableRes icon: Int,
        route: SettingsRoute
    ) {
        addPreference(title, icon = icon) {
            navigateWithAnim(route)
        }
    }

    /** Eric输入法：编辑符号面板「常用」页，空格分隔，顺序即显示顺序；清空恢复默认 */
    private fun ericEditCommonSymbols() {
        val ctx = requireContext()
        val input = android.widget.EditText(ctx).apply {
            setText(org.fcitx.fcitx5.android.input.picker.EricSymbols.commonText)
            minLines = 3
        }
        val container = android.widget.FrameLayout(ctx).apply {
            val pad = (20 * resources.displayMetrics.density).toInt()
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        androidx.appcompat.app.AlertDialog.Builder(ctx)
            .setTitle(R.string.eric_common_symbols)
            .setMessage(R.string.eric_common_symbols_summary)
            .setView(container)
            .setPositiveButton(android.R.string.ok) { _, _ ->
                org.fcitx.fcitx5.android.input.picker.EricSymbols.commonText = input.text.toString()
            }
            .setNeutralButton(R.string.default_) { _, _ ->
                org.fcitx.fcitx5.android.input.picker.EricSymbols.commonText = ""
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    override fun onCreatePreferences(savedInstanceState: Bundle?, rootKey: String?) {
        preferenceScreen = preferenceManager.createPreferenceScreen(requireContext()).apply {
            // Eric输入法的自研设置放在最上面，日常最常用
            addCategory(R.string.eric_settings_category) {
                addPreference(
                    R.string.eric_fuzzy_pinyin,
                    R.string.eric_fuzzy_pinyin_summary,
                    R.drawable.ic_baseline_language_24
                ) {
                    navigateWithAnim(SettingsRoute.EricFuzzyPinyin)
                }
                addPreference(
                    R.string.eric_custom_words,
                    R.string.eric_custom_words_summary,
                    R.drawable.ic_baseline_edit_24
                ) {
                    navigateWithAnim(SettingsRoute.EricCustomWords)
                }
                addPreference(
                    R.string.eric_cells,
                    R.string.eric_cells_summary,
                    R.drawable.ic_baseline_library_books_24
                ) {
                    navigateWithAnim(SettingsRoute.EricCells)
                }
                addPreference(
                    R.string.eric_phrases,
                    R.string.eric_phrases_summary,
                    R.drawable.ic_baseline_library_books_24
                ) {
                    navigateWithAnim(SettingsRoute.EricPhrases)
                }
                addPreference(
                    R.string.eric_ai_settings,
                    R.string.eric_ai_settings_summary,
                    R.drawable.ic_baseline_keyboard_voice_24
                ) {
                    navigateWithAnim(SettingsRoute.EricAi)
                }
                addPreference(
                    R.string.eric_tools,
                    R.string.eric_tools_summary,
                    R.drawable.ic_baseline_auto_awesome_24
                ) {
                    navigateWithAnim(SettingsRoute.EricTools)
                }
                addPreference(
                    R.string.eric_common_symbols,
                    R.string.eric_common_symbols_summary,
                    R.drawable.ic_baseline_format_quote_24
                ) {
                    ericEditCommonSymbols()
                }
            }
            addCategory("输入引擎（Fcitx）") { // Eric输入法 v0.3：分组名改成中文
                addDestinationPreference(
                    R.string.global_options,
                    R.drawable.ic_baseline_tune_24,
                    SettingsRoute.GlobalConfig
                )
                addDestinationPreference(
                    R.string.input_methods,
                    R.drawable.ic_baseline_language_24,
                    SettingsRoute.InputMethodList
                )
                addDestinationPreference(
                    R.string.addons,
                    R.drawable.ic_baseline_extension_24,
                    SettingsRoute.AddonList
                )
            }
            addCategory("界面与键盘") {
                addDestinationPreference(
                    R.string.theme,
                    R.drawable.ic_baseline_palette_24,
                    SettingsRoute.Theme
                )
                addDestinationPreference(
                    R.string.virtual_keyboard,
                    R.drawable.ic_baseline_keyboard_24,
                    SettingsRoute.VirtualKeyboard
                )
                addDestinationPreference(
                    R.string.candidates_window,
                    R.drawable.ic_baseline_list_alt_24,
                    SettingsRoute.CandidatesWindow
                )
                addDestinationPreference(
                    R.string.clipboard,
                    R.drawable.ic_clipboard,
                    SettingsRoute.Clipboard
                )
                addDestinationPreference(
                    R.string.emoji_and_symbols,
                    R.drawable.ic_baseline_emoji_symbols_24,
                    SettingsRoute.Symbol
                )
                addDestinationPreference(
                    R.string.plugins,
                    R.drawable.ic_baseline_android_24,
                    SettingsRoute.Plugin
                )
                addDestinationPreference(
                    R.string.advanced,
                    R.drawable.ic_baseline_more_horiz_24,
                    SettingsRoute.Advanced
                )
            }
        }
    }
}