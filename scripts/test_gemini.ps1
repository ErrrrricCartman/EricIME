# 用 D:\EricIME\secrets\gemini-key.txt 里的 Key 测 Gemini：列出可用模型，再用指定模型发一句话
# 用法：powershell -File D:\EricIME\scripts\test_gemini.ps1 [模型名]
param([string]$Model = "")
$ErrorActionPreference = "Stop"
$keyFile = "D:\EricIME\secrets\gemini-key.txt"
$key = (Get-Content $keyFile -Encoding UTF8 | Select-Object -Skip 1 | Where-Object { $_ -match '^\s*[A-Za-z0-9._-]{20,}\s*$' } | Select-Object -First 1)
if (-not $key) { Write-Host "没找到 Key：在 $keyFile 第二行粘贴 Key"; exit 1 }
$key = $key.Trim()
$base = "https://generativelanguage.googleapis.com/v1beta"
$h = @{ "x-goog-api-key" = $key }

Write-Host "== 可用的文本模型（支持 generateContent）=="
$names = @()
$url = "$base/models?pageSize=1000"
$r = Invoke-RestMethod -Uri $url -Headers $h
foreach ($m in $r.models) {
    if ($m.supportedGenerationMethods -contains "generateContent") {
        $n = $m.name -replace '^models/', ''
        $names += $n
        Write-Host "  $n"
    }
}

if (-not $Model) { Write-Host "`n不带参数只列模型。测某个模型：powershell -File $PSCommandPath <模型名>"; exit 0 }
Write-Host "`n== 测试 $Model =="
$body = '{"contents":[{"role":"user","parts":[{"text":"用一句话介绍你自己"}]}]}'
try {
    $res = Invoke-RestMethod -Method Post -Uri "$base/models/${Model}:generateContent" -Headers $h -ContentType "application/json; charset=utf-8" -Body ([Text.Encoding]::UTF8.GetBytes($body))
    Write-Host "成功：" $res.candidates[0].content.parts[0].text
} catch {
    Write-Host "失败：" $_.Exception.Message
    if ($_.ErrorDetails) { Write-Host $_.ErrorDetails.Message }
}
