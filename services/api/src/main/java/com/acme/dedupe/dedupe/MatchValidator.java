package com.acme.dedupe.dedupe;

import com.acme.dedupe.config.AppProperties;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductStatus;
import com.acme.dedupe.vision.VisionDtos;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Java 侧业务校验：模型输出必须通过这些规则才允许自动合并。
 * 名称相似度只作辅助信息，不参与“是否同一 SKU”的判定。
 */
@Component
@RequiredArgsConstructor
public class MatchValidator {

    /** 这些属性不一致时，视为不同规格/SKU，禁止自动合并。 */
    private static final Set<String> BLOCKING_ATTRIBUTE_KEYS = Set.of(
            "color", "colour", "capacity", "volume", "size", "spec", "specification", "model",
            "bundle", "pack", "set", "version", "flavor", "flavour", "weight",
            "颜色", "容量", "规格", "尺寸", "型号", "套装", "版本", "口味", "重量");

    private final AppProperties properties;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public ValidationResult validate(Product source, Product candidate, VisionDtos.VisionCandidate visionCandidate) {
        List<String> reasons = new ArrayList<>();
        if (candidate == null) {
            reasons.add("CANDIDATE_MISSING");
            return new ValidationResult(false, reasons);
        }
        if (source.getId() != null && source.getId().equals(candidate.getId())) {
            reasons.add("SAME_ENTITY");
            return new ValidationResult(false, reasons);
        }
        if (!ProductStatus.ACTIVE.equals(source.getStatus()) || source.isMerged()) {
            reasons.add("SOURCE_NOT_ACTIVE");
        }
        if (!ProductStatus.ACTIVE.equals(candidate.getStatus()) || candidate.isMerged()) {
            reasons.add("CANDIDATE_NOT_ACTIVE");
        }

        // 条码是判定“同一 SKU”的强业务标识：SKU 编码每条记录唯一，不能用于比对。
        // 条码缺失或冲突一律转人工，不猜测。
        String sourceBarcode = normalizeCode(source.getBarcode());
        String candidateBarcode = normalizeCode(candidate.getBarcode());
        boolean barcodeMatched = sourceBarcode != null && sourceBarcode.equals(candidateBarcode);
        if (sourceBarcode == null || candidateBarcode == null) {
            reasons.add("BARCODE_MISSING");
        } else if (!barcodeMatched) {
            reasons.add("BARCODE_MISMATCH");
        }

        double threshold = properties.getMerge().getConfidenceThreshold();
        if (visionCandidate.confidence() == null || visionCandidate.confidence() < threshold) {
            reasons.add("LOW_CONFIDENCE");
        }
        // 模型明确判定为不同商品时不做自动合并
        if ("DIFFERENT".equalsIgnoreCase(visionCandidate.suggestedDecision())) {
            reasons.add("MODEL_DIFFERENT");
        }

        List<String> conflictKeys = new ArrayList<>();
        if (visionCandidate.attributeComparisons() != null) {
            for (VisionDtos.AttributeComparison comparison : visionCandidate.attributeComparisons()) {
                if (comparison == null || comparison.match()) {
                    continue;
                }
                if (isBlockingAttribute(comparison.name())) {
                    conflictKeys.add(comparison.name());
                }
            }
        }
        // 模型可能把规格差异判成一致，因此 Java 必须基于自身数据再做一次阻塞型属性比对
        conflictKeys.addAll(localAttributeConflicts(source, candidate));
        List<String> distinctKeys = conflictKeys.stream().distinct().toList();

        // 条码一致即同一实物：属性差异（多为录入不规范）只记录说明，不再阻止自动合并；
        // 条码缺失/不一致时，属性冲突是独立证据，必须转人工。
        List<String> notes = new ArrayList<>();
        for (String key : distinctKeys) {
            if (barcodeMatched) {
                notes.add("ATTRIBUTE_NOTE:" + key);
            } else {
                reasons.add("ATTRIBUTE_CONFLICT:" + key);
            }
        }
        return new ValidationResult(reasons.isEmpty(), reasons, notes);
    }

    /** 基于商品自身的 attributes JSON 比对阻塞型属性（颜色/容量/尺寸等），不依赖模型输出。 */
    private List<String> localAttributeConflicts(Product source, Product candidate) {
        Map<String, Object> sourceAttributes = readAttributes(source.getAttributesJson());
        Map<String, Object> candidateAttributes = readAttributes(candidate.getAttributesJson());
        List<String> conflicts = new ArrayList<>();
        for (String key : sourceAttributes.keySet()) {
            if (!isBlockingAttribute(key)) {
                continue;
            }
            Object sourceValue = sourceAttributes.get(key);
            Object candidateValue = candidateAttributes.get(key);
            if (sourceValue == null || candidateValue == null) {
                continue;
            }
            String left = String.valueOf(sourceValue).trim().toLowerCase(Locale.ROOT);
            String right = String.valueOf(candidateValue).trim().toLowerCase(Locale.ROOT);
            if (!left.isEmpty() && !right.isEmpty() && !left.equals(right)) {
                conflicts.add(key);
            }
        }
        return conflicts;
    }

    private Map<String, Object> readAttributes(String json) {
        if (!StringUtils.hasText(json)) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, Object>>() {
            });
        } catch (Exception e) {
            return Map.of();
        }
    }

    private boolean isBlockingAttribute(String name) {
        if (!StringUtils.hasText(name)) {
            return false;
        }
        String normalized = name.toLowerCase(Locale.ROOT).replace("_", "").replace(" ", "");
        return BLOCKING_ATTRIBUTE_KEYS.stream().anyMatch(normalized::contains);
    }

    private String normalizeCode(String code) {
        if (!StringUtils.hasText(code)) {
            return null;
        }
        return code.trim().toLowerCase(Locale.ROOT);
    }
}
