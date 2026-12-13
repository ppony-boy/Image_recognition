-- 商品条码：同一实物（同一 SKU）在不同录入记录间共享条码；SKU 编码则每条商品记录唯一。
-- 去重判定以条码是否一致为核心业务校验依据，SKU 仅作为展示与追溯。
ALTER TABLE product
    ADD COLUMN barcode VARCHAR(64) NULL AFTER sku_code;

CREATE INDEX idx_product_barcode ON product (barcode);
