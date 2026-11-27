# Eric输入法 交接文档（新对话必读）

最后更新：2026-11-26 晚 · 新增独立小应用「验证码复制」（第 11 节）；v1.3（分词记忆、完全匹配优先）已打包等用户测试（第 10 节）；v1.2 见第 8 节；Gemini 真实 Key 已拿到并在美国 VPS 上测通，App 改成优先走 IPv4（第 9 节）

## 1. 先读这几份

| 文件 | 内容 |
| --- | --- |
| `doc/需求与技术方案.md` | 需求和技术方案的主版本（只改本地文档，不改在线文档），版本计划在「版本开发计划」一节 |
| `doc/测试用例-v*.md`（v0.1 – v1.3） | 每版交付时附的测试用例表，用户填结果后发回来 |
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
| 9 键 ^_^ 后的面板 | 已改 | 新的表情面板，参考用户截图；表情包、斗图用户确认不做 |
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

**v0.3 之后**：用户说「直接做到你能做的最强版本，后面一并测试」；表情包 / 斗图不做；另加「输入翻译」（像讯飞的「译」：单独的输入条，英日西法意五种语言，优先级不高，排成 v0.6）。见第 6 节。

模拟器状态：系统语言已改成中文（`adb root` 后 `setprop persist.sys.locale zh-CN; setprop ctl.restart zygote`），输入法菜单、剪贴板标题会显示中文；数字行已关。剪贴板列表在模拟器上置顶/删除后要过一两秒才刷新（上游 Room 分页异步刷新，ARM 转译慢），不是 bug。往剪贴板塞内容：在输入框里 `adb shell input text` 后发 `input keycombination 113 29`（全选）和 `input keyevent 278`（复制）。


## 6. v0.3.1 – v1.0（2026-11-25 写完，待验证）

代码要点写在 `需求与技术方案.md` 的「v0.3.1 – v1.0 实现要点」，测试用例是 `doc/测试用例-v1.0.md`。新文件：
- `input/eric/`：`EricInputBar.kt`（输入条 + `EricHost` 输入框编号）、`EricStrip.kt`（工具栏上方那一条）、`EricClipboardSearch.kt`、`EricVoice.kt`、`EricPermissionActivity.kt`、`EricAiSession.kt`（AI 写回规则）、`EricAiWindow.kt`、`EricTranslate.kt`
- `data/eric/ai/`：`EricAi.kt`（设置、用量、统计）、`EricSecrets.kt`（Keystore 加密 Key）、`EricLlm.kt`（Gemini / OpenAI 兼容、SSE、429 切换）、`EricAiPrompts.kt`
- `data/eric/`：`EricClipKind.kt`（剪贴板识别）、`EricCells.kt`（.scel 细胞词库）；`EricTools.kt` 加了成对符号、无痕模式
- 设置页：`AiFragment`（AI 与语音）、`AiPromptsFragment`（AI 指令）、`CellsFragment`（细胞词库）；`ToolsFragment` 加了成对符号、无痕、备份入口
- 工具栏加了「译」和 AI（星星）按钮；话筒改成自己的语音输入（按住说话 / 点按）
- `scripts/mock_ai_server.py`：本地模拟 Gemini 和百炼接口（没有真实 Key 时测试用）

**2026-11-26 状态**：已打包 `release\v1.0\EricIME-v1.0-debug.apk`，测试用例 `doc/测试用例-v1.0.md`（开头一节是 v0.3 测试反馈的修复 F-01 ~ F-13）。

模拟器上验证过：剪贴板搜索（输入条、结果粘贴）、9 键筛选顺序、ne 出「那」、926943646 出「验证码」、数字键盘新布局、成对符号和跳过右半边、讯飞样式展开候选（翻页、拼音条）、预编辑放大和中间改拼音、AI 改写（预览 / 替换）、输入翻译（未上屏译文 / 完成上屏 / 语言选择）、语音（录音 / 识别 / 整理稿逐字稿 / 上屏）、免费 Key 每日额度 429 自动转付费并停用到太平洋 0 点。AI 相关都是用模拟服务器测的，没有真实 Key。
没在模拟器上测：细胞词库导入（手头没有 .scel 文件）、无痕模式、备份导出导入、百炼接口、深色模式下的新界面。

**模拟器**：不是 MuMu，是装在 D 盘的官方模拟器 eric34（`D:\Android\Sdk\emulator\emulator.exe -avd eric34`，启动前要设 `ANDROID_AVD_HOME=D:\Android\avd`、`ANDROID_SDK_ROOT=D:\Android\Sdk` 等环境变量，完整命令在本文件第 3 节下面）。卡死时 `adb emu kill` 后重开，加 `-cores 6 -memory 6144`。测 AI 时：`python scripts/mock_ai_server.py` + `adb reverse tcp:8765 tcp:8765`，设置里把 API 地址改成 `http://127.0.0.1:8765`，Key 填 `free-ok` / `paid-ok` / `free-day` 等（见脚本开头说明）。

启动命令（PowerShell）：
```
$env:ANDROID_USER_HOME="D:\Android\home"; $env:ANDROID_EMULATOR_HOME="D:\Android\home"; $env:ANDROID_AVD_HOME="D:\Android\avd"; $env:ANDROID_SDK_ROOT="D:\Android\Sdk"; $env:ANDROID_HOME="D:\Android\Sdk"; $env:TEMP="D:\Android\tmp"; $env:TMP="D:\Android\tmp"; & D:\Android\Sdk\emulator\emulator.exe -avd eric34 -no-boot-anim -gpu auto -cores 6 -memory 6144
```

提交 git 要等用户开口；提交前先把 `D:\EricIME\doc` 同步进仓库。

## 7. v1.1（2026-11-26，v1.0 测试反馈）

用户测 v1.0 后提了 5 个问题，全部修完并在模拟器上验证：`D:\EricIME\release\v1.1\EricIME-v1.1-debug.apk`，测试用例 `doc/测试用例-v1.1.md`，实现要点写在需求文档「v1.1 实现要点」。

| 问题 | 做法 |
| --- | --- |
| 9 键按 3 左侧 d e f，但出的是 e（饿） | `eric_t9order.lua` 过滤器让第一个候选跟筛选栏第一项一致，Rime 没出 d 的字时用字母 d 再查一次；筛选栏把第一个候选对应的拼音挪到最前（`EricT9.orderedOptions`） |
| 点选分词改成讯飞交互 | 点过的拼音加下划线；全部点完时筛选栏保留最后一栏并高亮；删除键先撤销最后一次点选（`eric_t9edit.lua`） |
| 选了「赚你」后再点 qian 全乱 | 原因是连发退格时 Rime 第一下退格撤销了「赚你」。改成键盘用 F35 包住命令发给 `eric_t9edit.lua`，在 Rime 里直接改输入串 |
| 剪贴板挡住工具栏 | 建议（剪贴板 / 验证码 / 撤销删除）改成工具栏上方单独一行，带 ✕ |
| 功能菜单美化 + 定制工具栏 | `EricToolbar`（4–6 个，默认 6 个，常用语挪进菜单）、`EricFunctionPanel`（卡片网格 + 定制：⊖、长按拖动、恢复默认、保存，不保存丢弃） |
| 符号「常用」页按使用次数排序（之后追加） | `EricExpressionData.addSymbolUse` 记次数，打开面板时稳定排序；9 键左侧标点栏不变（用户确认） |

调试 Rime 的 lua 小技巧：Rime 优先加载用户目录的 `lua/`，可以把改过的脚本 `adb push` 到 `/sdcard/Android/data/com.eric.ime.debug/files/data/rime/lua/`，`am force-stop com.eric.ime.debug` 后重新弹键盘即生效，不用重编（测完记得删掉，否则会盖住 APK 里的版本）。`log.error(...)` 的输出在 logcat 的 `rime.fcitx-rime` 标签。注意 `am force-stop` 后默认输入法会被系统换回 Gboard，要重新 `ime set`。

## 8. v1.2（2026-11-26）

用户测 v1.0、v1.1：除 AI 相关外全部通过（API Key 还没申请，AI 只用模拟服务器测过）。v1.1 已提交并推送（含符号常用页排序）。

| 需求 | 状态 | 做法 |
| --- | --- | --- |
| 剪贴板也能放进常驻工具栏 | 已做，模拟器验证 | `EricToolbar.Tool.Clipboard`、`ButtonsBarUi.clipboardButton`、新图标 `ic_eric_clipboard`；功能菜单去掉原来的剪贴板固定项 |
| 候选里生僻词太多（柑园、苷元、蛱蝶、笠贝…） | 已做，模拟器验证（hao'yuan、ji'bei 截图里的生僻词都没了） | `scripts/eric_filter_dicts.py` 筛出 `plugin/rime/src/main/cpp/eric/cn_dicts`（CMake 改装这份，雾凇子模块不动）：腾讯词库清空、base 删权重 < 100、含生僻字的词删掉；`PATCH_VERSION = 12`。改阈值后重跑脚本 |

已打包 `D:\EricIME\release\v1.2\EricIME-v1.2-debug.apk`（腾讯词库去掉后 APK 从 94 MB 降到 86 MB，补丁版本 12 的部署在模拟器上约 11 秒）。测试用例 `doc/测试用例-v1.2.md`，实现要点在需求文档「v1.2 实现要点」。

## 9. Gemini 真实 Key 调试（2026-11-26 晚，已提交）

- **Key**：`D:\EricIME\secrets\gemini-key.txt` 第 2 行是付费 Key（仓库外，别回显）。AI Studio 从 2026 年起只发 `AQ.` 开头的新格式 Key，放 `x-goog-api-key` 头照常能用。
- **模型**：`gemini-4-hydrogen`（默认值）真实存在，付费 Key 测通约 4 秒；`gemini-3.8-flash`、`gemini-3.5-flash-lite`、`gemini-3.5-transcribe` 也可用；`gemini-2.5-*` 对新用户返回 404。免费 Key 在高峰期所有模型都 503。
- **地区限制**：这台电脑（公司网络）调 Google 接口一律 400「User location is not supported」，换 IPv4 也一样，所以本机和模拟器测不了真实 Gemini。用户的美国 VPS（地址在 Claude 记忆 api-keys-location 里，本机 SSH 密钥免密）走 IPv4 正常、走 IPv6 也报地区不支持。测试方法：把 Key 通过标准输入传过去（`grep ... | ssh <VPS> 'read -r K; curl -4 ...'`），别写进远端文件。`scripts/test_gemini.ps1` 是本机版测试脚本（列模型 + 发一句话）。
- **代码改动**：`EricLlm.sse()` 从 HttpURLConnection 换成 OkHttp 4.12（`libs.okhttp`），自定义 DNS 让 IPv4 地址排前面，IPv4 连不上再试 IPv6；Gemini 报错加了「地区不支持」「503 太忙」的中文提示，404 带上 Google 原话。模拟服务器下「润色」流式正常；真实 Google 下的提示没在设备上看过。
- **编译坑**：`build` 目录下的文件夹被设成了只读（原因不明），Gradle 需要删目录时报「Unable to delete directory / AccessDenied」。解决：清掉 `fcitx5-android` 下所有 `\build\` 目录的只读属性（PowerShell 遍历目录，`Attributes -band -bnot ReadOnly`）。

## 10. v1.3（2026-11-26 晚，候选排序）

用户提的两个问题，都改在 Rime 的 lua 过滤器里，模拟器验证过：`D:\EricIME\release\v1.3\EricIME-v1.3-debug.apk`，测试用例 `doc/测试用例-v1.3.md`，实现要点在需求文档「v1.3 实现要点」。已提交并推送（844c00da）。

| 需求 | 做法 |
| --- | --- |
| 分词记忆：7489426 选过「秋招」，下次先分成 qiu'zhao | `eric_recent.lua`：记录多存一列拼音；分几次点选拼出来的整段，上屏时也记一条（这版 librime-lua 没有 `composition:toSegments`，自己在 select_notifier 里记各段）；候选里找不到记下的词就补一个候选，注释用记下的拼音，9 键预编辑跟着变 |
| 完全匹配优先：9 键 58948 首选成了「据系统」 | 新文件 `eric_exact.lua`：拿拼音注释和输入码比，分 exact / abbr / fuzzy；fuzzy 排到 exact 后面，abbr 只在有两音节以上完全匹配的词时才往后排（保住 94→中国、926943646→验证码、3→的）。26 键挂两次（`@mark` 在 corrector 清注释之前记类型）。`PATCH_VERSION = 13` |

模拟器小坑：用 `adb shell input text` 打字会让 fcitx 切到「实体键盘 + 浮动候选」模式，之后软键盘不出来；用 `adb shell input touchscreen tap` 点一下输入框就恢复（普通 `input tap` 不行）。浮动候选模式倒是很方便快速看候选顺序。

## 11. 独立小应用「验证码复制」（2026-11-26 晚）

用户说他最想要的其实就是「收到短信自动复制验证码」，跟输入法无关，所以单独做了一个 APK。

- 源码：`D:\EricIME\EricSmsCode`（独立 Gradle 工程，纯 Java，不依赖 androidx；**不在 git 里**）。包名 `com.eric.smscode`，minSdk 26，targetSdk 36。
- 构建：`powershell -ExecutionPolicy Bypass -File D:\EricIME\EricSmsCode\build.ps1 :app:assembleDebug --offline`（约 12 秒）。用的是输入法工程同一套 Gradle 9.6.1 / AGP 9.4.1；根 `build.gradle.kts` 把 KGP 固定成本机缓存里有的 2.4.10（AGP 9 默认要 2.2.10，离线下不到），`buildToolsVersion = "36.1.0"`。
- 原理：清单里注册 `SMS_RECEIVED` 广播（`RECEIVE_SMS` 权限）→ `CodeExtractor`（规则同 `EricOtp.extract`，距离改成按间隔算，关键词多了几个）→ `ClipboardManager.setPrimaryClip` 写系统剪贴板（不加敏感标记，免得输入法显示成圆点）→ 一条安静通知（IMPORTANCE_LOW，5 分钟自动消失，带「再复制一次」）。不存短信全文和验证码，只记最近一次的时间和号码。
- 模拟器验证过：中文、英文（G-731045）、长短信、普通短信不覆盖、进程被杀后收到短信能被唤醒。发布在 `release\smscode-v1.0\EricSmsCode-v1.0-debug.apk`，测试用例 `doc/测试用例-验证码复制-v1.0.md`。
- 真机风险：国产系统的「验证码安全保护」会拦第三方应用；Android 13+ 旁加载应用的短信权限可能要先「允许受限制的设置」。应用里有说明和「打开应用信息」按钮。

## 5. 已知注意事项

- 用 PowerShell 的 `Set-Content -Encoding utf8` 会给文件加 BOM，改源码用编辑工具或 Python。
- 在 Python 脚本里写 Kotlin 的 `'\''` 字符字面量容易被转义吃掉，改完要编译确认。
- `AutoScaleTextView`（候选文字）画字时不认颜色 span，颜色要直接 `setTextColor`。
- 在 bash 的 heredoc 里写 Kotlin / Python 时，双反斜杠会被吃成一个：Kotlin 正则一律用原始字符串（三个双引号），带反斜杠的文档改动用编辑工具。
- 用 PowerShell 工具跑构建时，如果 Gradle 守护进程是这次新起的，命令会一直不返回（守护进程继承了输出管道）。改用 bash 跑 `powershell.exe -File build.ps1 > 文件 2>&1`。
- 编译报「Unable to delete directory」或 AccessDenied 时，先查 build 目录是不是只读（见第 9 节）。
- 空格上屏第一个候选不会触发 Rime 的 select_notifier，所以 `eric_recent` 只记点选，这符合预期。
