# Eric输入法 交接文档（新对话必读）

最后更新：2026-11-25 · v0.3 已打包，等用户测试反馈

## 1. 先读这几份

| 文件 | 内容 |
| --- | --- |
| `doc/需求与技术方案.md` | 需求和技术方案的主版本（只改本地文档，不改在线文档），版本计划在「版本开发计划」一节 |
| `doc/测试用例-v0.1.md`、`doc/测试用例-v0.2.md`、`doc/测试用例-v0.3.md` | 每版交付时附的测试用例表，用户填结果后发回来 |
| `doc/images/v0.3-preview/` | v0.3 界面预览截图（已发布为预览页，见第 4 节） |

用户习惯：所有回复用中文；每个版本完成后在 `doc/` 下给测试用例表。

## 2. 项目结构和构建

- 源码：`D:\EricIME\fcitx5-android`（fork 自 fcitx5-android），开发分支 `eric`，v0.1、v0.2–v0.3 已在本地提交。`origin` 是上游仓库，不要往它推；用户自己的私有仓库是远程 `github`（https://github.com/ErrrrricCartman/EricIME ，2026-11-25 首次推送，默认分支 `eric`）。只在用户要求时提交和推送。
- 2026-11-25 起 `doc/` 和 `scripts/` 也进 git（仓库里的 `fcitx5-android\doc`、`fcitx5-android\scripts`）。`D:\EricIME\scripts` 是指向仓库里 scripts 的目录链接（junction）。**`D:\EricIME\doc` 是主版本**：用户的 Google Drive 电脑版在同步这个文件夹（GoogleDriveFS 一直打开着它），不能删、不能改名、不能换成链接，否则 Drive 可能把云端文件也删掉。文档一律改 `D:\EricIME\doc`；提交 git 前先把它同步到仓库：`robocopy D:\EricIME\doc D:\EricIME\fcitx5-android\doc /MIR /XD .tmp.driveupload`（排除 Google Drive 的临时上传目录），再提交。
- 自研代码基本都带 `Eric` 前缀，搜 `Eric输入法` 能找到所有改动点。主要文件：
  - `app/.../data/eric/EricRime.kt`：Rime 补丁（模糊音、纠错、过滤器）、自定义词语、置顶、方案切换、部署
  - `app/.../input/keyboard/`：`EricKeys.kt`（按键定义）、`T9Keyboard.kt` / `EricT9.kt`（9 键和筛选栏、拼音预编辑）、`KeyboardWindow.kt`（26/9 键切换、中英日切换）
  - `app/.../input/eric/`：`EricExpressionWindow.kt` / `EricExpressionData.kt`（v0.3 表情面板：Emoji / 颜文字 / 符号）
  - `plugin/rime/src/main/cpp/eric/`：自制 Rime 文件（日语方案、`eric_katakana.lua`、`eric_recent.lua`、9 键短语模板）
- Rime 和雾凇词库内置在主程序（v0.2 起），`plugin/rime/src/main/cpp/CMakeLists.txt` 负责把 Rime 数据装进 APK 的 assets。
- 构建：`powershell -ExecutionPolicy Bypass -File D:\EricIME\scripts\build.ps1`（只编 arm64-v8a，增量构建约 1 分钟）。产物在 `app/build/outputs/apk/debug/`，发布时复制到 `D:\EricIME\release\v0.x\EricIME-v0.x-debug.apk`。
- 包名 `com.eric.ime.debug`；Rime 用户目录在手机上是 `/sdcard/Android/data/com.eric.ime.debug/files/data/rime`。

## 3. 模拟器测试

- 模拟器 `emulator-5554`（Android 14 x86_64，靠系统自带的 ARM 转译跑 arm64 APK），adb 在 `%LOCALAPPDATA%\Android\Sdk\platform-tools\adb.exe`。
- 装包后要重新选输入法：`adb shell ime set com.eric.ime.debug/org.fcitx.fcitx5.android.input.FcitxInputMethodService`。覆盖安装后第一次是英文，点一次「中/英」即可。
- 测试用的输入框：联系人 App 顶部搜索框（坐标约 400,146）。
- 用 `adb exec-out screencap -p > x.png` 截图。用 shell 循环连续 `adb shell input tap` 时要加 `< /dev/null`，否则 adb 会吞掉循环剩下的输入。
- 深色模式：`adb shell cmd uimode night yes/no`。

## 4. v0.3 进度

用户在 v0.2 测试后提的问题（2026-11-25）和处理情况：

| 问题 | 状态 | 做法 |
| --- | --- | --- |
| R-01 选过的字不靠前（打 shi 选「实」） | 已修，模拟器验证 | 雾凇按累计词频排序，常用的「是」压着「实」。新增 `eric_recent.lua`：记录「编码 → 最近一次点选的候选」，下次排第一；不越过置顶/自定义短语（quality ≥ 50）。全拼里选的词会同时换算成 9 键数字编码记一份 |
| M-01 长按候选没有「置顶」 | 已修，模拟器验证 | 用户用的是 9 键，预编辑是数字，v0.2 只认字母。现在 9 键从候选的拼音注释取编码；自定义词语同时生成 `custom_phrase_t9.txt`（数字编码），26 键加的词和置顶在 9 键也生效 |
| 9 键左上角显示数字 | 已修，模拟器验证 | t9 方案恢复拼音注释（spelling_hints），候选栏隐藏注释，预编辑用注释把数字显示成拼音（ni'hao'wo） |
| 键盘整体拉高 | 已改 | 高度默认值 30% → 34%（`AppPrefs.keyboardHeightPercent`） |
| 9 键行距太大 | 已改 | 9 键按键上下边距 3dp（`T9Keyboard.create` + `KeyView.ericVerticalMarginOverride`） |
| 9 键 ^_^ 后的面板 | 已改 | 新的表情面板，参考用户截图；表情包、斗图需要图片素材，没做 |
| 美化 UI | 已做一轮，**等用户确认** | 首选候选蓝色、去掉候选竖线、预编辑改圆角小条、符号面板并入表情面板、数字键盘图标统一 |

另外修了一个 bug：Rime 停在日语方案时（例如首次部署过程中），按「中/英」回不到中文。现在只有用户主动选了日语（`want_japanese`）才保持日语。

补丁版本：`EricRime.PATCH_VERSION = 3`。升级安装后会重新生成补丁，并在 fcitx 就绪后完整部署一次（`Fcitx.ericDeployMissingSchemas`）。

**UI 第一轮**：用户已确认（预览页 https://claude.ai/artifact/KeBXqTUi3K2n4SwjLP3fcP ），表情包/斗图不做。用户又要求看剪贴板和设置界面 → 第二轮预览（见下）。

**v0.3 效率工具（2026-11-25 已写完，模拟器验证过的打 ✓）**：
- 快捷短语与常用语 ✓：`data/eric/EricPhrases.kt`（数据 json + 生成 `eric_phrases.txt`）、`eric_phrase.lua`（lua 翻译器，每 2 秒检查版本号，改完不用部署；支持 {日期}{时间}{星期}{年}{月}{日}）、设置页 `PhrasesFragment`、工具栏新按钮 → `input/eric/EricPhraseWindow.kt`
- 验证码一键填 ✓：`data/eric/EricOtp.kt`（READ_SMS + ContentObserver，键盘弹出时查 5 分钟内短信；用过的存哈希防止进程重启后再出现），复用剪贴板建议条显示（`KawaiiBarComponent.ericRefreshOtp`）。模拟器用 `adb emu sms send 号码 内容` 测
- 批量删除撤销 ✓：`input/eric/EricUndo.kt`，删除键左滑删掉后建议条显示「撤销删除」6 秒
- 按 App 记忆中英文 ✓：`FcitxInputMethodService.ericApplyAppLanguage`，中/英键手动切换时记录（`KeyboardWindow.ericRememberAppLanguage`）
- 单手模式 ✓（`InputView` 左右留白 18%，点空白换边、长按退出）、数字行 ✓（`TextKeyboard.ericLayout`）
- 剪贴板：卡片加时间、置顶标蓝、圆角 10dp；未置顶条目默认 7 天自动清理（`ClipboardManager.ericRemoveExpired`）。没做搜索（输入法面板里没法再打字搜索）
- 设置页：Eric 配色（`values/themes.xml`、`eric_colors.xml` 含深色）、每组白色圆角卡片（`MyPreferenceFragment.EricCardDecoration`）、新页面 `ToolsFragment`「效率工具与布局」
- 功能菜单（logo）图标底改圆角方块（`StatusAreaEntryUi`）✓
- 补丁版本 `PATCH_VERSION = 4`（加了 eric_phrase 翻译器）
- `eric_recent.lua`：同一档 quality 之间也能调整顺序；不会把普通候选挪到 quality ≥ 50 的前面

**UI 第二轮**（2026-11-25）：剪贴板、功能菜单、设置页、常用语面板、验证码条、撤销条、单手、数字行的截图在同一个预览页最上面（图片 `doc/images/v0.3-preview/r2_*.jpg`），用户已确认；剪贴板默认 7 天清理也确认了。

**v0.3 已交付（2026-11-25）**：`D:\EricIME\release\v0.3\EricIME-v0.3-debug.apk`，测试用例 `doc/测试用例-v0.3.md`，需求文档已加「v0.3 实现要点」。打包前自测修了一个 bug：置顶的词和普通候选同时出现（如两个「是」），原因是 `eric_recent.lua` 把候选扣在手里时 Rime 的 uniquifier 看不到它们，现在过滤器自己去重。

**下一步**：等用户发回 v0.3 测试结果并修问题。用户说剪贴板独立搜索框是必要的，排在后面 → 需求文档版本计划里新增 **v0.3.1 剪贴板搜索**（面板里加能打字的搜索框）。之后是 v0.4 语音输入。所有 v0.2、v0.3 改动都还没提交 git，用户没要求不要提交。

模拟器状态：系统语言已改成中文（`adb root` 后 `setprop persist.sys.locale zh-CN; setprop ctl.restart zygote`），输入法菜单、剪贴板标题会显示中文；数字行已关。剪贴板列表在模拟器上置顶/删除后要过一两秒才刷新（上游 Room 分页异步刷新，ARM 转译慢），不是 bug。往剪贴板塞内容：在输入框里 `adb shell input text` 后发 `input keycombination 113 29`（全选）和 `input keyevent 278`（复制）。


## 5. 已知注意事项

- 用 PowerShell 的 `Set-Content -Encoding utf8` 会给文件加 BOM，改源码用编辑工具或 Python。
- 在 Python 脚本里写 Kotlin 的 `'\''` 字符字面量容易被转义吃掉，改完要编译确认。
- `AutoScaleTextView`（候选文字）画字时不认颜色 span，颜色要直接 `setTextColor`。
- 空格上屏第一个候选不会触发 Rime 的 select_notifier，所以 `eric_recent` 只记点选，这符合预期。
