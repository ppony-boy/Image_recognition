package com.acme.dedupe.dedupe;

import java.util.List;

/**
 * 校验结果：
 * - reasons 为阻止自动合并的原因（决定是否转人工）；
 * - notes 为不阻止合并、仅用于审计留痕的说明（例如条码一致时发现的属性差异）。
 */
public record ValidationResult(boolean autoMerge, List<String> reasons, List<String> notes) {

    public ValidationResult(boolean autoMerge, List<String> reasons) {
        this(autoMerge, reasons, List.of());
    }
}
