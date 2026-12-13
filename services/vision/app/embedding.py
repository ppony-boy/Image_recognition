"""视觉 embedding 服务：图片下载、编码、向量索引写入与检索。"""
from __future__ import annotations

from typing import Optional

import httpx

from app.config import Settings
from app.providers.base import ModelUnavailableError
from app.providers.vector_index import get_embedder, get_vector_index


def fetch_image(url: Optional[str], settings: Settings) -> bytes:
    if not url:
        raise ModelUnavailableError("缺少图片地址，无法计算向量")
    try:
        response = httpx.get(url, timeout=settings.request_timeout_seconds, follow_redirects=True)
        response.raise_for_status()
    except Exception as exc:
        raise ModelUnavailableError(f"下载商品图片失败: {exc}") from exc
    if not response.content:
        raise ModelUnavailableError("商品图片为空")
    return response.content


def embed_image_url(settings: Settings, image_url: str) -> list[float]:
    return get_embedder(settings).embed_image(fetch_image(image_url, settings))


def sync_vectors(settings: Settings, items: list[tuple[int, Optional[str]]], batch_size: int = 8) -> dict:
    """批量写入商品图向量：单条失败只跳过该条，不影响整批。"""
    index = get_vector_index(settings)
    embedder = get_embedder(settings)
    indexed = 0
    skipped = 0
    buffer_ids: list[int] = []
    buffer_images: list[bytes] = []

    def flush() -> None:
        nonlocal indexed
        if not buffer_ids:
            return
        vectors = embedder.embed_images(buffer_images)
        index.upsert(buffer_ids, vectors)
        indexed += len(buffer_ids)
        buffer_ids.clear()
        buffer_images.clear()

    for product_id, image_url in items:
        try:
            buffer_images.append(fetch_image(image_url, settings))
            buffer_ids.append(product_id)
        except ModelUnavailableError:
            skipped += 1
            continue
        if len(buffer_ids) >= batch_size:
            flush()
    flush()
    return {"indexed": indexed, "skipped": skipped}


def search_similar(settings: Settings, image_url: str, top_k: int) -> list[tuple[int, float]]:
    vector = embed_image_url(settings, image_url)
    return get_vector_index(settings).search(vector, top_k)
