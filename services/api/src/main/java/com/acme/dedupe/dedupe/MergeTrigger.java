package com.acme.dedupe.dedupe;

public enum MergeTrigger {
    /** 月度任务自动合并 */
    AUTO_BATCH,
    /** 人工审核确认合并 */
    MANUAL_REVIEW
}
