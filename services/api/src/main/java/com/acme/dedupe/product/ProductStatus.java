package com.acme.dedupe.product;

public enum ProductStatus {
    /** 正常在售/可用商品 */
    ACTIVE,
    /** 已被合并：记录保留，canonicalProductId 指向主商品 */
    MERGED
}
