# 文档解析 · Python 微服务接口约定（v1）

> 状态：**接口已冻结，Python 解析服务已按本契约实现**（代码在 `mind-python/services/parse`，AI 服务只搭了骨架）。Java 侧异步派发、内部下载接口、结果回调和超时看门狗均已落地并通过实测。
> 目标：替换 Java 里 Tika 的「能解析但乱码」解析链路，PDF/Word/Markdown 统一交给 Python 处理。

## 1. 技术选型与数据流

- **任务下发：RabbitMQ**（削峰、解耦、Python 可水平扩容，Java 重启也不会丢任务）。
- **结果回传：HTTP 回调**（结果需要立刻落库，走 HTTP 能拿到明确的状态码和错误信息，也方便重试与排查）。
- 文件不通过 MQ 传二进制，Python 拿 `downloadUrl` 回 Java 内部接口流式下载，**不需要持有 OSS 凭证**。

```text
用户上传/重新解析
      │
      ▼
mind-file-service  ──① 状态置 PARSING，投递 ParseTaskDTO──►  RabbitMQ: queue.doc.parse.py
      │                                                              │
      │                                                              ▼
      │                                                    Python 解析微服务
      │                                                     ② GET downloadUrl（X-Parse-Token）
      │◄─────────③ POST callbackUrl（ParseResultDTO + X-Parse-Token）────┘
      │
      ├─ 成功：写 content_text / page_count / status=COMPLETED
      └─ 失败：status=FAILED + parse_error_message
            │
            └─ 发 MQ（queue.doc.save / queue.doc.milvus）→ ES 索引、向量化（现有链路不变）
```

## 2. 消息队列约定（Java → Python）

| 项 | 值 |
| --- | --- |
| Exchange | `exchange.doc.parse.py`（topic，durable） |
| Queue | `queue.doc.parse.py`（durable，绑定 routingKey `key.doc.parse.py`） |
| RoutingKey | `key.doc.parse.py` |
| 死信 | exchange `exchange.doc.parse.py.dlx` / queue `queue.doc.parse.py.dlx` / key `key.doc.parse.py.dlx` |
| 消息属性 | `content_type=application/json`、`delivery_mode=2`（持久化）、`message_id=<taskId>` |
| 消费方式 | 手动 ack（处理成功后再 ack；解析失败请走回调上报，不要把消息无限 requeue） |

> 消息头里有一个 `__TypeId__`（Java 类名），是 Spring AMQP 的兼容字段，**Python 忽略即可，只解析 body**。

### 2.1 任务消息体 `ParseTaskDTO`

```json
{
  "taskId": "1b71781de31545ad8d278d1bcce948b5",
  "documentId": "2125768099097821185",
  "knowledgeId": "2125756528015532033",
  "userId": "2035988107586007041",
  "fileName": "mind-oss-verify.txt",
  "fileKey": "https://your-account-mind-ai.oss-cn-beijing.aliyuncs.com/xxx.txt",
  "fileSize": "95",
  "mimeType": "text/plain",
  "fileExtension": "txt",
  "downloadUrl": "http://127.0.0.1:8082/api/document/parse/file/2125768099097821185",
  "callbackUrl": "http://127.0.0.1:8082/api/document/parse/callback",
  "submittedAt": "2026-11-26T10:45:55.309269+08:00",
  "attempt": 1,
  "parserHint": "auto"
}
```

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| taskId | string(32) | 任务唯一标识，**回调必须原样带回**；Java 用它做幂等/过期校验 |
| documentId | string | 19 位雪花 ID，按字符串处理，勿转 float |
| knowledgeId | string | 知识库 ID |
| userId | string | 上传者 ID |
| fileName | string | 原始文件名（含扩展名），可用于选解析器 |
| fileKey | string | OSS 对象标识，**仅排查用**，不要据此自己拼 URL |
| fileSize | string(数字) | 字节数（项目全局把 Long 序列化为字符串，Python 请 `int()`） |
| mimeType | string | 可能为空 |
| fileExtension | string | 不含点，例 `pdf` |
| downloadUrl | string | 见第 3 节 |
| callbackUrl | string | 见第 4 节 |
| submittedAt | string | ISO-8601 带时区 |
| attempt | int | 预留重试计数，当前恒为 1 |
| parserHint | string | `auto` / `text` / `layout` / `ocr`，当前恒为 `auto` |

## 3. 原文件下载接口（Java 暴露，Python 调用）

```http
GET {downloadUrl}
X-Parse-Token: <mind.parse.callback-token 配置的口令>
```

响应：

- `200`：二进制流，`Content-Type` 为文档 MIME，`Content-Disposition` 带原文件名，`Content-Length` = 原始大小。
- `401`：口令缺失/错误（`{"code":401,"message":"解析口令无效"}`）。
- `404`：文档不存在或已软删除。
- `500`：OSS/本地文件读取失败（例如历史 `local://` 文档在 OSS 上已不存在）。

Python 侧建议边下载边落临时文件（保留原扩展名），解析完成后删除；不要整文件驻留内存处理大 PDF 之外的格式。

## 4. 结果回调接口（Python 调用，Java 暴露）

```http
POST {callbackUrl}
Content-Type: application/json; charset=utf-8
X-Parse-Token: <同一个口令>
```

### 4.1 成功回调 `ParseResultDTO`

```json
{
  "taskId": "1b71781de31545ad8d278d1bcce948b5",
  "documentId": "2125768099097821185",
  "success": true,
  "contentText": "# 标题\n\n第一段正文……\n第二段正文……",
  "charCount": 53,
  "pageCount": 1,
  "parser": "pymupdf",
  "parserVersion": "1.24.0",
  "durationMs": 1234,
  "warnings": ["第 3 页 OCR 失败，已跳过"],
  "errorCode": null,
  "errorMsg": null,
  "parsedAt": "2026-11-26T10:50:00+08:00"
}
```

### 4.2 失败回调

```json
{
  "taskId": "f651d9b7c4b444488d8da31088843b13",
  "documentId": "2125759036658089985",
  "success": false,
  "contentText": null,
  "parser": "pymupdf",
  "errorCode": "FILE_NOT_FOUND",
  "errorMsg": "原文件不存在（OSS 404）",
  "parsedAt": "2026-11-26T10:56:00+08:00"
}
```

| 字段 | 必填 | 说明 |
| --- | --- | --- |
| taskId | 是 | 与任务消息一致；不一致会被判为过期任务并忽略（返回 200 + "过期任务回调，已忽略"） |
| documentId | 是 | 纯数字字符串 |
| success | 是 | `true` / `false` |
| contentText | 成功时必填 | UTF-8 纯文本或 Markdown；**保留换行**，Java 只清 NUL 等控制字符，不会压平 |
| charCount | 否 | 字符数对账用，Java 以实际 `contentText.length()` 为准 |
| pageCount | 否 | 为空时 Java 按 2000 字/页估算 |
| parser / parserVersion | 否 | 落到日志，便于对比不同解析器效果 |
| durationMs | 否 | 解析耗时 |
| warnings | 否 | 非致命问题，仅记录日志 |
| errorCode | 失败时必填 | 建议枚举：`FILE_NOT_FOUND` / `DOWNLOAD_FAILED` / `TIMEOUT` / `UNSUPPORTED_TYPE` / `ENCRYPTED` / `PARSE_ERROR` |
| errorMsg | 失败时必填 | Java 截断到 500 字写入 `parse_error_message` |
| parsedAt | 否 | ISO-8601 |

### 4.3 回调响应与幂等

- 成功：HTTP `200`，`{"code":200,"message":"success","data":"解析结果已入库"}`
- 正文为空：HTTP `200` 但 `code=400`，文档被标记 FAILED（`解析结果正文为空`）
- 正文超过 8,000,000 字符：`code=400`，文档标记 FAILED，避免打爆数据库
- 口令错误：HTTP `401`
- 过期任务（taskId 与 Redis 中当前任务不一致）：HTTP `200`，`data=过期任务回调，已忽略`，**不会覆盖新结果**
- 重复回调：`content_text` 已写入后重复提交相同 taskId 会再写一次（结果一致，无副作用）；建议 Python 侧不要主动重试超过 3 次

## 5. 状态机

| status | 含义 | 谁写入 |
| --- | --- | --- |
| `1 UPLOADED` | 已上传待解析 | 上传时 |
| `2 PARSING` | 解析中 | Java 投递任务前 |
| `3 COMPLETED` | 解析完成（正文可用） | 成功回调后 |
| `4 FAILED` | 解析失败/超时（`parse_error_message` 有原因） | 失败回调 / 投递失败 / 看门狗 |

看门狗：`mind.parse.task-timeout-seconds`（默认 600 秒）内没有回调，Java 每分钟扫一次把 `PARSING` 置为 `FAILED`，用户可点「重新解析」。

## 6. Python 侧实现（已完成，`mind-python/services/parse`）

实现方式与本契约逐条对齐：

1. **消费**：`aio-pika` 连接 `RABBITMQ_URL`，`passive` 声明已由 Java 创建的 `queue.doc.parse.py`（避免参数不一致触发 `PRECONDITION_FAILED`），`prefetch=2`，手动 ack。
2. **下载**：`httpx` 流式 `GET downloadUrl`，带 `X-Parse-Token`；落临时文件并保留原扩展名，解析完删除；校验 401/404/50MB 上限。
3. **解析器**：PDF 用 **PyMuPDF**（主）→ **pdfplumber**（乱码或每页字符 <30 时自动兜底并对比）；`.docx` 用 **python-docx**（标题/列表/表格转 Markdown）；`.md`/`.txt` 原生 UTF-8（`charset-normalizer` 兜底）。旧版 `.doc` 返回 `UNSUPPORTED_TYPE`。
4. **回调**：`ParseResultDTO` 字段、类型、命名与契约一致（ID 字符串、`fileSize` 字符串、时间 ISO-8601 +08:00）；失败也回调，避免文档卡在 PARSING。
5. **重试与幂等**：异常/回调未送达时按 `x-parse-attempt` 头重投，最多 `PARSE_MAX_RETRY=3` 次；仍失败回调 `success=false` 后 ack；`taskId` 原样带回。
6. **健康检查**：FastAPI `:8090/health`，展示 `processed / failed / lastTaskAt / lastDocumentId / lastError`。

启动与配置见 `mind-python/README.md`。AI 服务同仓库独立进程（`services/ai`，`:8091`），当前仅有健康检查。

## 7. 本地联调参数

```yaml
mind:
  parse:
    mode: python                     # python=走本约定；tika=退回 Java 本地 Tika（应急）
    callback-token: ${PARSE_CALLBACK_TOKEN}
    download-base-url: ${PARSE_DOWNLOAD_BASE_URL:http://127.0.0.1:8082/api}
    callback-url: ${PARSE_CALLBACK_URL:}   # 空则自动 download-base-url + /document/parse/callback
    task-timeout-seconds: 600
    max-content-chars: 8000000
```

- 生产环境务必用 `PARSE_CALLBACK_TOKEN` 覆盖默认口令，并让 Python 与 file-service 走内网地址，不要把 `X-Parse-Token` 暴露到公网。
- 手工模拟一次回调（本地验证用）：

```bash
curl -X POST http://127.0.0.1:8082/api/document/parse/callback \
  -H "Content-Type: application/json" \
  -H "X-Parse-Token: $PARSE_CALLBACK_TOKEN" \
  -d '{"taskId":"<队列里的 taskId>","documentId":"<docId>","success":true,"contentText":"# 标题\n正文","pageCount":1,"parser":"pymupdf"}'
```

## 8. Java 侧改动清单（已完成）

- `mind-common`：新增 `ParseTaskDTO`、`ParseResultDTO`、`ParseConstant`，`MqConstant` 增加 `exchange/queue/key.doc.parse.py` 与对应死信。
- `mind-file-service`：
  - `ParseProperties`（`mind.parse.*` 配置）
  - `PythonParseDispatcher`（写任务标记 + 投递 MQ）
  - `MindDocumentServiceImpl.DocParse`：`mode=python` 时只做「置 PARSING + 投递」，Tika 逻辑保留为 `mode=tika` 的应急分支
  - `handleParseResult`：幂等校验、正文清洗、页数兜底、状态推进、触发 ES/向量库消息
  - `DocumentParseInternalController`：`GET /api/document/parse/file/{id}`、`POST /api/document/parse/callback`
  - `ParseTimeoutTask`：超时看门狗
  - `RabbitMqSendConfig`：声明 Python 解析队列与死信
- 网关/公共拦截器白名单：`/api/document/parse/**` 不走用户 token，改由 `X-Parse-Token` 校验。
- 前端：`Document.vue` 失败原因单独展示、存在「解析中」文档时每 4 秒自动刷新。
