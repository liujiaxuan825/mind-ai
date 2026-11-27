from __future__ import annotations

DEMO_DOCS = [
    {
        "id": "demo-parent-child",
        "title": "父子切片与混合召回设计",
        "knowledge_id": "demo",
        "content": (
            "父子双层切片的目标，是把召回精度和上下文完整度解耦。"
            "父片按两千到四千 token 切分，保留一个相对完整的章节；子片只在父片内部切分，"
            "每个子片约五百到八百 token，用于向量召回和关键词召回。"
            "检索时先用子片命中，再按 parent_id 回填父片，送给模型的是父片上下文，而不是孤立的小片段。"
            "这样既不会因为子片太短丢上下文，也不会把整篇文档塞进模型。"
            "父子切片必须保证子片边界不跨父片，父片和子片都要保留 doc_id、knowledge_id、chunk_index 和 token_count。"
            "\n"
            "混合召回一路走 Elasticsearch 的 title/content 词法检索，另一路走 Milvus 的 1024 维向量检索。"
            "两路各取候选后，按 parent_id 聚合去重，再做加权融合，默认取 top5 个父片。"
            "词法分数适合精确术语，向量分数适合语义近似；只保留一路时直接使用该路分数，避免空召回。"
            "检索 key 用 knowledge_id、规范化 query 和轮次组成，同一轮里重复的 key 直接跳过。"
        ),
    },
    {
        "id": "demo-agent-graph",
        "title": "LangGraph 在线问答图",
        "knowledge_id": "demo",
        "content": (
            "在线问答每次提问走一遍图：历史摘要和查询改写，然后由 Send 把问题拆成多个子问题并行 fan-out。"
            "每个子问题进入检索子图，先检索，再压缩证据，证据不足时再检索一次，最后生成子答案。"
            "所有子答案和证据回到主图后做最终合成，并以流式方式返回前端。"
            "LangGraph 的 Send 用来做动态并行；retrieval_keys 用来去重，避免多个子问题重复跑同一检索。"
            "InMemorySaver 按 thread_id 保存检查点，支持同一会话跨轮续跑。"
            "interrupt_before 放在澄清节点前：问题只有指代词、缺少对象时先暂停，等人补充后再继续。"
            "三重预算闸门分别是八次工具调用、十轮迭代和五十的递归上限，任何一项耗尽都必须收敛，不能无限自循环。"
        ),
    },
]


def seed_demo_documents(store, embedder, chunker) -> list:
    """把两份演示文档写入内存/ES；返回切片 bundle 便于向量库单独写入。"""
    from .indexing import index_document

    bundles = []
    for doc in DEMO_DOCS:
        bundles.append(
            index_document(
                doc_id=doc["id"],
                title=doc["title"],
                content=doc["content"],
                knowledge_id=doc["knowledge_id"],
                store=store,
                embedder=embedder,
                chunker=chunker,
            )
        )
    return bundles
