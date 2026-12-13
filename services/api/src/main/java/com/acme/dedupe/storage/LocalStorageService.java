package com.acme.dedupe.storage;

import com.acme.dedupe.config.AppProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.UUID;

/**
 * 本地磁盘存储：本地开发/测试默认实现，无需 Docker 即可跑通图片上传与展示。
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "local", matchIfMissing = true)
public class LocalStorageService implements StorageService {

    private final AppProperties properties;
    private final Path root;

    public LocalStorageService(AppProperties properties) throws IOException {
        this.properties = properties;
        this.root = Paths.get(properties.getStorage().getLocalDir()).toAbsolutePath().normalize();
        Files.createDirectories(root);
        log.info("local storage dir = {}", root);
    }

    @Override
    public String store(byte[] data, String extension, String contentType) {
        String key = "products/" + UUID.randomUUID() + "." + extension;
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root)) {
            throw new IllegalArgumentException("非法的存储路径");
        }
        try {
            Files.createDirectories(target.getParent());
            Files.write(target, data);
        } catch (IOException e) {
            throw new IllegalStateException("保存图片失败", e);
        }
        return key;
    }

    @Override
    public String urlForKey(String key) {
        return trimTrailingSlash(properties.getStorage().getPublicBaseUrl()) + "/api/files/" + key;
    }

    @Override
    public Optional<Resource> load(String key) {
        Path target = root.resolve(key).normalize();
        if (!target.startsWith(root) || !Files.exists(target)) {
            return Optional.empty();
        }
        return Optional.of(new FileSystemResource(target));
    }

    @Override
    public String provider() {
        return "local";
    }

    private String trimTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }
}
