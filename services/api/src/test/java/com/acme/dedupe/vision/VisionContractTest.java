package com.acme.dedupe.vision;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.io.InputStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 契约测试：样本来自 services/vision 的真实 mock 输出，
 * 用于保证 Java DTO 与 Python 响应字段保持一致。
 */
class VisionContractTest {

    @Test
    void pythonMockResponseDeserializesIntoJavaDto() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        try (InputStream in = getClass().getResourceAsStream("/vision/mock-analyze-response.json")) {
            assertNotNull(in, "缺少契约样本文件");
            VisionDtos.AnalyzeResponse response = mapper.readValue(in, VisionDtos.AnalyzeResponse.class);

            VisionResponseValidator.validate(response);
            assertEquals("OK", response.status());
            assertEquals("mock", response.provider());
            assertEquals("mock-v1", response.modelVersion());
            assertTrue(response.mock());
            assertEquals(2, response.candidates().size());

            VisionDtos.VisionCandidate best = response.candidates().get(0);
            assertEquals(2L, best.candidateProductId());
            assertEquals(0.9773, best.confidence(), 0.0001);
            assertEquals("SAME_SKU", best.suggestedDecision());
            assertTrue(best.mock());
            assertTrue(best.attributeComparisons().get(0).match());

            VisionDtos.VisionCandidate uncertain = response.candidates().get(1);
            assertEquals(3L, uncertain.candidateProductId());
            assertTrue(uncertain.confidence() < 0.92);
            assertEquals("color", uncertain.attributeComparisons().get(1).name());
            assertEquals("白色", uncertain.attributeComparisons().get(1).candidateValue());
        }
    }
}
