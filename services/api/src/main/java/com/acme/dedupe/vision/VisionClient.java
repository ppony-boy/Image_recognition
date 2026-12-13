package com.acme.dedupe.vision;

import com.acme.dedupe.config.AppProperties;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.storage.StorageService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.client.HttpStatusCodeException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 调用 Python 识别服务。只负责取回结构化候选，不参与任何合并决策与写库操作。
 */
@Slf4j
@Component
public class VisionClient {

    private final AppProperties properties;
    private final StorageService storageService;
    private final ObjectMapper objectMapper;
    private final RestClient restClient;
    private final RestClient vectorClient;

    public VisionClient(AppProperties properties,
                        StorageService storageService,
                        ObjectMapper objectMapper) {
        this.properties = properties;
        this.storageService = storageService;
        this.objectMapper = objectMapper;
        SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
        factory.setConnectTimeout(properties.getVision().getTimeoutMs());
        factory.setReadTimeout(properties.getVision().getTimeoutMs());
        this.restClient = RestClient.builder()
                .baseUrl(properties.getVision().getBaseUrl())
                .requestFactory(factory)
                .build();
        // 向量索引需要为整批商品图片编码，耗时明显长于单次识别，单独放宽读超时
        SimpleClientHttpRequestFactory vectorFactory = new SimpleClientHttpRequestFactory();
        vectorFactory.setConnectTimeout(properties.getVision().getTimeoutMs());
        vectorFactory.setReadTimeout(300_000);
        this.vectorClient = RestClient.builder()
                .baseUrl(properties.getVision().getBaseUrl())
                .requestFactory(vectorFactory)
                .build();
    }

    public VisionDtos.AnalyzeResponse analyze(Product product, List<Product> catalog) {
        if (!StringUtils.hasText(properties.getVision().getBaseUrl())) {
            throw new VisionException("VISION_NOT_CONFIGURED", "未配置识别服务地址");
        }
        VisionDtos.AnalyzeRequest request = new VisionDtos.AnalyzeRequest(
                UUID.randomUUID().toString(),
                toVisionProduct(product),
                catalog.stream().map(this::toVisionProduct).toList(),
                new VisionDtos.Options(properties.getVision().getTopK()));

        try {
            ResponseEntity<VisionDtos.AnalyzeResponse> response = restClient.post()
                    .uri("/api/v1/analyze")
                    .body(request)
                    .retrieve()
                    .toEntity(VisionDtos.AnalyzeResponse.class);
            return VisionResponseValidator.validate(response.getBody());
        } catch (HttpStatusCodeException e) {
            throw new VisionException("VISION_HTTP_" + e.getStatusCode().value(),
                    "识别服务返回错误状态: " + e.getStatusCode().value(), e);
        } catch (ResourceAccessException e) {
            throw new VisionException("VISION_UNAVAILABLE", "识别服务连接失败或超时: " + e.getMessage(), e);
        } catch (RestClientException e) {
            String message = e.getMessage() == null ? "" : e.getMessage();
            if (message.contains("timed out") || message.contains("timeout") || message.contains("closed")) {
                // 真实模型（如 GLM-4V）耗时可能超过默认超时，按“识别不可用”处理并转人工
                throw new VisionException("VISION_TIMEOUT", "识别服务响应超时: " + message, e);
            }
            throw new VisionException("VISION_RESPONSE_INVALID", "识别服务响应无法解析: " + message, e);
        }
    }

    /**
     * 视觉向量召回：用当前商品主图在 Milvus 中找外观相近的商品。
     * 失败时返回空列表，退化为原有条码/名称召回，不影响批次执行。
     */
    public List<VisionDtos.VectorHit> searchSimilar(Product product, int topK) {
        String imageUrl = imageUrl(product);
        if (!StringUtils.hasText(imageUrl)) {
            return List.of();
        }
        try {
            ResponseEntity<VisionDtos.VectorSearchResponse> response = vectorClient.post()
                    .uri("/api/v1/vectors/search")
                    .body(new VisionDtos.VectorSearchRequest(imageUrl, topK))
                    .retrieve()
                    .toEntity(VisionDtos.VectorSearchResponse.class);
            VisionDtos.VectorSearchResponse body = response.getBody();
            return body == null || body.items() == null ? List.of() : body.items();
        } catch (Exception e) {
            log.debug("vector recall skipped: {}", e.getMessage());
            return List.of();
        }
    }

    /** 批量写入商品图向量（演示数据重建后调用），失败不影响主流程。 */
    public void indexProducts(List<Product> products) {
        List<VisionDtos.VectorSyncItem> items = products.stream()
                .map(product -> new VisionDtos.VectorSyncItem(product.getId(), imageUrl(product)))
                .filter(item -> StringUtils.hasText(item.imageUrl()))
                .toList();
        if (items.isEmpty()) {
            return;
        }
        try {
            vectorClient.post()
                    .uri("/api/v1/vectors/sync")
                    .body(new VisionDtos.VectorSyncRequest(items))
                    .retrieve()
                    .toBodilessEntity();
            log.info("indexed {} product images into vector store", items.size());
        } catch (Exception e) {
            log.warn("vector index sync skipped: {}", e.getMessage());
        }
    }

    private String imageUrl(Product product) {
        if (!StringUtils.hasText(product.getImageObjectKey())) {
            return null;
        }
        return storageService.urlForKey(product.getImageObjectKey());
    }

    private VisionDtos.VisionProduct toVisionProduct(Product product) {
        Map<String, Object> attributes = readAttributes(product.getAttributesJson());
        String imageUrl = null;
        if (StringUtils.hasText(product.getImageObjectKey())) {
            imageUrl = storageService.urlForKey(product.getImageObjectKey());
        }
        return new VisionDtos.VisionProduct(product.getId(), product.getName(), product.getSkuCode(),
                product.getBarcode(), product.getCategory(), attributes, imageUrl);
    }

    private Map<String, Object> readAttributes(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            log.debug("cannot parse product attributes for vision request", e);
            return Map.of();
        }
    }
}
