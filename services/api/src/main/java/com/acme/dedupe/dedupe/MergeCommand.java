package com.acme.dedupe.dedupe;

public record MergeCommand(
        Long firstProductId,
        Long secondProductId,
        Long candidateId,
        Long batchId,
        MergeTrigger trigger,
        String actor,
        String provider,
        String modelVersion,
        boolean mock,
        String note) {
}
