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
 * 候选关系：记录“识别到的一对商品”、模型依据与处理结果，是审计与人工审核的主要数据来源。
 * candidateProductId 可为空：表示识别服务失败、无法给出候选（仍需人工处理）。
 */
@Entity
@Table(name = "dedupe_candidate")
@Getter
@Setter
@NoArgsConstructor
public class DedupeCandidate {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id")
    private Long batchId;

    @Column(name = "source_product_id", nullable = false)
    private Long sourceProductId;

    @Column(name = "candidate_product_id")
    private Long candidateProductId;

    private Double similarity;

    private Double confidence;

    @Column(name = "suggested_decision", length = 30)
    private String suggestedDecision;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    private CandidateStatus status;

    @Column(name = "reason_codes", length = 500)
    private String reasonCodes;

    @Lob
    @Column(name = "reason_detail")
    private String reasonDetail;

    @Column(length = 50)
    private String provider;

    @Column(name = "model_version", length = 100)
    private String modelVersion;

    @Column(name = "is_mock", nullable = false)
    private boolean mock;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "reviewed_by", length = 100)
    private String reviewedBy;

    @Column(name = "reviewed_at")
    private LocalDateTime reviewedAt;

    @Column(name = "review_note", length = 1000)
    private String reviewNote;

    @Column(name = "merge_record_id")
    private Long mergeRecordId;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;
}
