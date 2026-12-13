package com.acme.dedupe.dedupe;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 合并记录：每次合并只写一条，merged_product_id 唯一约束同时作为“库存只归并一次”的幂等保障。
 */
@Entity
@Table(name = "merge_record")
@Getter
@Setter
@NoArgsConstructor
public class MergeRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "master_product_id", nullable = false)
    private Long masterProductId;

    @Column(name = "merged_product_id", nullable = false, unique = true)
    private Long mergedProductId;

    @Column(name = "candidate_id")
    private Long candidateId;

    @Column(name = "batch_id")
    private Long batchId;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_source", nullable = false, length = 20)
    private MergeTrigger triggerSource;

    /** 库存归并摘要 JSON：[{warehouseCode, moved, masterBefore, masterAfter}] */
    @Lob
    @Column(name = "stock_summary")
    private String stockSummary;

    @Column(name = "total_stock_moved", nullable = false)
    private int totalStockMoved;

    @Column(length = 50)
    private String provider;

    @Column(name = "model_version", length = 100)
    private String modelVersion;

    @Column(name = "is_mock", nullable = false)
    private boolean mock;

    @Column(name = "operator_name", length = 100)
    private String operator;

    @Column(name = "note", length = 1000)
    private String note;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
