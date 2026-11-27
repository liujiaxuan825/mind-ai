# mind-python

Java 主服务之外的 Python 异构微服务集合。**一个仓库、两个独立进程**：

| 服务 | 目录 | 端口 | 状态 |
| --- | --- | --- | --- |
| 文档解析 | `services/parse` | 8090（健康检查） | ✅ 已实现 |
| AI（对话/ RAG） | `services/ai` | 8091（健康检查） | ✅ 最小闭环已实现 |

解析服务的接口契约完全对齐 Java 侧，见 `../docs/文档解析-Python微服务接口约定.md`。

## 1. 数据流

```text
Java file-service                 RabbitMQ                    mind-python
   置 PARSING ──投递 ParseTaskDTO──▶ queue.doc.parse.py ──▶ parse worker
                                                              │ 下载原文件（X-Parse-Token）
                                                              │ 选择解析器
   写正文/页数、置 COMPLETED ◀──POST ParseResultDTO── 回调 Java ◀┘
```

- 任务消息：`exchange.doc.parse.py` / `key.doc.parse.py` / `queue.doc.parse.py`
- 结果回调：`POST {callbackUrl}`，请求头 `X-Parse-Token`
- 文件下载：`GET {downloadUrl}`，请求头 `X-Parse-Token`
- 两个内部接口由 Java 提供，Python 不直连 OSS，也不持有任何 OSS AK

## 2. 支持格式与解析器

| 格式 | 解析器 | 说明 |
| --- | --- | --- |
| PDF | **PyMuPDF**（主）、**pdfplumber**（乱码/无文本时兜底） | 中文 CID 字体比 Java Tika 稳；扫描件可选 OCR |
| Word `.docx` | **python-docx** | 标题/列表/表格转 Markdown，图片不提取 |
| Markdown `.md` | 原生 UTF-8 读取 | 保留标题层级与列表 |
| 纯文本 `.txt` | 原生 UTF-8 / charset-normalizer 兜底 | 便于回归 |
| `.doc`（旧版） | 不支持 | 返回 `UNSUPPORTED_TYPE`，提示转 `.docx` |

OCR 默认关闭。需要识别扫描版 PDF 时：

```powershell
.\scripts\setup.ps1 -WithOcr
$env:ENABLE_OCR="true"
```

额外依赖见 `requirements-ocr.txt`（rapidocr-onnxruntime，体积较大）。

## 3. 快速启动

```powershell
cd mind-python

# 1) 建虚拟环境并装依赖
.\scripts\setup.ps1

# 2) 配置（PARSE_TOKEN 必须等于 Java 的 mind.parse.callback-token）
Copy-Item .env.example .env

# 3) 启动解析服务（消费 MQ + 暴露 :8090/health）
.\scripts\run-parse.ps1
```

验证：

```powershell
Invoke-RestMethod http://127.0.0.1:8090/health
# status=ok, queue=queue.doc.parse.py, processed/failed/lastError
```

然后在 Java 侧上传 / 重新解析一篇文档，`GET /api/document/{id}` 会从 `PARSING` 变 `COMPLETED`，正文即 Python 解析结果。

AI 服务（最小 Agent 闭环）：

```powershell
.\scripts\run-ai.ps1      # http://127.0.0.1:8091/health
```

当前实现：

- 父子切片：父片 2000-4000 token，子片 500-800 token，子片只在父片内部切
- 写入：父片 + 子片写 ES；子片向量写 Milvus（未启用时降级内存向量库）
- 召回：ES 词法 + 1024 维向量混合，按 parent_id 聚合去重，默认 top5
- 模型：`BAAI/bge-large-zh-v1.5`（SiliconFlow）+ `GLM-4.7-Flash`（智谱）
- LangGraph：`summarize_history` → 查询改写 → `Send` 并行子问题 → 子图检索/压缩/再检索 → `aggregate_answers`
- LangChain：检索工具用 `@tool` 定义 `search_child_chunks` / `retrieve_parent_chunks`，后续可直接挂 LLM tool-calling
- 预算：8 次工具调用 / 10 轮迭代 / 50 递归上限
- 流式：`POST /api/ai/chat?windowsId=...&ask=...` 返回纯文本流
- 入库：Java 解析完成后的 `queue.doc.milvus` 消息由 AI 服务自动消费并切片
- 健康检查：`/api/ai/health` 的 `stores.vector_count` 用 Milvus 聚合查询统计，避免 2.4 的 `row_count=0` 假象
- Chat 历史：`PostgreSQL` 的 `mind_history_list` / `mind_chat_history`，进程重启不丢
- 检查点：LangGraph `PostgresSaver`，自动建 `checkpoints` / `checkpoint_blobs` / `checkpoint_writes` / `checkpoint_migrations`

网关已增加 `/api/ai/**` 路由，前端 `Chat.vue` 可以直接通过网关访问。

## 4. 配置项

见 `.env.example`。关键项：

| 变量 | 默认 | 说明 |
| --- | --- | --- |
| `RABBITMQ_URL` | `amqp://guest:guest@127.0.0.1:5672/` | 与 Java 同一个 broker |
| `PARSE_QUEUE` | `queue.doc.parse.py` | 不要改成 Java 未声明的队列 |
| `PARSE_TOKEN` | `<your-parse-token>` | 必须与 `mind.parse.callback-token` 一致 |
| `PARSE_PREFETCH` | 2 | 单进程并发消费数，解析重可调小 |
| `PARSE_MAX_RETRY` | 3 | 回调失败 / 异常时重投上限 |
| `HTTP_TIMEOUT_SECONDS` | 90 | 下载与回调超时 |
| `MAX_FILE_BYTES` | 50MB | 与 Java 上限一致 |
| `MAX_CONTENT_CHARS` | 8,000,000 | 与 Java 契约一致 |
| `ENABLE_OCR` | false | 扫描件 OCR 开关 |
| `ES_URL` | `http://127.0.0.1:19200` | Agent 切片索引所在 ES |
| `ES_INDEX` | `mind_agent_chunks` | 父片/子片索引名 |
| `MILVUS_ENABLED` | false | 开启后子片向量写 Milvus；连不上会降级 |
| `MILVUS_URI` | `http://127.0.0.1:19530` | Milvus 地址 |
| `EMBEDDING_DIM` | 1024 | 向量维度，必须与 collection 一致 |
| `EMBEDDING_BASE_URL` | 空 | OpenAI 兼容 `/embeddings` 完整地址或 base URL |
| `EMBEDDING_MODEL` | 空 | 例如 `BAAI/bge-large-zh-v1.5` |
| `EMBEDDING_MAX_TOKENS` | 480 | BGE 上下文 512，嵌入前截断上限 |
| `EMBEDDING_BATCH_SIZE` | 2 | 单次请求条数，过大 SiliconFlow 会 400 |
| `LLM_BASE_URL` | 空 | OpenAI 兼容 `/chat/completions` 完整地址或 base URL |
| `LLM_MODEL` | 空 | 例如 `GLM-4.7-Flash` |
| `POSTGRES_ENABLED` | false | 是否启用 PostgreSQL 持久化 |
| `POSTGRES_DSN` | 空 | 例如 `postgresql://mind_user:<your-postgres-password>@127.0.0.1:5432/mind_ai` |

## 5. 目录结构

```
mind-python/
├─ common/                  # 两个服务共享：配置、契约模型、回调客户端、日志
│  ├─ config.py
│  ├─ contract.py           # ParseTask / ParseResult（严格对齐 Java DTO）
│  ├─ callback.py
│  └─ logging_setup.py
├─ services/
│  ├─ parse/                # 解析服务（已实现）
│  │  ├─ main.py            # FastAPI 健康检查 + lifespan 启动 worker
│  │  ├─ worker.py          # aio-pika 消费、重投、回调
│  │  ├─ processor.py       # 下载原文件 -> 线程池解析
│  │  └─ parsers/
│  │     ├─ base.py         # 清洗、页数估算、错误码
│  │     ├─ pdf_parser.py
│  │     ├─ docx_parser.py
│  │     └─ markdown_parser.py
│  └─ ai/                   # AI 服务（最小闭环）
│     ├─ main.py            # FastAPI /api/ai/chat + history
│     ├─ runtime.py         # ES/Milvus/内存装配与降级
│     ├─ chunking.py        # 父子切片
│     ├─ retrieval.py       # 混合召回 + 父片回填
│     ├─ tools.py           # LangChain 检索工具
│     └─ graph/             # LangGraph 主图 / 检索子图
├─ scripts/                 # setup / run-parse / run-ai
├─ tests/                   # 解析器离线冒烟测试
├─ requirements.txt
├─ requirements-ocr.txt
└─ .env.example
```

## 6. 设计说明

- **为什么 MQ 而不是 HTTP 下发**：解析是长任务，MQ 削峰、可重投、Java 重启不丢任务；结果要立即落库，所以回调用 HTTP。
- **为什么不重试到死**：同一条任务最多重投 `PARSE_MAX_RETRY` 次，之后回调 `success=false` 并 ack，避免死循环把队列堵死。
- **乱码处理**：PyMuPDF 优先；替换字符占比 >3% 或每页字符 <30 时自动换 pdfplumber 并对比长度，仍差就带 warning 上报，正文交给 Java 落库。
- **正文清洗**：保留段落/换行与 Markdown 结构，只清 NUL 等控制字符；中文 PDF 的硬换行合并，英文与代码缩进不受影响。
- **幂等**：回调原样带回 `taskId`，Java 侧据此拒绝过期任务；重复回调对同一 taskId 是幂等写入。

## 7. 离线测试（不依赖 MQ / Java）

```powershell
cd mind-python
.\.venv\Scripts\python.exe -m unittest discover -s tests -v
```

`tests/test_parsers.py` 会用 python-docx / PyMuPDF 现场生成样例文件，验证三种解析器的输出。
