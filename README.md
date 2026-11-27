# Mind AI

Mind AI 是一个面向知识库场景的 AI 应用：支持用户与 RBAC 权限、知识库管理、文档上传与解析、全文检索，以及基于 RAG 的对话问答。

项目采用 **Java 微服务 + Python 异构服务 + Vue 3 前端** 的混合架构：

- Java 负责网关鉴权、用户权限、知识库/文档状态、上传、检索与数据落库。
- Python 负责文档解析和 AI/RAG 能力，两个服务可以独立部署、独立扩缩容。
- 前端只通过网关访问后端，不直连内部服务。
- Prometheus + Grafana 负责指标采集和可视化。

## 1. 功能概览

- 用户注册、登录、头像、角色与菜单管理
- 基于 Sa-Token 的网关鉴权与 RBAC 权限校验
- 知识库创建、编辑、删除、分页与成员权限
- 文档上传、OSS 存储、解析状态机、失败重试
- PDF / DOCX / Markdown / TXT 文档解析
- Elasticsearch 关键词检索、知识库内检索、全局检索
- 基于 LangGraph + LangChain 的 RAG 对话、历史会话与流式输出
- Redis + Caffeine 多级缓存，带命中率、耗时、异常指标
- Prometheus 指标暴露、Grafana 缓存与 JVM 监控大盘

## 2. 系统架构

```text
┌────────────────────┐
│  mind-ai-vue :3000 │
└─────────┬──────────┘
          │ /api
┌─────────▼─────────────────────────────┐
│  mind-gateway-service :8080           │
│  Sa-Token 校验 / 身份头透传 / 路由      │
└───┬───────────┬───────────┬───────────┘
    │           │           │
    ▼           ▼           ▼
 user :8081  file :8082  upload :8083
    │           │           │
    │           ├───────────┴──────────┐
    │           │                      │
    ▼           ▼                      ▼
 PostgreSQL   RabbitMQ              Aliyun OSS / 本地存储
    │           │
    │           ├──────────────► mind-python parse :8090
    │           │                 PDF/DOCX/MD/TXT 解析
    │           │                      │
    │           │                 HTTP 回调 file-service
    │           │
    │           └──────────────► mind-python ai :8091
    │                              RAG / LangGraph / 流式对话
    │
    ├──────────────► Redis / Redisson
    ├──────────────► Elasticsearch :9200 / :19200
    └──────────────► Nacos :8848

Prometheus :9090  ── scrape ──►  Java 服务 Actuator
Grafana :3001     ── query  ──►  Prometheus
```

### 模块说明

| 模块 | 端口 | 职责 |
| --- | --- | --- |
| `mind-gateway-service` | 8080 | 统一入口、Sa-Token 校验、身份头透传、路由、跨域 |
| `mind-user-service` | 8081 | 用户、登录、角色、菜单、RBAC、权限缓存 |
| `mind-file-service` | 8082 | 知识库、文档、解析状态机、解析超时看门狗、文档缓存 |
| `mind-upload-service` | 8083 | 文件上传、OSS 写入、上传状态 |
| `mind-search-service` | 8084 | Elasticsearch 文档索引、关键词检索、全局检索 |
| `mind-python/services/parse` | 8090 | RabbitMQ 消费、文件下载、解析、回调 |
| `mind-python/services/ai` | 8091 | Agent/RAG、对话历史、流式回答、向量检索 |
| `mind-ai-vue` | 3000 | Vue 3 前端 |
| `monitoring` | 9090 / 3001 | Prometheus 抓取与 Grafana 看板 |

> 历史 Java `mind-ai-service` 已移除，AI 能力统一由 `mind-python/services/ai` 承担。

## 3. 技术栈

### Java 侧

- Java 21
- Spring Boot 3.5.14
- Spring Cloud 2025.0.2 / Spring Cloud Alibaba 2025.0.0.0
- Nacos 服务发现
- Sa-Token 1.42.0（网关鉴权 + JWT）
- MyBatis-Plus 3.5.7
- PostgreSQL
- Redis / Redisson / Caffeine
- RabbitMQ
- Elasticsearch 8.12.x
- Sentinel
- 阿里云 OSS SDK
- Micrometer + Spring Boot Actuator + Prometheus

### Python 侧

- Python 3.11+
- FastAPI + Uvicorn
- aio-pika
- PyMuPDF / pdfplumber
- python-docx
- LangChain / LangGraph
- Elasticsearch / Milvus（可选）
- PostgreSQL 会话与 LangGraph checkpoint

### 前端

- Vue 3 + TypeScript
- Vite 5
- Element Plus
- Pinia
- Vue Router
- Axios

## 4. 核心链路

### 4.1 登录与权限

1. 前端调用 `/api/user/login`，user-service 校验账号密码并签发 Sa-Token。
2. 请求进入 gateway，`AuthForwardFilter` 校验 token，并把用户身份写入内部请求头。
3. 下游服务从 `AuthContext` 读取用户身份，不重复解析 token。
4. 权限码由 user-service 维护，RBAC 结果缓存在 Redis；ADMIN 直接放行，普通用户按权限码校验。

### 4.2 文档上传与解析

```text
前端上传
  → upload-service :8083
  → OSS / 本地存储
  → file-service 创建文档记录，状态 UPLOADED
  → file-service 投递 queue.doc.parse.py
  → python parse worker 消费
  → 下载原文件（X-Parse-Token）
  → PDF / DOCX / Markdown / TXT 解析
  → POST 回调 file-service
  → 状态 COMPLETED / FAILED
```

解析状态：

| 状态 | 含义 |
| --- | --- |
| `0 PENDING` | 待处理 |
| `1 UPLOADED` | 已上传待解析 |
| `2 PARSING` | 解析中 |
| `3 COMPLETED` | 解析完成 |
| `4 FAILED` | 解析失败/超时 |

超时保护：

- Java `mind.parse.task-timeout-seconds=600`，`ParseTimeoutTask` 每 60 秒扫描一次。
- 超过 600 秒仍处于 `PARSING` 的文档会被置为 `FAILED`，错误信息为：
  **`解析时间过长（超过 600 秒），请重试`**
- Python 侧同样用 `PARSE_TASK_TIMEOUT_SECONDS=600` 包住“下载 + 解析”，超时回调 `TIMEOUT`。
- 超时后会写入 Redis 标记，迟到的解析回调不会把失败状态覆盖回完成。
- 重新发起解析时会清理旧超时标记。

启动解析服务时，`run-parse.ps1` 和 `run-ai.ps1` 是两个独立进程；**只启动 AI 不会启动解析 worker**。如果 `queue.doc.parse.py` 有消息但 `consumers=0`，文档就会一直停在 `PARSING`。

### 4.3 检索

- file-service 在文档创建/更新后发送索引消息。
- search-service 消费消息，把文档写入 Elasticsearch。
- 支持关键词匹配、知识库范围过滤、全局检索和结果高亮。

### 4.4 AI / RAG

- AI 服务消费文档切片消息，将父片/子片写入 ES；向量可写入 Milvus，未启用时降级为内存向量库。
- 检索采用 ES 词法召回 + 向量召回，按 `parent_id` 聚合后回填父片。
- LangGraph 负责查询改写、子问题并行检索、答案聚合；LangChain 工具负责检索调用。
- 对话历史保存在 PostgreSQL，LangGraph checkpoint 也落 PostgreSQL。
- 前端通过 gateway 的 `/api/ai/**` 路由访问，流式返回纯文本。

## 5. 快速开始

### 5.1 前置依赖

- JDK 21
- Maven 3.9+
- Node.js 20+
- Python 3.11+
- PostgreSQL
- Redis
- RabbitMQ
- Elasticsearch 8.x
- Nacos 2.x
- 可选：Docker（Grafana）
- 可选：阿里云 OSS（也可以改用本地存储模式）

### 5.2 数据库

创建数据库后，至少执行 RBAC 初始化脚本：

```bash
psql -h 127.0.0.1 -U mind_user -d mind_ai -f sql/rbac-init.sql
```

`sql/rbac-init.sql` 包含 RBAC 表结构和种子数据，可重复执行。其他业务表结构请从现有开发库导出，或按实体类补齐迁移。

### 5.3 环境变量

仓库不保存任何真实密钥。启动前请在当前终端设置以下变量（或使用本机的环境变量管理工具）：

| 变量 | 说明 |
| --- | --- |
| `POSTGRES_URL` | JDBC URL，默认 `jdbc:postgresql://127.0.0.1:5432/mind_ai` |
| `POSTGRES_USER` | 数据库用户 |
| `POSTGRES_PASSWORD` | 数据库密码 |
| `JWT_SECRET` | gateway 与 user-service 共用的 Sa-Token JWT 密钥 |
| `PARSE_CALLBACK_TOKEN` | Java 与 Python 解析服务共享的内部口令 |
| `ALIYUN_OSS_ACCESS_KEY_ID` | OSS AccessKeyId，仅在使用 OSS 时必填 |
| `ALIYUN_OSS_ACCESS_KEY_SECRET` | OSS AccessKeySecret |
| `ALIYUN_OSS_BUCKET` | OSS Bucket |
| `ALIYUN_OSS_URL_PREFIX` | OSS 公网访问前缀 |
| `ALIYUN_OSS_LOCAL_DIR` | 本地存储模式的目录，默认 `./.file-storage` |
| `GF_SECURITY_ADMIN_PASSWORD` | Grafana 管理员密码，启动监控前设置 |

PowerShell 示例：

```powershell
$env:POSTGRES_PASSWORD = "<your-password>"
$env:JWT_SECRET = "<your-jwt-secret>"
$env:PARSE_CALLBACK_TOKEN = "<your-parse-token>"
$env:ALIYUN_OSS_ACCESS_KEY_ID = "<your-access-key-id>"
$env:ALIYUN_OSS_ACCESS_KEY_SECRET = "<your-access-key-secret>"
$env:ALIYUN_OSS_BUCKET = "<your-bucket>"
$env:ALIYUN_OSS_URL_PREFIX = "https://<your-bucket>.oss-cn-beijing.aliyuncs.com"
```

> `.env`、`.env.*`、本地配置文件、构建产物和运行日志都已加入 `.gitignore`，不要提交真实密钥。

### 5.4 启动 Java 服务

先启动 PostgreSQL、Redis、RabbitMQ、Elasticsearch、Nacos，然后在项目根目录执行：

```bash
mvn -DskipTests package
```

分别启动各服务（示例）：

```bash
java -jar mind-gateway-service/target/mind-gateway-service-1.0.0-SNAPSHOT.jar --spring.profiles.active=dev
java -jar mind-user-service/target/mind-user-service-1.0.0-SNAPSHOT.jar --spring.profiles.active=dev
java -jar mind-file-service/target/mind-file-service-1.0.0-SNAPSHOT.jar --spring.profiles.active=dev
java -jar mind-upload-service/target/mind-upload-service-1.0.0-SNAPSHOT.jar --spring.profiles.active=dev
java -jar mind-search-service/target/mind-search-service-1.0.0-SNAPSHOT.jar --spring.profiles.active=dev
```

健康检查：

```text
gateway  http://127.0.0.1:8080/actuator/health
user     http://127.0.0.1:8081/api/actuator/health
file     http://127.0.0.1:8082/api/actuator/health
upload   http://127.0.0.1:8083/api/actuator/health
search   http://127.0.0.1:8084/api/actuator/health
```

### 5.5 启动 Python 服务

```powershell
cd mind-python
.\scripts\setup.ps1
Copy-Item .env.example .env
# 编辑 .env，至少填写 PARSE_TOKEN、PostgreSQL 连接和所需的模型 API Key

# 文档解析（消费 queue.doc.parse.py，暴露 :8090/health）
.\scripts\run-parse.ps1

# AI / RAG（暴露 :8091/health）
.\scripts\run-ai.ps1
```

两个进程必须分别启动。验证解析队列：

```powershell
Invoke-RestMethod http://127.0.0.1:8090/health
# status=ok, queue=queue.doc.parse.py, consumers=1
```

RabbitMQ 管理页面中，`queue.doc.parse.py` 的正常状态应为 `consumers=1`、`messages=0` 或短暂积压后下降。

### 5.6 启动前端

```powershell
cd mind-ai-vue
npm install
npm run dev
```

默认访问 `http://localhost:3000`，Vite 会把 `/api` 代理到 `http://localhost:8080`。

### 5.7 启动监控（可选）

```powershell
$env:GF_SECURITY_ADMIN_PASSWORD = "<your-grafana-admin-password>"
pwsh -NoProfile -ExecutionPolicy Bypass -File .\monitoring\start-observability.ps1
```

- Prometheus：`http://127.0.0.1:9090`
- Grafana：`http://127.0.0.1:3001`
- Dashboard：`http://127.0.0.1:3001/d/mind-ai-cache`

监控链路：

```text
业务代码 → MeterRegistry
        → /api/actuator/prometheus
        → Prometheus 每 10 秒 pull 一次
        → Grafana PromQL 查询
```

Prometheus 抓取 5 个 Java 服务的 Actuator 端点，配置见 `monitoring/prometheus.yml`。目前暴露的指标包括：

- 自定义缓存指标：`cache_hit_total`、`cache_miss_total`、`cache_null_total`、`cache_exception_total`、`cache_invoke_total`、`cache_cost_time_seconds_*`
- JVM：堆/非堆内存、GC、线程、类加载、Buffer
- HTTP：请求数、耗时、状态码、异常
- 连接池：HikariCP 活跃/空闲/等待/超时
- RabbitMQ：发布、消费、确认、拒绝、重投
- Tomcat 会话、线程池、`@Scheduled` 任务、Logback 日志计数
- 进程 CPU、启动时长、系统 CPU 和磁盘

具体用法见 `monitoring/README.md`。

## 6. 目录结构

```text
mind-ai/
├─ mind-common/              # 公共 DTO、异常、鉴权上下文、缓存与指标
├─ mind-gateway-service/     # 网关、Sa-Token、路由、CORS
├─ mind-user-service/        # 用户、角色、菜单、RBAC
├─ mind-file-service/        # 知识库、文档、解析状态机、超时看门狗
├─ mind-upload-service/      # 上传、OSS
├─ mind-search-service/      # Elasticsearch 检索
├─ mind-python/              # Parse + AI 两个 Python 服务
├─ mind-ai-vue/              # Vue 3 前端
├─ monitoring/               # Prometheus / Grafana 配置与看板
├─ sql/                      # 数据库初始化脚本
├─ docs/                     # 接口约定与验收文档
└─ pom.xml                   # Maven 聚合工程
```

## 7. 开发与验证

```bash
# Java 编译与打包
mvn -DskipTests package

# Python 解析器测试
cd mind-python
.\.venv\Scripts\python.exe -m pytest tests/test_parsers.py -q

# 前端类型检查与构建
cd mind-ai-vue
npm run typecheck
npm run build
```

常见排查：

- **文档一直解析中**：先看 `queue.doc.parse.py` 的 `consumers`，再确认 `run-parse.ps1` 是否启动。
- **解析超时**：检查 Java 和 Python 两侧的超时配置是否一致，默认都是 600 秒。
- **Actuator 404**：确认 `management.endpoints.web.exposure.include` 包含 `prometheus`，并注意业务服务的 `/api` context-path。
- **Grafana 无数据**：先在 Prometheus 查 `up{job="mind-file-service"}`，确认 target 为 `1`。
- **IDEA 依赖爆红**：确认 IDEA 的 Maven Home、User settings、Local repository 指向真实可用的 Maven 与仓库，并执行 Reload Maven。

## 8. 安全说明

- 仓库不包含 OSS AccessKey、模型 API Key、数据库密码、JWT 密钥或 Grafana 管理员密码。
- `.env`、`application-local.yml`、`*.local.yml`、构建目录、日志和本地文件存储均已忽略。
- 生产环境请使用独立管理端口或内网访问 Actuator，不要将 `/actuator/**` 暴露到公网。
- 生产环境必须替换 `JWT_SECRET`、`PARSE_CALLBACK_TOKEN` 和所有示例口令。
- 网关是唯一入口，下游服务不应直接暴露公网，否则身份头可能被伪造。

## License

MIT
