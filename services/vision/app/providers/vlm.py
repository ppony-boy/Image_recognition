"""OpenAI 兼容 VLM 判断器（/v1/chat/completions，支持图片 URL）。

仅负责“这一对商品是否同一 SKU”的判断与属性抽取，不做任何写库动作。
模型返回必须是可解析的 JSON；解析失败按识别失败处理（Java 侧转人工审核）。
"""
from __future__ import annotations

import json
import re
from typing import Any, Optional

import httpx

from app.config import Settings
from app.providers.base import JudgeResult, ModelUnavailableError
from app.schemas import VisionProduct

SYSTEM_PROMPT = (
    "你是电商商品去重助手。判断两张商品图与商品信息是否属于同一个 SKU。"
    "不同规格/颜色/容量/套装一律视为不同商品。名称相同不能作为唯一依据。"
    "只输出 JSON，不要输出解释性文字，格式："
    '{"confidence":0~1的小数,"suggestedDecision":"SAME_SKU|DIFFERENT|UNCERTAIN",'
    '"suggestedCategory":"分类或null",'
    '"attributeComparisons":[{"name":"属性名","sourceValue":"值或null","candidateValue":"值或null","match":true}],'
    '"reasons":["简短依据"]}'
)


class OpenAiCompatibleVlmJudge:
    def __init__(self, settings: Settings, client: Optional[httpx.Client] = None) -> None:
        if not settings.vlm_api_base or not settings.vlm_api_key or not settings.vlm_model:
            raise ModelUnavailableError(
                "VLM 未配置：请设置 VLM_API_BASE / VLM_API_KEY / VLM_MODEL（OpenAI 兼容接口）"
            )
        self.settings = settings
        self.client = client or httpx.Client(
            base_url=settings.vlm_api_base.rstrip("/"),
            timeout=settings.request_timeout_seconds,
            headers={"Authorization": f"Bearer {settings.vlm_api_key}"},
        )

    def judge(self, source: VisionProduct, candidate: VisionProduct) -> JudgeResult:
        content: list[dict[str, Any]] = [
            {"type": "text", "text": self._describe(source, candidate)},
        ]
        for image_url in (source.imageUrl, candidate.imageUrl):
            if image_url:
                content.append({"type": "image_url", "image_url": {"url": image_url}})

        body = {
            "model": self.settings.vlm_model,
            "temperature": 0,
            "messages": [
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": content},
            ],
        }
        try:
            response = self.client.post("/v1/chat/completions", json=body)
            response.raise_for_status()
            payload = response.json()
            raw = payload["choices"][0]["message"]["content"]
        except Exception as exc:
            raise ModelUnavailableError(f"VLM 调用失败: {exc}") from exc

        parsed = self._parse_json(raw)
        confidence = float(parsed.get("confidence", 0))
        confidence = min(1.0, max(0.0, confidence))
        decision = str(parsed.get("suggestedDecision", "UNCERTAIN")).upper()
        if decision not in {"SAME_SKU", "DIFFERENT", "UNCERTAIN"}:
            decision = "UNCERTAIN"
        comparisons = parsed.get("attributeComparisons") or []
        if not isinstance(comparisons, list):
            comparisons = []
        reasons = parsed.get("reasons") or []
        if not isinstance(reasons, list):
            reasons = [str(reasons)]
        return JudgeResult(
            confidence=confidence,
            similarity=confidence,
            suggested_decision=decision,
            attribute_comparisons=comparisons,
            reasons=[str(item) for item in reasons],
            suggested_category=parsed.get("suggestedCategory") or candidate.category,
        )

    def _describe(self, source: VisionProduct, candidate: VisionProduct) -> str:
        return (
            "商品 A：\n"
            f"名称={source.name}\nSKU={source.skuCode}\n分类={source.category}\n属性={source.attributes}\n\n"
            "商品 B：\n"
            f"名称={candidate.name}\nSKU={candidate.skuCode}\n分类={candidate.category}\n属性={candidate.attributes}\n\n"
            "请判断是否同一 SKU 并按要求输出 JSON。"
        )

    @staticmethod
    def _parse_json(raw: str) -> dict[str, Any]:
        if not isinstance(raw, str) or not raw.strip():
            raise ModelUnavailableError("VLM 返回为空")
        text = re.sub(r"^```(?:json)?|```$", "", raw.strip(), flags=re.MULTILINE).strip()
        start = text.find("{")
        end = text.rfind("}")
        if start < 0 or end <= start:
            raise ModelUnavailableError("VLM 返回不是 JSON 对象")
        try:
            parsed = json.loads(text[start : end + 1])
        except json.JSONDecodeError as exc:
            raise ModelUnavailableError(f"VLM 返回 JSON 解析失败: {exc}") from exc
        if not isinstance(parsed, dict):
            raise ModelUnavailableError("VLM 返回 JSON 结构非法")
        return parsed
