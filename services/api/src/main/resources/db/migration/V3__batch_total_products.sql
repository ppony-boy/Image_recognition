-- 批次总数：用于前端展示扫描进度百分比（已扫描 / 待扫描总数）
ALTER TABLE dedupe_batch
    ADD COLUMN total_products INT NOT NULL DEFAULT 0 AFTER scanned_count;
