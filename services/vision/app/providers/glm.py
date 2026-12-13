"""智谱 GLM-4V-Flash 识别 provider（真实模型链路）。

链路：
1. 召回：按「条码一致 → 名称相同 → 名称字符相似 → 类目相同」打分，从下发的目录快照中取 topK；
2. 判定：把两个商品的**主图**分别以 base64 传给 GLM-4V-Flash，要求输出结构化 JSON
   （置信度 / 决策 / 属性对比 / 理由）；
3. 失败处理：缺 key、HTTP 错误、超时、返回非 JSON → ModelUnavailableError
   → 接口返回 MODEL_UNAVAILABLE → Java 标记识别失败并转人工，绝不自动合并。

边界：
- 本服务不读写商品主数据表、不执行合并；
- 图片向量（视觉 embedding）未接入，召回使用条码/名称/类目启发式 + 目录快照，
  GLM 仅用于候选判断，不直接决定合并。
"""
from __future__ import annotations

import base64
import json
import re
import time
from dataclasses import dataclass
from typing import Any, Optional

import httpx

from app.config import Settings
from app.providers.base import ModelUnavailableError, VisionProvider
from app.schemas import AnalyzeRequest, AttributeComparison, Candidate, VisionProduct

SYSTEM_PROMPT = (
    "你是电商后台的商品去重审核助手。给定两个商品的主图与信息，判断它们是否为同一个 SKU（同一实物）。"
    "严格规则："
    "1) 商品条码代表同一实物，条码一致是强证据；条码不同或缺失时要保持谨慎；"
    "2) 颜色、容量、尺寸、规格、型号、套装、口味、重量等任一不同，都不是同一 SKU；"
    "3) 名称相同但规格/颜色不同，属于不同 SKU；名称相同不能单独作为同一 SKU 的证据；"
    "4) SKU 编码是每条商品记录唯一的内部编码，重复录入会产生不同 SKU，因此 SKU 不同**不构成**不同商品的证据，"
    "不要输出 SKU 对比项，也不要因为 SKU 不同而降低置信度；"
    "4) 只依据图片与给定字段判断，不要臆造信息；看不清就给较低置信度并选择 UNCERTAIN。"
    "只输出 JSON，不要输出解释性文字。"
)

USER_TEMPLATE = (
    "商品 A（待判定商品）：\n{source}\n\n"
    "商品 B（候选商品）：\n{candidate}\n\n"
    "请比较两个商品，输出如下 JSON：\n"
    '{{"confidence": 0~1 的小数, "decision": "SAME_SKU|DIFFERENT|UNCERTAIN", '
    '"suggestedCategory": "品类字符串", '
    '"attributeComparisons": [{{"name": "颜色", "sourceValue": "黑色", "candidateValue": "白色", "match": false}}], '
    '"reasons": ["简短理由，最多3条"]}}'
)

JSON_BLOCK = re.compile(r"\{[\s\S]*\}")


@dataclass
class Judgment:
    confidence: float
    decision: str
    suggested_category: Optional[str]
    attribute_comparisons: list[dict[str, Any]]
    reasons: list[str]


class GlmVisionProvider(VisionProvider):
    name = "glm"
    mock = False

    def __init__(self, settings: Settings) -> None:
        if not settings.glm_api_key:
            raise ModelUnavailableError("GLM_API_KEY 未配置，无法使用 GLM-4V-Flash，已转人工审核")
        self.settings = settings
        self.model_version = settings.glm_model
        self._image_cache: dict[str, Optional[str]] = {}

    # ------------------------------------------------------------------ analyze
    def analyze(self, request: AnalyzeRequest) -> list[Candidate]:
        source = request.product
        catalog = [item for item in request.catalog if item.productId != source.productId]
        if not catalog:
            return []

        recalled = self._recall(source, catalog, max(request.options.topK, 5))
        candidates: list[Candidate] = []
        for item, recall_score in recalled:
            judgment = self.judge(source, item)
            reasons = list(judgment.reasons)
            reasons.append(f"召回依据：条码/名称/类目启发式得分={recall_score:.3f}")
            candidates.append(
                Candidate(
                    candidateProductId=item.productId,
                    similarity=round(max(0.0, min(1.0, recall_score)), 4),
                    confidence=round(max(0.0, min(1.0, judgment.confidence)), 4),
                    suggestedDecision=judgment.decision,
                    suggestedCategory=judgment.suggested_category,
                    attributeComparisons=self._normalize_comparisons(judgment.attribute_comparisons),
                    reasons=reasons,
                    mock=False,
                )
            )
        return candidates

    # ------------------------------------------------------------------- recall
    def _recall(
        self, source: VisionProduct, catalog: list[VisionProduct], top_k: int
    ) -> list[tuple[VisionProduct, float]]:
        """启发式召回：条码一致或名称完全一致（忽略大小写/空格）才进入 VLM 判定。

        只在“强线索”上调用大模型，避免对同型号不同规格的常规商品做无意义比对，
        也控制真实模型的调用成本与耗时。
        """
        source_barcode = (source.barcode or "").strip().lower()
        source_name = self._normalize_name(source.name)
        scored: list[tuple[VisionProduct, float]] = []
        for item in catalog:
            item_barcode = (item.barcode or "").strip().lower()
            if source_barcode:
                if source_barcode == item_barcode:
                    scored.append((item, 1.0))
                    continue
            elif item_barcode and self._normalize_name(item.name) == source_name:
                # 来源条码缺失、候选有条码：名称一致时仍需模型判断（条码缺失本身会转人工）
                scored.append((item, 0.85))
                continue
            if self._normalize_name(item.name) == source_name:
                scored.append((item, 0.85 if source_barcode else 0.8))
        scored.sort(key=lambda pair: pair[1], reverse=True)
        return scored[:top_k]

    @staticmethod
    def _normalize_name(name: str) -> str:
        return "".join(name.split()).lower()

    # --------------------------------------------------------------------- vlm
    def judge(self, source: VisionProduct, candidate: VisionProduct) -> Judgment:
        content = self._build_content(source, candidate)
        payload = {
            "model": self.settings.glm_model,
            "messages": [
                {"role": "system", "content": SYSTEM_PROMPT},
                {"role": "user", "content": content},
            ],
            "temperature": 0.01,
            "stream": False,
        }
        raw = self._post(payload)
        return self._parse(raw)

    def _build_content(self, source: VisionProduct, candidate: VisionProduct) -> list[dict[str, Any]]:
        content: list[dict[str, Any]] = []
        source_image = self._image_data_url(source.imageUrl)
        candidate_image = self._image_data_url(candidate.imageUrl)
        if source_image:
            content.append({"type": "image_url", "image_url": {"url": source_image}})
            if candidate_image:
                content.append({"type": "image_url", "image_url": {"url": candidate_image}})
        content.append(
            {
                "type": "text",
                "text": USER_TEMPLATE.format(
                    source=self._describe("A", source),
                    candidate=self._describe("B", candidate),
                ),
            }
        )
        return content

    def _post(self, payload: dict[str, Any]) -> str:
        url = f"{self.settings.glm_base_url}/chat/completions"
        headers = {
            "Authorization": f"Bearer {self.settings.glm_api_key}",
            "Content-Type": "application/json",
        }
        last_error = ""
        for attempt in range(3):
            try:
                with httpx.Client(timeout=self.settings.glm_timeout_seconds) as client:
                    response = client.post(url, headers=headers, json=payload)
            except httpx.HTTPError as exc:
                last_error = f"GLM 调用失败：{exc}"
                time.sleep(2 * (attempt + 1))
                continue
            if response.status_code in {429, 500, 502, 503, 504}:
                # 限流/上游抖动：短暂退避后重试，仍失败则转人工
                last_error = f"GLM 返回 HTTP {response.status_code}：{response.text[:200]}"
                time.sleep(2 * (attempt + 1))
                continue
            if response.status_code >= 400:
                raise ModelUnavailableError(
                    f"GLM 返回 HTTP {response.status_code}：{response.text[:200]}"
                )
            try:
                body = response.json()
                return body["choices"][0]["message"]["content"]
            except (KeyError, IndexError, ValueError) as exc:
                raise ModelUnavailableError(f"GLM 响应结构异常：{exc}") from exc
        raise ModelUnavailableError(f"GLM 重试后仍失败，转人工审核：{last_error}")

    def _parse(self, raw: str) -> Judgment:
        match = JSON_BLOCK.search(raw or "")
        if not match:
            raise ModelUnavailableError("GLM 未返回 JSON 结果，转人工审核")
        try:
            data = json.loads(match.group(0))
        except json.JSONDecodeError as exc:
            raise ModelUnavailableError(f"GLM 返回内容不是合法 JSON：{exc}") from exc

        confidence = data.get("confidence", 0)
        try:
            confidence = float(confidence)
        except (TypeError, ValueError):
            raise ModelUnavailableError("GLM 返回的 confidence 不是数字，转人工审核")
        decision = str(data.get("decision", "UNCERTAIN")).upper()
        if decision not in {"SAME_SKU", "DIFFERENT", "UNCERTAIN"}:
            decision = "UNCERTAIN"
        comparisons = data.get("attributeComparisons") or []
        if not isinstance(comparisons, list):
            comparisons = []
        reasons = data.get("reasons") or []
        if not isinstance(reasons, list):
            reasons = [str(reasons)]
        return Judgment(
            confidence=max(0.0, min(1.0, confidence)),
            decision=decision,
            suggested_category=data.get("suggestedCategory"),
            attribute_comparisons=[item for item in comparisons if isinstance(item, dict)],
            reasons=[str(item) for item in reasons][:5],
        )

    # ------------------------------------------------------------------ images
    def _image_data_url(self, url: Optional[str]) -> Optional[str]:
        if not url:
            return None
        if url in self._image_cache:
            return self._image_cache[url]
        if url.startswith("data:"):
            self._image_cache[url] = url
            return url
        try:
            with httpx.Client(timeout=15.0, follow_redirects=True) as client:
                response = client.get(url)
            if response.status_code >= 400:
                raise httpx.HTTPError(f"HTTP {response.status_code}")
            content_type = response.headers.get("content-type", "image/jpeg").split(";")[0]
            encoded = base64.b64encode(response.content).decode("ascii")
            data_url = f"data:{content_type};base64,{encoded}"
            self._image_cache[url] = data_url
            return data_url
        except httpx.HTTPError as exc:
            self._image_cache[url] = None
            raise ModelUnavailableError(f"商品主图获取失败（{url}）：{exc}") from exc

    @staticmethod
    def _describe(label: str, product: VisionProduct) -> str:
        attributes = "、".join(f"{key}={value}" for key, value in sorted(product.attributes.items())) or "无"
        return (
            f"{label}：名称={product.name}；SKU={product.skuCode or '缺失'}；"
            f"条码={product.barcode or '缺失'}；品类={product.category or '未知'}；属性={attributes}"
        )

    @staticmethod
    def _normalize_comparisons(items: list[dict[str, Any]]) -> list[AttributeComparison]:
        comparisons: list[AttributeComparison] = []
        for item in items:
            name = item.get("name")
            if not name:
                continue
            comparisons.append(
                AttributeComparison(
                    name=str(name),
                    sourceValue=None if item.get("sourceValue") is None else str(item.get("sourceValue")),
                    candidateValue=None if item.get("candidateValue") is None else str(item.get("candidateValue")),
                    match=bool(item.get("match", False)),
                )
            )
        return comparisons
