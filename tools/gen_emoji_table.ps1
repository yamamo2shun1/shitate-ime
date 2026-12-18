# 絵文字・顔文字の表 (app/src/main/assets/emoji_table.tsv) を、shunti IME の Android 版の表から作る。
# 使い方: pwsh tools/gen_emoji_table.ps1 <取得元の android/app/src/main/assets/hmos_tables.json> [コミット]
#
# 取得元の EMOJI_MAP と KAOMOJI_MAP を読みごとにまとめ (絵文字が先、顔文字が後。重なりは除く)、
# 「読み TAB 候補 TAB 候補 …」の行にする。行の順は取得元の順 (EMOJI_MAP の読み、続けて KAOMOJI_MAP だけの読み)。
param(
    [Parameter(Mandatory = $true)][string]$Tables,
    [string]$Commit = ''
)
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$j = Get-Content -Raw -Encoding utf8 $Tables | ConvertFrom-Json
$map = [ordered]@{}
foreach ($name in 'EMOJI_MAP', 'KAOMOJI_MAP') {
    foreach ($p in $j.$name.PSObject.Properties) {
        if (-not $map.Contains($p.Name)) { $map[$p.Name] = [System.Collections.Generic.List[string]]::new() }
        foreach ($x in $p.Value) {
            if ($x -and $x -notmatch "[`t`r`n]" -and -not $map[$p.Name].Contains($x)) { $map[$p.Name].Add($x) }
        }
    }
}

$lines = [System.Collections.Generic.List[string]]::new()
$lines.Add('# 絵文字・顔文字の表: 変換の候補の後ろに足す (読みがちょうど一致したとき)')
$lines.Add('# 取得元: https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next の android/app/src/main/assets/hmos_tables.json (EMOJI_MAP・KAOMOJI_MAP)' + $(if ($Commit) { " コミット $Commit" } else { '' }))
$lines.Add('# MIT License, Copyright (c) 2026 shuntilettuce。tools/gen_emoji_table.ps1 で作る (手で直さない)')
$lines.Add('# 読み<TAB>候補<TAB>候補 …')
foreach ($k in $map.Keys) {
    if ($map[$k].Count -gt 0) { $lines.Add($k + "`t" + ($map[$k] -join "`t")) }
}
$out = Join-Path $root 'app/src/main/assets/emoji_table.tsv'
[System.IO.File]::WriteAllText($out, ($lines -join "`n") + "`n", [System.Text.UTF8Encoding]::new($false))
Write-Host "OK: $out ($($map.Count) 語)"
