package com.acme.dedupe.dedupe;

import com.acme.dedupe.common.audit.AuditService;
import com.acme.dedupe.config.AppProperties;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductStatus;
import com.acme.dedupe.vision.VisionClient;
import com.acme.dedupe.vision.VisionDtos;
import com.acme.dedupe.vision.VisionException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 批次执行器：增量扫描商品 → 调用识别服务 → Java 校验 → 自动合并 / 转人工审核。
 *
 * 失败语义：
 * - 识别服务异常（超时、不可用、模型未配置、响应非法）：该商品计入 failedCount 并生成人工处理记录，绝不自动合并。
 * - 单个商品异常不会中断整批，检查点在每个商品处理后持久化，便于重试。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class BatchRunner {

    /**
     * 下发给识别服务的候选集上限。本地未接入 Milvus 时以数据库快照代替向量召回，
     * 需要覆盖全部目录（当前演示约 100 条）；真实部署应改为 Milvus topK 召回 + 该上限兜底。
     */
    private static final int CATALOG_LIMIT = 500;
    private static final int VECTOR_RECALL_TOP_K = 10;
    private static final String BATCH_ACTOR = "system:batch";

    private final DedupeBatchRepository batchRepository;
    private final DedupeCandidateRepository candidateRepository;
    private final ProductRepository productRepository;
    private final ScanCheckpointRepository checkpointRepository;
    private final VisionClient visionClient;
    private final MatchValidator matchValidator;
    private final MergeService mergeService;
    private final AuditService auditService;
    private final AppProperties properties;
    private final ObjectMapper objectMapper;

    @Async("dedupeTaskExecutor")
    public void runAsync(Long batchId) {
        execute(batchId);
    }

    public void execute(Long batchId) {
        DedupeBatch batch = batchRepository.findById(batchId).orElse(null);
        if (batch == null) {
            log.warn("batch {} not found, skip", batchId);
            return;
        }
        try {
            batch.setStatus(BatchStatus.RUNNING);
            batch.setStartedAt(LocalDateTime.now());
            batchRepository.save(batch);

            List<Product> products = loadProducts(batch);
            batch.setTotalProducts(products.size());
            batchRepository.save(batch);
            log.info("batch {} scanning {} products", batch.getBatchNo(), products.size());

            for (Product product : products) {
                try {
                    processProduct(batch, product);
                } catch (Exception e) {
                    log.error("batch {} failed to process product {}", batch.getBatchNo(), product.getId(), e);
                    batch.setFailedCount(batch.getFailedCount() + 1);
                    batch.setErrorMessage(truncate("商品 " + product.getId() + " 处理失败: " + e.getMessage(), 1000));
                }
                advanceCheckpoint(batch, product);
                batchRepository.save(batch);
            }
            updateCheckpoint(batch);
            finish(batch, null);
        } catch (Exception e) {
            log.error("batch {} aborted", batchId, e);
            finish(batch, e);
        }
    }

    private List<Product> loadProducts(DedupeBatch batch) {
        var limit = PageRequest.of(0, Math.max(1, properties.getBatch().getScanLimit()));
        if (batch.getCheckpointUpdatedAt() == null) {
            return productRepository.findFirstScan(limit);
        }
        return productRepository.findIncremental(batch.getCheckpointUpdatedAt(), batch.getCheckpointProductId(), limit);
    }

    /**
     * 游标只前进不后退：按 (updated_at, id) 取最大值，避免被“更新较早但时间戳较新”的商品拉回。
     */
    /**
     * 用图片向量补充候选：只追加尚未在规则召回列表中的活跃商品，且不超过目录上限。
     * 向量服务不可用时静默退化为规则召回。
     */
    private void augmentWithVectorCandidates(Product current, List<Product> catalog) {
        if (catalog.size() >= CATALOG_LIMIT) {
            return;
        }
        try {
            List<VisionDtos.VectorHit> hits = visionClient.searchSimilar(current, VECTOR_RECALL_TOP_K);
            for (VisionDtos.VectorHit hit : hits) {
                if (hit.productId() == null || catalog.size() >= CATALOG_LIMIT) {
                    continue;
                }
                if (catalog.stream().anyMatch(p -> p.getId().equals(hit.productId()))) {
                    continue;
                }
                productRepository.findById(hit.productId())
                        .filter(p -> p.getStatus() == ProductStatus.ACTIVE && !p.isMerged())
                        .ifPresent(catalog::add);
            }
        } catch (RuntimeException e) {
            log.debug("vector recall skipped for product {}: {}", current.getId(), e.getMessage());
        }
    }

    private void advanceCheckpoint(DedupeBatch batch, Product product) {
        LocalDateTime cursor = batch.getCheckpointUpdatedAt();
        Long lastId = batch.getCheckpointProductId();
        if (cursor == null || product.getUpdatedAt().isAfter(cursor)) {
            batch.setCheckpointUpdatedAt(product.getUpdatedAt());
            batch.setCheckpointProductId(product.getId());
        } else if (product.getUpdatedAt().isEqual(cursor) && (lastId == null || product.getId() > lastId)) {
            batch.setCheckpointProductId(product.getId());
        }
    }

    private void processProduct(DedupeBatch batch, Product product) {
        Product current = productRepository.findById(product.getId()).orElse(null);
        if (current == null || current.getStatus() != ProductStatus.ACTIVE || current.isMerged()) {
            return;
        }

        VisionDtos.AnalyzeResponse response;
        try {
            List<Product> catalog = new ArrayList<>(productRepository.findCatalog(current.getId(),
                    PageRequest.of(0, CATALOG_LIMIT)));
            // 视觉向量召回：补充条码/名称规则召回不到的“外观相似”候选
            augmentWithVectorCandidates(current, catalog);
            response = visionClient.analyze(current, catalog);
        } catch (VisionException e) {
            recordVisionFailure(batch, current, e);
            return;
        }

        batch.setModelVersion(response.modelVersion());
        batch.setScannedCount(batch.getScannedCount() + 1);

        // 若当前商品在本轮被合并进主商品，后续候选应直接与主商品比较，避免产生“重复合并失败”噪音
        Product source = current;
        double recallThreshold = properties.getMerge().getRecallThreshold();
        for (VisionDtos.VisionCandidate visionCandidate : response.candidates()) {
            if (visionCandidate.candidateProductId() == null
                    || Objects.equals(visionCandidate.candidateProductId(), source.getId())) {
                continue;
            }
            if (visionCandidate.similarity() == null || visionCandidate.similarity() < recallThreshold) {
                // 相似度低于召回下限：视为不相关，不落审核记录
                continue;
            }
            Product target = productRepository.findById(visionCandidate.candidateProductId()).orElse(null);
            if (target == null || target.getStatus() != ProductStatus.ACTIVE || target.isMerged()
                    || Objects.equals(target.getId(), source.getId())) {
                continue;
            }
            if (candidateRepository.existsByBatchIdAndSourceProductIdAndCandidateProductId(
                    batch.getId(), source.getId(), target.getId())) {
                continue;
            }
            // 同一商品对的双向候选只保留一条待审核记录，避免审核队列出现重复项
            List<CandidateStatus> openStatuses = List.of(CandidateStatus.MANUAL_REVIEW);
            if (candidateRepository.existsBySourceProductIdAndCandidateProductIdAndStatusIn(
                    source.getId(), target.getId(), openStatuses)
                    || candidateRepository.existsBySourceProductIdAndCandidateProductIdAndStatusIn(
                    target.getId(), source.getId(), openStatuses)) {
                continue;
            }
            batch.setCandidateCount(batch.getCandidateCount() + 1);

            ValidationResult validation = matchValidator.validate(source, target, visionCandidate);
            if (validation.autoMerge()) {
                try {
                    MergeOutcome outcome = mergeService.merge(new MergeCommand(
                            source.getId(), target.getId(), null, batch.getId(), MergeTrigger.AUTO_BATCH,
                            BATCH_ACTOR, response.provider(), response.modelVersion(), response.mock(), null));
                    List<String> autoReasons = new ArrayList<>(List.of("AUTO_MERGE_PASSED"));
                    autoReasons.addAll(validation.notes());
                    saveCandidate(batch, source, target, visionCandidate, response, CandidateStatus.AUTO_MERGED,
                            autoReasons, outcome.record().getId(), null);
                    batch.setAutoMergedCount(batch.getAutoMergedCount() + 1);
                    if (!outcome.idempotentReplay() && outcome.record().getMasterProductId().equals(target.getId())) {
                        source = productRepository.findById(target.getId()).orElse(source);
                    }
                } catch (RuntimeException e) {
                    log.warn("auto merge rejected for products {} and {}: {}", source.getId(), target.getId(),
                            e.getMessage());
                    saveCandidate(batch, source, target, visionCandidate, response, CandidateStatus.MANUAL_REVIEW,
                            List.of("MERGE_FAILED"), null, truncate(e.getMessage(), 500));
                    batch.setManualReviewCount(batch.getManualReviewCount() + 1);
                }
            } else {
                saveCandidate(batch, source, target, visionCandidate, response, CandidateStatus.MANUAL_REVIEW,
                        validation.reasons(), null, null);
                batch.setManualReviewCount(batch.getManualReviewCount() + 1);
            }
        }
        batchRepository.save(batch);
    }

    private void recordVisionFailure(DedupeBatch batch, Product product, VisionException exception) {
        if (candidateRepository.existsByBatchIdAndSourceProductIdAndCandidateProductIdIsNull(batch.getId(),
                product.getId())) {
            return;
        }
        DedupeCandidate candidate = new DedupeCandidate();
        candidate.setBatchId(batch.getId());
        candidate.setSourceProductId(product.getId());
        candidate.setStatus(CandidateStatus.FAILED);
        candidate.setReasonCodes("VISION_FAILURE");
        candidate.setReasonDetail(writeJson(Map.of(
                "code", exception.getCode(),
                "message", String.valueOf(exception.getMessage()))));
        candidate.setFailureReason(truncate(exception.getCode() + ": " + exception.getMessage(), 500));
        candidate.setMock(false);
        candidate.setCreatedAt(LocalDateTime.now());
        candidateRepository.save(candidate);

        batch.setFailedCount(batch.getFailedCount() + 1);
        auditService.record(BATCH_ACTOR, "VISION_FAILED", "product", product.getId(),
                Map.of("code", exception.getCode(), "message", String.valueOf(exception.getMessage())), batch.getId());
        log.warn("vision failed for product {} in batch {}: {}", product.getId(), batch.getBatchNo(),
                exception.getMessage());
    }

    private void saveCandidate(DedupeBatch batch, Product source, Product target,
                               VisionDtos.VisionCandidate visionCandidate,
                               VisionDtos.AnalyzeResponse response, CandidateStatus status,
                               List<String> reasons, Long mergeRecordId, String failureReason) {
        DedupeCandidate candidate = new DedupeCandidate();
        candidate.setBatchId(batch.getId());
        candidate.setSourceProductId(source.getId());
        candidate.setCandidateProductId(target.getId());
        candidate.setSimilarity(visionCandidate.similarity());
        candidate.setConfidence(visionCandidate.confidence());
        candidate.setSuggestedDecision(visionCandidate.suggestedDecision());
        candidate.setStatus(status);
        candidate.setReasonCodes(truncate(String.join(",", reasons), 500));
        candidate.setReasonDetail(writeJson(buildReasonDetail(reasons, visionCandidate)));
        candidate.setProvider(response.provider());
        candidate.setModelVersion(response.modelVersion());
        candidate.setMock(response.mock());
        candidate.setFailureReason(failureReason);
        candidate.setMergeRecordId(mergeRecordId);
        candidate.setCreatedAt(LocalDateTime.now());
        candidateRepository.save(candidate);
    }

    private Map<String, Object> buildReasonDetail(List<String> reasons, VisionDtos.VisionCandidate visionCandidate) {
        Map<String, Object> detail = new LinkedHashMap<>();
        detail.put("reasons", reasons == null ? List.of() : reasons);
        detail.put("suggestedCategory", visionCandidate.suggestedCategory());
        detail.put("attributeComparisons",
                visionCandidate.attributeComparisons() == null ? List.of() : visionCandidate.attributeComparisons());
        detail.put("modelReasons", visionCandidate.reasons() == null ? List.of() : visionCandidate.reasons());
        detail.put("similarity", visionCandidate.similarity());
        detail.put("confidence", visionCandidate.confidence());
        detail.put("highConfidenceThreshold", properties.getMerge().getConfidenceThreshold());
        return detail;
    }

    private void updateCheckpoint(DedupeBatch batch) {
        if (batch.getCheckpointProductId() == null) {
            return;
        }
        ScanCheckpoint checkpoint = checkpointRepository.findById(1L).orElseGet(() -> {
            ScanCheckpoint fresh = new ScanCheckpoint();
            fresh.setId(1L);
            return fresh;
        });
        checkpoint.setLastUpdatedAt(batch.getCheckpointUpdatedAt());
        checkpoint.setLastProductId(batch.getCheckpointProductId());
        checkpoint.setUpdatedBy("system:batch");
        checkpoint.setUpdatedAt(LocalDateTime.now());
        checkpointRepository.save(checkpoint);
    }

    private void finish(DedupeBatch batch, Exception error) {
        batch.setFinishedAt(LocalDateTime.now());
        if (error != null) {
            batch.setStatus(BatchStatus.FAILED);
            batch.setErrorMessage(truncate("批次执行失败: " + error.getMessage(), 1000));
        } else {
            batch.setStatus(batch.getFailedCount() > 0 ? BatchStatus.PARTIAL_FAILED : BatchStatus.SUCCEEDED);
        }
        batchRepository.save(batch);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("status", batch.getStatus().name());
        summary.put("scanned", batch.getScannedCount());
        summary.put("candidates", batch.getCandidateCount());
        summary.put("autoMerged", batch.getAutoMergedCount());
        summary.put("manualReview", batch.getManualReviewCount());
        summary.put("failed", batch.getFailedCount());
        auditService.record("system:batch", "BATCH_FINISHED", "dedupe_batch", batch.getId(), summary,
                batch.getId());
        log.info("batch {} finished status={} autoMerged={} manual={} failed={}", batch.getBatchNo(),
                batch.getStatus(), batch.getAutoMergedCount(), batch.getManualReviewCount(), batch.getFailedCount());
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return null;
        }
    }

    private String truncate(String value, int max) {
        if (value == null) {
            return null;
        }
        return value.length() <= max ? value : value.substring(0, max);
    }
}
