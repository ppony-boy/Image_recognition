package com.acme.dedupe.dedupe;

import com.acme.dedupe.config.AppProperties;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductStatus;
import com.acme.dedupe.vision.VisionDtos;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MatchValidatorTest {

    private final MatchValidator validator = new MatchValidator(new AppProperties());

    @Test
    void highConfidenceWithSameBarcodeCanAutoMerge() {
        Product source = product(1L, "无线蓝牙耳机 Pro", "6900000000011");
        Product candidate = product(2L, "无线蓝牙耳机 Pro", "6900000000011");

        ValidationResult result = validator.validate(source, candidate, visionCandidate(0.97, true));

        assertTrue(result.autoMerge(), "reasons=" + result.reasons());
        assertTrue(result.reasons().isEmpty());
    }

    @Test
    void differentSkuButSameBarcodeCanAutoMerge() {
        // 重复录入会产生新的唯一 SKU，条码一致即同一实物，允许自动合并
        Product source = product(1L, "无线蓝牙耳机 Pro", "6900000000011");
        Product candidate = product(2L, "无线蓝牙耳机 Pro（重复录入）", "6900000000011");

        ValidationResult result = validator.validate(source, candidate, visionCandidate(0.97, true));

        assertTrue(result.autoMerge(), "reasons=" + result.reasons());
        assertEquals("SKU-1", source.getSkuCode());
        assertEquals("SKU-2", candidate.getSkuCode());
    }

    @Test
    void lowConfidenceRequiresManualReview() {
        ValidationResult result = validator.validate(product(1L, "耳机", "6900000000011"),
                product(2L, "耳机", "6900000000011"), visionCandidate(0.75, true));

        assertFalse(result.autoMerge());
        assertTrue(result.reasons().contains("LOW_CONFIDENCE"));
    }

    @Test
    void missingBarcodeRequiresManualReview() {
        ValidationResult result = validator.validate(product(1L, "耳机", "6900000000011"),
                product(2L, "耳机", null), visionCandidate(0.99, true));

        assertFalse(result.autoMerge());
        assertTrue(result.reasons().contains("BARCODE_MISSING"));
    }

    @Test
    void barcodeMismatchRequiresManualReviewEvenWithSameName() {
        ValidationResult result = validator.validate(product(1L, "耳机", "6900000000011"),
                product(2L, "耳机", "6900000000028"), visionCandidate(0.99, true));

        assertFalse(result.autoMerge());
        assertTrue(result.reasons().contains("BARCODE_MISMATCH"));
    }

    @Test
    void attributeConflictWithSameBarcodeIsRecordedAsNoteNotBlocking() {
        VisionDtos.VisionCandidate candidate = new VisionDtos.VisionCandidate(2L, 0.96, 0.98, "SAME_SKU", "音频",
                List.of(new VisionDtos.AttributeComparison("color", "黑色", "白色", false)),
                List.of("mock"), true);

        ValidationResult result = validator.validate(product(1L, "耳机", "6900000000011"),
                product(2L, "耳机", "6900000000011"), candidate);

        // 条码一致即同一实物：属性差异只留痕，不再转人工
        assertTrue(result.autoMerge(), "reasons=" + result.reasons());
        assertTrue(result.notes().stream().anyMatch(n -> n.startsWith("ATTRIBUTE_NOTE:color")));
    }

    @Test
    void nonBlockingAttributeMismatchDoesNotBlockMerge() {
        VisionDtos.VisionCandidate candidate = new VisionDtos.VisionCandidate(2L, 0.96, 0.98, "SAME_SKU", "音频",
                List.of(new VisionDtos.AttributeComparison("包装", "纸盒", "塑料袋", false)),
                List.of("mock"), true);

        ValidationResult result = validator.validate(product(1L, "耳机", "6900000000011"),
                product(2L, "耳机", "6900000000011"), candidate);

        assertTrue(result.autoMerge(), "reasons=" + result.reasons());
    }

    @Test
    void localAttributeConflictIsNoteWhenBarcodeMatches() {
        Product source = product(1L, "耳机", "6900000000011");
        source.setAttributesJson("{\"capacity\":\"500ml\"}");
        Product candidate = product(2L, "耳机", "6900000000011");
        candidate.setAttributesJson("{\"capacity\":\"4L\"}");

        ValidationResult result = validator.validate(source, candidate, visionCandidate(0.99, true));

        // 相似度/置信度均为 100% 且条码一致：属性差异留痕即可，不应转人工
        assertTrue(result.autoMerge(), "reasons=" + result.reasons());
        assertTrue(result.notes().contains("ATTRIBUTE_NOTE:capacity"));
    }

    @Test
    void localAttributeConflictBlocksWhenBarcodeMissing() {
        Product source = product(1L, "耳机", "6900000000011");
        source.setAttributesJson("{\"capacity\":\"500ml\"}");
        Product candidate = product(2L, "耳机", null);
        candidate.setAttributesJson("{\"capacity\":\"4L\"}");

        ValidationResult result = validator.validate(source, candidate, visionCandidate(0.99, true));

        assertFalse(result.autoMerge());
        assertTrue(result.reasons().contains("ATTRIBUTE_CONFLICT:capacity"));
    }

    @Test
    void mergedCandidateCannotBeAutoMerged() {
        Product candidate = product(2L, "耳机", "6900000000011");
        candidate.setStatus(ProductStatus.MERGED);
        candidate.setCanonicalProductId(99L);

        ValidationResult result = validator.validate(product(1L, "耳机", "6900000000011"), candidate,
                visionCandidate(0.99, true));

        assertFalse(result.autoMerge());
        assertTrue(result.reasons().contains("CANDIDATE_NOT_ACTIVE"));
    }

    private Product product(Long id, String name, String barcode) {
        Product product = new Product();
        product.setId(id);
        product.setName(name);
        // SKU 每条记录唯一，不参与比对
        product.setSkuCode("SKU-" + id);
        product.setBarcode(barcode);
        product.setStatus(ProductStatus.ACTIVE);
        product.setCreatedAt(LocalDateTime.of(2026, 1, 1, 0, 0));
        product.setUpdatedAt(LocalDateTime.of(2026, 1, 1, 0, 0));
        return product;
    }

    private VisionDtos.VisionCandidate visionCandidate(double confidence, boolean colorMatch) {
        return new VisionDtos.VisionCandidate(2L, 0.95, confidence, "SAME_SKU", "音频",
                List.of(new VisionDtos.AttributeComparison("color", "黑色", "黑色", colorMatch)),
                List.of("mock"), true);
    }
}
