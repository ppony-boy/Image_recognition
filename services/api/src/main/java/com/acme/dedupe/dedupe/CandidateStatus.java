package com.acme.dedupe.dedupe;

public enum CandidateStatus {
    /** 已发现但未处理（保留） */
    PENDING,
    /** 高质量候选，已自动合并 */
    AUTO_MERGED,
    /** 需要人工审核 */
    MANUAL_REVIEW,
    /** 人工审核判定为不同商品 */
    REJECTED,
    /** 人工审核暂不处理 */
    SKIPPED,
    /** 人工审核确认同一 SKU 并合并 */
    MANUALLY_MERGED,
    /** 识别服务失败/模型不可用，等待人工处理 */
    FAILED
}
