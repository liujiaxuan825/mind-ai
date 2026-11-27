from __future__ import annotations

from .chunking import ChunkBundle, ParentChildChunker
from .stores.base import LexicalStore


def index_document(
    doc_id: str | int,
    title: str,
    content: str,
    knowledge_id: str | int,
    store: LexicalStore,
    embedder,
    chunker: ParentChildChunker,
) -> ChunkBundle:
    bundle = chunker.split(doc_id, title, content, knowledge_id)
    if bundle.children:
        vectors = embedder.embed([child.content for child in bundle.children])
        for child, vector in zip(bundle.children, vectors):
            child.vector = vector
    store.upsert_parents(bundle.parents)
    store.upsert_children(bundle.children)
    return bundle
