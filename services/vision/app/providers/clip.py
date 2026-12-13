"""Chinese-CLIP 视觉 embedding（本地 CPU 推理）。

用途：把商品主图编码为归一化向量，供 Milvus 做以图搜图的候选召回。
注意：embedding 只表达“外观相似”，不能单独决定合并，最终仍由 VLM + Java 业务校验判定。
"""
from __future__ import annotations

import io
from typing import Any, Optional

from app.config import Settings
from app.providers.base import ModelUnavailableError


class ChineseClipEmbedder:
    def __init__(self, settings: Settings) -> None:
        self.model_name = settings.embedding_model
        self._torch: Any = None
        self._processor: Any = None
        self._model: Any = None

    def _ensure_loaded(self) -> None:
        if self._model is not None:
            return
        try:
            import torch
            from transformers import ChineseCLIPModel, ChineseCLIPProcessor
        except ImportError as exc:  # pragma: no cover - 取决于运行环境
            raise ModelUnavailableError(
                "视觉 embedding 依赖未安装（torch/transformers），请安装 requirements-embedding.txt"
            ) from exc
        try:
            self._processor = ChineseCLIPProcessor.from_pretrained(self.model_name)
            self._model = ChineseCLIPModel.from_pretrained(self.model_name).eval()
        except Exception as exc:  # pragma: no cover - 取决于模型是否可下载
            raise ModelUnavailableError(f"加载 Chinese-CLIP 模型失败: {exc}") from exc
        self._torch = torch

    def embed_images(self, images: list[bytes]) -> list[list[float]]:
        if not images:
            return []
        self._ensure_loaded()
        try:
            from PIL import Image
        except ImportError as exc:  # pragma: no cover
            raise ModelUnavailableError("缺少 pillow，无法解码图片") from exc

        pil_images = []
        for raw in images:
            try:
                pil_images.append(Image.open(io.BytesIO(raw)).convert("RGB"))
            except Exception as exc:
                raise ModelUnavailableError(f"图片解码失败: {exc}") from exc

        try:
            inputs = self._processor(images=pil_images, return_tensors="pt")
            with self._torch.no_grad():
                outputs = self._model.get_image_features(**inputs)
            # transformers 5.x 返回 BaseModelOutputWithPooling（pooler_output 已是投影后的图像特征），
            # 旧版本直接返回 Tensor，这里兼容两种形态。
            features = getattr(outputs, "pooler_output", None)
            if features is None:
                features = outputs
            features = features / features.norm(p=2, dim=-1, keepdim=True)
        except Exception as exc:  # pragma: no cover
            raise ModelUnavailableError(f"Chinese-CLIP 推理失败: {exc}") from exc
        return features.tolist()

    def embed_image(self, image: bytes) -> list[float]:
        vectors = self.embed_images([image])
        return vectors[0] if vectors else []


def try_build_embedder(settings: Settings) -> Optional[ChineseClipEmbedder]:
    if not settings.embedding_enabled:
        return None
    return ChineseClipEmbedder(settings)
