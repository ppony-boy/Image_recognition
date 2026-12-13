"""BGE-M3 文本 embedding（OpenAI 兼容 /v1/embeddings）。

重要：BGE-M3 是**纯文本** embedding，不能编码图片。
- 文本召回（名称 + SKU + 属性 + 分类）用它成本低、中文效果好；
- 图片召回需要视觉 embedding（BGE-VL / Chinese-CLIP / SigLIP），本项目尚未接入，
  因此真实模式下 `reasons` 会明确标注“图片向量未启用”。
"""
from __future__ import annotations

from typing import Optional

import httpx

from app.config import Settings
from app.providers.base import ModelUnavailableError


class BgeM3EmbeddingProvider:
    def __init__(self, settings: Settings, client: Optional[httpx.Client] = None) -> None:
        if not settings.bge_base_url:
            raise ModelUnavailableError(
                "BGE-M3 未配置：请设置 BGE_M3_BASE_URL（提供 OpenAI 兼容 /v1/embeddings 的服务）"
            )
        self.settings = settings
        self.model = settings.bge_model
        self.dim = settings.bge_dim
        self.client = client or httpx.Client(
            base_url=settings.bge_base_url.rstrip("/"),
            timeout=settings.request_timeout_seconds,
        )

    def embed_texts(self, texts: list[str]) -> list[list[float]]:
        try:
            response = self.client.post("/v1/embeddings", json={"model": self.model, "input": texts})
            response.raise_for_status()
            payload = response.json()
        except Exception as exc:
            raise ModelUnavailableError(f"BGE-M3 embedding 调用失败: {exc}") from exc

        data = payload.get("data")
        if not isinstance(data, list) or not data:
            raise ModelUnavailableError("BGE-M3 响应缺少 data 字段")
        ordered = sorted(data, key=lambda item: item.get("index", 0))
        vectors = [item.get("embedding") for item in ordered]
        for vector in vectors:
            if not isinstance(vector, list) or len(vector) != self.dim:
                raise ModelUnavailableError(
                    f"BGE-M3 向量维度异常：期望 {self.dim}，实际 {len(vector) if isinstance(vector, list) else 'N/A'}"
                )
        return vectors

    def embed_image(self, image_url: Optional[str]) -> list[float]:
        raise ModelUnavailableError("BGE-M3 仅支持文本，图片向量需接入视觉 embedding（BGE-VL / Chinese-CLIP）")
