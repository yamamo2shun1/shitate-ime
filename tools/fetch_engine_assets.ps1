# 変換エンジンの辞書とモデルを取得元の GitHub Releases から engine-assets/ に取得し、SHA-256 を検証する。
# 一覧は third_party/shunti-kkc/ai_assets.json (取得元 tools/ai_assets.json の写し)。
# 使い方: pwsh tools/fetch_engine_assets.ps1  (既に正しいファイルがあれば取り直さない)
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent $PSScriptRoot
$manifest = Get-Content -Raw -Encoding UTF8 (Join-Path $root 'third_party/shunti-kkc/ai_assets.json') | ConvertFrom-Json
$dest = Join-Path $root 'engine-assets'
New-Item -ItemType Directory -Force $dest | Out-Null

foreach ($prop in $manifest.files.PSObject.Properties) {
    $name = $prop.Name
    $info = $prop.Value
    $path = Join-Path $dest $name
    if ((Test-Path $path) -and ((Get-FileHash -Algorithm SHA256 $path).Hash.ToLower() -eq $info.sha256)) {
        Write-Host "OK (取得済み): $name"
        continue
    }
    $url = $manifest.url + $info.src
    $tmp = "$path.part"
    Write-Host "取得中: $name ($([math]::Round($info.size / 1MB, 1)) MB) <- $url"
    Invoke-WebRequest -Uri $url -OutFile $tmp -UseBasicParsing
    $size = (Get-Item $tmp).Length
    $hash = (Get-FileHash -Algorithm SHA256 $tmp).Hash.ToLower()
    if ($size -ne $info.size -or $hash -ne $info.sha256) {
        Remove-Item $tmp
        throw "検証に失敗しました: $name (大きさ $size / 期待 $($info.size)、SHA-256 $hash / 期待 $($info.sha256))"
    }
    Move-Item -Force $tmp $path
    Write-Host "OK: $name"
}
Write-Host "辞書とモデルのライセンスは third_party/shunti-kkc/README.md を参照してください。"
