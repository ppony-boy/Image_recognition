package com.acme.dedupe.product;

import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ProductStockRepository extends JpaRepository<ProductStock, Long> {

    List<ProductStock> findByProductIdOrderByWarehouseCodeAsc(Long productId);

    Optional<ProductStock> findByProductIdAndWarehouseCode(Long productId, String warehouseCode);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select s from ProductStock s where s.productId = :productId and s.warehouseCode = :warehouseCode")
    Optional<ProductStock> findForUpdate(@Param("productId") Long productId,
                                         @Param("warehouseCode") String warehouseCode);
}
