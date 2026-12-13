"""FastAPI 入口：健康检查 + 图片分析 + 视觉向量（Chinese-CLIP / Milvus）。

本服务只做识别与候选建议：
- 不连接商品主数据表，不执行合并，不做库存变更；
- 模型不可用时返回 503 + MODEL_UNAVAILABLE，Java 侧据此转人工审核。
"""
from __future__ import annotations

from fastapi import FastAPI
from fastapi.encoders import jsonable_encoder
from fastapi.responses import JSONResponse

from app.config import Settings
from app.embedding import embed_image_url, search_similar, sync_vectors
from app.providers.base import ModelUnavailableError
from app.schemas import (
    AnalyzeRequest,
    AnalyzeResponse,
    EmbedRequest,
    EmbedResponse,
    HealthResponse,
    VectorHit,
    VectorSearchRequest,
    VectorSearchResponse,
    VectorSyncRequest,
    VectorSyncResponse,
)
from app.service import analyze

settings = Settings.from_env()

app = FastAPI(
    title="Product Vision Service",
    version="0.2.0",
    description="重复商品识别服务：GLM-4V-Flash 精判 + Chinese-CLIP 图片向量召回（Milvus Lite）",
)


def _unavailable(exc: ModelUnavailableError) -> JSONResponse:
    return JSONResponse(status_code=503, content={"status": "MODEL_UNAVAILABLE", "failureReason": str(exc)})


@app.get("/health", response_model=HealthResponse)
def health() -> HealthResponse:
    return HealthResponse(
        status="ok",
        provider=settings.provider,
        modelVersion=settings.effective_model_version,
        mock=settings.is_mock,
        milvusEnabled=settings.milvus_enabled,
        embeddingEnabled=settings.embedding_enabled,
        embeddingModel=settings.embedding_model if settings.embedding_enabled else None,
    )


@app.post("/api/v1/analyze", response_model=AnalyzeResponse)
def analyze_endpoint(payload: AnalyzeRequest):
    result = analyze(payload, settings)
    if result.status != "OK":
        return JSONResponse(status_code=503, content=jsonable_encoder(result))
    return result


@app.post("/api/v1/embed", response_model=EmbedResponse)
def embed_endpoint(payload: EmbedRequest):
    try:
        vector = embed_image_url(settings, payload.imageUrl)
    except ModelUnavailableError as exc:
        return _unavailable(exc)
    return EmbedResponse(dimension=len(vector), vector=vector)


@app.post("/api/v1/vectors/sync", response_model=VectorSyncResponse)
def sync_endpoint(payload: VectorSyncRequest):
    try:
        result = sync_vectors(settings, [(item.productId, item.imageUrl) for item in payload.items])
    except ModelUnavailableError as exc:
        return _unavailable(exc)
    return VectorSyncResponse(indexed=result["indexed"], skipped=result["skipped"])


@app.post("/api/v1/vectors/search", response_model=VectorSearchResponse)
def search_endpoint(payload: VectorSearchRequest):
    try:
        hits = search_similar(settings, payload.imageUrl, payload.topK)
    except ModelUnavailableError as exc:
        return _unavailable(exc)
    return VectorSearchResponse(items=[VectorHit(productId=pid, score=score) for pid, score in hits])
