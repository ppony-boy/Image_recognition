package com.acme.dedupe.dedupe;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.LocalDateTime;

/**
 * 增量扫描检查点（单行，id=1）。
 * 游标为 (updated_at, id)：新增商品 updated_at=created_at，更新商品 updated_at 会前移，
 * 因此“新增或更新”的商品都会被下次任务覆盖。
 */
@Entity
@Table(name = "scan_checkpoint")
@Getter
@Setter
@NoArgsConstructor
public class ScanCheckpoint {

    @Id
    private Long id;

    @Column(name = "last_updated_at")
    private LocalDateTime lastUpdatedAt;

    @Column(name = "last_product_id")
    private Long lastProductId;

    @Column(name = "updated_by", length = 100)
    private String updatedBy;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;
}
