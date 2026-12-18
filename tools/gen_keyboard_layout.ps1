# 画面のキーボードの配置と、記号・絵文字の一覧 (app/src/main/assets/keyboard_layout.tsv) を、shunti IME の Android 版の表から作る。
# 使い方: pwsh tools/gen_keyboard_layout.ps1 <取得元の android/app/src/main/assets/hmos_tables.json> [コミット]
#
# 取得元の FLICK_GRID・ALPHA_GRID・NUM_FLICK_GRID (12 キーのフリック)、SYM_TABS・SYMBOL_CATEGORIES (記号)、
# EMOJI_TABS・EMOJI_CATEGORIES (絵文字)、DEFAULT_RECENT_SYMBOLS (最近使った記号の初め) を、中身を変えずに TSV にする。
# 行の形 (# で始まる行は読み飛ばす):
#   flick<TAB>名前                          フリックの面の始まり (kana / alpha / number)
#   key<TAB>中央<TAB>左<TAB>上<TAB>右<TAB>下<TAB>特別   キー 1 つ (左上から右へ 3 つずつ 4 段。無い向きは空)
#   symbols<TAB>見出し / emoji<TAB>見出し      一覧のページの始まり
#   row<TAB>字<TAB>字 …                      一覧の 1 段
#   recent<TAB>字<TAB>字 …                   最近使った記号の初め
param(
    [Parameter(Mandatory = $true)][string]$Tables,
    [string]$Commit = ''
)
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$j = Get-Content -Raw -Encoding utf8 $Tables | ConvertFrom-Json

function ConvertTo-Cell([object]$v) {
    if ($null -eq $v) { return '' }
    $s = [string]$v
    if ($s -match "[`t`r`n]") { throw "タブか改行を含む字があります: $s" }
    return $s
}

$lines = [System.Collections.Generic.List[string]]::new()
$lines.Add('# 画面のキーボードの配置と、記号・絵文字の一覧')
$lines.Add('# 取得元: https://github.com/shuntilettuce/Japanese-IME-for-HarmonyOS-next の android/app/src/main/assets/hmos_tables.json' + $(if ($Commit) { " コミット $Commit" } else { '' }))
$lines.Add('# MIT License, Copyright (c) 2026 shuntilettuce。tools/gen_keyboard_layout.ps1 で作る (手で直さない。行の形はスクリプトの先頭)')

foreach ($pair in @(@('kana', 'FLICK_GRID'), @('alpha', 'ALPHA_GRID'), @('number', 'NUM_FLICK_GRID'))) {
    $lines.Add("flick`t" + $pair[0])
    foreach ($row in $j.($pair[1])) {
        foreach ($k in $row) {
            $f = @($k.center, $k.left, $k.up, $k.right, $k.down, $k.special) | ForEach-Object { ConvertTo-Cell $_ }
            $lines.Add('key' + "`t" + ($f -join "`t"))
        }
    }
}
foreach ($pair in @(@('symbols', 'SYM_TABS', 'SYMBOL_CATEGORIES'), @('emoji', 'EMOJI_TABS', 'EMOJI_CATEGORIES'))) {
    $tabs = $j.($pair[1])
    $pages = $j.($pair[2])
    for ($i = 0; $i -lt $tabs.Count; $i++) {
        $lines.Add($pair[0] + "`t" + (ConvertTo-Cell $tabs[$i]))
        foreach ($row in $pages[$i]) {
            $items = @($row | ForEach-Object { ConvertTo-Cell $_ } | Where-Object { $_ -ne '' })
            if ($items.Count -gt 0) { $lines.Add('row' + "`t" + ($items -join "`t")) }
        }
    }
}
$lines.Add('recent' + "`t" + (@($j.DEFAULT_RECENT_SYMBOLS | ForEach-Object { ConvertTo-Cell $_ }) -join "`t"))

$out = Join-Path $root 'app/src/main/assets/keyboard_layout.tsv'
[System.IO.File]::WriteAllText($out, ($lines -join "`n") + "`n", [System.Text.UTF8Encoding]::new($false))
Write-Host "OK: $out"
