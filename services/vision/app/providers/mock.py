"""确定性 mock provider。

!!!! 仅用于本地开发与自动化测试 !!!!
它不是真实 VLM，不做图片理解，只基于 SKU / 名称 / 属性做确定性伪随机打分，
用于演示“高置信自动合并 / 低置信人工审核 / 识别失败”三条链路。
"""
from __future__ import annotations

import hashlib
import unicodedata
from typing import Optional

from app.config import Settings
from app.providers.base import ModelUnavailableError, VisionProvider
from app.schemas import AnalyzeRequest, AttributeComparison, Candidate, VisionProduct


def _normalize(value: Optional[str]) -> Optional[str]:
    if value is None:
        return None
    text = unicodedata.normalize("NFKC", value).strip().lower()
    return text or None


def _noise(seed: str, span: float) -> float:
    digest = hashlib.sha256(seed.encode("utf-8")).hexdigest()
    return (int(digest[:8], 16) / 0xFFFFFFFF) * span


# 模拟召回下限（仅 mock），低于该相似度的候选不返回
RECALL_FLOOR = 0.7


class MockVisionProvider(VisionProvider):
    name = "mock"

    def __init__(self, settings: Settings) -> None:
        self.settings = settings
        self.model_version = settings.model_version or "mock-v1"
        self.mock = True

    def analyze(self, request: AnalyzeRequest) -> list[Candidate]:
        if self.settings.force_failure:
            raise ModelUnavailableError("mock: VISION_FORCE_FAILURE=true 强制模拟模型不可用")

        source = request.product
        top_k = request.options.topK
        candidates: list[Candidate] = []
        for item in request.catalog:
            if item.productId == source.productId:
                continue
            candidates.append(self._compare(source, item))
        candidates.sort(key=lambda c: c.confidence, reverse=True)
        # 模拟向量召回的下限：低于该相似度的商品不进入候选列表（仅演示用，真实阈值需按数据评估）
        recalled = [c for c in candidates if c.similarity >= RECALL_FLOOR]
        return recalled[:top_k]

    def _compare(self, source: VisionProduct, candidate: VisionProduct) -> Candidate:
        # SKU 编码每条商品记录唯一，不参与比对；条码代表同一实物，是主要启发式信号。
        source_barcode = _normalize(source.barcode)
        candidate_barcode = _normalize(candidate.barcode)
        same_barcode = source_barcode is not None and source_barcode == candidate_barcode
        name_similar = _normalize(source.name) == _normalize(candidate.name)

        if same_barcode and name_similar:
            base = 0.96
        elif same_barcode:
            base = 0.88
        elif name_similar:
            # 名称相同但条码缺失或不同：只作为召回线索，置信度低于自动合并阈值 → 人工审核
            base = 0.80
        elif source_barcode is not None and candidate_barcode is not None:
            base = 0.62
        else:
            base = 0.55

        seed = f"{source.barcode}|{source.name}|{candidate.barcode}|{candidate.name}"
        confidence = min(0.99, base + _noise(seed + ":conf", 0.02))
        similarity = min(0.99, max(0.0, confidence - 0.01 - _noise(seed + ":sim", 0.02)))
        comparisons = self._compare_attributes(source, candidate)

        if confidence >= 0.9:
            decision = "SAME_SKU"
        elif confidence >= 0.6:
            decision = "UNCERTAIN"
        else:
            decision = "DIFFERENT"

        reasons = [
            "mock provider：确定性启发式打分，非真实 VLM 识别结果",
            f"条码一致={same_barcode}，名称完全一致={name_similar}",
        ]
        return Candidate(
            candidateProductId=candidate.productId,
            similarity=round(similarity, 4),
            confidence=round(confidence, 4),
            suggestedDecision=decision,
            suggestedCategory=candidate.category or source.category,
            attributeComparisons=comparisons,
            reasons=reasons,
            mock=True,
        )

    @staticmethod
    def _compare_attributes(source: VisionProduct, candidate: VisionProduct) -> list[AttributeComparison]:
        keys = sorted(set(source.attributes) | set(candidate.attributes))
        comparisons: list[AttributeComparison] = []
        for key in keys:
            source_value = source.attributes.get(key)
            candidate_value = candidate.attributes.get(key)
            comparisons.append(
                AttributeComparison(
                    name=str(key),
                    sourceValue=None if source_value is None else str(source_value),
                    candidateValue=None if candidate_value is None else str(candidate_value),
                    match=_normalize(None if source_value is None else str(source_value))
                    == _normalize(None if candidate_value is None else str(candidate_value)),
                )
            )
        return comparisons
