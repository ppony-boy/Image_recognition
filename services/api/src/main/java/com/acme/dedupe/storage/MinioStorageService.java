package com.acme.dedupe.storage;

import com.acme.dedupe.config.AppProperties;
import io.minio.BucketExistsArgs;
import io.minio.GetPresignedObjectUrlArgs;
import io.minio.MakeBucketArgs;
import io.minio.MinioClient;
import io.minio.PutObjectArgs;
import io.minio.http.Method;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;

import java.io.ByteArrayInputStream;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

/**
 * MinIO 实现：上传原图到对象存储，读取走预签名 URL（不对外暴露桶权限）。
 */
@Slf4j
@Service
@ConditionalOnProperty(name = "app.storage.provider", havingValue = "minio")
public class MinioStorageService implements StorageService {

    private final AppProperties properties;
    private final MinioClient client;

    public MinioStorageService(AppProperties properties) {
        this.properties = properties;
        AppProperties.Storage.Minio minio = properties.getStorage().getMinio();
        this.client = MinioClient.builder()
                .endpoint(minio.getEndpoint())
                .credentials(minio.getAccessKey(), minio.getSecretKey())
                .build();
        ensureBucket();
    }

    private void ensureBucket() {
        String bucket = properties.getStorage().getMinio().getBucket();
        try {
            boolean exists = client.bucketExists(BucketExistsArgs.builder().bucket(bucket).build());
            if (!exists) {
                client.makeBucket(MakeBucketArgs.builder().bucket(bucket).build());
                log.info("created minio bucket {}", bucket);
            }
        } catch (Exception e) {
            // 启动时不阻塞：上传时会再次失败并返回明确错误
            log.warn("cannot verify minio bucket {}: {}", bucket, e.getMessage());
        }
    }

    @Override
    public String store(byte[] data, String extension, String contentType) {
        String key = "products/" + UUID.randomUUID() + "." + extension;
        try (ByteArrayInputStream in = new ByteArrayInputStream(data)) {
            client.putObject(PutObjectArgs.builder()
                    .bucket(properties.getStorage().getMinio().getBucket())
                    .object(key)
                    .stream(in, data.length, -1)
                    .contentType(contentType)
                    .build());
        } catch (Exception e) {
            throw new IllegalStateException("上传图片到 MinIO 失败: " + e.getMessage(), e);
        }
        return key;
    }

    @Override
    public String urlForKey(String key) {
        try {
            return client.getPresignedObjectUrl(GetPresignedObjectUrlArgs.builder()
                    .method(Method.GET)
                    .bucket(properties.getStorage().getMinio().getBucket())
                    .object(key)
                    .expiry(7, TimeUnit.DAYS)
                    .build());
        } catch (Exception e) {
            throw new IllegalStateException("生成图片预签名 URL 失败: " + e.getMessage(), e);
        }
    }

    @Override
    public Optional<Resource> load(String key) {
        return Optional.empty();
    }

    @Override
    public String provider() {
        return "minio";
    }
}
