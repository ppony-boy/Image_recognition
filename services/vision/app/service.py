"""provider 选择与结果编排。"""
from __future__ import annotations

from app.config import Settings
from app.providers.base import ModelUnavailableError, VisionProvider
from app.providers.glm import GlmVisionProvider
from app.providers.mock import MockVisionProvider
from app.providers.real import RealVisionProvider
from app.schemas import AnalyzeRequest, AnalyzeResponse


def build_provider(settings: Settings) -> VisionProvider:
    if settings.provider == "mock":
        return MockVisionProvider(settings)
    if settings.provider == "glm":
        return GlmVisionProvider(settings)
    if settings.provider == "real":
        return RealVisionProvider(settings)
    raise ModelUnavailableError(f"未知的 VISION_PROVIDER: {settings.provider}")


def analyze(request: AnalyzeRequest, settings: Settings) -> AnalyzeResponse:
    try:
        provider = build_provider(settings)
    except ModelUnavailableError as exc:
        return AnalyzeResponse(
            requestId=request.requestId,
            status="MODEL_UNAVAILABLE",
            provider=settings.provider,
            modelVersion=settings.model_version,
            mock=False,
            failureReason=str(exc),
            candidates=[],
        )

    try:
        candidates = provider.analyze(request)
    except ModelUnavailableError as exc:
        return AnalyzeResponse(
            requestId=request.requestId,
            status="MODEL_UNAVAILABLE",
            provider=provider.name,
            modelVersion=provider.model_version,
            mock=provider.mock,
            failureReason=str(exc),
            candidates=[],
        )
    except Exception as exc:  # 明确失败，不做任何“猜测式”候选
        return AnalyzeResponse(
            requestId=request.requestId,
            status="FAILED",
            provider=provider.name,
            modelVersion=provider.model_version,
            mock=provider.mock,
            failureReason=f"识别过程异常: {exc}",
            candidates=[],
        )

    return AnalyzeResponse(
        requestId=request.requestId,
        status="OK",
        provider=provider.name,
        modelVersion=provider.model_version,
        mock=provider.mock,
        failureReason=None,
        candidates=candidates,
    )
