"""对外接口契约。

字段命名与 Java 侧 VisionDtos 一一对应（camelCase），变更时两边需同步。
"""
from __future__ import annotations

from typing import Any, Literal, Optional

from pydantic import BaseModel, Field


class VisionProduct(BaseModel):
    productId: int
    name: str
    skuCode: Optional[str] = None
    barcode: Optional[str] = None
    category: Optional[str] = None
    attributes: dict[str, Any] = Field(default_factory=dict)
    imageUrl: Optional[str] = None


class Options(BaseModel):
    topK: int = Field(default=5, ge=1, le=20)


class AnalyzeRequest(BaseModel):
    requestId: Optional[str] = None
    product: VisionProduct
    catalog: list[VisionProduct] = Field(default_factory=list)
    options: Options = Field(default_factory=Options)


class AttributeComparison(BaseModel):
    name: str
    sourceValue: Optional[str] = None
    candidateValue: Optional[str] = None
    match: bool


class Candidate(BaseModel):
    candidateProductId: int
    similarity: float = Field(ge=0.0, le=1.0)
    confidence: float = Field(ge=0.0, le=1.0)
    suggestedDecision: Literal["SAME_SKU", "DIFFERENT", "UNCERTAIN"]
    suggestedCategory: Optional[str] = None
    attributeComparisons: list[AttributeComparison] = Field(default_factory=list)
    reasons: list[str] = Field(default_factory=list)
    mock: bool = False


class AnalyzeResponse(BaseModel):
    requestId: Optional[str] = None
    status: Literal["OK", "MODEL_UNAVAILABLE", "FAILED"]
    provider: str
    modelVersion: str
    mock: bool
    failureReason: Optional[str] = None
    candidates: list[Candidate] = Field(default_factory=list)


class HealthResponse(BaseModel):
    status: str
    provider: str
    modelVersion: str
    mock: bool
    milvusEnabled: bool
    embeddingEnabled: bool = False
    embeddingModel: Optional[str] = None


class EmbedRequest(BaseModel):
    imageUrl: str


class EmbedResponse(BaseModel):
    dimension: int
    vector: list[float]


class VectorSyncItem(BaseModel):
    productId: int
    imageUrl: Optional[str] = None


class VectorSyncRequest(BaseModel):
    items: list[VectorSyncItem] = Field(default_factory=list)


class VectorSyncResponse(BaseModel):
    indexed: int
    skipped: int


class VectorSearchRequest(BaseModel):
    imageUrl: str
    topK: int = Field(default=5, ge=1, le=50)


class VectorHit(BaseModel):
    productId: int
    score: float


class VectorSearchResponse(BaseModel):
    items: list[VectorHit] = Field(default_factory=list)
