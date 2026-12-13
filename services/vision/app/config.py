"""配置读取：仅使用环境变量，缺省值面向本地开发。

真实模型接入时通过 VISION_PROVIDER=real 并配置 VLM_API_BASE / VLM_API_KEY；
缺少配置时必须安全降级为人工审核（见 service.analyze）。
"""
from __future__ import annotations

import os
from dataclasses import dataclass


def _bool(name: str, default: bool = False) -> bool:
    raw = os.getenv(name)
    if raw is None:
        return default
    return raw.strip().lower() in {"1", "true", "yes", "y", "on"}


def _milvus_uri() -> str:
    """读取 Milvus 地址。

    pymilvus 在 import 阶段会读取同名环境变量 MILVUS_URI 并强制按 http(s) 解析，
    因此本地文件型 URI（Milvus Lite，如 /opt/dedupe/data/milvus.db）必须用
    VISION_MILVUS_URI 传入；仅当 MILVUS_URI 是网络地址时才作为兜底。
    """
    explicit = os.getenv("VISION_MILVUS_URI", "").strip()
    if explicit:
        return explicit
    legacy = os.getenv("MILVUS_URI", "").strip()
    if legacy.lower().startswith(("http://", "https://", "tcp://", "unix:")):
        return legacy
    return "http://localhost:19530"


@dataclass(frozen=True)
class Settings:
    provider: str = "mock"
    model_version: str = "mock-v1"
    force_failure: bool = False
    milvus_enabled: bool = False
    milvus_uri: str = "http://localhost:19530"
    milvus_collection: str = "product_image_embeddings"
    vlm_api_base: str = ""
    vlm_api_key: str = ""
    vlm_model: str = ""
    embedding_provider: str = "bge-m3"
    bge_base_url: str = ""
    bge_model: str = "bge-m3"
    bge_dim: int = 1024
    embedding_enabled: bool = False
    embedding_model: str = "OFA-Sys/chinese-clip-vit-base-patch16"
    embedding_dim: int = 512
    request_timeout_seconds: float = 5.0
    glm_api_key: str = ""
    glm_base_url: str = "https://open.bigmodel.cn/api/paas/v4"
    glm_model: str = "glm-4v-flash"
    glm_timeout_seconds: float = 30.0

    @staticmethod
    def from_env() -> "Settings":
        return Settings(
            provider=os.getenv("VISION_PROVIDER", "mock").strip().lower() or "mock",
            model_version=os.getenv("VISION_MODEL_VERSION", "mock-v1"),
            force_failure=_bool("VISION_FORCE_FAILURE", False),
            milvus_enabled=_bool("MILVUS_ENABLED", False),
            milvus_uri=_milvus_uri(),
            milvus_collection=os.getenv("MILVUS_COLLECTION", "product_image_embeddings"),
            vlm_api_base=os.getenv("VLM_API_BASE", ""),
            vlm_api_key=os.getenv("VLM_API_KEY", ""),
            vlm_model=os.getenv("VLM_MODEL", ""),
            embedding_provider=os.getenv("VISION_EMBEDDING_PROVIDER", "bge-m3").strip().lower(),
            bge_base_url=os.getenv("BGE_M3_BASE_URL", ""),
            bge_model=os.getenv("BGE_M3_MODEL", "bge-m3"),
            bge_dim=int(os.getenv("BGE_M3_DIM", "1024")),
            embedding_enabled=_bool("EMBEDDING_ENABLED", False),
            embedding_model=os.getenv("EMBEDDING_MODEL", "OFA-Sys/chinese-clip-vit-base-patch16").strip(),
            embedding_dim=int(os.getenv("EMBEDDING_DIM", "512")),
            request_timeout_seconds=float(os.getenv("VISION_REQUEST_TIMEOUT_SECONDS", "15")),
            glm_api_key=os.getenv("GLM_API_KEY", "").strip(),
            glm_base_url=os.getenv("GLM_BASE_URL", "https://open.bigmodel.cn/api/paas/v4").rstrip("/"),
            glm_model=os.getenv("GLM_MODEL", "glm-4v-flash").strip() or "glm-4v-flash",
            glm_timeout_seconds=float(os.getenv("GLM_TIMEOUT_SECONDS", "30")),
        )

    @property
    def is_mock(self) -> bool:
        return self.provider == "mock"

    @property
    def effective_model_version(self) -> str:
        """健康检查/审计展示用的实际模型版本。"""
        if self.provider == "glm":
            return self.glm_model
        return self.model_version
