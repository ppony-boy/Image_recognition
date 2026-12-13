package com.acme.dedupe.dedupe;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 一次月度增量比对批次。
 *
 * 增量游标基于 product.updated_at（新增商品的 updated_at 等于 created_at），
 * 同时记录起始游标与当前进度游标，保证：
 * - 上次检查点之后“新增或更新”的商品都会被扫描；
 * - 任务中断后可重试，且不会因游标回退而重复处理。
 */
@Entity
@Table(name = "dedupe_batch")
@Getter
@Setter
@NoArgsConstructor
public class DedupeBatch {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_no", nullable = false, unique = true, length = 40)
    private String batchNo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private BatchStatus status = BatchStatus.PENDING;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false, length = 20)
    private TriggerType triggerType;

    @Column(name = "retry_of_batch_id")
    private Long retryOfBatchId;

    @Column(name = "start_checkpoint_updated_at")
    private LocalDateTime startCheckpointUpdatedAt;

    @Column(name = "start_checkpoint_product_id")
    private Long startCheckpointProductId;

    @Column(name = "checkpoint_updated_at")
    private LocalDateTime checkpointUpdatedAt;

    @Column(name = "checkpoint_product_id")
    private Long checkpointProductId;

    @Column(name = "scanned_count", nullable = false)
    private int scannedCount;

    @Column(name = "total_products", nullable = false)
    private int totalProducts;

    @Column(name = "candidate_count", nullable = false)
    private int candidateCount;

    @Column(name = "auto_merged_count", nullable = false)
    private int autoMergedCount;

    @Column(name = "manual_review_count", nullable = false)
    private int manualReviewCount;

    @Column(name = "failed_count", nullable = false)
    private int failedCount;

    @Column(name = "model_version", length = 100)
    private String modelVersion;

    @Column(name = "error_message", length = 1000)
    private String errorMessage;

    @Column(name = "triggered_by", length = 100)
    private String triggeredBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;
}
