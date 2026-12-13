package com.acme.dedupe.dedupe;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface DedupeBatchRepository extends JpaRepository<DedupeBatch, Long> {

    boolean existsByStatus(BatchStatus status);

    boolean existsByStatusIn(Collection<BatchStatus> statuses);

    Page<DedupeBatch> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Optional<DedupeBatch> findFirstByOrderByCreatedAtDesc();

    List<DedupeBatch> findTop20ByOrderByCreatedAtDesc();
}
