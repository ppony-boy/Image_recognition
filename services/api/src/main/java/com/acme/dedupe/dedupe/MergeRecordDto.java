package com.acme.dedupe.dedupe;

import com.acme.dedupe.product.ProductSummary;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public record MergeRecordDto(
        Long id,
        Long masterProductId,
        ProductSummary master,
        Long mergedProductId,
        ProductSummary merged,
        Long batchId,
        Long candidateId,
        String triggerSource,
        List<Map<String, Object>> stockSummary,
        int totalStockMoved,
        String provider,
        String modelVersion,
        boolean mock,
        String operator,
        String note,
        LocalDateTime createdAt) {
}
