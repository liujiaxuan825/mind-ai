# Mind AI 可观测性

## 组成

| 组件 | 地址 | 说明 |
| --- | --- | --- |
| Prometheus | `http://127.0.0.1:9090` | 每 10 秒抓取 5 个 Java 服务的 Actuator 指标 |
| Grafana | `http://127.0.0.1:3001` | Docker 容器，读取 Prometheus 数据源，展示缓存监控大盘 |

项目内原来的 Vue `/admin/monitor` 页面和 ECharts 依赖已删除，可视化统一由 Grafana 负责。

Grafana 登录：

```text
用户名：admin
密码：启动前设置的 GF_SECURITY_ADMIN_PASSWORD
```

Dashboard：

```text
http://127.0.0.1:3001/d/mind-ai-cache
```

## 指标端点

- gateway：`/actuator/prometheus` → `http://127.0.0.1:8080/actuator/prometheus`
- user：`/api/actuator/prometheus` → `http://127.0.0.1:8081/api/actuator/prometheus`
- file：`/api/actuator/prometheus` → `http://127.0.0.1:8082/api/actuator/prometheus`
- upload：`/api/actuator/prometheus` → `http://127.0.0.1:8083/api/actuator/prometheus`
- search：`/api/actuator/prometheus` → `http://127.0.0.1:8084/api/actuator/prometheus`

## 缓存指标

`CacheMonitorAspect` 会把 `@CacheMonitor` 方法的调用记录为：

- `cache_hit_total{cache_name=...}`：命中次数
- `cache_miss_total{cache_name=...}`：未命中次数
- `cache_null_total{cache_name=...}`：空值命中次数
- `cache_exception_total{cache_name=...}`：异常次数
- `cache_invoke_total{cache_name=...}`：调用总次数
- `cache_cost_time_seconds_*{cache_name=...}`：耗时 Summary（count / sum / max）

所有指标都会自动带 `application` 标签。

## 启动 / 停止

```powershell
# 启动 Prometheus + 重建并启动 Grafana 容器
$env:GF_SECURITY_ADMIN_PASSWORD = "<your-grafana-admin-password>"
pwsh -NoProfile -ExecutionPolicy Bypass -File .\monitoring\start-observability.ps1

# 停止
pwsh -NoProfile -ExecutionPolicy Bypass -File .\monitoring\stop-observability.ps1
```

首次运行需要拉取 `grafana/grafana:12.3.2` 镜像。Grafana 数据默认保存在 `%USERPROFILE%\observability\grafana-data`，可通过 `-ObsHome` 参数覆盖。

## 数据流

```text
Java 业务方法
  @CacheMonitor
    → CacheMonitorAspect
      → Micrometer Counter / Timer
        → Spring Boot Actuator /actuator/prometheus

Prometheus（每 10 秒 pull 一次）
  → 请求 5 个服务 metrics_path
  → 解析 Prometheus 文本格式
  → 写入本地 TSDB（`%USERPROFILE%\observability\prometheus-data`，可由 `-ObsHome` 覆盖）

Grafana（Docker 容器）
  → 通过 Prometheus 数据源查询 HTTP API
  → 渲染 stat / timeseries 面板
```

Prometheus 是**主动拉取**，不是服务推送给它。`monitoring/prometheus.yml` 里的每个 `job_name` 对应一个服务，`metrics_path` 是 Actuator 地址，`targets` 是主机和端口。

Grafana 容器里的 `127.0.0.1` 指向容器自身，所以数据源地址使用：

```text
http://host.docker.internal:9090
```

## 配置文件

- `monitoring/prometheus.yml`：5 个抓取任务
- `monitoring/grafana/grafana.ini`：Grafana 端口、管理员账号、数据目录
- `monitoring/grafana/provisioning/datasources/prometheus.yml`：Prometheus 数据源
- `monitoring/grafana/provisioning/dashboards/dashboards.yml`：Dashboard provider
- `monitoring/grafana/dashboards/mind-ai-cache.json`：缓存大盘

## 验证

```powershell
# Prometheus 抓取状态
Invoke-RestMethod http://127.0.0.1:9090/api/v1/targets

# 缓存调用总量
Invoke-RestMethod "http://127.0.0.1:9090/api/v1/query?query=sum(cache_invoke_total)"

# Grafana 健康检查
Invoke-RestMethod http://127.0.0.1:3001/api/health

# Grafana Prometheus 数据源检查
$env:GF_SECURITY_ADMIN_PASSWORD = "<your-grafana-admin-password>"
$auth=[Convert]::ToBase64String([Text.Encoding]::ASCII.GetBytes("admin:$env:GF_SECURITY_ADMIN_PASSWORD"))
Invoke-RestMethod http://127.0.0.1:3001/api/datasources/uid/prometheus/health -Headers @{Authorization="Basic $auth"}
```

## 安全说明

Actuator 当前直接绑定在业务端口，方便本地 Prometheus 抓取。生产环境应改为独立 management 端口、内网访问或加认证，不能把 `/actuator/**` 暴露到公网。

Grafana 当前监听 `127.0.0.1:3001` 供本机访问；如需对外提供服务，应加反向代理和 HTTPS，并修改默认管理员密码。
