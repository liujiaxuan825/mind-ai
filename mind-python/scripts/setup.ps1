$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Set-Location $root

if (-not (Test-Path "$root\.venv")) {
    python -m venv "$root\.venv"
}
& "$root\.venv\Scripts\python.exe" -m pip install --upgrade pip
& "$root\.venv\Scripts\python.exe" -m pip install -r "$root\requirements.txt"
if ($args -contains '-WithOcr') {
    & "$root\.venv\Scripts\python.exe" -m pip install -r "$root\requirements-ocr.txt"
}
Write-Host "依赖安装完成：$root\.venv"
Write-Host "如需配置，复制 .env.example 为 .env 并修改 PARSE_TOKEN"
