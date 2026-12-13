package com.acme.dedupe.dedupe;

import java.time.LocalDateTime;

public record DedupeBatchDto(
        Long id,
        String batchNo,
        String status,
        String triggerType,
        Long retryOfBatchId,
        LocalDateTime startCheckpointUpdatedAt,
        Long startCheckpointProductId,
        LocalDateTime checkpointUpdatedAt,
        Long checkpointProductId,
        int scannedCount,
        int totalProducts,
        int progressPercent,
        int candidateCount,
        int autoMergedCount,
        int manualReviewCount,
        int failedCount,
        String modelVersion,
        String errorMessage,
        String triggeredBy,
        LocalDateTime createdAt,
        LocalDateTime startedAt,
        LocalDateTime finishedAt) {

    /**
     * 扫描进度百分比：已完成/失败/中止时视为 100%，运行中按 已扫描 / 总数 计算。
     */
    private static int progressPercent(DedupeBatch batch) {
        if (batch.getStatus() != null && batch.getStatus() != BatchStatus.RUNNING
                && batch.getStatus() != BatchStatus.PENDING) {
            return 100;
        }
        int total = batch.getTotalProducts();
        if (total <= 0) {
            return 0;
        }
        return Math.min(100, (int) Math.floor(batch.getScannedCount() * 100.0 / total));
    }

    public static DedupeBatchDto from(DedupeBatch batch) {
        return new DedupeBatchDto(
                batch.getId(),
                batch.getBatchNo(),
                batch.getStatus().name(),
                batch.getTriggerType().name(),
                batch.getRetryOfBatchId(),
                batch.getStartCheckpointUpdatedAt(),
                batch.getStartCheckpointProductId(),
                batch.getCheckpointUpdatedAt(),
                batch.getCheckpointProductId(),
                batch.getScannedCount(),
                batch.getTotalProducts(),
                progressPercent(batch),
                batch.getCandidateCount(),
                batch.getAutoMergedCount(),
                batch.getManualReviewCount(),
                batch.getFailedCount(),
                batch.getModelVersion(),
                batch.getErrorMessage(),
                batch.getTriggeredBy(),
                batch.getCreatedAt(),
                batch.getStartedAt(),
                batch.getFinishedAt());
    }
}
