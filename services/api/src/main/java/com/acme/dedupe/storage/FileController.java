package com.acme.dedupe.storage;

import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * 图片访问端点。本地存储直接回源文件；MinIO 模式重定向到预签名 URL。
 * 说明：为保证前端 <img> 可直接加载，该端点不做鉴权（仅含商品主图，非敏感数据）。
 */
@RestController
public class FileController {

    private final StorageService storageService;

    public FileController(StorageService storageService) {
        this.storageService = storageService;
    }

    @GetMapping("/api/files/{*key}")
    public ResponseEntity<?> getFile(@PathVariable("key") String rawKey) {
        String key = rawKey.startsWith("/") ? rawKey.substring(1) : rawKey;
        if (key.isBlank()) {
            return ResponseEntity.notFound().build();
        }
        Optional<Resource> resource = storageService.load(key);
        if (resource.isPresent()) {
            return ResponseEntity.ok()
                    .contentType(mediaTypeFor(key))
                    .cacheControl(CacheControl.maxAge(1, TimeUnit.HOURS))
                    .body(resource.get());
        }
        if ("minio".equals(storageService.provider())) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .location(URI.create(storageService.urlForKey(key)))
                    .build();
        }
        return ResponseEntity.notFound().build();
    }

    private MediaType mediaTypeFor(String key) {
        String lower = key.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".png")) {
            return MediaType.IMAGE_PNG;
        }
        if (lower.endsWith(".webp")) {
            return MediaType.parseMediaType("image/webp");
        }
        return MediaType.IMAGE_JPEG;
    }
}
