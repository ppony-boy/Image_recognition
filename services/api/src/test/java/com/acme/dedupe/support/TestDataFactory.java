package com.acme.dedupe.support;

import com.acme.dedupe.common.audit.AuditLogRepository;
import com.acme.dedupe.dedupe.CandidateStatus;
import com.acme.dedupe.dedupe.DedupeBatch;
import com.acme.dedupe.dedupe.DedupeBatchRepository;
import com.acme.dedupe.dedupe.DedupeCandidateRepository;
import com.acme.dedupe.dedupe.MergeRecordRepository;
import com.acme.dedupe.dedupe.ScanCheckpointRepository;
import com.acme.dedupe.dedupe.TriggerType;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductStatus;
import com.acme.dedupe.product.ProductStock;
import com.acme.dedupe.product.ProductStockRepository;
import com.acme.dedupe.vision.VisionDtos;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 测试数据工厂 + 清理工具（仅测试期有效）。
 */
@Component
public class TestDataFactory {

    private final ProductRepository productRepository;
    private final ProductStockRepository stockRepository;
    private final DedupeBatchRepository batchRepository;
    private final DedupeCandidateRepository candidateRepository;
    private final MergeRecordRepository mergeRecordRepository;
    private final ScanCheckpointRepository checkpointRepository;
    private final AuditLogRepository auditLogRepository;

    public TestDataFactory(ProductRepository productRepository,
                           ProductStockRepository stockRepository,
                           DedupeBatchRepository batchRepository,
                           DedupeCandidateRepository candidateRepository,
                           MergeRecordRepository mergeRecordRepository,
                           ScanCheckpointRepository checkpointRepository,
                           AuditLogRepository auditLogRepository) {
        this.productRepository = productRepository;
        this.stockRepository = stockRepository;
        this.batchRepository = batchRepository;
        this.candidateRepository = candidateRepository;
        this.mergeRecordRepository = mergeRecordRepository;
        this.checkpointRepository = checkpointRepository;
        this.auditLogRepository = auditLogRepository;
    }

    public void cleanAll() {
        mergeRecordRepository.deleteAll();
        candidateRepository.deleteAll();
        batchRepository.deleteAll();
        auditLogRepository.deleteAll();
        stockRepository.deleteAll();
        productRepository.deleteAll();
        checkpointRepository.deleteAll();
    }

    public Product product(String name, String skuCode, LocalDateTime createdAt) {
        return productWithBarcode(name, skuCode, skuCode, createdAt);
    }

    /** 显式指定条码：用于构造“SKU 不同但条码相同（同一实物重复录入）”等场景。 */
    public Product productWithBarcode(String name, String skuCode, String barcode, LocalDateTime createdAt) {
        Product product = new Product();
        product.setName(name);
        product.setSkuCode(skuCode);
        product.setBarcode(barcode);
        product.setStatus(ProductStatus.ACTIVE);
        product.setCreatedBy("test");
        product.setCreatedAt(createdAt);
        product.setUpdatedAt(createdAt);
        return productRepository.save(product);
    }

    public ProductStock stock(Long productId, String warehouseCode, int quantity) {
        return stockRepository.save(ProductStock.of(productId, warehouseCode, quantity));
    }

    public DedupeBatch batch(String batchNo, LocalDateTime startCursor, Long startProductId) {
        DedupeBatch batch = new DedupeBatch();
        batch.setBatchNo(batchNo);
        batch.setStatus(com.acme.dedupe.dedupe.BatchStatus.PENDING);
        batch.setTriggerType(TriggerType.MANUAL);
        batch.setStartCheckpointUpdatedAt(startCursor);
        batch.setStartCheckpointProductId(startProductId);
        batch.setCheckpointUpdatedAt(startCursor);
        batch.setCheckpointProductId(startProductId);
        batch.setTriggeredBy("test");
        batch.setCreatedAt(LocalDateTime.now());
        return batchRepository.save(batch);
    }

    public DedupeBatch retryBatch(String batchNo, DedupeBatch original) {
        DedupeBatch batch = batch(noConflict(batchNo), original.getStartCheckpointUpdatedAt(),
                original.getStartCheckpointProductId());
        batch.setTriggerType(TriggerType.RETRY);
        batch.setRetryOfBatchId(original.getId());
        return batchRepository.save(batch);
    }

    private String noConflict(String value) {
        return value + "-" + Math.abs(System.nanoTime() % 100000);
    }

    public VisionDtos.AnalyzeResponse okResponse(List<VisionDtos.VisionCandidate> candidates) {
        return new VisionDtos.AnalyzeResponse("req-1", "OK", "mock", "mock-v1", true, null, candidates);
    }

    public VisionDtos.VisionCandidate candidate(Long candidateProductId, double similarity, double confidence) {
        return new VisionDtos.VisionCandidate(candidateProductId, similarity, confidence, "SAME_SKU", "音频",
                List.of(new VisionDtos.AttributeComparison("color", "黑色", "黑色", true)),
                List.of("mock candidate"), true);
    }

    public VisionDtos.VisionCandidate candidateWithColorConflict(Long candidateProductId, double similarity,
                                                                 double confidence) {
        return new VisionDtos.VisionCandidate(candidateProductId, similarity, confidence, "SAME_SKU", "音频",
                List.of(new VisionDtos.AttributeComparison("color", "黑色", "白色", false)),
                List.of("mock candidate with attribute conflict"), true);
    }

    public long countPendingReviews() {
        return candidateRepository.countByStatus(CandidateStatus.MANUAL_REVIEW);
    }
}
