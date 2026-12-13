package com.acme.dedupe.product;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 简单库存模型：按 (商品, 仓库编码) 维度记录数量。
 * 第一轮无库位/批次维度，合并规则见 docs/merge-rules.md。
 */
@Entity
@Table(name = "product_stock")
@Getter
@Setter
@NoArgsConstructor
public class ProductStock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "product_id", nullable = false)
    private Long productId;

    @Column(name = "warehouse_code", nullable = false, length = 64)
    private String warehouseCode;

    @Column(nullable = false)
    private int quantity;

    /** 库存被归并到哪个商品（合并后原记录保留，数量置零）。 */
    @Column(name = "moved_to_product_id")
    private Long movedToProductId;

    @Column(name = "moved_at")
    private LocalDateTime movedAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static ProductStock of(Long productId, String warehouseCode, int quantity) {
        ProductStock stock = new ProductStock();
        stock.setProductId(productId);
        stock.setWarehouseCode(warehouseCode);
        stock.setQuantity(quantity);
        stock.setUpdatedAt(LocalDateTime.now());
        return stock;
    }

    public boolean isMoved() {
        return movedToProductId != null;
    }
}
