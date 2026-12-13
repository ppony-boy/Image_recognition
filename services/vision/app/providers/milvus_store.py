"""Milvus 向量检索实现（接口边界）。

第一轮默认 MILVUS_ENABLED=false，不加载 pymilvus，也不假装“已接入 Milvus”。
启用后如连接失败会抛 ModelUnavailableError，调用方转人工审核。
"""
from __future__ import annotations

from typing import Optional

from app.config import Settings
from app.providers.base import ModelUnavailableError


class MilvusVectorStore:
    def __init__(self, settings: Settings) -> None:
        if not settings.milvus_enabled:
            raise ModelUnavailableError("Milvus 未启用（MILVUS_ENABLED=false）")
        try:
            from pymilvus import MilvusClient  # 延迟导入，未安装时不影响 mock 模式
        except ImportError as exc:  # pragma: no cover - 取决于运行环境
            raise ModelUnavailableError("pymilvus 未安装，无法启用 Milvus 检索") from exc

        self.collection = settings.milvus_collection
        try:
            self.client = MilvusClient(uri=settings.milvus_uri)
        except Exception as exc:  # pragma: no cover - 取决于运行环境
            raise ModelUnavailableError(f"连接 Milvus 失败: {exc}") from exc

    def upsert(self, ids: list[int], vectors: list[list[float]], metadatas: list[dict]) -> None:  # pragma: no cover
        rows = [{"id": i, "vector": v, **m} for i, v, m in zip(ids, vectors, metadatas)]
        self.client.upsert(collection_name=self.collection, data=rows)

    def search(self, vector: list[float], top_k: int) -> list[tuple[int, float]]:  # pragma: no cover
        result = self.client.search(collection_name=self.collection, data=[vector], limit=top_k,
                                    output_fields=["id"])
        hits: list[tuple[int, float]] = []
        for row in result[0]:
            hits.append((int(row["id"]), float(row["distance"])))
        return hits


def try_build_vector_store(settings: Settings) -> Optional[MilvusVectorStore]:
    if not settings.milvus_enabled:
        return None
    return MilvusVectorStore(settings)
