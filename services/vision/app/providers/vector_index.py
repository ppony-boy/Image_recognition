"""Milvus 向量索引（支持 Milvus Lite 本地文件）。

演示环境使用 Milvus Lite：VISION_MILVUS_URI 指向本地文件（如 /opt/dedupe/data/milvus.db），
无需 etcd/MinIO；生产可改为 http://host:19530 连接独立 Milvus。
注意：不能复用 pymilvus 自身识别的 MILVUS_URI 变量，否则 import pymilvus 时会把本地路径当作非法网络地址。
"""
from __future__ import annotations

from typing import Any, Optional

from app.config import Settings
from app.providers.base import ModelUnavailableError


class VectorIndex:
    def __init__(self, settings: Settings) -> None:
        try:
            from pymilvus import MilvusClient
        except ImportError as exc:  # pragma: no cover - 取决于运行环境
            raise ModelUnavailableError("pymilvus 未安装，无法启用向量索引") from exc

        self.collection = settings.milvus_collection
        self.dimension = settings.embedding_dim
        try:
            self.client = MilvusClient(uri=settings.milvus_uri)
        except Exception as exc:  # pragma: no cover
            raise ModelUnavailableError(f"连接 Milvus 失败: {exc}") from exc

        try:
            if not self.client.has_collection(self.collection):
                self.client.create_collection(
                    collection_name=self.collection,
                    dimension=self.dimension,
                    metric_type="COSINE",
                    auto_id=False,
                    id_type="int",
                )
            # 服务重启后 collection 处于 released 状态，必须显式 load 才能检索
            self.client.load_collection(self.collection)
        except Exception as exc:  # pragma: no cover
            raise ModelUnavailableError(f"初始化 Milvus collection 失败: {exc}") from exc

    def upsert(self, ids: list[int], vectors: list[list[float]]) -> None:
        rows = [{"id": int(i), "vector": v} for i, v in zip(ids, vectors)]
        self.client.upsert(collection_name=self.collection, data=rows)
        self.client.flush(collection_name=self.collection)

    def search(self, vector: list[float], top_k: int) -> list[tuple[int, float]]:
        result = self.client.search(collection_name=self.collection, data=[vector], limit=top_k)
        hits: list[tuple[int, float]] = []
        for row in result[0] if result else []:
            hits.append((int(row["id"]), float(row["distance"])))
        return hits


def try_build_vector_index(settings: Settings) -> Optional[VectorIndex]:
    if not settings.embedding_enabled:
        return None
    return VectorIndex(settings)


_INDEX: Optional[VectorIndex] = None


def get_vector_index(settings: Settings) -> VectorIndex:
    global _INDEX
    if _INDEX is None:
        _INDEX = try_build_vector_index(settings)
    if _INDEX is None:
        raise ModelUnavailableError("向量索引未启用（EMBEDDING_ENABLED=false）")
    return _INDEX


_EMBEDDER: Any = None


def get_embedder(settings: Settings):
    global _EMBEDDER
    if _EMBEDDER is None:
        from app.providers.clip import try_build_embedder

        _EMBEDDER = try_build_embedder(settings)
    if _EMBEDDER is None:
        raise ModelUnavailableError("视觉 embedding 未启用（EMBEDDING_ENABLED=false）")
    return _EMBEDDER
