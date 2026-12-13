"""真实 provider（BGE-M3 文本 embedding + OpenAI 兼容 VLM）的离线单测。

不访问真实模型：通过注入 fake httpx client 校验请求/解析/降级逻辑。
"""
from __future__ import annotations

import pytest

from app.config import Settings
from app.providers.base import ModelUnavailableError
from app.providers.bge import BgeM3EmbeddingProvider
from app.providers.vlm import OpenAiCompatibleVlmJudge
from app.schemas import AnalyzeRequest, VisionProduct
from app.service import analyze


class _Response:
    def __init__(self, payload: dict) -> None:
        self._payload = payload

    def raise_for_status(self) -> None:
        return None

    def json(self) -> dict:
        return self._payload


class _FakeClient:
    def __init__(self, payload: dict, captured: dict | None = None) -> None:
        self.payload = payload
        self.captured = captured if captured is not None else {}

    def post(self, path: str, json: dict | None = None) -> _Response:  # noqa: A002 - 与 httpx 签名一致
        self.captured["path"] = path
        self.captured["json"] = json
        return _Response(self.payload)


def _settings(**overrides) -> Settings:
    base = Settings()
    return Settings(**{**base.__dict__, **overrides})


def test_bge_requires_endpoint() -> None:
    with pytest.raises(ModelUnavailableError):
        BgeM3EmbeddingProvider(_settings(bge_base_url=""))


def test_bge_embedding_parses_and_checks_dimension() -> None:
    captured: dict = {}
    client = _FakeClient(
        {"data": [{"index": 1, "embedding": [0.0, 1.0]}, {"index": 0, "embedding": [1.0, 0.0]}]},
        captured,
    )
    provider = BgeM3EmbeddingProvider(_settings(bge_base_url="http://bge.local", bge_dim=2), client=client)

    vectors = provider.embed_texts(["b", "a"])

    assert vectors == [[1.0, 0.0], [0.0, 1.0]]  # 按 index 排序
    assert captured["path"] == "/v1/embeddings"
    assert captured["json"]["input"] == ["b", "a"]


def test_bge_dimension_mismatch_raises() -> None:
    client = _FakeClient({"data": [{"index": 0, "embedding": [0.1, 0.2, 0.3]}]})
    provider = BgeM3EmbeddingProvider(_settings(bge_base_url="http://bge.local", bge_dim=1024), client=client)
    with pytest.raises(ModelUnavailableError):
        provider.embed_texts(["x"])


def test_vlm_parses_fenced_json() -> None:
    content = (
        "```json\n"
        '{"confidence":0.93,"suggestedDecision":"SAME_SKU","suggestedCategory":"音频",'
        '"attributeComparisons":[{"name":"color","sourceValue":"黑色","candidateValue":"黑色","match":true}],'
        '"reasons":["外观与属性一致"]}\n'
        "```"
    )
    client = _FakeClient({"choices": [{"message": {"content": content}}]})
    judge = OpenAiCompatibleVlmJudge(
        _settings(vlm_api_base="http://vlm.local", vlm_api_key="k", vlm_model="qwen-vl"), client=client
    )
    result = judge.judge(VisionProduct(productId=1, name="A"), VisionProduct(productId=2, name="B"))
    assert result.confidence == 0.93
    assert result.suggested_decision == "SAME_SKU"
    assert result.attribute_comparisons[0]["name"] == "color"


def test_vlm_invalid_json_raises_model_unavailable() -> None:
    client = _FakeClient({"choices": [{"message": {"content": "不是 JSON"}}]})
    judge = OpenAiCompatibleVlmJudge(
        _settings(vlm_api_base="http://vlm.local", vlm_api_key="k", vlm_model="qwen-vl"), client=client
    )
    with pytest.raises(ModelUnavailableError):
        judge.judge(VisionProduct(productId=1, name="A"), VisionProduct(productId=2, name="B"))


def test_real_provider_without_bge_config_degrades_to_manual() -> None:
    request = AnalyzeRequest(
        product=VisionProduct(productId=1, name="A", skuCode="S1"),
        catalog=[VisionProduct(productId=2, name="A", skuCode="S1")],
    )
    result = analyze(request, _settings(provider="real", bge_base_url="", vlm_api_base=""))
    assert result.status == "MODEL_UNAVAILABLE"
    assert result.candidates == []
