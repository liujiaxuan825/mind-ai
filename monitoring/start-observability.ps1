param(
    [string]$ObsHome = (Join-Path $env:USERPROFILE "observability")
)

$ErrorActionPreference = "Stop"
if (-not $env:GF_SECURITY_ADMIN_PASSWORD) {
    throw "请先设置 GF_SECURITY_ADMIN_PASSWORD，再启动 Grafana"
}
$ProjectRoot = Split-Path $PSScriptRoot -Parent
$PrometheusVersion = "3.16.0"
$GrafanaVersion = "12.3.2"
$PrometheusDir = Join-Path $ObsHome "prometheus-$PrometheusVersion.windows-amd64"
$DownloadDir = Join-Path $ObsHome "downloads"
$LogDir = Join-Path $ObsHome "logs"
$GrafanaData = Join-Path $ObsHome "grafana-data"
$GrafanaContainer = "mind-ai-grafana"

New-Item -ItemType Directory -Force $ObsHome, $DownloadDir, $LogDir, $GrafanaData | Out-Null

function Download-And-Extract([string]$Url, [string]$Zip, [string]$TargetDir) {
    if (-not (Test-Path $Zip)) {
        Write-Host "下载 $Url"
        & "$env:SystemRoot\System32\curl.exe" -L --ssl-no-revoke --retry 3 -o $Zip $Url
    }
    if (-not (Test-Path $TargetDir)) {
        Write-Host "解压 $Zip"
        Expand-Archive -LiteralPath $Zip -DestinationPath $ObsHome -Force
    }
}

function Is-ProcessRunning([string]$Name) {
    $matches = Get-CimInstance Win32_Process -Filter "Name='$Name.exe'" -ErrorAction SilentlyContinue
    return [bool]$matches
}

# ---------------------------------------------------------------
# 1. Prometheus：Windows 本地进程，抓取 5 个 Java 服务
# ---------------------------------------------------------------
Download-And-Extract `
    "https://mirrors.tuna.tsinghua.edu.cn/github-release/prometheus/prometheus/LatestRelease/prometheus-$PrometheusVersion.windows-amd64.zip" `
    (Join-Path $DownloadDir "prometheus-$PrometheusVersion.windows-amd64.zip") `
    $PrometheusDir

$PrometheusExe = Join-Path $PrometheusDir "prometheus.exe"
if (-not (Test-Path $PrometheusExe)) { throw "找不到 $PrometheusExe" }

$PrometheusData = Join-Path $ObsHome "prometheus-data"
New-Item -ItemType Directory -Force $PrometheusData | Out-Null

if (-not (Is-ProcessRunning "prometheus")) {
    Start-Process $PrometheusExe `
        -ArgumentList "--config.file=`"$ProjectRoot\monitoring\prometheus.yml`"", "--storage.tsdb.path=`"$PrometheusData`"", "--web.listen-address=127.0.0.1:9090", "--web.enable-lifecycle", "--web.cors.origin=.*" `
        -WorkingDirectory $PrometheusDir `
        -RedirectStandardOutput (Join-Path $LogDir "prometheus.log") `
        -RedirectStandardError (Join-Path $LogDir "prometheus.err") `
        -WindowStyle Hidden
    Write-Host "Prometheus 已启动：http://127.0.0.1:9090"
} else {
    Write-Host "Prometheus 已在运行"
}

# ---------------------------------------------------------------
# 2. Grafana：Docker 容器，读取 provisioning 中的数据源和 Dashboard
# ---------------------------------------------------------------
$docker = Get-Command docker -ErrorAction SilentlyContinue
if (-not $docker) { throw "未找到 docker，请先启动 Docker Desktop" }

$image = "grafana/grafana:$GrafanaVersion"
& docker image inspect $image *> $null
if ($LASTEXITCODE -ne 0) {
    Write-Host "拉取 Grafana 镜像 $image"
    & docker pull $image
    if ($LASTEXITCODE -ne 0) { throw "Grafana 镜像拉取失败" }
}

# 每次都重建容器，确保挂载的 grafana.ini / provisioning 配置生效。
& docker rm -f $GrafanaContainer *> $null
$runArgs = @(
    "run", "-d",
    "--name", $GrafanaContainer,
    "--restart", "unless-stopped",
    "-p", "127.0.0.1:3001:3000",
    "--add-host=host.docker.internal:host-gateway",
    "-v", "$ProjectRoot\monitoring\grafana\grafana.ini:/etc/grafana/grafana.ini:ro",
    "-v", "$ProjectRoot\monitoring\grafana\provisioning:/etc/grafana/provisioning:ro",
    "-v", "$ProjectRoot\monitoring\grafana\dashboards:/var/lib/grafana/dashboards:ro",
    "-v", "${GrafanaData}:/var/lib/grafana",
    "-e", "GF_SECURITY_ADMIN_PASSWORD=$($env:GF_SECURITY_ADMIN_PASSWORD)",
    $image
)
& docker @runArgs | Out-Null
if ($LASTEXITCODE -ne 0) { throw "Grafana 容器启动失败，查看 docker logs $GrafanaContainer" }
Write-Host "Grafana 已启动：http://127.0.0.1:3001（管理员密码见 GF_SECURITY_ADMIN_PASSWORD）"

# ---------------------------------------------------------------
# 3. 等待并检查链路
# ---------------------------------------------------------------
Write-Host "等待 Prometheus 就绪..."
Start-Sleep -Seconds 8
try {
    $targets = Invoke-RestMethod "http://127.0.0.1:9090/api/v1/targets" -TimeoutSec 10
    $active = $targets.data.activeTargets
    Write-Host ("Prometheus targets: {0}/{1} up" -f (($active | Where-Object { $_.health -eq "up" }).Count), $active.Count)
} catch {
    Write-Host "Prometheus 尚未就绪，请查看 $LogDir\prometheus.err"
}

Write-Host "等待 Grafana 就绪..."
$deadline = (Get-Date).AddSeconds(40)
do {
    Start-Sleep -Seconds 2
    try {
        $health = Invoke-RestMethod "http://127.0.0.1:3001/api/health" -TimeoutSec 5
        if ($health.database -eq "ok") { break }
    } catch {}
} while ((Get-Date) -lt $deadline)

if ($null -eq $health -or $health.database -ne "ok") {
    throw "Grafana 未就绪，查看 docker logs $GrafanaContainer"
}
Write-Host "Grafana health: $($health.version) / $($health.database)"
Write-Host "Dashboard: http://127.0.0.1:3001/d/mind-ai-cache"
