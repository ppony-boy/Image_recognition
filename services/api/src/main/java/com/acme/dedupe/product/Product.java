package com.acme.dedupe.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Lob;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

@Entity
@Table(name = "product")
@Getter
@Setter
@NoArgsConstructor
public class Product {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 200)
    private String name;

    /** 业务编码 / SKU：同一商品记录的唯一编码，重复录入的副本会有不同 SKU。 */
    @Column(name = "sku_code", length = 100)
    private String skuCode;

    /** 商品条码（EAN/UPC 等）：同一实物在不同录入记录间应一致，是判定同一 SKU 的业务依据。 */
    @Column(length = 64)
    private String barcode;

    @Column(length = 100)
    private String category;

    @Lob
    @Column(name = "attributes_json")
    private String attributesJson;

    @Column(name = "image_object_key", length = 300)
    private String imageObjectKey;

    @Column(name = "image_content_type", length = 100)
    private String imageContentType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ProductStatus status = ProductStatus.ACTIVE;

    /** 合并后的主商品 ID；null 表示自身即主商品。 */
    @Column(name = "canonical_product_id")
    private Long canonicalProductId;

    @Column(name = "merged_at")
    private LocalDateTime mergedAt;

    @Column(name = "created_by", length = 100)
    private String createdBy;

    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        if (createdAt == null) {
            createdAt = now;
        }
        if (updatedAt == null) {
            updatedAt = now;
        }
    }

    @PreUpdate
    void onUpdate() {
        updatedAt = LocalDateTime.now();
    }

    public boolean isMerged() {
        return status == ProductStatus.MERGED || canonicalProductId != null;
    }
}
