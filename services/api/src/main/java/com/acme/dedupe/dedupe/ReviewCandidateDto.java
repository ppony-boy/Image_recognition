package com.acme.dedupe.dedupe;

import com.acme.dedupe.product.ProductSummary;

import java.time.LocalDateTime;
import java.util.List;

public record ReviewCandidateDto(
        Long id,
        Long batchId,
        String batchNo,
        ProductSummary source,
        ProductSummary candidate,
        Double similarity,
        Double confidence,
        String suggestedDecision,
        String status,
        List<String> reasonCodes,
        String reasonDetail,
        String provider,
        String modelVersion,
        boolean mock,
        String failureReason,
        String reviewedBy,
        LocalDateTime reviewedAt,
        String reviewNote,
        Long mergeRecordId,
        LocalDateTime createdAt) {
}
