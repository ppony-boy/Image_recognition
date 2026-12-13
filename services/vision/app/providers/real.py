"""真实识别 provider：BGE-M3 文本召回 + VLM 候选判断。

接入方式（全部通过环境变量）：
- BGE_M3_BASE_URL / BGE_M3_MODEL / BGE_M3_DIM：OpenAI 兼容 /v1/embeddings
- VLM_API_BASE / VLM_API_KEY / VLM_MODEL：OpenAI 兼容 /v1/chat/completions（支持图片 URL）

边界与降级：
- 任一模型未配置或调用失败 → ModelUnavailableError → 接口返回 MODEL_UNAVAILABLE → Java 转人工审核；
- 本服务不连接商品主数据表、不写库存、不执行合并；
- BGE-M3 仅做文本召回；图片向量需要视觉 embedding（BGE-VL / Chinese-CLIP），尚未接入，
  因此不声称“已启用图片向量检索”。
"""
from __future__ import annotations

import math

from app.config import Settings
from app.providers.base import ModelUnavailableError, VisionProvider
from app.providers.bge import BgeM3EmbeddingProvider
from app.providers.vlm import OpenAiCompatibleVlmJudge
from app.schemas import AnalyzeRequest, AttributeComparison, Candidate, VisionProduct


class RealVisionProvider(VisionProvider):
    name = "real"

    def __init__(self, settings: Settings) -> None:
        self.settings = settings
        self.embedding = BgeM3EmbeddingProvider(settings)
        self.vlm = OpenAiCompatibleVlmJudge(settings)
        self.model_version = settings.model_version or f"{settings.bge_model}+{settings.vlm_model}"
        self.mock = False

    def analyze(self, request: AnalyzeRequest) -> list[Candidate]:
        source = request.product
        catalog = [item for item in request.catalog if item.productId != source.productId]
        if not catalog:
            return []

        texts = [self._profile(source)] + [self._profile(item) for item in catalog]
        vectors = self.embedding.embed_texts(texts)
        source_vector, candidate_vectors = vectors[0], vectors[1:]

        scored = sorted(
            zip(catalog, candidate_vectors),
            key=lambda pair: self._cosine(source_vector, pair[1]),
            reverse=True,
        )[: request.options.topK]

        candidates: list[Candidate] = []
        for item, vector in scored:
            similarity = self._cosine(source_vector, vector)
            judgment = self.vlm.judge(source, item)
            reasons = list(judgment.reasons)
            reasons.append(f"BGE-M3 文本向量相似度={similarity:.3f}")
            reasons.append("图片向量未启用：需接入视觉 embedding（BGE-VL / Chinese-CLIP）后用于图片召回")
            candidates.append(
                Candidate(
                    candidateProductId=item.productId,
                    similarity=round(min(1.0, max(0.0, similarity)), 4),
                    confidence=round(judgment.confidence, 4),
                    suggestedDecision=judgment.suggested_decision,
                    suggestedCategory=judgment.suggested_category,
                    attributeComparisons=self._normalize_comparisons(judgment.attribute_comparisons),
                    reasons=reasons,
                    mock=False,
                )
            )
        return candidates

    @staticmethod
    def _profile(product: VisionProduct) -> str:
        attributes = " ".join(f"{key}={value}" for key, value in sorted(product.attributes.items()))
        return " | ".join(
            part
            for part in [product.name, product.skuCode or "", product.category or "", attributes]
            if part
        )

    @staticmethod
    def _cosine(a: list[float], b: list[float]) -> float:
        if len(a) != len(b):
            raise ModelUnavailableError("embedding 维度不一致，无法计算相似度")
        dot = sum(x * y for x, y in zip(a, b))
        norm_a = math.sqrt(sum(x * x for x in a))
        norm_b = math.sqrt(sum(y * y for y in b))
        if norm_a == 0 or norm_b == 0:
            return 0.0
        return dot / (norm_a * norm_b)

    @staticmethod
    def _normalize_comparisons(items) -> list[AttributeComparison]:
        comparisons: list[AttributeComparison] = []
        for item in items or []:
            if not isinstance(item, dict) or not item.get("name"):
                continue
            comparisons.append(
                AttributeComparison(
                    name=str(item["name"]),
                    sourceValue=None if item.get("sourceValue") is None else str(item["sourceValue"]),
                    candidateValue=None if item.get("candidateValue") is None else str(item["candidateValue"]),
                    match=bool(item.get("match", False)),
                )
            )
        return comparisons
