-- ---------------------------------------------------------------------------
-- 重复商品识别与合并模块：初始 schema（MySQL 8.x）
-- 迁移由 Flyway 管理，应用启动不自动改表（ddl-auto=none）。
-- ---------------------------------------------------------------------------

CREATE TABLE app_user (
    id            BIGINT       NOT NULL AUTO_INCREMENT,
    username      VARCHAR(64)  NOT NULL,
    password_hash VARCHAR(100) NOT NULL,
    display_name  VARCHAR(100) NOT NULL,
    role          VARCHAR(20)  NOT NULL,
    enabled       TINYINT(1)   NOT NULL DEFAULT 1,
    created_at    DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_app_user_username (username)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE product (
    id                   BIGINT       NOT NULL AUTO_INCREMENT,
    name                 VARCHAR(200) NOT NULL,
    sku_code             VARCHAR(100) NULL,
    category             VARCHAR(100) NULL,
    attributes_json      LONGTEXT     NULL,
    image_object_key     VARCHAR(300) NULL,
    image_content_type   VARCHAR(100) NULL,
    status               VARCHAR(20)  NOT NULL,
    canonical_product_id BIGINT       NULL,
    merged_at            DATETIME(6)  NULL,
    created_by           VARCHAR(100) NULL,
    created_at           DATETIME(6)  NOT NULL,
    updated_at           DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_product_created (created_at, id),
    KEY idx_product_status (status),
    KEY idx_product_sku (sku_code),
    CONSTRAINT fk_product_canonical FOREIGN KEY (canonical_product_id) REFERENCES product (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE product_stock (
    id                    BIGINT      NOT NULL AUTO_INCREMENT,
    product_id            BIGINT      NOT NULL,
    warehouse_code        VARCHAR(64) NOT NULL,
    quantity              INT         NOT NULL DEFAULT 0,
    moved_to_product_id   BIGINT      NULL,
    moved_at              DATETIME(6) NULL,
    updated_at            DATETIME(6) NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_stock_product_warehouse (product_id, warehouse_code),
    KEY idx_stock_product (product_id),
    CONSTRAINT fk_stock_product FOREIGN KEY (product_id) REFERENCES product (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE dedupe_batch (
    id                           BIGINT      NOT NULL AUTO_INCREMENT,
    batch_no                     VARCHAR(40) NOT NULL,
    status                       VARCHAR(20) NOT NULL,
    trigger_type                 VARCHAR(20) NOT NULL,
    retry_of_batch_id            BIGINT      NULL,
    start_checkpoint_updated_at  DATETIME(6) NULL,
    start_checkpoint_product_id  BIGINT      NULL,
    checkpoint_updated_at        DATETIME(6) NULL,
    checkpoint_product_id        BIGINT      NULL,
    scanned_count                INT         NOT NULL DEFAULT 0,
    candidate_count              INT         NOT NULL DEFAULT 0,
    auto_merged_count            INT         NOT NULL DEFAULT 0,
    manual_review_count          INT         NOT NULL DEFAULT 0,
    failed_count                 INT         NOT NULL DEFAULT 0,
    model_version                VARCHAR(100) NULL,
    error_message                VARCHAR(1000) NULL,
    triggered_by                 VARCHAR(100) NULL,
    created_at                   DATETIME(6) NOT NULL,
    started_at                   DATETIME(6) NULL,
    finished_at                  DATETIME(6) NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_batch_no (batch_no),
    KEY idx_batch_status (status),
    KEY idx_batch_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE dedupe_candidate (
    id                  BIGINT       NOT NULL AUTO_INCREMENT,
    batch_id            BIGINT       NULL,
    source_product_id   BIGINT       NOT NULL,
    candidate_product_id BIGINT      NULL,
    similarity          DOUBLE       NULL,
    confidence          DOUBLE       NULL,
    suggested_decision  VARCHAR(30)  NULL,
    status              VARCHAR(30)  NOT NULL,
    reason_codes        VARCHAR(500) NULL,
    reason_detail       LONGTEXT     NULL,
    provider            VARCHAR(50)  NULL,
    model_version       VARCHAR(100) NULL,
    is_mock             TINYINT(1)   NOT NULL DEFAULT 0,
    failure_reason      VARCHAR(500) NULL,
    reviewed_by         VARCHAR(100) NULL,
    reviewed_at         DATETIME(6)  NULL,
    review_note         VARCHAR(1000) NULL,
    merge_record_id     BIGINT       NULL,
    created_at          DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_candidate_status (status),
    KEY idx_candidate_batch (batch_id),
    KEY idx_candidate_source (source_product_id),
    KEY idx_candidate_pair (source_product_id, candidate_product_id, status)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE merge_record (
    id                 BIGINT       NOT NULL AUTO_INCREMENT,
    master_product_id  BIGINT       NOT NULL,
    merged_product_id  BIGINT       NOT NULL,
    candidate_id       BIGINT       NULL,
    batch_id           BIGINT       NULL,
    trigger_source     VARCHAR(20)  NOT NULL,
    stock_summary      LONGTEXT     NULL,
    total_stock_moved  INT          NOT NULL DEFAULT 0,
    provider           VARCHAR(50)  NULL,
    model_version      VARCHAR(100) NULL,
    is_mock            TINYINT(1)   NOT NULL DEFAULT 0,
    operator_name      VARCHAR(100) NULL,
    note               VARCHAR(1000) NULL,
    created_at         DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uk_merge_merged_product (merged_product_id),
    KEY idx_merge_master (master_product_id),
    KEY idx_merge_created (created_at),
    CONSTRAINT fk_merge_master FOREIGN KEY (master_product_id) REFERENCES product (id),
    CONSTRAINT fk_merge_merged FOREIGN KEY (merged_product_id) REFERENCES product (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

CREATE TABLE scan_checkpoint (
    id                BIGINT       NOT NULL,
    last_updated_at   DATETIME(6)  NULL,
    last_product_id   BIGINT       NULL,
    updated_by        VARCHAR(100) NULL,
    updated_at        DATETIME(6)  NOT NULL,
    PRIMARY KEY (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;

INSERT INTO scan_checkpoint (id, last_updated_at, last_product_id, updated_by, updated_at)
VALUES (1, NULL, NULL, 'system:init', NOW(6));

CREATE TABLE audit_log (
    id          BIGINT       NOT NULL AUTO_INCREMENT,
    actor       VARCHAR(100) NOT NULL,
    action      VARCHAR(60)  NOT NULL,
    entity_type VARCHAR(40)  NULL,
    entity_id   VARCHAR(60)  NULL,
    detail      LONGTEXT     NULL,
    batch_id    BIGINT       NULL,
    created_at  DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    KEY idx_audit_entity (entity_type, entity_id),
    KEY idx_audit_batch (batch_id),
    KEY idx_audit_created (created_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
