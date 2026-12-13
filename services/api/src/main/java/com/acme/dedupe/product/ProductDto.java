package com.acme.dedupe.product;

import java.time.LocalDateTime;
import java.util.List;

public record ProductDto(
        Long id,
        String name,
        String skuCode,
        String barcode,
        String category,
        java.util.Map<String, Object> attributes,
        String imageUrl,
        String status,
        Long canonicalProductId,
        LocalDateTime mergedAt,
        String createdBy,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<StockDto> stocks,
        int totalStock) {

    public record StockDto(Long id, String warehouseCode, int quantity, Long movedToProductId, LocalDateTime movedAt) {
    }
}
