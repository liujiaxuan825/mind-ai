param([string]$ObsHome = (Join-Path $env:USERPROFILE "observability"))

$ErrorActionPreference = "SilentlyContinue"

Get-CimInstance Win32_Process | Where-Object {
    $_.Name -eq "prometheus.exe" -and
    $_.CommandLine -like "*$ObsHome*"
} | ForEach-Object {
    Stop-Process -Id $_.ProcessId -Force
    "stopped prometheus $($_.ProcessId)"
}

docker stop mind-ai-grafana 2>$null | Out-Null
docker rm mind-ai-grafana 2>$null | Out-Null
"stopped grafana container"
