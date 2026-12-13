package com.acme.dedupe.dedupe;

public enum BatchStatus {
    /** 已创建，等待执行 */
    PENDING,
    /** 执行中 */
    RUNNING,
    /** 全部商品处理完成且无失败 */
    SUCCEEDED,
    /** 处理完成但存在识别/合并失败 */
    PARTIAL_FAILED,
    /** 批次整体异常中断 */
    FAILED
}
