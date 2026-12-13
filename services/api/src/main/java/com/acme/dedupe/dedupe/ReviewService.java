package com.acme.dedupe.dedupe;

import com.acme.dedupe.common.ApiException;
import com.acme.dedupe.common.PageResponse;
import com.acme.dedupe.common.audit.AuditService;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductService;
import com.acme.dedupe.product.ProductSummary;
import com.acme.dedupe.security.CurrentUser;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class ReviewService {

    private final DedupeCandidateRepository candidateRepository;
    private final DedupeBatchRepository batchRepository;
    private final ProductRepository productRepository;
    private final ProductService productService;
    private final MergeService mergeService;
    private final AuditService auditService;

    public PageResponse<ReviewCandidateDto> list(String status, int page, int size) {
        int pageIndex = Math.max(0, page - 1);
        int pageSize = Math.min(Math.max(size, 1), 100);
        Pageable pageable = PageRequest.of(pageIndex, pageSize);
        Page<DedupeCandidate> result;
        if (!StringUtils.hasText(status) || "PENDING_REVIEW".equalsIgnoreCase(status)) {
            result = candidateRepository.findByStatusOrderByCreatedAtDesc(CandidateStatus.MANUAL_REVIEW, pageable);
        } else if ("ALL".equalsIgnoreCase(status)) {
            result = candidateRepository.findAllByOrderByCreatedAtDesc(pageable);
        } else {
            CandidateStatus parsed;
            try {
                parsed = CandidateStatus.valueOf(status.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw ApiException.badRequest("INVALID_STATUS", "未知的候选状态: " + status);
            }
            result = candidateRepository.findByStatusOrderByCreatedAtDesc(parsed, pageable);
        }
        return PageResponse.of(result.map(this::toDto), page);
    }

    @Transactional
    public ReviewCandidateDto decide(Long candidateId, String decision, String note) {
        DedupeCandidate candidate = candidateRepository.findById(candidateId)
                .orElseThrow(() -> ApiException.notFound("CANDIDATE_NOT_FOUND", "候选记录不存在: " + candidateId));
        if (candidate.getStatus() != CandidateStatus.MANUAL_REVIEW && candidate.getStatus() != CandidateStatus.FAILED) {
            throw ApiException.conflict("CANDIDATE_NOT_PENDING", "该候选已处理，请刷新列表");
        }
        String normalized = decision == null ? "" : decision.trim().toUpperCase(Locale.ROOT);
        String actor = CurrentUser.actorLabel();

        switch (normalized) {
            case "SAME_SKU" -> {
                if (candidate.getCandidateProductId() == null) {
                    throw ApiException.badRequest("CANDIDATE_MISSING",
                            "该记录没有识别到候选商品（识别服务失败），无法执行合并");
                }
                MergeOutcome outcome = mergeService.merge(new MergeCommand(
                        candidate.getSourceProductId(),
                        candidate.getCandidateProductId(),
                        candidate.getId(),
                        candidate.getBatchId(),
                        MergeTrigger.MANUAL_REVIEW,
                        actor,
                        candidate.getProvider(),
                        candidate.getModelVersion(),
                        candidate.isMock(),
                        note));
                candidate.setStatus(CandidateStatus.MANUALLY_MERGED);
                candidate.setMergeRecordId(outcome.record().getId());
                auditService.record(actor, "REVIEW_MERGE_CONFIRMED", "dedupe_candidate", candidate.getId(),
                        Map.of("masterProductId", outcome.record().getMasterProductId(),
                                "mergedProductId", outcome.record().getMergedProductId(),
                                "idempotentReplay", outcome.idempotentReplay()), candidate.getBatchId());
            }
            case "DIFFERENT" -> {
                candidate.setStatus(CandidateStatus.REJECTED);
                auditService.record(actor, "REVIEW_MARKED_DIFFERENT", "dedupe_candidate", candidate.getId(),
                        Map.of("note", note == null ? "" : note), candidate.getBatchId());
            }
            case "SKIP" -> {
                candidate.setStatus(CandidateStatus.SKIPPED);
                auditService.record(actor, "REVIEW_SKIPPED", "dedupe_candidate", candidate.getId(),
                        Map.of("note", note == null ? "" : note), candidate.getBatchId());
            }
            default -> throw ApiException.badRequest("INVALID_DECISION", "decision 仅支持 SAME_SKU / DIFFERENT / SKIP");
        }

        candidate.setReviewedBy(actor);
        candidate.setReviewedAt(LocalDateTime.now());
        candidate.setReviewNote(note);
        DedupeCandidate saved = candidateRepository.save(candidate);
        return toDto(saved);
    }

    public ReviewCandidateDto toDto(DedupeCandidate candidate) {
        String batchNo = null;
        if (candidate.getBatchId() != null) {
            batchNo = batchRepository.findById(candidate.getBatchId())
                    .map(DedupeBatch::getBatchNo)
                    .orElse(null);
        }
        List<String> reasons = StringUtils.hasText(candidate.getReasonCodes())
                ? Arrays.asList(candidate.getReasonCodes().split(","))
                : List.of();
        return new ReviewCandidateDto(
                candidate.getId(),
                candidate.getBatchId(),
                batchNo,
                summaryOf(candidate.getSourceProductId()),
                candidate.getCandidateProductId() == null ? null : summaryOf(candidate.getCandidateProductId()),
                candidate.getSimilarity(),
                candidate.getConfidence(),
                candidate.getSuggestedDecision(),
                candidate.getStatus().name(),
                reasons,
                candidate.getReasonDetail(),
                candidate.getProvider(),
                candidate.getModelVersion(),
                candidate.isMock(),
                candidate.getFailureReason(),
                candidate.getReviewedBy(),
                candidate.getReviewedAt(),
                candidate.getReviewNote(),
                candidate.getMergeRecordId(),
                candidate.getCreatedAt());
    }

    private ProductSummary summaryOf(Long productId) {
        return productRepository.findById(productId).map(productService::toSummary).orElse(null);
    }
}
