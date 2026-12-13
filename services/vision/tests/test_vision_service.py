"""识别服务测试：健康检查、mock 确定性、结构校验、失败降级。"""
from __future__ import annotations

from fastapi.testclient import TestClient

from app.config import Settings
from app.main import app
from app.schemas import AnalyzeRequest
from app.service import analyze

client = TestClient(app)


def _request(source_barcode: str = "6900000000011", candidate_barcode: str = "6900000000011",
             candidate_color: str = "黑色") -> AnalyzeRequest:
    return AnalyzeRequest.model_validate(
        {
            "requestId": "req-test",
            "product": {
                "productId": 1,
                "name": "无线蓝牙耳机 Pro",
                "skuCode": "SKU-1",
                "barcode": source_barcode,
                "category": "音频",
                "attributes": {"color": "黑色"},
            },
            "catalog": [
                {
                    "productId": 2,
                    "name": "无线蓝牙耳机 Pro",
                    "skuCode": "SKU-2",
                    "barcode": candidate_barcode,
                    "category": "音频",
                    "attributes": {"color": candidate_color},
                }
            ],
            "options": {"topK": 5},
        }
    )


def test_health_reports_mock_provider() -> None:
    response = client.get("/health")
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "ok"
    assert body["mock"] is True
    assert body["provider"] == "mock"


def test_mock_returns_high_confidence_for_same_barcode() -> None:
    response = client.post("/api/v1/analyze", json=_request().model_dump())
    assert response.status_code == 200
    body = response.json()
    assert body["status"] == "OK"
    assert body["mock"] is True
    assert body["provider"] == "mock"
    assert len(body["candidates"]) == 1

    candidate = body["candidates"][0]
    assert candidate["candidateProductId"] == 2
    assert candidate["confidence"] >= 0.92
    assert candidate["suggestedDecision"] == "SAME_SKU"
    assert candidate["mock"] is True
    assert 0.0 <= candidate["similarity"] <= 1.0
    assert any("mock" in reason for reason in candidate["reasons"])


def test_mock_is_deterministic() -> None:
    first = client.post("/api/v1/analyze", json=_request().model_dump()).json()
    second = client.post("/api/v1/analyze", json=_request().model_dump()).json()
    assert first == second


def test_different_barcode_lowers_confidence() -> None:
    body = client.post("/api/v1/analyze",
                       json=_request(candidate_barcode="6900000000028").model_dump()).json()
    confidence = body["candidates"][0]["confidence"]
    assert confidence < 0.92
    assert body["candidates"][0]["suggestedDecision"] in {"UNCERTAIN", "DIFFERENT"}


def test_attribute_conflict_is_reported() -> None:
    body = client.post("/api/v1/analyze",
                       json=_request(candidate_color="白色").model_dump()).json()
    comparisons = body["candidates"][0]["attributeComparisons"]
    color = next(item for item in comparisons if item["name"] == "color")
    assert color["match"] is False
    assert color["sourceValue"] == "黑色"
    assert color["candidateValue"] == "白色"


def test_force_failure_returns_503_model_unavailable() -> None:
    settings = Settings(provider="mock", model_version="mock-v1", force_failure=True)
    result = analyze(_request(), settings)
    assert result.status == "MODEL_UNAVAILABLE"
    assert result.candidates == []
    assert "VISION_FORCE_FAILURE" in (result.failureReason or "")


def test_real_provider_without_config_degrades_to_manual() -> None:
    settings = Settings(provider="real", model_version="real-v1")
    result = analyze(_request(), settings)
    assert result.status == "MODEL_UNAVAILABLE"
    assert "未配置" in (result.failureReason or "")


def test_invalid_request_payload_is_rejected() -> None:
    response = client.post("/api/v1/analyze", json={"product": {"productId": 1}})
    assert response.status_code == 422


def test_response_matches_contract_shape() -> None:
    body = client.post("/api/v1/analyze", json=_request().model_dump()).json()
    for field in ["requestId", "status", "provider", "modelVersion", "mock", "failureReason", "candidates"]:
        assert field in body
    for field in ["candidateProductId", "similarity", "confidence", "suggestedDecision",
                  "attributeComparisons", "reasons", "mock"]:
        assert field in body["candidates"][0]
