package com.acme.dedupe.dedupe;

import com.acme.dedupe.common.ApiException;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductStatus;
import com.acme.dedupe.product.ProductStock;
import com.acme.dedupe.product.ProductStockRepository;
import com.acme.dedupe.support.TestDataFactory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest
@ActiveProfiles("test")
class MergeServiceTest {

    private static final LocalDateTime EARLY = LocalDateTime.of(2026, 1, 1, 10, 0);
    private static final LocalDateTime LATE = LocalDateTime.of(2026, 3, 1, 10, 0);

    @Autowired
    private MergeService mergeService;
    @Autowired
    private ProductRepository productRepository;
    @Autowired
    private ProductStockRepository stockRepository;
    @Autowired
    private MergeRecordRepository mergeRecordRepository;
    @Autowired
    private TestDataFactory factory;
    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void setUp() {
        factory.cleanAll();
    }

    @Test
    void earliestCreatedProductBecomesMasterEvenWithLargerId() {
        // 后入库（id 更大）但创建时间更早的商品必须成为主商品
        Product laterCreated = factory.product("耳机 A", "SKU-A", LATE);
        factory.stock(laterCreated.getId(), "WH-SH", 10);
        Product earlierCreated = factory.product("耳机 A", "SKU-A", EARLY);
        factory.stock(earlierCreated.getId(), "WH-SH", 5);

        MergeOutcome outcome = mergeService.merge(new MergeCommand(laterCreated.getId(), earlierCreated.getId(), null,
                null, MergeTrigger.AUTO_BATCH, "test", "mock", "mock-v1", true, null));

        assertEquals(earlierCreated.getId(), outcome.record().getMasterProductId());
        assertEquals(laterCreated.getId(), outcome.record().getMergedProductId());

        Product master = productRepository.findById(earlierCreated.getId()).orElseThrow();
        Product duplicate = productRepository.findById(laterCreated.getId()).orElseThrow();
        assertEquals(ProductStatus.ACTIVE, master.getStatus());
        assertEquals(ProductStatus.MERGED, duplicate.getStatus());
        assertEquals(master.getId(), duplicate.getCanonicalProductId());
        assertNotNull(duplicate.getMergedAt());
        assertEquals(15, totalStock(master.getId()));
    }

    @Test
    void repeatedMergeDoesNotDoubleStock() {
        Product first = factory.product("耳机 B", "SKU-B", EARLY);
        factory.stock(first.getId(), "WH-SH", 10);
        Product second = factory.product("耳机 B", "SKU-B", LATE);
        factory.stock(second.getId(), "WH-SH", 5);
        factory.stock(second.getId(), "WH-BJ", 2);

        MergeCommand command = new MergeCommand(second.getId(), first.getId(), null, null, MergeTrigger.AUTO_BATCH,
                "test", "mock", "mock-v1", true, null);
        MergeOutcome firstRun = mergeService.merge(command);
        MergeOutcome secondRun = mergeService.merge(command);
        MergeOutcome reversedRun = mergeService.merge(new MergeCommand(first.getId(), second.getId(), null, null,
                MergeTrigger.AUTO_BATCH, "test", "mock", "mock-v1", true, null));

        assertEquals(firstRun.record().getId(), secondRun.record().getId());
        assertTrue(secondRun.idempotentReplay());
        assertEquals(firstRun.record().getId(), reversedRun.record().getId());
        assertEquals(1, mergeRecordRepository.count());
        assertEquals(15, totalStock(first.getId()));
        assertEquals(2, totalStock(first.getId(), "WH-BJ"));
        assertEquals(0, totalStock(second.getId()));
    }

    @Test
    void differentSkuButSameBarcodeCanAutoMerge() {
        // 现实场景：重复录入会生成新的唯一 SKU，但条码一致，属于同一 SKU，可自动合并
        Product master = factory.productWithBarcode("耳机 G", "SKU-G-OLD", "6900000000011", EARLY);
        factory.stock(master.getId(), "WH-SH", 10);
        Product duplicate = factory.productWithBarcode("耳机 G", "SKU-G-NEW", "6900000000011", LATE);
        factory.stock(duplicate.getId(), "WH-SH", 5);

        MergeOutcome outcome = mergeService.merge(new MergeCommand(duplicate.getId(), master.getId(), null, null,
                MergeTrigger.AUTO_BATCH, "test", "mock", "mock-v1", true, null));

        assertEquals(master.getId(), outcome.record().getMasterProductId());
        assertEquals(15, totalStock(master.getId()));
        assertEquals(ProductStatus.MERGED, productRepository.findById(duplicate.getId()).orElseThrow().getStatus());
    }

    @Test
    void barcodeMismatchWithoutNoteIsRejectedAndNothingChanges() {
        Product master = factory.productWithBarcode("耳机 C", "SKU-C1", "6900000000028", EARLY);
        factory.stock(master.getId(), "WH-SH", 10);
        Product other = factory.productWithBarcode("耳机 C 白色", "SKU-C2", "6900000000035", LATE);
        factory.stock(other.getId(), "WH-SH", 5);

        ApiException exception = assertThrows(ApiException.class, () -> mergeService.merge(
                new MergeCommand(other.getId(), master.getId(), null, null, MergeTrigger.AUTO_BATCH, "test",
                        "mock", "mock-v1", true, null)));

        assertEquals("BARCODE_MISMATCH_REQUIRES_NOTE", exception.getCode());
        assertEquals(0, mergeRecordRepository.count());
        assertEquals(10, totalStock(master.getId()));
        assertEquals(5, totalStock(other.getId()));
        assertEquals(ProductStatus.ACTIVE, productRepository.findById(other.getId()).orElseThrow().getStatus());
    }

    @Test
    void barcodeMismatchAllowedWithManualNote() {
        Product master = factory.productWithBarcode("耳机 D", "SKU-D1", "6900000000042", EARLY);
        factory.stock(master.getId(), "WH-SH", 10);
        Product other = factory.productWithBarcode("耳机 D（历史编码）", "SKU-D2", "6900000000059", LATE);
        factory.stock(other.getId(), "WH-SH", 5);

        MergeOutcome outcome = mergeService.merge(new MergeCommand(other.getId(), master.getId(), null, null,
                MergeTrigger.MANUAL_REVIEW, "reviewer", "mock", "mock-v1", true, "人工确认为同一 SKU（历史编码）"));

        assertEquals(master.getId(), outcome.record().getMasterProductId());
        assertEquals(15, totalStock(master.getId()));
        assertEquals(ProductStatus.MERGED, productRepository.findById(other.getId()).orElseThrow().getStatus());
    }

    @Test
    void mergingAlreadyMergedProductIsRejected() {
        Product first = factory.product("耳机 E", "SKU-E", EARLY);
        Product second = factory.product("耳机 E", "SKU-E", LATE.plusDays(1));
        Product third = factory.product("耳机 E", "SKU-E", LATE.plusDays(2));
        factory.stock(first.getId(), "WH-SH", 1);

        mergeService.merge(new MergeCommand(second.getId(), first.getId(), null, null, MergeTrigger.AUTO_BATCH,
                "test", "mock", "mock-v1", true, null));

        ApiException exception = assertThrows(ApiException.class, () -> mergeService.merge(
                new MergeCommand(second.getId(), third.getId(), null, null, MergeTrigger.AUTO_BATCH, "test",
                        "mock", "mock-v1", true, null)));
        assertEquals("PRODUCT_ALREADY_MERGED", exception.getCode());
        assertEquals(1, mergeRecordRepository.count());
    }

    @Test
    void downstreamFailureRollsBackStockAndProductStatus() {
        Product master = factory.product("耳机 F", "SKU-F", EARLY);
        factory.stock(master.getId(), "WH-SH", 10);
        Product duplicate = factory.product("耳机 F", "SKU-F", LATE);
        factory.stock(duplicate.getId(), "WH-SH", 5);

        TransactionTemplate template = new TransactionTemplate(transactionManager);
        assertThrows(IllegalStateException.class, () -> template.executeWithoutResult(status -> {
            mergeService.merge(new MergeCommand(duplicate.getId(), master.getId(), null, null, MergeTrigger.AUTO_BATCH,
                    "test", "mock", "mock-v1", true, null));
            throw new IllegalStateException("模拟合并后同一事务中的后续业务失败");
        }));

        assertEquals(0, mergeRecordRepository.count());
        assertEquals(10, totalStock(master.getId()));
        assertEquals(5, totalStock(duplicate.getId()));
        assertEquals(ProductStatus.ACTIVE, productRepository.findById(duplicate.getId()).orElseThrow().getStatus());
        assertEquals(null, productRepository.findById(duplicate.getId()).orElseThrow().getCanonicalProductId());
    }

    private int totalStock(Long productId) {
        return totalStock(productId, "WH-SH");
    }

    private int totalStock(Long productId, String warehouseCode) {
        List<ProductStock> stocks = stockRepository.findByProductIdOrderByWarehouseCodeAsc(productId);
        return stocks.stream()
                .filter(s -> s.getWarehouseCode().equals(warehouseCode) && !s.isMoved())
                .mapToInt(ProductStock::getQuantity)
                .sum();
    }
}
