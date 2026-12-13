package com.acme.dedupe.vision;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class VisionResponseValidatorTest {

    @Test
    void validResponsePasses() {
        VisionDtos.AnalyzeResponse response = new VisionDtos.AnalyzeResponse("r1", "OK", "mock", "mock-v1", true,
                null, List.of(new VisionDtos.VisionCandidate(2L, 0.9, 0.95, "SAME_SKU", "音频", List.of(), List.of(), true)));

        assertEquals(response, VisionResponseValidator.validate(response));
    }

    @Test
    void nullResponseRejected() {
        VisionException exception = assertThrows(VisionException.class, () -> VisionResponseValidator.validate(null));
        assertEquals("VISION_RESPONSE_INVALID", exception.getCode());
    }

    @Test
    void missingStatusRejected() {
        VisionDtos.AnalyzeResponse response = new VisionDtos.AnalyzeResponse("r1", null, "mock", "mock-v1", true, null,
                List.of());
        assertThrows(VisionException.class, () -> VisionResponseValidator.validate(response));
    }

    @Test
    void nonOkStatusTreatedAsUnavailable() {
        VisionDtos.AnalyzeResponse response = new VisionDtos.AnalyzeResponse("r1", "MODEL_UNAVAILABLE", null, null,
                false, "模型未配置", List.of());
        VisionException exception = assertThrows(VisionException.class,
                () -> VisionResponseValidator.validate(response));
        assertEquals("VISION_NOT_AVAILABLE", exception.getCode());
    }

    @Test
    void missingModelVersionRejected() {
        VisionDtos.AnalyzeResponse response = new VisionDtos.AnalyzeResponse("r1", "OK", "mock", null, true, null,
                List.of());
        assertThrows(VisionException.class, () -> VisionResponseValidator.validate(response));
    }

    @Test
    void confidenceOutOfRangeRejected() {
        VisionDtos.AnalyzeResponse response = new VisionDtos.AnalyzeResponse("r1", "OK", "mock", "mock-v1", true, null,
                List.of(new VisionDtos.VisionCandidate(2L, 0.9, 1.4, "SAME_SKU", "音频", List.of(), List.of(), true)));
        VisionException exception = assertThrows(VisionException.class,
                () -> VisionResponseValidator.validate(response));
        assertEquals("VISION_RESPONSE_INVALID", exception.getCode());
    }

    @Test
    void missingCandidateIdRejected() {
        VisionDtos.AnalyzeResponse response = new VisionDtos.AnalyzeResponse("r1", "OK", "mock", "mock-v1", true, null,
                List.of(new VisionDtos.VisionCandidate(null, 0.9, 0.9, "SAME_SKU", "音频", List.of(), List.of(), true)));
        assertThrows(VisionException.class, () -> VisionResponseValidator.validate(response));
    }
}
