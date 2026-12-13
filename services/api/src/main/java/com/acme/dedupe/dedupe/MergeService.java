package com.acme.dedupe.dedupe;

import com.acme.dedupe.common.ApiException;
import com.acme.dedupe.common.audit.AuditService;
import com.acme.dedupe.product.Product;
import com.acme.dedupe.product.ProductRepository;
import com.acme.dedupe.product.ProductStatus;
import com.acme.dedupe.product.ProductStock;
import com.acme.dedupe.product.ProductStockRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 商品合并事务服务。
 *
 * 关键不变量：
 * 1. 只有 earliest(created_at) 的商品能作为主商品（created_at 相同按 id 升序兜底）。
 * 2. 合并、库存归并、商品状态更新、合并记录写入在同一个事务内完成，任一步失败全部回滚。
 * 3. merged_product_id 唯一约束 + 事务前幂等检查，保证重复执行不会重复归并库存。
 * 4. 被合并商品不物理删除，仅置为 MERGED 并写入 canonicalProductId。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class MergeService {

    private final ProductRepository productRepository;
    private final ProductStockRepository stockRepository;
    private final MergeRecordRepository mergeRecordRepository;
    private final AuditService auditService;
    private final ObjectMapper objectMapper;

    @Transactional
    public MergeOutcome merge(MergeCommand command) {
        Long firstId = command.firstProductId();
        Long secondId = command.secondProductId();
        if (firstId == null || secondId == null) {
            throw ApiException.badRequest("MERGE_PRODUCT_REQUIRED", "合并双方商品不能为空");
        }
        if (firstId.equals(secondId)) {
            throw ApiException.badRequest("MERGE_SAME_PRODUCT", "不能将商品与自身合并");
        }

        MergeOutcome replay = findReplay(firstId, secondId);
        if (replay != null) {
            return replay;
        }

        // 按 id 升序加锁，避免并发合并时的死锁
        long low = Math.min(firstId, secondId);
        long high = Math.max(firstId, secondId);
        Product lowLocked = productRepository.findByIdForUpdate(low)
                .orElseThrow(() -> ApiException.notFound("PRODUCT_NOT_FOUND", "商品不存在: " + low));
        Product highLocked = productRepository.findByIdForUpdate(high)
                .orElseThrow(() -> ApiException.notFound("PRODUCT_NOT_FOUND", "商品不存在: " + high));

        // 拿到锁后再次检查幂等（可能已被并发请求处理）
        replay = findReplay(lowLocked.getId(), highLocked.getId());
        if (replay != null) {
            return replay;
        }

        Product master = isEarlier(lowLocked, highLocked) ? lowLocked : highLocked;
        Product duplicate = master == lowLocked ? highLocked : lowLocked;
        validateMergeAllowed(master, duplicate, command.note());

        LocalDateTime now = LocalDateTime.now();
        List<Map<String, Object>> stockSummary = new ArrayList<>();
        int totalMoved = mergeStock(master, duplicate, now, stockSummary);

        duplicate.setStatus(ProductStatus.MERGED);
        duplicate.setCanonicalProductId(master.getId());
        duplicate.setMergedAt(now);
        duplicate.setUpdatedAt(now);
        productRepository.save(duplicate);

        master.setUpdatedAt(now);
        productRepository.save(master);

        MergeRecord record = new MergeRecord();
        record.setMasterProductId(master.getId());
        record.setMergedProductId(duplicate.getId());
        record.setCandidateId(command.candidateId());
        record.setBatchId(command.batchId());
        record.setTriggerSource(command.trigger() == null ? MergeTrigger.MANUAL_REVIEW : command.trigger());
        record.setStockSummary(writeJson(stockSummary));
        record.setTotalStockMoved(totalMoved);
        record.setProvider(command.provider());
        record.setModelVersion(command.modelVersion());
        record.setMock(command.mock());
        record.setOperator(command.actor());
        record.setNote(command.note());
        record.setCreatedAt(now);
        MergeRecord saved = mergeRecordRepository.save(record);

        Map<String, Object> auditDetail = new LinkedHashMap<>();
        auditDetail.put("masterProductId", master.getId());
        auditDetail.put("mergedProductId", duplicate.getId());
        auditDetail.put("trigger", saved.getTriggerSource().name());
        auditDetail.put("stockMoved", totalMoved);
        auditDetail.put("stockSummary", stockSummary);
        auditDetail.put("provider", command.provider());
        auditDetail.put("modelVersion", command.modelVersion());
        auditDetail.put("mock", command.mock());
        auditDetail.put("note", command.note());
        auditService.record(command.actor(), "PRODUCT_MERGED", "product", duplicate.getId(), auditDetail,
                command.batchId());

        log.info("merged product {} into master {} (movedStock={}, trigger={})",
                duplicate.getId(), master.getId(), totalMoved, saved.getTriggerSource());
        return new MergeOutcome(saved, false);
    }

    private MergeOutcome findReplay(Long firstId, Long secondId) {
        for (Long id : List.of(firstId, secondId)) {
            Optional<MergeRecord> existing = mergeRecordRepository.findByMergedProductId(id);
            if (existing.isEmpty()) {
                continue;
            }
            Long other = id.equals(firstId) ? secondId : firstId;
            if (Objects.equals(existing.get().getMasterProductId(), other)) {
                // 同一对被重复处理：直接返回既有记录，库存不再变动
                return new MergeOutcome(existing.get(), true);
            }
            throw ApiException.conflict("PRODUCT_ALREADY_MERGED",
                    "商品 " + id + " 已被合并到商品 " + existing.get().getMasterProductId());
        }
        return null;
    }

    private boolean isEarlier(Product a, Product b) {
        int compare = a.getCreatedAt().compareTo(b.getCreatedAt());
        if (compare != 0) {
            return compare < 0;
        }
        return a.getId() <= b.getId();
    }

    private void validateMergeAllowed(Product master, Product duplicate, String note) {
        if (master.getStatus() != ProductStatus.ACTIVE || master.getCanonicalProductId() != null) {
            throw ApiException.conflict("MASTER_NOT_ACTIVE", "主商品当前状态不允许合并");
        }
        if (duplicate.getStatus() != ProductStatus.ACTIVE || duplicate.getCanonicalProductId() != null) {
            throw ApiException.conflict("PRODUCT_ALREADY_MERGED", "被合并商品已经合并过，不能重复合并");
        }
        String masterBarcode = normalizeCode(master.getBarcode());
        String duplicateBarcode = normalizeCode(duplicate.getBarcode());
        boolean barcodeMissing = masterBarcode == null || duplicateBarcode == null;
        boolean barcodeConflict = !Objects.equals(masterBarcode, duplicateBarcode);
        if ((barcodeMissing || barcodeConflict) && !StringUtils.hasText(note)) {
            // 自动合并不会传 note，因此这里等价于“条码缺失或冲突禁止自动合并”
            throw ApiException.conflict("BARCODE_MISMATCH_REQUIRES_NOTE",
                    "两个商品条码不一致或缺失，必须由人工确认并填写合并理由");
        }
    }

    private int mergeStock(Product master, Product duplicate, LocalDateTime now, List<Map<String, Object>> summary) {
        int totalMoved = 0;
        List<ProductStock> duplicateStocks = stockRepository.findByProductIdOrderByWarehouseCodeAsc(duplicate.getId());
        for (ProductStock duplicateStock : duplicateStocks) {
            if (duplicateStock.isMoved()) {
                continue;
            }
            String warehouseCode = duplicateStock.getWarehouseCode();
            int moved = duplicateStock.getQuantity();
            ProductStock masterStock = stockRepository.findForUpdate(master.getId(), warehouseCode)
                    .orElseGet(() -> stockRepository.save(ProductStock.of(master.getId(), warehouseCode, 0)));
            int before = masterStock.getQuantity();
            masterStock.setQuantity(before + moved);
            masterStock.setUpdatedAt(now);
            stockRepository.save(masterStock);

            duplicateStock.setQuantity(0);
            duplicateStock.setMovedToProductId(master.getId());
            duplicateStock.setMovedAt(now);
            duplicateStock.setUpdatedAt(now);
            stockRepository.save(duplicateStock);

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("warehouseCode", warehouseCode);
            entry.put("moved", moved);
            entry.put("masterBefore", before);
            entry.put("masterAfter", before + moved);
            summary.add(entry);
            totalMoved += moved;
        }
        return totalMoved;
    }

    private String normalizeCode(String code) {
        if (!StringUtils.hasText(code)) {
            return null;
        }
        return code.trim().toLowerCase();
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "[]";
        }
    }
}
