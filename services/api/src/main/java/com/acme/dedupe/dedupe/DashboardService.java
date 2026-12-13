package com.acme.dedupe.dedupe;

import com.acme.dedupe.config.AppProperties;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class DashboardService {

    private final DedupeCandidateRepository candidateRepository;
    private final DedupeBatchRepository batchRepository;
    private final MergeRecordRepository mergeRecordRepository;
    private final ProductRepository productRepository;
    private final AppProperties properties;

    public DashboardSummary summary() {
        long pendingReview = candidateRepository.countByStatus(CandidateStatus.MANUAL_REVIEW)
                + candidateRepository.countByStatus(CandidateStatus.FAILED);
        DedupeBatchDto lastBatch = batchRepository.findFirstByOrderByCreatedAtDesc()
                .map(DedupeBatchDto::from)
                .orElse(null);
        return new DashboardSummary(
                pendingReview,
                lastBatch,
                mergeRecordRepository.count(),
                candidateRepository.countByStatusIn(java.util.List.of(CandidateStatus.FAILED)),
                productRepository.countByStatus(ProductStatus.ACTIVE),
                productRepository.countByStatus(ProductStatus.MERGED),
                properties.getMerge().getConfidenceThreshold());
    }

    public record DashboardSummary(long pendingReview,
                                   DedupeBatchDto lastBatch,
                                   long totalMerged,
                                   long totalFailed,
                                   long activeProducts,
                                   long mergedProducts,
                                   double confidenceThreshold) {
    }
}
