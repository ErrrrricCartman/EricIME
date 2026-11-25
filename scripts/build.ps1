# 编译 Eric输入法（fcitx5-android）调试版 APK
# 用法：powershell -ExecutionPolicy Bypass -File D:\EricIME\scripts\build.ps1 [gradle 任务...]
# 不带参数时编译主程序（v0.2 起 Rime 已内置，只出一个 APK）。只编译 arm64-v8a 架构。
param([Parameter(ValueFromRemainingArguments = $true)][string[]]$Tasks)
if (-not $Tasks) { $Tasks = @(':app:assembleDebug') }

$ErrorActionPreference = 'Stop'
# 源码仓库根目录：从 D:\EricIME\scripts（链接）运行时是 ..\fcitx5-android，从仓库里的 scripts 运行时是 ..
$repo = if (Test-Path "$PSScriptRoot\..\fcitx5-android\settings.gradle.kts") { "$PSScriptRoot\..\fcitx5-android" } else { "$PSScriptRoot\.." }
$repo = (Resolve-Path $repo).Path
$env:JAVA_HOME = "$env:USERPROFILE\.jdks\temurin-17"
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME
$env:BUILD_ABI = 'arm64-v8a'
# msgfmt（gettext）和 extra-cmake-modules 来自 MSYS2，只在本次编译进程里加进 PATH
$env:PATH = "$env:JAVA_HOME\bin;C:\msys64\ucrt64\bin;$env:PATH"
# Java 在 Windows 上用 Unix 域套接字做内部通信，默认放在 %TEMP%；
# 临时目录路径异常时 Gradle 会报 "Unable to establish loopback connection"，这里改到项目内
$tmp = "$repo\..\.tmp"
New-Item -ItemType Directory -Force $tmp | Out-Null
$tmp = (Resolve-Path $tmp).Path
$env:JAVA_TOOL_OPTIONS = "-Djdk.net.unixdomain.tmpdir=$tmp -Djava.io.tmpdir=$tmp"

Set-Location $repo
& .\gradlew.bat @Tasks --console=plain
exit $LASTEXITCODE
