package com.acme.dedupe.product;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * 用于审核页/合并记录页的精简商品视图。
 */
public record ProductSummary(
        Long id,
        String name,
        String skuCode,
        String barcode,
        String category,
        Map<String, Object> attributes,
        String imageUrl,
        int totalStock,
        LocalDateTime createdAt,
        String status,
        Long canonicalProductId) {
}
