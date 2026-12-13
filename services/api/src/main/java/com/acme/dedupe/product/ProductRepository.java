package com.acme.dedupe.product;

import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ProductRepository extends JpaRepository<Product, Long> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from Product p where p.id = :id")
    Optional<Product> findByIdForUpdate(@Param("id") Long id);

    long countByStatus(ProductStatus status);

    boolean existsBySkuCode(String skuCode);

    /**
     * 增量扫描：updated_at 之后新增或更新的商品。
     * 使用 (updated_at, id) 复合游标，保证同一时间戳的商品不会漏扫。
     */
    @Query("""
            select p from Product p
            where p.status = com.acme.dedupe.product.ProductStatus.ACTIVE
              and (p.updatedAt > :cursor or (p.updatedAt = :cursor and p.id > :lastId))
            order by p.updatedAt asc, p.id asc
            """)
    List<Product> findIncremental(@Param("cursor") LocalDateTime cursor,
                                  @Param("lastId") Long lastId,
                                  Pageable pageable);

    @Query("""
            select p from Product p
            where p.status = com.acme.dedupe.product.ProductStatus.ACTIVE
            order by p.updatedAt asc, p.id asc
            """)
    List<Product> findFirstScan(Pageable pageable);

    @Query("""
            select p from Product p
            where p.status = com.acme.dedupe.product.ProductStatus.ACTIVE
              and p.id <> :excludeId
            order by p.updatedAt asc, p.id asc
            """)
    List<Product> findCatalog(@Param("excludeId") Long excludeId, Pageable pageable);

    @Query("""
            select p from Product p
            where (:keyword is null or lower(p.name) like :keyword or lower(coalesce(p.skuCode, '')) like :keyword)
            order by p.createdAt desc, p.id desc
            """)
    Page<Product> searchAll(@Param("keyword") String keyword, Pageable pageable);

    @Query("""
            select p from Product p
            where p.status = :status
              and (:keyword is null or lower(p.name) like :keyword or lower(coalesce(p.skuCode, '')) like :keyword)
            order by p.createdAt desc, p.id desc
            """)
    Page<Product> searchByStatus(@Param("keyword") String keyword,
                                 @Param("status") ProductStatus status,
                                 Pageable pageable);
}
