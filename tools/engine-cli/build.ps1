# 変換エンジンの CLI (kkc_cli.exe) を MinGW-w64 の g++ でビルドする。出力は tools/engine-cli/out/
# 使い方: pwsh tools/engine-cli/build.ps1 [-Gxx <g++ のパス>]
#
# MinGW のリンカーは日本語を含むパスを扱えないので、リポジトリの直下に移って相対パス (ASCII) だけを渡す。
param([string]$Gxx = 'g++')
$ErrorActionPreference = 'Stop'

$root = Split-Path -Parent (Split-Path -Parent $PSScriptRoot)
Push-Location $root
try {
    New-Item -ItemType Directory -Force 'tools/engine-cli/out' | Out-Null
    $src = 'third_party/shunti-kkc/src'
    & $Gxx -std=c++17 -O3 -ffp-contract=fast -fno-math-errno -DNDEBUG -municode `
        -I $src `
        'tools/engine-cli/kkc_cli.cpp' "$src/engine.cpp" "$src/glide.cpp" "$src/glide_nn.cpp" `
        -static -o 'tools/engine-cli/out/kkc_cli.exe'
    if ($LASTEXITCODE -ne 0) { throw "ビルドに失敗しました ($LASTEXITCODE)" }
    Write-Host "OK: tools/engine-cli/out/kkc_cli.exe"
} finally {
    Pop-Location
}
