"""GLM 真实 provider 的离线用例：不访问网络，校验召回、解析与失败降级。"""
from __future__ import annotations

import json

import pytest

from app.config import Settings
from app.providers.base import ModelUnavailableError
from app.providers.glm import GlmVisionProvider
from app.schemas import AnalyzeRequest, VisionProduct
from app.service import build_provider, analyze


def _settings(**overrides) -> Settings:
    base = dict(provider="glm", glm_api_key="test-key", glm_model="glm-4v-flash")
    base.update(overrides)
    return Settings(**base)


def _request(source_barcode: str = "6900000000011") -> AnalyzeRequest:
    return AnalyzeRequest.model_validate(
        {
            "requestId": "req-glm",
            "product": {
                "productId": 1,
                "name": "无线蓝牙耳机 标准版",
                "skuCode": "SKU-1",
                "barcode": source_barcode,
                "category": "音频",
                "attributes": {"color": "黑色"},
                "imageUrl": "http://example.test/a.jpg",
            },
            "catalog": [
                {
                    "productId": 2,
                    "name": "无线蓝牙耳机 标准版",
                    "skuCode": "SKU-2",
                    "barcode": "6900000000011",
                    "category": "音频",
                    "attributes": {"color": "黑色"},
                    "imageUrl": "http://example.test/b.jpg",
                },
                {
                    "productId": 3,
                    "name": "陶瓷马克杯 标准版",
                    "skuCode": "SKU-3",
                    "barcode": "6900000009999",
                    "category": "家居",
                    "attributes": {"color": "白色"},
                    "imageUrl": "http://example.test/c.jpg",
                },
            ],
            "options": {"topK": 5},
        }
    )


def test_analyze_returns_glm_judgement(monkeypatch) -> None:
    provider = GlmVisionProvider(_settings())
    monkeypatch.setattr(provider, "_image_data_url", lambda url: f"data:image/jpeg;base64,{url}")
    monkeypatch.setattr(
        provider,
        "_post",
        lambda payload: json.dumps(
            {
                "confidence": 0.94,
                "decision": "SAME_SKU",
                "suggestedCategory": "音频",
                "attributeComparisons": [
                    {"name": "颜色", "sourceValue": "黑色", "candidateValue": "黑色", "match": True}
                ],
                "reasons": ["条码与外观一致"],
            }
        ),
    )

    candidates = provider.analyze(_request())

    assert len(candidates) == 1, "不相关商品应被召回阶段过滤"
    candidate = candidates[0]
    assert candidate.candidateProductId == 2
    assert candidate.confidence == pytest.approx(0.94)
    assert candidate.suggestedDecision == "SAME_SKU"
    assert candidate.similarity == pytest.approx(1.0)
    assert candidate.mock is False
    assert candidate.attributeComparisons[0].match is True


def test_parse_accepts_fenced_json(monkeypatch) -> None:
    provider = GlmVisionProvider(_settings())
    judgment = provider._parse('```json\n{"confidence": "0.7", "decision": "UNCERTAIN"}\n```')
    assert judgment.confidence == pytest.approx(0.7)
    assert judgment.decision == "UNCERTAIN"


def test_invalid_json_raises_model_unavailable(monkeypatch) -> None:
    provider = GlmVisionProvider(_settings())
    with pytest.raises(ModelUnavailableError):
        provider._parse("抱歉，我无法判断")
    with pytest.raises(ModelUnavailableError):
        provider._parse('{"confidence": "很高", "decision": "SAME_SKU"}')


def test_missing_api_key_degrades_to_manual_review() -> None:
    settings = _settings(glm_api_key="")
    with pytest.raises(ModelUnavailableError):
        build_provider(settings)

    result = analyze(_request(), settings)
    assert result.status == "MODEL_UNAVAILABLE"
    assert result.mock is False
    assert result.candidates == []
    assert "GLM_API_KEY" in (result.failureReason or "")


def test_http_error_degrades_to_manual_review(monkeypatch) -> None:
    provider = GlmVisionProvider(_settings())
    monkeypatch.setattr(provider, "_image_data_url", lambda url: "data:image/jpeg;base64,aa")

    def boom(payload):
        raise ModelUnavailableError("GLM 返回 HTTP 429：rate limit")

    monkeypatch.setattr(provider, "_post", boom)
    with pytest.raises(ModelUnavailableError):
        provider.analyze(_request())


def test_health_reports_glm_model() -> None:
    assert _settings().effective_model_version == "glm-4v-flash"
