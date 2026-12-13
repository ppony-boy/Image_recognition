package com.acme.dedupe.storage;

import org.springframework.core.io.Resource;

import java.util.Optional;

public interface StorageService {

    /**
     * 保存图片并返回对象 key（形如 products/xxx.png）。
     */
    String store(byte[] data, String extension, String contentType);

    /**
     * 对外可访问的图片 URL（MinIO 走预签名，本地走 /api/files）。
     */
    String urlForKey(String key);

    /**
     * 本地实现可直接读取字节；对象存储实现返回空（使用预签名 URL 重定向）。
     */
    Optional<Resource> load(String key);

    String provider();
}
