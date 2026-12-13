"""可替换的 provider 接口边界。

真实实现应在这里落地：
- EmbeddingProvider：图像/文本向量化（如 CLIP 类模型）
- VectorStore：向量检索（Milvus）
- VlmJudge：候选判断与属性抽取
第一轮仅提供确定性 mock 与真实实现的适配骨架。
"""
from __future__ import annotations

from dataclasses import dataclass
from typing import Optional, Protocol

from app.schemas import AnalyzeRequest, Candidate, VisionProduct


class ModelUnavailableError(RuntimeError):
    """模型/检索不可用：调用方必须转人工审核，禁止自动合并。"""


class EmbeddingProvider(Protocol):
    name: str

    def embed_image(self, image_url: Optional[str]) -> list[float]:
        ...

    def embed_text(self, text: str) -> list[float]:
        ...


class VectorStore(Protocol):
    def upsert(self, ids: list[int], vectors: list[list[float]], metadatas: list[dict]) -> None:
        ...

    def search(self, vector: list[float], top_k: int) -> list[tuple[int, float]]:
        ...


@dataclass
class JudgeResult:
    confidence: float
    similarity: float
    suggested_decision: str
    attribute_comparisons: list[dict]
    reasons: list[str]
    suggested_category: Optional[str] = None


class VlmJudge(Protocol):
    def judge(self, source: VisionProduct, candidate: VisionProduct) -> JudgeResult:
        ...


class VisionProvider(Protocol):
    name: str
    model_version: str
    mock: bool

    def analyze(self, request: AnalyzeRequest) -> list[Candidate]:
        ...
