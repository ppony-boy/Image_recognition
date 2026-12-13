package com.acme.dedupe.vision;

import java.util.List;
import java.util.Map;

/**
 * Python 识别服务的请求/响应契约（与 services/vision/app/schemas.py 保持一致）。
 * Java 侧只把识别结果当作“候选建议”，最终是否合并由业务校验与事务服务决定。
 */
public final class VisionDtos {

    private VisionDtos() {
    }

    public record AnalyzeRequest(String requestId,
                                 VisionProduct product,
                                 List<VisionProduct> catalog,
                                 Options options) {
    }

    public record VisionProduct(Long productId,
                                String name,
                                String skuCode,
                                String barcode,
                                String category,
                                Map<String, Object> attributes,
                                String imageUrl) {
    }

    public record Options(int topK) {
    }

    public record AnalyzeResponse(String requestId,
                                  String status,
                                  String provider,
                                  String modelVersion,
                                  boolean mock,
                                  String failureReason,
                                  List<VisionCandidate> candidates) {
    }

    public record VisionCandidate(Long candidateProductId,
                                  Double similarity,
                                  Double confidence,
                                  String suggestedDecision,
                                  String suggestedCategory,
                                  List<AttributeComparison> attributeComparisons,
                                  List<String> reasons,
                                  boolean mock) {
    }

    public record AttributeComparison(String name, String sourceValue, String candidateValue, boolean match) {
    }

    public record VectorSyncItem(Long productId, String imageUrl) {
    }

    public record VectorSyncRequest(List<VectorSyncItem> items) {
    }

    public record VectorSyncResponse(Integer indexed, Integer skipped) {
    }

    public record VectorSearchRequest(String imageUrl, int topK) {
    }

    public record VectorHit(Long productId, Double score) {
    }

    public record VectorSearchResponse(List<VectorHit> items) {
    }
}
