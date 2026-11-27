# AI 服务（Agent/RAG 最小闭环）

与解析服务同一个仓库、共用 `common/`，但独立进程、独立端口 `:8091`，网关路由前缀 `/api/ai/**`。

当前实现：

```text
/api/ai/chat
  -> start_turn（清空上一轮证据/子答案）
  -> summarize_history（历史摘要收敛）
  -> rewrite_query（模型意图判断：chat 还是 retrieval）
      -> chat：smalltalk（调用模型自然回应，不检索）-> END
      -> retrieval：改写 + 拆问，Send N 个子问题并行
          -> 子图：search_child_chunks -> 压缩 -> 证据不足再检索
          -> aggregate_answers（按 agent_answers 汇总）
  -> token 级流式返回
```

- 编排：LangGraph（主图 + 检索子图 + `interrupt_before` + `PostgresSaver`）
- 流式：`llm.stream_answer()` 以 `stream: true` 调模型并逐行解析 SSE；节点通过 `get_stream_writer()` 写 custom token 事件，`runtime.stream()` 用 `graph.stream(stream_mode=["custom","values"], subgraphs=True)` 消费，`/api/ai/chat` 直接返回 `StreamingResponse`
- 注意：单问题会进入 `research` 子图生成答案，必须开启 `subgraphs=True`，否则子图 `finalize` 的 token 不会冒泡到父图，只能在整轮结束后按标点切块，表现为“一次性全量返回”
- 流式范围：普通交流在 `smalltalk` 实时输出；单个子问题在检索子图 `finalize` 实时输出；多个子问题并行检索后，只在 `aggregate_answers` 合成最终答案时实时输出，避免并行分支 token 交错
- 兜底：整轮没有任何 token（例如澄清直接返回文本）时，`runtime.stream()` 再把最终答案按标点切块输出
- `rewrite_query` 是父 Agent 的统一入口判断：调用模型输出 `{"intent":"chat|retrieval","rewritten":"...","sub_questions":[...]}`，不再用正则/关键词匹配问候；模型不可用时才退回 `QueryPlanner` 的规则拆问，并默认走检索。
- 工具：LangChain Core `@tool`，已定义 `search_child_chunks` / `retrieve_parent_chunks`
- 模型：已接入 `BAAI/bge-large-zh-v1.5`（SiliconFlow，1024 维）与 `GLM-4-Flash`（智谱）；主模型限流、欠费或超时时自动尝试 `LLM_FALLBACK_*` 备用接口，仍失败则降级为抽取式答案
- 当前子图按确定性流程调用检索工具；后续可替换成 LLM tool-calling 循环

## 目录

```text
services/ai/
├─ main.py          # FastAPI：chat / history / retrieve / index / demo seed
├─ runtime.py       # ES、Milvus、PostgreSQL、内存的装配与降级
├─ postgres_memory.py # Chat 历史持久化（mind_history_list / mind_chat_history）
├─ chunking.py      # 父子切片（父 2000-4000，子 500-800）
├─ retrieval.py     # ES 词法 + 向量混合，按 parent_id 去重取 top5
├─ tools.py         # LangChain 检索工具（search_child_chunks / retrieve_parent_chunks）
├─ embeddings.py    # 1024 维；OpenAI 兼容接口或 Hash 兜底
├─ llm.py           # OpenAI 兼容 chat 或抽取式兜底
├─ planner.py       # 规则版拆问/澄清兜底（意图判断由 rewrite_query 调模型完成）
├─ budget.py        # 工具 / 迭代 / 递归三重预算
├─ stores/          # memory / ES / Milvus
└─ graph/           # LangGraph 主图与检索子图
```

## 接口

| 接口 | 用途 |
| --- | --- |
| `GET /api/ai/health` | 运行状态、降级项、维度、预算 |
| `POST /api/ai/chat?windowsId=&ask=` | 流式问答，返回纯文本 |
| `POST /api/ai/history/list` | 会话列表（PostgreSQL） |
| `POST /api/ai/history?windowsId=` | 会话消息 |
| `POST /api/ai/create/newChatWindow/{id}` | 新建会话 |
| `DELETE /api/ai/deleteChatWindow/{id}` | 删除会话 |
| `POST /api/ai/retrieve?query=&knowledgeId=&topK=` | 调试混合召回 |
| `POST /api/ai/index` | 写入一篇文档的父子切片 |
| `POST /api/ai/demo/seed` | 写入两份演示文档 |
| `POST /api/ai/reindex` | 把 ES 已有子片全量回填到 Milvus |

## 当前边界

- Chat 历史与 LangGraph checkpoint 落 PostgreSQL；数据库不可用时自动退回进程内，`degraded` 会标出来。
- Milvus 未启动时自动降级为内存向量库，`/api/ai/health` 的 `degraded` 会标出来。
- 未配置 embedding / LLM 时分别使用 1024 维 Hash 向量和抽取式答案，只能验证链路，不能代表真实语义效果。
- `GLM-4-Flash` 免费额度也可能限流；配置 `LLM_FALLBACK_BASE_URL` / `LLM_FALLBACK_MODEL` 后可自动切到备用模型，聊天不再直接返回 500。
- `bge-large-zh-v1.5` 上下文上限 512 token，嵌入前按 480 token/480 字符截断；原始子片仍完整保留在 ES。
- Java 解析完成后会发 `queue.doc.milvus`，AI 服务已启动消费者自动切片入库；也可通过 `/api/ai/index` 手动补写。
