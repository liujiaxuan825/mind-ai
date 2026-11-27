from __future__ import annotations

import unittest

from services.ai.chunking import ParentChildChunker
from services.ai.config import AISettings
from services.ai.runtime import AgentRuntime


def offline_settings() -> AISettings:
    # 单元测试不依赖本机 PostgreSQL / 外部 embedding / LLM。
    return AISettings(
        es_enabled=False,
        milvus_enabled=False,
        postgres_enabled=False,
        embedding_base_url="",
        embedding_model="",
        llm_base_url="",
        llm_model="",
    )


class ChunkingTest(unittest.TestCase):
    def test_children_stay_inside_parents_and_stay_in_range(self):
        chunker = ParentChildChunker(2000, 4000, 500, 800)
        sentence = "这是用于验证父子切片边界的中文句子，包含足够的字符让切片器有真实的分段压力。"
        content = "".join(f"{index}、{sentence}" for index in range(1, 220))
        bundle = chunker.split("doc-long", "长文档", content, "kb-1")

        self.assertGreater(bundle.parent_count, 1)
        self.assertGreater(bundle.child_count, 1)
        for parent in bundle.parents:
            self.assertLessEqual(parent.token_count, 4000)
        for child in bundle.children:
            self.assertLessEqual(child.token_count, 800)
            self.assertEqual(child.parent_id, next(p.id for p in bundle.parents if child.id in p.child_ids))
            parent = next(p for p in bundle.parents if p.id == child.parent_id)
            self.assertIn(child.content, parent.content)

    def test_short_document_does_not_cross_parent(self):
        chunker = ParentChildChunker(2000, 4000, 500, 800)
        bundle = chunker.split("doc-short", "短文档", "只有一句话。", "kb-1")
        self.assertEqual(bundle.parent_count, 1)
        self.assertEqual(bundle.children[0].parent_id, bundle.parents[0].id)


class RetrievalTest(unittest.TestCase):
    def test_hybrid_retrieval_returns_top_k_unique_parents(self):
        settings = offline_settings()
        runtime = AgentRuntime(settings)
        for index in range(8):
            runtime.index(
                f"doc-{index}",
                f"切片测试 {index}",
                f"第 {index} 篇文档在讲混合召回和父子切片，编号 {index}。",
                "kb-retrieval",
            )
        hits = runtime.retrieve("混合召回 父子切片", "kb-retrieval", 5)
        self.assertLessEqual(len(hits), 5)
        self.assertEqual(len({hit.parent_id for hit in hits}), len(hits))
        self.assertTrue(all(hit.parent_id for hit in hits))


class GraphTest(unittest.TestCase):
    def test_fanout_graph_returns_sub_answers_and_budget(self):
        settings = offline_settings()
        runtime = AgentRuntime(settings)
        runtime.seed_demo()
        result = runtime.run(
            "父子切片是什么？混合召回怎么做的？",
            "graph-test",
            "demo",
            "",
        )
        self.assertTrue(result.text)
        self.assertEqual(len(result.sub_questions), 2)
        self.assertGreaterEqual(len(result.evidence), 1)
        self.assertLessEqual(result.budget["tool_calls"], 8)
        self.assertFalse(result.needs_clarification)

    def test_clarification_is_returned_when_question_has_no_object(self):
        settings = offline_settings()
        runtime = AgentRuntime(settings)
        result = runtime.run("这个怎么弄", "clarify-test")
        self.assertTrue(result.needs_clarification)
        self.assertIn("请补充", result.text)


if __name__ == "__main__":
    unittest.main()
