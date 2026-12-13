package com.acme.dedupe.vision;

import org.springframework.util.StringUtils;

import java.util.List;

/**
 * 校验 Python 服务返回结构。结构不合法等同识别失败，必须转人工审核。
 */
public final class VisionResponseValidator {

    private VisionResponseValidator() {
    }

    public static VisionDtos.AnalyzeResponse validate(VisionDtos.AnalyzeResponse response) {
        if (response == null) {
            throw new VisionException("VISION_RESPONSE_INVALID", "识别服务返回为空");
        }
        if (!StringUtils.hasText(response.status())) {
            throw new VisionException("VISION_RESPONSE_INVALID", "识别服务响应缺少 status 字段");
        }
        if (!"OK".equals(response.status())) {
            String reason = StringUtils.hasText(response.failureReason()) ? response.failureReason() : response.status();
            throw new VisionException("VISION_NOT_AVAILABLE", "识别服务返回非成功状态: " + reason);
        }
        if (!StringUtils.hasText(response.provider())) {
            throw new VisionException("VISION_RESPONSE_INVALID", "识别服务响应缺少 provider 字段");
        }
        if (!StringUtils.hasText(response.modelVersion())) {
            throw new VisionException("VISION_RESPONSE_INVALID", "识别服务响应缺少 modelVersion 字段");
        }
        List<VisionDtos.VisionCandidate> candidates = response.candidates();
        if (candidates == null) {
            throw new VisionException("VISION_RESPONSE_INVALID", "识别服务响应缺少 candidates 字段");
        }
        for (VisionDtos.VisionCandidate candidate : candidates) {
            if (candidate.candidateProductId() == null) {
                throw new VisionException("VISION_RESPONSE_INVALID", "候选缺少 candidateProductId");
            }
            checkProbability(candidate.similarity(), "similarity");
            checkProbability(candidate.confidence(), "confidence");
        }
        return response;
    }

    private static void checkProbability(Double value, String field) {
        if (value == null || value.isNaN() || value < 0d || value > 1d) {
            throw new VisionException("VISION_RESPONSE_INVALID", "候选字段 " + field + " 必须是 0~1 之间的数值");
        }
    }
}
