package com.acme.dedupe.dedupe;

import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductStatus;
import com.acme.dedupe.product.ProductStockRepository;
import com.acme.dedupe.support.TestDataFactory;
import com.acme.dedupe.vision.VisionClient;
import com.acme.dedupe.vision.VisionException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@SpringBootTest
@ActiveProfiles("test")
class BatchRunnerTest {

    private static final LocalDateTime T0 = LocalDateTime.of(2026, 1, 1, 9, 0);

    @Autowired
    private BatchRunner batchRunner;
    @Autowired
    private TestDataFactory factory;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private ProductStockRepository stockRepository;
    @Autowired
    private DedupeBatchRepository batchRepository;
    @Autowired
    private DedupeCandidateRepository candidateRepository;
    @Autowired
    private MergeRecordRepository mergeRecordRepository;
    @Autowired
    private ScanCheckpointRepository checkpointRepository;

    @MockBean
    private VisionClient visionClient;

    @BeforeEach
    void setUp() {
        factory.cleanAll();
        reset(visionClient);
    }

    @Test
    void highConfidenceCandidatesAreAutoMergedIntoEarliestProduct() {
        Product earlier = factory.product("无线蓝牙耳机 Pro", "SKU-1", T0);
        factory.stock(earlier.getId(), "WH-SH", 6);
        Product later = factory.product("无线蓝牙耳机 Pro", "SKU-1", T0.plusDays(5));
        factory.stock(later.getId(), "WH-SH", 4);

        when(visionClient.analyze(any(), anyList()))
                .thenReturn(factory.okResponse(List.of(factory.candidate(earlier.getId(), 0.98, 0.97))));

        DedupeBatch batch = factory.batch("B-AUTO", null, null);
        batchRunner.execute(batch.getId());

        DedupeBatch reloaded = batchRepository.findById(batch.getId()).orElseThrow();
        assertEquals(BatchStatus.SUCCEEDED, reloaded.getStatus());
        assertEquals(1, reloaded.getAutoMergedCount());
        assertEquals(0, reloaded.getManualReviewCount());
        assertEquals(0, reloaded.getFailedCount());

        Product master = productRepository.findById(earlier.getId()).orElseThrow();
        Product duplicate = productRepository.findById(later.getId()).orElseThrow();
        assertEquals(ProductStatus.ACTIVE, master.getStatus());
        assertEquals(ProductStatus.MERGED, duplicate.getStatus());
        assertEquals(master.getId(), duplicate.getCanonicalProductId());
        assertEquals(10, stockRepository.findByProductIdOrderByWarehouseCodeAsc(master.getId()).stream()
                .filter(s -> !s.isMoved()).mapToInt(s -> s.getQuantity()).sum());
        assertEquals(1, mergeRecordRepository.count());
    }

    @Test
    void lowConfidenceCandidateGoesToManualReview() {
        Product earlier = factory.product("耳机", "SKU-1", T0);
        Product later = factory.product("耳机", "SKU-1", T0.plusDays(1));
        factory.stock(later.getId(), "WH-SH", 5);

        when(visionClient.analyze(any(), anyList()))
                .thenReturn(factory.okResponse(List.of(factory.candidate(earlier.getId(), 0.7, 0.6))));

        DedupeBatch batch = factory.batch("B-LOW", null, null);
        batchRunner.execute(batch.getId());

        DedupeBatch reloaded = batchRepository.findById(batch.getId()).orElseThrow();
        assertEquals(BatchStatus.SUCCEEDED, reloaded.getStatus());
        assertEquals(0, reloaded.getAutoMergedCount());
        assertEquals(1, reloaded.getManualReviewCount());

        DedupeCandidate candidate = candidateRepository.findAll().get(0);
        assertEquals(CandidateStatus.MANUAL_REVIEW, candidate.getStatus());
        assertTrue(candidate.getReasonCodes().contains("LOW_CONFIDENCE"));
        assertEquals(1, factory.countPendingReviews());
        assertEquals(0, mergeRecordRepository.count());
        assertEquals(ProductStatus.ACTIVE, productRepository.findById(later.getId()).orElseThrow().getStatus());
    }

    @Test
    void attributeConflictWithSameBarcodeAutoMergesAndKeepsNote() {
        Product earlier = factory.product("耳机", "SKU-1", T0);
        Product later = factory.product("耳机 白色", "SKU-1", T0.plusDays(1));

        when(visionClient.analyze(any(), anyList()))
                .thenReturn(factory.okResponse(List.of(factory.candidateWithColorConflict(earlier.getId(), 0.99, 0.99))));

        DedupeBatch batch = factory.batch("B-CONFLICT", null, null);
        batchRunner.execute(batch.getId());

        DedupeBatch reloaded = batchRepository.findById(batch.getId()).orElseThrow();
        // 条码一致即同一实物：高置信度下直接自动合并，属性差异只写入审计说明
        assertEquals(1, reloaded.getAutoMergedCount());
        assertEquals(0, reloaded.getManualReviewCount());
        assertTrue(candidateRepository.findAll().get(0).getReasonCodes().contains("ATTRIBUTE_NOTE:"));
        assertEquals(1, mergeRecordRepository.count());
    }

    @Test
    void barcodeMismatchGoesToManualReviewEvenWithHighConfidence() {
        Product earlier = factory.productWithBarcode("耳机", "SKU-1", "6900000000011", T0);
        factory.productWithBarcode("耳机", "SKU-2", "6900000000028", T0.plusDays(1));

        when(visionClient.analyze(any(), anyList()))
                .thenReturn(factory.okResponse(List.of(factory.candidate(earlier.getId(), 0.99, 0.99))));

        DedupeBatch batch = factory.batch("B-BARCODE", null, null);
        batchRunner.execute(batch.getId());

        DedupeBatch reloaded = batchRepository.findById(batch.getId()).orElseThrow();
        assertEquals(0, reloaded.getAutoMergedCount());
        assertEquals(1, reloaded.getManualReviewCount());
        assertTrue(candidateRepository.findAll().get(0).getReasonCodes().contains("BARCODE_MISMATCH"));
    }

    @Test
    void visionFailureCreatesFailedCandidateAndNeverAutoMerges() {
        Product product = factory.product("耳机", "SKU-1", T0);
        factory.stock(product.getId(), "WH-SH", 3);

        when(visionClient.analyze(any(), anyList()))
                .thenThrow(new VisionException("VISION_UNAVAILABLE", "识别服务连接失败"));

        DedupeBatch batch = factory.batch("B-FAIL", null, null);
        batchRunner.execute(batch.getId());

        DedupeBatch reloaded = batchRepository.findById(batch.getId()).orElseThrow();
        assertEquals(BatchStatus.PARTIAL_FAILED, reloaded.getStatus());
        assertEquals(1, reloaded.getFailedCount());
        assertEquals(0, reloaded.getAutoMergedCount());
        assertEquals(0, mergeRecordRepository.count());

        DedupeCandidate candidate = candidateRepository.findAll().get(0);
        assertEquals(CandidateStatus.FAILED, candidate.getStatus());
        assertNotNull(candidate.getFailureReason());
        assertTrue(candidate.getFailureReason().contains("VISION_UNAVAILABLE"));
    }

    @Test
    void checkpointIsPersistedAndPreventsRescanning() {
        factory.product("耳机", "SKU-1", T0);
        when(visionClient.analyze(any(), anyList())).thenReturn(factory.okResponse(List.of()));

        DedupeBatch first = factory.batch("B-CP1", null, null);
        batchRunner.execute(first.getId());

        ScanCheckpoint checkpoint = checkpointRepository.findById(1L).orElseThrow();
        assertNotNull(checkpoint.getLastUpdatedAt());
        assertNotNull(checkpoint.getLastProductId());

        DedupeBatch second = factory.batch("B-CP2", checkpoint.getLastUpdatedAt(), checkpoint.getLastProductId());
        batchRunner.execute(second.getId());

        verify(visionClient, times(1)).analyze(any(), anyList());
        DedupeBatch reloadedSecond = batchRepository.findById(second.getId()).orElseThrow();
        assertEquals(0, reloadedSecond.getScannedCount());
    }

    @Test
    void retryReprocessesProductsFromOriginalStartCheckpoint() {
        Product earlier = factory.product("耳机", "SKU-1", T0);
        Product later = factory.product("耳机", "SKU-1", T0.plusDays(2));
        factory.stock(earlier.getId(), "WH-SH", 2);

        when(visionClient.analyze(any(), anyList()))
                .thenThrow(new VisionException("VISION_UNAVAILABLE", "识别服务连接失败"));
        DedupeBatch failed = factory.batch("B-RETRY-SRC", null, null);
        batchRunner.execute(failed.getId());
        assertEquals(BatchStatus.PARTIAL_FAILED, batchRepository.findById(failed.getId()).orElseThrow().getStatus());

        reset(visionClient);
        when(visionClient.analyze(any(), anyList()))
                .thenReturn(factory.okResponse(List.of(factory.candidate(earlier.getId(), 0.98, 0.98))));

        DedupeBatch retry = factory.retryBatch("B-RETRY", batchRepository.findById(failed.getId()).orElseThrow());
        batchRunner.execute(retry.getId());

        DedupeBatch reloaded = batchRepository.findById(retry.getId()).orElseThrow();
        assertEquals(BatchStatus.SUCCEEDED, reloaded.getStatus());
        assertEquals(1, reloaded.getAutoMergedCount());
        assertEquals(ProductStatus.MERGED, productRepository.findById(later.getId()).orElseThrow().getStatus());
        assertEquals(earlier.getId(),
                productRepository.findById(later.getId()).orElseThrow().getCanonicalProductId());
    }
}
