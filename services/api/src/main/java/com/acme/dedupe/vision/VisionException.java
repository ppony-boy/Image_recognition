package com.acme.dedupe.vision;

/**
 * 识别服务调用失败（包含超时、不可用、模型未配置、响应结构非法）。
 * 任何这类异常都必须让候选进入人工审核，禁止自动合并。
 */
public class VisionException extends RuntimeException {

    private final String code;

    public VisionException(String code, String message) {
        super(message);
        this.code = code;
    }

    public VisionException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
