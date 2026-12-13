package com.acme.dedupe.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 集中式配置。所有阈值/地址都可以通过环境变量覆盖，避免硬编码。
 */
@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private Jwt jwt = new Jwt();
    private Cors cors = new Cors();
    private Merge merge = new Merge();
    private Vision vision = new Vision();
    private Batch batch = new Batch();
    private Storage storage = new Storage();
    private Seed seed = new Seed();

    @Getter
    @Setter
    public static class Jwt {
        private String secret = "dev-only-change-me-please-32bytes-min-secret";
        private long ttlMinutes = 480;
    }

    @Getter
    @Setter
    public static class Cors {
        private String allowedOrigins = "http://localhost:5173";
    }

    @Getter
    @Setter
    public static class Merge {
        /**
         * 高置信度阈值。注意：mock 数据下的默认值仅用于开发演示，
         * 接入真实模型后必须用标注数据重新评估后调整。
         */
        private double confidenceThreshold = 0.92;

        /**
         * 召回下限：相似度低于该值的候选视为不相关，不生成审核记录（避免审核队列噪音）。
         * 与 confidence-threshold 一样，仅用于演示的默认值，需用真实数据评估。
         */
        private double recallThreshold = 0.7;
    }

    @Getter
    @Setter
    public static class Vision {
        private String baseUrl = "http://localhost:8000";
        private int timeoutMs = 120000;
        private int topK = 5;
    }

    @Getter
    @Setter
    public static class Batch {
        private String cron = "0 0 3 1 * ?";
        private int scanLimit = 200;
        private boolean schedulerEnabled = true;
    }

    @Getter
    @Setter
    public static class Storage {
        /** local | minio */
        private String provider = "local";
        private String localDir = "./.data/product-images";
        private String publicBaseUrl = "http://localhost:8080";
        private Minio minio = new Minio();

        @Getter
        @Setter
        public static class Minio {
            private String endpoint = "http://localhost:9000";
            private String accessKey = "minio_dev";
            private String secretKey = "minio_dev_pwd";
            private String bucket = "product-images";
        }
    }

    @Getter
    @Setter
    public static class Seed {
        private boolean enabled = true;
        private String adminUsername = "admin";
        private String adminPassword = "admin123";
        private String operatorUsername = "operator";
        private String operatorPassword = "operator123";
        private String reviewerUsername = "reviewer";
        private String reviewerPassword = "reviewer123";
        private boolean demoData = true;
        /** 演示主图目录（{slug}.jpg / .png），缺失时使用代码生成的占位图 */
        private String imageDir = "demo-images";
    }
}
